const test = require('node:test')
const assert = require('node:assert/strict')
const fs = require('node:fs')
const path = require('node:path')
const vm = require('node:vm')

const root = path.resolve(__dirname, '../wechat-miniprogram')
const read = file => fs.readFileSync(path.join(root, file), 'utf8')
const appConfig = JSON.parse(read('app.json'))

function mount(pageName, options = {}) {
  const calls = [], navigations = [], removed = [], copied = []
  const app = { globalData: { demoMode: false, accessToken: 'customer-token', ...options.globalData }, login: async () => { app.globalData.accessToken = 'new-token' } }
  let page, confirmations = 0
  const request = async input => {
    calls.push(input)
    return options.respond ? options.respond(input) : []
  }
  const context = {
    getApp: () => app,
    wx: {
      navigateTo: input => navigations.push(input.url),
      switchTab: input => navigations.push(input.url),
      removeStorageSync: key => removed.push(key),
      setClipboardData: input => copied.push(input.data)
    },
    require: name => {
      if (name.endsWith('/presentation')) return require('../wechat-miniprogram/utils/presentation')
      if (name.endsWith('/avatar')) return {showProfile:value=>value,cacheProfile:value=>value,scope:()=>[app.globalData.accessToken,app.globalData.tenantId,app.globalData.storeId,app.globalData.scopeVersion].join('|')}
      if (name.endsWith('/benefits')) return require('../wechat-miniprogram/utils/benefits')
      if (name.endsWith('/request')) return { request }
      if (name.endsWith('/format')) return { confirm: async () => { confirmations++; return { confirm: options.confirm !== false } } }
      throw new Error(`Unexpected import: ${name}`)
    },
    Page: definition => { page = definition; page.data = structuredClone(definition.data); page.setData = values => Object.assign(page.data, values) }
  }
  vm.runInNewContext(read(`pages/${pageName}/index.js`), context, { filename: pageName })
  return { page, app, calls, navigations, removed, copied, confirmations: () => confirmations }
}

test('customer pages remain registered; merchant legacy pages cannot enter the customer package', () => {
  for (const name of ['store', 'guide', 'cabinet', 'profile', 'booking', 'tasting-events', 'orders', 'preferences', 'product', 'tickets', 'account-link']) {
    assert(appConfig.pages.includes(`pages/${name}/index`), `Missing customer page: ${name}`)
  }
  const ignored = JSON.parse(read('project.config.json')).packOptions.ignore
  const rootIgnored = JSON.parse(fs.readFileSync(path.resolve(root, '../project.config.json'), 'utf8')).packOptions.ignore
  for (const legacy of ['staff', 'staff-join']) {
    assert(!appConfig.pages.includes(`pages/${legacy}/index`))
    assert(ignored.some(rule => rule.type === 'folder' && rule.value === `pages/${legacy}`))
    assert(rootIgnored.some(rule => rule.type === 'folder' && rule.value === `wechat-miniprogram/pages/${legacy}`))
    assert(rootIgnored.some(rule => rule.type === 'folder' && rule.value === `pages/${legacy}`))
  }
  const profile = read('pages/profile/index.wxml')
  assert(!/goStaff|goJoin|店员工作台|接受店员邀请/.test(profile))
  assert.match(profile, /goAccountLink/)
})

test('registered customer pages contain no merchant business calls or staff invitation workflow', () => {
  for (const route of appConfig.pages) {
    const js = read(`${route}.js`)
    assert(!/\/api\/v1\/(?:merchant|admin|staff)\b|\/api\/v1\/[\w-]+\/merchant\b/.test(js), `Merchant API in ${route}`)
    assert(!/pages\/staff(?:-join)?\//.test(js + read(`${route}.wxml`)), `Legacy route in ${route}`)
    if (route !== 'pages/account-link/index') assert(!/actor\s*:\s*['"](?:staff|owner)['"]/.test(js), `Non-customer dev actor in ${route}`)
  }
})

test('profile signed-out view clears private counters without requesting protected data', async () => {
  const mounted = mount('profile', { globalData: { accessToken: '' } })
  mounted.page.setData({ orders: 5, bookings: 2, preferences: 4 })
  await mounted.page.onShow()
  assert.equal(mounted.calls.length, 0)
  assert.equal(mounted.page.data.orders + mounted.page.data.bookings + mounted.page.data.preferences, 0)
  assert.equal(mounted.page.data.loggedIn, false)
})

test('profile reads customer counters only and keeps every customer navigation', async () => {
  const mounted = mount('profile', { respond: input => input.url.endsWith('/preferences') ? [{ active: true }, { active: false }] : [{ id: 'one' }] })
  await mounted.page.onShow()
  assert.deepEqual(mounted.calls.slice(0,3).map(call => call.url).sort(), ['/api/v1/me/bookings', '/api/v1/me/preferences', '/api/v1/orders'])
  assert.equal(mounted.page.data.preferences, 1)
  assert.equal(mounted.page.data.orders, 1)
  for (const method of ['goBookings', 'goOrders', 'goPreferences', 'goTickets', 'goAccountLink']) mounted.page[method]()
  for (const target of mounted.navigations) assert(appConfig.pages.includes(target.slice(1)))
})

test('offline logout clears session and suppresses a stale in-flight private response', async () => {
  const pending = []
  const mounted = mount('profile', { respond: input => {
    if (input.url.endsWith('/logout')) throw new Error('offline')
    return new Promise(resolve => pending.push(resolve))
  } })
  const load = mounted.page.onShow()
  await mounted.page.logout()
  for (const resolve of pending) resolve([{ active: true }])
  await load
  assert.equal(mounted.app.globalData.accessToken, '')
  assert.deepEqual(mounted.removed, ['cloudtea-session'])
  assert.equal(mounted.page.data.orders, 0)
  assert.equal(mounted.page.data.loggedIn, false)
})

test('ordinary customer can copy own account id but cannot approve a merchant login', async () => {
  const mounted = mount('account-link', { respond: () => ({ actorId: 'customer-id', roles: ['CUSTOMER'] }) })
  await mounted.page.onShow()
  mounted.page.copyAccount()
  mounted.page.setData({ loginCode: 'ABCDEF123456' })
  await mounted.page.approveLogin()
  assert.equal(mounted.page.data.canApprove, false)
  assert.deepEqual(mounted.copied, ['customer-id'])
  assert.equal(mounted.calls.length, 1)
  assert.equal(mounted.confirmations(), 0)
})

test('merchant account approval requires a valid code and the person confirmation', async () => {
  const mounted = mount('account-link', { confirm: false, respond: () => ({ actorId: 'owner-id', roles: ['OWNER', 'CUSTOMER'] }) })
  await mounted.page.onShow()
  for (const code of ['short', 'ZZZZZZ123456']) {
    mounted.page.setData({ loginCode: code })
    await mounted.page.approveLogin()
  }
  assert.equal(mounted.confirmations(), 0)
  mounted.page.inputCode({ detail: { value: 'ab cd ef123456' } })
  await mounted.page.approveLogin()
  assert.equal(mounted.page.data.loginCode, 'ABCDEF123456')
  assert.equal(mounted.calls.length, 1)
  assert.equal(mounted.confirmations(), 1)
  assert.equal(mounted.page.data.busy, false)
})

test('staff identity approves only the confirmed code and prevents concurrent duplicate clicks', async () => {
  let finish
  const mounted = mount('account-link', { respond: input => {
    if (input.url.endsWith('/me')) return { actorId: 'staff-id', roles: ['CUSTOMER', 'STAFF'] }
    return new Promise(resolve => { finish = resolve })
  } })
  await mounted.page.onShow()
  mounted.page.setData({ loginCode: 'ABCDEF123456' })
  const first = mounted.page.approveLogin()
  await mounted.page.approveLogin()
  await Promise.resolve()
  assert.equal(mounted.calls.length, 2)
  const approval = mounted.calls[1]
  assert.equal(approval.url, '/api/v1/auth/web-login/approve')
  assert.equal(approval.method, 'POST')
  assert.equal(approval.data.code, 'ABCDEF123456')
  finish({ status: 'APPROVED' })
  await first
  assert.equal(mounted.page.data.loginCode, '')
  assert.match(mounted.page.data.success, /已确认/)
})

test('server permission denial is shown without claiming a successful authorization', async () => {
  const mounted = mount('account-link', { respond: input => {
    if (input.url.endsWith('/me')) return { actorId: 'former-owner', roles: ['OWNER'] }
    throw new Error('商家身份已失效')
  } })
  await mounted.page.onShow()
  mounted.page.setData({ loginCode: 'ABCDEF123456' })
  await mounted.page.approveLogin()
  assert.equal(mounted.page.data.error, '商家身份已失效')
  assert.equal(mounted.page.data.success, '')
  assert.equal(mounted.page.data.busy, false)
})
