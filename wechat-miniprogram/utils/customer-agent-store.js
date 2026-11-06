const { request, uuid } = require('./request')

const ROUTES = Object.freeze({
  home: '/pages/home/index', store: '/pages/store/index', guide: '/pages/guide/index', cabinet: '/pages/cabinet/index',
  profile: '/pages/profile/index', booking: '/pages/booking/index', 'tasting-events': '/pages/tasting-events/index',
  orders: '/pages/orders/index', preferences: '/pages/preferences/index', tickets: '/pages/tickets/index',
  cart: '/pages/cart/index',recognize:'/pages/recognize/index',addresses:'/pages/addresses/index',coupons:'/pages/coupons/index',personal:'/pages/personal/index',
  favorites: '/pages/favorites/index', history: '/pages/history/index', points: '/pages/points/index', membership: '/pages/membership/index'
})
const TAB_PAGES = new Set(['home', 'store', 'guide', 'orders', 'profile'])
const RUNNING = new Set(['QUEUED', 'RUNNING', 'WAITING_CONFIRMATION'])
const safeId = value => encodeURIComponent(String(value))
const displayValue = value => typeof value === 'string' ? value : JSON.stringify(value)

function emptyState() {
  return {
    open: false, mode: 'chat', draft: '', conversationId: '', conversations: [], messages: [],
    run: null, handoffs: [], manualActions: [], actionProducts: {}, memory: { policy: { enabled: false }, facts: [], candidates: [] },
    error: '', notice: '', loading: false, sending: false, actionBusy: '', memoryBusy: false,
    pageContext: { page: 'store' }, authenticated: false, retrySubmission: false, rememberRequested: false
  }
}

// Dependency injection keeps business behavior testable without a WeChat runtime.
function createAgentStore(deps) {
  let state = emptyState(), scope = '', generation = 0, timer = null, background = false
  let pendingSubmission = null, initialization = null, refreshPromise = null, draftOrder = null
  let productCache = new Map(), productLoads = new Map()
  const listeners = new Map(), visible = new Map(), navigationDone = new Set(), settledActions = new Map()
  const identity = () => {
    const data = deps.getApp()?.globalData || {}
    return `${data.tenantId || ''}|${data.storeId || ''}|${data.accessToken || (data.demoMode ? 'DEMO_CUSTOMER' : 'ANONYMOUS')}`
  }
  const publish = () => { for (const listener of listeners.values()) listener(state) }
  const update = values => { state = { ...state, ...values }; publish() }
  const stopTimer = () => { if (timer !== null) deps.clearTimeout(timer); timer = null }
  const isVisible = () => !background && visible.size > 0
  const alive = stamp => { syncScope(); return stamp === generation }
  function syncScope(force = false) {
    const next = identity()
    if (!force && next === scope) return
    scope = next; generation++; stopTimer()
    pendingSubmission = null; initialization = null; refreshPromise = null; draftOrder = null
    navigationDone.clear(); settledActions.clear()
    productCache = new Map(); productLoads = new Map()
    const data = deps.getApp()?.globalData || {}
    state = { ...emptyState(), authenticated: !!data.accessToken || !!data.demoMode, scopeVersion: generation }
    const contexts = [...visible.values()]
    if (contexts.length) state.pageContext = contexts[contexts.length - 1]
    publish()
  }
  async function api(url, method = 'GET', data) {
    return deps.request({ url: `/api/v1/customer-agent${url}`, method, data })
  }
  function schedule() {
    stopTimer()
    if (!isVisible() || !state.authenticated || !state.conversationId) return
    const active = state.run && RUNNING.has(state.run.status)
    const awaitingMerchant = state.handoffs.some(item => item.status !== 'RESOLVED' && item.status !== 'CLOSED')
    if (active || awaitingMerchant) timer = deps.setTimeout(() => { timer = null; refresh() }, active ? 1500 : 5000)
  }
  function applyConversation(value) {
    let run = value.activeRun || value.lastRun || null
    if (run) run = { ...run, actions: (run.actions || []).map(action => settledActions.get(action.id) || action) }
    const serverActions = new Map((run?.actions || []).map(action => [action.id, action]))
    update({
      conversationId: value.id, messages: value.messages || [], handoffs: value.handoffs || [], run,
      manualActions: (value.actions || state.manualActions).map(action => settledActions.get(action.id) || serverActions.get(action.id) || action)
    })
    syncActionProducts()
  }
  // Resolve display metadata by SKU, including actions restored from old conversations.
  // The confirmed payload, reference price and requested quantity remain untouched.
  function syncActionProducts(force = false) {
    const stamp = generation, data = deps.getApp()?.globalData || {}, loads = productLoads
    if (!state.authenticated || !data.tenantId || !data.storeId) return Promise.resolve()
    const ids = [...new Set(allActions().filter(a => ['ORDER_PREFILL', 'CART_ADD'].includes(a.type)).map(a => a.payload?.skuId))]
      .filter(id => typeof id === 'string' && /^[a-f0-9]{8}-[a-f0-9]{4}-[a-f0-9]{4}-[a-f0-9]{4}-[a-f0-9]{12}$/i.test(id))
    const pending = ids.map(id => {
      if (loads.has(id)) return loads.get(id)
      if (!force && (productCache.get(id) || 0) > Date.now()) return Promise.resolve()
      const work = deps.request({url:`/api/v1/public/products/${safeId(id)}?tenantId=${safeId(data.tenantId)}&storeId=${safeId(data.storeId)}`,method:'GET'})
        .then(product => {
          if (!alive(stamp) || product?.skuId !== id || !product.name) return
          productCache.set(id, Date.now() + 60000)
          update({actionProducts:{...state.actionProducts,[id]:product}})
        }).catch(() => { if (alive(stamp)) productCache.set(id, Date.now() + 5000) })
        .finally(() => { if (loads.get(id) === work) loads.delete(id) })
      loads.set(id, work)
      return work
    })
    return Promise.all(pending)
  }
  async function initialize() {
    syncScope()
    if (!state.authenticated) { update({ error: '请先在「我的」中微信登录，再使用私人茶顾问。' }); return false }
    if (initialization) return initialization
    if (state.conversationId) return true
    const stamp = generation
    update({ loading: true, error: '' })
    const work = (async () => {
      try {
        const conversations = await api('/conversations')
        if (!alive(stamp)) return false
        update({ conversations: Array.isArray(conversations) ? conversations : [] })
        if (conversations.length) {
          const conversation = await api(`/conversations/${safeId(conversations[0].id)}`)
          if (!alive(stamp)) return false
          applyConversation(conversation)
        }
        return true
      } catch (error) {
        if (alive(stamp)) update({ error: error.message || '无法读取对话，请重试。' })
        return false
      } finally {
        if (alive(stamp)) { update({ loading: false }); initialization = null; schedule() }
      }
    })()
    initialization = work
    return work
  }
  async function ensureConversation() {
    if (!(await initialize())) return null
    if (state.conversationId) return state.conversationId
    const stamp = generation
    const created = await api('/conversations', 'POST', {})
    if (!alive(stamp)) return null
    update({ conversationId: created.id, conversations: [{ id: created.id }, ...state.conversations] })
    return created.id
  }
  async function refresh(options = {}) {
    syncScope()
    if (!state.authenticated || !state.conversationId) return initialize()
    if (refreshPromise) return refreshPromise
    const stamp = generation, conversationId = state.conversationId
    stopTimer()
    const work = (async () => {
      try {
        const value = await api(`/conversations/${safeId(conversationId)}`)
        if (!alive(stamp) || state.conversationId !== conversationId) return
        applyConversation(value)
        if (options.refreshProducts) await syncActionProducts(true)
        update({ error: '' })
        schedule()
      } catch (error) { if (alive(stamp)) update({ error: error.message || '同步中断，请刷新原任务；不会重复提交。' }) }
      finally { if (alive(stamp) && refreshPromise === work) refreshPromise = null }
    })()
    refreshPromise = work
    return work
  }
  async function send() {
    syncScope()
    if (state.sending || state.actionBusy || (state.run && RUNNING.has(state.run.status))) return
    const text = pendingSubmission ? pendingSubmission.body.text : state.draft.trim()
    if (!text || text.length > 2000) { update({ error: '请输入 1～2000 字的需求。' }); return }
    const stamp = generation
    update({ sending: true, error: '', notice: '' })
    try {
      const conversationId = pendingSubmission?.conversationId || await ensureConversation()
      if (!conversationId || !alive(stamp)) return
      if (!pendingSubmission) pendingSubmission = { conversationId, body: { clientMessageId: deps.uuid(), text, pageContext: { ...state.pageContext }, rememberRequested: state.rememberRequested && !!state.memory.policy.enabled } }
      const submission = pendingSubmission
      const run = await api(`/conversations/${safeId(submission.conversationId)}/runs`, 'POST', submission.body)
      if (!alive(stamp)) return
      pendingSubmission = null
      update({ run, draft: '', retrySubmission: false, rememberRequested: false })
      await refresh()
    } catch (error) {
      if (!alive(stamp)) return
      // Retain the exact message and id until its outcome is known; a retry cannot become a second write.
      const retry = error.code === 'NETWORK_ERROR' || error.status >= 500
      if (!retry) pendingSubmission = null
      update({ error: error.message || '发送失败，请重试。', retrySubmission: !!pendingSubmission })
    } finally { if (alive(stamp)) { update({ sending: false }); schedule() } }
  }
  async function cancel() {
    syncScope()
    if (!state.run || !RUNNING.has(state.run.status) || state.actionBusy) return
    const stamp = generation, id = state.run.id
    update({ actionBusy: 'cancel', error: '' })
    try {
      const run = await api(`/runs/${safeId(id)}/cancel`, 'POST', {})
      if (alive(stamp)) { update({ run }); await refresh() }
    } catch (error) { if (alive(stamp)) update({ error: error.message || '取消失败，请刷新确认任务状态。' }) }
    finally { if (alive(stamp)) update({ actionBusy: '' }) }
  }
  function allActions() {
    return [...new Map([...(state.run?.actions || []), ...state.manualActions].map(action => [action.id, action])).values()]
  }
  function replaceAction(action) {
    if (action.status !== 'PENDING') settledActions.set(action.id, action)
    update({
      run: state.run ? { ...state.run, actions: (state.run.actions || []).map(item => item.id === action.id ? action : item) } : null,
      manualActions: state.manualActions.map(item => item.id === action.id ? action : item)
    })
  }
  async function navigateAction(action) {
    if (navigationDone.has(action.id)) return
    const result = action.result || {}
    let url, tab = false
    if (action.type === 'NAVIGATE') {
      if (!Object.prototype.hasOwnProperty.call(ROUTES, result.page)) throw new Error('已拒绝非顾客业务页面跳转。')
      url = ROUTES[result.page]; tab = TAB_PAGES.has(result.page)
    } else if (action.type === 'ORDER_PREFILL') {
      if (result.page !== 'product' || typeof result.skuId !== 'string' || !/^[a-f0-9]{8}-[a-f0-9]{4}-[a-f0-9]{4}-[a-f0-9]{4}-[a-f0-9]{12}$/i.test(result.skuId) || !Number.isInteger(result.quantity) || result.quantity < 1 || result.quantity > 99) throw new Error('选购参数不完整，已拒绝自动填入，请联系店员。')
      const token = deps.uuid()
      draftOrder = { token, scope, skuId: result.skuId, quantity: result.quantity, expiresAt: Date.now() + 300000 }
      url = `/pages/product/index?sku=${encodeURIComponent(result.skuId)}&agentDraft=${encodeURIComponent(token)}`
    } else return
    await new Promise((resolve, reject) => deps.wx[tab ? 'switchTab' : 'navigateTo']({
      url,
      success: () => { navigationDone.add(action.id); update({ open: false }); resolve() },
      fail: () => { draftOrder = null; reject(new Error('页面未能打开，请从对应页面继续操作；不会自动下单。')) }
    }))
  }
  async function act(id, dismiss = false) {
    syncScope()
    if (state.actionBusy) return
    const action = allActions().find(item => item.id === id)
    if (!action || action.status !== 'PENDING') return
    const stamp = generation
    update({ actionBusy: id, error: '', notice: '' })
    try {
      const result = await api(`/actions/${safeId(id)}/${dismiss ? 'dismiss' : 'confirm'}`, 'POST', {})
      if (!alive(stamp)) return
      replaceAction(result)
      if (!dismiss && result.status === 'CONFIRMED') {
        if (result.type === 'CREATE_TICKET' || result.type === 'REQUEST_HANDOFF') update({ notice: `服务请求已提交${result.result?.ticketId ? ` · 工单 ${result.result.ticketId}` : ''}，可在本对话查看商家回复。` })
        if (['CART_ADD','ADDRESS_SAVE','PROFILE_UPDATE'].includes(result.type)) update({notice:'已按确认卡执行，可在对应页面查看。'})
        await navigateAction(result)
      }
      if (alive(stamp)) await refresh()
    } catch (error) { if (alive(stamp)) update({ error: error.message || '操作状态待确认，请重试同一张确认卡，不会重复创建。' }) }
    finally { if (alive(stamp)) { update({ actionBusy: '' }); schedule() } }
  }
  async function handoff() {
    syncScope()
    if (state.actionBusy || state.sending) return
    const existing = allActions().find(action => action.type === 'REQUEST_HANDOFF' && action.status === 'PENDING')
    if (existing) { update({ notice: '请先检查下面已有的人工服务确认卡。' }); return }
    const stamp = generation
    update({ actionBusy: 'handoff', error: '', notice: '' })
    try {
      const id = await ensureConversation()
      if (!id || !alive(stamp)) return
      const description = state.draft.trim() || '请门店人员继续协助当前对话中的需求。'
      const action = await api(`/conversations/${safeId(id)}/handoff`, 'POST', { subject: '茶顾问转人工服务', description: description.slice(0, 2000) })
      if (alive(stamp)) update({ manualActions: [...state.manualActions.filter(item => item.id !== action.id), action], notice: '请检查服务内容与共享说明，确认后才会提交给本门店。' })
    } catch (error) { if (alive(stamp)) update({ error: error.message || '未能准备人工服务请求，请重试。' }) }
    finally { if (alive(stamp)) update({ actionBusy: '' }) }
  }
  async function loadMemory() {
    syncScope()
    if (!state.authenticated) { update({ error: '请先登录后查看私人记忆。' }); return }
    const stamp = generation
    update({ memoryBusy: true, error: '' })
    try {
      const memory = await api('/memory')
      if (alive(stamp)) update({ memory: { ...memory, facts: (memory.facts || []).map(item => ({ ...item, valueText: displayValue(item.value), sourceText: displayValue(item.source) })), candidates: (memory.candidates || []).map(item => ({ ...item, valueText: displayValue(item.value), sourceText: displayValue(item.source) })) } })
    } catch (error) { if (alive(stamp)) update({ error: error.message || '记忆读取失败。' }) }
    finally { if (alive(stamp)) update({ memoryBusy: false }) }
  }
  async function memoryOperation(path, method, body) {
    syncScope()
    if (state.memoryBusy) return
    const stamp = generation
    update({ memoryBusy: true, error: '' })
    try { await api(path, method, body); if (alive(stamp)) await loadMemory() }
    catch (error) { if (alive(stamp)) update({ error: error.message || '记忆更新失败。' }) }
    finally { if (alive(stamp)) update({ memoryBusy: false }) }
  }
  function confirmMemory(id, text) {
    const candidate = state.memory.candidates.find(item => item.id === id)
    if (!candidate) return
    let value = text
    if (typeof candidate.value !== 'string') {
      try { value = JSON.parse(text) } catch (_) { update({ error: '该候选为字符串列表，请保留 JSON 列表格式。' }); return }
      if (!Array.isArray(value) || value.some(item => typeof item !== 'string')) { update({ error: '请填写字符串列表。' }); return }
    }
    return memoryOperation(`/memory/candidates/${safeId(id)}/confirm`, 'POST', { value, expectedRevision: candidate.revision })
  }
  async function switchConversation(id) {
    syncScope()
    if (state.sending || state.loading || state.actionBusy || pendingSubmission) { update({ error: '请先确认当前发送或操作的结果，再切换对话。' }); return }
    const stamp = generation
    stopTimer(); update({ loading: true, error: '' })
    try {
      const value = await api(`/conversations/${safeId(id)}`)
      if (alive(stamp)) { refreshPromise = null; update({ manualActions: [], draft: '' }); applyConversation(value); schedule() }
    } catch (error) { if (alive(stamp)) update({ error: error.message || '切换对话失败。' }) }
    finally { if (alive(stamp)) update({ loading: false }) }
  }
  async function newConversation() {
    syncScope()
    if (!state.authenticated || state.loading || state.sending || state.actionBusy || pendingSubmission || (state.run && RUNNING.has(state.run.status))) { update({ error: '请先结束当前任务并确认网络请求结果，再新建对话。' }); return }
    const stamp = generation
    update({ loading: true, error: '' })
    try {
      const result = await api('/conversations', 'POST', {})
      if (alive(stamp)) { refreshPromise = null; update({ conversationId: result.id, conversations: [{ id: result.id }, ...state.conversations].slice(0, 20), messages: [], run: null, handoffs: [], manualActions: [], draft: '', notice: '' }) }
    } catch (error) { if (alive(stamp)) update({ error: error.message || '创建对话失败。' }) }
    finally { if (alive(stamp)) { update({ loading: false }); schedule() } }
  }
  async function deleteConversation() {
    syncScope()
    if (!state.conversationId || state.sending || state.actionBusy) return
    const stamp = generation, id = state.conversationId
    update({ actionBusy: 'delete', error: '' })
    try {
      await api(`/conversations/${safeId(id)}`, 'DELETE')
      if (!alive(stamp)) return
      pendingSubmission = null; refreshPromise = null; stopTimer()
      update({ conversationId: '', messages: [], run: null, handoffs: [], manualActions: [], draft: '', retrySubmission: false, conversations: state.conversations.filter(item => item.id !== id), notice: '已删除对话及其记忆证据。已提交给商家的业务记录仍保留。' })
    } catch (error) { if (alive(stamp)) update({ error: error.message || '删除失败，请重试。' }) }
    finally { if (alive(stamp)) update({ actionBusy: '' }) }
  }
  return {
    getState() { syncScope(); return state }, syncScope,
    subscribe(id, listener) { syncScope(); listeners.set(id, listener); listener(state); return () => { listeners.delete(id); visible.delete(id); schedule() } },
    show(id, pageContext) { syncScope(); visible.delete(id); visible.set(id, pageContext); update({ pageContext }); schedule(); if (state.open && state.authenticated) refresh() },
    hide(id) { visible.delete(id); schedule() },
    setBackground(value) { background = value; syncScope(); schedule() },
    async open() { syncScope(); const restored=!!state.conversationId; update({ open: true }); if (await initialize()) { await loadMemory(); await syncActionProducts(restored) } },
    close() { update({ open: false }) },
    setDraft(draft) { syncScope(); if (!pendingSubmission) update({ draft }) },
    setRememberRequested(value) { syncScope(); update({ rememberRequested: !!value }) },
    setMode(mode) { update({ mode }); if (mode === 'memory') return loadMemory() },
    send, refresh, cancel, act, handoff, loadMemory, confirmMemory, switchConversation, newConversation, deleteConversation,
    setMemoryPolicy(enabled) { return memoryOperation('/memory/policy', 'PUT', { enabled: !!enabled }) },
    forgetMemory(id) { return memoryOperation(`/memory/${safeId(id)}`, 'DELETE') },
    takeOrderDraft(token, skuId) {
      syncScope()
      if (!draftOrder || draftOrder.token !== token) return null
      const value = draftOrder; draftOrder = null
      return value.scope === scope && value.skuId === skuId && value.expiresAt > Date.now() ? { skuId: value.skuId, quantity: value.quantity } : null
    }
  }
}

const store = createAgentStore({ request, uuid, getApp: () => getApp(), wx: typeof wx === 'undefined' ? {} : wx, setTimeout, clearTimeout })
module.exports = { store, createAgentStore, ROUTES }
