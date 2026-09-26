const config = require('./config')
App({
  globalData: { ...config, accessToken: '' },
  onShow() { require('./utils/customer-agent-store').store.setBackground(false) },
  onHide() { require('./utils/customer-agent-store').store.setBackground(true) },
  resetCustomerAgent() { require('./utils/customer-agent-store').store.syncScope(true) },
  onLaunch() {
    const version = wx.getAccountInfoSync().miniProgram.envVersion
    this.globalData.demoMode = config.demoMode && version === 'develop'
    const session = wx.getStorageSync('cloudtea-session')
    if (session && Date.parse(session.expiresAt) > Date.now()) {
      this.globalData.accessToken = session.accessToken
      this.globalData.storeId = session.storeId
      if (session.tenantId) this.globalData.tenantId = session.tenantId
    }
  },
  async login() {
    const code = await new Promise((resolve,reject) => wx.login({success:r=>resolve(r.code),fail:reject}))
    const { request } = require('./utils/request')
    const session = await request({url:'/api/v1/auth/wechat',method:'POST',data:{code}})
    wx.setStorageSync('cloudtea-session',session)
    this.globalData.accessToken=session.accessToken; this.globalData.storeId=session.storeId
    if (session.tenantId) this.globalData.tenantId=session.tenantId
    this.resetCustomerAgent()
    return session
  }
})
