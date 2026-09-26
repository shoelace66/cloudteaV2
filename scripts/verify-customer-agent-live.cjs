// Actual mini-program state machine + actual HTTP backend. No WeChat rendering or cloud-model claim.
const assert = require('node:assert/strict')
const fs = require('node:fs')
const path = require('node:path')
const { randomUUID } = require('node:crypto')
const { createAgentStore } = require('../wechat-miniprogram/utils/customer-agent-store')
const base = process.env.CLOUDTEA_TEST_API || 'http://127.0.0.1:8082'
assert(['127.0.0.1', 'localhost'].includes(new URL(base).hostname), 'Only a local disposable verification server is allowed')
const app = { globalData: { demoMode: true, tenantId: '10000000-0000-0000-0000-000000000001', storeId: '20000000-0000-0000-0000-000000000001', accessToken: '' } }
async function request({ url, method = 'GET', data }) {
  const response = await fetch(base + url, { method, headers: { 'Content-Type': 'application/json', 'X-Dev-Actor': 'customer' }, body: data === undefined ? undefined : JSON.stringify(data) })
  const result = await response.json()
  if (!response.ok) throw Object.assign(new Error(result.error?.message || 'API failure'), { code: result.error?.code })
  return result
}
const store = createAgentStore({ request, uuid: randomUUID, getApp: () => app, wx: {}, setTimeout, clearTimeout })
async function main() {
  assert.equal((await request({ url: '/api/v1/public/runtime' })).demoMode, true)
  store.show('live-store-page', { page: 'store' })
  await store.open(); await store.newConversation()
  assert.equal(store.getState().error, '')
  store.setDraft('本地联调测试：请商家帮我核对这款茶的选购规格。')
  await store.send()
  assert.equal(store.getState().error, '')
  const conversationId = store.getState().conversationId
  store.hide('live-store-page'); store.show('live-cabinet-page', { page: 'cabinet' })
  assert.equal(store.getState().conversationId, conversationId)
  for (let i = 0; i < 40 && ['QUEUED', 'RUNNING'].includes(store.getState().run?.status); i++) {
    await new Promise(resolve => setTimeout(resolve, 250)); await store.refresh()
  }
  assert.equal(store.getState().run?.errorCode, 'MODEL_DISABLED', 'This check intentionally requires the model-disabled verification profile')
  store.setDraft('本地联调测试工单：请核对商品规格，不涉及付款。')
  await store.handoff()
  assert.equal(store.getState().error, '')
  const proposal = store.getState().manualActions.find(a => a.type === 'REQUEST_HANDOFF' && a.status === 'PENDING')
  assert(proposal?.payload.context.some(m => m.text.includes('本地联调测试')))
  await store.act(proposal.id)
  assert.equal(store.getState().error, '')
  assert.equal(store.getState().handoffs.length, 1)
  const handoff = store.getState().handoffs[0]
  const restored = createAgentStore({ request, uuid: randomUUID, getApp: () => app, wx: {}, setTimeout, clearTimeout })
  await restored.open(); assert.equal(restored.getState().conversationId, conversationId)
  assert.equal(restored.getState().handoffs[0].id, handoff.id)
  restored.setBackground(true)
  const report = { recordedAt: new Date().toISOString(), api: base, conversationId, handoffId: handoff.id, ticketId: handoff.ticketId,
    results: ['actual mini-program store sends through real HTTP', 'cross-page state survives', 'disabled model reported honestly', 'confirmed manual handoff creates a real ticket', 'new frontend instance restores conversation and handoff'],
    limitations: ['No native WeChat rendering', 'No live cloud provider', 'Merchant browser reply is verified separately'] }
  const output = path.resolve(__dirname, '../docs/evidence/customer-agent-live.json')
  fs.mkdirSync(path.dirname(output), { recursive: true }); fs.writeFileSync(output, JSON.stringify(report, null, 2))
  console.log(JSON.stringify(report, null, 2))
}
main().catch(error => { console.error(error); process.exitCode = 1 }).finally(() => store.setBackground(true))
