const tabs = [
  { page: 'home', label: '首页', icon: 'home' },
  { page: 'store', label: '选购', icon: 'store' },
  { page: 'guide', label: 'AI 茶顾问', icon: 'tea' },
  { page: 'orders', label: '订单', icon: 'orders' },
  { page: 'profile', label: '我的', icon: 'profile' }
]

Component({
  options: { styleIsolation: 'isolated' },
  data: { tabs, selected: 'home', keyboard: false },
  lifetimes: {
    attached() {
      this.syncSelected()
      this.keyboardListener = event => this.setData({ keyboard: event.height > 0 })
      if (wx.onKeyboardHeightChange) wx.onKeyboardHeightChange(this.keyboardListener)
    },
    detached() { if (wx.offKeyboardHeightChange) wx.offKeyboardHeightChange(this.keyboardListener) }
  },
  pageLifetimes: { show() { this.syncSelected(); this.setData({ keyboard: false }) } },
  methods: {
    syncSelected() {
      const pages = getCurrentPages()
      const page = (pages[pages.length - 1]?.route || '').split('/')[1]
      if (tabs.some(tab => tab.page === page)) this.setData({ selected: page })
    },
    switchTab(event) {
      const target = event.currentTarget.dataset.page
      if (this.switching || !tabs.some(tab => tab.page === target) || target === this.data.selected) return
      this.switching = true
      wx.switchTab({
        url: '/pages/' + target + '/index',
        fail: () => wx.showToast({ title: '页面暂未打开，请重试', icon: 'none' }),
        complete: () => { this.switching = false; this.syncSelected() }
      })
    }
  }
})
