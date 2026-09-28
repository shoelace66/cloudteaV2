// Run only against an explicitly isolated demo instance; creates synthetic inventory changes.
const {chromium}=require('playwright'),assert=require('node:assert/strict'),fs=require('node:fs'),path=require('node:path')
const api=process.env.CLOUDTEA_TEST_API||'http://127.0.0.1:18083',web=process.env.CLOUDTEA_TEST_WEB||'http://127.0.0.1:18084'
const output=path.resolve(__dirname,'../docs/evidence/release-closure/foundation');fs.mkdirSync(output,{recursive:true})
async function read(url){const r=await fetch(api+url,{headers:{'X-Dev-Actor':'owner'}});assert(r.ok);return r.json()}
async function main(){
  assert.equal((await read('/api/v1/public/runtime')).demoMode,true,'Requires isolated demo instance')
  const channel=process.env.CLOUDTEA_BROWSER_CHANNEL||(process.platform==='win32'?'msedge':undefined)
  const browser=await chromium.launch(channel?{channel}:{})
  try{
    const page=await browser.newPage({viewport:{width:1440,height:1080}}),errors=[]
    page.on('pageerror',e=>errors.push(e.message))
    await page.goto(web);await page.getByRole('button',{name:'库存盘点'}).click()
    const table=page.locator('.inventory table').first();await table.locator('tbody tr').first().waitFor()
    const first=table.locator('tbody tr').first(),name=await first.locator('td').nth(1).innerText(),before=Number(await first.locator('td').nth(2).innerText())
    await first.locator('input[type=number]').fill('2')
    let lost=false,keys=[]
    await page.route('**/merchant/inventory/adjustments',async route=>{keys.push(route.request().headers()['idempotency-key']);if(!lost){lost=true;await route.fetch();await route.abort('failed')}else await route.continue()})
    await page.getByRole('button',{name:'提交整批调整',exact:true}).click()
    await page.locator('.inventory [role=alert]').waitFor()
    assert.equal(await first.locator('input[type=number]').isDisabled(),true)
    await page.getByRole('button',{name:'提交整批调整',exact:true}).click()
    await page.getByRole('status').filter({hasText:'调整已入账'}).waitFor()
    assert.equal(keys.length,2);assert.equal(keys[0],keys[1])
    await page.waitForFunction(({name,want})=>[...document.querySelectorAll('.inventory table:first-of-type tbody tr')].some(r=>r.children[1]?.textContent===name&&Number(r.children[2]?.textContent)===want),{name,want:before+2})
    await first.locator('input[type=checkbox]').check()
    await page.getByRole('button',{name:'创建所选盘点',exact:true}).click()
    const count=page.locator('.inventory label').filter({hasText:'实盘'}).locator('input')
    await count.fill(String(before+1))
    await page.getByRole('button',{name:'确认盘点差异',exact:true}).click()
    await page.getByRole('status').filter({hasText:'盘点差异已入账'}).waitFor()
    await page.waitForFunction(({name,want})=>[...document.querySelectorAll('.inventory table:first-of-type tbody tr')].some(r=>r.children[1]?.textContent===name&&Number(r.children[2]?.textContent)===want),{name,want:before+1})
    assert.deepEqual(errors,[])
    await page.screenshot({path:path.join(output,'inventory-desktop.png'),fullPage:true})
    fs.writeFileSync(path.join(output,'inventory-browser.json'),JSON.stringify({status:'PASS',finishedAt:new Date().toISOString(),checks:['lost response uses same key and freezes edit','no duplicate adjustment','owner stocktake posts difference once','no browser page errors'],nativeWechat:false},null,2))
    console.log('PASS inventory adjustment, uncertain-response replay and owner stocktake')
  }finally{await browser.close()}
}
main().catch(e=>{console.error(e);process.exitCode=1})
