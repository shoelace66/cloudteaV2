import { test } from 'node:test'
import assert from 'node:assert/strict'
import { readFile } from 'node:fs/promises'
import ts from 'typescript'

const source = await readFile(new URL('../src/api.ts',import.meta.url),'utf8')
const compiled = ts.transpileModule(source,{compilerOptions:{target:ts.ScriptTarget.ES2022,module:ts.ModuleKind.ES2022}}).outputText
const api = await import(`data:text/javascript;base64,${Buffer.from(compiled).toString('base64')}`)
const values = new Map()
globalThis.sessionStorage={getItem:key=>values.get(key)??null,setItem:(key,value)=>values.set(key,value),removeItem:key=>values.delete(key)}

test('token, actor scope and logout publish invalidations without exposing credentials',() => {
  const events=[];const unsubscribe=api.onSessionChange(reason=>events.push(reason));const start=api.currentSessionRevision()
  api.saveToken('first-private-token');api.saveToken('first-private-token');api.setDemoActor('staff');api.clearToken()
  assert.deepEqual(events,['TOKEN_CHANGED','SCOPE_CHANGED','SESSION_CLEARED']);assert.equal(api.currentSessionRevision(),start+3)
  assert.equal(values.has('cloudtea-token'),false);unsubscribe();api.clearToken();assert.equal(events.length,3)
})
test('handoff replies serialize exactly the typed payload and bearer identity',async () => {
  api.saveToken('current-private-token')
  const payload={clientMessageId:'00000000-0000-4000-8000-000000000001',text:'回复',resolve:true}
  const response={id:'handoff-id',status:'RESOLVED'}
  globalThis.fetch=async (url,options)=>{
    assert.equal(url,'/api/v1/merchant/agent-handoffs/handoff-id/reply');assert.equal(options.method,'POST')
    assert.equal(options.headers.Authorization,'Bearer current-private-token');assert.deepEqual(JSON.parse(options.body),payload)
    return new Response(JSON.stringify(response),{status:200})
  }
  assert.deepEqual(await api.replyToAgentHandoff('handoff-id',payload),response)
})
test('unauthorized current token is immediately cleared and invalidates private state',async () => {
  api.saveToken('expired-token');const events=[];const unsubscribe=api.onSessionChange(reason=>events.push(reason))
  globalThis.fetch=async()=>new Response(JSON.stringify({error:{code:'UNAUTHENTICATED',message:'请先登录'}}),{status:401})
  await assert.rejects(api.getAgentHandoffs(),e=>e instanceof api.ApiError&&e.status===401)
  assert.equal(values.has('cloudtea-token'),false);assert.deepEqual(events,['SESSION_CLEARED']);unsubscribe()
})
test('late unauthorized responses from a former token do not sign out the new identity',async () => {
  api.saveToken('old-token');let finish
  globalThis.fetch=()=>new Promise(resolve=>{finish=resolve})
  const request=api.getAgentHandoffs();api.saveToken('new-token')
  finish(new Response(JSON.stringify({error:{message:'expired'}}),{status:401}))
  await assert.rejects(request,api.ApiError);assert.equal(values.get('cloudtea-token'),'new-token')
})
