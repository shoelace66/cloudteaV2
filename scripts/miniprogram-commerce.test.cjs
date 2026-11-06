const test = require('node:test')
const assert = require('node:assert/strict')
const fs = require('node:fs')
const path = require('node:path')
const vm = require('node:vm')

const root = path.resolve(__dirname, '../wechat-miniprogram')
const read = file => fs.readFileSync(path.join(root, file), 'utf8')

function mount(name, respond) {
  const calls = [], navigations = [], toasts = []
  let page
  const request = async input => { calls.push(input); return respond(input) }
  const context = {
    setInterval,clearInterval,
    getApp: () => ({ globalData: { storeId: 'store-1', demoMode: true } }),
    wx: {
      navigateTo: ({ url }) => navigations.push(url),
      switchTab: ({ url }) => navigations.push(url),
      showToast: value => toasts.push(value),
      showModal: ({ success }) => success({ confirm: true }),
      stopPullDownRefresh: () => {}
    },
    require: value => {
      if (value.endsWith('/presentation')) return require('../wechat-miniprogram/utils/presentation')
      if (value.endsWith('/benefits')) {const module={exports:{}};vm.runInNewContext(read('utils/benefits.js'),{module,require:()=>require('../wechat-miniprogram/utils/format'),getApp:context.getApp});return module.exports}
      if (value.endsWith('/marketing')) return {marketing:{getTouch:()=>null}}
      if (value.endsWith('/request')) return { request, uuid: () => '00000000-0000-4000-8000-000000000001' }
      if (value.endsWith('/format')) return {
        date: require('../wechat-miniprogram/utils/format').date,
        decorate: rows => rows.map(row => ({ ...row, paymentText: row.payment_status, fulfillmentText: row.fulfillment_status, statusText: row.status })),
        confirm: async () => ({ confirm: true, content: '页面操作测试内容' })
      }
      throw new Error(`Unexpected import ${value}`)
    },
    Page: definition => {
      page = definition
      page.data = structuredClone(definition.data)
      page.setData = values => Object.assign(page.data, values)
    }
  }
  vm.runInNewContext(read(`pages/${name}/index.js`), context, { filename: name })
  return { page, calls, navigations, toasts }
}

test('commerce WXML exposes address, coupon, checkout, shipping, review and after-sale controls', () => {
  const cart = read('pages/cart/index.wxml')
  for (const text of ['收货地址', '优惠券', '微信支付演示', 'bindtap="checkout"']) assert.match(cart, new RegExp(text))
  const orders = read('pages/orders/index.wxml')
  for (const text of ['确认收货', '物流进度', '评价晒单', '申请售后', '售后进度']) assert.match(orders, new RegExp(text))
  const coupons = read('pages/coupons/index.wxml')
  for (const text of ['我的优惠券', '门店好礼', 'bindtap="claim"']) assert.match(coupons, new RegExp(text))
  assert.match(read('pages/points/index.wxml'),/积分明细/)
})

test('cart renders fixtures and performs quote, order, demo payment and cart cleanup once', async () => {
  const item = { sku_id: 'sku-1', name: '测试茶', price_fen: 15800, quantity: 1, available: 5 }
  const address = { id: 'address-1', recipient: '测试用户', province: '四川省', city: '成都市', detail: '演示路 1 号' }
  const coupon = { id: 'coupon-1', name: '测试券', status: 'AVAILABLE', ends_at: '2099-01-01T00:00:00Z' }
  const mounted = mount('cart', input => {
    if (input.url === '/api/v1/me/cart' && !input.method) return [item]
    if (input.url === '/api/v1/me/addresses') return [address]
    if (input.url === '/api/v1/me/coupons') return [coupon]
    if (input.url === '/api/v1/orders/quote') return { quoteId: 'quote-1', subtotalFen:15800,discountFen:1000,totalFen:14800 }
    if (input.url === '/api/v1/orders') return { id: 'order-1', orderNo: 'CT-TEST' }
    if (input.url === '/api/v1/orders/order-1/demo-payment') return { status: 'CONFIRMED' }
    if (input.url === '/api/v1/me/cart/sku-1' && input.method === 'DELETE') return { skuId: 'sku-1' }
    throw new Error(`Unexpected call ${input.method || 'GET'} ${input.url}`)
  })
  await mounted.page.load()
  assert.equal(mounted.page.data.items[0].name, '测试茶')
  assert.equal(mounted.page.data.addressLabel, '测试用户 · 四川省成都市演示路 1 号')
  assert.equal(mounted.page.data.totalFen, 15800)
  mounted.page.setData({ couponId: 'coupon-1', couponLabel: '测试券' })
  await mounted.page.checkout()
  assert.deepEqual(mounted.calls.slice(4).map(call => [call.method || 'GET', call.url]), [
    ['POST', '/api/v1/orders/quote'],
    ['POST', '/api/v1/orders'],
    ['POST', '/api/v1/orders/order-1/demo-payment'],
    ['DELETE', '/api/v1/me/cart/sku-1']
  ])
  assert.equal(mounted.calls[4].data.addressId, 'address-1')
  assert.equal(mounted.calls[4].data.couponId, 'coupon-1')
  assert.equal(mounted.calls[5].data.deliveryMode, 'EXPRESS')
  assert.equal(mounted.navigations.at(-1), '/pages/orders/index')
})

test('orders page performs receive, tracking, editable review and after-sale request', async () => {
  const order = { id: 'order-1', order_no: 'CT-TEST', payment_status: 'EXTERNAL_CONFIRMED', fulfillment_status: 'SHIPPED', delivery_mode: 'EXPRESS', payment_mode: 'DEMO', total_fen: 15800, items: [] }
  const mounted = mount('orders', input => {
    if (input.url === '/api/v1/orders' && !input.method) return [order]
    if (input.url === '/api/v1/orders/order-1/receive') return { fulfillmentStatus: 'FULFILLED' }
    if (input.url === '/api/v1/orders/order-1/shipment') return { carrier: '演示快递', tracking_no: 'DEMO1', tracking_events: [] }
    if (input.url === '/api/v1/orders/order-1/review-draft') return { source: 'RULE_FALLBACK', draft: '可编辑茶评' }
    if (input.url === '/api/v1/orders/order-1/review') return input.method === 'POST' ? { id: 'review-1' } : [{id:'review-1',rating:5,content:'用户修改后的茶评'}]
    if (input.url === '/api/v1/orders/order-1/refunds' && input.method === 'POST') return { id: 'refund-1' }
    if (input.url === '/api/v1/orders/order-1/refunds') return [{ id: 'refund-1', status: 'REQUESTED' }]
    throw new Error(`Unexpected call ${input.method || 'GET'} ${input.url}`)
  })
  await mounted.page.load()
  assert.equal(mounted.page.data.orders[0].paymentText, 'EXTERNAL_CONFIRMED')
  const event = { currentTarget: { dataset: { id: 'order-1' } } }
  await mounted.page.receive(event)
  await mounted.page.tracking(event)
  assert.equal(mounted.page.data.shipment.tracking_no, 'DEMO1')
  await mounted.page.review(event)
  assert.equal(mounted.page.data.reviewDraft, '可编辑茶评')
  mounted.page.editReview({ detail: { value: '用户修改后的茶评' } })
  await mounted.page.submitReview()
  await mounted.page.refund(event)
  assert(mounted.calls.some(call => call.url.endsWith('/review') && call.data.content === '用户修改后的茶评'))
  assert(mounted.calls.some(call => call.url.endsWith('/refunds') && call.method === 'POST'))
})

test('cart and order lines use the same product-specific artwork and full names as the catalog', async () => {
  const {visual}=require('../wechat-miniprogram/utils/presentation')
  const rows=[
    {skuId:'red',name:'正山小种红茶 100g 袋装',productType:'TEA',priceFen:12800},
    {skuId:'white',name:'白牡丹白茶 150g 礼罐',productType:'TEA',priceFen:19800},
    {skuId:'green',name:'西湖龙井春茶 50g 罐装',productType:'TEA',priceFen:16800},
    {skuId:'ware',name:'白瓷盖碗套装 三件套',productType:'TEAWARE',priceFen:9900},
    {skuId:'gift',name:'四季茶韵礼盒',productType:'GIFT',priceFen:39800}
  ]
  const cart=mount('cart',input=>input.url==='/api/v1/me/cart'?rows.map(p=>({sku_id:p.skuId,name:p.name,product_type:p.productType,price_fen:p.priceFen,quantity:1,available:5})):[])
  await cart.page.load()
  const orderRows=[{id:'order-display',payment_status:'PENDING',items:rows.map(p=>({skuId:p.skuId,name:p.name,productType:p.productType,unitPriceFen:p.priceFen,quantity:1}))}]
  const orders=mount('orders',()=>orderRows);await orders.page.load()
  rows.forEach((product,index)=>{
    for(const actual of [cart.page.data.items[index],orders.page.data.orders[0].items[index]]){
      assert.equal(actual.name,product.name);assert.equal(actual.image,visual(product).image);assert.equal(actual.priceText,(product.priceFen/100).toFixed(2))
      assert(!actual.image.endsWith('-illustration.png'))
    }
  })
  orders.page.setFilter({currentTarget:{dataset:{filter:'PENDING'}}})
  orders.page.imageError({currentTarget:{dataset:{order:'order-display',line:1}}})
  assert.equal(orders.page.data.visibleOrders[0].items[1].image,orders.page.data.orders[0].items[1].fallbackImage)
  assert.equal(orders.page.data.orders[0].items[0].image,visual(rows[0]).image)
})

test('address and coupon pages load fixture data and submit user operations', async () => {
  const addressPage = mount('addresses', input => {
    if (input.url === '/api/v1/me/addresses' && !input.method) return [{ id: 'address-1', recipient: '测试用户' }]
    if (input.url === '/api/v1/me/addresses' && input.method === 'POST') return { id: 'address-2' }
    if (input.url === '/api/v1/me/addresses/address-1' && input.method === 'DELETE') return { id: 'address-1' }
    throw new Error(`Unexpected address call ${input.method || 'GET'} ${input.url}`)
  })
  await addressPage.page.load()
  addressPage.page.setData({ form: { recipient: '新用户', phone: '13800138000', province: '四川省', city: '成都市', district: '', detail: '演示路', isDefault: true } })
  await addressPage.page.save()
  await addressPage.page.remove({ currentTarget: { dataset: { id: 'address-1' } } })
  assert(addressPage.calls.some(call => call.method === 'POST'))
  assert(addressPage.calls.some(call => call.method === 'DELETE'))

  const couponPage = mount('coupons', input => {
    if (input.url.startsWith('/api/v1/public/coupons')) return [{ id: 'campaign-1', name: '测试券',points_cost:0,ends_at:'2099-01-01T00:00:00Z' }]
    if (input.url === '/api/v1/me/coupons') return []
    if (input.url === '/api/v1/me/membership') return { level: 'TEA_FRIEND', pointsBalance: 100 }
    if (input.url === '/api/v1/me/points-ledger') return []
    if (input.url === '/api/v1/me/coupons/campaign-1/claim') return { id: 'coupon-1' }
    throw new Error(`Unexpected coupon call ${input.method || 'GET'} ${input.url}`)
  })
  await couponPage.page.load()
  assert.equal(couponPage.page.data.campaigns[0].name, '测试券')
  await couponPage.page.claim({ currentTarget: { dataset: { id: 'campaign-1' } } })
  assert(couponPage.calls.some(call => call.method === 'POST' && call.url.endsWith('/claim')))
})

test('switching orders clears old detail and ignores a late shipment response', async () => {
  let deliver
  const oldShipment=new Promise(resolve=>{deliver=resolve})
  const mounted=mount('orders',input=>input.url.endsWith('/shipment')?oldShipment:[{id:'refund-2',status:'SUCCEEDED'}])
  const first={currentTarget:{dataset:{id:'order-1'}}},second={currentTarget:{dataset:{id:'order-2'}}}
  mounted.page.setData({refunds:[{id:'old-refund'}]})
  const pending=mounted.page.tracking(first)
  assert.equal(mounted.page.data.refunds.length,0)
  await mounted.page.refunds(second)
  deliver({tracking_no:'belongs-to-order-1'})
  await pending
  assert.equal(mounted.page.data.selected,'order-2')
  assert.equal(mounted.page.data.shipment,null)
  assert.equal(mounted.page.data.refunds[0].id,'refund-2')
})

test('refunded orders are not receivable or shown as awaiting receipt even with an old shipped state', async () => {
  const rows=[
    {id:'paid',payment_status:'PAID',fulfillment_status:'SHIPPED'},
    {id:'external',payment_status:'EXTERNAL_CONFIRMED',fulfillment_status:'SHIPPED'},
    {id:'refunded-old',payment_status:'REFUNDED',fulfillment_status:'SHIPPED'},
    {id:'refunded',payment_status:'REFUNDED',fulfillment_status:'CANCELLED'}
  ]
  const mounted=mount('orders',input=>{assert.equal(input.url,'/api/v1/orders');return rows})
  await mounted.page.load()
  mounted.page.setFilter({currentTarget:{dataset:{filter:'SHIPPED'}}})
  assert.deepEqual(Array.from(mounted.page.data.visibleOrders,row=>row.id),['paid','external'])
  assert.equal(mounted.page.data.orders.find(row=>row.id==='refunded-old').canReceive,false)
  await mounted.page.receive({currentTarget:{dataset:{id:'refunded-old'}}})
  await mounted.page.receive({currentTarget:{dataset:{id:'refunded'}}})
  assert.equal(mounted.calls.length,1)
})

test('cabinet refresh removes an archived selection and prevents starting its old brew plan', async () => {
  const archived={id:'returned-tea',status:'ARCHIVED',remaining_grams:0,plan_id:'old-plan'}
  const finished={id:'finished-tea',status:'FINISHED',remaining_grams:0}
  const mounted=mount('cabinet',input=>{assert.equal(input.url,'/api/v1/me/cabinet');return [archived,finished]})
  mounted.page.setData({selected:{...archived,status:'ACTIVE'},plan:{planId:'old-plan',steepSeconds:20},session:{sessionId:'old-session'},remaining:10})
  await mounted.page.load()
  assert.equal(mounted.page.data.teas.length,0)
  assert.equal(mounted.page.data.inactiveCount,2)
  assert.equal(mounted.page.data.selected,null)
  assert.equal(mounted.page.data.plan,null)
  assert.equal(mounted.page.data.session,null)
  await mounted.page.start()
  await mounted.page.createPlan()
  assert.equal(mounted.calls.length,1)
  mounted.page.setData({selected:archived,plan:{planId:'old-plan'}})
  await mounted.page.start()
  await mounted.page.createPlan()
  assert.equal(mounted.calls.length,1)
})

test('cabinet chooses a remaining active tea after a refund and preserves its available plan', async () => {
  const active={id:'active-tea',status:'ACTIVE',remaining_grams:80,plan_id:'current-plan',steep_seconds:30}
  const mounted=mount('cabinet',()=>[{id:'returned',status:'ARCHIVED',remaining_grams:0},active])
  mounted.page.setData({selected:{id:'returned',status:'ACTIVE'},plan:{planId:'old-plan'}})
  await mounted.page.load()
  assert.equal(mounted.page.data.teas.length,1)
  assert.equal(mounted.page.data.selected.id,'active-tea')
  assert.equal(mounted.page.data.plan.planId,'current-plan')
  assert.equal(mounted.page.data.remaining,30)
  mounted.page.selectTea({currentTarget:{dataset:{index:20}}})
  assert.equal(mounted.page.data.selected.id,'active-tea')
})

test('review replies show their source and refresh when the customer reloads orders', async () => {
  let reply = {rating:5,content:'喜欢这款茶',reply_content:'谢谢分享',reply_source:'AI',replied_at:'2026-10-30T10:00:00Z'}
  const {page}=mount('orders', input => input.url === '/api/v1/orders' ? [] : [reply])
  await page.reviews({currentTarget:{dataset:{id:'order-1'}}})
  assert.equal(page.data.reviews[0].replyLabel,'AI 自动回复')
  reply={...reply,reply_content:'店员修改后的回复',reply_source:'MANUAL'}
  await page.load()
  assert.equal(page.data.reviews[0].replyLabel,'商家回复')
  assert.equal(page.data.reviews[0].reply_content,'店员修改后的回复')
  assert.match(read('pages/orders/index.wxml'), /review.reply_content/)
})
test('late review reply cannot leak into another detail view or a hidden page', async () => {
  let resolve
  const {page}=mount('orders', input => input.url.endsWith('/review') ? new Promise(r=>resolve=r) : {carrier:'演示快递'})
  const event={currentTarget:{dataset:{id:'order-1'}}}
  const loading=page.reviews(event)
  await page.tracking(event)
  resolve([{rating:5,content:'旧评价',reply_content:'旧回复'}]);await loading
  assert.equal(page.data.reviews.length,0)
  const hidden=page.reviews(event);page.onHide();resolve([{rating:5,content:'旧评价'}]);await hidden
  assert.equal(page.data.reviews.length,0)
})
