const test=require('node:test'),assert=require('node:assert/strict')
const {restoreDemoKnowledge}=require('./restore-demo-knowledge.cjs')
const snapshot={title:'演示版本 B',visibility:'CUSTOMER_PUBLIC',product_id:null,source_text:'仅用于演示的规则 B',reviewed_facts:'{}'}
const published={...snapshot,id:'doc',version_id:'version',active_version_id:'version',status:'PUBLISHED',withdrawn_at:null}

test('missing demo is created, approved, published and verified in sequence',async()=>{
  const calls=[]
  const result=await restoreDemoKnowledge(async(route,body)=>{
    calls.push({route,body})
    if(body===undefined)return calls.length===1?[]:[published]
    if(route==='/api/v1/merchant/knowledge')return {documentId:'doc',versionId:'version'}
    return {}
  },snapshot)
  assert.equal(result.status,'RESTORED')
  assert.deepEqual(calls.map(call=>call.route),['/api/v1/merchant/knowledge','/api/v1/merchant/knowledge','/api/v1/merchant/knowledge/doc/versions/version/approve','/api/v1/merchant/knowledge/doc/versions/version/publish','/api/v1/merchant/knowledge'])
  assert.equal(calls[1].body.content,snapshot.source_text)
})

test('an unchanged published demo and check-only missing demo never write',async()=>{
  const api=rows=>async(route,body)=>{assert.equal(body,undefined);return rows}
  assert.equal((await restoreDemoKnowledge(api([published]),snapshot)).status,'ALREADY_PUBLISHED')
  assert.equal((await restoreDemoKnowledge(api([]),snapshot,{checkOnly:true})).status,'MISSING')
})

test('merchant edits, unpublished revisions and ambiguous duplicate titles are never overwritten',async()=>{
  for(const rows of [[{...published,source_text:'商家更新的正文'}],[{...published,status:'APPROVED',version_id:'new-version'}],[{...published,withdrawn_at:'2026-10-02'}],[published,published]]){
    let calls=0
    await assert.rejects(restoreDemoKnowledge(async(route,body)=>{calls++;assert.equal(body,undefined);return rows},snapshot),/refusing/)
    assert.equal(calls,1)
  }
})

test('a failed publication is not retried automatically',async()=>{
  const calls=[]
  await assert.rejects(restoreDemoKnowledge(async(route,body)=>{
    calls.push(route)
    if(body===undefined)return []
    if(route.endsWith('/publish'))throw Error('connection reset')
    return {documentId:'doc',versionId:'version'}
  },snapshot),/connection reset/)
  assert.equal(calls.filter(route=>route.endsWith('/publish')).length,1)
})
