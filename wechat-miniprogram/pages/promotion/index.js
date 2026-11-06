const {marketing}=require('../../utils/marketing')
Page({
  data:{promotion:null,loading:true,busy:false,error:''},
  onLoad(options){this.campaign=options.campaignId;this.store=options.storeId||getApp().globalData.storeId;this.load();wx.showShareMenu({menus:['shareAppMessage','shareTimeline']})},
  onShow(){const stamp=marketing.sync();if(this.stamp&&this.stamp!==stamp){this.setData({promotion:null,error:'门店或登录已变化，请重新查看推广'});this.stamp=stamp}},
  onUnload(){this.disposed=true;this.sequence=(this.sequence||0)+1},
  onPullDownRefresh(){this.load().finally(()=>wx.stopPullDownRefresh())},
  async load(){const seq=this.sequence=(this.sequence||0)+1;this.stamp=marketing.sync();this.setData({loading:true,error:'',promotion:null})
    try{const value=await marketing.detail(this.campaign,this.store);if(!this.disposed&&seq===this.sequence)this.setData({promotion:value})}
    catch(e){if(!this.disposed&&seq===this.sequence)this.setData({error:e.message||'推广暂不可用'})}
    finally{if(!this.disposed&&seq===this.sequence)this.setData({loading:false})}
  },
  async go(event){const action=event.currentTarget.dataset.action;if(this.data.busy||!this.data.promotion)return
    this.setData({busy:true,error:''});try{
      if(!getApp().globalData.accessToken&&!getApp().globalData.demoMode){await getApp().login();await this.load();if(!this.data.promotion)return}
      const fresh=await marketing.detail(this.campaign,this.store);if(this.disposed)return;this.setData({promotion:fresh})
      if(action==='VIEW_PRODUCT'&&!fresh.purchaseEnabled)return
      let touch='';try{touch=await marketing.touch(fresh,action)}catch(e){if(e.code==='STORE_CHANGED')throw e}
      if(this.disposed)return;marketing.event(fresh,'CLICK')
      const path=action==='BOOK_TASTING'?'/pages/booking/index':'/pages/product/index?sku='+encodeURIComponent(fresh.skuId)
      wx.navigateTo({url:path+(path.includes('?')?'&':'?')+'marketingTouchId='+encodeURIComponent(touch)})
    }catch(e){if(!this.disposed)this.setData({error:e.message||'请稍后再试'})}finally{if(!this.disposed)this.setData({busy:false})}
  },
  home(){wx.switchTab({url:'/pages/store/index'})},
  onShareAppMessage(){return {title:this.data.promotion?.shareTitle||'知茶智坊门店上新',path:'/pages/promotion/index?campaignId='+encodeURIComponent(this.campaign)+'&storeId='+encodeURIComponent(this.store),imageUrl:this.data.promotion?.shareImage}},
  onShareTimeline(){return {title:this.data.promotion?.shareTitle||'知茶智坊门店上新',query:'campaignId='+encodeURIComponent(this.campaign)+'&storeId='+encodeURIComponent(this.store),imageUrl:this.data.promotion?.shareImage}}
})
