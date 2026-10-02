const {request}=require('../../utils/request')
const {scope,authenticated,membershipView}=require('../../utils/benefits')
Page({
  data:{membership:null,authenticated:false,loading:false,error:''},
  onShow(){this.disposed=false;return this.load()},onHide(){this.disposed=true;this.sequence=(this.sequence||0)+1},onUnload(){this.onHide()},
  async load(){const seq=this.sequence=(this.sequence||0)+1,stamp=scope(),loggedIn=authenticated();if(this.stamp!==stamp)this.setData({membership:null});this.stamp=stamp;this.setData({authenticated:loggedIn,loading:loggedIn,error:''});if(!loggedIn)return;
    try{const m=await request({url:'/api/v1/me/membership'});if(!this.disposed&&seq===this.sequence&&stamp===scope())this.setData({membership:membershipView(m)})}catch(e){if(seq===this.sequence&&stamp===scope())this.setData({error:e.message})}finally{if(seq===this.sequence)this.setData({loading:false})}},
  points(){wx.navigateTo({url:'/pages/points/index'})},coupons(){wx.navigateTo({url:'/pages/coupons/index'})},login(){wx.switchTab({url:'/pages/profile/index'})}
})
