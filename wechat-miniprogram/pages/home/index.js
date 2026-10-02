const { request } = require('../../utils/request')
const { marketing } = require('../../utils/marketing')
const { visual, reducedMotion } = require('../../utils/presentation')
const { slides } = require('../../utils/home-content')
Page({
  data: { store: null, slides: slides([]), current: 0, products: [], discounts: [], membership: null, coupons: 0, loading: true, error: '', reduced: false, visible: false, intro: false },
  onLoad(options) {
    const app = getApp(); const replay = options.replay === '1' || app.globalData.replayBrand
    app.globalData.replayBrand = false
    const first = !app.globalData.brandIntroShown && (!app.globalData.uiLaunchPage || app.globalData.uiLaunchPage === 'pages/home/index')
    if (first || replay) app.globalData.brandIntroShown = true
    this.setData({ intro: !!(first || replay) && !reducedMotion(), reduced: reducedMotion() })
    this.load()
  },
  onShow(){if(typeof this.getTabBar==='function')this.getTabBar()?.syncSelected(); const app = getApp(); if (app.globalData.replayBrand) { app.globalData.replayBrand = false; this.setData({ intro: !reducedMotion() }) } this.setData({ visible: true, reduced: reducedMotion() }); if (this.stamp && this.stamp !== marketing.sync()) this.load(); this.observeHero() },
  onReady() { this.ready = true; this.observeHero() },
  observeHero() { if (!this.ready || !this.data.visible || this.heroObserver) return; this.heroObserver = wx.createIntersectionObserver(this, { thresholds: [0, .5, 1] }); this.heroObserver.relativeToViewport().observe('.home-carousel', value => { this.heroVisible = value.intersectionRatio >= .5; this.exposure() }) },
  onHide() { clearTimeout(this.exposureTimer); this.heroObserver?.disconnect(); this.heroObserver = null; this.heroVisible = false; this.setData({ visible: false, intro: false }) },
  onUnload() { this.disposed = true; this.onHide() },
  onPullDownRefresh() { return this.load().finally(() => wx.stopPullDownRefresh()) },
  introDone() { this.setData({ intro: false }); this.exposure() },
  async load() {
    const app = getApp(), stamp = marketing.sync(), sequence = this.sequence = (this.sequence || 0) + 1
    this.stamp = stamp; this.seen = new Set(); clearTimeout(this.exposureTimer)
    this.setData({ loading: true, error: '', membership: null, coupons: 0, current: 0, slides: slides([]), products: [], discounts: [], store: null })
    const valid = () => !this.disposed && sequence === this.sequence && stamp === marketing.sync()
    const scope = '?tenantId=' + encodeURIComponent(app.globalData.tenantId) + '&storeId=' + encodeURIComponent(app.globalData.storeId)
    try {
      const [stores, products, discounts, promotions] = await Promise.all([request({ url: '/api/v1/public/stores' }), request({ url: '/api/v1/public/products' + scope }), request({ url: '/api/v1/public/discounts' + scope }), marketing.list().catch(() => [])])
      if (!valid()) return
      const featured = [...products].sort((a,b) => Number(b.productType === 'TEA') - Number(a.productType === 'TEA')).slice(0,4)
      this.setData({ store: stores.find(item => item.id === app.globalData.storeId) || null, products: featured.map(visual), discounts: discounts.map(item => ({ ...item, priceText: (item.discount_price_fen / 100).toFixed(2) })), slides: slides(promotions) }); this.exposure()
      if (app.globalData.accessToken || app.globalData.demoMode) {
        const [membership, coupons] = await Promise.all([request({ url: '/api/v1/me/membership' }), request({ url: '/api/v1/me/coupons' })]).catch(() => [null, []])
        if (valid()) this.setData({ membership, coupons: coupons.filter(item => item.status === 'AVAILABLE' && Date.parse(item.ends_at) > Date.now()).length })
      }
    } catch (error) { if (valid()) this.setData({ error: error.message || '首页暂时无法加载' }) }
    finally { if (valid()) this.setData({ loading: false }) }
  },
  slideChange(event) { this.setData({ current: event.detail.current }); this.exposure() },
  exposure() {
    clearTimeout(this.exposureTimer)
    const slide = this.data.slides[this.data.current], stamp = this.stamp
    if (!this.data.visible || !this.heroVisible || this.data.intro || !slide?.live || this.seen?.has(slide.id)) return
    this.exposureTimer = setTimeout(() => {
      if (this.data.visible && this.heroVisible && !this.data.intro && this.data.slides[this.data.current]?.id === slide.id && stamp === marketing.sync()) { this.seen.add(slide.id); marketing.event(slide, 'IMPRESSION') }
    }, 1000)
  },
  openSlide(event) { const slide = this.data.slides[event.currentTarget.dataset.index]; if (!slide) return; if (slide.live) { if (this.stamp !== marketing.sync()) return; marketing.event(slide, 'CLICK'); wx.navigateTo({ url: slide.detailPath }) } else this.go({ currentTarget: { dataset: { route: slide.route } } }) },
  go(event) { const route = event.currentTarget.dataset.route; if (['store', 'guide', 'profile', 'orders', 'home'].includes(route)) wx.switchTab({ url: '/pages/' + route + '/index' }); else wx.navigateTo({ url: '/pages/' + route + '/index' }) },
  product(event) { wx.navigateTo({ url: '/pages/product/index?sku=' + encodeURIComponent(event.currentTarget.dataset.sku) }) },
  imageError(event) { const index = Number(event.currentTarget.dataset.index); if (this.data.products[index]) this.setData({ [`products[${index}].image`]: this.data.products[index].fallbackImage }) },
  bannerError(event) { const index = Number(event.currentTarget.dataset.index); this.setData({ [`slides[${index}].image`]: '/assets/visual/tea-set.jpg' }) },
  async chooseStore() { try { const stores = await request({ url: '/api/v1/public/stores' }); if (!stores.length) return; const choice = await new Promise((resolve, reject) => wx.showActionSheet({ itemList: stores.map(item => item.name), success: resolve, fail: reject })); const selected = stores[choice.tapIndex], app = getApp(); if (!selected || selected.id === app.globalData.storeId) return; if (app.globalData.accessToken) await app.switchStore(selected.id); else { app.globalData.storeId = selected.id; app.globalData.tenantId = selected.tenant_id; app.resetCustomerAgent() } await this.load() } catch (error) { if (error.message) this.setData({ error: error.message }) } }
})
