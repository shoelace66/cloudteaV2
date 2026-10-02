const assert = require('node:assert/strict')
const crypto = require('node:crypto')
const fs = require('node:fs')
const path = require('node:path')
const config = require('../wechat-miniprogram/config')

const baseUrl = (process.env.CLOUDTEA_DEMO_URL || config.apiBaseUrl).replace(/\/$/, '')
const customer = { 'X-Dev-Actor': 'customer' }
const owner = { 'X-Dev-Actor': 'owner' }
const run = new Date().toISOString().replace(/\D/g, '').slice(0, 14)
const fixtureAddressId = '86000000-0000-0000-0000-000000000001'
const fixtureCouponId = '84000000-0000-0000-0000-000000000001'

async function api(path, { method = 'GET', actor = customer, body, key } = {}) {
  const response = await fetch(baseUrl + path, {
    method,
    headers: {
      Accept: 'application/json',
      'Content-Type': 'application/json',
      ...actor,
      ...(key ? { 'Idempotency-Key': key } : {})
    },
    body: body === undefined ? undefined : JSON.stringify(body)
  })
  const text = await response.text()
  let value
  try { value = text ? JSON.parse(text) : null } catch { value = text }
  if (!response.ok) {
    const message = value?.error?.message || text || `${response.status}`
    throw new Error(`${method} ${path}: ${response.status} ${message}`)
  }
  return value
}

async function main() {
  console.log(`CloudTea mini-program smoke target: ${baseUrl}`)

  const stores = await api('/api/v1/public/stores')
  assert(stores.length > 0, 'at least one store must render')
  const store = stores.find(item => item.id === config.storeId) || stores[0]
  assert.equal(typeof store.name, 'string')

  const products = await api(`/api/v1/public/products?tenantId=${encodeURIComponent(store.tenant_id)}&storeId=${encodeURIComponent(store.id)}`)
  assert(products.length >= 4, 'tea, teaware and gift fixtures must render')
  assert(products.some(item => item.productType === 'TEAWARE'), 'teaware category fixture must render')
  assert(products.some(item => item.productType === 'GIFT'), 'gift category fixture must render')
  const orderProduct = products.find(item => item.productType === 'TEA' && item.available > 0 && item.priceFen >= 10000)
  const cartProduct = products.find(item => item.skuId !== orderProduct.skuId && item.available > 0)
  assert(orderProduct && cartProduct, 'order and cart products must be available')

  const gifts = await api(`/api/v1/public/gift-recommendations?tenantId=${store.tenant_id}&storeId=${store.id}&budgetMaxFen=30000&recipient=${encodeURIComponent('长辈')}`)
  assert(gifts.some(item => item.sku_id === '50000000-0000-0000-0000-000000000005'), 'fixed gift recommendation must render')
  const discounts = await api(`/api/v1/public/discounts?tenantId=${store.tenant_id}&storeId=${store.id}`)
  assert(discounts.some(item => item.sku_id === '50000000-0000-0000-0000-000000000004'), 'discount fixture must render')

  const addresses = await api('/api/v1/me/addresses')
  const address = addresses.find(item => item.id === fixtureAddressId)
  assert(address, 'seeded address must render')
  assert.match(address.id, /^[0-9a-f-]{36}$/i)

  const campaigns = await api(`/api/v1/public/coupons?storeId=${store.id}`)
  const campaign = campaigns.find(item => item.id === fixtureCouponId)
  assert(campaign, 'seeded campaign must render in coupon center')
  assert(campaigns.some(item => item.points_cost === 200), 'points exchange coupon must render')
  const membership = await api('/api/v1/me/membership')
  assert(Number.isSafeInteger(membership.pointsBalance) && membership.pointsBalance >= 0, 'current points balance must render after legitimate sign-ins or exchanges')
  const claimed = await api(`/api/v1/me/coupons/${campaign.id}/claim`, { method: 'POST' })
  assert.match(claimed.id, /^[0-9a-f-]{36}$/i)

  await api(`/api/v1/me/cart/${orderProduct.skuId}`, { method: 'PUT', body: { quantity: 1 } })
  let cart = await api('/api/v1/me/cart')
  assert(cart.some(item => item.sku_id === orderProduct.skuId && item.quantity === 1), 'cart item must render')

  const quote = await api('/api/v1/orders/quote', {
    method: 'POST',
    body: { items: [{ skuId: orderProduct.skuId, quantity: 1 }], addressId: address.id, couponId: claimed.id }
  })
  assert.equal(quote.discountFen, 1000)
  assert(quote.totalFen > 0)

  const order = await api('/api/v1/orders', {
    method: 'POST', key: crypto.randomUUID(),
    body: { quoteId: quote.quoteId, paymentMode: 'DEMO', deliveryMode: 'EXPRESS' }
  })
  assert.equal(order.paymentStatus, 'PENDING')

  const paymentKey = crypto.randomUUID()
  const payment = await api(`/api/v1/orders/${order.id}/demo-payment`, {
    method: 'POST', key: paymentKey, body: { outcome: 'SUCCESS' }
  })
  assert.equal(payment.status, 'CONFIRMED')
  const replay = await api(`/api/v1/orders/${order.id}/demo-payment`, {
    method: 'POST', key: paymentKey, body: { outcome: 'SUCCESS' }
  })
  assert.equal(replay.replayed, true, 'payment retry must be idempotent')

  await api(`/api/v1/orders/${order.id}/ship`, {
    method: 'POST', actor: owner,
    body: { carrier: '云茶演示快递', trackingNo: `DEMO${run}`, events: ['成都演示仓已揽收', '运输至演示站点'] }
  })
  const shipment = await api(`/api/v1/orders/${order.id}/shipment`)
  assert.equal(shipment.tracking_no, `DEMO${run}`)
  assert(shipment.tracking_events.length >= 3)

  const beforeReceipt = new Set((await api('/api/v1/me/cabinet')).map(item => item.id))
  const received = await api(`/api/v1/orders/${order.id}/receive`, { method: 'POST' })
  assert.equal(received.fulfillmentStatus, 'FULFILLED')
  const receivedTea = (await api('/api/v1/me/cabinet')).filter(item => !beforeReceipt.has(item.id))
  assert(receivedTea.length > 0 && receivedTea.every(item => item.status === 'ACTIVE'), 'receipt creates active tea assets')
  const draft = await api(`/api/v1/orders/${order.id}/review-draft`, {
    method: 'POST', body: { feeling: '蜜香清楚，入口柔和，包装完整，适合作为演示茶评。' }
  })
  assert(['REAL_MODEL', 'RULE_FALLBACK'].includes(draft.source))
  const review = await api(`/api/v1/orders/${order.id}/review`, {
    method: 'POST', body: { rating: 5, content: draft.draft }
  })
  assert.match(review.id, /^[0-9a-f-]{36}$/i)

  const refund = await api(`/api/v1/orders/${order.id}/refunds`, {
    method: 'POST', body: { reason: '小程序售后链路演示' }
  })
  await api(`/api/v1/orders/${order.id}/return-received`, {
    method: 'POST', actor: owner, body: { restock: true }
  })
  const approved = await api(`/api/v1/refunds/${refund.id}/approve`, { method: 'POST', actor: owner })
  assert.equal(approved.status, 'PROCESSING')
  const completed = await api(`/api/v1/refunds/${refund.id}/complete`, {
    method: 'POST', actor: owner,
    body: { succeeded: true, channelReference: `DEMO-REFUND-${run}`, note: '演示退款已完成' }
  })
  assert.equal(completed.status, 'SUCCEEDED')

  await api(`/api/v1/me/cart/${orderProduct.skuId}`, { method: 'DELETE' })
  await api(`/api/v1/me/cart/${cartProduct.skuId}`, { method: 'PUT', body: { quantity: 1 } })
  cart = await api('/api/v1/me/cart')
  const orders = await api('/api/v1/orders')
  const refunds = await api(`/api/v1/orders/${order.id}/refunds`)
  const reviews = await api(`/api/v1/orders/${order.id}/review`)

  assert(cart.some(item => item.sku_id === cartProduct.skuId), 'a fixture must remain for cart rendering')
  assert(orders.some(item => item.order_no === 'CT-DEMO-SHIPPED'), 'stable shipped order fixture must render')
  assert(orders.some(item => item.order_no === 'CT-DEMO-REFUNDED'), 'stable refunded order fixture must render')
  assert(orders.some(item => item.id === order.id && item.payment_status === 'REFUNDED'), 'refunded order must render')
  assert.equal(orders.find(item => item.id === order.id).fulfillment_status, 'CANCELLED', 'full refund cancels fulfillment')
  const cabinet = await api('/api/v1/me/cabinet')
  for (const tea of receivedTea) {
    const retired = cabinet.find(item => item.id === tea.id)
    assert(retired && retired.status === 'ARCHIVED' && Number(retired.remaining_grams) === 0, 'full refund archives only the refunded tea assets')
  }
  await assert.rejects(api(`/api/v1/orders/${order.id}/receive`, {method:'POST'}), /409/, 'refunded order cannot be received again')
  const returnedCoupons = await api('/api/v1/me/coupons')
  assert(returnedCoupons.some(item => item.id === claimed.id && item.status === 'AVAILABLE'), 'full refund restores a still-valid coupon')
  assert(refunds.some(item => item.id === refund.id && item.status === 'SUCCEEDED'), 'refund progress must render')
  assert.equal(reviews.length, 1)

  const result = {
    at: new Date().toISOString(),
    target: baseUrl,
    passed: true,
    store: store.name,
    productCount: products.length,
    addressId: address.id,
    campaignId: campaign.id,
    cartSkuId: cartProduct.skuId,
    orderId: order.id,
    orderNo: order.orderNo,
    refundId: refund.id,
    finalPaymentStatus: 'REFUNDED',
    finalFulfillmentStatus: 'CANCELLED',
    refundedTeaArchived: true,
    couponRestored: true,
    reviewSource: draft.source
  }
  if (process.env.CLOUDTEA_SMOKE_OUTPUT) {
    const output = path.resolve(process.env.CLOUDTEA_SMOKE_OUTPUT)
    fs.mkdirSync(path.dirname(output), {recursive:true})
    fs.writeFileSync(output, JSON.stringify(result, null, 2) + '\n')
  }
  console.log(JSON.stringify(result, null, 2))
}

main().catch(error => {
  console.error(error.stack || error.message)
  process.exitCode = 1
})
