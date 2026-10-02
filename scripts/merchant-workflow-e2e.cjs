// Isolated demo server only. Browser UI and real HTTP; mini-program controllers use a simulated wx shell.
const fs=require('node:fs'),path=require('node:path'),assert=require('node:assert/strict'),vm=require('node:vm'),{createRequire}=require('node:module')
const {chromium}=require('playwright')
const base=process.env.CLOUDTEA_TEST_API||'http://127.0.0.1:18082',web=process.env.CLOUDTEA_TEST_WEB||'http://127.0.0.1:18080'
const output=process.env.CLOUDTEA_WORKFLOW_EVIDENCE_OUTPUT?path.resolve(process.env.CLOUDTEA_WORKFLOW_EVIDENCE_OUTPUT):path.resolve(__dirname,'../docs/evidence/merchant-workflow');fs.mkdirSync(output,{recursive:true})
const STORE='20000000-0000-0000-0000-000000000001',TENANT='10000000-0000-0000-0000-000000000001'
const result={startedAt:new Date().toISOString(),model:'DISABLED: template fallback',miniProgram:'Simulated wx shell; native rendering not verified',checks:[],screenshots:[]}
async function api(url,method='GET',body,actor='owner'){const r=await fetch(base+url,{method,headers:{'Content-Type':'application/json','X-Dev-Actor':actor,'Idempotency-Key':crypto.randomUUID()},body:body===undefined?undefined:JSON.stringify(body)});const data=await r.json();assert(r.ok,method+' '+url+': '+JSON.stringify(data));return data}
async function until(check,timeout=45000){const stop=Date.now()+timeout;while(Date.now()<stop){const result=await check();if(result)return result;await new Promise(r=>setTimeout(r,150))}throw Error('Timed out waiting for workflow')}
async function run(){
  assert((await api('/api/v1/public/runtime')).demoMode,'This test requires an isolated demo server')
  const browser=await chromium.launch(process.env.CLOUDTEA_BROWSER_CHANNEL?{channel:process.env.CLOUDTEA_BROWSER_CHANNEL}:{})
  const page=await browser.newPage({viewport:{width:1440,height:1080},timezoneId:'Asia/Shanghai'})
  const errors=[];page.on('pageerror',e=>errors.push(e.message));let runId
  page.on('response',async r=>{if(r.url().endsWith('/api/v1/merchant/workflows/runs')&&r.status()===201)runId=(await r.json()).id})
  try{
    const fixture=path.join(output,'synthetic-product-fixture.png')
    await page.setContent('<html><body style="margin:0;background:#e8e6d4;width:600px;height:720px;display:grid;place-items:center"><div style="width:250px;height:400px;background:#28573d;border:12px solid #af995f;border-radius:15px;text-align:center;box-shadow:20px 20px 30px #18332233;display:flex;flex-direction:column;justify-content:center;color:#f8f1d6;font-family:serif"><b style="font-size:64px">云茶社</b><p style="font-size:30px">上新流程测试</p><p>合成测试图 · 非商品实拍</p></div></body></html>')
    await page.screenshot({path:fixture,clip:{x:0,y:0,width:600,height:720}})
    await page.goto(web);await page.getByRole('heading',{name:'经营总览',exact:true}).waitFor()
    await page.locator('.session-bar select').selectOption('staff')
    await page.getByRole('button',{name:'AI商品文案生成与发布'}).click()
    await page.getByRole('button',{name:'＋ 新建上新流程'}).click();await until(()=>runId)
    const name='浏览器验收乌龙 '+Date.now()
    for(const [label,value] of [['商品名称',name],['茶类','乌龙茶'],['规格名称','标准罐装'],['净含量（克）','100.00'],['售价（元）','128.00'],['初始库存（件）','30'],['商品介绍','日常饮茶的新选择。'],['知识标题',name+'说明'],['知识说明','本品为乌龙茶，按个人口味调整冲泡。所有信息均为合成验收数据。']])await page.locator('.wf-form').getByLabel(label,{exact:true}).fill(value)
    for(const label of ['商品名称','茶类','净含量','当前售价'])await page.locator('.confirm-facts').getByLabel(label,{exact:true}).check()
    for(const label of ['小程序推广','朋友圈','通用社媒'])await page.locator('.channels').getByLabel(label,{exact:true}).check()
    await page.locator('input[type=file][accept="image/png,image/jpeg"]').setInputFiles(fixture)
    await until(async()=>{const r=await api('/api/v1/merchant/workflows/runs/'+runId);return r.draft.imageAssetIds.length===1&&r.draft.product.name===name&&r.draft.marketing.channels.length===3})
    let interrupted=false
    await page.route('**/workflows/runs/*/draft',async route=>{if(!interrupted){interrupted=true;await route.fetch();await route.abort('failed')}else await route.continue()})
    await page.getByLabel('商品介绍',{exact:true}).fill('日常饮茶的新选择。已核对本次上新资料。')
    await page.locator('.workflow .notice.error').waitFor();assert.equal(await page.getByLabel('商品介绍',{exact:true}).inputValue(),'日常饮茶的新选择。已核对本次上新资料。')
    await page.getByRole('button',{name:'保存草稿',exact:true}).click();await page.locator('.workflow .notice.error').waitFor({state:'hidden'})
    await page.unroute('**/workflows/runs/*/draft');result.checks.push('Lost draft-save response preserves input and retries the exact idempotent command')
    await page.getByRole('button',{name:'准备商品与素材',exact:true}).click()
    const ready=await until(async()=>{const r=await api('/api/v1/merchant/workflows/runs/'+runId);if(r.status==='FAILED')throw Error(JSON.stringify(r.steps));return r.status==='WAITING_INPUT'&&r.creatives.length===3&&r.creatives.every(c=>c.state==='READY')?r:null})
    assert(ready.creatives.every(c=>c.generationMode==='TEMPLATE'));result.checks.push('Staff browser form → persisted drafts → three template channels and images')
    await page.locator('.tabs').waitFor()
    for(const label of ['小程序推广','朋友圈','通用社媒']){await page.locator('.tabs').getByRole('button',{name:label,exact:true}).click();await page.getByLabel('选入本次审核').check()}
    await page.getByLabel('在小程序首页展示（需要选中小程序素材）').check()
    await page.getByLabel('结束时间',{exact:true}).fill(new Date(Date.now()+7*86400000).toISOString().slice(0,16))
    await page.getByRole('button',{name:'提交店主审核',exact:true}).click();await until(async()=> (await api('/api/v1/merchant/workflows/runs/'+runId)).status==='WAITING_REVIEW')
    assert.equal(await page.getByRole('button',{name:'确认以上版本并发布'}).count(),0)
    await page.locator('.session-bar select').selectOption('owner');await page.getByRole('button',{name:'AI商品文案生成与发布'}).click()
    await page.locator('.run-row').filter({hasText:name}).click()
    await page.getByRole('button',{name:'确认以上版本并发布'}).waitFor()
    await page.screenshot({path:path.join(output,'merchant-review.png'),fullPage:true});result.screenshots.push('merchant-review.png')
    await page.getByRole('button',{name:'确认以上版本并发布'}).click()
    const published=await until(async()=>{const r=await api('/api/v1/merchant/workflows/runs/'+runId);return r.status==='SUCCEEDED'?r:null})
    result.checks.push('Owner browser approval freezes and publishes the reviewed product, knowledge and release')
    const campaign=published.artifacts.campaignId,release=published.result.releaseId
    const promotion=await api('/api/v1/public/promotions/'+campaign+'?storeId='+STORE)
    const hero=(await api('/api/v1/public/promotions?storeId='+STORE+'&slot=HOME_HERO')).items.find(item=>item.campaignId===campaign);assert(hero)
    const image=await fetch(base+hero.imageUrl);assert(image.ok);fs.writeFileSync(path.join(output,'published-banner.png'),Buffer.from(await image.arrayBuffer()));result.screenshots.push('published-banner.png')
    const [download]=await Promise.all([page.waitForEvent('download'),page.getByRole('button',{name:'下载图片与文案'}).first().click()])
    await download.saveAs(path.join(output,'moments-materials.zip'));result.checks.push('Authenticated browser downloads reviewed social ZIP')
    // Load actual native page controllers; the shell below supplies networking/navigation only.
    let navigated='',createdOrderId='';const app={globalData:{apiBaseUrl:base,demoMode:true,tenantId:TENANT,storeId:STORE}}
    global.getApp=()=>app;global.wx={request:async o=>{try{const response=await fetch(o.url,{method:o.method,headers:o.header,body:o.data===undefined?undefined:JSON.stringify(o.data)});const data=await response.json();if(o.url.endsWith('/api/v1/orders')&&o.method==='POST'&&response.ok)createdOrderId=data.id;o.success({statusCode:response.status,data})}catch(error){o.fail(error)}},showShareMenu(){},showToast(){},showModal:o=>o.success?.({confirm:true}),navigateTo:o=>{navigated=o.url;o.success?.()},navigateBack(){},switchTab:o=>{navigated=o.url},removeStorageSync(){},getStorageSync(){},stopPullDownRefresh(){}}
    const native=name=>{const file=path.resolve(__dirname,'../wechat-miniprogram/pages/'+name+'/index.js');let definition;vm.runInNewContext(fs.readFileSync(file,'utf8'),{Page:p=>definition=p,require:createRequire(file),getApp:global.getApp,wx:global.wx,setTimeout,clearTimeout,Date,console});return {...definition,data:structuredClone(definition.data),setData(p){Object.assign(this.data,p)}}}
    const home=native('store');await home.load();assert.equal(home.data.store.id,STORE);assert(home.data.hero);assert(home.data.newProducts.some(p=>p.campaignId===campaign))
    const detail=native('promotion');detail.campaign=campaign;detail.store=STORE;await detail.load();assert.equal(detail.data.promotion.priceFen,12800)
    await detail.go({currentTarget:{dataset:{action:'VIEW_PRODUCT'}}});assert(navigated.includes('marketingTouchId='))
    const options=Object.fromEntries(new URL('http://local'+navigated).searchParams);assert(options.marketingTouchId,'Promotion must create a real attribution touch')
    for(const item of await api('/api/v1/me/cart','GET',undefined,'customer'))await api('/api/v1/me/cart/'+item.sku_id,'DELETE',undefined,'customer')
    const address=await api('/api/v1/me/addresses','POST',{recipient:'推广验收顾客',phone:'13800000000',province:'四川',city:'成都',district:'锦江',detail:'合成推广验收地址',isDefault:false},'customer')
    const product=native('product');await product.onLoad(options);await product.addCart();assert.equal(product.data.error,'');const cartLocation=new URL('http://local'+navigated);assert.equal(cartLocation.pathname,'/pages/cart/index');assert.equal(cartLocation.searchParams.get('marketingTouchId'),options.marketingTouchId)
    const cart=native('cart');cart.onLoad(Object.fromEntries(cartLocation.searchParams));await cart.load();assert.equal(cart.data.items.length,1);cart.setData({addressId:address.id});await cart.refreshQuote();assert.equal(cart.data.error,'');assert.equal(cart.quoteInput().marketingTouchId,options.marketingTouchId);await cart.checkout();assert.equal(cart.data.error,'');assert.equal(navigated,'/pages/orders/index')
    assert(createdOrderId);const order=(await api('/api/v1/orders','GET',undefined,'customer')).find(item=>item.id===createdOrderId);assert(order);assert.equal(order.delivery_mode,'EXPRESS');assert.equal(order.payment_status,'EXTERNAL_CONFIRMED');assert.equal(order.payment_mode,'DEMO')
    result.checks.push('Actual mini-program homepage/promotion/product/cart controllers → attributed quote/order and demo payment (wx shell simulated)')
    await page.getByRole('button',{name:'查看近七日效果',exact:true}).click();await page.getByRole('heading',{name:'站内推广效果 · 近七日'}).waitFor()
    const report=await api('/api/v1/merchant/marketing/campaigns/'+campaign+'/metrics?from='+encodeURIComponent(new Date(Date.now()-86400000).toISOString())+'&to='+encodeURIComponent(new Date().toISOString()))
    assert.equal(report.values.createdOrders,1);assert.equal(report.values.grossRevenueFen,0);result.checks.push('Attributed order appears in real merchant metrics; no invented revenue')
    await page.screenshot({path:path.join(output,'merchant-result.png'),fullPage:true});result.screenshots.push('merchant-result.png')
    await page.locator('.creative-preview').screenshot({path:path.join(output,'merchant-preview-detail.png')});result.screenshots.push('merchant-preview-detail.png')
    for(const width of [1024,768,375]){await page.setViewportSize({width,height:1000});assert(await page.evaluate(()=>document.documentElement.scrollWidth<=innerWidth+2),'Horizontal overflow at '+width);if(width===375){await page.screenshot({path:path.join(output,'merchant-mobile.png'),fullPage:true});result.screenshots.push('merchant-mobile.png')}}
    assert.deepEqual(errors,[]);result.checks.push('Responsive merchant layout at 1440/1024/768/375 with no browser exceptions')
    result.runId=runId;result.campaignId=campaign;result.releaseId=release;result.status='PASS'
  }catch(e){result.status='FAIL';result.error=e.stack;await page.screenshot({path:path.join(output,'failure.png'),fullPage:true});throw e}
  finally{result.finishedAt=new Date().toISOString();fs.writeFileSync(path.join(output,'verification.json'),JSON.stringify(result,null,2));await browser.close()}
}
run().then(()=>console.log(JSON.stringify(result,null,2))).catch(e=>{console.error(e);process.exitCode=1})
