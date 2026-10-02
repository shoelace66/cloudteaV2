import { test } from 'node:test'
import assert from 'node:assert/strict'
import { readFile } from 'node:fs/promises'
import vm from 'node:vm'
import * as vue from 'vue'
import ts from 'typescript'

const source = (await readFile(new URL('../src/workflows/WorkflowWorkspace.vue', import.meta.url), 'utf8')).match(/<script setup lang="ts">([\s\S]*?)<\/script>/)[1]
const compiled = ts.transpileModule(source + '\nexport const subject = {open, save, execute, load, draft, dirty, busy, run, runs, loading, error};', {
  compilerOptions: { target: ts.ScriptTarget.ES2022, module: ts.ModuleKind.CommonJS }
}).outputText
const run = id => ({id, revision: 1, status: 'WAITING_INPUT', creatives: [], allowedActions: ['EDIT', 'PREPARE'], draft: {product: {name: id}}, steps: []})
const deferred = () => { let resolve, reject; const promise = new Promise((yes, no) => {resolve = yes; reject = no}); return {promise, resolve, reject} }

function mount(overrides = {}) {
  const reads = [], commands = []
  const api = {
    emptyDraft: () => ({product: {name: ''}}),
    get: async id => {reads.push(id); return run(id)},
    list: async () => ({items: [], nextCursor: null}),
    ...overrides,
    action: async (...args) => {commands.push(args); return overrides.action ? overrides.action(...args) : run(args[0])}
  }
  const module = {exports: {}}
  vm.runInNewContext(compiled, {
    exports: module.exports, module,
    require: name => name === 'vue' ? {...vue, onMounted() {}, onBeforeUnmount() {}} : name === './api' ? api : name === '../api' ? {
      ApiError: class extends Error {}, onSessionChange: () => () => {}, currentSessionRevision: () => 1
    } : {},
    defineProps: () => ({isOwner: true}), AbortController, Error, document: {hidden: false},
    setTimeout: () => 1, clearTimeout() {}, sessionStorage: {setItem() {}}
  })
  return {...module.exports.subject, reads, commands}
}

test('switching workflows while a command is pending cannot strand the workspace busy', async () => {
  const pending = deferred(), page = mount({action: () => pending.promise})
  await page.open('first')
  const preparing = page.execute('prepare')
  await Promise.resolve()
  assert.equal(page.busy.value, true)
  await page.open('second')
  assert.equal(page.run.value.id, 'first')
  assert.deepEqual(page.reads, ['first'])
  pending.resolve(run('first'))
  await preparing
  assert.equal(page.busy.value, false)
  await page.open('second')
  assert.equal(page.run.value.id, 'second')
  assert.equal(page.busy.value, false)
})

test('an acknowledged save releases editing and permits preparation while its list refresh is pending', async () => {
  const pending = deferred(), page = mount({list: () => pending.promise})
  await page.open('first')
  page.draft.value.product.name = 'saved draft'; page.dirty.value = true
  const saving = page.save()
  await new Promise(setImmediate)
  assert.equal(page.busy.value, false)
  assert.equal(page.dirty.value, false)
  assert.equal(page.loading.value, true)
  const preparing = page.execute('prepare')
  await new Promise(setImmediate)
  assert.equal(page.commands.length, 2)
  assert.equal(page.commands[1][1], 'prepare')
  assert.equal(page.busy.value, false)
  pending.resolve({items: [], nextCursor: null})
  await Promise.all([saving, preparing])
  assert.equal(page.busy.value, false)
})

test('an older list response cannot replace a newer list or its loading state', async () => {
  const older = deferred(), newer = deferred(); let calls = 0
  const page = mount({list: () => (++calls === 1 ? older : newer).promise})
  const first = page.load(), second = page.load()
  older.resolve({items: [run('old')], nextCursor: 'old-cursor'}); await first
  assert.equal(page.loading.value, true)
  assert.equal(page.runs.value.length, 0)
  newer.resolve({items: [run('new')], nextCursor: null}); await second
  assert.equal(page.loading.value, false)
  assert.equal(page.runs.value[0].id, 'new')
})

test('a list-refresh failure does not turn an acknowledged save back into unsaved input', async () => {
  const page = mount({list: async () => {throw Error('List unavailable')}})
  await page.open('first')
  page.draft.value.product.name = 'saved draft'; page.dirty.value = true
  await page.save()
  assert.equal(page.busy.value, false)
  assert.equal(page.dirty.value, false)
  assert.equal(page.error.value, 'List unavailable')
})

test('a failed draft save preserves input and releases busy so the exact draft can be retried', async () => {
  let attempts = 0
  const bodies = [], page = mount({action: async (_id, _route, _revision, fields) => {
    bodies.push(JSON.stringify(fields))
    if (++attempts === 1) throw Error('Response lost')
    return {...run('first'), revision: 2, draft: fields.draft}
  }})
  await page.open('first')
  page.draft.value.product.name = 'preserved draft'; page.dirty.value = true
  await page.save()
  assert.equal(page.error.value, 'Response lost')
  assert.equal(page.busy.value, false)
  assert.equal(page.dirty.value, true)
  assert.equal(page.draft.value.product.name, 'preserved draft')
  await page.save()
  assert.equal(bodies[1], bodies[0])
  assert.equal(page.busy.value, false)
  assert.equal(page.dirty.value, false)
  assert.equal(page.error.value, '')
})
