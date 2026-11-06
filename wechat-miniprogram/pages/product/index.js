const {request,uuid}=require('../../utils/request');const {confirm}=require('../../utils/format')
const {store:agentStore}=require('../../utils/customer-agent-store')
const {marketing}=require('../../utils/marketing')
const {visual,reducedMotion}=require('../../utils/presentation')
Page({
 data:{product:null,quantity:1,error:'',busy:false,marketingInvalid:false,reduced:false},
 async onLoad(options){this.sku=options.sku;this.marketingTouch=options.marketingTouchId;const draft=options.agentDraft?agentStore.takeOrderDraft(options.agentDraft,this.sku):null;if(draft)this.setData({quantity:draft.quantity});await this.load()},
 onShow(){this.setData({reduced:reducedMotion()});if(this.stamp&&this.stamp!==marketing.sync()){this.pending=null;this.marketingTouch=null;this.setData({product:null,marketingInvalid:false});this.load()}},
 onUnload(){this.disposed=true},
 async load(){const app=getApp(),stamp=marketing.sync();this.stamp=stamp
   try{const product=await request({url:'/api/v1/public/products/'+encodeURIComponent(this.sku)+'?tenantId='+encodeURIComponent(app.globalData.tenantId)+'&storeId='+encodeURIComponent(app.globalData.storeId)});if(this.disposed||stamp!==marketing.sync())return;this.setData({product:product?visual(product):null,error:product?(product.available>0?'':'商品暂时缺货'): '商品已下架'});if(product?.productId)request({url:'/api/v1/me/browse-history/'+product.productId,method:'POST'}).catch(()=>{})}
   catch(e){if(!this.disposed&&stamp===marketing.sync())this.setData({error:e.message})}
 },
 quantity(e){if(this.data.busy)return;this.pending=null;const number=Math.floor(Number(e.detail.value)||1);this.setData({quantity:Math.max(1,Math.min(number,this.data.product?.available||99,99))})},
 step(e){this.quantity({detail:{value:this.data.quantity+Number(e.currentTarget.dataset.delta)}})},
 imageError(){this.setData({'product.image':this.data.product.fallbackImage})},
 cart(){wx.navigateTo({url:'/pages/cart/index'})},
 askAdviser(){if(!this.data.product)return;agentStore.setDraft('请根据门店资料，介绍「'+this.data.product.name+'」的特点、适用场景和使用建议。');wx.switchTab({url:'/pages/guide/index'})},
 async addCart(){if(!this.data.product||this.data.busy||this.data.product.available<1)return;const stamp=marketing.sync();this.setData({busy:true,error:''});try{const items=await request({url:'/api/v1/me/cart'});if(this.disposed||stamp!==marketing.sync())return;const quantity=(items.find(item=>item.sku_id===this.sku)?.quantity||0)+this.data.quantity;if(quantity>this.data.product.available||quantity>99)throw new Error('数量超过当前可售库存，请调整购物车');await request({url:'/api/v1/me/cart/'+this.sku,method:'PUT',data:{quantity}});if(this.disposed||stamp!==marketing.sync())return;const touch=items.every(item=>item.sku_id===this.sku)?marketing.getTouch(this.marketingTouch,'VIEW_PRODUCT',this.sku):null;wx.showToast({title:'已加入购物车'});wx.navigateTo({url:'/pages/cart/index'+(touch?'?marketingTouchId='+encodeURIComponent(touch):'')})}catch(e){if(!this.disposed&&stamp===marketing.sync())this.setData({error:e.message})}finally{if(!this.disposed)this.setData({busy:false})}},
 async favorite(){if(!this.data.product)return;try{await request({url:'/api/v1/me/favorites/'+this.data.product.productId,method:'PUT'});wx.showToast({title:'已收藏'})}catch(e){this.setData({error:e.message})}},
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
   await confirm('购买单已创建','订单 '+(order.orderNo||order.order_no)+'，请到店结算。');wx.switchTab({url:'/pages/orders/index'})
   }catch(e){if(!this.disposed&&stamp===marketing.sync())this.setData({error:e.message,marketingInvalid:e.code==='INVALID_MARKETING_TOUCH'});if(e.code!=='NETWORK_ERROR')this.pending=null}
   finally{if(!this.disposed)this.setData({busy:false})}
 },
 onShareAppMessage(){return {title:this.data.product?.name||'知茶智坊好茶',path:'/pages/product/index?sku='+this.sku}}
})
