<script setup lang="ts">
import {onMounted,onUnmounted,reactive,ref} from 'vue'
import * as api from './api'
import type {MerchantReview,ReviewReplyPolicy} from './api'
const props=defineProps<{isOwner:boolean}>()
const items=ref<MerchantReview[]>([]),total=ref(0),page=ref(1),filter=ref<'ALL'|'UNREPLIED'|'REPLIED'>('ALL')
const policy=ref<ReviewReplyPolicy|null>(null),loading=ref(false),busy=ref(false),error=ref(''),notice=ref('')
const editor=reactive({id:'',text:'',revision:0,conflict:false})
let disposed=false,generation=0,inFlight=0,timer:ReturnType<typeof setInterval>|undefined
const date=(value:string|null)=>value?new Date(value).toLocaleString('zh-CN',{hour12:false}):''
const status=(item:MerchantReview)=>item.replyStatus==='MANUAL'?(item.rating<4?'待人工回复':'未回复'):({REPLIED:'已回复',QUEUED:'等待 AI 回复',RUNNING:'AI 正在回复',FAILED:'AI 回复失败',CANCELLED:'待人工回复'}[item.replyStatus]||'未回复')
async function load(quiet=false){
  if(quiet&&inFlight)return
  inFlight++
  const stamp=++generation,scope=api.currentSessionRevision()
  const current=()=>!disposed&&stamp===generation&&scope===api.currentSessionRevision()
  if(!quiet)loading.value=true
  try{
    const [reviews,settings]=await Promise.all([api.getReviews(filter.value,page.value),api.getReviewReplyPolicy()])
    if(!current())return
    items.value=reviews.items;total.value=reviews.total;policy.value=settings
    if(!quiet)error.value=''
  }catch(e){if(current())error.value=e instanceof Error?e.message:'评价加载失败'}
  finally{inFlight--;if(current())loading.value=false}
}
async function run(task:()=>Promise<unknown>,message:string){
  if(busy.value)return
  busy.value=true;error.value='';notice.value=''
  const scope=api.currentSessionRevision()
  try{await task();if(!disposed&&scope===api.currentSessionRevision()){notice.value=message;await load();return true}}
  catch(e){if(!disposed&&scope===api.currentSessionRevision()){
    if(e instanceof api.ApiError&&e.status===409){await load();if(editor.id)editor.conflict=true}
    error.value=e instanceof Error?e.message:'操作失败'
  }}finally{busy.value=false}
  return false
}
async function toggle(){
  if(!props.isOwner||!policy.value)return
  const enabled=!policy.value.enabled
  if(enabled&&!window.confirm('开启后，AI 将自动发布本店新旧 4～5 星未回复评价的回复。1～3 星仍由人工处理。确认开启？'))return
  await run(()=>api.setReviewReplyPolicy(enabled,policy.value!.revision),enabled?'AI 自动回复已开启，符合条件的评价已加入队列':'AI 自动回复已关闭，未完成任务已停止')
}
function edit(item:MerchantReview){Object.assign(editor,{id:item.id,text:item.replyContent||'',revision:item.replyRevision,conflict:false});error.value='';notice.value=''}
async function save(){
  if(!editor.text.trim()||editor.conflict)return
  if(await run(()=>api.replyReview(editor.id,editor.text.trim(),editor.revision),'回复已发布，顾客可在原评价下查看'))editor.id=''
}
function rebaseEditor(item:MerchantReview){editor.revision=item.replyRevision;editor.conflict=false;error.value='';notice.value='已载入最新版本，请核对下方草稿后再次发布'}
function changeFilter(){page.value=1;editor.id='';void load()}
function turn(delta:number){page.value+=delta;editor.id='';void load()}
const unsubscribe=api.onSessionChange(()=>{generation++;items.value=[];policy.value=null;total.value=0;editor.id='';error.value='';notice.value='';page.value=1;void load()})
onMounted(()=>{void load();timer=setInterval(()=>{if(!document.hidden&&!busy.value&&!loading.value)void load(true)},5000)})
onUnmounted(()=>{disposed=true;generation++;unsubscribe();if(timer)clearInterval(timer)})
</script>
<template>
  <div class="stack review-workspace">
    <section class="panel">
      <div class="panel-head"><div><small>CUSTOMER REVIEWS</small><h3>顾客评价</h3></div><button class="ghost small" :disabled="loading||busy" @click="load()">刷新评价</button></div>
      <div class="reply-policy"><div><b>AI 自动回复 · {{policy?.enabled?'已开启':'已关闭'}}</b><p>开启后自动回复新旧 4～5 星未回复评价，1～3 星由人工处理。{{policy?.pendingCount?` 当前排队 ${policy.pendingCount} 条。`:''}}</p></div>
        <button v-if="isOwner" role="switch" :aria-checked="!!policy?.enabled" class="small" :class="policy?.enabled?'ghost':'primary'" :disabled="!policy||busy||(!policy.enabled&&!policy.modelAvailable)" @click="toggle">{{policy?.enabled?'关闭自动回复':'开启自动回复'}}</button>
        <span v-else class="muted">开关由店主设置</span>
      </div>
      <p v-if="policy&&!policy.modelAvailable" class="notice info">文本模型未配置或已停用，请联系管理员。仍可人工回复{{policy.enabled?'，也可关闭自动回复':''}}。</p>
      <div class="review-toolbar"><label>评价筛选 <select v-model="filter" :disabled="busy" @change="changeFilter"><option value="ALL">全部</option><option value="UNREPLIED">未回复</option><option value="REPLIED">已回复</option></select></label><span>共 {{total}} 条评价</span></div>
      <div v-if="error" class="notice error" role="alert">{{error}}</div><div v-if="notice" class="notice success" role="status">{{notice}}</div>
      <p v-if="loading" role="status">正在读取评价…</p>
      <p v-else-if="!items.length" class="soft-empty">当前筛选下暂无评价。</p>
      <article v-for="item in items" :key="item.id" class="review-card">
        <div class="review-card-head"><div><span class="review-stars">{{'★'.repeat(item.rating)}}{{'☆'.repeat(5-item.rating)}} · {{item.rating}} 星</span><h4>{{item.productNames||'订单商品'}}</h4></div><span class="state">{{status(item)}}</span></div>
        <p class="muted">{{item.customerName}} · {{item.orderNo}} · {{date(item.createdAt)}}</p>
        <p class="review-text">{{item.content}}</p>
        <div v-if="item.replyContent" class="merchant-reply"><b>{{item.replySource==='AI'?'AI 自动回复':'商家回复'}}</b><p class="review-text">{{item.replyContent}}</p><small>{{date(item.repliedAt)}}</small></div>
        <p v-if="!item.replyContent&&item.replyError" class="notice info">{{item.replyError}}</p>
        <form v-if="editor.id===item.id" @submit.prevent="save" class="reply-editor">
          <label :for="'reply-'+item.id">{{item.replyContent?'修改回复':'人工回复'}}</label>
          <textarea :id="'reply-'+item.id" v-model="editor.text" maxlength="1000" rows="4" :disabled="busy" required placeholder="针对顾客的实际体验回复…"></textarea>
          <small>{{editor.text.length}} / 1000</small>
          <p v-if="editor.conflict" class="notice info">该回复已变化，草稿已保留。请核对最新回复后继续编辑。</p>
          <div class="record-actions"><button v-if="editor.conflict" type="button" class="ghost small" :disabled="busy" @click="rebaseEditor(item)">按最新回复继续编辑</button><button class="primary small" :disabled="busy||!editor.text.trim()||editor.conflict">发布回复</button><button type="button" class="ghost small" :disabled="busy" @click="editor.id=''">取消</button></div>
        </form>
        <div v-else class="record-actions"><button class="ghost small" :disabled="busy" @click="edit(item)">{{item.replyContent?'修改回复':'人工回复'}}</button><button v-if="item.replyStatus==='FAILED'&&item.rating>=4&&policy?.enabled" class="ghost small" :disabled="busy||!policy.modelAvailable" @click="run(()=>api.retryReviewReply(item.id),'已重新加入 AI 回复队列')">重试 AI 回复</button></div>
      </article>
      <div class="review-pagination"><button class="ghost small" :disabled="page<=1||loading||busy" @click="turn(-1)">上一页</button><span>第 {{page}} / {{Math.max(1,Math.ceil(total/20))}} 页</span><button class="ghost small" :disabled="page*20>=total||loading||busy" @click="turn(1)">下一页</button></div>
    </section>
  </div>
</template>
<style scoped>
.review-workspace{min-width:0}.reply-policy,.review-toolbar,.review-card-head,.review-pagination{display:flex;justify-content:space-between;align-items:center;gap:16px;flex-wrap:wrap}.reply-policy{background:#f2f5ef;border-radius:12px;padding:18px;margin-bottom:20px}.reply-policy p{margin:8px 0 0;max-width:680px}.review-toolbar{margin:18px 0}.review-toolbar label{display:flex;align-items:center;gap:12px}.review-toolbar select{width:auto}.review-card{border-top:1px solid #e0e7df;padding:24px 0}.review-card h4{margin:8px 0}.review-stars{color:#866728;letter-spacing:1px}.review-text{white-space:pre-wrap;overflow-wrap:anywhere;line-height:1.8}.merchant-reply{border-left:3px solid #2c5948;padding:14px 20px;background:#f5f7f3;margin:16px 0;border-radius:0 8px 8px 0}.merchant-reply p{margin:8px 0}.reply-editor{display:grid;gap:10px;margin-top:16px}.reply-editor textarea{width:100%;box-sizing:border-box;resize:vertical}.review-pagination{justify-content:center;padding-top:20px}.review-card .record-actions{justify-content:flex-start;margin-top:12px}.muted{color:#65786f;font-size:13px}
</style>
