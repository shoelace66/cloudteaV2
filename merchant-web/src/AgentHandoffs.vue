<script setup lang="ts">
import { computed, onMounted, onUnmounted, ref, watch } from 'vue'
import * as api from './api'
import type { MerchantHandoff, MerchantHandoffStatus } from './api'
import { handoffReplies } from './handoffSession'

const handoffs = ref<MerchantHandoff[]>([]), selectedId = ref(''), filter = ref<'ALL' | MerchantHandoffStatus>('ALL')
const loading = ref(false), sending = ref(false), error = ref(''), notice = ref(''), lastSync = ref('')
const replyText = ref(''), resolveReply = ref(false), draftVersion = ref(0)
const selected = computed(() => handoffs.value.find(row => row.id === selectedId.value) || null)
const visible = computed(() => handoffs.value.filter(row => filter.value === 'ALL' || row.status === filter.value))
const pending = computed(() => { draftVersion.value; return selectedId.value ? handoffReplies.get(selectedId.value).pending : null })
const counts = computed(() => ({ OPEN: handoffs.value.filter(row => row.status === 'OPEN').length, IN_PROGRESS: handoffs.value.filter(row => row.status === 'IN_PROGRESS').length, RESOLVED: handoffs.value.filter(row => row.status === 'RESOLVED').length }))
const canReply = computed(() => Boolean(selected.value && (pending.value || !['RESOLVED','CLOSED'].includes(selected.value.status))))
const states: Record<MerchantHandoffStatus,string> = { OPEN: '待接入', IN_PROGRESS: '处理中', RESOLVED: '已解决', CLOSED: '已关闭' }
const tabs: { value: 'ALL' | MerchantHandoffStatus; label: string }[] = [{value:'ALL',label:'全部'},{value:'OPEN',label:'待接入'},{value:'IN_PROGRESS',label:'处理中'},{value:'RESOLVED',label:'已解决'}]
let mounted = true, listSequence = 0
let listAbort: AbortController | null = null, replyAbort: AbortController | null = null

function date(value: string) { const parsed = new Date(value); return Number.isNaN(parsed.getTime()) ? '时间未知' : parsed.toLocaleString('zh-CN',{month:'numeric',day:'numeric',hour:'2-digit',minute:'2-digit'}) }
function loadDraft() {
  const draft = selectedId.value ? handoffReplies.get(selectedId.value) : null
  replyText.value = draft?.text || ''; resolveReply.value = draft?.resolve || false; draftVersion.value++
}
watch(selectedId, () => { error.value = ''; notice.value = ''; loadDraft() })
function editDraft() {
  if(!selectedId.value || pending.value) return
  handoffReplies.edit(selectedId.value,replyText.value,resolveReply.value)
}
function selectHandoff(id: string) { if(!sending.value) selectedId.value = id }
function selectFilter(value: 'ALL' | MerchantHandoffStatus) {
  filter.value = value
  if(selected.value && value !== 'ALL' && selected.value.status !== value && !sending.value) selectedId.value = ''
}
function discardPrivateView() {
  listSequence++; listAbort?.abort(); replyAbort?.abort()
  handoffs.value = []; selectedId.value = ''; replyText.value = ''; resolveReply.value = false
  lastSync.value = ''; error.value = ''; notice.value = ''; loading.value = false; sending.value = false; draftVersion.value++
}
const unsubscribe = api.onSessionChange(() => { handoffReplies.clear(); discardPrivateView() })

async function refresh() {
  if(sending.value) return
  listAbort?.abort(); listAbort = new AbortController()
  const request = ++listSequence, scope = api.currentSessionRevision()
  loading.value = true; error.value = ''
  try {
    const result = await api.getAgentHandoffs(listAbort.signal)
    if(!mounted || request !== listSequence || scope !== api.currentSessionRevision()) return
    handoffs.value = result; lastSync.value = new Date().toISOString()
    if(selectedId.value && !result.some(item => item.id === selectedId.value)) selectedId.value = ''
  } catch(e) {
    if(!mounted || request !== listSequence || scope !== api.currentSessionRevision()) return
    if(e instanceof DOMException && e.name === 'AbortError') return
    if(e instanceof api.ApiError && [401,403].includes(e.status)) { handoffReplies.clear(); discardPrivateView() }
    error.value = e instanceof Error ? e.message : '无法加载转人工请求，请稍后重试。'
  } finally { if(mounted && request === listSequence) loading.value = false }
}

async function sendReply() {
  if(sending.value || !selected.value || !canReply.value) return
  const id = selected.value.id, scope = api.currentSessionRevision()
  error.value = ''; notice.value = ''
  let request: Readonly<api.HandoffReplyRequest>
  try { editDraft(); request = handoffReplies.prepare(id); draftVersion.value++ }
  catch(e) { error.value = e instanceof Error ? e.message : '回复内容无效'; return }
  sending.value = true; listAbort?.abort(); listSequence++; loading.value = false
  replyAbort = new AbortController()
  try {
    const updated = await api.replyToAgentHandoff(id,request,replyAbort.signal)
    if(!mounted || scope !== api.currentSessionRevision()) return
    handoffs.value = handoffs.value.map(row => row.id === id ? updated : row)
    handoffReplies.succeeded(id); loadDraft(); lastSync.value = new Date().toISOString()
    notice.value = request.resolve ? '回复已发送给顾客，关联服务工单已解决。' : '回复已发送给顾客，当前请求进入处理中。'
  } catch(e) {
    if(!mounted || scope !== api.currentSessionRevision()) return
    if(e instanceof DOMException && e.name === 'AbortError') return
    if(e instanceof api.ApiError && [400,403,404,422].includes(e.status)) {
      handoffReplies.rejected(id); draftVersion.value++
      if([403,404].includes(e.status)) { handoffReplies.clear(); discardPrivateView() }
      error.value = e.message
    } else {
      error.value = `${e instanceof Error ? e.message : '网络连接失败'}。发送结果尚未确认，请点击“重试同一条回复”；系统会复用原消息编号，避免重复发送。`
    }
  } finally { if(mounted && scope === api.currentSessionRevision()) sending.value = false }
}

onMounted(refresh)
onUnmounted(() => { mounted = false; unsubscribe(); discardPrivateView() })
</script>

<template>
  <section class="handoff-workspace" aria-label="智能体转人工服务">
    <div class="handoff-heading"><div><p class="eyebrow">AI → HUMAN SERVICE</p><h2>把未尽的问题，交给懂茶的人。</h2><p>接续顾客主动授权的智能体咨询，回复会回到顾客的同一段对话。</p></div><button class="ghost" :disabled="loading || sending" @click="refresh">{{ loading ? '正在同步…' : '刷新请求 ↻' }}</button></div>
    <div class="privacy-note"><span aria-hidden="true">◎</span><p><b>仅查看顾客已授权共享的内容</b><br>此处不包含顾客的长期记忆、个人偏好图谱或未分享的其他对话。仅展示当前门店可处理的请求。</p></div>
    <div class="handoff-metrics"><div><span class="count-dot open"></span><strong>{{ lastSync ? counts.OPEN : '—' }}</strong><span>待接入</span></div><div><span class="count-dot progress"></span><strong>{{ lastSync ? counts.IN_PROGRESS : '—' }}</strong><span>处理中</span></div><div><span class="count-dot resolved"></span><strong>{{ lastSync ? counts.RESOLVED : '—' }}</strong><span>已解决</span></div><p>{{lastSync ? `最近同步 ${date(lastSync)}` : '等待服务端数据'}}</p></div>
    <p v-if="error" class="handoff-error" role="alert">{{ error }}</p><p v-if="notice" class="handoff-notice" role="status">{{ notice }}</p>
    <div class="handoff-columns">
      <aside class="handoff-inbox"><nav class="handoff-tabs" aria-label="按处理状态筛选"><button v-for="tab in tabs" :key="tab.value" :class="{active:filter === tab.value}" :aria-pressed="filter === tab.value" :disabled="sending" @click="selectFilter(tab.value)">{{tab.label}}</button></nav><div v-if="loading && !handoffs.length" class="handoff-empty" role="status">正在读取当前门店的请求…</div><div v-else-if="!visible.length" class="handoff-empty">{{error ? '当前无法获取请求，请重试。' : '此状态下暂无转人工请求。'}}</div><button v-for="item in visible" :key="item.id" class="handoff-card" :class="{selected:selectedId === item.id}" :aria-pressed="selectedId === item.id" :disabled="sending" @click="selectHandoff(item.id)"><span class="card-top"><span>{{ item.customerName || '顾客' }}</span><span :class="['handoff-badge',item.status.toLowerCase()]">{{ states[item.status] }}</span></span><strong>{{ item.subject }}</strong><span class="card-bottom">{{ date(item.createdAt) }}<span>{{ item.messages.length }} 条商家回复</span></span></button></aside>
      <section v-if="selected" class="handoff-detail" :aria-label="`处理${selected.customerName}的咨询`"><header><p class="eyebrow">CUSTOMER CARE · {{ selected.customerName }}</p><h3>{{ selected.subject }}</h3><div class="detail-meta"><span :class="['handoff-badge',selected.status.toLowerCase()]">{{states[selected.status]}}</span><span>{{date(selected.createdAt)}}</span><span class="ticket-reference">关联工单 {{selected.ticketId}}</span></div></header>
        <section class="request-description"><h4>顾客确认的问题</h4><p>{{ selected.description }}</p></section>
        <details class="shared-context" open><summary>顾客授权共享的上下文 <span>只读摘录</span></summary><div v-if="selected.context.length" class="context-messages"><article v-for="(message,index) in selected.context" :key="index"><span>{{message.role === 'USER' ? '顾客' : '智能体'}}</span><p>{{message.text}}</p></article></div><p v-else class="context-text">顾客未分享额外对话内容，请结合工单主题继续沟通。</p></details>
        <div class="merchant-history"><h4>商家回复记录 <span>{{selected.messages.length}} 条</span></h4><p v-if="!selected.messages.length" class="no-replies">还没有商家回复。首次回复后，请求会进入处理中。</p><article v-for="message in selected.messages" :key="message.id" class="merchant-message"><div><b>门店商家</b><time>{{date(message.createdAt)}}</time></div><p>{{message.text}}</p></article></div>
        <form v-if="canReply" class="reply-form" @submit.prevent="sendReply"><label for="handoff-reply">{{ pending ? '待确认的回复（重试时保持原内容）' : '给顾客的回复' }}<span>{{replyText.length}} / 2000</span></label><textarea id="handoff-reply" v-model="replyText" :readonly="Boolean(pending) || sending" required maxlength="2000" rows="5" placeholder="说明处理建议或结果；不要复制与本次咨询无关的个人资料。" @input="editDraft"></textarea><p v-if="pending && !sending" class="retry-hint">上次发送结果尚未确认。重试会使用同一条消息编号，确认结果前暂不修改内容。</p><div class="reply-footer"><label class="resolve-check"><input v-model="resolveReply" type="checkbox" :disabled="Boolean(pending) || sending" @change="editDraft">回复后标记已解决</label><button class="primary" :disabled="sending || (!pending && !replyText.trim())">{{sending ? '正在发送…' : pending ? '重试同一条回复' : resolveReply ? '回复并解决' : '发送回复'}}</button></div><p class="reply-note">回复会对顾客可见，并同步到关联服务工单。</p></form>
        <div v-else class="resolved-note">本次请求已解决。顾客仍可查看以上回复记录。</div>
      </section>
      <section v-else class="handoff-detail handoff-placeholder"><span class="tea-circle" aria-hidden="true">茶</span><h3>选择一条请求，继续服务。</h3><p>先阅读顾客确认分享的上下文，再给出明确回复。<br>这里的每一条记录都来自当前门店的真实请求。</p></section>
    </div>
  </section>
</template>

<style scoped>
.handoff-detail>header{display:block}.request-description{margin:20px 0;color:#496844}.request-description h4{font-size:12px;font-weight:500}.request-description p{font-size:13px;line-height:1.9;white-space:pre-wrap;overflow-wrap:anywhere}.handoff-badge.closed{background:#ecefe8;color:#829174}
.handoff-workspace{color:#264936}.handoff-heading{display:flex;justify-content:space-between;align-items:center;gap:24px;margin-bottom:22px}.eyebrow{font-size:10px;letter-spacing:.18em;color:#8d7543;margin:0 0 10px;font-weight:600}.handoff-heading h2{font-family:'Songti SC','SimSun',serif;font-size:27px;font-weight:500;margin:0 0 10px}.handoff-heading p:not(.eyebrow){font-size:12px;color:#738070;margin:0;line-height:1.8}.handoff-heading button{font-size:12px;white-space:nowrap}.privacy-note{display:flex;align-items:center;gap:15px;padding:16px 20px;background:#edf2e8;border:1px solid #dce5d2;border-radius:10px}.privacy-note>span{font-size:29px;color:#839779}.privacy-note p{font-size:11px;line-height:1.8;margin:0;color:#667a60}.privacy-note b{font-weight:600;color:#496844}.handoff-metrics{display:flex;align-items:center;gap:28px;margin:22px 0;font-size:12px;color:#758170}.handoff-metrics>div{display:flex;align-items:center;gap:9px}.handoff-metrics strong{font:24px Georgia,serif;color:#365441}.handoff-metrics>p{margin-left:auto;font-size:10px}.count-dot{width:6px;height:6px;border-radius:50%}.count-dot.open{background:#b49254}.count-dot.progress{background:#4f8374}.count-dot.resolved{background:#a0ad96}.handoff-error,.handoff-notice{padding:13px 17px;border-radius:8px;font-size:12px;line-height:1.9;overflow-wrap:anywhere}.handoff-error{background:#fff0e8;color:#974f37;border:1px solid #ebd7c8}.handoff-notice{background:#e8f1e2;color:#426540;border:1px solid #d1e0c5}.handoff-columns{display:grid;grid-template-columns:310px minmax(0,1fr);gap:20px;align-items:start}.handoff-inbox,.handoff-detail{background:#fffefb;border:1px solid #dce3d5;border-radius:12px;overflow:hidden}.handoff-inbox{padding-bottom:5px}.handoff-tabs{display:flex;gap:2px;padding:15px 12px;border-bottom:1px solid #e6ebdf}.handoff-tabs button{border:0;background:none;font-size:11px;color:#839079;padding:9px 10px;border-radius:6px}.handoff-tabs button.active{background:#e9efe1;color:#3d6244}.handoff-card{display:block;width:calc(100% - 16px);margin:8px;border:1px solid transparent;background:none;text-align:left;padding:16px 14px;border-radius:8px;color:#36553c}.handoff-card.selected{background:#f0f4e9;border-color:#c9d7bc}.handoff-card:hover{background:#f4f6ef}.card-top{display:flex;justify-content:space-between;align-items:center;gap:9px;font-size:12px}.handoff-card>strong{display:block;margin:12px 0 17px;font-size:14px;font-weight:500;line-height:1.65;overflow-wrap:anywhere}.card-bottom{display:flex;justify-content:space-between;gap:8px;font-size:10px;color:#8a9681}.handoff-badge{display:inline-block;padding:4px 8px;border-radius:4px;font-size:10px;line-height:1.3;white-space:nowrap}.handoff-badge.open{background:#f3ecda;color:#9b7b3c}.handoff-badge.in_progress{background:#e2eee7;color:#427461}.handoff-badge.resolved{background:#ecefe8;color:#829174}.handoff-detail{padding:25px;min-height:580px;min-width:0}.handoff-detail header{border-bottom:1px solid #e2e7db;padding-bottom:22px}.handoff-detail h3{font:500 23px/1.6 'Songti SC','SimSun',serif;margin:0 0 12px;overflow-wrap:anywhere}.detail-meta{display:flex;flex-wrap:wrap;gap:12px;align-items:center;font-size:10px;color:#849078}.ticket-reference{font-family:'Cascadia Mono',monospace;overflow-wrap:anywhere}.shared-context{margin-top:22px;border:1px solid #e1e8d8;background:#f8faf3;border-radius:8px;overflow:hidden}.shared-context summary{padding:14px 16px;cursor:pointer;font-size:12px;color:#51704b;line-height:1.7}.shared-context summary>span{float:right;font-size:10px;color:#89977d}.context-text{margin:0;padding:0 16px 18px;color:#5b6f54;font-size:12px;line-height:1.95;white-space:pre-wrap;overflow-wrap:anywhere}.context-messages{padding:0 16px 6px}.context-messages article{border-top:1px solid #e3eadb;padding:13px 0}.context-messages article>span{font-size:10px;color:#87947b;display:flex;justify-content:space-between}.context-messages p{font-size:12px;line-height:1.9;margin:7px 0;white-space:pre-wrap;overflow-wrap:anywhere}.merchant-history{margin:25px 0}.merchant-history h4{font-size:12px;font-weight:500;color:#506947}.merchant-history h4 span{font-size:10px;color:#939f86;margin-left:7px}.no-replies{font-size:12px;color:#929c87;line-height:1.8}.merchant-message{padding:16px;margin-top:12px;background:#eef4e9;border-left:2px solid #98b483;border-radius:0 7px 7px 0}.merchant-message>div{display:flex;justify-content:space-between;gap:14px;font-size:10px;color:#839378}.merchant-message b{font-weight:500;color:#618053}.merchant-message p{font-size:13px;line-height:1.9;white-space:pre-wrap;overflow-wrap:anywhere;margin:10px 0 0}.reply-form{border-top:1px solid #e1e8d8;padding-top:22px}.reply-form>label{display:flex;justify-content:space-between;font-size:12px;margin-bottom:10px;color:#556e4e}.reply-form>label span{color:#97a28c;font-size:10px}.reply-form textarea{display:block;width:100%;box-sizing:border-box;border:1px solid #cfdbc4;background:#fff;border-radius:8px;padding:13px;resize:vertical;font:13px/1.8 'Microsoft YaHei',sans-serif;color:#345031}.reply-form textarea:read-only{background:#f4f6f0;color:#79866d}.reply-footer{display:flex;justify-content:space-between;align-items:center;gap:14px;margin-top:14px}.resolve-check{display:flex;align-items:center;gap:8px;font-size:11px;color:#657b59;cursor:pointer}.resolve-check input{accent-color:#52734b;width:15px;height:15px}.reply-footer button{font-size:12px;padding:11px 18px}.reply-note{font-size:10px;color:#97a18c;margin:13px 0 0}.retry-hint{font-size:11px;line-height:1.8;background:#f4eddd;color:#998250;padding:10px;border-radius:6px}.resolved-note{background:#f0f3eb;border-radius:8px;padding:18px;font-size:12px;color:#798a6b}.handoff-placeholder{display:flex;flex-direction:column;align-items:center;justify-content:center;text-align:center}.handoff-placeholder h3{font-size:24px;margin-top:25px}.handoff-placeholder>p{font-size:12px;line-height:2;color:#8a9680}.tea-circle{display:grid;place-items:center;width:75px;height:75px;border-radius:50%;border:1px solid #b7c7a5;color:#8aa072;font:36px 'SimSun',serif;box-shadow:0 0 0 9px #f0f4e9}.handoff-empty{padding:55px 20px;text-align:center;font-size:12px;line-height:1.8;color:#8e9c82}.handoff-workspace button:disabled{opacity:.55;cursor:wait}.handoff-workspace :focus-visible{outline:2px solid #9eac87;outline-offset:3px}@media(max-width:1050px){.handoff-columns{grid-template-columns:260px minmax(0,1fr)}.handoff-tabs{padding:12px 7px}.handoff-tabs button{font-size:10px;padding:8px}.handoff-detail{padding:20px}.handoff-heading h2{font-size:23px}}@media(max-width:820px){.handoff-columns{grid-template-columns:1fr}.handoff-inbox{max-height:380px;overflow:auto}.handoff-heading{align-items:flex-start}.handoff-heading h2{font-size:21px}.handoff-metrics{gap:16px;flex-wrap:wrap}.handoff-metrics>p{width:100%;margin:0}.handoff-detail{min-height:380px}.handoff-heading button{padding:9px}.handoff-tabs{position:sticky;top:0;background:#fffefb;z-index:1}.reply-footer{flex-wrap:wrap}.reply-footer button{margin-left:auto}.ticket-reference{width:100%;font-size:9px}.reply-form textarea{font-size:16px}.privacy-note p,.handoff-heading p:not(.eyebrow),.context-text,.context-messages p,.no-replies{font-size:13px}.handoff-workspace button{min-height:40px}}
</style>
