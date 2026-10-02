// Three real customer-agent turns over HTTP. No provider mock, UI patch, or automatic action confirmation.
const fs = require('node:fs')
const path = require('node:path')
const { randomUUID } = require('node:crypto')
const { spawnSync } = require('node:child_process')
const config = require('../wechat-miniprogram/config')
const root = path.resolve(__dirname, '..')
const fixture = Object.freeze({
  productId: '40000000-0000-0000-0000-000000000001',
  documentId: '71000000-0000-0000-0000-000000000001',
  versionId: '72000000-0000-0000-0000-000000000001',
  title: '云岭蜜香红茶商品与冲泡说明',
  source: 'backend/src/main/resources/db/migration/V5__complete_demo_seed.sql'
})
const citationKeys = answer => [...new Set([...String(answer || '').matchAll(/\[(E[^\]\s]{0,80})\]/g)].map(match => match[1]))]

function httpApi(base) {
  return (route, method = 'GET', body) => {
    const args = ['--silent', '--show-error', '--max-time', '30', '--request', method,
      '--header', 'X-Dev-Actor: customer', '--header', 'Content-Type: application/json']
    if (body !== undefined) args.push('--data-binary', '@-')
    args.push('--write-out', '\n%{http_code}', base + route)
    const response = spawnSync(process.platform === 'win32' ? 'curl.exe' : 'curl', args, {
      input: body === undefined ? undefined : JSON.stringify(body), encoding: 'utf8',
      windowsHide: true, timeout: 35000, maxBuffer: 2 * 1024 * 1024
    })
    if (response.error || response.status !== 0) throw Error('HTTP transport failed; mutation was not retried')
    const separator = response.stdout.lastIndexOf('\n')
    const status = Number(response.stdout.slice(separator + 1))
    if (status < 200 || status >= 300) throw Error(`${method} ${route} returned HTTP ${status}`)
    try { return JSON.parse(response.stdout.slice(0, separator)) }
    catch { throw Error(`${method} ${route} did not return JSON`) }
  }
}

async function main() {
  if (process.argv.includes('--help')) {
    console.log('node scripts/verify-feedback-ai.cjs\nRuns three real model conversations turns (platform help, published red-tea brewing, membership) in one new customer conversation. CLOUDTEA_TEST_API defaults to the configured CloudBase API origin. CLOUDTEA_VERIFICATION_OUTPUT defaults to docs/validation/user-feedback-20261002. Optional CLOUDTEA_BACKEND_VERSION is a release label, not a detected version. Uses explicit X-Dev-Actor customer demo identity; never confirms business actions or stores credentials. Requires Node.js and curl. Run only after publishing the intended backend.')
    return
  }
  if (process.argv.length > 2) throw Error('Unknown argument; use --help')
  const base = (process.env.CLOUDTEA_TEST_API || config.apiBaseUrl).replace(/\/+$/, '')
  const url = new URL(base)
  if (!['http:', 'https:'].includes(url.protocol) || url.username || url.password || url.search || url.hash || url.pathname !== '/')
    throw Error('CLOUDTEA_TEST_API must be an HTTP origin without credentials or query parameters')
  if (url.protocol === 'http:' && !['127.0.0.1', 'localhost', '[::1]'].includes(url.hostname))
    throw Error('Non-local targets require HTTPS')
  const api = httpApi(base)
  const output = path.resolve(root, process.env.CLOUDTEA_VERIFICATION_OUTPUT || 'docs/validation/user-feedback-20261002')
  const report = { at: new Date().toISOString(), api: base, expectedBackendVersion: process.env.CLOUDTEA_BACKEND_VERSION || null,
    script: 'scripts/verify-feedback-ai.cjs', identity: 'EXPLICIT_DEMO_CUSTOMER', fixture,
    environment: 'Actual HTTP customer-agent and configured text provider; no provider mock or rule answer fallback',
    limits: ['No native WeChat rendering or physical device verification', 'Three user turns; a knowledge turn may need multiple model/tool rounds'],
    checks: {}, turns: [], complete: false }
  try {
    const conversation = api('/api/v1/customer-agent/conversations', 'POST', {})
    report.conversationId = conversation.id
    if (!conversation.id) throw Error('Conversation creation did not return an id')
    const queries = [
      { name: 'platform', page: 'profile', text: '平台有哪些功能？积分和优惠券在哪里，怎么修改头像、查看收藏和最近浏览？请只介绍已有功能，不发起操作或跳转。' },
      { name: 'tea', page: 'guide', text: '请查本店已经发布的云岭蜜香红茶冲泡说明，告诉我投茶克数、水量、水温和首泡时间，并引用实际使用的资料。只回答这款茶，不发起操作。' },
      { name: 'membership', page: 'membership', text: '现在只介绍平台会员等级怎么算：有哪些等级和消费门槛，签到、花积分兑换券、演示订单和退款会怎么影响成长？不要重复茶叶冲泡内容，不发起操作。' }
    ]
    for (const query of queries) {
      const created = api(`/api/v1/customer-agent/conversations/${conversation.id}/runs`, 'POST', {
        clientMessageId: randomUUID(), text: query.text, pageContext: { page: query.page }, rememberRequested: false
      })
      const record = { name: query.name, question: query.text, runId: created.id, runningSamples: [] }
      report.turns.push(record)
      if (!created.id) throw Error('Run creation did not return an id')
      let run = created
      const deadline = Date.now() + 115000
      while (['QUEUED', 'RUNNING'].includes(run.status) && Date.now() < deadline) {
        record.runningSamples.push({ status: run.status, phase: run.phase, evidenceCount: (run.evidence || []).length })
        await new Promise(resolve => setTimeout(resolve, 1200))
        run = api(`/api/v1/customer-agent/runs/${created.id}`)
      }
      Object.assign(record, { status: run.status, answer: run.answer, evidence: run.evidence || [],
        warnings: run.warnings || [], steps: run.steps || [], errorCode: run.errorCode || '', citationKeys: citationKeys(run.answer) })
      report.checks[`${query.name}Succeeded`] = run.status === 'SUCCEEDED'
      report.checks[`${query.name}RunningDoesNotExposeCandidates`] = record.runningSamples.every(sample => sample.evidenceCount === 0)
      const evidenceKeys = record.evidence.map(item => item.key)
      report.checks[`${query.name}SourcesMatchAnswerKeys`] = JSON.stringify(evidenceKeys) === JSON.stringify(record.citationKeys)
      report.checks[`${query.name}NoUnverifiedSources`] = !record.warnings.some(item => /UNVERIFIED_CITATION|EVIDENCE_CHANGED/.test(item))
      if (query.name === 'tea') {
        report.checks.teaExplicitKnowledgeSearch = record.steps.some(item => item.tool === 'search_knowledge' && item.status === 'SUCCEEDED')
        report.checks.teaCitesPublishedFixture = record.evidence.length > 0 && record.evidence.every(item =>
          item.productId === fixture.productId && item.documentId === fixture.documentId && item.versionId === fixture.versionId &&
          item.title === fixture.title && !!item.chunkId && !!item.contentHash && /90/.test(item.excerpt) && /20秒/.test(item.excerpt))
        report.checks.teaMatchesBrewFacts = /5\s*克/.test(record.answer) && /110\s*(毫升|ml)/i.test(record.answer) && /90/.test(record.answer) && /20\s*秒/.test(record.answer)
        report.checks.teaDoesNotRepeatEarlierPlatformQuestion = !/积分中心|优惠券中心|头像|会员等级|个人资料/.test(record.answer)
      } else {
        report.checks[`${query.name}NoTeaSources`] = record.evidence.length === 0 && record.citationKeys.length === 0
        report.checks[`${query.name}NoKnowledgeSearch`] = !record.steps.some(item => item.tool === 'search_knowledge')
        report.checks[`${query.name}NoBrewLeakage`] = !/首泡|摄氏|云岭蜜香红茶|清香高山乌龙/.test(record.answer)
        if (query.name === 'platform') report.checks.platformExplainsRequestedFeatures =
          ['积分', '优惠券', '头像', '收藏', '浏览'].every(term => record.answer.includes(term))
        if (query.name === 'membership') {
          const text = String(record.answer).replace(/[,，]/g, '')
          report.checks.membershipExplainsActualLevels = ['茶友', '知茶客', '雅集会员', '500', '2000', '退款'].every(term => text.includes(term))
        }
      }
      const restored = api(`/api/v1/customer-agent/conversations/${conversation.id}`)
      report.checks[`${query.name}RestoredSourcesMatch`] = restored.lastRun?.id === run.id &&
        restored.lastRun?.answer === run.answer && JSON.stringify(restored.lastRun?.evidence) === JSON.stringify(record.evidence)
      if (run.status !== 'SUCCEEDED') {
        if (['QUEUED', 'RUNNING', 'WAITING_CONFIRMATION'].includes(run.status)) api(`/api/v1/customer-agent/runs/${run.id}/cancel`, 'POST', {})
        throw Error(`The ${query.name} turn did not succeed; no proposal was confirmed`)
      }
    }
    report.complete = Object.values(report.checks).every(Boolean)
  } catch (error) {
    report.error = error.message
  } finally {
    fs.mkdirSync(output, { recursive: true })
    fs.writeFileSync(path.join(output, 'ai-relevance.json'), JSON.stringify(report, null, 2) + '\n')
    console.log(JSON.stringify({ complete: report.complete, turns: report.turns.map(turn => ({ name: turn.name, status: turn.status, sources: turn.evidence?.length })), checks: report.checks, error: report.error }))
    if (!report.complete) process.exitCode = 1
  }
}

if (require.main === module) main().catch(() => { console.error('AI relevance verification could not start; no credential was printed.'); process.exitCode = 1 })
