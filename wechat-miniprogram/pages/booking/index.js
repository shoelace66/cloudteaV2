const { request, uuid } = require('../../utils/request')
const {marketing}=require('../../utils/marketing')

Page({
  data: { slots: [], bookings: [], selected: '', partySize: 1, loading: true, submitting: false, submitKey: '', error: '' },
  onLoad(options){this.marketingTouch=options.marketingTouchId},
  onShow() { const stamp=marketing.sync();if(this.stamp&&this.stamp!==stamp){this.marketingTouch=null;this.setData({submitKey:'',slots:[],bookings:[],selected:'',marketingInvalid:false})}this.stamp=stamp;return this.load() },
  onUnload(){this.disposed=true},
  removeMarketing(){marketing.removeTouch(this.marketingTouch);this.marketingTouch=null;this.setData({submitKey:'',marketingInvalid:false,error:'已移除过期推广来源，可重新提交预约'})},
  async load() {
    const stamp=marketing.sync(),seq=this.sequence=(this.sequence||0)+1
    this.setData({loading:true,error:''})
    try {
      const [slots,bookings] = await Promise.all([request({ url: '/api/v1/bookings/slots' }),request({url:'/api/v1/me/bookings'})])
      if(this.disposed||stamp!==marketing.sync()||seq!==this.sequence)return
      const {decorate}=require('../../utils/format');this.setData({ slots:decorate(slots), bookings:decorate(bookings), selected: slots[0]?.id || '' })
    } catch (e) { if(!this.disposed&&stamp===marketing.sync())this.setData({ error: e.message }) }
    finally { if(!this.disposed&&stamp===marketing.sync())this.setData({ loading: false }) }
  },
  select(e) { this.setData({ selected: e.currentTarget.dataset.id, submitKey: '' }) },
  async cancel(e){try{await request({url:`/api/v1/bookings/${e.currentTarget.dataset.id}/cancel`,method:'POST'});wx.showToast({title:'预约已取消'});this.load()}catch(err){wx.showToast({title:err.message,icon:'none'})}},
  changeSize(e) { this.setData({ partySize: Number(e.detail.value) + 1, submitKey: '' }) },
  async submit() {
    if (!this.data.selected || this.data.submitting) return
    const key = this.data.submitKey || uuid()
    const stamp=marketing.sync()
    this.setData({ submitting: true, submitKey: key })
    try {
      const data={slotId:this.data.selected,partySize:this.data.partySize},touch=marketing.getTouch(this.marketingTouch,'BOOK_TASTING')
      if(touch)data.marketingTouchId=touch
      const booking = await request({
        url: '/api/v1/bookings', method: 'POST',
        data,
        header: { 'Idempotency-Key': key }
      })
      if(!this.disposed&&stamp===marketing.sync())wx.showModal({ title: '预约已确认', content: `预约号：${booking.id}`, showCancel: false, success: () => wx.navigateBack() })
    } catch (e) {
      if(!this.disposed&&stamp===marketing.sync()){this.setData({error:e.message,marketingInvalid:e.code==='INVALID_MARKETING_TOUCH'});wx.showToast({ title: e.message, icon: 'none' })}
    } finally {
      if(!this.disposed)this.setData({ submitting: false })
    }
  }
})
