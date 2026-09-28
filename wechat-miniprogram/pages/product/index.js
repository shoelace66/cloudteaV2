const {request,uuid}=require('../../utils/request');const {confirm}=require('../../utils/format')
const {store:agentStore}=require('../../utils/customer-agent-store')
const {marketing}=require('../../utils/marketing')
Page({
 data:{product:null,quantity:1,error:'',busy:false,marketingInvalid:false},
 async onLoad(options){this.sku=options.sku;this.marketingTouch=options.marketingTouchId;const draft=options.agentDraft?agentStore.takeOrderDraft(options.agentDraft,this.sku):null;if(draft)this.setData({quantity:draft.quantity});await this.load()},
 onShow(){if(this.stamp&&this.stamp!==marketing.sync()){this.pending=null;this.marketingTouch=null;this.setData({product:null,marketingInvalid:false});this.load()}},
 onUnload(){this.disposed=true},
 async load(){const app=getApp(),stamp=marketing.sync();this.stamp=stamp
   try{const product=await request({url:'/api/v1/public/products/'+encodeURIComponent(this.sku)+'?tenantId='+encodeURIComponent(app.globalData.tenantId)+'&storeId='+encodeURIComponent(app.globalData.storeId)});if(this.disposed||stamp!==marketing.sync())return;this.setData({product:product||null,error:product?(product.available>0?'':'商品暂时缺货'): '商品已下架'})}
   catch(e){if(!this.disposed&&stamp===marketing.sync())this.setData({error:e.message})}
 },
 quantity(e){if(this.data.busy)return;this.pending=null;this.setData({quantity:Number(e.detail.value)||1})},
 removeMarketing(){marketing.removeTouch(this.marketingTouch);this.marketingTouch=null;this.pending=null;this.setData({marketingInvalid:false,error:'已移除过期推广来源，可重新确认价格下单'})},
 async buy(){if(this.data.busy||!this.data.product||this.data.product.available<=0)return;const stamp=marketing.sync();this.setData({busy:true,error:''})
   try{if(!this.pending){const data={items:[{skuId:this.sku,quantity:this.data.quantity}]};const touch=marketing.getTouch(this.marketingTouch,'VIEW_PRODUCT',this.sku);if(touch)data.marketingTouchId=touch
     const quote=await request({url:'/api/v1/orders/quote',method:'POST',data});if(this.disposed||stamp!==marketing.sync())return
     const decision=await confirm('确认到店购买',this.data.product.name+' × '+this.data.quantity+'，合计 ¥'+(quote.totalFen/100).toFixed(2)+'。下单后保留库存 30 分钟，到店完成结算。')
     if(!decision.confirm||this.disposed||stamp!==marketing.sync())return
     this.pending={key:uuid(),body:{quoteId:quote.quoteId,paymentMode:getApp().globalData.demoMode?'DEMO':'EXTERNAL_CASHIER'}}
   }
   const order=await request({url:'/api/v1/orders',method:'POST',header:{'Idempotency-Key':this.pending.key},data:this.pending.body});this.pending=null
   if(this.disposed||stamp!==marketing.sync())return
   await confirm('购买单已创建','订单 '+(order.orderNo||order.order_no)+'，请到店结算。');wx.navigateTo({url:'/pages/orders/index'})
   }catch(e){if(!this.disposed&&stamp===marketing.sync())this.setData({error:e.message,marketingInvalid:e.code==='INVALID_MARKETING_TOUCH'});if(e.code!=='NETWORK_ERROR')this.pending=null}
   finally{if(!this.disposed)this.setData({busy:false})}
 },
 onShareAppMessage(){return {title:this.data.product?.name||'云茶社好茶',path:'/pages/product/index?sku='+this.sku}}
})
