const { store } = require('../../utils/customer-agent-store')
const STATUS = { QUEUED: '等待处理', RUNNING: '正在协助', WAITING_CONFIRMATION: '等待您的确认', SUCCEEDED: '已完成', HANDOFF: '等待门店协助', FAILED: '未能完成', CANCELLED: '已停止' }
const TOOLS = {
  search_knowledge: '检索茶知识', retrieve_knowledge: '检索可信知识', graph_retrieve: '查询知识与关系', search_products: '查询在售茶品',
  read_customer_context: '读取已授权顾客信息', get_customer_context: '读取已授权顾客信息', get_order_status: '查询本人订单',
  navigate: '准备页面跳转', navigate_page: '准备页面跳转', propose_navigation: '准备页面跳转', order_prefill: '准备选购参数', prepare_order: '准备选购参数',
  create_ticket: '准备服务工单', draft_ticket: '准备服务工单', request_handoff: '申请人工协助', remember_preference: '提出待确认记忆'
}
const PHASES = { QUEUED: '等待任务开始', THINKING: '正在分析需求', RETRIEVING: '正在检索资料', TOOLS: '正在调用业务工具', TOOL_CALL: '正在调用业务工具', WAITING_CONFIRMATION: '请检查并确认操作', ANSWER: '已整理回答', COMPLETE: '任务已完成', CANCELLED: '已停止任务', FAILED: '任务未完成', HANDOFF: '已转门店服务' }
const ACTIONS = { NAVIGATE: '打开顾客页面', ORDER_PREFILL: '预填选购参数', CREATE_TICKET: '提交服务工单', REQUEST_HANDOFF: '申请门店人工协助' }
const ACTION_STATUS = { PENDING: '待您确认', CONFIRMED: '已确认', DISMISSED: '已拒绝', EXPIRED: '已过期' }
const HANDOFF_STATUS = { OPEN: '已提交门店', IN_PROGRESS: '门店处理中', RESOLVED: '门店已回复并解决', CLOSED: '已关闭' }

function viewState(state) {
  const actions = [...new Map([...(state.run?.actions || []), ...state.manualActions].map(action => [action.id, action])).values()].map(action => ({
    ...action, title: ACTIONS[action.type] || '待确认操作', statusText: ACTION_STATUS[action.status] || action.status,
    canConfirm: action.status === 'PENDING' && !!ACTIONS[action.type],
    isShare: action.type === 'REQUEST_HANDOFF', isOrder: action.type === 'ORDER_PREFILL', isNavigate: action.type === 'NAVIGATE',
    isTicket: action.type === 'CREATE_TICKET'
  }))
  return {
    ...state, actions, isRunning: !!state.run && ['QUEUED', 'RUNNING', 'WAITING_CONFIRMATION'].includes(state.run.status),
    runStatus: STATUS[state.run?.status] || '', phaseText: PHASES[state.run?.phase] || state.run?.phase || '',
    steps: (state.run?.steps || []).map((step, index) => ({ ...step, id: `${index}:${step.tool}`, label: TOOLS[step.tool] || step.tool })),
    handoffs: state.handoffs.map(item => ({ ...item, statusText: HANDOFF_STATUS[item.status] || item.status })),
    historyOptions: state.conversations.map((item, index) => ({ ...item, label: item.updatedAt ? `${String(item.updatedAt).replace('T', ' ').slice(0, 16)} 的对话` : `对话 ${index + 1}` })),
    lastMessageId: state.messages.length ? `agent-message-${state.messages.length - 1}` : '',
    errorHint: state.run?.errorCode === 'MODEL_DISABLED' ? '当前环境尚未启用大模型。本页不会生成模拟回答；您仍可申请门店人工服务。' : state.run?.status === 'FAILED' ? (state.run.errorCode || '任务未完成，请检查配置或联系店员。') : ''
  }
}

Component({
  options: { styleIsolation: 'isolated' },
  data: { vm: viewState({ ...store.getState() }), memoryEdits: {} },
  lifetimes: {
    attached() {
      this.agentId = `agent-view-${Date.now()}-${Math.random()}`
      this.unsubscribe = store.subscribe(this.agentId, state => {
        const changed = this.scopeVersion !== state.scopeVersion
        this.scopeVersion = state.scopeVersion
        this.setData({ vm: viewState(state), ...(changed ? { memoryEdits: {} } : {}) })
      })
      this.showForPage()
    },
    detached() { if (this.unsubscribe) this.unsubscribe() }
  },
  pageLifetimes: { show() { this.showForPage() }, hide() { if (this.agentId) store.hide(this.agentId) } },
  methods: {
    showForPage() {
      if (!this.agentId) return
      const pages = getCurrentPages(), page = pages[pages.length - 1]
      const context = { page: (page?.route || 'pages/store/index').split('/')[1] }
      if (context.page === 'account-link') context.page = 'profile'
      if (context.page === 'product' && page?.options?.sku) context.skuId = page.options.sku
      store.show(this.agentId, context)
    },
    noop() {}, open() { return store.open() }, close() { store.close() },
    input(event) { store.setDraft(event.detail.value) },
    send() { return store.send() }, retry() { return this.data.vm.mode === 'memory' ? store.loadMemory() : this.data.vm.retrySubmission ? store.send() : store.refresh() },
    refresh() { return store.refresh() }, cancel() { return store.cancel() }, handoff() { return store.handoff() },
    confirmAction(event) { return store.act(event.currentTarget.dataset.id) },
    dismissAction(event) { return store.act(event.currentTarget.dataset.id, true) },
    chatMode() { store.setMode('chat') }, memoryMode() { this.setData({ memoryEdits: {} }); return store.setMode('memory') },
    remember(event) { store.setRememberRequested(event.detail.value) },
    memoryPolicy(event) { return store.setMemoryPolicy(event.detail.value) },
    memoryInput(event) { this.setData({ [`memoryEdits.${event.currentTarget.dataset.id}`]: event.detail.value }) },
    confirmMemory(event) {
      const id = event.currentTarget.dataset.id
      const candidate = this.data.vm.memory.candidates.find(item => item.id === id)
      if (candidate) return store.confirmMemory(id, Object.prototype.hasOwnProperty.call(this.data.memoryEdits, id) ? this.data.memoryEdits[id] : candidate.valueText)
    },
    forgetMemory(event) {
      const id = event.currentTarget.dataset.id
      wx.showModal({ title: '忘记这条记忆？', content: '这条内容将不再用于个性化服务，也不会从同一旧记录自动恢复。', success: result => { if (result.confirm) store.forgetMemory(id) } })
    },
    newConversation() { return store.newConversation() },
    switchHistory(event) { const item = this.data.vm.historyOptions[Number(event.detail.value)]; if (item) return store.switchConversation(item.id) },
    deleteConversation() {
      wx.showModal({ title: '删除当前对话？', content: '将停止当前任务，删除对话及其图谱证据。已经提交的订单、工单和商家服务记录不会删除。', success: result => { if (result.confirm) store.deleteConversation() } })
    }
  }
})
