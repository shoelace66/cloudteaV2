import { test } from 'node:test'
import assert from 'node:assert/strict'
import { readFile } from 'node:fs/promises'
import ts from 'typescript'

const source = await readFile(new URL('../src/api.ts', import.meta.url), 'utf8')
const compiled = ts.transpileModule(source, { compilerOptions: { target: ts.ScriptTarget.ES2022, module: ts.ModuleKind.ES2022 } }).outputText
const api = await import(`data:text/javascript;base64,${Buffer.from(compiled).toString('base64')}`)
globalThis.sessionStorage = { getItem: () => null, removeItem: () => {} }

test('manual refund sends the actual reference, never a fabricated timestamp', async () => {
  globalThis.fetch = async (url, options) => {
    assert.equal(url, '/api/v1/refunds/refund-1/complete')
    assert.equal(options.method, 'POST')
    assert.deepEqual(JSON.parse(options.body), { succeeded: true, channelReference: 'CASHIER-REF-20261002', note: '已核对退款' })
    return new Response('{}')
  }
  await api.completeRefund('refund-1', true, '已核对退款', 'CASHIER-REF-20261002')
})

test('failed refund records no invented channel reference', async () => {
  globalThis.fetch = async (_url, options) => {
    assert.deepEqual(JSON.parse(options.body), { succeeded: false, channelReference: null, note: '渠道退款失败' })
    return new Response('{}')
  }
  await api.completeRefund('refund-1', false, '渠道退款失败')
})

test('withdraw uses the existing merchant catalog endpoint', async () => {
  globalThis.fetch = async (url, options) => {
    assert.equal(url, '/api/v1/merchant/catalog/product-1/withdraw')
    assert.equal(options.method, 'POST')
    assert.equal(options.body, undefined)
    return new Response('{}')
  }
  await api.withdrawProduct('product-1')
})

test('damaged or partial returns can be received without increasing stock', async () => {
  globalThis.fetch = async (url, options) => {
    assert.equal(url, '/api/v1/orders/order-1/return-received')
    assert.deepEqual(JSON.parse(options.body), { restock: false })
    return new Response('{}')
  }
  await api.returnOrder('order-1', false)
})
