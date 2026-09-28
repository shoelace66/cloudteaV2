const {request}=require('../../utils/request')
const {marketing}=require('../../utils/marketing')
Page({
  data:{loading:true,store:null,products:[],error:'',ordering:'',hero:null,newProducts:[]},
  onLoad(){this.load()},
  onShow(){if(this.stamp&&this.stamp!==marketing.sync())this.load()},
  onUnload(){this.disposed=true;this.sequence=(this.sequence||0)+1},
  onPullDownRefresh(){return this.load().finally(()=>wx.stopPullDownRefresh())},
  async load(){const app=getApp(),storeId=app.globalData.storeId,tenantId=app.globalData.tenantId,stamp=marketing.sync(),seq=this.sequence=(this.sequence||0)+1;this.stamp=stamp
    this.setData({loading:true,error:'',store:null,products:[],hero:null,newProducts:[]})
    const valid=()=>!this.disposed&&seq===this.sequence&&stamp===marketing.sync()
    const marketingLoad=marketing.list().then(items=>{if(valid()&&items)this.setData({hero:items.find(p=>p.slot==='HOME_HERO')||null,newProducts:items.filter(p=>p.slot==='HOME_NEW')})}).catch(()=>{})
    try{const [stores,products]=await Promise.all([request({url:'/api/v1/public/stores'}),request({url:'/api/v1/public/products?tenantId='+encodeURIComponent(tenantId)+'&storeId='+encodeURIComponent(storeId)})])
      if(valid())this.setData({store:stores.find(s=>s.id===storeId)||null,products})
    }catch(e){if(valid())this.setData({error:e.message})}finally{if(valid())this.setData({loading:false})}
    await marketingLoad
  },
  openPromotion(e){if(this.stamp!==marketing.sync())return;marketing.event(e.detail,'CLICK');wx.navigateTo({url:e.detail.detailPath})},
  async chooseStore(){
    try{
      const stores=await request({url:'/api/v1/public/stores'})
      if(!stores.length)throw new Error('暂无可选门店')
      const choice=await new Promise((resolve,reject)=>wx.showActionSheet({itemList:stores.map(s=>s.name),success:resolve,fail:reject}))
      const selected=stores[choice.tapIndex],app=getApp()
      if(!selected||selected.id===app.globalData.storeId)return
      if(app.globalData.accessToken)await app.switchStore(selected.id)
      else {app.globalData.storeId=selected.id;app.globalData.tenantId=selected.tenant_id;app.resetCustomerAgent()}
      await this.load()
    }catch(error){if(error.message)this.setData({error:error.message})}
  },
  book(){wx.navigateTo({url:'/pages/booking/index'})},guide(){wx.switchTab({url:'/pages/guide/index'})},orders(){wx.navigateTo({url:'/pages/orders/index'})},
  reserve(e){wx.navigateTo({url:'/pages/product/index?sku='+e.currentTarget.dataset.sku})},
  openLocation(){const s=this.data.store;if(!s||!s.latitude)return wx.showToast({title:'门店未配置坐标',icon:'none'});wx.openLocation({latitude:Number(s.latitude),longitude:Number(s.longitude),name:s.name,address:s.address})}
})
