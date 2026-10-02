const builtins = [
  { id: 'brand', route: 'store', image: '/assets/visual/tea-set.jpg', kicker: '一杯好茶 · 一份日常', title: '把生活，泡得慢一点', subtitle: '精选茶叶与茶器，发现适合你的那一杯', cta: '去选一款好茶', tone: 'light' },
  { id: 'ai', route: 'guide', image: '/assets/visual/tea-mountain.jpg', kicker: 'AI 茶顾问', title: '好茶，从一句话开始', subtitle: '说说口味与预算，让茶顾问陪你选', cta: '开启 AI 选茶', tone: 'dark' },
  { id: 'booking', route: 'booking', image: '/assets/visual/tea-pot.jpg', kicker: '到店试饮', title: '先尝一口，再遇见喜欢', subtitle: '预约门店试饮，和懂茶的人聊一聊', cta: '预约试饮', tone: 'dark' }
]
function slides(promotions) {
  const live = (promotions || []).filter(item => item.slot === 'HOME_HERO').slice(0, 3).map(item => ({ ...item, id: item.placementId, live: true, image: item.imageUrl, kicker: '门店精选 · 限时推广', cta: '查看活动', tone: 'dark' }))
  return live.length ? [...live, ...builtins.slice(1)].slice(0, 5) : builtins.map(item => ({ ...item }))
}
module.exports = { slides }
