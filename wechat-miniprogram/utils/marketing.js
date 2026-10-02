const {request,uuid}=require('./request')
function createMarketing(deps) {
  let scope='',sessionId='',touches=new Map(),pending=[]
  const current=()=>{const d=deps.getApp().globalData;return [d.tenantId,d.storeId,d.accessToken||'',d.demoMode?'demo':''].join('|')}
  function sync(){const value=current();if(value!==scope){scope=value;sessionId=deps.uuid();touches.clear();pending=[]}return value}
  function absolute(path){return path&&path.startsWith('/api/')?deps.getApp().globalData.apiBaseUrl+path:path}
  async function list(){const stamp=sync(),store=deps.getApp().globalData.storeId
    const result=await deps.request({url:'/api/v1/public/promotions?storeId='+encodeURIComponent(store)})
    if(stamp!==sync())return null
    return result.items.map(p=>({...p,imageUrl:absolute(p.imageUrl),priceText:(p.priceFen/100).toFixed(2)}))
  }
  async function detail(campaign,store){const stamp=sync()
    if(store!==deps.getApp().globalData.storeId)throw {code:'STORE_CHANGED',message:'此推广属于另一门店，请返回当前门店查看商品'}
    const result=await deps.request({url:'/api/v1/public/promotions/'+encodeURIComponent(campaign)+'?storeId='+encodeURIComponent(store)})
    if(stamp!==sync())throw {code:'STORE_CHANGED',message:'门店已切换，请返回门店首页'}
    return {...result,imageUrl:absolute(result.imageUrl),shareImage:absolute(result.shareImage),priceText:(result.priceFen/100).toFixed(2)}
  }
  async function event(promotion,type){const stamp=sync();pending=pending.filter(p=>Date.now()-p.at<540000)
    const item={at:Date.now(),eventId:deps.uuid(),sessionId,type,displayToken:promotion.displayToken};pending.push(item);if(pending.length>20)pending.shift()
    const batch=[...pending]
    try{await deps.request({url:'/api/v1/public/marketing/events',method:'POST',data:{events:batch.map(({at,...value})=>value)}})
      if(stamp===sync()){const sent=new Set(batch.map(v=>v.eventId));pending=pending.filter(v=>!sent.has(v.eventId))}}
    catch{/* Keep stable event IDs for the next bounded retry; analytics never interrupts shopping. */}
  }
  async function touch(promotion,action){const stamp=sync()
    const result=await deps.request({url:'/api/v1/marketing/touches',method:'POST',header:{'Idempotency-Key':deps.uuid()},data:{displayToken:promotion.displayToken,action}})
    if(stamp!==sync())throw {code:'STORE_CHANGED',message:'登录或门店已变化，请重新打开推广'}
    touches.set(result.id,{...result,scope:stamp,action});return result.id
  }
  function getTouch(id,action,sku){sync();const value=touches.get(id),expiresAt=Date.parse(value?.expiresAt);if(!value||value.scope!==scope||value.action!==action||!Number.isFinite(expiresAt)||expiresAt<=Date.now()||(sku&&value.skuId!==sku))return null;return value.id}
  function removeTouch(id){touches.delete(id)}
  return {sync,list,detail,event,touch,getTouch,removeTouch,absolute,reset(){scope='';sync()}}
}
const marketing=createMarketing({request,uuid,getApp:()=>getApp()})
module.exports={marketing,createMarketing}
