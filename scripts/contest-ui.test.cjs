const test = require('node:test')
const assert = require('node:assert/strict')
const fs = require('node:fs'), path = require('node:path'), vm = require('node:vm')
const root = path.resolve(__dirname, '../wechat-miniprogram')
const {slides} = require('../wechat-miniprogram/utils/home-content')
const {createVoiceInput} = require('../wechat-miniprogram/utils/voice-input')
const deferred = () => {let resolve;const promise=new Promise(r=>resolve=r);return {promise,resolve}}

function home(options={}) {
  let definition, observerCallback, clock=0
  const timers=new Map(),events=[],routes=[]
  const app={globalData:{tenantId:'t',storeId:'a',...options.globalData}}
  const marketing={sync:()=>app.globalData.storeId,list:async()=>[],event:(slide,type)=>events.push([slide.id,type])}
  const wx={switchTab:x=>routes.push(['tab',x.url]),navigateTo:x=>routes.push(['page',x.url]),
    createIntersectionObserver:()=>({relativeToViewport(){return this},observe(selector,callback){observerCallback=callback},disconnect(){}})}
  const request=options.request|| (async input=>input.url.endsWith('/stores')?[{id:'a',name:'A'}]:[])
  vm.runInNewContext(fs.readFileSync(path.join(root,'pages/home/index.js'),'utf8'),{
    Page:x=>definition=x,getApp:()=>app,wx,
    setTimeout:(fn,ms)=>{assert.equal(ms,1000);timers.set(++clock,fn);return clock},clearTimeout:id=>timers.delete(id),
    require:name=>name.endsWith('/presentation')?{visual:x=>x,reducedMotion:()=>!!options.reduced}:name.endsWith('/home-content')?{slides}:name.endsWith('/marketing')?{marketing}:{request}
  })
  const page={...definition,data:structuredClone(definition.data),setData(values){Object.assign(this.data,values)}}
  return {page,app,events,routes,timers,intersect:ratio=>observerCallback({intersectionRatio:ratio}),tick:()=>{const jobs=[...timers.values()];timers.clear();jobs.forEach(fn=>fn())}}
}

test('carousel has three defaults and prioritizes at most three live banners within five slides',()=>{
  assert.deepEqual(slides([]).map(x=>x.id),['brand','ai','booking'])
  const promotions=Array.from({length:5},(_,i)=>({placementId:'p'+i,slot:'HOME_HERO',imageUrl:'signed'+i}))
  const actual=slides([{slot:'HOME_NEW'},...promotions])
  assert.equal(actual.length,5);assert.deepEqual(actual.map(x=>x.id),['p0','p1','p2','ai','booking'])
})

test('brand intro only appears on cold home launch, respects reduced motion and allows explicit replay',async()=>{
  const first=home();first.page.onLoad({});assert.equal(first.page.data.intro,true);first.page.introDone();first.page.onLoad({});assert.equal(first.page.data.intro,false)
  const deep=home({globalData:{uiLaunchPage:'pages/product/index'}});deep.page.onLoad({});assert.equal(deep.page.data.intro,false)
  const reduced=home({reduced:true});reduced.page.onLoad({replay:'1'});assert.equal(reduced.page.data.intro,false)
  const replay=home({globalData:{brandIntroShown:true,replayBrand:true}});replay.page.onShow();assert.equal(replay.page.data.intro,true);assert.equal(replay.app.globalData.replayBrand,false)
})

test('carousel attribution requires visible banner for an uninterrupted second and pauses in background',async()=>{
  const h=home();await h.page.load();h.page.setData({slides:slides([{slot:'HOME_HERO',placementId:'p',imageUrl:'image'}]),visible:true});h.page.onReady()
  h.intersect(.4);assert.equal(h.timers.size,0);h.intersect(.8);assert.equal(h.timers.size,1)
  h.page.slideChange({detail:{current:1}});h.tick();assert.equal(h.events.length,0)
  h.page.slideChange({detail:{current:0}});h.intersect(.2);h.tick();assert.equal(h.events.length,0)
  h.intersect(1);h.page.onHide();h.tick();assert.equal(h.events.length,0)
  h.page.onShow();h.intersect(1);h.tick();assert.deepEqual(h.events,[['p','IMPRESSION']]);h.intersect(1);h.tick();assert.equal(h.events.length,1)
})

test('home rejects stale products and banners after changing stores',async()=>{
  const old=deferred();const h=home({request:input=>input.url.endsWith('/stores')?[{id:'a'},{id:'b'}]:input.url.includes('storeId=a')?old.promise:[{skuId:'b-sku'}]})
  const first=h.page.load();h.app.globalData.storeId='b';await h.page.load();old.resolve([{skuId:'a-sku'}]);await first
  assert.equal(h.page.data.store.id,'b');assert.equal(h.page.data.products[0].skuId,'b-sku');assert.equal(h.page.data.loading,false)
})

test('new tab routes use switchTab and secondary functions use navigateTo',()=>{
  const h=home();for(const route of ['home','store','guide','orders','profile','cart','cabinet','recognize'])h.page.go({currentTarget:{dataset:{route}}})
  assert.deepEqual(h.routes.map(x=>x[0]),['tab','tab','tab','tab','tab','page','page','page'])
  const config=JSON.parse(fs.readFileSync(path.join(root,'app.json'),'utf8'));assert.deepEqual(config.tabBar.list.map(x=>x.pagePath),['pages/home/index','pages/store/index','pages/guide/index','pages/orders/index','pages/profile/index'])
})

function voiceHarness(){
  let onStop,onError,scope='A';const transcript=deferred(),seen=[]
  const recorder={onStop:fn=>onStop=fn,onError:fn=>onError=fn,start(){seen.push('start')},stop(){seen.push('stop')}}
  const voice=createVoiceInput({getRecorder:()=>recorder,upload:()=>transcript.promise})
  const owner=id=>({id,scope:()=>scope,recording:v=>seen.push(id+':recording:'+v),busy:v=>seen.push(id+':busy:'+v),success:text=>seen.push(id+':text:'+text),error:text=>seen.push(id+':error')})
  return {voice,owner,seen,transcript,finish:()=>onStop({tempFilePath:'voice.mp3'}),switchScope:()=>scope='B'}
}

test('a hidden unrelated AI component cannot cancel the active voice owner',async()=>{
  const h=voiceHarness();h.voice.start(h.owner('visible'));h.voice.cancel('hidden');h.voice.stop('visible');const upload=h.finish();h.transcript.resolve({transcript:'清香茶'});await upload
  assert(h.seen.includes('visible:text:清香茶'));assert.equal(h.seen.filter(x=>x==='stop').length,1)
})

test('voice cancellation during transcription discards the late result and releases busy state',async()=>{
  const h=voiceHarness();h.voice.start(h.owner('chat'));h.voice.stop('chat');const upload=h.finish();h.voice.cancel('chat');h.transcript.resolve({transcript:'旧内容'});await upload
  assert(!h.seen.includes('chat:text:旧内容'));assert(h.seen.includes('chat:busy:false'));h.voice.start(h.owner('next'));assert.equal(h.seen.filter(x=>x==='start').length,2)
})

test('voice result is discarded on scope change and cannot overlap an existing transcription',async()=>{
  const h=voiceHarness();h.voice.start(h.owner('chat'));h.voice.stop('chat');const upload=h.finish();h.voice.start(h.owner('next'));assert(h.seen.includes('next:error'))
  h.switchScope();h.transcript.resolve({transcript:'旧门店'});await upload;assert(!h.seen.includes('chat:text:旧门店'));assert(h.seen.includes('chat:busy:false'))
})

function screen(name,respond=async()=>[]){
 let definition,modal;const app={globalData:{tenantId:'t',storeId:'a',accessToken:'token'}},state={scopeVersion:1,draft:''},routes=[]
 const agent={getState:()=>state,setDraft:text=>state.draft=text}
 vm.runInNewContext(fs.readFileSync(path.join(root,`pages/${name}/index.js`),'utf8'),{
  Page:value=>definition=value,getApp:()=>app,setTimeout,clearTimeout,
  wx:{showModal:value=>modal=value,switchTab:value=>routes.push(value.url)},
  require:value=>value.endsWith('/presentation')?{visual:x=>x,reducedMotion:()=>false}:value.endsWith('/customer-agent-store')?{store:agent}:value.endsWith('/voice-input')?{voice:{cancel(){}}}:value.endsWith('/format')?{decorate:x=>x}:{request:respond,uuid:()=> 'stable-message-id'}
 })
 const page={...definition,data:structuredClone(definition.data),setData(values){Object.assign(this.data,values)}}
 return {page,app,state,routes,answer:confirm=>modal.success({confirm})}
}

test('order list discards old store responses and clears private expanded details on store switch',async()=>{
 const old=deferred();const h=screen('orders',()=>h.app.globalData.storeId==='a'?old.promise:[{id:'new',payment_status:'PAID',fulfillment_status:'READY'}])
 const first=h.page.load();h.page.setData({selected:'private-order',shipment:{tracking_number:'private'}});h.app.globalData.storeId='b';await h.page.load();old.resolve([{id:'old'}]);await first
 assert.equal(h.page.data.orders[0].id,'new');assert.equal(h.page.data.selected,'');assert.equal(h.page.data.shipment,null)
 h.page.setFilter({currentTarget:{dataset:{filter:'PENDING'}}});assert.equal(h.page.data.visibleOrders.length,0)
 h.page.setFilter({currentTarget:{dataset:{filter:'READY'}}});assert.equal(h.page.data.visibleOrders[0].id,'new')
})

test('cart summary combines product promotion and coupon reduction into a balanced server quote',()=>{
 const h=screen('cart');h.page.setData({items:[{price_fen:8900,quantity:1}],quote:{subtotalFen:7565,discountFen:500,totalFen:7065}});h.page.total()
 assert.equal(h.page.data.totalText,'89.00');assert.equal(h.page.data.discountText,'18.35');assert.equal(h.page.data.payableText,'70.65')
})

test('recognition only fills the shared draft after confirmation and preserves the source label',async()=>{
 const h=screen('recognize');h.page.setData({result:{source:'DEMO',candidate:'乌龙茶',features:['条索卷曲'],uncertainty:'仅供演示'}})
 const declined=h.page.ask();h.answer(false);await declined;assert.equal(h.state.draft,'');assert.equal(h.routes.length,0)
 const accepted=h.page.ask();h.answer(true);await accepted;assert.match(h.state.draft,/预置演示示例/);assert.match(h.state.draft,/条索卷曲/);assert.deepEqual(h.routes,['/pages/guide/index'])
})

test('recognition result and a pending confirmation cannot carry over to a different store',async()=>{
 const h=screen('recognize');h.page.onShow();h.page.setData({photo:'private-photo',result:{source:'REAL_MODEL',candidate:'红茶'}});const pending=h.page.ask()
 h.state.scopeVersion++;h.page.onShow();h.answer(true);await pending;assert.equal(h.state.draft,'');assert.equal(h.page.data.photo,'');assert.equal(h.page.data.result,null)
})

test('structured AI recommendation cannot restore a former store run after an overlapping store switch',async()=>{
 const old=deferred();const h=screen('guide',()=>old.promise);h.page.onLoad();h.page.onShow();h.page.setData({text:'原门店的需求'});const request=h.page.submit()
 h.state.scopeVersion++;h.page.onShow();old.resolve({runId:'former-store',status:'QUEUED'});await request
 assert.equal(h.page.data.run,null);assert.equal(h.page.data.text,'');assert.equal(h.page.data.running,false)
 h.state.draft='识茶待校对';h.page.setData({mode:'finder'});h.page.onShow();assert.equal(h.page.data.mode,'chat')
})

test('failed AI request offers a readable error and only copies the current question without resending',()=>{
 let definition
 const drafts=[]
 const state={run:{status:'FAILED',errorCode:'MODEL_UNAVAILABLE'},manualActions:[],handoffs:[],conversations:[],messages:[{role:'USER',text:'推荐一款红茶'}],sending:false,retrySubmission:false}
 const store={getState:()=>state,setDraft:value=>drafts.push(value),send:()=>{throw Error('Unexpected business request')}}
 vm.runInNewContext(fs.readFileSync(path.join(root,'components/customer-agent/index.js'),'utf8'),{
  Component:value=>definition=value,require:name=>name.endsWith('/customer-agent-store')?{store}:name.endsWith('/presentation')?{visual:x=>x}: {voice:{}}
 })
 assert.match(definition.data.vm.errorHint,/稍后再试/)
 assert.doesNotMatch(definition.data.vm.errorHint,/MODEL_UNAVAILABLE/)
 const component={data:structuredClone(definition.data),setData(values){Object.assign(this.data,values)}}
 definition.methods.reuseQuestion.call(component);assert.deepEqual(drafts,['推荐一款红茶']);assert.match(component.data.voiceError,/校对/)
 state.retrySubmission=true;definition.methods.reuseQuestion.call(component);assert.equal(drafts.length,1)
 state.retrySubmission=false;state.run.status='RUNNING';definition.methods.reuseQuestion.call(component);assert.equal(drafts.length,1)
 state.run.status='FAILED';state.messages=[];definition.methods.reuseQuestion.call(component);assert.equal(drafts.length,1)
 state.messages=[{role:'USER',text:'新门店的需求'}];definition.methods.reuseQuestion.call(component);assert.equal(drafts[1],'新门店的需求')
})
