function authHeaders(actor='customer') {
  const app=getApp()
  if(app.globalData.accessToken)return {Authorization:`Bearer ${app.globalData.accessToken}`}
  return app.globalData.demoMode ? {'X-Dev-Actor':actor} : {}
}
function request({url,method='GET',data,actor='customer',header={}}) {
  const app=getApp()
  const tokenAtStart = app.globalData.accessToken
  if(app.globalData.switchingStore && method!=='GET' && url!=='/api/v1/auth/store-switch')
    return Promise.reject({code:'STORE_SWITCHING',message:'正在切换门店，请稍后重试'})
  return new Promise((resolve,reject)=>wx.request({
    url:`${app.globalData.apiBaseUrl}${url}`,method,data,timeout:15000,
    header:{'content-type':'application/json',...authHeaders(actor),...header},
    success:res=>{
      if(res.statusCode>=200&&res.statusCode<300)return resolve(res.data)
      if(res.statusCode===401 && app.globalData.accessToken === tokenAtStart){app.globalData.accessToken='';wx.removeStorageSync('cloudtea-session');if(app.resetCustomerAgent)app.resetCustomerAgent()}
      reject({status:res.statusCode,code:res.data?.error?.code||'HTTP_ERROR',message:res.data?.error?.message||'服务暂不可用'})
    },fail:()=>reject({code:'NETWORK_ERROR',message:'无法连接服务，请检查网络和后端地址'})
  }))
}
function uploadAudio(filePath) {
  return new Promise((resolve,reject)=>wx.uploadFile({url:`${getApp().globalData.apiBaseUrl}/api/v1/transcriptions`,filePath,name:'file',header:authHeaders(),formData:{language:'16k_zh'},
    success:r=>{try{const body=JSON.parse(r.data);if(r.statusCode<300)resolve(body);else reject(new Error(body.error?.message||'识别失败'))}catch(e){reject(e)}},fail:()=>reject(new Error('语音上传失败，可继续使用文字'))}))
}
function uuid(){return'xxxxxxxx-xxxx-4xxx-yxxx-xxxxxxxxxxxx'.replace(/[xy]/g,c=>{const r=Math.random()*16|0;return(c==='x'?r:(r&3|8)).toString(16)})}
module.exports={request,uuid,uploadAudio}
