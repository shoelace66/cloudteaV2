const { request } = require('../../utils/request')

Page({
  data: { demo: false, loggedIn: false, error: '', bookings: 0, orders: 0, preferences: 0 },
  onShow() {
    const { demoMode, accessToken } = getApp().globalData
    this.setData({ demo: demoMode, loggedIn: !!accessToken })
    return this.load()
  },
  async login() {
    try { await getApp().login(); await this.onShow() }
    catch (error) { this.setData({ error: error.message || '微信登录失败' }) }
  },
  async logout() {
    try { await request({ url: '/api/v1/auth/logout', method: 'POST' }) }
    catch (error) { /* Always clear the local session when the network is unavailable. */ }
    finally {
      getApp().globalData.accessToken = ''
      if (getApp().resetCustomerAgent) getApp().resetCustomerAgent()
      wx.removeStorageSync('cloudtea-session')
      await this.onShow()
    }
  },
  async load() {
    const generation = this.loadGeneration = (this.loadGeneration || 0) + 1
    if (!this.data.loggedIn && !this.data.demo) {
      this.setData({ bookings: 0, orders: 0, preferences: 0, error: '' })
      return
    }
    try {
      const [bookings, orders, preferences] = await Promise.all([
        request({ url: '/api/v1/me/bookings' }),
        request({ url: '/api/v1/orders' }),
        request({ url: '/api/v1/me/preferences' })
      ])
      if (generation !== this.loadGeneration) return
      this.setData({ bookings: bookings.length, orders: orders.length, preferences: preferences.filter(item => item.active).length, error: '' })
    } catch (error) {
      if (generation === this.loadGeneration) this.setData({ error: error.message })
    }
  },
  goBookings() { wx.navigateTo({ url: '/pages/booking/index' }) },
  goOrders() { wx.navigateTo({ url: '/pages/orders/index' }) },
  goPreferences() { wx.navigateTo({ url: '/pages/preferences/index' }) },
  goTickets() { wx.navigateTo({ url: '/pages/tickets/index' }) },
  goAccountLink() { wx.navigateTo({ url: '/pages/account-link/index' }) }
})
