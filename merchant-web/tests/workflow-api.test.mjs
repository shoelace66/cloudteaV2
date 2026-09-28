import { test } from 'node:test'
import assert from 'node:assert/strict'
import { readFile } from 'node:fs/promises'
import ts from 'typescript'
const compile=source=>ts.transpileModule(source,{compilerOptions:{target:ts.ScriptTarget.ES2022,module:ts.ModuleKind.ES2022}}).outputText
const asModule=source=>'data:text/javascript;base64,'+Buffer.from(source).toString('base64')
const apiUrl=asModule(compile(await readFile(new URL('../src/api.ts',import.meta.url),'utf8')))
const common=await import(apiUrl)
const workflow=await import(asModule(compile(await readFile(new URL('../src/workflows/api.ts',import.meta.url),'utf8')).replace("from '../api'",'from '+JSON.stringify(apiUrl))))
const values=new Map();globalThis.sessionStorage={getItem:key=>values.get(key)||null,setItem:(k,v)=>values.set(k,v),removeItem:k=>values.delete(k)}
test('an uncertain workflow command reuses its exact key, a later deliberate action gets a new key',async()=>{
  common.saveToken('test-owner');const keys=[];let fail=true
  globalThis.fetch=async(url,options)=>{keys.push(options.headers['Idempotency-Key']);if(fail)throw Error('Response lost');return new Response(JSON.stringify({id:'r',revision:2}),{status:200})}
  const send=()=>workflow.action('r','draft',1,{draft:{product:{name:'保留本地内容'}}},'PATCH')
  await assert.rejects(send(),/Response lost/);fail=false;await send();assert.equal(keys[0],keys[1]);await send();assert.notEqual(keys[1],keys[2])
})
test('switching the authenticated scope drops pending workflow command keys',async()=>{
  const keys=[];globalThis.fetch=async(url,options)=>{keys.push(options.headers['Idempotency-Key']);throw Error('network')}
  await assert.rejects(workflow.action('r','prepare',2));common.saveToken('different-owner')
  await assert.rejects(workflow.action('r','prepare',2));assert.notEqual(keys[0],keys[1])
})
test('private image requests use bearer authentication and return blobs instead of public URLs',async()=>{
  common.saveToken('asset-owner');globalThis.fetch=async(url,options)=>{
    assert.equal(url,'/api/v1/merchant/marketing/assets/asset-id/content');assert.equal(options.headers.Authorization,'Bearer asset-owner')
    return new Response(new Uint8Array([137,80,78,71]),{headers:{'Content-Type':'image/png'}})
  }
  const image=await workflow.blob('asset-id');assert(image instanceof Blob);assert.equal(image.type,'image/png');assert.equal(image.size,4)
})
