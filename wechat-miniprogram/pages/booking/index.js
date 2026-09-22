const { request, uuid } = require('../../utils/request')

Page({
  data: { slots: [], bookings: [], selected: '', partySize: 1, loading: true, submitting: false, submitKey: '', error: '' },
  onShow() { return this.load() },
  async load() {
    this.setData({loading:true,error:''})
    try {
      const [slots,bookings] = await Promise.all([request({ url: '/api/v1/bookings/slots' }),request({url:'/api/v1/me/bookings'})])
      const {decorate}=require('../../utils/format');this.setData({ slots:decorate(slots), bookings:decorate(bookings), selected: slots[0]?.id || '' })
    } catch (e) { this.setData({ error: e.message }) }
    finally { this.setData({ loading: false }) }
  },
  select(e) { this.setData({ selected: e.currentTarget.dataset.id, submitKey: '' }) },
  async cancel(e){try{await request({url:`/api/v1/bookings/${e.currentTarget.dataset.id}/cancel`,method:'POST'});wx.showToast({title:'预约已取消'});this.load()}catch(err){wx.showToast({title:err.message,icon:'none'})}},
  changeSize(e) { this.setData({ partySize: Number(e.detail.value) + 1, submitKey: '' }) },
  async submit() {
    if (!this.data.selected || this.data.submitting) return
    const key = this.data.submitKey || uuid()
    this.setData({ submitting: true, submitKey: key })
    try {
      const booking = await request({
        url: '/api/v1/bookings', method: 'POST',
        data: { slotId: this.data.selected, partySize: this.data.partySize },
        header: { 'Idempotency-Key': key }
      })
      wx.showModal({ title: '预约已确认', content: `预约号：${booking.id}`, showCancel: false, success: () => wx.navigateBack() })
    } catch (e) {
      wx.showToast({ title: e.message, icon: 'none' })
    } finally {
      this.setData({ submitting: false })
    }
  }
})
