const {request}=require('../../utils/request')
Page({
  data:{budget:'300',recipient:'',taste:'',items:[],error:'',loading:false},
  onLoad(){this.search()},
  budget(e){this.setData({budget:e.detail.value})},recipient(e){this.setData({recipient:e.detail.value})},taste(e){this.setData({taste:e.detail.value})},
  async search(){const app=getApp(),amount=Number(this.data.budget);if(!Number.isFinite(amount)||amount<0)return this.setData({error:'请输入有效预算'});this.setData({loading:true,error:''});try{const params=`tenantId=${encodeURIComponent(app.globalData.tenantId)}&storeId=${encodeURIComponent(app.globalData.storeId)}&budgetMaxFen=${Math.round(amount*100)}&recipient=${encodeURIComponent(this.data.recipient)}&taste=${encodeURIComponent(this.data.taste)}`;this.setData({items:await request({url:'/api/v1/public/gift-recommendations?'+params})})}catch(e){this.setData({error:e.message})}finally{this.setData({loading:false})}},
  open(e){wx.navigateTo({url:'/pages/product/index?sku='+e.currentTarget.dataset.sku})}
})
