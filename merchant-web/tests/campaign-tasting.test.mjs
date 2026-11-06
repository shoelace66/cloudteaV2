import {test} from 'node:test'
import assert from 'node:assert/strict'
import {readFile} from 'node:fs/promises'
import vm from 'node:vm'
import * as vue from 'vue'
import ts from 'typescript'

const source=(await readFile(new URL('../src/ContestMarketing.vue',import.meta.url),'utf8')).match(/<script setup lang="ts">([\s\S]*?)<\/script>/)[1]
const compiled=ts.transpileModule(source+'\nexport const subject={load,saveCampaign,linkTasting,campaign,campaigns,tastingLinks,bookableEvents,error,notice};', {compilerOptions:{target:ts.ScriptTarget.ES2022,module:ts.ModuleKind.CommonJS}}).outputText
function mount(overrides={}){
 const writes=[]
 const api={currentSessionRevision:()=>1,getCoupons:async()=>[],getDiscounts:async()=>[],getCatalog:async()=>[],getCampaigns:async()=>[],getTastingEvents:async()=>[],
 createCampaign:async(body)=>writes.push(['create',body]),linkCampaignTasting:async(...args)=>writes.push(['link',...args]),...overrides}
 const module={exports:{}}
 vm.runInNewContext(compiled,{exports:module.exports,module,require:name=>name==='vue'?{...vue,onMounted(){},onUnmounted(){}}:api,defineProps:()=>({isOwner:true}),defineEmits:()=>()=>{},Date,Map,Object,Error,Promise})
 return {...module.exports.subject,writes}
}
test('only future published tasting events can be selected for promotion registration',async()=>{
 const future=new Date(Date.now()+86400000).toISOString(),past=new Date(Date.now()-10000).toISOString()
 const state=mount({getTastingEvents:async()=>[{id:'live',status:'PUBLISHED',starts_at:future},{id:'draft',status:'DRAFT',starts_at:future},{id:'cancel',status:'CANCELLED',starts_at:future},{id:'past',status:'PUBLISHED',starts_at:past}]})
 await state.load();assert.deepEqual(Array.from(state.bookableEvents.value,x=>x.id),['live'])
})
test('new promotion saves the chosen event identity without creating or publishing an event',async()=>{
 const state=mount();Object.assign(state.campaign,{name:'茶礼搭配',content:'一起品茶',tastingEventId:'existing-event'})
 await state.saveCampaign();assert.equal(state.writes.length,1)
 assert.deepEqual(JSON.parse(JSON.stringify(state.writes[0])),['create',{name:'茶礼搭配',content:'一起品茶',tastingEventId:'existing-event'}])
})
test('existing promotion links with optimistic revision and reloads server state',async()=>{
 const state=mount({getCampaigns:async()=>[{id:'campaign',tasting_event_id:'event',revision:4}]})
 state.tastingLinks.campaign='event';await state.linkTasting({id:'campaign',revision:3})
 assert.deepEqual(Array.from(state.writes[0]),['link','campaign','event',3]);assert.equal(state.campaigns.value[0].revision,4)
})
test('failed link keeps chosen event available for review and does not announce success',async()=>{
 const state=mount({linkCampaignTasting:async()=>{throw Error('活动已变化，请刷新后重试')}})
 state.tastingLinks.campaign='event';await state.linkTasting({id:'campaign',revision:3})
 assert.match(state.error.value,/活动已变化/);assert.equal(state.notice.value,'');assert.equal(state.tastingLinks.campaign,'event')
})

test('legacy deployment saves a draft without unsupported tasting-event fields',async()=>{
 const state=mount({campaignTastingEnabled:false});Object.assign(state.campaign,{name:'茶香邀约',content:'欢迎到店品茶',tastingEventId:'ignored'})
 await state.saveCampaign()
 assert.deepEqual(JSON.parse(JSON.stringify(state.writes)),[['create',{name:'茶香邀约',content:'欢迎到店品茶'}]])
 assert.match(state.notice.value,/预约与品鉴/)
 assert.doesNotMatch(state.notice.value,/审核并启用后会在用户端/)
})
