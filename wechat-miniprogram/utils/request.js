function authHeaders(actor='customer') {
  const app=getApp()
  if(app.globalData.accessToken)return {Authorization:`Bearer ${app.globalData.accessToken}`}
  return app.globalData.demoMode ? {'X-Dev-Actor':actor} : {}
}
let initializedEnv = ''
function connectionError(error = {}) {
  const detail = error.errMsg || error.message || ''
  let message = '无法连接服务，请检查网络后重试'
  if (/domain list|合法域名/i.test(detail)) message = '请求域名未获微信授权，请检查小程序服务器域名配置'
  else if (/timeout|timed out|超时|102002/i.test(detail)) message = '连接超时，演示服务可能正在启动，请稍后点击重试'
  else if (/permission|unauthorized|not authorized|权限|未授权/i.test(detail)) message = '云服务访问未授权，请检查小程序与云环境关联'
  return {code:'NETWORK_ERROR',message,detail}
}
function callCloud(options) {
  const settings = getApp().globalData
  if (!wx.cloud || typeof wx.cloud.callContainer !== 'function')
    return Promise.reject({code:'CLOUD_UNAVAILABLE',message:'当前微信不支持云服务访问，请更新微信后重试'})
  try {
    if (initializedEnv !== settings.cloudbaseEnvId) {
      wx.cloud.init({env:settings.cloudbaseEnvId})
      initializedEnv = settings.cloudbaseEnvId
    }
    return wx.cloud.callContainer({
      config:{env:settings.cloudbaseEnvId},path:options.url,
      method:options.method,data:options.data,timeout:60000,
      header:{...options.header,'X-WX-SERVICE':settings.cloudbaseServiceName}
    })
  } catch (error) { return Promise.reject(error) }
}
function request({url,method='GET',data,actor='customer',header={}}) {
  const app=getApp()
  const tokenAtStart = app.globalData.accessToken
  if(app.globalData.switchingStore && method!=='GET' && url!=='/api/v1/auth/store-switch')
    return Promise.reject({code:'STORE_SWITCHING',message:'正在切换门店，请稍后重试'})
  const headers = {'content-type':'application/json',...authHeaders(actor),...header}
  return new Promise((resolve,reject)=>{
    const success=res=>{
      if (typeof res.data === 'string') { try { res.data=JSON.parse(res.data) } catch (_) {} }
      if(res.statusCode>=200&&res.statusCode<300)return resolve(res.data)
      if(res.statusCode===401 && app.globalData.accessToken === tokenAtStart){app.globalData.accessToken='';wx.removeStorageSync('cloudtea-session');if(app.resetCustomerAgent)app.resetCustomerAgent()}
      reject({status:res.statusCode,code:res.data?.error?.code||'HTTP_ERROR',message:res.data?.error?.message||(res.statusCode===502||res.statusCode===503?'演示服务正在启动或暂不可用，请稍后点击重试':'服务暂不可用')})
    }
    const fail=error=>reject(error.code==='CLOUD_UNAVAILABLE'?error:connectionError(error))
    if (app.globalData.apiTransport === 'cloudbase') {
      callCloud({url,method,data,header:headers}).then(success,fail)
      return
    }
    wx.request({url:`${app.globalData.apiBaseUrl}${url}`,method,data,timeout:15000,header:headers,success,fail})
  })
}
async function uploadFile({url,filePath,formData={}}) {
  const settings=getApp().globalData
  const simulatorHttp=settings.simulatorUploadTransport==='http'&&wx.getDeviceInfo?.().platform==='devtools'
  // Select one transport before uploading; never replay a failed write on another channel.
  if (settings.apiTransport === 'cloudbase'&&!simulatorHttp) {
    const file = await new Promise((resolve,reject)=>wx.getFileSystemManager().readFile({filePath,success:r=>resolve(r.data),fail:reject}))
    const boundary = 'cloudtea-' + uuid()
    const extension = (filePath.match(/\.([a-z0-9]+)$/i)||[])[1] || 'bin'
    const type = {jpg:'image/jpeg',jpeg:'image/jpeg',png:'image/png',webp:'image/webp',mp3:'audio/mpeg',wav:'audio/wav',m4a:'audio/mp4',aac:'audio/aac'}[extension.toLowerCase()] || 'application/octet-stream'
    let prefix = ''
    for (const key of Object.keys(formData)) prefix += `--${boundary}\r\nContent-Disposition: form-data; name="${key}"\r\n\r\n${formData[key]}\r\n`
    prefix += `--${boundary}\r\nContent-Disposition: form-data; name="file"; filename="upload.${extension}"\r\nContent-Type: ${type}\r\n\r\n`
    const suffix = `\r\n--${boundary}--\r\n`
    const bytes = new Uint8Array(file), body = new Uint8Array(prefix.length + bytes.length + suffix.length)
    for (let i=0;i<prefix.length;i++) body[i]=prefix.charCodeAt(i)
    body.set(bytes,prefix.length)
    for (let i=0;i<suffix.length;i++) body[prefix.length+bytes.length+i]=suffix.charCodeAt(i)
    return request({url,method:'POST',data:body.buffer,header:{'content-type':`multipart/form-data; boundary=${boundary}`}})
  }
  return new Promise((resolve,reject)=>wx.uploadFile({url:`${getApp().globalData.apiBaseUrl}${url}`,filePath,name:'file',header:authHeaders(),formData,
    success:r=>{try{const body=JSON.parse(r.data);if(r.statusCode>=200&&r.statusCode<300)resolve(body);else reject(new Error(body.error?.message||'上传失败'))}catch(e){reject(e)}},fail:e=>reject(connectionError(e))}))
}
async function uploadAudio(filePath) {
  const extension = (String(filePath || '').match(/\.([a-z0-9]+)$/i) || [])[1]?.toLowerCase()
  const mediaType = {mp3:'audio/mpeg',wav:'audio/wav',m4a:'audio/mp4',aac:'audio/aac'}[extension]
  if (typeof mediaType !== 'string') throw {code:'UNSUPPORTED_AUDIO_TYPE',message:'仅支持 MP3、WAV、M4A 或 AAC 短语音'}
  // JSON keeps audio bytes intact through the same authenticated cloud channel as other requests.
  const audioBase64 = await new Promise((resolve,reject)=>wx.getFileSystemManager().readFile({
    filePath,encoding:'base64',success:r=>resolve(r.data),
    fail:()=>reject({code:'AUDIO_READ_FAILED',message:'无法读取录音，请重新录音或使用文字输入'})
  }))
  if (!audioBase64) throw {code:'EMPTY_AUDIO',message:'录音内容为空，请重新录音'}
  const size = audioBase64.length * 3 / 4 - (audioBase64.endsWith('==') ? 2 : audioBase64.endsWith('=') ? 1 : 0)
  if (size > 3 * 1024 * 1024) throw {code:'AUDIO_TOO_LARGE',message:'短语音文件不能超过 3MB，请缩短录音'}
  return request({url:'/api/v1/transcriptions',method:'POST',data:{audioBase64,mediaType,filename:`voice.${extension}`,language:'16k_zh'}})
}
function uuid(){return'xxxxxxxx-xxxx-4xxx-yxxx-xxxxxxxxxxxx'.replace(/[xy]/g,c=>{const r=Math.random()*16|0;return(c==='x'?r:(r&3|8)).toString(16)})}
module.exports={request,uuid,uploadAudio,uploadFile}
