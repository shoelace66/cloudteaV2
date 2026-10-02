const {request}=require('../../utils/request')
const {marketing}=require('../../utils/marketing')
const {visual,reducedMotion}=require('../../utils/presentation')
Page({
  data:{loading:true,store:null,products:[],visibleProducts:[],discounts:[],query:'',category:'ALL',error:'',ordering:'',hero:null,newProducts:[],cartCount:0,addedSku:'',reduced:false,visible:false},
  onLoad(){this.load()},
  onShow(){if(typeof this.getTabBar==='function')this.getTabBar()?.syncSelected();this.setData({reduced:reducedMotion(),visible:true});if(this.stamp&&this.stamp!==marketing.sync())this.load();this.loadCartCount()},
  onHide(){clearTimeout(this.addedTimer);this.setData({visible:false,addedSku:''})},
  onUnload(){clearTimeout(this.addedTimer);this.disposed=true;this.sequence=(this.sequence||0)+1},
  onPullDownRefresh(){return this.load().finally(()=>wx.stopPullDownRefresh())},
  async load(){const app=getApp(),storeId=app.globalData.storeId,tenantId=app.globalData.tenantId,stamp=marketing.sync(),seq=this.sequence=(this.sequence||0)+1;this.stamp=stamp
    this.setData({loading:true,error:'',store:null,products:[],hero:null,newProducts:[]})
    const valid=()=>!this.disposed&&seq===this.sequence&&stamp===marketing.sync()
    const marketingLoad=marketing.list().then(items=>{if(valid()&&items)this.setData({hero:items.find(p=>p.slot==='HOME_HERO')||null,newProducts:items.filter(p=>p.slot==='HOME_NEW')})}).catch(()=>{})
    try{const [stores,products,discounts]=await Promise.all([request({url:'/api/v1/public/stores'}),request({url:'/api/v1/public/products?tenantId='+encodeURIComponent(tenantId)+'&storeId='+encodeURIComponent(storeId)}),request({url:'/api/v1/public/discounts?tenantId='+encodeURIComponent(tenantId)+'&storeId='+encodeURIComponent(storeId)})])
      if(valid()){this.setData({store:stores.find(s=>s.id===storeId)||null,products:products.map(visual),discounts});this.filterProducts()}
    }catch(e){if(valid())this.setData({error:e.message})}finally{if(valid())this.setData({loading:false})}
    await marketingLoad
  },
  openPromotion(e){if(this.stamp!==marketing.sync())return;marketing.event(e.detail,'CLICK');wx.navigateTo({url:e.detail.detailPath})},
  search(e){this.setData({query:e.detail.value});this.filterProducts()},
  category(e){this.setData({category:e.currentTarget.dataset.type});this.filterProducts()},
  filterProducts(){const q=this.data.query.trim().toLowerCase(),type=this.data.category;this.setData({visibleProducts:this.data.products.filter(p=>(type==='ALL'||p.productType===type)&&(!q||p.name.toLowerCase().includes(q)||p.teaType.toLowerCase().includes(q)))})},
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
  book(){wx.navigateTo({url:'/pages/booking/index'})},guide(){wx.switchTab({url:'/pages/guide/index'})},gifts(){wx.navigateTo({url:'/pages/gift/index'})},orders(){wx.switchTab({url:'/pages/orders/index'})},
  cart(){wx.navigateTo({url:'/pages/cart/index'})},
  async loadCartCount(){const app=getApp(),stamp=marketing.sync();if(!app.globalData.accessToken&&!app.globalData.demoMode){this.setData({cartCount:0});return}try{const items=await request({url:'/api/v1/me/cart'});if(!this.disposed&&stamp===marketing.sync())this.setData({cartCount:items.reduce((sum,item)=>sum+item.quantity,0)})}catch(_){if(stamp===marketing.sync())this.setData({cartCount:0})}},
  async add(e){if(this.data.ordering)return;const sku=e.currentTarget.dataset.sku,product=this.data.products.find(p=>p.skuId===sku),stamp=marketing.sync();if(!product)return;this.setData({ordering:sku,error:''});try{const items=await request({url:'/api/v1/me/cart'});if(this.disposed||stamp!==marketing.sync())return;const quantity=(items.find(item=>item.sku_id===sku)?.quantity||0)+1;if(quantity>product.available||quantity>99)throw new Error('购物车数量已达到可售上限');await request({url:'/api/v1/me/cart/'+sku,method:'PUT',data:{quantity}});if(this.disposed||stamp!==marketing.sync())return;this.setData({addedSku:sku});clearTimeout(this.addedTimer);this.addedTimer=setTimeout(()=>{if(!this.disposed)this.setData({addedSku:''})},750);await this.loadCartCount();wx.showToast({title:'已加入购物车'})}catch(error){if(!this.disposed&&stamp===marketing.sync())this.setData({error:error.message})}finally{if(!this.disposed)this.setData({ordering:''})}},
  imageError(e){const index=Number(e.currentTarget.dataset.index);if(this.data.visibleProducts[index])this.setData({['visibleProducts['+index+'].image']:this.data.visibleProducts[index].fallbackImage})},
  reserve(e){wx.navigateTo({url:'/pages/product/index?sku='+e.currentTarget.dataset.sku})},
  openLocation(){const s=this.data.store;if(!s||!s.latitude)return wx.showToast({title:'门店未配置坐标',icon:'none'});wx.openLocation({latitude:Number(s.latitude),longitude:Number(s.longitude),name:s.name,address:s.address})}
})
