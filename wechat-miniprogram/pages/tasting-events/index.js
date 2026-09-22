const { request, uuid } = require('../../utils/request')

Page({
  data: { events: [], partySize: 1, loading: true, busy: '', error: '' },
  onShow() { this.load() },
  async load() {
    this.setData({ loading: true, error: '' })
    try { this.setData({ events: await request({ url: '/api/v1/tasting-events' }) }) }
    catch (e) { this.setData({ error: e.message }) }
    finally { this.setData({ loading: false }) }
  },
  changeSize(e) { this.setData({ partySize: Number(e.detail.value) + 1 }) },
  async register(e) {
    const id = e.currentTarget.dataset.id
    if (this.data.busy) return
    this.setData({ busy: id })
    try {
      const result = await request({
        url: `/api/v1/tasting-events/${id}/registrations`, method: 'POST',
        data: { partySize: this.data.partySize }, header: { 'Idempotency-Key': uuid() }
      })
      wx.showModal({ title: result.status === 'CONFIRMED' ? '报名成功' : '已进入候补', content: result.message, showCancel: false })
      await this.load()
    } catch (err) { wx.showToast({ title: err.message, icon: 'none' }) }
    finally { this.setData({ busy: '' }) }
  },
  async cancel(e) {
    const id = e.currentTarget.dataset.id
    try { await request({ url: `/api/v1/tasting-registrations/${id}/cancel`, method: 'POST' }); wx.showToast({ title: '报名已取消' }); await this.load() }
    catch (err) { wx.showToast({ title: err.message, icon: 'none' }) }
  }
})
