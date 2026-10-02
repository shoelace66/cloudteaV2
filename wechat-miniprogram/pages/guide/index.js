const { request, uuid } = require('../../utils/request')
const {voice}=require('../../utils/voice-input')
const {store:agentStore}=require('../../utils/customer-agent-store')
const {reducedMotion,visual}=require('../../utils/presentation')

Page({
  data: {
    budgets: [100, 200, 300, 500], budget: 200, purpose: 'SELF', avoidBitter: true,
    mode:'chat',reduced:false,keyboardOpen:false,voiceNotice:'',recording: false, transcribing: false, text: '', running: false, run: null, error: '', statusPending: false, ticketSubmitting: false
  },
  onLoad(){this.voiceId='finder-'+Date.now();this.keyboardListener=event=>{if(this.visible)this.setData({keyboardOpen:event.height>0})};if(wx.onKeyboardHeightChange)wx.onKeyboardHeightChange(this.keyboardListener)},
  switchMode(event){this.setData({mode:event.currentTarget.dataset.mode})},
  recognize(){wx.navigateTo({url:'/pages/recognize/index'})},
  cabinet(){wx.navigateTo({url:'/pages/cabinet/index'})},
  orders(){agentStore.setDraft('请查询我最近的订单状态。');this.setData({mode:'chat'})},
  record(){if(this.data.transcribing||this.data.running)return;if(this.data.recording){voice.stop(this.voiceId);return}this.setData({voiceNotice:''});voice.start({id:this.voiceId,scope:()=>agentStore.getState().scopeVersion,recording:value=>this.setData({recording:value}),busy:value=>this.setData({transcribing:value}),error:text=>this.setData({error:text}),success:text=>this.setData({text,voiceNotice:'转写已填入，请校对后获取推荐。'})})},
  async showCitation(e) {
    try { const value=await request({url:`/api/v1/assistant/runs/${this.data.run.runId}/evidence/${e.currentTarget.dataset.key}`});wx.showModal({title:value.source_title,content:value.excerpt,showCancel:false}) }
    catch(e){wx.showModal({title:'引用不可用',content:e.message,showCancel:false})}
  },
  onShow(){if(typeof this.getTabBar==='function')this.getTabBar()?.syncSelected();
    this.visible = true
    const state=agentStore.getState()
    if(this.guideScope!==undefined&&this.guideScope!==state.scopeVersion){this.pendingSubmission=null;this.pollGeneration=(this.pollGeneration||0)+1;this.stopPolling();this.setData({run:null,text:'',running:false,statusPending:false,error:''})}
    this.guideScope=state.scopeVersion
    this.setData({reduced:reducedMotion(),...(state.draft?{mode:'chat'}:{})})
    const run = this.data.run
    if (run && ['QUEUED', 'RUNNING'].includes(run.status)) {
      this.setData({ running: true, error: '', statusPending: false })
      this.poll(run.runId)
    }
  },
  onHide() { voice.cancel(this.voiceId);this.setData({recording:false,transcribing:false,keyboardOpen:false}); this.visible = false; this.pollGeneration = (this.pollGeneration || 0) + 1; this.stopPolling() },
  onUnload() { this.onHide();if(wx.offKeyboardHeightChange)wx.offKeyboardHeightChange(this.keyboardListener) },
  stopPolling() { if (this.pollTimer) clearTimeout(this.pollTimer); this.pollTimer = null },
  imageError(e){const index=Number(e.currentTarget.dataset.index),item=this.data.run?.result?.items[index];if(item)this.setData({[`run.result.items[${index}].image`]:item.fallbackImage})},
  viewProduct(e){wx.navigateTo({url:'/pages/product/index?sku='+e.currentTarget.dataset.sku})},
  chooseBudget(e) { this.setData({ budget: Number(e.currentTarget.dataset.value) }) },
  choosePurpose(e) { this.setData({ purpose: e.currentTarget.dataset.value }) },
  toggleBitter() { this.setData({ avoidBitter: !this.data.avoidBitter }) },
  inputText(e) { this.setData({ text: e.detail.value }) },
  async submit() {
    if (this.data.running) return
    const scope=agentStore.getState().scopeVersion
    const app = getApp(), id = this.pendingSubmission?.id || uuid()
    this.setData({ running: true, error: '', run: null, statusPending: false })
    const body = {
      schemaVersion: 'assistant-run-request.v1', storeId: app.globalData.storeId,
      conversationId: null, scene: 'GUIDE', clientMessageId: id,
      input: { text: this.data.text || '请根据我的条件推荐门店在售茶品', attachmentIds: [] },
      explicitDemand: {
        budgetMaxFen: this.data.budget * 100, budgetScope: 'TOTAL', purpose: this.data.purpose,
        quantity: 1, preferredTeaTypes: [], avoidTags: this.data.avoidBitter ? ['strong_bitterness'] : []
      },
      brewContext: null
    }
    const submission=this.pendingSubmission || {id,body};this.pendingSubmission=submission
    try {
      const run = await request({ url: '/api/v1/assistant/runs', method: 'POST', data: submission.body, header: { 'Idempotency-Key': id } })
      if(scope!==agentStore.getState().scopeVersion)return
      this.pendingSubmission=null
      this.setData({ run })
      this.poll(run.runId)
    } catch (e) {
      if(scope!==agentStore.getState().scopeVersion)return
      if(e.code!=='NETWORK_ERROR')this.pendingSubmission=null
      this.setData({ running: false, error: e.message + (this.pendingSubmission?'再次点击将重试同一请求，不重复创建。':'') })
    }
  },
  async poll(runId) {
    this.stopPolling()
    if (!this.visible) return
    const generation = this.pollGeneration = (this.pollGeneration || 0) + 1
    const scope=agentStore.getState().scopeVersion
    try {
      const run = await request({ url: `/api/v1/assistant/runs/${runId}` })
      if (!this.visible || generation !== this.pollGeneration || scope!==agentStore.getState().scopeVersion) return
      if(run.result?.items)run.result.items=run.result.items.map(visual)
      this.setData({ run })
      if (!['QUEUED', 'RUNNING'].includes(run.status)) {
        this.setData({ running: false, statusPending: false })
        return
      }
      const deadline = Date.parse(run.deadlineAt)
      if (Number.isFinite(deadline) && Date.now() > deadline + 5000) {
        this.setData({ running: false, statusPending: true, error: '状态待确认，请手动刷新原任务' })
        return
      }
      this.pollTimer = setTimeout(() => this.poll(runId), run.pollAfterMs || 1000)
    } catch (e) {
      if (!this.visible || generation !== this.pollGeneration || scope!==agentStore.getState().scopeVersion) return
      this.setData({ running: false, statusPending: true, error: `${e.message}；不会重复创建任务，可刷新原任务` })
    }
  },
  refresh() {
    if (!this.data.run?.runId || this.data.running) return
    this.setData({ running: true, error: '', statusPending: false })
    this.poll(this.data.run.runId)
  },
  async contact() {
    if (!this.data.run?.runId || this.data.ticketSubmitting) return
    this.setData({ ticketSubmitting: true })
    try {
      const ticket = await request({
        url: '/api/v1/service-tickets', method: 'POST',
        header: { 'Idempotency-Key': `ticket:${this.data.run.runId}` },
        data: { subject: 'AI 导购转人工', description: '顾客请求店员继续协助当前选茶任务。', sourceRunId: this.data.run.runId }
      })
      wx.showModal({ title: '服务请求已提交', content: `工单号：${ticket.id}`, showCancel: false })
    } catch (e) {
      wx.showToast({ title: e.message, icon: 'none' })
    } finally {
      this.setData({ ticketSubmitting: false })
    }
  }
})
