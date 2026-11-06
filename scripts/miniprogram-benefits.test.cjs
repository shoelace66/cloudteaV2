const test=require('node:test')
const assert=require('node:assert/strict')
const fs=require('node:fs')
const path=require('node:path')
const vm=require('node:vm')
const root=path.resolve(__dirname,'../wechat-miniprogram')
const read=p=>fs.readFileSync(path.join(root,p),'utf8')
function mount(name,respond,settings={}){
  const app={globalData:{tenantId:'tenant',storeId:'store',accessToken:'token',demoMode:false,...settings}},calls=[],modals=[],toasts=[],navigation=[];let page
  const context={getApp:()=>app,wx:{showToast:r=>toasts.push(r),navigateTo:r=>navigation.push(r.url),switchTab:r=>navigation.push(r.url),showModal:r=>{modals.push(r);r.success({confirm:true})}},
    require:p=>{if(p.endsWith('/request'))return {request:async input=>{calls.push(input);return respond(input)}};if(p.endsWith('/benefits')){const module={exports:{}};vm.runInNewContext(read('utils/benefits.js'),{module,require:()=>require('../wechat-miniprogram/utils/format'),getApp:()=>app});return module.exports}throw Error(p)},
    Page:p=>{page=p;page.data=structuredClone(p.data);page.setData=v=>Object.assign(page.data,v)}}
  vm.runInNewContext(read('pages/'+name+'/index.js'),context,{filename:name});return {page,app,calls,modals,toasts,navigation,wx:context.wx}
}
const coupon={id:'paid',name:'春茶礼券',points_cost:100,discount_fen:1000,threshold_fen:5000,ends_at:'2099-01-01T00:00:00Z'}
const account={level:'TEA_FRIEND',levelText:'茶友',status:'ACTIVE',pointsBalance:100,growthFen:0,nextLevelAtFen:50000,remainingGrowthFen:50000,adjustmentDebt:0,checkInPoints:5,checkedInToday:false}
const tap=id=>({currentTarget:{dataset:{id}}})
test('native benefit WXML expressions use operators instead of HTML entities',()=>{
  for(const name of ['coupons','points','membership'])for(const expression of read('pages/'+name+'/index.wxml').matchAll(/\{\{([\s\S]*?)\}\}/g))assert.doesNotMatch(expression[1],/&(amp|lt|gt);/)
})
function responder({membership=account,campaigns=[coupon],ledger=[],post}={}){return input=>{
  if(input.method==='POST')return post?.(input)||{}
  if(input.url==='/api/v1/me/membership')return {...membership}
  if(input.url.startsWith('/api/v1/public/coupons'))return campaigns
  if(input.url.startsWith('/api/v1/me/points-ledger'))return ledger
  if(input.url==='/api/v1/me/coupons')return []
  throw Error(input.url)
}}

test('three benefit pages offer login without sending private requests for anonymous visitors',async()=>{
  for(const name of ['coupons','points','membership']){const m=mount(name,()=>{throw Error('unexpected request')},{accessToken:''});await m.page.onShow();assert.equal(m.calls.length,0);assert.equal(m.page.data.authenticated,false);m.page.login();assert.equal(m.navigation[0],'/pages/profile/index')}
})
test('coupon page separates free claims from paid exchange and preserves used/locked status after expiry',async()=>{
  const m=mount('coupons',input=>input.url.startsWith('/api/v1/public/coupons')?[coupon,{...coupon,id:'free',points_cost:0}]:[
    {...coupon,id:'expired',status:'AVAILABLE',ends_at:'2000-01-01'}, {...coupon,id:'used',status:'USED',ends_at:'2000-01-01'}, {...coupon,id:'locked',status:'LOCKED',ends_at:'2000-01-01'}, {...coupon,id:'valid',status:'AVAILABLE'}]);
  await m.page.load();assert.deepEqual(Array.from(m.page.data.campaigns,c=>c.id),['free']);assert.equal(m.page.data.availableCount,1);assert.equal(m.calls.length,2)
  assert.equal(m.page.data.coupons[1].statusText,'已使用');assert.equal(m.page.data.coupons[2].statusText,'待付款订单占用');m.page.filter({currentTarget:{dataset:{value:'HISTORY'}}});assert.equal(m.page.data.visibleCoupons.length,3)
  await m.page.claim(tap('paid'));assert.equal(m.calls.length,2)
})
test('zero-point customers see the exact shortfall and cannot accidentally exchange',async()=>{
  const m=mount('points',responder({membership:{...account,pointsBalance:0}}));await m.page.load();assert.equal(m.page.data.campaigns[0].shortfall,100);await m.page.exchange(tap('paid'));assert.match(m.page.data.error,/还差 100 积分/);assert.equal(m.calls.filter(x=>x.method==='POST').length,0)
})
test('check-in uses server balance, reports debt offset and guards repeated taps',async()=>{
  let release,checked=false;const pending=new Promise(resolve=>release=resolve)
  const m=mount('points',input=>{if(input.method==='POST')return pending;if(input.url==='/api/v1/me/membership')return {...account,checkedInToday:checked,pointsBalance:0,adjustmentDebt:checked?2:7};return []});await m.page.load();const first=m.page.checkIn();await m.page.checkIn();assert.equal(m.calls.filter(x=>x.method==='POST').length,1)
  checked=true;release({awardedPoints:5,balanceAdded:0,debtOffset:5,replayed:false});await first;assert.equal(m.page.data.membership.pointsBalance,0);assert.equal(m.page.data.membership.adjustmentDebt,2);assert.match(m.page.data.notice,/抵扣/);await m.page.checkIn();assert.equal(m.calls.filter(x=>x.method==='POST').length,1)
})
test('exchange requires an explicit cost/expiry confirmation and cancellation sends nothing',async()=>{
  const m=mount('points',responder());await m.page.load();m.wx.showModal=r=>{m.modals.push(r);r.success({confirm:false})};await m.page.exchange(tap('paid'))
  assert.match(m.modals[0].content,/扣除 100 积分/);assert.match(m.modals[0].content,/满 ¥50/);assert.match(m.modals[0].content,/2099/);assert.equal(m.calls.filter(x=>x.method==='POST').length,0);assert.equal(m.page.data.claimingId,'')
})
test('exchange confirmation blocks double taps and replay never claims another debit',async()=>{
  let finish;const m=mount('points',responder({post:()=>({id:'owned',replayed:true})}));await m.page.load();m.wx.showModal=r=>{finish=r.success}
  const first=m.page.exchange(tap('paid'));await m.page.exchange(tap('paid'));finish({confirm:true});await first
  assert.equal(m.calls.filter(x=>x.method==='POST').length,1);assert.match(m.page.data.notice,/未重复扣除/)
})
test('disabled, indebted and already-owned exchanges are blocked before confirmation',async()=>{
  for(const variant of [{membership:{...account,status:'DISABLED'}},{membership:{...account,adjustmentDebt:3}},{campaigns:[{...coupon,owned_coupon_id:'owned'}]}]){const m=mount('points',responder(variant));await m.page.load();await m.page.exchange(tap('paid'));assert.equal(m.modals.length,0);assert.equal(m.calls.filter(x=>x.method==='POST').length,0)}
})
test('switching identity while confirming exchange prevents a cross-account debit',async()=>{
  let confirm;const m=mount('points',responder());await m.page.load();m.wx.showModal=r=>{confirm=r.success};const work=m.page.exchange(tap('paid'));m.app.globalData.accessToken='another-token';confirm({confirm:true});await work;assert.equal(m.calls.filter(x=>x.method==='POST').length,0)
})
test('hiding a page while confirming exchange prevents the delayed write',async()=>{
  let confirm;const m=mount('points',responder());await m.page.onShow();m.wx.showModal=r=>{confirm=r.success};const work=m.page.exchange(tap('paid'));m.page.onHide();confirm({confirm:true});await work;assert.equal(m.calls.filter(x=>x.method==='POST').length,0)
})
test('late private account responses cannot restore data after logout',async()=>{
  let release;const pending=new Promise(resolve=>release=resolve);const m=mount('membership',()=>pending);const first=m.page.load();m.app.globalData.accessToken='';await m.page.load();release(account);await first;assert.equal(m.page.data.membership,null);assert.equal(m.page.data.authenticated,false)
})
test('membership progress comes from verified growth rather than spendable points',async()=>{
  const m=mount('membership',responder({membership:{...account,level:'TEA_REGULAR',levelText:'知茶客',pointsBalance:0,growthFen:50000,nextLevelAtFen:200000,remainingGrowthFen:150000}}));await m.page.load();assert.equal(m.page.data.membership.progress,25);assert.equal(m.page.data.membership.growthText,'500');assert.equal(m.page.data.membership.remainingGrowthText,'1500')
})

test('returning to membership reloads simulated purchase growth and refund downgrades',async()=>{
  let current={...account,ruleVersion:'PAID_DEMO_GROWTH_V3',demoGrowthFen:0,verifiedGrowthFen:0}
  const m=mount('membership',()=>({...current}));await m.page.onShow();m.page.onHide()
  current={...current,level:'TEA_REGULAR',levelText:'知茶客',growthFen:50000,demoGrowthFen:50000,nextLevelAtFen:200000,remainingGrowthFen:150000}
  await m.page.onShow()
  assert.equal(m.page.data.membership.levelText,'知茶客');assert.equal(m.page.data.membership.growthText,'500')
  assert.equal(m.page.data.membership.demoGrowthText,'500');assert.equal(m.page.data.membership.verifiedGrowthText,'0')
  assert.equal(m.page.data.membership.demoGrowthEnabled,true);assert.equal(m.page.data.membership.pointsBalance,100)
  m.page.onHide();current={...account,ruleVersion:'PAID_DEMO_GROWTH_V3',demoGrowthFen:0,verifiedGrowthFen:0}
  await m.page.onShow();assert.equal(m.page.data.membership.levelText,'茶友');assert.equal(m.page.data.membership.growthText,'0')
})
test('ledger displays zero balance changes with debt movement and paginates with the server cursor',async()=>{
  const initial=Array.from({length:50},(_,i)=>({id:'ledger-'+i,points:i===0?0:-1,reason:i===0?'DAILY_CHECK_IN':'REFUND_REVERSAL',debt_change:i===0?-5:1,balance_after:0,created_at:'2026-10-02T01:00:00Z'}));
  const m=mount('points',input=>input.url.includes('?cursor=')?[initial[49],{...initial[0],id:'older'}]:responder({ledger:initial})(input));await m.page.load();assert.equal(m.page.data.ledger[0].pointsText,'0');assert.equal(m.page.data.ledger[0].debtText,'抵扣待补扣 5 分');await m.page.loadMore();assert.equal(m.page.data.ledger.length,51);assert.equal(m.page.data.hasMore,false);assert(m.calls.some(x=>x.url.endsWith('?cursor=ledger-49')))
})
