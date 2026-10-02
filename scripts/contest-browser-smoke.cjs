const assert=require('node:assert/strict')
const {chromium}=require('playwright')
const fs=require('node:fs')
const path=require('node:path')
const merchant=process.env.CLOUDTEA_TEST_WEB||'http://127.0.0.1:8080'
const admin=process.env.CLOUDTEA_TEST_ADMIN||'http://127.0.0.1:8081'
const backend=process.env.CLOUDTEA_TEST_API||'http://127.0.0.1:8082'
const merchantNames=['账号管理中心','商品管理','订单管理','用户会员管理','营销活动管理','AI茶品知识库运维','AI商品文案生成与发布','人工客服','数据统计看板']
const adminNames=['用户账号管理','茶品信息管理','数据统计看板','系统接口资源管理','投诉与建议管理']
async function openApplication(page,url){
  await page.goto(url)
  // CloudBase test domains show a first-visit notice in browsers. Follow its visible button.
  const notice=page.getByRole('button',{name:/^确定访问/})
  if(await notice.count()) await notice.click()
}
async function run(){const browser=await chromium.launch({channel:process.env.CLOUDTEA_BROWSER_CHANNEL||'chrome'});try{
  const m=await browser.newPage();const errors=[];m.on('pageerror',e=>errors.push(e.message));await openApplication(m,merchant);await m.getByRole('navigation',{name:'工作台导航'}).waitFor();for(const name of merchantNames){await m.getByRole('button',{name:new RegExp(name)}).first().click();await m.waitForTimeout(150);assert.equal(await m.locator('[role=alert]').count(),0,`merchant ${name} error`)}assert.equal(errors.length,0,errors.join('\n'));
  const a=await browser.newPage();a.on('pageerror',e=>errors.push(e.message));await openApplication(a,admin);const demo=a.getByRole('button',{name:/进入本地演示/});await demo.waitFor();await demo.click();await a.getByRole('navigation',{name:'平台管理导航'}).waitFor();for(const name of adminNames){await a.getByRole('button',{name:new RegExp(name)}).first().click();await a.waitForTimeout(150);assert.equal(await a.locator('main [role=alert]').count(),0,`admin ${name} error`)}assert.equal(errors.length,0,errors.join('\n'));console.log('PASS: merchant 9 modules and admin 5 modules render against live API')
  const name='浏览器验收券 '+Date.now();await m.getByRole('button',{name:/营销活动管理/}).first().click();await m.getByLabel('活动名称').fill(name);await m.getByLabel('满额（元）').fill('10');await m.getByLabel('减额（元）').fill('1');await m.getByLabel('积分成本').fill('0');await m.getByLabel('总发行量').fill('3');const now=Date.now();await m.getByLabel('开始',{exact:true}).first().fill(new Date(now-3600000).toISOString().slice(0,16));await m.getByLabel('结束',{exact:true}).first().fill(new Date(now+86400000).toISOString().slice(0,16));await m.getByRole('button',{name:'创建优惠券'}).click();try{await m.getByText('优惠券已创建').waitFor({timeout:5000})}catch(e){const validity=await m.locator('form').first().evaluate(el=>Array.from(el.querySelectorAll('input')).map(x=>({value:x.value,valid:x.validity.valid,message:x.validationMessage})));throw new Error('Coupon UI did not succeed: '+JSON.stringify({notices:await m.locator('.notice').allTextContents(),validity}),{cause:e})}
  const headers={'Content-Type':'application/json','X-Dev-Actor':'customer'};const store='20000000-0000-0000-0000-000000000001';const campaigns=await (await fetch(backend+'/api/v1/public/coupons?storeId='+store,{headers})).json();const campaign=campaigns.find(x=>x.name===name);assert(campaign,'merchant campaign visible to customer');const claim=await fetch(backend+`/api/v1/me/coupons/${campaign.id}/claim`,{method:'POST',headers,body:'{}'});assert.equal(claim.status,200,await claim.text());
  const content='浏览器跨端验收建议 '+Date.now();const complaint=await fetch(backend+'/api/v1/me/complaints',{method:'POST',headers,body:JSON.stringify({kind:'SUGGESTION',content})});assert.equal(complaint.status,200,await complaint.text());a.on('dialog',d=>d.accept('已受理，感谢建议'));await a.getByRole('button',{name:/投诉与建议管理/}).first().click();await a.getByRole('button',{name:/刷新数据/}).click();const row=a.locator('tr').filter({hasText:content});await row.waitFor();await row.getByRole('button',{name:'受理'}).click();await a.getByText('处理状态已更新').waitFor();const records=await (await fetch(backend+'/api/v1/me/complaints',{headers})).json();assert.equal(records.find(x=>x.content===content).status,'HANDLING');console.log('PASS: merchant coupon -> customer claim and customer complaint -> admin handling')
  if(process.env.CLOUDTEA_BROWSER_SMOKE_OUTPUT){const output=path.resolve(process.env.CLOUDTEA_BROWSER_SMOKE_OUTPUT);fs.mkdirSync(path.dirname(output),{recursive:true});fs.writeFileSync(output,JSON.stringify({at:new Date().toISOString(),merchant,admin,backend,passed:true,merchantModules:merchantNames,adminModules:adminNames,couponClaim:true,complaintHandling:true,javascriptErrors:errors,cloudbaseNotice:'When shown, entered through the visible confirmation button'},null,2)+'\n')}
}finally{await browser.close()}}
run().catch(e=>{console.error(e);process.exitCode=1})
