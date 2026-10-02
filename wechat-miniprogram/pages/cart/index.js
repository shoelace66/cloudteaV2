const {request,uuid}=require('../../utils/request')
const {visual,reducedMotion}=require('../../utils/presentation')
const {marketing}=require('../../utils/marketing')
Page({
  data:{items:[],addresses:[],coupons:[],addressId:'',couponId:'',addressLabel:'',couponLabel:'不使用',totalFen:0,totalText:'0.00',discountText:'—',payableText:'—',quote:null,error:'',busy:false,editing:false,quoting:false,loading:false,reduced:false},
  onLoad(options={}){this.marketingTouch=options.marketingTouchId||null},
  scope(){const d=getApp().globalData;return [d.tenantId,d.storeId,d.accessToken||'',!!d.demoMode].join('|')},
  onShow(){this.disposed=false;this.setData({reduced:reducedMotion()});if(this.stamp&&this.stamp!==this.scope()){this.pending=null;this.marketingTouch=null;this.setData({items:[],addresses:[],coupons:[],addressId:'',couponId:'',quote:null})}return this.load()},
  onHide(){this.sequence=(this.sequence||0)+1;this.quoteSequence=(this.quoteSequence||0)+1;this.setData({loading:false,quoting:false})},
  onUnload(){this.disposed=true;this.onHide()},
  async load(){const seq=this.sequence=(this.sequence||0)+1,stamp=this.scope();this.stamp=stamp;this.setData({loading:true,error:''});try{
    const [items,addresses,coupons]=await Promise.all([request({url:'/api/v1/me/cart'}),request({url:'/api/v1/me/addresses'}),request({url:'/api/v1/me/coupons'})]);if(this.disposed||seq!==this.sequence||stamp!==this.scope())return;
    const usable=coupons.filter(c=>c.status==='AVAILABLE'&&Date.parse(c.ends_at)>Date.now()),selected=addresses.find(x=>x.id===this.data.addressId)||addresses.find(x=>x.is_default)||addresses[0],coupon=usable.find(x=>x.id===this.data.couponId);
    this.setData({items:items.map(visual),addresses,coupons:usable,addressId:selected?.id||'',addressLabel:selected?`${selected.recipient} · ${selected.province}${selected.city}${selected.detail}`:'请选择收货地址',couponId:coupon?.id||'',couponLabel:coupon?.name||'不使用',quote:null});this.total();await this.refreshQuote()
  }catch(e){if(seq===this.sequence&&stamp===this.scope())this.setData({error:e.message})}finally{if(seq===this.sequence)this.setData({loading:false})}},
  total(){const listedFen=this.data.items.reduce((n,i)=>n+i.price_fen*i.quantity,0),quote=this.data.quote,totalFen=quote?Math.max(listedFen,quote.subtotalFen??listedFen):listedFen;this.setData({totalFen,totalText:(totalFen/100).toFixed(2),discountText:quote?((totalFen-quote.totalFen)/100).toFixed(2):'—',payableText:quote?(quote.totalFen/100).toFixed(2):'—'})},
  quoteInput(){const input={items:this.data.items.map(i=>({skuId:i.sku_id,quantity:i.quantity})),addressId:this.data.addressId,couponId:this.data.couponId||null};const touch=this.marketingTouch&&input.items.length===1?marketing.getTouch(this.marketingTouch,'VIEW_PRODUCT',input.items[0].skuId):null;if(touch)input.marketingTouchId=touch;else this.marketingTouch=null;return input},
  async refreshQuote(){const seq=this.quoteSequence=(this.quoteSequence||0)+1,stamp=this.scope();this.setData({quote:null});this.total();if(!this.data.items.length||!this.data.addressId){this.setData({quoting:false});return}this.setData({quoting:true});try{const quote=await request({url:'/api/v1/orders/quote',method:'POST',data:this.quoteInput()});if(this.disposed||seq!==this.quoteSequence||stamp!==this.scope())return;this.setData({quote});this.total()}catch(e){if(seq===this.quoteSequence&&stamp===this.scope())this.setData({error:e.message})}finally{if(seq===this.quoteSequence)this.setData({quoting:false})}},
  selectAddress(e){if(this.data.busy||this.data.editing||this.pending)return;const x=this.data.addresses[e.detail.value];this.setData({addressId:x?.id||'',addressLabel:x?`${x.recipient} · ${x.province}${x.city}${x.detail}`:'请选择'});return this.refreshQuote()},
  selectCoupon(e){if(this.data.busy||this.data.editing||this.pending)return;const x=this.data.coupons[e.detail.value];this.setData({couponId:x?.id||'',couponLabel:x?.name||'不使用'});return this.refreshQuote()},
  clearCoupon(){if(this.data.busy||this.data.editing||this.pending)return;this.setData({couponId:'',couponLabel:'不使用'});return this.refreshQuote()},
  addAddress(){wx.navigateTo({url:'/pages/addresses/index'})},coupons(){wx.navigateTo({url:'/pages/coupons/index'})},shop(){wx.switchTab({url:'/pages/store/index'})},
  step(e){const item=this.data.items.find(i=>i.sku_id===e.currentTarget.dataset.sku);if(item)return this.change({currentTarget:e.currentTarget,detail:{value:item.quantity+Number(e.currentTarget.dataset.delta)}})},
  async remove(e){if(this.data.busy||this.data.editing||this.pending)return;return this.mutate(e.currentTarget.dataset.sku,0)},
  async change(e){if(this.data.busy||this.data.editing||this.pending)return;const item=this.data.items.find(i=>i.sku_id===e.currentTarget.dataset.sku),quantity=Number(e.detail.value);if(!item)return;if(!Number.isInteger(quantity)||quantity<1||quantity>Math.min(item.available,99)){this.setData({error:'数量需为 1 到可售库存之间的整数'});return}return this.mutate(item.sku_id,quantity)},
  async mutate(sku,quantity){const stamp=this.scope();this.setData({editing:true,error:''});try{await request({url:'/api/v1/me/cart/'+sku,method:quantity?'PUT':'DELETE',...(quantity?{data:{quantity}}:{})});if(stamp===this.scope()&&!this.disposed)await this.load()}catch(e){if(stamp===this.scope())this.setData({error:e.message})}finally{if(!this.disposed)this.setData({editing:false})}},
  imageError(e){const index=Number(e.currentTarget.dataset.index);if(this.data.items[index])this.setData({['items['+index+'].image']:this.data.items[index].fallbackImage})},
  async checkout(){if(this.data.busy||this.data.editing||this.data.quoting||!this.data.items.length)return;if(!this.data.addressId&&!this.pending)return this.setData({error:'请先添加收货地址'});
    const stamp=this.scope();this.setData({busy:true,error:''});try{if(!this.pending){const quote=await request({url:'/api/v1/orders/quote',method:'POST',data:this.quoteInput()});if(this.disposed||stamp!==this.scope())return;this.setData({quote});this.total();
      const ok=await new Promise(resolve=>wx.showModal({title:'微信支付演示',content:'应付 ¥'+(quote.totalFen/100).toFixed(2)+'。这是一笔模拟交易，不产生真实扣款。',success:r=>resolve(r.confirm),fail:()=>resolve(false)}));if(!ok||this.disposed||stamp!==this.scope())return;
      this.pending={key:uuid(),body:{quoteId:quote.quoteId,paymentMode:'DEMO',deliveryMode:'EXPRESS'}};}
      const order=await request({url:'/api/v1/orders',method:'POST',header:{'Idempotency-Key':this.pending.key},data:this.pending.body});if(this.disposed||stamp!==this.scope())return;this.pending={orderId:order.id,paymentKey:this.pending.paymentKey||uuid(),...this.pending};
      await request({url:`/api/v1/orders/${order.id}/demo-payment`,method:'POST',header:{'Idempotency-Key':this.pending.paymentKey},data:{outcome:'SUCCESS'}});if(this.disposed||stamp!==this.scope())return;this.pending=null;
      await Promise.all(this.data.items.map(i=>request({url:'/api/v1/me/cart/'+i.sku_id,method:'DELETE'})));if(this.disposed||stamp!==this.scope())return;
      wx.showToast({title:'模拟支付成功'});wx.switchTab({url:'/pages/orders/index'});
    }catch(e){if(stamp===this.scope())this.setData({error:e.message});if(e.code!=='NETWORK_ERROR'&&!(e.status>=500))this.pending=null}finally{if(!this.disposed)this.setData({busy:false})}},
})
