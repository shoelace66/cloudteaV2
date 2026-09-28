<script setup lang="ts">
import { onMounted, onUnmounted, ref } from 'vue'
import { call, getCatalog, currentSessionRevision, onSessionChange, ApiError, type Row } from './api'
defineProps<{isOwner:boolean}>()
const rows=ref<Row[]>([]),ledger=ref<Row[]>([]),draft=ref<Row|null>(null),busy=ref(false),error=ref(''),notice=ref('')
const drafts=ref<Row[]>([])
const uncertain=ref(false)
const reason=ref('CORRECTION'),note=ref('')
let pending:{fingerprint:string;key:string}|null=null,disposed=false
const unsubscribe=onSessionChange(()=>{pending=null;uncertain.value=false;draft.value=null;drafts.value=[];rows.value=[];ledger.value=[]})
onUnmounted(()=>{disposed=true;unsubscribe()})
async function load(){const scope=currentSessionRevision();const [products,entries,pendingDrafts]=await Promise.all([getCatalog(),call<Row[]>('/api/v1/merchant/inventory/ledger'),call<Row[]>('/api/v1/merchant/inventory/stocktakes')]);if(disposed||scope!==currentSessionRevision())return;rows.value=products.filter(p=>p.stock_revision!=null).map(p=>({...p,selected:false,delta:0}));ledger.value=entries;drafts.value=pendingDrafts}
function openDraft(value:Row){if(uncertain.value)return;pending=null;draft.value={...value,lines:value.lines.map((line:Row)=>({...line,counted:line.onHand}))}}
async function run(action:()=>Promise<void>){if(busy.value)return;busy.value=true;error.value='';notice.value='';try{await action()}catch(e){error.value=e instanceof Error?e.message:'操作失败'}finally{busy.value=false}}
async function command(path:string,body:unknown){
  const fingerprint=JSON.stringify([path,body])
  if(pending&&pending.fingerprint!==fingerprint)throw new Error('上次操作结果未确认，请先重试原操作')
  if(!pending)pending={fingerprint,key:crypto.randomUUID()}
  const scope=currentSessionRevision()
  try{
    const result=await call<Row>(path,{method:'POST',headers:{'Idempotency-Key':pending.key},body:JSON.stringify(body)})
    if(disposed||scope!==currentSessionRevision())throw new Error('登录范围已变化，请刷新')
    pending=null;uncertain.value=false;return result
  }catch(e){
    if(scope===currentSessionRevision()){
      if(e instanceof ApiError&&e.status<500){pending=null;uncertain.value=false}else uncertain.value=true
    }
    throw e
  }
}
async function adjust(){await run(async()=>{const lines=rows.value.filter(p=>Number(p.delta)!==0).map(p=>({skuId:p.sku_id,delta:Number(p.delta),expectedRevision:p.stock_revision}));if(!lines.length)throw new Error('请填写至少一项调整数量');await command('/api/v1/merchant/inventory/adjustments',{lines,reason:reason.value,note:note.value});notice.value='调整已入账';await load()})}
async function start(){await run(async()=>{const skuIds=rows.value.filter(p=>p.selected).map(p=>p.sku_id);if(!skuIds.length)throw new Error('请选择盘点规格');const result=await command('/api/v1/merchant/inventory/stocktakes',{skuIds});draft.value={...result,lines:result.lines.map((line:Row)=>({...line,counted:line.onHand,name:rows.value.find(r=>r.sku_id===line.skuId)?.sku_name||line.skuId}))}})}
async function confirm(){await run(async()=>{if(!draft.value)return;await command(`/api/v1/merchant/inventory/stocktakes/${draft.value.stocktakeId}/confirm`,{expectedRevision:draft.value.revision,counts:draft.value.lines.map((line:Row)=>({skuId:line.skuId,onHand:Number(line.counted),stockRevision:line.stockRevision}))});draft.value=null;notice.value='盘点差异已入账';await load()})}
onMounted(()=>run(load))
</script>
<template>
  <section class="panel inventory">
    <h3>库存调整与盘点</h3>
    <p>调整数量为正数表示入库、负数表示减少。盘点期间发生销售或预占时，需要重新盘点。</p>
    <p v-if="error" role="alert" class="error">{{error}}</p><p v-if="notice" role="status">{{notice}}</p>
    <div class="scroll"><table><thead><tr><th>盘点</th><th>规格</th><th>在库</th><th>预占</th><th>调整数量</th></tr></thead><tbody>
      <tr v-for="row in rows" :key="row.sku_id"><td><input v-model="row.selected" type="checkbox" :disabled="busy||uncertain" :aria-label="'选择'+row.sku_name"/></td><td>{{row.sku_name}}</td><td>{{row.on_hand}}</td><td>{{row.reserved}}</td><td><input v-model.number="row.delta" type="number" min="-1000000" max="1000000" :disabled="busy||uncertain" :aria-label="row.sku_name+'调整数量'"/></td></tr>
    </tbody></table></div>
    <label>调整原因 <select v-model="reason" :disabled="busy||uncertain"><option value="CORRECTION">纠正</option><option value="RECEIPT">收货</option><option value="DAMAGE">损耗</option></select></label>
    <label>备注 <input v-model="note" maxlength="500" :disabled="busy||uncertain"/></label>
    <div class="actions"><button :disabled="busy" @click="adjust">提交整批调整</button><button :disabled="busy" @click="start">创建所选盘点</button><button :disabled="busy||uncertain" @click="run(load)">刷新库存</button></div>
    <div v-if="draft"><h4>盘点单 {{draft.stocktakeId}}</h4><label v-for="line in draft.lines" :key="line.skuId">{{line.name}}，基准 {{line.onHand}}，实盘 <input v-model.number="line.counted" type="number" min="0" max="1000000" :disabled="busy||uncertain"/></label><button v-if="isOwner" :disabled="busy" @click="confirm">确认盘点差异</button><p v-else>盘点确认需要店主账号。</p></div>
    <h4>待确认盘点单</h4><button v-for="item in drafts" :key="item.stocktakeId" :disabled="busy" @click="openDraft(item)">{{item.created_at}} · {{item.lines.length}} 项</button>
    <h4>最近 31 天库存台账（最近 200 条）</h4>
    <div class="scroll"><table><thead><tr><th>时间</th><th>规格</th><th>原因</th><th>在库变化</th><th>预占变化</th><th>在库余额</th></tr></thead><tbody><tr v-for="entry in ledger" :key="entry.id"><td>{{entry.created_at}}</td><td>{{rows.find(r=>r.sku_id===entry.sku_id)?.sku_name||entry.sku_id}}</td><td>{{entry.reason}}</td><td>{{entry.change_on_hand}}</td><td>{{entry.change_reserved}}</td><td>{{entry.balance_after}}</td></tr></tbody></table></div>
  </section>
</template>
<style scoped>
.inventory{padding:24px}.scroll{overflow:auto}table{border-collapse:collapse;width:100%}td,th{padding:12px;text-align:left;border-bottom:1px solid #ddd}label{display:block;margin:12px 0}input[type=number]{width:110px}input,select{padding:8px}button{padding:10px 16px}.actions{display:flex;gap:12px;flex-wrap:wrap}.error{color:#a32222}
</style>
