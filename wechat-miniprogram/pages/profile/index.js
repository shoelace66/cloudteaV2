const {request}=require('../../utils/request')
const {confirm}=require('../../utils/format')
Page({data:{demo:false,loggedIn:false,isStaff:false,actorId:'',loginCode:'',error:'',bookings:0,orders:0,preferences:0},
 onShow(){this.setData({demo:getApp().globalData.demoMode,loggedIn:!!getApp().globalData.accessToken});return this.load()},
 async login(){try{await getApp().login();await this.onShow();this.setData({error:''})}catch(e){this.setData({error:e.message||'微信登录失败'})}},
 async logout(){try{await request({url:'/api/v1/auth/logout',method:'POST'})}finally{getApp().globalData.accessToken='';wx.removeStorageSync('cloudtea-session');this.onShow()}},
 inputCode(e){this.setData({loginCode:e.detail.value.toUpperCase()})},
 async approveLogin(){if(!(await confirm('确认本人电脑登录',`只确认本人电脑显示的登录码：${this.data.loginCode}`)).confirm)return;try{await request({url:'/api/v1/auth/web-login/approve',method:'POST',actor:'owner',data:{code:this.data.loginCode}});wx.showToast({title:'已确认，请返回电脑'})}catch(e){this.setData({error:e.message})}},
 async load(){try{const [b,o,p,me]=await Promise.all([request({url:'/api/v1/me/bookings'}),request({url:'/api/v1/orders'}),request({url:'/api/v1/me/preferences'}),request({url:'/api/v1/auth/me'})]);this.setData({bookings:b.length,orders:o.length,preferences:p.filter(x=>x.active).length,actorId:me.actorId,isStaff:me.roles.includes('STAFF')||me.roles.includes('OWNER'),error:''})}catch(e){this.setData({error:e.message})}},
 copyAccount(){wx.setClipboardData({data:this.data.actorId})},
 goBookings(){wx.navigateTo({url:'/pages/booking/index'})},goOrders(){wx.navigateTo({url:'/pages/orders/index'})},goPreferences(){wx.navigateTo({url:'/pages/preferences/index'})},goJoin(){wx.navigateTo({url:'/pages/staff-join/index'})},goStaff(){wx.navigateTo({url:'/pages/staff/index'})},goTickets(){wx.navigateTo({url:'/pages/tickets/index'})}
})
