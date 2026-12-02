// Real API + actual mini-program page controllers; wx platform shell is simulated.
// Browser tests use the real merchant build. This does not replace WeChat device QA.
const fs=require('node:fs'),path=require('node:path'),vm=require('node:vm'),assert=require('node:assert/strict'),{createRequire}=require('node:module')
const {chromium}=require('playwright')
const base=process.env.CLOUDTEA_TEST_API||'http://127.0.0.1:18082',web=process.env.CLOUDTEA_TEST_WEB||'http://127.0.0.1:18080'
const navigation=['账号管理中心','商品管理','订单管理','用户会员管理','营销活动管理','茶品知识库运维','推广文案生成与发布','人工客服','数据统计看板']
const supportingPages=['经营总览','库存盘点','预约与品鉴','智能体转人工','账号授权']
const output=path.resolve(__dirname,'../docs/evidence');fs.mkdirSync(output,{recursive:true})
const results=[],screens=[],apiErrors=[];let modalText='E2E receipt',navigate='',lastToast=''
const app={globalData:{apiBaseUrl:base,demoMode:true,tenantId:'10000000-0000-0000-0000-000000000001',storeId:'20000000-0000-0000-0000-000000000001'}}
global.getApp=()=>app
global.wx={
 request:async o=>{try{const r=await fetch(o.url,{method:o.method,headers:o.header,body:o.data===undefined?undefined:JSON.stringify(o.data)});const data=await r.json();if(!r.ok)apiErrors.push({url:o.url,status:r.status,code:data.error?.code});o.success({statusCode:r.status,data})}catch(e){o.fail(e)}},
 showModal:o=>o.success?.({confirm:true,content:modalText}),showToast:o=>{lastToast=o.title},showActionSheet:o=>o.success({tapIndex:0}),
 navigateTo:o=>{navigate=o.url},navigateBack:()=>{},switchTab:o=>{navigate=o.url},stopPullDownRefresh:()=>{},vibrateShort:()=>{},
 getRecorderManager:()=>({onStop(){},onError(){},start(){},stop(){}}),removeStorageSync:()=>{}
}
function page(name){const file=path.resolve(__dirname,`../wechat-miniprogram/pages/${name}/index.js`);let def;vm.runInNewContext(fs.readFileSync(file,'utf8'),{require:createRequire(file),Page:x=>{def=x},getApp:global.getApp,wx:global.wx,setTimeout,clearTimeout,setInterval,clearInterval,console,Date,Math});const instance={...def,data:structuredClone(def.data),setData(p){Object.assign(this.data,p)}};return instance}
const event=(data)=>({currentTarget:{dataset:data}})
async function api(url,method='GET',body,actor='owner'){const r=await fetch(base+url,{method,headers:{'Content-Type':'application/json','X-Dev-Actor':actor,'Idempotency-Key':crypto.randomUUID()},body:body===undefined?undefined:JSON.stringify(body)});const j=await r.json();assert(r.ok,`${method} ${url}: ${JSON.stringify(j)}`);return j}
async function wait(check,ms=10000){const start=Date.now();while(Date.now()-start<ms){if(await check())return;await new Promise(r=>setTimeout(r,100))}throw Error('Timed out waiting for state')}
async function test(name,fn){const start=Date.now();try{await fn();results.push({name,status:'PASS',elapsedMs:Date.now()-start});console.log('PASS',name)}catch(e){results.push({name,status:'FAIL',reason:e.stack});throw e}}
async function main(){
 assert((await api('/api/v1/public/runtime')).demoMode,'Use an isolated demo environment')
 const browser=await chromium.launch(process.env.CLOUDTEA_BROWSER_CHANNEL?{channel:process.env.CLOUDTEA_BROWSER_CHANNEL}:{})
 const browserPage=await browser.newPage({viewport:{width:1440,height:1000}}),errors=[]
 browserPage.on('pageerror',e=>errors.push(e.message));browserPage.on('dialog',d=>d.accept(modalText))
 let sku,productId,orderId,ticketId,couponId,ownedTeaId
 try{
  await test('Merchant desktop: 9 contest modules and supporting service pages load',async()=>{
   await browserPage.goto(web);await browserPage.getByText('本地演示 · 虚构门店数据',{exact:true}).waitFor();await browserPage.getByRole('button',{name:'账号管理中心'}).waitFor()
   assert.equal(await browserPage.getByRole('navigation',{name:'工作台导航'}).getByRole('button').count(),9)
   for(const name of [...navigation,...supportingPages]){await browserPage.getByRole('button',{name,exact:false}).first().click();await wait(async()=>await browserPage.locator('.page-loader').count()===0);assert.equal(await browserPage.locator('[role=alert]').count(),0,`Error on ${name}`)}
  })
  await test('Merchant UI creates and publishes product and knowledge',async()=>{
   const name='跨端验收红茶 '+Date.now();await browserPage.getByRole('button',{name:'商品管理'}).click();await browserPage.getByLabel('商品名称',{exact:true}).fill(name);await browserPage.getByLabel('销售规格名称').fill(name+' 100g');await browserPage.getByRole('button',{name:'保存商品草稿'}).click();await browserPage.getByRole('status').filter({hasText:'商品草稿已建立'}).waitFor();
   const card=browserPage.locator('.record-card').filter({has:browserPage.getByRole('heading',{name,exact:true})});await card.getByRole('button',{name:'审核并发布'}).click();await browserPage.getByRole('status').filter({hasText:'商品已发布'}).waitFor();
   const catalog=await api('/api/v1/merchant/catalog');const item=catalog.find(x=>x.product_name===name);sku=item.sku_id;productId=item.product_id;
   await browserPage.getByRole('button',{name:'茶品知识库运维'}).click();await browserPage.getByLabel('资料标题').fill('跨端验收冲泡资料 '+name);await browserPage.getByLabel('关联商品').selectOption(productId);await browserPage.getByLabel('或直接粘贴来源正文').fill('已审核的虚构红茶说明：蜜香，盖碗投茶 5 克，90 度水 110 毫升，首泡 20 秒。');await browserPage.getByRole('button',{name:'保存正文并提交审核'}).click();await browserPage.getByRole('status').filter({hasText:'资料已进入待审核队列'}).waitFor();
   const doc=browserPage.locator('.record-card').filter({hasText:'跨端验收冲泡资料 '+name});await doc.locator('summary').click();await doc.getByText('已审核的虚构红茶说明：蜜香，盖碗投茶 5 克，90 度水 110 毫升，首泡 20 秒。',{exact:true}).waitFor();await doc.getByRole('button',{name:'审核通过并索引'}).click();await browserPage.getByRole('status').filter({hasText:'资料已审核并完成索引'}).waitFor();await doc.getByRole('button',{name:'发布此版本'}).click();await browserPage.getByRole('status').filter({hasText:'资料已原子发布'}).waitFor()
  })
  await test('Customer cart + coupon + demo payment -> merchant shipment -> receipt and cabinet',async()=>{
   // The disposable demo customer starts with a seeded cart; replace only this test cart.
   for(const item of await api('/api/v1/me/cart','GET',undefined,'customer'))await api('/api/v1/me/cart/'+item.sku_id,'DELETE',undefined,'customer')
   const address=await api('/api/v1/me/addresses','POST',{recipient:'验收顾客',phone:'13800000000',province:'四川',city:'成都',district:'锦江',detail:'合成验收地址1号',isDefault:false},'customer')
   const campaign=await api('/api/v1/merchant/coupons','POST',{name:'跨端验收优惠券 '+Date.now(),thresholdFen:10000,discountFen:1000,pointsCost:0,totalLimit:5,startsAt:new Date(Date.now()-60000).toISOString(),endsAt:new Date(Date.now()+86400000).toISOString()})
   couponId=(await api(`/api/v1/me/coupons/${campaign.id}/claim`,'POST',{},'customer')).id
   const customer=page('product');await customer.onLoad({sku});assert(customer.data.product);await customer.addCart();assert.equal(customer.data.error,'');assert.equal(navigate,'/pages/cart/index');
   const cart=page('cart');await cart.load();assert.equal(cart.data.items.length,1);cart.setData({addressId:address.id,couponId});await cart.refreshQuote();assert.equal(cart.data.error,'');assert.equal(cart.data.quote.discountFen,1000);await cart.checkout();assert.equal(cart.data.error,'');assert.equal(navigate,'/pages/orders/index')
   const orders=page('orders');await orders.load();const order=orders.data.orders.find(x=>x.items.some(i=>i.name.includes('跨端验收红茶'))&&x.payment_status==='EXTERNAL_CONFIRMED');assert(order);orderId=order.id;assert.equal(order.delivery_mode,'EXPRESS');assert.equal(order.fulfillment_status,'READY');
   assert.equal((await api('/api/v1/me/coupons','GET',undefined,'customer')).find(x=>x.id===couponId).status,'USED')
   await browserPage.getByRole('button',{name:'订单管理'}).click();const orderCard=browserPage.locator('.record-card').filter({hasText:order.order_no});modalText='E2E-'+orderId;await orderCard.getByRole('button',{name:'录入快递发货'}).click();await browserPage.getByRole('status').filter({hasText:'快递发货已登记'}).waitFor()
   await orders.load();assert.equal(orders.data.orders.find(x=>x.id===orderId).fulfillment_status,'SHIPPED');await orders.tracking(event({id:orderId}));assert.equal(orders.data.shipment.tracking_no,modalText);await orders.receive(event({id:orderId}));assert.equal(orders.data.error,'')
   const cabinet=page('cabinet');cabinet.visible=true;await cabinet.load();const index=cabinet.data.teas.findIndex(x=>x.sku_id===sku);assert(index>=0);cabinet.selectTea(event({index}));await cabinet.createPlan();assert(cabinet.data.plan);await cabinet.start();assert(cabinet.data.session);cabinet.onHide();cabinet.visible=true;cabinet.resumeTimer();assert(cabinet.data.remaining>=0);await cabinet.complete();assert.equal(cabinet.data.session,null);cabinet.feedback();await new Promise(r=>setTimeout(r,300));cabinet.onUnload();
   ownedTeaId=cabinet.data.selected.id
   await orders.load();assert.equal(orders.data.orders.find(x=>x.id===orderId).fulfillment_status,'FULFILLED')
  })
  await test('Customer refund -> merchant UI approval -> customer progress',async()=>{
   const orders=page('orders'),refundReason='演示验收退款 '+orderId;modalText=refundReason;await orders.refund(event({id:orderId}));assert.equal(orders.data.error,'');assert.equal(orders.data.refunds[0].status,'REQUESTED');
   const denied=await fetch(base+'/api/v1/refunds/'+orders.data.refunds[0].id+'/approve',{method:'POST',headers:{'Content-Type':'application/json','X-Dev-Actor':'staff'},body:'{}'});assert.equal(denied.status,403,'Only the owner may approve refunds')
   await browserPage.getByRole('button',{name:'订单管理'}).click();await browserPage.getByRole('button',{name:'刷新数据'}).click();await wait(async()=>await browserPage.locator('.page-loader').count()===0);const refundCard=browserPage.locator('.record-card').filter({hasText:refundReason});await refundCard.getByRole('button',{name:'退货收件并回库'}).click();await browserPage.getByRole('status').filter({hasText:'退货已收件并回库'}).waitFor();await refundCard.getByRole('button',{name:'审核通过',exact:true}).click();await browserPage.getByRole('status').filter({hasText:'退款已进入处理'}).waitFor();modalText='E2E-DEMO-REFUND-'+orderId;await refundCard.getByRole('button',{name:'确认已退款'}).click();await browserPage.getByRole('status').filter({hasText:'实际退款凭据已登记'}).waitFor();await orders.refunds(event({id:orderId}));assert.equal(orders.data.refunds[0].status,'SUCCEEDED')
   await orders.load();assert.equal(orders.data.orders.find(x=>x.id===orderId).fulfillment_status,'CANCELLED');assert.equal(orders.data.orders.find(x=>x.id===orderId).canReceive,false)
   assert.equal((await api('/api/v1/me/coupons','GET',undefined,'customer')).find(x=>x.id===couponId).status,'AVAILABLE')
   assert.equal((await api('/api/v1/me/cabinet','GET',undefined,'customer')).find(x=>x.id===ownedTeaId).status,'ARCHIVED')
   const cabinet=page('cabinet');await cabinet.load();assert(!cabinet.data.teas.some(x=>x.id===ownedTeaId));cabinet.onUnload()
  })
  await test('Customer service request -> merchant API response -> customer history',async()=>{
   const tickets=page('tickets');tickets.setData({subject:'跨端验收服务 '+Date.now(),description:'请店员说明冲泡方式'});await tickets.submit();assert.equal(tickets.data.error,'');ticketId=tickets.data.tickets[0].id;
   await api(`/api/v1/service-tickets/${ticketId}`,'PATCH',{status:'IN_PROGRESS',resolutionNote:''});await api(`/api/v1/service-tickets/${ticketId}`,'PATCH',{status:'RESOLVED',resolutionNote:'店员已回复：请参考审核冲泡卡并按口感调整。'});await tickets.load();assert.equal(tickets.data.tickets.find(x=>x.id===ticketId).status,'RESOLVED');assert(tickets.data.tickets.find(x=>x.id===ticketId).resolution_note.includes('店员已回复'))
  })
  await test('Merchant slot -> customer booking -> staff check-in',async()=>{
   const startsAt=new Date(Date.now()+1800000).toISOString(),endsAt=new Date(Date.now()+5400000).toISOString();const slot=await api('/api/v1/bookings/slots','POST',{startsAt,endsAt,capacity:4});const booking=page('booking');await booking.load();booking.select(event({id:slot.id}));await booking.submit();await booking.load();const own=booking.data.bookings.find(x=>x.slot_id===slot.id)||booking.data.bookings.find(x=>new Date(x.starts_at).toISOString()===startsAt);assert(own);await api(`/api/v1/bookings/${own.id}/checkin`,'POST',{});await booking.load();assert.equal(booking.data.bookings.find(x=>x.id===own.id).status,'CHECKED_IN')
  })
  await test('Customer guide has live citations and preference changes are reversible',async()=>{
   const guide=page('guide');guide.visible=true;guide.onLoad();await guide.submit();await wait(()=>guide.data.run?.result);assert(guide.data.run.result.citations.length>0);await guide.showCitation(event({key:guide.data.run.result.citations[0].evidenceId}));guide.onHide();
   const preferences=page('preferences');await preferences.load();preferences.toggle();await preferences.save();await preferences.load();assert(preferences.data.preferences.some(x=>x.preference_key==='taste.avoid_bitter'&&x.active));await preferences.remove(event({key:'taste.avoid_bitter'}));await preferences.load();assert(preferences.data.preferences.some(x=>x.preference_key==='taste.avoid_bitter'&&!x.active))
  })
  await test('Merchant settings and marketing campaign draft-review-activate-end',async()=>{
   await browserPage.getByRole('button',{name:'账号管理中心'}).click();await browserPage.getByLabel('联系电话').fill('02800000000');await browserPage.getByRole('button',{name:'保存门店信息'}).click();await browserPage.getByRole('status').filter({hasText:'门店设置已保存'}).waitFor();assert.equal((await api('/api/v1/merchant/settings')).phone,'02800000000');
   assert.equal(await browserPage.getByRole('button',{name:'保存活动草稿',exact:true}).count(),0)
   const startsAt=new Date(Date.now()+3600000).toISOString()
   const endsAt=new Date(Date.now()+7200000).toISOString()
   const tasting=await api('/api/v1/merchant/tasting-events','POST',{
    title:'端到端验收品鉴会',description:'到店品饮与交流。',startsAt,endsAt,capacity:6,waitlistEnabled:false
   })
   await api('/api/v1/merchant/tasting-events/'+tasting.id+'/publish','POST',{})
   await browserPage.getByRole('button',{name:'营销活动管理',exact:true}).click()
   const campaignPanel=browserPage.locator('section.panel').filter({has:browserPage.getByRole('heading',{name:'推广活动',exact:true})})
   const name='验收品茶邀请 '+Date.now()
   await campaignPanel.getByLabel('活动名称',{exact:true}).fill(name)
   await campaignPanel.getByLabel('草稿内容',{exact:true}).fill('欢迎自愿预约门店茶品体验，具体内容以门店公布为准。')
   await campaignPanel.getByLabel('关联报名品鉴会',{exact:true}).selectOption(tasting.id)
   await campaignPanel.getByRole('button',{name:'保存活动草稿'}).click()
   await browserPage.getByRole('status').filter({hasText:'活动草稿已保存'}).waitFor()
   const row=campaignPanel.locator('.mini-row').filter({hasText:name})
   await row.getByRole('button',{name:'审核',exact:true}).click()
   await browserPage.getByRole('status').filter({hasText:'活动文案已审核'}).waitFor()
   await row.getByRole('button',{name:'启用并开放展示',exact:true}).click()
   await browserPage.getByRole('status').filter({hasText:'活动已启用'}).waitFor()
   await row.getByRole('button',{name:'结束',exact:true}).click()
   await browserPage.getByRole('status').filter({hasText:'活动已结束'}).waitFor()
   assert((await api('/api/v1/merchant/campaigns')).some(x=>x.name===name&&x.status==='ENDED'&&x.tasting_event_id===tasting.id))
  })
  await test('Merchant experiment controls removed and staff invitation acceptance',async()=>{
   assert.equal(await browserPage.getByRole('button',{name:'保存实验草稿',exact:true}).count(),0)
   await browserPage.getByRole('button',{name:'账号管理中心',exact:true}).click()
   await browserPage.getByRole('heading',{name:'门店设置',exact:true}).waitFor()
   assert.equal(await browserPage.getByRole('button',{name:'保存实验草稿',exact:true}).count(),0)
   await browserPage.getByRole('button',{name:'邀请店员',exact:true}).click();const notice=browserPage.getByRole('status').filter({hasText:'邀请已创建'});await notice.waitFor();const code=(await notice.textContent()).match(/[a-f0-9]{32}/)[0];const registered=await api('/api/v1/public/merchant-register','POST',{username:'e2e_'+Date.now(),password:'e2e-only-'+crypto.randomUUID(),displayName:'验收店员',invitationCode:code});assert.equal(registered.status,'APPROVED')
  })
  await test('Merchant responsive UI: 1440, 1024, 768, 375, 320 px',async()=>{
   for(const width of [1440,1024,768,375,320]){
    await browserPage.setViewportSize({width,height:900});for(const name of [...navigation,...supportingPages]){
     await browserPage.getByRole('button',{name}).first().click();await wait(async()=>await browserPage.locator('.page-loader').count()===0);const overflow=await browserPage.evaluate(()=>document.documentElement.scrollWidth>innerWidth+1);assert(!overflow,`${width}px overflow: ${name}`)
    }
    const filename=`merchant-${width}.png`;await browserPage.screenshot({path:path.join(output,filename),fullPage:true});screens.push(filename)
   }
  })
  await test('Browser has no unhandled JS errors',async()=>assert.deepEqual(errors,[]))
 }finally{
  if(results.some(x=>x.status==='FAIL'))await browserPage.screenshot({path:path.join(output,'failure.png'),fullPage:true}).catch(()=>{})
  fs.writeFileSync(path.join(output,'e2e-report.json'),JSON.stringify({recordedAt:new Date().toISOString(),environment:{api:base,web},results,screens,apiErrors,limitations:['Mini-program tests execute actual page JavaScript with a simulated wx shell and real backend','Native WXML/WXSS rendering, microphone, login and sharing require WeChat device verification']},null,2));await browser.close()
 }
}
main().catch(e=>{console.error(e);process.exitCode=1})
