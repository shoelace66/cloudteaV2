import { test } from 'node:test'
import assert from 'node:assert/strict'
import { readFile } from 'node:fs/promises'
import ts from 'typescript'

const source = await readFile(new URL('../src/handoffReplyState.ts',import.meta.url),'utf8')
const compiled = ts.transpileModule(source,{compilerOptions:{target:ts.ScriptTarget.ES2022,module:ts.ModuleKind.ES2022}}).outputText
const { HandoffReplyState, createClientMessageId } = await import(`data:text/javascript;base64,${Buffer.from(compiled).toString('base64')}`)
const ids = () => { let n=0; return () => `00000000-0000-4000-8000-${String(++n).padStart(12,'0')}` }

test('empty and whitespace replies never allocate a request id',() => {
  let calls=0; const state=new HandoffReplyState(()=>{calls++;return 'invalid'})
  for(const text of ['', ' \n\t ']) { state.edit('h1',text,false); assert.throws(()=>state.prepare('h1'),/填写回复/) }
  assert.equal(calls,0)
})
test('overlong replies are rejected before transmission',() => {
  const state=new HandoffReplyState(ids());state.edit('h1','茶'.repeat(2001),false)
  assert.throws(()=>state.prepare('h1'),/2000/)
})
test('an ambiguous failure reuses the same frozen UUID and exact contents',() => {
  const state=new HandoffReplyState(ids());state.edit('h1','  我们会核对订单。  ',true)
  const first=state.prepare('h1'), retry=state.prepare('h1')
  assert.equal(first,retry);assert.equal(first.text,'我们会核对订单。');assert.equal(first.resolve,true);assert.ok(Object.isFrozen(first))
})
test('the pending payload cannot be edited before its outcome is confirmed',() => {
  const state=new HandoffReplyState(ids());state.edit('h1','原回复',false);const pending=state.prepare('h1')
  assert.throws(()=>state.edit('h1','更改后的内容',true),/不能修改/)
  assert.equal(state.prepare('h1'),pending)
})
test('successful sends clear contents and the next message receives a new UUID',() => {
  const state=new HandoffReplyState(ids());state.edit('h1','第一条',false);const first=state.prepare('h1')
  state.succeeded('h1');assert.deepEqual(state.get('h1'),{text:'',resolve:false,pending:null})
  state.edit('h1','第二条',true);assert.notEqual(state.prepare('h1').clientMessageId,first.clientMessageId)
})
test('a definite validation rejection permits correction with a new id',() => {
  const state=new HandoffReplyState(ids());state.edit('h1','未通过校验',false);const first=state.prepare('h1')
  state.rejected('h1');state.edit('h1','校正后的回复',true);const second=state.prepare('h1')
  assert.notEqual(first.clientMessageId,second.clientMessageId);assert.equal(second.text,'校正后的回复')
})
test('switching handoff selection does not lose the original pending request',() => {
  const state=new HandoffReplyState(ids());state.edit('h1','甲回复',false);const first=state.prepare('h1')
  state.edit('h2','乙回复',true);const second=state.prepare('h2')
  assert.notEqual(first.clientMessageId,second.clientMessageId);assert.equal(state.prepare('h1'),first)
})
test('scope/logout clearing removes all private drafts and pending requests',() => {
  const state=new HandoffReplyState(ids());state.edit('h1','敏感回复',true);state.prepare('h1');state.edit('h2','另一条',false)
  state.clear();assert.deepEqual(state.get('h1'),{text:'',resolve:false,pending:null});assert.deepEqual(state.get('h2'),{text:'',resolve:false,pending:null})
})
test('default client message identifiers are distinct RFC4122 v4 UUIDs',() => {
  const first=createClientMessageId(), second=createClientMessageId()
  assert.match(first,/^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/i)
  assert.notEqual(first,second)
})
