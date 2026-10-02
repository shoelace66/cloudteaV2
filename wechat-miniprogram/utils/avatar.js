const {request}=require('./request')
const MAX_BYTES=2*1024*1024
function avatarSource(value) {
  if(typeof value!=='string'||!value)return ''
  if(/^\/api\/v1\/public\/avatars\/[0-9a-f-]{36}$/i.test(value))return String(getApp().globalData.apiBaseUrl||'').replace(/\/$/,'')+value
  return /^https:\/\//i.test(value)?value:''
}
function scope(){const d=getApp().globalData;return [d.accessToken||'',d.tenantId||'',d.storeId||'',d.scopeVersion||0].join('|')}
function cacheProfile(profile){const app=getApp();app.globalData.customerProfile=profile;app.globalData.customerProfileScope=scope();return profile}
function showProfile(profile){return profile?{...profile,avatarSrc:avatarSource(profile.avatar_url)}:null}
async function uploadAvatar(filePath) {
  if(!filePath)throw new Error('请选择头像图片')
  const started=scope()
  const imageBase64=await new Promise((resolve,reject)=>wx.getFileSystemManager().readFile({filePath,encoding:'base64',success:r=>resolve(r.data),fail:()=>reject(new Error('无法读取图片，请重新选择'))}))
  if(typeof imageBase64!=='string'||!imageBase64)throw new Error('图片内容为空，请重新选择')
  const bytes=imageBase64.length*3/4-(imageBase64.endsWith('==')?2:imageBase64.endsWith('=')?1:0)
  if(bytes>MAX_BYTES)throw new Error('头像不能超过 2MB，请裁剪或选择较小图片')
  // Temporary avatar paths have no reliable extension. Detect the bytes, then let the server fully decode and normalize.
  const mediaType=imageBase64.startsWith('/9j/')?'image/jpeg':imageBase64.startsWith('iVBORw0KGgo')?'image/png':''
  if(!mediaType)throw new Error('请选择 JPG 或 PNG 图片')
  if(started!==scope())throw new Error('登录状态或门店已变化，请重新选择头像')
  return request({url:'/api/v1/me/profile/avatar',method:'POST',data:{imageBase64,mediaType}})
}
module.exports={avatarSource,cacheProfile,showProfile,scope,uploadAvatar}
