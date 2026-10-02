const test = require('node:test')
const assert = require('node:assert/strict')
const fs = require('node:fs')
const path = require('node:path')
const vm = require('node:vm')
const root = path.resolve(__dirname, '../wechat-miniprogram')
const { createAgentStore } = require(path.join(root, 'utils/customer-agent-store'))
const SKU = '30000000-0000-0000-0000-000000000001'
const snapshot = (extra = {}) => ({ id: 'conversation-1', messages: [], activeRun: null, lastRun: null, handoffs: [], actions: [], ...extra })
const run = (extra = {}) => ({ id: 'run-1', conversationId: 'conversation-1', status: 'SUCCEEDED', phase: 'ANSWER', actions: [], steps: [], evidence: [], warnings: [], ...extra })
const proposal = (type, extra = {}) => ({ id: 'action-1', type, status: 'PENDING', payload: {}, ...extra })

function harness(respond, globalData = {}) {
  const calls = [], navigation = [], timers = new Map()
  let nextId = 0, nextTimer = 0
  const app = { globalData: { accessToken: 'alice-token', tenantId: 'tenant-1', storeId: 'store-1', demoMode: false, ...globalData } }
  const deps = {
    getApp: () => app,
    uuid: () => `00000000-0000-4000-8000-${String(++nextId).padStart(12, '0')}`,
    request: async input => {
      calls.push(structuredClone(input))
      if (respond) {
        const value = respond(input)
        if (value !== undefined) return value
      }
      if (input.url.endsWith('/conversations') && input.method === 'GET') return [{ id: 'conversation-1' }]
      if (input.url.endsWith('/conversations') && input.method === 'POST') return { id: 'conversation-new' }
      if (input.url.endsWith('/memory')) return { policy: { enabled: false }, facts: [], candidates: [] }
      return snapshot()
    },
    wx: { navigateTo: input => { navigation.push(input.url); input.success() }, switchTab: input => { navigation.push(input.url); input.success() } },
    setTimeout: (callback, delay) => { const id = ++nextTimer; timers.set(id, { callback, delay }); return id },
    clearTimeout: id => timers.delete(id)
  }
  const store = createAgentStore(deps)
  return { store, app, calls, navigation, timers, deps }
}

test('app onShow before getApp is available does not abort startup', () => {
  const h = harness()
  let initialized = false
  h.deps.getApp = () => initialized ? h.app : undefined
  assert.doesNotThrow(() => h.store.setBackground(false))
  assert.equal(h.store.getState().authenticated, false)
  initialized = true
  assert.equal(h.store.getState().authenticated, true)
})

test('every registered customer page mounts one globally registered agent', () => {
  const config = JSON.parse(fs.readFileSync(path.join(root, 'app.json')))
  assert.equal(config.usingComponents['customer-agent'], './components/customer-agent/index')
  assert.match(fs.readFileSync(path.join(root, 'components/customer-agent/index.wxml'), 'utf8'), /class="agent-phase"[^>]*>\{\{vm\.phaseText\}\}/)
  for (const route of config.pages) {
    assert.equal((fs.readFileSync(path.join(root, `${route}.wxml`), 'utf8').match(/<customer-agent\b/g) || []).length, 1, route)
  }
})

test('dialogue, input draft and run survive page transitions; at most one visible poll timer exists', async () => {
  const h = harness(input => input.url.endsWith('/conversations/conversation-1') ? snapshot({ messages: [{ id: 'm1', role: 'USER', text: '只属于Alice' }], activeRun: run({ status: 'RUNNING' }) }) : undefined)
  h.store.show('page-1', { page: 'store' })
  await h.store.open()
  h.store.setDraft('跨页未发送的需求')
  assert.equal(h.timers.size, 1)
  h.store.show('page-2', { page: 'orders' })
  h.store.hide('page-1')
  await h.store.refresh()
  assert.equal(h.timers.size, 1)
  assert.equal(h.store.getState().draft, '跨页未发送的需求')
  assert.equal(h.store.getState().messages[0].text, '只属于Alice')
  assert.equal(h.store.getState().run.id, 'run-1')
  h.store.hide('page-2')
  assert.equal(h.timers.size, 0)
  h.store.show('page-2', { page: 'orders' })
  await h.store.refresh()
  assert.equal(h.timers.size, 1)
  h.store.setBackground(true)
  assert.equal(h.timers.size, 0)
})

test('anonymous account cannot read conversation or memory endpoints', async () => {
  const h = harness(undefined, { accessToken: '', demoMode: false })
  await h.store.open()
  await h.store.loadMemory()
  assert.equal(h.calls.length, 0)
  assert.match(h.store.getState().error, /登录/)
})

test('network send retry retains exact clientMessageId and body, while blocking text replacement', async () => {
  let posts = 0
  const h = harness(input => {
    if (input.url.endsWith('/runs') && input.method === 'POST') {
      if (++posts === 1) throw { code: 'NETWORK_ERROR', message: 'timeout' }
      return run()
    }
  })
  await h.store.open()
  h.store.setDraft('预算200元，清香')
  await h.store.send()
  assert.equal(h.store.getState().retrySubmission, true)
  h.store.setDraft('不得偷偷变更请求')
  assert.equal(h.store.getState().draft, '预算200元，清香')
  await h.store.send()
  const requests = h.calls.filter(item => item.url.endsWith('/runs'))
  assert.equal(requests.length, 2)
  assert.deepEqual(requests[0].data, requests[1].data)
  assert.equal(h.store.getState().retrySubmission, false)
})

test('API MODEL_DISABLED is shown as failure and manual handoff remains available without a generated answer', async () => {
  const action = proposal('REQUEST_HANDOFF', { payload: { subject: '人工', description: '请帮助', context: [{ role: 'USER', text: '需要店员' }] } })
  const h = harness(input => {
    if (input.url.endsWith('/conversations/conversation-1')) return snapshot({ lastRun: run({ status: 'FAILED', errorCode: 'MODEL_DISABLED', answer: '' }) })
    if (input.url.endsWith('/handoff')) return action
  })
  await h.store.open()
  await h.store.handoff()
  assert.equal(h.store.getState().run.status, 'FAILED')
  assert.equal(h.store.getState().run.answer, '')
  assert.equal(h.store.getState().manualActions[0].status, 'PENDING')
  assert.equal(h.calls.filter(item => item.url.endsWith('/confirm')).length, 0)
})

test('confirmed order prefills a one-use scoped draft without any order API call', async () => {
  const action = proposal('ORDER_PREFILL', { payload: { page: 'product', skuId: SKU, quantity: 3 } })
  const h = harness(input => {
    if (input.url.endsWith('/conversations/conversation-1')) return snapshot({ actions: [action] })
    if (input.url.endsWith('/confirm')) return { ...action, status: 'CONFIRMED', result: { page: 'product', skuId: SKU, quantity: 3 } }
  })
  await h.store.open()
  await h.store.act(action.id)
  const url = h.navigation[0], token = new URL(`https://local${url}`).searchParams.get('agentDraft')
  assert.equal(new URL(`https://local${url}`).searchParams.get('sku'), SKU)
  assert.deepEqual(h.store.takeOrderDraft(token, SKU), { skuId: SKU, quantity: 3 })
  assert.equal(h.store.takeOrderDraft(token, SKU), null)
  assert(!h.calls.some(item => /\/api\/v1\/orders/.test(item.url)))
})

test('product page consumes approved quantity but still requires ordinary quote and purchase confirmation', async () => {
  let page, quoteCalls = 0, orderCalls = 0, confirmations = 0
  const app = { globalData: { tenantId: 't', storeId: 's', demoMode: false } }
  vm.runInNewContext(fs.readFileSync(path.join(root, 'pages/product/index.js'), 'utf8'), {
    Page: value => { page = value; page.setData = data => Object.assign(page.data, data) }, getApp: () => app,
    wx: { navigateTo() {} },
    require: name => name.endsWith('presentation') ? require('../wechat-miniprogram/utils/presentation') : name.endsWith('marketing') ? {marketing:{sync:()=> 'test-scope',getTouch:()=>null}} : name.endsWith('customer-agent-store') ? { store: { takeOrderDraft: (token, sku) => token === 'valid' && sku === SKU ? { quantity: 4 } : null } } : name.endsWith('format') ? { confirm: async () => { confirmations++; return { confirm: false } } } : { uuid: () => 'key', request: async input => {
      if (input.url.includes('/public/products/')) return { skuId: SKU, name: '茶', available: 9 }
      if (input.url.endsWith('/quote')) { quoteCalls++; assert.equal(input.data.items[0].quantity, 4); return { quoteId: 'q', totalFen: 4000 } }
      if (input.url.endsWith('/orders')) orderCalls++
    } }
  })
  await page.onLoad({ sku: SKU, agentDraft: 'valid' })
  assert.equal(page.data.quantity, 4)
  assert.equal(orderCalls, 0)
  await page.buy()
  assert.equal(quoteCalls, 1)
  assert.equal(confirmations, 1)
  assert.equal(orderCalls, 0)
})

test('new profile destinations retain context and require confirmation before navigating', async () => {
  for (const page of ['favorites', 'history', 'points', 'membership']) {
    const action = proposal('NAVIGATE')
    const h = harness(input => {
      if (input.url.endsWith('/conversations/conversation-1')) return snapshot({ actions: [action] })
      if (input.url.endsWith('/confirm')) return { ...action, status: 'CONFIRMED', result: { page } }
    })
    h.store.show(`page-${page}`, { page })
    await h.store.open()
    assert.equal(h.store.getState().pageContext.page, page)
    assert.deepEqual(h.navigation, [])
    await h.store.act(action.id)
    assert.deepEqual(h.navigation, [`/pages/${page}/index`])
  }
})

test('source cards follow the current server answer across polling and conversation restoration', async () => {
  let current = run({ status: 'RUNNING', answer: '', evidence: [] })
  const h = harness(input => input.url.endsWith('/conversations/conversation-1') ? snapshot({ lastRun: current }) : undefined)
  await h.store.open()
  assert.deepEqual(h.store.getState().run.evidence, [])
  current = run({ answer: '首泡15秒。[E_used]', evidence: [{ key: 'E_used', versionId: 'published-version', title: '乌龙茶冲泡' }] })
  await h.store.refresh()
  assert.deepEqual(h.store.getState().run.evidence.map(source => source.key), ['E_used'])
  current = run({ id: 'run-2', answer: '积分中心可签到。', evidence: [] })
  await h.store.refresh()
  assert.deepEqual(h.store.getState().run.evidence, [])
  await h.store.switchConversation('conversation-1')
  assert.deepEqual(h.store.getState().run.evidence, [])
  assert.equal(h.store.getState().run.answer, '积分中心可签到。')
})

test('navigation refuses arbitrary URLs, merchant pages and prototype property names', async () => {
  for (const page of ['https://evil.invalid', '../staff/index', 'account-link', '__proto__', 'constructor']) {
    const action = proposal('NAVIGATE')
    const h = harness(input => {
      if (input.url.endsWith('/conversations/conversation-1')) return snapshot({ actions: [action] })
      if (input.url.endsWith('/confirm')) return { ...action, status: 'CONFIRMED', result: { page } }
    })
    await h.store.open(); await h.store.act(action.id)
    assert.equal(h.navigation.length, 0, page)
    assert.match(h.store.getState().error, /拒绝/, page)
  }
})

test('invalid order prefill cannot bypass the product draft validation', async () => {
  for (const quantity of [0, -1, 1.5, '3']) {
    const action = proposal('ORDER_PREFILL')
    const h = harness(input => {
      if (input.url.endsWith('/conversations/conversation-1')) return snapshot({ actions: [action] })
      if (input.url.endsWith('/confirm')) return { ...action, status: 'CONFIRMED', result: { page: 'product', skuId: SKU, quantity } }
    })
    await h.store.open(); await h.store.act(action.id)
    assert.equal(h.navigation.length, 0)
  }
})

test('concurrent confirmation clicks produce only one request and one navigation', async () => {
  let finish
  const action = proposal('NAVIGATE')
  const h = harness(input => {
    if (input.url.endsWith('/conversations/conversation-1')) return snapshot({ actions: [action] })
    if (input.url.endsWith('/confirm')) return new Promise(resolve => { finish = resolve })
  })
  await h.store.open()
  const first = h.store.act(action.id)
  await h.store.act(action.id)
  assert.equal(h.calls.filter(item => item.url.endsWith('/confirm')).length, 1)
  finish({ ...action, status: 'CONFIRMED', result: { page: 'orders' } })
  await first
  await h.store.act(action.id)
  assert.equal(h.navigation.length, 1)
})

test('rejecting proposal calls dismiss, does not navigate or submit a business record', async () => {
  const action = proposal('CREATE_TICKET', { payload: { subject: '草稿', description: '还没确认' } })
  const h = harness(input => {
    if (input.url.endsWith('/conversations/conversation-1')) return snapshot({ actions: [action] })
    if (input.url.endsWith('/dismiss')) return { ...action, status: 'DISMISSED' }
  })
  await h.store.open(); await h.store.act(action.id, true)
  assert.equal(h.calls.filter(item => item.url.endsWith('/dismiss')).length, 1)
  assert.equal(h.calls.filter(item => item.url.endsWith('/confirm')).length, 0)
  assert.equal(h.navigation.length, 0)
})

test('cancelling running task targets its run and renders server CANCELLED status', async () => {
  let active = run({ status: 'RUNNING' })
  const h = harness(input => {
    if (input.url.endsWith('/conversations/conversation-1')) return snapshot({ activeRun: active.status === 'RUNNING' ? active : null, lastRun: active })
    if (input.url.endsWith('/cancel')) { active = { ...active, status: 'CANCELLED' }; return active }
  })
  h.store.show('p1', { page: 'store' }); await h.store.open()
  await h.store.cancel()
  assert.equal(h.store.getState().run.status, 'CANCELLED')
  assert.equal(h.timers.size, 0)
})

test('identity and store changes immediately clear draft, messages, memory and pending actions', async () => {
  for (const field of ['accessToken', 'storeId', 'tenantId']) {
    const h = harness(input => input.url.endsWith('/conversations/conversation-1') ? snapshot({ messages: [{ id: 'secret', text: 'Alice private' }], actions: [proposal('CREATE_TICKET')] }) : undefined)
    await h.store.open(); h.store.setDraft('Alice input')
    h.app.globalData[field] = 'another-scope'
    h.store.syncScope()
    assert.equal(h.store.getState().messages.length, 0)
    assert.equal(h.store.getState().manualActions.length, 0)
    assert.equal(h.store.getState().draft, '')
    assert.equal(h.store.getState().open, false)
    assert.equal(h.store.getState().memory.facts.length, 0)
  }
})

test('late responses from a previous account cannot repopulate private content', async () => {
  let finish, reached
  const pending = new Promise(resolve => { reached = resolve })
  const h = harness(input => input.url.endsWith('/conversations/conversation-1') ? new Promise(resolve => { finish = resolve; reached() }) : undefined)
  const opening = h.store.open()
  await pending
  h.app.globalData.accessToken = 'bob-token'; h.store.syncScope()
  finish(snapshot({ messages: [{ id: 'secret', text: 'Alice private' }] }))
  await opening
  assert.equal(h.store.getState().messages.length, 0)
  assert.equal(h.store.getState().conversationId, '')
})

test('merchant replies and manual proposal cards restore from server conversation across fresh stores', async () => {
  const h = harness(input => input.url.endsWith('/conversations/conversation-1') ? snapshot({ actions: [proposal('REQUEST_HANDOFF')], handoffs: [{ id: 'h', status: 'IN_PROGRESS', messages: [{ role: 'MERCHANT', text: '已经为您核对库存' }] }] }) : undefined)
  await h.store.open()
  assert.equal(h.store.getState().handoffs[0].messages[0].text, '已经为您核对库存')
  assert.equal(h.store.getState().manualActions[0].type, 'REQUEST_HANDOFF')
})

test('memory candidate is explicitly corrected and confirmed with its revision, not auto-persisted', async () => {
  const h = harness(input => input.url.endsWith('/memory') ? { policy: { enabled: true }, facts: [], candidates: [{ id: 'candidate-1', key: 'likes.tea_type', value: '红茶', revision: 2, source: '用户请求' }] } : undefined)
  await h.store.loadMemory()
  assert.equal(h.calls.filter(item => item.method === 'POST').length, 0)
  await h.store.confirmMemory('candidate-1', '乌龙茶')
  const confirm = h.calls.find(item => item.url.endsWith('/candidates/candidate-1/confirm'))
  assert.deepEqual(confirm.data, { value: '乌龙茶', expectedRevision: 2 })
  await h.store.forgetMemory('candidate-1')
  assert(h.calls.some(item => item.method === 'DELETE' && item.url.endsWith('/memory/candidate-1')))
})

test('401 clears the current session and agent, but a stale 401 cannot log out a newer account', async () => {
  for (const replaceToken of [false, true]) {
    let callback, resets = 0
    const app = { globalData: { accessToken: 'alice-token', apiBaseUrl: 'http://localhost', demoMode: false }, resetCustomerAgent: () => { resets++ } }
    const module = { exports: {} }
    vm.runInNewContext(fs.readFileSync(path.join(root, 'utils/request.js'), 'utf8'), {
      module, getApp: () => app,
      wx: { request: input => { callback = input.success }, removeStorageSync() {} }
    })
    const request = module.exports.request({ url: '/private' }).catch(error => error)
    if (replaceToken) app.globalData.accessToken = 'bob-token'
    callback({ statusCode: 401, data: { error: { code: 'UNAUTHORIZED', message: 'expired' } } })
    await request
    assert.equal(app.globalData.accessToken, replaceToken ? 'bob-token' : '')
    assert.equal(resets, replaceToken ? 0 : 1)
  }
})

test('actual component attaches across pages, hides polling, and clears edited private memory on identity reset', async () => {
  const h = harness(input => input.url.endsWith('/conversations/conversation-1') ? snapshot({ activeRun: run({ status: 'RUNNING' }) }) : undefined)
  let definition, pages = [{ route: 'pages/store/index', options: {} }]
  vm.runInNewContext(fs.readFileSync(path.join(root, 'components/customer-agent/index.js'), 'utf8'), {
    require: name => name.endsWith('presentation') ? require('../wechat-miniprogram/utils/presentation') : name.endsWith('voice-input') ? {voice:{cancel(){}}} : ({store:h.store}), Component: value => { definition = value },
    getCurrentPages: () => pages, wx: { showModal() {} }
  })
  const mountComponent = () => {
    const component = { ...definition.methods, data: structuredClone(definition.data), setData(values) { Object.assign(this.data, values) } }
    definition.lifetimes.attached.call(component)
    return component
  }
  const first = mountComponent()
  await first.open()
  assert.equal(h.timers.size, 1)
  pages = [{ route: 'pages/product/index', options: { sku: SKU } }]
  definition.pageLifetimes.hide.call(first)
  assert.equal(h.timers.size, 0)
  const second = mountComponent()
  await h.store.refresh()
  assert.equal(h.timers.size, 1)
  assert.equal(second.data.vm.pageContext.skuId, SKU)
  second.data.memoryEdits = { private: '我自己编辑的私密内容' }
  h.app.globalData.accessToken = 'bob-token'; h.store.syncScope()
  assert.deepEqual(Object.keys(second.data.memoryEdits), [])
  assert.equal(second.data.vm.open, false)
  definition.lifetimes.detached.call(first)
  definition.lifetimes.detached.call(second)
  assert.equal(h.timers.size, 0)
})

test('confirmation failure is retriable with the same action id and never navigates before backend success', async () => {
  let failures = 1
  const action = proposal('NAVIGATE')
  const h = harness(input => {
    if (input.url.endsWith('/conversations/conversation-1')) return snapshot({ actions: [action] })
    if (input.url.endsWith('/confirm')) {
      if (failures-- > 0) throw { code: 'NETWORK_ERROR', message: 'connection lost' }
      return { ...action, status: 'CONFIRMED', result: { page: 'cabinet' } }
    }
  })
  await h.store.open(); await h.store.act(action.id)
  assert.equal(h.navigation.length, 0)
  assert.equal(h.store.getState().actionBusy, '')
  await h.store.act(action.id)
  const confirmations = h.calls.filter(item => item.url.endsWith('/confirm'))
  assert.equal(confirmations.length, 2)
  assert.equal(confirmations[0].url, confirmations[1].url)
  assert.deepEqual(h.navigation, ['/pages/cabinet/index'])
})

test('order prefill token cannot cross accounts or stores', async () => {
  const action = proposal('ORDER_PREFILL')
  const h = harness(input => {
    if (input.url.endsWith('/conversations/conversation-1')) return snapshot({ actions: [action] })
    if (input.url.endsWith('/confirm')) return { ...action, status: 'CONFIRMED', result: { page: 'product', skuId: SKU, quantity: 2 } }
  })
  await h.store.open(); await h.store.act(action.id)
  const token = new URL(`https://local${h.navigation[0]}`).searchParams.get('agentDraft')
  h.app.globalData.storeId = 'store-2'
  assert.equal(h.store.takeOrderDraft(token, SKU), null)
})

test('deleting a conversation clears recoverable pending submission', async () => {
  let deleted = false
  const h = harness(input => {
    if (input.method === 'DELETE') { deleted = true; return { deleted: true } }
    if (input.url.endsWith('/runs')) throw { code: 'NETWORK_ERROR', message: 'timeout' }
  })
  await h.store.open(); h.store.setDraft('要删除的消息'); await h.store.send()
  assert.equal(h.store.getState().retrySubmission, true)
  await h.store.deleteConversation()
  assert.equal(deleted, true)
  assert.equal(h.store.getState().retrySubmission, false)
  assert.equal(h.store.getState().conversationId, '')
  assert.equal(h.store.getState().draft, '')
})

test('switching conversation while an old poll is in flight neither leaks old content nor blocks polling the new run', async () => {
  let holdOld = false, finishOld
  const h = harness(input => {
    if (input.url.endsWith('/conversations/conversation-1')) {
      if (holdOld) return new Promise(resolve => { finishOld = resolve })
      return snapshot()
    }
    if (input.url.endsWith('/conversations/conversation-2')) return snapshot({ id: 'conversation-2', activeRun: run({ id: 'run-2', conversationId: 'conversation-2', status: 'RUNNING' }) })
  })
  h.store.show('p', { page: 'orders' }); await h.store.open()
  holdOld = true
  const oldPoll = h.store.refresh()
  await h.store.switchConversation('conversation-2')
  await h.store.refresh()
  finishOld(snapshot({ messages: [{ id: 'late', text: '旧对话内容' }] }))
  await oldPoll
  assert.equal(h.store.getState().conversationId, 'conversation-2')
  assert.equal(h.store.getState().messages.length, 0)
  assert.equal(h.store.getState().run.id, 'run-2')
  assert.equal(h.timers.size, 1)
  assert(h.calls.filter(item => item.url.endsWith('/conversations/conversation-2')).length >= 2)
})
