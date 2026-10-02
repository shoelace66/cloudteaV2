const {request}=require('../../utils/request')
const {date}=require('../../utils/format')
const couponNames={AVAILABLE:'可使用',LOCKED:'待付款订单占用',USED:'已使用',EXPIRED:'已过期'}
const pointNames={DEMO_SEED:'演示赠送积分',COUPON_EXCHANGE:'积分兑换优惠券',ORDER_FULFILLED:'确认收货赠分',REFUND_REVERSAL:'退款积分冲正'}
Page({
  data:{campaigns:[],coupons:[],membership:null,ledger:[],error:''},
  onShow(){this.load()},
  async load(){try{
    const storeId=getApp().globalData.storeId
    const [campaigns,coupons,membership,ledger]=await Promise.all([request({url:'/api/v1/public/coupons?storeId='+storeId}),request({url:'/api/v1/me/coupons'}),request({url:'/api/v1/me/membership'}),request({url:'/api/v1/me/points-ledger'})])
    this.setData({campaigns,coupons:coupons.map(c=>({...c,statusText:new Date(c.ends_at)<=new Date()?'已过期':couponNames[c.status]||c.status,endsText:new Date(c.ends_at).getFullYear()+"年"+date(c.ends_at)})),membership:{...membership,levelText:membership.level==='TEA_FRIEND'?'茶友':membership.level},ledger:ledger.map(l=>({...l,reasonText:pointNames[l.reason]||l.reason,createdText:date(l.created_at)})),error:''})
  }catch(e){this.setData({error:e.message})}},
  async claim(e){try{await request({url:'/api/v1/me/coupons/'+e.currentTarget.dataset.id+'/claim',method:'POST'});wx.showToast({title:'领取成功'});await this.load()}catch(x){this.setData({error:x.message})}}
})
