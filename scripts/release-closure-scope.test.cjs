const test=require('node:test'),assert=require('node:assert/strict'),vm=require('node:vm'),fs=require('node:fs'),path=require('node:path')
function harness(send){
  let app,cleared=0,resets=0,saved
  const context={App:value=>{app=value},require:name=>name==='./config'?{storeId:'old',tenantId:'tenant'}:name==='./utils/request'?{request:send}:{store:{syncScope(){resets++}},marketing:{reset(){resets++}}},wx:{removeStorageSync(){cleared++},setStorageSync(key,value){saved=value}}}
  vm.runInNewContext(fs.readFileSync(path.join(__dirname,'../wechat-miniprogram/app.js'),'utf8'),context)
  app.globalData.accessToken='old-token';app.globalData.scopeVersion=3
  return {app,cleared:()=>cleared,resets:()=>resets,saved:()=>saved}
}
test('successful store switch replaces token and scope and clears private agent state',async()=>{
  const calls=[],h=harness(async r=>{calls.push(r);return {accessToken:'new-token',storeId:'new',tenantId:'tenant',scopeVersion:4}})
  await h.app.switchStore('new')
  assert.equal(calls[0].data.expectedScopeVersion,3)
  assert.equal(h.app.globalData.accessToken,'new-token');assert.equal(h.app.globalData.storeId,'new')
  assert.equal(h.app.globalData.scopeVersion,4);assert.equal(h.app.globalData.switchingStore,false)
  assert.equal(h.saved().accessToken,'new-token');assert(h.resets()>0)
})
test('lost switch response drops obsolete credentials and retains target for re-login',async()=>{
  const h=harness(async()=>{throw {code:'NETWORK_ERROR'}})
  await assert.rejects(h.app.switchStore('new'),/重新微信登录/)
  assert.equal(h.app.globalData.accessToken,'');assert.equal(h.app.globalData.storeId,'new')
  assert.equal(h.cleared(),1);assert.equal(h.app.globalData.switchingStore,false)
})
test('definite rejected switch keeps original authenticated store',async()=>{
  const h=harness(async()=>{throw {status:409,code:'STORE_UNAVAILABLE'}})
  await assert.rejects(h.app.switchStore('unavailable'))
  assert.equal(h.app.globalData.accessToken,'old-token');assert.equal(h.app.globalData.storeId,'old')
  assert.equal(h.cleared(),0)
})
test('concurrent store switch cannot start another mutation',async()=>{
  let finish,calls=0
  const h=harness(()=>{calls++;return new Promise(resolve=>{finish=resolve})})
  const first=h.app.switchStore('new')
  await assert.rejects(h.app.switchStore('other'),/正在切换/)
  assert.equal(calls,1)
  finish({accessToken:'new-token',storeId:'new',tenantId:'tenant',scopeVersion:4});await first
})
