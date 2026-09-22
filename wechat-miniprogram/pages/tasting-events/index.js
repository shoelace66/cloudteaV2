const { request, uuid } = require('../../utils/request')
const { date, status, confirm } = require('../../utils/format')

Page({
  data: { events: [], partySize: 1, loading: true, busy: '', error: '' },
  onShow() { this.load() },
  async load() {
    this.setData({ loading: true, error: '' })
    try { this.setData({ events: (await request({ url: '/api/v1/tasting-events' })).map(item => ({ ...item, startsText: date(item.starts_at), registrationText: status(item.registration_status), canRegister: new Date(item.starts_at).getTime() > Date.now() })) }) }
    catch (e) { this.setData({ error: e.message }) }
    finally { this.setData({ loading: false }) }
  },
  changeSize(e) { this.setData({ partySize: Number(e.detail.value) }) },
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
    if (this.data.busy) return
    const answer = await confirm('取消报名', '取消后名额可能分配给其他顾客，确认取消吗？')
    if (!answer.confirm) return
    this.setData({ busy: id })
    try { await request({ url: `/api/v1/tasting-registrations/${id}/cancel`, method: 'POST' }); wx.showToast({ title: '报名已取消' }); await this.load() }
    catch (err) { wx.showToast({ title: err.message, icon: 'none' }) }
    finally { this.setData({ busy: '' }) }
  }
})
