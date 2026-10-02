const config = require('./config')
App({
  globalData: { ...config, accessToken: '', customerProfile: null, customerProfileScope: '' },
  onShow() { require('./utils/customer-agent-store').store.setBackground(false) },
  onHide() { require('./utils/customer-agent-store').store.setBackground(true) },
  resetCustomerAgent() { this.globalData.customerProfile=null;this.globalData.customerProfileScope='';require('./utils/customer-agent-store').store.syncScope(true);require('./utils/marketing').marketing.reset() },
  onLaunch(options = {}) {
    this.globalData.uiLaunchPage = options.path || 'pages/home/index'
    const version = wx.getAccountInfoSync().miniProgram.envVersion
    this.globalData.demoMode = config.demoMode && version === 'develop'
    const session = wx.getStorageSync('cloudtea-session')
    if (session && Date.parse(session.expiresAt) > Date.now()) {
      this.globalData.accessToken = session.accessToken
      this.globalData.storeId = session.storeId
      if (session.tenantId) this.globalData.tenantId = session.tenantId
      this.globalData.scopeVersion = session.scopeVersion || 1
    }
  },
  async login(storeId = this.globalData.storeId) {
    const code = await new Promise((resolve,reject) => wx.login({success:r=>resolve(r.code),fail:reject}))
    const { request } = require('./utils/request')
    const session = await request({url:'/api/v1/auth/wechat',method:'POST',data:{code,storeId}})
    wx.setStorageSync('cloudtea-session',session)
    this.globalData.accessToken=session.accessToken; this.globalData.storeId=session.storeId
    if (session.tenantId) this.globalData.tenantId=session.tenantId
    this.globalData.scopeVersion=session.scopeVersion
    this.resetCustomerAgent()
    return session
  },
  async switchStore(storeId) {
    if(this.globalData.switchingStore)throw new Error('正在切换门店')
    this.globalData.switchingStore=true
    this.resetCustomerAgent()
    try {
      const {request}=require('./utils/request')
      const session=await request({url:'/api/v1/auth/store-switch',method:'POST',data:{storeId,expectedScopeVersion:this.globalData.scopeVersion||1}})
      wx.setStorageSync('cloudtea-session',session)
      Object.assign(this.globalData,{accessToken:session.accessToken,tenantId:session.tenantId,storeId:session.storeId,scopeVersion:session.scopeVersion})
      this.resetCustomerAgent()
      return session
    } catch(error) {
      if(error.code==='NETWORK_ERROR'||error.status===401){
        this.globalData.accessToken='';this.globalData.storeId=storeId
        wx.removeStorageSync('cloudtea-session');this.resetCustomerAgent()
        throw new Error('切店结果未确认，请重新微信登录所选门店；不要重复提交原订单')
      }
      throw error
    } finally {this.globalData.switchingStore=false}
  }
})
