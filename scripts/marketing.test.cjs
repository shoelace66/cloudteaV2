const test=require('node:test'),assert=require('node:assert/strict'),fs=require('node:fs'),path=require('node:path'),vm=require('node:vm')
const root=path.resolve(__dirname,'../wechat-miniprogram')
const {createMarketing}=require(path.join(root,'utils/marketing'))
const deferred=()=>{let resolve;const promise=new Promise(r=>resolve=r);return {promise,resolve}}
function harness(respond){
  const app={globalData:{tenantId:'t',storeId:'a',accessToken:'alice',apiBaseUrl:'http://localhost'}},calls=[];let seq=0
  const marketing=createMarketing({getApp:()=>app,uuid:()=> 'id-'+(++seq),request:async input=>{calls.push(structuredClone(input));return respond(input)}})
  return {app,calls,marketing}
}
test('a late promotion response from the former store is discarded',async()=>{
  const wait=deferred(),h=harness(()=>wait.promise);const reading=h.marketing.list();h.app.globalData.storeId='b'
  wait.resolve({items:[{campaignId:'old',priceFen:100,imageUrl:'/api/old'}]});assert.equal(await reading,null)
})
test('signed events retry with stable event IDs without blocking a customer action',async()=>{
  let fail=true;const h=harness(()=>{if(fail)throw Error('offline');return {accepted:2}})
  await h.marketing.event({displayToken:'signed'},'IMPRESSION');fail=false
  await h.marketing.event({displayToken:'signed'},'CLICK')
  assert.equal(h.calls[0].data.events[0].eventId,h.calls[1].data.events[0].eventId);assert.equal(h.calls[1].data.events.length,2)
})
test('touches cannot cross users, stores, actions, SKU or expiry',async()=>{
  const h=harness(()=>({id:'touch',skuId:'sku',expiresAt:new Date(Date.now()+60000).toISOString()}));await h.marketing.touch({displayToken:'signed'},'VIEW_PRODUCT')
  assert.equal(h.marketing.getTouch('touch','VIEW_PRODUCT','sku'),'touch');assert.equal(h.marketing.getTouch('touch','BOOK_TASTING'),null)
  assert.equal(h.marketing.getTouch('touch','VIEW_PRODUCT','other'),null)
  h.app.globalData.accessToken='bob';assert.equal(h.marketing.getTouch('touch','VIEW_PRODUCT','sku'),null)
})
test('touch response arriving after a store switch is rejected instead of repopulating attribution',async()=>{
  const wait=deferred(),h=harness(()=>wait.promise);const reading=h.marketing.touch({displayToken:'signed'},'VIEW_PRODUCT');h.app.globalData.storeId='b'
  wait.resolve({id:'old',skuId:'sku',expiresAt:new Date(Date.now()+60000).toISOString()});await assert.rejects(reading,e=>e.code==='STORE_CHANGED')
  assert.equal(h.marketing.getTouch('old','VIEW_PRODUCT','sku'),null)
})
test('home keeps catalog available when promotions fail and selects the matching store',async()=>{
  let def;const app={globalData:{tenantId:'tenant',storeId:'chosen'}},marketing={sync:()=>app.globalData.storeId,list:async()=>{throw Error('promotion unavailable')}}
  vm.runInNewContext(fs.readFileSync(path.join(root,'pages/store/index.js'),'utf8'),{Page:p=>def=p,getApp:()=>app,wx:{},require:name=>name.endsWith('marketing')?{marketing}:{request:async input=>input.url.endsWith('/stores')?[{id:'first',name:'wrong'},{id:'chosen',name:'right'}]:[{skuId:'sku'}]}})
  const page={...def,data:{...def.data},setData(p){Object.assign(this.data,p)}};await page.load()
  assert.equal(page.data.store.name,'right');assert.equal(page.data.products.length,1);assert.equal(page.data.hero,null);assert.equal(page.data.error,'')
})
test('home ignores old store product and promotion responses during overlapping loads',async()=>{
  const older=deferred();let def;const app={globalData:{tenantId:'t',storeId:'a'}}
  vm.runInNewContext(fs.readFileSync(path.join(root,'pages/store/index.js'),'utf8'),{Page:p=>def=p,getApp:()=>app,wx:{},require:name=>name.endsWith('marketing')?{marketing:{sync:()=>app.globalData.storeId,list:async()=>[]}}:{request:async input=>input.url.endsWith('/stores')?[{id:'a'},{id:'b'}]:input.url.endsWith('storeId=a')?older.promise:[{skuId:'b-sku'}]}})
  const page={...def,data:{...def.data},setData(p){Object.assign(this.data,p)}};const first=page.load();app.globalData.storeId='b';await page.load();older.resolve([{skuId:'a-sku'}]);await first
  assert.equal(page.data.store.id,'b');assert.equal(page.data.products[0].skuId,'b-sku')
})
test('impression requires fifty percent visibility for one uninterrupted second and stops in background',()=>{
  let def,observe;const timers=new Map(),events=[];let seq=0
  vm.runInNewContext(fs.readFileSync(path.join(root,'components/promotion-banner/index.js'),'utf8'),{Component:value=>def=value,
    require:()=>({marketing:{sync:()=> 'store',event:(p,type)=>events.push(type)}}),setTimeout:(fn,delay)=>{assert.equal(delay,1000);timers.set(++seq,fn);return seq},clearTimeout:id=>timers.delete(id)})
  const component={...def.methods,data:{promotion:{placementId:'p'}},createIntersectionObserver:()=>({relativeToViewport(){return this},observe(selector,cb){observe=cb},disconnect(){}})}
  component.observe();observe({intersectionRatio:.6});assert.equal(timers.size,1);observe({intersectionRatio:.4});assert.equal(timers.size,0)
  observe({intersectionRatio:1});def.pageLifetimes.hide.call(component);assert.equal(timers.size,0);assert.equal(events.length,0)
  def.pageLifetimes.show.call(component);observe({intersectionRatio:1});[...timers.values()][0]();assert.deepEqual(events,['IMPRESSION'])
})
