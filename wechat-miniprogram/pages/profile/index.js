const {request}=require('../../utils/request')
const {reducedMotion}=require('../../utils/presentation')
Page({
 data:{demo:false,loggedIn:false,error:'',bookings:0,orders:0,preferences:0,username:'',password:'',passwordOpen:false,loginBusy:false,loginSuccess:false,reduced:false,profile:null,membership:null,couponCount:0,pendingOrders:0,shippingOrders:0},
 onShow(){if(typeof this.getTabBar==='function')this.getTabBar()?.syncSelected();const {demoMode,accessToken}=getApp().globalData;this.setData({demo:demoMode,loggedIn:!!accessToken,reduced:reducedMotion()});return this.load()},
 onHide(){clearTimeout(this.loginTimer);this.setData({loginSuccess:false,password:''})},
 onUnload(){this.onHide();this.loadGeneration=(this.loadGeneration||0)+1},
 success(){if(reducedMotion())return;this.setData({loginSuccess:true});clearTimeout(this.loginTimer);this.loginTimer=setTimeout(()=>this.setData({loginSuccess:false}),600)},
 async login(){if(this.data.loginBusy)return;this.setData({loginBusy:true,error:''});try{await getApp().login();this.success();await this.onShow()}catch(error){this.setData({error:error.message||'微信登录失败'})}finally{this.setData({loginBusy:false})}},
 togglePassword(){this.setData({passwordOpen:!this.data.passwordOpen,password:''})},
 inputUsername(e){this.setData({username:e.detail.value})},inputPassword(e){this.setData({password:e.detail.value})},
 async passwordLogin(){if(this.data.loginBusy)return;this.setData({loginBusy:true,error:''});try{const app=getApp(),session=await request({url:'/api/v1/public/customer-login',method:'POST',data:{username:this.data.username,password:this.data.password,storeId:app.globalData.storeId}});wx.setStorageSync('cloudtea-session',session);Object.assign(app.globalData,{accessToken:session.accessToken,tenantId:session.tenantId,storeId:session.storeId,scopeVersion:session.scopeVersion});app.resetCustomerAgent();this.setData({password:'',passwordOpen:false});this.success();await this.onShow()}catch(e){this.setData({error:e.message})}finally{this.setData({loginBusy:false})}},
 async logout(){try{await request({url:'/api/v1/auth/logout',method:'POST'})}catch(_){/* Clear local credentials even offline. */}finally{getApp().globalData.accessToken='';if(getApp().resetCustomerAgent)getApp().resetCustomerAgent();wx.removeStorageSync('cloudtea-session');await this.onShow()}},
 async load(){const generation=this.loadGeneration=(this.loadGeneration||0)+1;
   if(!this.data.loggedIn&&!this.data.demo){this.setData({bookings:0,orders:0,preferences:0,profile:null,membership:null,couponCount:0,pendingOrders:0,shippingOrders:0,error:''});return}
   try{const [bookings,orders,preferences]=await Promise.all([request({url:'/api/v1/me/bookings'}),request({url:'/api/v1/orders'}),request({url:'/api/v1/me/preferences'})]);if(generation!==this.loadGeneration)return;
     this.setData({bookings:bookings.length,orders:orders.length,preferences:preferences.filter(item=>item.active).length,pendingOrders:orders.filter(item=>item.payment_status==='PENDING').length,shippingOrders:orders.filter(item=>item.fulfillment_status==='SHIPPED').length,error:''});
     const assets=await Promise.allSettled([request({url:'/api/v1/me/profile'}),request({url:'/api/v1/me/membership'}),request({url:'/api/v1/me/coupons'})]);if(generation!==this.loadGeneration)return;
     this.setData({profile:assets[0].status==='fulfilled'?assets[0].value:null,membership:assets[1].status==='fulfilled'?assets[1].value:null,couponCount:assets[2].status==='fulfilled'?assets[2].value.filter(item=>item.status==='AVAILABLE'&&Date.parse(item.ends_at)>Date.now()).length:0})
   }catch(error){if(generation===this.loadGeneration)this.setData({error:error.message})}
 },
 goBookings(){wx.navigateTo({url:'/pages/booking/index'})},goOrders(event){getApp().globalData.orderEntryFilter=event?.currentTarget?.dataset?.filter||'ALL';wx.switchTab({url:'/pages/orders/index'})},goPreferences(){wx.navigateTo({url:'/pages/preferences/index'})},goTickets(){wx.navigateTo({url:'/pages/tickets/index'})},goAccountLink(){wx.navigateTo({url:'/pages/account-link/index'})},goCart(){wx.navigateTo({url:'/pages/cart/index'})},goCabinet(){wx.navigateTo({url:'/pages/cabinet/index'})},goCoupons(){wx.navigateTo({url:'/pages/coupons/index'})},goAddresses(){wx.navigateTo({url:'/pages/addresses/index'})},goComplaints(){wx.navigateTo({url:'/pages/complaints/index'})},goPersonal(){wx.navigateTo({url:'/pages/personal/index'})}
})
