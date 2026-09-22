const { request, uuid, uploadAudio } = require('../../utils/request')

Page({
  data: {
    budgets: [100, 200, 300, 500], budget: 200, purpose: 'SELF', avoidBitter: true,
    recording: false, transcribing: false, text: '', running: false, run: null, error: '', statusPending: false, ticketSubmitting: false
  },
  onLoad() {
    this.recorder = wx.getRecorderManager()
    this.recorder.onStop(async res => {
      this.setData({recording:false,transcribing:true})
      try { const result=await uploadAudio(res.tempFilePath);this.setData({text:result.transcript,error:'转写已填入输入框，请校对后点击获取推荐。'}) }
      catch(e){this.setData({error:e.message})}finally{this.setData({transcribing:false})}
    })
    this.recorder.onError(() => this.setData({recording:false,error:'无法录音，请授权麦克风或继续文字输入'}))
  },
  record() {
    if(this.data.transcribing || this.data.running)return
    if(this.data.recording){this.recorder.stop();return}
    this.setData({recording:true,error:''});this.recorder.start({duration:59000,sampleRate:16000,numberOfChannels:1,encodeBitRate:48000,format:'mp3'})
  },
  async showCitation(e) {
    try { const value=await request({url:`/api/v1/assistant/runs/${this.data.run.runId}/evidence/${e.currentTarget.dataset.key}`});wx.showModal({title:value.source_title,content:value.excerpt,showCancel:false}) }
    catch(e){wx.showModal({title:'引用不可用',content:e.message,showCancel:false})}
  },
  onShow() {
    this.visible = true
    const run = this.data.run
    if (run && ['QUEUED', 'RUNNING'].includes(run.status)) {
      this.setData({ running: true, error: '', statusPending: false })
      this.poll(run.runId)
    }
  },
  onHide() { if(this.data.recording)this.recorder.stop(); this.visible = false; this.pollGeneration = (this.pollGeneration || 0) + 1; this.stopPolling() },
  onUnload() { this.onHide() },
  stopPolling() { if (this.pollTimer) clearTimeout(this.pollTimer); this.pollTimer = null },
  viewProduct(e){wx.navigateTo({url:'/pages/product/index?sku='+e.currentTarget.dataset.sku})},
  chooseBudget(e) { this.setData({ budget: Number(e.currentTarget.dataset.value) }) },
  choosePurpose(e) { this.setData({ purpose: e.currentTarget.dataset.value }) },
  toggleBitter() { this.setData({ avoidBitter: !this.data.avoidBitter }) },
  inputText(e) { this.setData({ text: e.detail.value }) },
  async submit() {
    if (this.data.running) return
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
      this.pendingSubmission=null
      this.setData({ run })
      this.poll(run.runId)
    } catch (e) {
      if(e.code!=='NETWORK_ERROR')this.pendingSubmission=null
      this.setData({ running: false, error: e.message + (this.pendingSubmission?'再次点击将重试同一请求，不重复创建。':'') })
    }
  },
  async poll(runId) {
    this.stopPolling()
    if (!this.visible) return
    const generation = this.pollGeneration = (this.pollGeneration || 0) + 1
    try {
      const run = await request({ url: `/api/v1/assistant/runs/${runId}` })
      if (!this.visible || generation !== this.pollGeneration) return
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
      if (!this.visible || generation !== this.pollGeneration) return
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
