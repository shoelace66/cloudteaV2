const test = require('node:test')
const assert = require('node:assert/strict')
const fs = require('node:fs'), path = require('node:path'), vm = require('node:vm')
const root = path.resolve(__dirname, '../wechat-miniprogram')

test('custom navigation follows actual route, retains selection on failed switch and ignores unknown targets', () => {
  let definition, route = 'pages/home/index', switchRequest, callback
  const calls = []
  const wx = { onKeyboardHeightChange: fn => callback = fn, offKeyboardHeightChange: fn => assert.equal(fn, callback),
    switchTab: args => { calls.push(args.url); switchRequest = args }, showToast() {} }
  vm.runInNewContext(fs.readFileSync(path.join(root, 'custom-tab-bar/index.js'), 'utf8'), { Component: value => definition = value, wx, getCurrentPages: () => [{ route }] })
  const nav = { ...definition.methods, data: structuredClone(definition.data), setData: values => Object.assign(nav.data, values) }
  definition.lifetimes.attached.call(nav)
  assert.equal(nav.data.selected, 'home')
  nav.switchTab({ currentTarget: { dataset: { page: 'merchant' } } })
  nav.switchTab({ currentTarget: { dataset: { page: 'home' } } })
  assert.equal(calls.length, 0)
  nav.switchTab({ currentTarget: { dataset: { page: 'guide' } } })
  nav.switchTab({ currentTarget: { dataset: { page: 'profile' } } })
  assert.equal(calls.length, 1)
  assert.equal(nav.data.selected, 'home')
  switchRequest.fail(); switchRequest.complete()
  assert.equal(nav.data.selected, 'home')
  nav.switchTab({ currentTarget: { dataset: { page: 'guide' } } })
  route = 'pages/guide/index'; switchRequest.complete()
  assert.equal(nav.data.selected, 'guide')
  route = 'pages/orders/index'; definition.pageLifetimes.show.call(nav)
  assert.equal(nav.data.selected, 'orders')
  callback({ height: 300 }); assert.equal(nav.data.keyboard, true)
  callback({ height: 0 }); assert.equal(nav.data.keyboard, false)
  definition.lifetimes.detached.call(nav)
})

test('account order shortcuts select the intended filter and consume it exactly once', async () => {
  const app = { globalData: {} }, routes = []
  let profile, orders
  const wx = { switchTab: args => routes.push(args.url) }
  vm.runInNewContext(fs.readFileSync(path.join(root,'pages/profile/index.js'),'utf8'), {
    Page: x=>profile=x, getApp:()=>app, wx, require:()=>({reducedMotion:()=>false}), setTimeout, clearTimeout
  })
  profile.goOrders({currentTarget:{dataset:{filter:'SHIPPED'}}})
  assert.equal(app.globalData.orderEntryFilter, 'SHIPPED')
  assert.equal(routes[0], '/pages/orders/index')
  vm.runInNewContext(fs.readFileSync(path.join(root,'pages/orders/index.js'),'utf8'), {
    Page: x=>orders=x, getApp:()=>app, wx, require:()=>({reducedMotion:()=>false,decorate:x=>x})
  })
  orders.data=structuredClone(orders.data);orders.setData=x=>Object.assign(orders.data,x);orders.load=()=>orders.filterOrders()
  orders.data.orders=[{id:'pending',payment_status:'PENDING'},{id:'sent',payment_status:'PAID',fulfillment_status:'SHIPPED'},{id:'done',fulfillment_status:'FULFILLED'}]
  orders.onShow()
  assert.equal(orders.data.filter,'SHIPPED')
  assert.deepEqual(Array.from(orders.data.visibleOrders,x=>x.id),['sent'])
  assert.equal(app.globalData.orderEntryFilter,undefined)
  orders.setFilter({currentTarget:{dataset:{filter:'PENDING'}}});orders.onShow()
  assert.equal(orders.data.filter,'PENDING')
  profile.goOrders();orders.onShow()
  assert.equal(orders.data.filter,'ALL')
})

test('a product question prefills the shared draft without sending a message or changing the cart', () => {
  let product, draft, target
  vm.runInNewContext(fs.readFileSync(path.join(root,'pages/product/index.js'),'utf8'), {
    Page:x=>product=x,wx:{switchTab:x=>target=x.url},
    require:name=>name.endsWith('customer-agent-store')?{store:{setDraft:text=>draft=text}}:{}
  })
  product.data.product={name:'山水白瓷盖碗 110ml'}
  product.askAdviser()
  assert.match(draft,/山水白瓷盖碗 110ml/)
  assert.match(draft,/门店资料/)
  assert.equal(target,'/pages/guide/index')
})
