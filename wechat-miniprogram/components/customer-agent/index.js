const { store } = require('../../utils/customer-agent-store')
const {reducedMotion,visual}=require('../../utils/presentation')
const {voice}=require('../../utils/voice-input')
const STATUS = { QUEUED: '等待处理', RUNNING: '正在协助', WAITING_CONFIRMATION: '等待您的确认', SUCCEEDED: '已完成', HANDOFF: '等待门店协助', FAILED: '未能完成', CANCELLED: '已停止' }
const TOOLS = {
  search_knowledge: '检索茶知识', retrieve_knowledge: '检索可信知识', graph_retrieve: '查询知识与关系', search_products: '查询在售茶品',
  read_customer_context: '读取已授权顾客信息', get_customer_context: '读取已授权顾客信息', get_order_status: '查询本人订单',
  add_to_cart: '准备加入购物车', save_address: '准备保存地址', update_profile: '准备修改昵称',
  navigate: '准备页面跳转', navigate_page: '准备页面跳转', propose_navigation: '准备页面跳转', order_prefill: '准备选购参数', prepare_order: '准备选购参数',
  create_ticket: '准备服务工单', draft_ticket: '准备服务工单', request_handoff: '申请人工协助', remember_preference: '提出待确认记忆'
}
const PHASES = { QUEUED: '等待任务开始', THINKING: '正在分析需求', RETRIEVING: '正在检索资料', TOOLS: '正在调用业务工具', TOOL_CALL: '正在调用业务工具', WAITING_CONFIRMATION: '请检查并确认操作', ANSWER: '已整理回答', COMPLETE: '任务已完成', CANCELLED: '已停止任务', FAILED: '任务未完成', HANDOFF: '已转门店服务' }
const ACTIONS = { NAVIGATE: '打开顾客页面', ORDER_PREFILL: '预填选购参数', CART_ADD:'加入当前门店购物车',ADDRESS_SAVE:'保存收货地址',PROFILE_UPDATE:'修改昵称',CREATE_TICKET: '提交服务工单', REQUEST_HANDOFF: '申请门店人工协助' }
const ACTION_STATUS = { PENDING: '待您确认', CONFIRMED: '已确认', DISMISSED: '已拒绝', EXPIRED: '已过期' }
const HANDOFF_STATUS = { OPEN: '已提交门店', IN_PROGRESS: '门店处理中', RESOLVED: '门店已回复并解决', CLOSED: '已关闭' }
const MODEL_ERRORS = { MODEL_UNAVAILABLE: 'AI 服务暂时未能响应，请稍后再试，或联系门店。', MODEL_TRUNCATED: '本次回答未完整生成，请缩短需求后再试。', MODEL_INVALID_RESPONSE: 'AI 结果未能通过检查，请稍后再试。', MODEL_EMPTY_RESPONSE: 'AI 暂时未能生成回答，请稍后再试。' }

function answerDisplayText(message, run) {
  if (message.role !== 'ASSISTANT' || typeof message.text !== 'string') return message.text
  // The server needs raw markers to revalidate knowledge. Format only the view,
  // and never associate a historical reply with a newer run's source list.
  const sources = message.agentRunId && message.agentRunId === run?.id && message.text === run.answer ? (run.evidence || []) : []
  const numbers = new Map(sources.map((source, index) => [source.key, index + 1]))
  return message.text.replace(/[ \t]*\[(E_[A-Za-z0-9_-]{1,78}|E\d{1,79})\]/g, (_, key) =>
    numbers.has(key) ? `〔资料${numbers.get(key)}〕` : '')
    .replace(/^ {0,3}#{1,6}[ \t]+/gm, '')
    .replace(/\*\*([^*\n]+)\*\*/g, '$1')
}

function viewState(state) {
  const actions = [...new Map([...(state.run?.actions || []), ...state.manualActions].map(action => [action.id, action])).values()].map(action => ({
    ...action, title: ACTIONS[action.type] || '待确认操作', statusText: ACTION_STATUS[action.status] || action.status,
    canConfirm: action.status === 'PENDING' && !!ACTIONS[action.type],
    isShare: action.type === 'REQUEST_HANDOFF', isOrder: action.type === 'ORDER_PREFILL', isNavigate: action.type === 'NAVIGATE',
    isTicket: action.type === 'CREATE_TICKET', isCart: action.type === 'CART_ADD', isAddress: action.type === 'ADDRESS_SAVE', isProfile: action.type === 'PROFILE_UPDATE',
    productVisual: visual({...action.payload,...state.actionProducts?.[action.payload?.skuId],
      priceFen:action.payload?.priceFen??action.payload?.price_fen??state.actionProducts?.[action.payload?.skuId]?.priceFen,
      productType:state.actionProducts?.[action.payload?.skuId]?.productType||action.payload?.productType||(/礼盒/.test(action.payload?.name||'')?'GIFT':/盖碗|茶器|茶具|茶壶|茶杯/.test(action.payload?.name||'')?'TEAWARE':'TEA')})
  }))
  return {
    ...state, actions, isRunning: !!state.run && ['QUEUED', 'RUNNING', 'WAITING_CONFIRMATION'].includes(state.run.status),
    messages: state.messages.map(message => ({ ...message, displayText: answerDisplayText(message, state.run) })),
    runStatus: STATUS[state.run?.status] || '', phaseText: PHASES[state.run?.phase] || state.run?.phase || '',
    steps: (state.run?.steps || []).map((step, index) => ({ ...step, id: `${index}:${step.tool}`, label: TOOLS[step.tool] || step.tool, statusText: STATUS[step.status] || step.status })),
    handoffs: state.handoffs.map(item => ({ ...item, statusText: HANDOFF_STATUS[item.status] || item.status })),
    historyOptions: state.conversations.map((item, index) => ({ ...item, label: item.updatedAt ? `${String(item.updatedAt).replace('T', ' ').slice(0, 16)} 的对话` : `对话 ${index + 1}` })),
    lastMessageId: actions.some(action => action.canConfirm) ? `agent-action-${actions.find(action => action.canConfirm).id}` : state.messages.length ? `agent-message-${state.messages.length - 1}` : '',
    errorHint: state.run?.errorCode === 'MODEL_DISABLED' ? '当前环境尚未启用大模型。本页不会生成模拟回答；您仍可申请门店人工服务。' : state.run?.status === 'FAILED' ? (MODEL_ERRORS[state.run.errorCode] || '本次任务未完成，请稍后再试，或联系门店。') : ''
  }
}

Component({
  options: { styleIsolation: 'isolated' },
  properties: {presentation:{type:String,value:'floating'}},
  data: { vm: viewState({ ...store.getState() }), memoryEdits: {}, isTabPage:false, recording:false,transcribing:false,voiceError:'',reduced:false,motionPaused:false,evidenceOpen:false},
  lifetimes: {
    attached() {
      this.agentId = `agent-view-${Date.now()}-${Math.random()}`
      this.unsubscribe = store.subscribe(this.agentId, state => {
        const changed = this.scopeVersion !== state.scopeVersion
        this.scopeVersion = state.scopeVersion
        this.setData({ vm: viewState(state), ...(changed ? { memoryEdits: {}, voiceError:'',evidenceOpen:false } : {}) })
      })
      this.showForPage()
    },
    detached() { voice.cancel(this.agentId); if (this.unsubscribe) this.unsubscribe() }
  },
  pageLifetimes: { show() { this.showForPage() }, hide() { voice.cancel(this.agentId);this.setData({recording:false,transcribing:false,motionPaused:true}); if (this.agentId) store.hide(this.agentId);if(this.data.presentation==='embedded')store.close() } },
  methods: {
    showForPage() {
      if (!this.agentId) return
      const pages = getCurrentPages(), page = pages[pages.length - 1]
      const context = { page: (page?.route || 'pages/store/index').split('/')[1] }
      if (context.page === 'account-link') context.page = 'profile'
      if (context.page === 'product' && page?.options?.sku) context.skuId = page.options.sku
      store.show(this.agentId, context)
      this.setData({reduced:reducedMotion(),motionPaused:false,isTabPage:['home','store','guide','orders','profile'].includes(context.page)})
      if(this.data.presentation==='embedded')store.open()
    },
    toggleEvidence(){this.setData({evidenceOpen:!this.data.evidenceOpen})},
    reuseQuestion(){const state=store.getState();if(state.sending||state.retrySubmission||['QUEUED','RUNNING','WAITING_CONFIRMATION'].includes(state.run?.status))return;const question=[...state.messages].reverse().find(item=>item.role==='USER');if(question){store.setDraft(question.text);this.setData({evidenceOpen:false,voiceError:'需求已填入，请校对后重新发送。'})}},
    productImageError(event){const index=this.data.vm.actions.findIndex(item=>item.id===event.currentTarget.dataset.id);if(index>=0)this.setData({[`vm.actions[${index}].productVisual.image`]:this.data.vm.actions[index].productVisual.fallbackImage})},
    prompt(event){if(this.data.vm.retrySubmission)return;store.setDraft(event.currentTarget.dataset.text);this.setData({voiceError:''})},
    record(){
      if(this.data.transcribing||this.data.vm.sending||this.data.vm.retrySubmission||this.data.vm.isRunning)return
      if(this.data.recording){voice.stop(this.agentId);return}
      this.setData({voiceError:''})
      voice.start({id:this.agentId,scope:()=>store.getState().scopeVersion,recording:value=>this.setData({recording:value}),busy:value=>this.setData({transcribing:value}),error:text=>this.setData({voiceError:text}),success:text=>{if(!store.getState().retrySubmission){store.setDraft(text);this.setData({voiceError:'转写已填入，请校对后发送。'})}}})
    },
    noop() {}, open() { return store.open() }, close() {voice.cancel(this.agentId);this.setData({recording:false,transcribing:false});store.close()},
    input(event) { store.setDraft(event.detail.value) },
    send() { this.setData({voiceError:''});return store.send() }, retry() { return this.data.vm.mode === 'memory' ? store.loadMemory() : this.data.vm.retrySubmission ? store.send() : store.refresh() },
    refresh() { return store.refresh({refreshProducts:true}) }, cancel() { return store.cancel() }, handoff() { return store.handoff() },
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
