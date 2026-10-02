const test = require('node:test')
const assert = require('node:assert/strict')
const fs = require('node:fs')
const vm = require('node:vm')
const path = require('node:path')

function mount(respond, settings = {}) {
  const calls = [], initialized = [], removed = []
  const app = { globalData: { apiTransport:'cloudbase', cloudbaseEnvId:'demo-env', cloudbaseServiceName:'cloudtea-api', apiBaseUrl:'https://example.com', demoMode:true, accessToken:'', ...settings } }
  const wx = {
    cloud: {init: value => initialized.push(value), callContainer: async value => {calls.push(value);return respond(value,app)}},
    request: value => {calls.push(value);Promise.resolve().then(()=>respond(value,app)).then(value.success,value.fail)},
    removeStorageSync: value => removed.push(value),
    getFileSystemManager: () => ({readFile: value => value.success({data:value.encoding==='base64'?Buffer.from([0,255,13,10,128]).toString('base64'):Uint8Array.from([0,255,13,10,128]).buffer})})
  }
  const context = {module:{exports:{}},getApp:()=>app,wx,Uint8Array}
  vm.runInNewContext(fs.readFileSync(path.resolve(__dirname,'../wechat-miniprogram/utils/request.js'),'utf8'),context)
  return {...context.module.exports,app,wx,calls,initialized,removed}
}

test('native cloud transport selects the bound environment and service, initializes once', async()=>{
  const m=mount(()=>({statusCode:200,data:'{"ok":true}'}))
  assert.equal((await m.request({url:'/api/v1/public/stores'})).ok,true)
  await m.request({url:'/api/v1/me/cart'})
  assert.equal(m.initialized.length,1)
  assert.equal(m.calls[0].config.env,'demo-env')
  assert.equal(m.calls[0].path,'/api/v1/public/stores')
  assert.equal(m.calls[0].header['X-WX-SERVICE'],'cloudtea-api')
  assert.equal(m.calls[0].header['X-Dev-Actor'],'customer')
  assert.equal(m.calls[0].timeout,60000)
  assert.equal(m.calls[0].url,undefined)
})
test('business headers and bearer auth survive; a timed-out write is never replayed',async()=>{
  const m=mount(()=>{throw {errMsg:'cloud.callContainer:fail 102002 请求超时'}},{accessToken:'token'})
  await assert.rejects(m.request({url:'/api/v1/orders',method:'POST',data:{quoteId:'quote'},header:{'Idempotency-Key':'key','X-WX-SERVICE':'wrong'}}),e=>e.code==='NETWORK_ERROR'&&/正在启动/.test(e.message)&&/102002/.test(e.detail))
  assert.equal(m.calls.length,1)
  assert.equal(m.calls[0].header.Authorization,'Bearer token')
  assert.equal(m.calls[0].header['Idempotency-Key'],'key')
  assert.equal(m.calls[0].header['X-WX-SERVICE'],'cloudtea-api')
  assert.equal(m.calls[0].header['X-Dev-Actor'],undefined)
})
test('missing native capability does not fall back to an unauthorized HTTP domain',async()=>{
  const m=mount(()=>{throw new Error('must not call')})
  delete m.wx.cloud
  await assert.rejects(m.request({url:'/api/v1/me/cart'}),e=>e.code==='CLOUD_UNAVAILABLE')
  assert.equal(m.calls.length,0)
})
test('HTTP fallback retains the actual domain rejection',async()=>{
  const m=mount(()=>{throw {errMsg:'request:fail url not in domain list'}},{apiTransport:'http'})
  await assert.rejects(m.request({url:'/api/v1/public/stores'}),e=>/服务器域名/.test(e.message)&&e.detail.includes('domain list'))
  assert.equal(m.calls[0].url,'https://example.com/api/v1/public/stores')
})
test('cold-start HTTP errors remain distinct from authentication failures',async()=>{
  const m=mount(()=>({statusCode:502,data:'<html>Bad Gateway</html>'}))
  await assert.rejects(m.request({url:'/api/v1/public/stores'}),e=>e.status===502&&/正在启动/.test(e.message))
  assert.equal(m.removed.length,0)
})
test('401 clears only the session used by the failed request',async()=>{
  const m=mount(()=>({statusCode:401,data:{error:{code:'UNAUTHORIZED',message:'登录过期'}}}),{accessToken:'old'})
  await assert.rejects(m.request({url:'/api/v1/me/cart'}),e=>e.code==='UNAUTHORIZED')
  assert.equal(m.app.globalData.accessToken,'')
  assert.deepEqual(m.removed,['cloudtea-session'])
  const newer=mount((_,app)=>{app.globalData.accessToken='new';return {statusCode:401,data:{}}},{accessToken:'old'})
  await assert.rejects(newer.request({url:'/api/v1/me/cart'}))
  assert.equal(newer.app.globalData.accessToken,'new')
  assert.equal(newer.removed.length,0)
})
test('multipart image upload still preserves binary file bytes',async()=>{
  const m=mount(()=>({statusCode:200,data:{source:'REAL_MODEL'}}))
  await m.uploadFile({url:'/api/v1/me/tea-recognition',filePath:'/tmp/tea.jpg'})
  const call=m.calls[0], buffer=Buffer.from(call.data)
  assert.equal(call.path,'/api/v1/me/tea-recognition')
  assert.equal(call.method,'POST')
  assert.match(call.header['content-type'],/^multipart\/form-data; boundary=cloudtea-/)
  assert(buffer.includes(Buffer.from('filename="upload.jpg"\r\nContent-Type: image/jpeg')))
  assert(buffer.includes(Buffer.from([0,255,13,10,128])))
  assert(buffer.toString('latin1').endsWith('--\r\n'))
})

test('explicit simulator image upload uses HTTP once, while a phone retains native cloud upload',async()=>{
  const simulator=mount(()=>({statusCode:200,data:{}}),{simulatorUploadTransport:'http'})
  simulator.wx.getDeviceInfo=()=>({platform:'devtools'})
  let uploads=0
  simulator.wx.uploadFile=options=>{uploads++;assert.equal(options.url,'https://example.com/api/v1/me/tea-recognition');assert.equal(options.header['X-Dev-Actor'],'customer');options.success({statusCode:200,data:'{"source":"REAL_MODEL"}'})}
  assert.equal((await simulator.uploadFile({url:'/api/v1/me/tea-recognition',filePath:'/tea.jpg'})).source,'REAL_MODEL');assert.equal(uploads,1);assert.equal(simulator.calls.length,0)
  const phone=mount(()=>({statusCode:200,data:{transcript:'茶'}}),{simulatorUploadTransport:'http'})
  phone.wx.getDeviceInfo=()=>({platform:'ios'})
  phone.wx.uploadFile=()=>assert.fail('Phone must not use the simulator override')
  await phone.uploadFile({url:'/api/v1/me/tea-recognition',filePath:'/tea.jpg'});assert.equal(phone.calls.length,1);assert(phone.calls[0].data instanceof ArrayBuffer)
})

test('audio uses JSON on native cloud for both simulator and phones and preserves bytes and auth',async()=>{
  for (const platform of ['devtools','ios','android']) {
    const response={transcript:'红茶',source:'REAL_MODEL',requiresUserConfirmation:true,providerRequestId:'trace-1'}
    const m=mount(()=>({statusCode:200,data:response}),{simulatorUploadTransport:'http',accessToken:'customer-token'})
    m.wx.getDeviceInfo=()=>({platform})
    m.wx.uploadFile=()=>assert.fail('Audio must not use the binary upload endpoint')
    assert.equal(await m.uploadAudio('/tmp/voice.MP3'),response)
    assert.equal(m.calls.length,1)
    const call=m.calls[0]
    assert.equal(call.path,'/api/v1/transcriptions')
    assert.equal(call.method,'POST')
    assert.equal(call.header['content-type'],'application/json')
    assert.equal(call.header.Authorization,'Bearer customer-token')
    assert.equal(call.header['X-Dev-Actor'],undefined)
    assert.equal(call.data.mediaType,'audio/mpeg')
    assert.equal(call.data.filename,'voice.mp3')
    assert.equal(call.data.language,'16k_zh')
    assert.deepEqual(Buffer.from(call.data.audioBase64,'base64'),Buffer.from([0,255,13,10,128]))
  }
})

test('audio keeps the configured HTTP channel and supports each accepted recording format',async()=>{
  for (const [extension,mediaType] of Object.entries({wav:'audio/wav',m4a:'audio/mp4',aac:'audio/aac'})) {
    const m=mount(()=>({statusCode:200,data:{transcript:'茶'}}),{apiTransport:'http'})
    await m.uploadAudio(`/voice.${extension}`)
    assert.equal(m.calls[0].url,'https://example.com/api/v1/transcriptions')
    assert.equal(m.calls[0].data.mediaType,mediaType)
    assert.equal(m.calls[0].header['X-Dev-Actor'],'customer')
  }
})

test('invalid, empty, oversized and unreadable recordings fail before any network request',async()=>{
  const m=mount(()=>assert.fail('Invalid audio must not be uploaded'))
  await assert.rejects(m.uploadAudio('/voice.ogg'),e=>e.code==='UNSUPPORTED_AUDIO_TYPE')
  await assert.rejects(m.uploadAudio('/voice.constructor'),e=>e.code==='UNSUPPORTED_AUDIO_TYPE')
  await assert.rejects(m.uploadAudio(''),e=>e.code==='UNSUPPORTED_AUDIO_TYPE')
  m.wx.getFileSystemManager=()=>({readFile:options=>options.success({data:''})})
  await assert.rejects(m.uploadAudio('/voice.mp3'),e=>e.code==='EMPTY_AUDIO')
  m.wx.getFileSystemManager=()=>({readFile:options=>options.success({data:Buffer.alloc(3*1024*1024+1).toString('base64')})})
  await assert.rejects(m.uploadAudio('/voice.mp3'),e=>e.code==='AUDIO_TOO_LARGE')
  m.wx.getFileSystemManager=()=>({readFile:options=>options.fail({errMsg:'readFile:fail no such file'})})
  await assert.rejects(m.uploadAudio('/voice.mp3'),e=>e.code==='AUDIO_READ_FAILED'&&/重新录音/.test(e.message))
  assert.equal(m.calls.length,0)
})

test('audio accepts exactly 3 MB and never retries a failed write on another channel',async()=>{
  const m=mount(()=>{throw {errMsg:'cloud.callContainer:fail 102002 请求超时'}})
  m.wx.getFileSystemManager=()=>({readFile:options=>options.success({data:Buffer.alloc(3*1024*1024).toString('base64')})})
  m.wx.uploadFile=()=>assert.fail('A failed audio request must not be replayed')
  await assert.rejects(m.uploadAudio('/voice.wav'),e=>e.code==='NETWORK_ERROR')
  assert.equal(m.calls.length,1)
  assert.equal(Buffer.from(m.calls[0].data.audioBase64,'base64').length,3*1024*1024)
})

test('audio preserves server errors and clears expired auth through the shared request path',async()=>{
  const m=mount(()=>({statusCode:401,data:{error:{code:'UNAUTHORIZED',message:'登录过期'}}}),{accessToken:'expired'})
  await assert.rejects(m.uploadAudio('/voice.mp3'),e=>e.status===401&&e.code==='UNAUTHORIZED')
  assert.equal(m.app.globalData.accessToken,'')
  assert.deepEqual(m.removed,['cloudtea-session'])
  const unavailable=mount(()=>({statusCode:503,data:{error:{code:'ASR_NOT_CONFIGURED',message:'语音服务暂不可用'}}}))
  await assert.rejects(unavailable.uploadAudio('/voice.mp3'),e=>e.code==='ASR_NOT_CONFIGURED'&&e.message==='语音服务暂不可用')
  assert.equal(unavailable.calls.length,1)
})
test('store switching blocks writes before contacting the cloud',async()=>{
  const m=mount(()=>{throw new Error('must not call')},{switchingStore:true})
  await assert.rejects(m.request({url:'/api/v1/me/cart/sku',method:'PUT'}),e=>e.code==='STORE_SWITCHING')
  assert.equal(m.calls.length,0)
})
