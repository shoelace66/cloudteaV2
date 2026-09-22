const config = require('./config')
App({
  globalData: { ...config, accessToken: '' },
  onLaunch() {
    const version = wx.getAccountInfoSync().miniProgram.envVersion
    this.globalData.demoMode = config.demoMode && version === 'develop'
    const session = wx.getStorageSync('cloudtea-session')
    if (session && Date.parse(session.expiresAt) > Date.now()) {
      this.globalData.accessToken = session.accessToken
      this.globalData.storeId = session.storeId
    }
  },
  async login() {
    const code = await new Promise((resolve,reject) => wx.login({success:r=>resolve(r.code),fail:reject}))
    const { request } = require('./utils/request')
    const session = await request({url:'/api/v1/auth/wechat',method:'POST',data:{code}})
    wx.setStorageSync('cloudtea-session',session)
    this.globalData.accessToken=session.accessToken; this.globalData.storeId=session.storeId
    return session
  }
})
