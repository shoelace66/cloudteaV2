const labels = { floral: '花香', honey: '蜜香', fruity: '果香', mellow: '醇厚', low_bitterness: '柔和少苦', strong_bitterness: '浓烈', minimal: '简约', porcelain: '白瓷', roasted: '焙火香', sweet: '甘甜', fresh: '清爽', light: '清雅', orchid: '兰香', balanced: '均衡', gift: '适合送礼' }
function visual(product) {
  const kind = product.productType || product.product_type || 'TEA'
  const category = kind === 'GIFT' ? 'gift' : kind === 'TEAWARE' ? 'teaware' : 'tea'
  const name = product.name || product.productName || product.product_name || product.sku_name || ''
  const teaType = name + ' ' + (product.teaType || product.tea_type || '')
  let image = `/assets/visual/${category}-illustration.png`
  if (category === 'gift' && /四季茶韵/.test(name)) image = '/assets/visual/four-season-gift.png'
  else if (category === 'gift') image = '/assets/visual/tea-gift-box.png'
  else if (category === 'teaware' && /盖碗套装/.test(name)) image = '/assets/visual/porcelain-gaiwan-set.png'
  else if (category === 'teaware' && /盖碗|gaiwan/i.test(name)) image = '/assets/visual/porcelain-gaiwan.png'
  else if (category === 'tea' && /正山小种/.test(name)) image = '/assets/visual/lapsang-souchong.png'
  else if (category === 'tea' && /龙井/.test(name)) image = '/assets/visual/longjing-tea.png'
  else if (category === 'tea' && /白牡丹/.test(name)) image = '/assets/visual/white-peony-tea.png'
  else if (category === 'tea' && /茉莉/.test(name)) image = '/assets/visual/jasmine-tea.png'
  else if (category === 'tea' && /普洱|熟普/.test(name)) image = '/assets/visual/ripe-puer-tea.png'
  else if (category === 'tea' && /焙香|岩茶/.test(name)) image = '/assets/visual/roasted-oolong-tea.png'
  else if (category === 'tea' && /红茶|black/i.test(teaType)) image = '/assets/visual/black-tea.png'
  else if (category === 'tea' && /乌龙|oolong/i.test(teaType)) image = '/assets/visual/oolong-tea.png'
  return {
    ...product,
    image,
    fallbackImage: `/assets/visual/${category}-illustration.png`,
    priceText: ((product.priceFen ?? product.price_fen ?? product.unitPriceFen ?? 0) / 100).toFixed(2),
    flavorLabels: (product.flavorTags || []).map(tag => labels[tag] || tag.replace(/_/g, ' ')),
    flavorSummary: (product.flavorTags || []).slice(0, 2).map(tag => labels[tag] || tag.replace(/_/g, ' ')).join(' · '),
    typeText: category === 'gift' ? '礼盒' : category === 'teaware' ? '茶具' : '茶叶',
    specText: name.match(/\d+\s*(?:g|克|ml|毫升)/i)?.[0] || '详情见商品说明'
  }
}
function reducedMotion() { return typeof wx !== 'undefined' && !!wx.getStorageSync?.('cloudtea-reduced-motion') }
function setReducedMotion(value) { wx.setStorageSync('cloudtea-reduced-motion', !!value) }
module.exports = { visual, reducedMotion, setReducedMotion }
