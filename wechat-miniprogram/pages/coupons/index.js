const {request}=require('../../utils/request')
const {scope,authenticated,couponView}=require('../../utils/benefits')
Page({
  data:{campaigns:[],coupons:[],visibleCoupons:[],filter:'AVAILABLE',availableCount:0,loading:false,claimingId:'',authenticated:false,error:''},
  onShow(){this.disposed=false;return this.load()},
  onHide(){this.disposed=true;this.sequence=(this.sequence||0)+1},onUnload(){this.onHide()},
  async load(){const seq=this.sequence=(this.sequence||0)+1,stamp=scope(),loggedIn=authenticated();
    if(this.stamp!==stamp)this.setData({campaigns:[],coupons:[],visibleCoupons:[],availableCount:0,claimingId:''});this.stamp=stamp;
    this.setData({authenticated:loggedIn,loading:loggedIn,error:''});if(!loggedIn)return;
    try{const [campaigns,coupons]=await Promise.all([request({url:'/api/v1/public/coupons?storeId='+getApp().globalData.storeId}),request({url:'/api/v1/me/coupons'})]);if(this.disposed||seq!==this.sequence||stamp!==scope())return;
      const rows=coupons.map(c=>couponView(c));this.setData({campaigns:campaigns.filter(c=>Number(c.points_cost||0)===0).map(c=>couponView(c)),coupons:rows,availableCount:rows.filter(c=>c.usable).length});this.applyFilter()
    }catch(e){if(seq===this.sequence&&stamp===scope())this.setData({error:e.message})}finally{if(seq===this.sequence)this.setData({loading:false})}},
  applyFilter(){this.setData({visibleCoupons:this.data.coupons.filter(c=>this.data.filter==='AVAILABLE'?c.usable:!c.usable)})},
  filter(e){this.setData({filter:e.currentTarget.dataset.value});this.applyFilter()},
  async claim(e){if(this.data.claimingId||!authenticated())return;if(this.stamp!==scope())return this.load();const id=e.currentTarget.dataset.id,c=this.data.campaigns.find(x=>x.id===id);if(!c||c.owned||c.cost>0||c.ended)return;
    const stamp=scope();this.setData({claimingId:id,error:''});try{const result=await request({url:'/api/v1/me/coupons/'+id+'/claim',method:'POST'});if(this.disposed||stamp!==scope())return;wx.showToast({title:result.replayed?'优惠券已在券包':'领取成功'});await this.load()}catch(e){if(stamp===scope())this.setData({error:e.message})}finally{if(stamp===scope())this.setData({claimingId:''})}},
  points(){wx.navigateTo({url:'/pages/points/index'})},shop(){wx.switchTab({url:'/pages/store/index'})},login(){wx.switchTab({url:'/pages/profile/index'})}
})
