<script setup lang="ts">
import { computed, onMounted, onUnmounted, reactive, ref, watch } from 'vue'
import * as api from './api'
import type { Dashboard, Row } from './api'
import AccountAccess from './AccountAccess.vue'
import AgentHandoffs from './AgentHandoffs.vue'
import WorkflowWorkspace from './workflows/WorkflowWorkspace.vue'
import InventoryWorkspace from './InventoryWorkspace.vue'
import ContestMarketing from './ContestMarketing.vue'
import OrderDetails from './OrderDetails.vue'

const active = ref('overview')
const identity=ref<Row>({roles:[]}), storeInfo=ref<Row>({})
const isOwner=computed(()=>identity.value.roles?.includes('OWNER'))
const busy=ref(false)
const slots=ref<Row[]>([]), imports=ref<Row[]>([])
const slotForm=reactive({startsAt:'',endsAt:'',capacity:4})
const loading = ref(true)
const error = ref('')
const dashboard = ref<Dashboard | null>(null)
const overviewFunnel = ref<Row>({})
const showHelp = ref(false)
const pageLoading = ref(false)
const pageError = ref('')
const success = ref('')
const rows = ref<Row[]>([])
const extraRows = ref<Row[]>([])
const refunds = ref<Row[]>([])
const experiments = ref<Row[]>([])
const invitations = ref<Row[]>([])
const tastingEvents = ref<Row[]>([])
const tastingRegistrations = ref<Row[]>([])
const selectedTastingEvent = ref('')
const experimentResults = ref<Record<string, Row>>({})
const pageData = ref<Row>({})
const newProduct = reactive({ name: '', teaType: '红茶', flavorTags: 'sweet,low_bitterness', originClaim: '', description: '', skuName: '', netContentGrams: 100, priceYuan: 128, initialStock: 10 })
const newBatch = reactive({ productId: '', batchCode: '', originClaim: '', producedOn: '', expiresOn: '' })
const newKnowledge = reactive({ title: '', productId: '', visibility: 'CUSTOMER_PUBLIC', content: '', facts: '{}' })
const importFile = ref<File | null>(null)
const knowledgeProducts=ref<Row[]>([])
const brewFacts=reactive({temperature:'',grams:'',water:'',seconds:''})
const settingsForm = reactive({ name: '', address: '', phone: '', businessHours: '10:00-20:00', settings: {} as Row })
const newCampaign = reactive({ name: '', content: '' })
const newExperiment = reactive({ name: '', hypothesis: '', variants: 'A,B', primaryMetric: 'GUIDE_TO_ORDER' })
const newTastingEvent = reactive({ title: '', description: '', startsAt: '', endsAt: '', capacity: 8, waitlistEnabled: true })
const contestMetrics=ref<Row>({})
const updatedAt = computed(() => dashboard.value ? new Date(dashboard.value.asOf).toLocaleTimeString('zh-CN', { hour: '2-digit', minute: '2-digit' }) : '尚未同步')
const catalogProducts = computed(() => Array.from(new Map(rows.value.map(item => [item.product_id,item])).values()))
const nav = [
  ['settings', '账号管理中心', '⚙'], ['catalog', '商品管理', '◇'], ['orders', '订单管理', '▦'],
  ['members', '用户会员管理', '◎'], ['marketing', '营销活动管理', '✦'], ['knowledge', 'AI茶品知识库运维', '▤'],
  ['workflows', 'AI商品文案生成与发布', '✧'], ['customers', '人工客服', '☷'], ['insights', '数据统计看板', '↗']
]
const subnav=[['overview','经营总览'],['inventory','库存盘点'],['service','预约与品鉴'],['agent-handoffs','智能体转人工'],['account','账号授权']]
const title = computed(() => [...nav, ...subnav].find(item => item[0] === active.value)?.[1] || '经营总览')
let pageRevision = 0, overviewRevision = 0, disposed = false
onUnmounted(() => { disposed = true; pageRevision++; overviewRevision++ })

async function refresh() {
  const revision = ++overviewRevision, scope = api.currentSessionRevision()
  const current = () => !disposed && revision === overviewRevision && scope === api.currentSessionRevision()
  loading.value = true
  error.value = ''
  try { const [summary, funnel] = await Promise.all([api.getDashboard(), api.getFunnel()]); if(current()) { dashboard.value = summary; overviewFunnel.value = funnel.values || {} } } catch (e) { if(current()) error.value = e instanceof Error ? e.message : '加载失败' }
  finally { if(current()) loading.value = false }
}
onMounted(async()=>{ void refresh(); const scope=api.currentSessionRevision(); try { const [actor,store]=await Promise.all([api.me(),api.getSettings()]); if(!disposed&&scope===api.currentSessionRevision()) { identity.value=actor;storeInfo.value=store } }catch(e){if(!disposed&&scope===api.currentSessionRevision())fail(e)} })
watch(active, value => { pageRevision++; pageLoading.value=false; if (value !== 'overview') void loadPage(); else void refresh() })

function fail(e: unknown) { pageError.value = e instanceof Error ? e.message : '操作失败' }
async function loadPage() {
  const page = active.value, revision = ++pageRevision, scope = api.currentSessionRevision()
  const current = () => !disposed && page === active.value && revision === pageRevision && scope === api.currentSessionRevision()
  pageLoading.value = true; pageError.value = ''; success.value = ''; rows.value = []; extraRows.value = []; refunds.value = []; experiments.value = []; invitations.value = []; tastingEvents.value = []; tastingRegistrations.value = []; selectedTastingEvent.value = ''; experimentResults.value = {}; pageData.value = {}
  try {
    let apply = () => {}
    if (page === 'catalog') { const result = await api.getCatalog(); apply = () => { rows.value = result } }
    if (page === 'members') { const result = await api.getMembers(); apply = () => { rows.value = result } }
    if (page === 'knowledge') { const result=await Promise.all([api.getKnowledge(),api.getImports(),api.getCatalog()]);apply=()=>{rows.value=result[0];imports.value=result[1];knowledgeProducts.value=Array.from(new Map(result[2].map(x=>[x.product_id,x])).values())} }
    if (page === 'orders') { const result = await Promise.all([api.getOrders(), api.getRefunds()]); apply=()=>{rows.value = result[0]; refunds.value = result[1]} }
    if (page === 'service') { const result = await Promise.all([api.getBookings(), api.getTastingEvents(),api.getSlots()]); apply=()=>{rows.value = result[0]; tastingEvents.value = result[1]; slots.value=result[2]} }
    if (page === 'customers') { const result=await api.getTickets();apply=()=>{rows.value=result} }
    if (page === 'insights') { const [funnel,alerts,contest]=await Promise.all([api.getFunnel(),api.getStockAlerts(),api.getContestMetrics()]);apply=()=>{pageData.value=funnel;extraRows.value=alerts.values||[];contestMetrics.value=contest} }
    if (page === 'settings') {
      const [store, staff, campaigns, experimentList, invitationList] = await Promise.all([api.getSettings(), api.getStaff(), api.getCampaigns(), api.getExperiments(), api.getInvitations()])
      apply=()=>{pageData.value = store; rows.value = staff; extraRows.value = campaigns; experiments.value = experimentList; invitations.value = invitationList
      Object.assign(settingsForm, { name: store.name, address: store.address, phone: store.phone || '', businessHours: store.business_hours, settings: store.settings || {} })}
    }
    if(current()) { apply(); return true }
  } catch (e) { if(current())fail(e) } finally { if(current())pageLoading.value = false }
  return false
}
async function act(task: () => Promise<unknown>, message: string) {
  if(busy.value)return; busy.value=true; pageError.value = ''; success.value = ''
  const page=active.value, revision=pageRevision, scope=api.currentSessionRevision()
  const current=()=>!disposed&&page===active.value&&revision===pageRevision&&scope===api.currentSessionRevision()
  try { await task(); if(current()) { const loaded=await loadPage(); if(loaded) {success.value=message; if(page==='settings')storeInfo.value={...pageData.value}} } if(!disposed&&scope===api.currentSessionRevision())await refresh() } catch (e) { if(current())fail(e) } finally {busy.value=false}
}
async function changeProductType(item:Row,event:Event) {
  const select=event.target as HTMLSelectElement, value=select.value
  select.value=item.product_type
  if(!isOwner.value||busy.value||value===item.product_type)return
  await act(()=>api.setProductType(item.product_id,value,item.product_revision),'商品类型已更新')
}
async function withdrawProduct(item:Row) {
  if(!isOwner.value||busy.value||!window.confirm(`确认下架“${item.product_name}”？下架后顾客不能继续购买。`))return
  await act(()=>api.withdrawProduct(item.product_id),'商品已下架')
}
async function addProduct() {
  await act(() => api.createProduct({ name:newProduct.name, teaType:newProduct.teaType,
    flavorTags:newProduct.flavorTags.split(',').map(x => x.trim()).filter(Boolean), originClaim:newProduct.originClaim || null,
    description:newProduct.description, skuName:newProduct.skuName, netContentGrams:newProduct.netContentGrams,
    priceFen:Math.round(newProduct.priceYuan * 100), initialStock:newProduct.initialStock }), '商品草稿已建立')
}
async function addBatch() {
  if (!newBatch.productId) { pageError.value='请选择商品'; return }
  await act(() => api.createBatch(newBatch.productId,{ batchCode:newBatch.batchCode,originClaim:newBatch.originClaim||null,producedOn:newBatch.producedOn||null,expiresOn:newBatch.expiresOn||null }), '商品批次已建立')
}
async function addKnowledge() {
  let facts: Row
  facts={};for(const [key,value] of Object.entries({'brew.temp_c':brewFacts.temperature,'brew.tea_grams':brewFacts.grams,'brew.water_ml':brewFacts.water,'brew.seconds':brewFacts.seconds}))if(value!=='')facts[key]=Number(value)
  await act(() => api.createKnowledge({ ...newKnowledge, productId: newKnowledge.productId || null, facts }), '资料已进入待审核队列')
}
async function addSlot(){ await act(()=>api.createSlot({...slotForm,startsAt:new Date(slotForm.startsAt).toISOString(),endsAt:new Date(slotForm.endsAt).toISOString()}),'预约时段已开放') }
async function confirmPayment(id:string){ const reference=window.prompt('请输入已核对的收银凭据号');if(reference?.trim())await act(()=>api.confirmOrder(id,reference.trim()),'实际收银凭据已登记') }
async function shipOrder(id:string){const carrier=window.prompt('快递公司');if(!carrier?.trim())return;const trackingNo=window.prompt('演示运单号');if(!trackingNo?.trim())return;const route=window.prompt('演示轨迹，可用分号分隔（可留空）','已揽收；运输中');if(route===null)return;await act(()=>api.shipOrder(id,carrier.trim(),trackingNo.trim(),route.split(/[;；]/).map(x=>x.trim()).filter(Boolean).slice(0,10)),'快递发货已登记')}
async function resolveTicket(id:string){ const note=window.prompt('请填写给顾客的处理结果');if(note?.trim())await act(()=>api.updateTicket(id,'RESOLVED',note.trim()),'处理结果已保存，顾客可查看') }
async function confirmRefund(id:string){ if(busy.value)return;const reference=window.prompt('请输入实际退款凭据号（最多 120 字）');if(reference?.trim()){if(reference.trim().length>120){pageError.value='退款凭据号不能超过 120 字';return}await act(()=>api.completeRefund(id,true,'商家已核对退款凭据',reference.trim()),'实际退款凭据已登记')} }
function canReceiveReturn(refund:Row) {
  // Orders are limited to the latest 100; older refund records must remain actionable.
  const order=rows.value.find(item=>item.id===refund.order_id)
  return ['REQUESTED','PROCESSING'].includes(refund.status)&&['SHIPPED','FULFILLED'].includes(refund.fulfillment_status)&&(!order||order.delivery_mode==='EXPRESS')
}
async function receiveReturn(id:string,restock:boolean) { if(!isOwner.value||busy.value||!window.confirm(restock?'确认已收到整单退货，且商品可重新销售？整单商品将回库。':'确认已收到退货，但不将商品回库？适用于破损或部分退货。'))return;await act(()=>api.returnOrder(id,restock),restock?'退货已收件并回库':'退货已收件，未增加库存') }
async function uploadKnowledge() {
  if (!importFile.value || !newKnowledge.title) { pageError.value = '请先填写标题并选择文件'; return }
  try{const result=await api.uploadImport(importFile.value!,newKnowledge.title,newKnowledge.productId,newKnowledge.visibility);await loadPage();success.value=(result.importStatus==='EXTRACTED'?'已提取候选，等待人工审核':'已保存，需人工录入')+'。'+(result.warnings||[]).join('；')}catch(e){fail(e)}
}
const money = (fen: unknown) => `¥${(Number(fen || 0) / 100).toFixed(2)}`
const date = (value: unknown) => value ? new Date(String(value)).toLocaleString('zh-CN', { month: 'numeric', day: 'numeric', hour: '2-digit', minute: '2-digit' }) : '—'
const statusText = (value: unknown) => ({ DRAFT:'草稿',APPROVED:'已审核',ACTIVE:'进行中',ENDED:'已结束',RUNNING:'实验中',STOPPED:'已停止',PUBLISHED:'已发布',COMPLETED:'已完成',WAITLISTED:'候补中',WITHDRAWN:'已撤回',REVIEWING:'待审核',READY:'待发货',SHIPPED:'待收货',PENDING:'待处理',REQUESTED:'待审核',PROCESSING:'退款中',SUCCEEDED:'已退款',FAILED:'失败',REFUNDING:'退款中',REFUNDED:'已退款',EXTERNAL_CONFIRMED:'模拟支付成功',PAID:'已支付',FULFILLED:'已交付',CONFIRMED:'待到店',CHECKED_IN:'已到店',CANCELLED:'已取消',OPEN:'待处理',IN_PROGRESS:'处理中',RESOLVED:'已解决',CLOSED:'已关闭' }[String(value)] || String(value || '—'))
const funnelWidth = (key: string) => { const values = ['consultations','bookings','checkins','paid_orders'].map(k => Number(overviewFunnel.value[k] || 0)); const max = Math.max(...values, 1); return `${Math.max(Number(overviewFunnel.value[key] || 0) / max * 100, Number(overviewFunnel.value[key] || 0) ? 8 : 0)}%` }
async function createInvite() {
  pageError.value=''; success.value=''
  try { const result=await api.inviteStaff(); success.value=`邀请已创建，口令：${result.invitationCode}`; await loadPage(); success.value=`邀请已创建，口令：${result.invitationCode}` } catch(e) { fail(e) }
}
async function addExperiment() {
  const variants = newExperiment.variants.split(',').map(x => x.trim()).filter(Boolean)
  await act(() => api.createExperiment({ name:newExperiment.name,hypothesis:newExperiment.hypothesis,variants,primaryMetric:newExperiment.primaryMetric }), '实验草稿已建立；启动后才会分流')
}
async function addTastingEvent() {
  if (!newTastingEvent.startsAt || !newTastingEvent.endsAt) { pageError.value = '请选择活动开始与结束时间'; return }
  await act(() => api.createTastingEvent({ ...newTastingEvent, startsAt:new Date(newTastingEvent.startsAt).toISOString(), endsAt:new Date(newTastingEvent.endsAt).toISOString() }), '品鉴活动草稿已建立')
}
async function openTastingEvent(id: string) {
  pageError.value=''; selectedTastingEvent.value=id
  try { tastingRegistrations.value=await api.getTastingRegistrations(id) } catch(e) { fail(e) }
}
async function loadExperimentResult(id: string) {
  pageError.value=''
  try { experimentResults.value={...experimentResults.value,[id]:await api.getExperimentResults(id)} } catch(e) { fail(e) }
}

const metrics = computed(() => [
  { label: '已发布商品', value: dashboard.value?.values.published_products ?? '—', unit: '款', tone: 'jade', hint: '当前发布状态' },
  { label: '低库存提醒', value: dashboard.value?.values.low_stock_skus ?? '—', unit: '项', tone: 'amber', hint: '可售库存 ≤ 3' },
  { label: '待到店预约', value: dashboard.value?.values.upcoming_bookings ?? '—', unit: '单', tone: 'blue', hint: '当前门店' },
  { label: '待处理工单', value: dashboard.value?.values.open_tickets ?? '—', unit: '件', tone: 'rose', hint: '含处理中' }
])

const workItems = computed(() => {
  const values = dashboard.value?.values
  if (!values) return []
  return [
    values.low_stock_skus > 0 && { icon: '库', tone: 'gold', title: `${values.low_stock_skus} 个 SKU 库存偏低`, detail: '基于当前门店可售库存 ≤ 3 的固定口径', state: '待补货' },
    values.upcoming_bookings > 0 && { icon: '约', tone: 'green', title: `${values.upcoming_bookings} 笔预约待到店`, detail: '来自当前门店已确认预约台账', state: '待接待' },
    values.open_tickets > 0 && { icon: '问', tone: 'blue', title: `${values.open_tickets} 个服务工单待处理`, detail: '包含 OPEN 与 IN_PROGRESS 状态', state: '待回复' }
  ].filter(Boolean) as Array<{ icon: string; tone: string; title: string; detail: string; state: string }>
})
</script>

<template>
  <div class="shell">
    <aside class="sidebar">
      <div class="brand"><div class="brand-mark">茶</div><div><strong>云茶社</strong><span>商家工作台</span></div></div>
      <div class="store-card"><small>当前门店</small><b>{{storeInfo.name || '正在加载门店'}}</b><span><i></i> {{identity.demoMode?'本地演示':'已认证门店'}}</span></div>
      <nav aria-label="工作台导航"><button v-for="item in nav.filter(x=>isOwner || x[0]!=='settings')" :key="item[0]" :aria-current="active === item[0] ? 'page' : undefined" :class="{ active: active === item[0] }" @click="active = item[0]"><em aria-hidden="true">{{ item[2] }}</em>{{ item[1] }}<span>›</span></button></nav>
      <div class="account"><div class="avatar">茶</div><div><b>{{isOwner?'门店店主':'门店店员'}}</b><small>{{identity.demoMode?'演示账号':'微信认证账号'}}</small></div></div>
    </aside>

    <main>
      <header><div><span class="eyebrow">CLOUDTEA / MERCHANT</span><h1>{{ title }}</h1><p class="header-caption">照顾每一份茶，也照顾每一位来客。</p></div><div class="header-actions"><button class="ghost" @click="showHelp = !showHelp" :aria-expanded="showHelp">使用说明</button><button class="primary" @click="active==='overview'?refresh():loadPage()" :disabled="loading || pageLoading">{{ loading ? '同步中…' : '↻ 刷新数据' }}</button></div></header>
      <section v-if="showHelp" class="help-panel" aria-label="使用说明"><b>参赛演示</b><p>快递订单使用模拟支付与物流，不产生真实钱款流转。真实 AI 服务需在管理员端配置。</p><button class="ghost" @click="showHelp = false">收起说明</button></section>
      <div class="module-subnav"><button v-for="item in subnav" :key="item[0]" class="ghost" :aria-current="active === item[0] ? 'page' : undefined" @click="active=item[0]">{{item[1]}}</button></div>

      <template v-if="active === 'overview'">
        <section class="hero">
          <div><span class="pill">一店好茶 · 一份用心</span><h2>让好茶被看见，<br><i>让每次相遇有回响。</i></h2><p>从选茶到到店，把门店里的每一份服务放在心上。</p><div class="hero-actions"><a class="light" href="#work-queue">查看门店待办 <span aria-hidden="true">↗</span></a><span class="hero-note">今日经营，一目了然</span></div></div>
          <div class="hero-orbit"><div class="orbit one"></div><div class="orbit two"></div><div class="tea-seal"><b>{{ dashboard?.values.published_products ?? '—' }}</b><span>已发布商品</span></div><span class="float-note note-a">关注门店库存</span><span class="float-note note-b">用心接待每一客</span></div>
        </section>

        <div v-if="error" class="notice error" role="alert">{{ error }}。{{ dashboard ? '当前保留上次同步结果，请稍后刷新。' : '请稍后重试，暂无法展示门店数据。' }}</div>
        <div class="section-heading"><h2>门店概况</h2><span>{{ loading ? '正在同步门店数据' : `最近同步 ${updatedAt}` }}</span></div>
        <section class="metric-grid">
          <article v-for="metric in metrics" :key="metric.label" class="metric" :class="metric.tone"><div class="metric-top"><span>{{ metric.label }}</span><em>↗</em></div><div class="metric-value"><b>{{ loading ? '···' : metric.value }}</b><small>{{ metric.unit }}</small></div><p>{{ metric.hint }}</p></article>
        </section>

        <section class="split">
          <article id="work-queue" class="panel tasks"><div class="panel-head"><div><small>WORK QUEUE</small><h3>门店待办</h3></div><span class="status-dot">{{ loading ? '同步中' : `${workItems.length} 类提醒` }}</span></div>
            <div v-for="item in workItems" :key="item.title" class="task"><span class="task-icon" :class="item.tone">{{ item.icon }}</span><div><b>{{ item.title }}</b><p>{{ item.detail }}</p></div><strong class="normal">{{ item.state }}</strong></div>
            <div v-if="loading" class="loading-lines" aria-label="正在加载"><i></i><i></i><i></i></div>
            <p v-else-if="error && !dashboard" class="caveat">暂时无法读取待办，刷新后再看看。</p>
            <p v-else-if="workItems.length === 0" class="caveat">暂时没有待处理事项，享受一杯茶的时间。</p>
          </article>
          <article class="panel funnel"><div class="panel-head"><div><small>SERVICE FUNNEL</small><h3>近 7 日服务漏斗</h3></div><span class="status-dot">固定口径</span></div>
            <div class="funnel-row"><span>有效咨询</span><div><i :style="{width:funnelWidth('consultations')}"></i></div><b>{{ overviewFunnel.consultations ?? 0 }}</b></div>
            <div class="funnel-row"><span>提交预约</span><div><i :style="{width:funnelWidth('bookings')}"></i></div><b>{{ overviewFunnel.bookings ?? 0 }}</b></div>
            <div class="funnel-row"><span>实际到店</span><div><i :style="{width:funnelWidth('checkins')}"></i></div><b>{{ overviewFunnel.checkins ?? 0 }}</b></div>
            <div class="funnel-row"><span>已付款订单（含演示）</span><div><i :style="{width:funnelWidth('paid_orders')}"></i></div><b>{{ overviewFunnel.paid_orders ?? 0 }}</b></div>
            <p class="caveat">订单数包含演示支付及后续退款订单；各阶段独立计数，不代表同一批顾客的转化率。</p>
          </article>
        </section>
      </template>

      <template v-else>
        <div v-if="pageError" class="notice error" role="alert">{{ pageError }}</div>
        <div v-if="success" class="notice success" role="status">{{ success }}</div>
        <div v-if="busy" class="notice info" role="status">正在保存，请稍候…</div><div v-if="pageLoading" class="page-loader"><i></i><i></i><i></i><span>正在读取门店台账…</span></div>

        <WorkflowWorkspace v-else-if="active === 'workflows'" :is-owner="isOwner"/>
        <ContestMarketing v-else-if="active === 'marketing'" :is-owner="isOwner" />
        <section v-else-if="active === 'members'" class="panel ledger-panel full-panel"><h3>本门店用户会员</h3><p>按当前门店已有订单关联会员，积分归属当前商家。</p><div v-if="!rows.length" class="soft-empty">暂无会员订单。</div><div v-for="item in rows" :key="item.id" class="record-card horizontal"><div class="record-main"><h4>{{item.display_name}}</h4><p>{{item.level}} · {{item.points_balance}} 积分 · {{item.store_orders}} 笔订单</p></div></div></section>
        <InventoryWorkspace v-else-if="active === 'inventory'" :is-owner="isOwner"/>
        <section v-else-if="active === 'catalog'" class="workspace-grid">
          <section class="panel"><h3>商品类型</h3><p>新建商品默认为茶品，店主可设置茶具或固定礼盒。</p><div v-for="item in catalogProducts" :key="item.product_id" class="mini-row"><span>{{item.product_name}} · {{item.product_type}}</span><select v-if="isOwner" :aria-label="item.product_name+'商品类型'" :disabled="busy" :value="item.product_type" @change="changeProductType(item,$event)"><option value="TEA">茶品</option><option value="TEAWARE">茶具</option><option value="GIFT">礼盒</option></select></div></section>
          <article class="panel editor-panel"><div class="panel-head"><div><small>NEW PRODUCT</small><h3>录入商品草稿</h3></div></div>
            <form class="form-grid" @submit.prevent="addProduct"><label>商品名称<input v-model.trim="newProduct.name" required maxlength="160"></label><label>茶类<select v-model="newProduct.teaType"><option>红茶</option><option>绿茶</option><option>乌龙茶</option><option>白茶</option><option>黑茶</option></select></label><label class="wide">销售规格名称<input v-model.trim="newProduct.skuName" required maxlength="180" placeholder="例：蜜香红茶 100g"></label><label>净含量（克）<input v-model.number="newProduct.netContentGrams" type="number" min="0.01" step="0.01" required></label><label>售价（元）<input v-model.number="newProduct.priceYuan" type="number" min="0" step="0.01" required></label><label>初始库存（件）<input v-model.number="newProduct.initialStock" type="number" min="0" required></label><label class="wide">风味标签（英文逗号分隔）<input v-model.trim="newProduct.flavorTags"></label><label class="wide">包装产地声明<input v-model.trim="newProduct.originClaim" placeholder="按包装原文填写，不表示平台核验"></label><label class="wide">商品说明<textarea v-model.trim="newProduct.description" rows="3"></textarea></label><button class="primary wide" type="submit">保存商品草稿</button></form><div class="subsection"><div class="panel-head"><div><small>BATCH TRACE</small><h3>登记包装批次</h3></div></div><form class="form-grid" @submit.prevent="addBatch"><label class="wide">关联商品<select v-model="newBatch.productId" required><option value="" disabled>选择商品</option><option v-for="item in catalogProducts" :key="item.product_id" :value="item.product_id">{{ item.product_name }}</option></select></label><label>批次号<input v-model.trim="newBatch.batchCode" required maxlength="80"></label><label>产地声明<input v-model.trim="newBatch.originClaim"></label><label>生产日期<input v-model="newBatch.producedOn" type="date"></label><label>到期日期<input v-model="newBatch.expiresOn" type="date"></label><button class="ghost wide" type="submit">保存批次并启用追溯</button></form></div>
          </article>
          <article class="panel ledger-panel"><div class="panel-head"><div><small>CATALOG LEDGER</small><h3>商品与实时库存</h3></div><span class="status-dot">{{ rows.length }} 个规格</span></div>
            <div v-if="!rows.length" class="soft-empty">还没有商品，请先建立第一份草稿。</div>
            <div v-for="item in rows" :key="item.sku_id" class="record-card"><div class="record-main"><span class="record-kicker">{{ item.tea_type }} · {{ item.sku_name }}</span><h4>{{ item.product_name }}</h4><p>{{ item.description || item.origin_claim || '尚未填写商品说明' }}</p><div class="meta"><b>{{ money(item.price_fen) }}</b><span>库存 {{ item.on_hand ?? 0 }}</span><span>可售 {{ item.available ?? 0 }}</span><span class="state">{{ statusText(item.product_status) }}</span></div></div><div class="record-actions"><button v-if="isOwner && item.product_status !== 'PUBLISHED'" :disabled="busy" class="small primary" @click="act(() => api.publishProduct(item.product_id), '商品已发布')">审核并发布</button><button v-if="isOwner && item.product_status === 'PUBLISHED'" :disabled="busy" class="small ghost" @click="withdrawProduct(item)">下架商品</button><button :disabled="busy || item.stock_revision == null" class="small ghost" @click="act(() => api.adjustStock(item.sku_id,{ delta: 1, reason:'MANUAL_REPLENISH', revision:item.stock_revision }), '库存已增加 1 件')">+1 库存</button><button class="small ghost" :disabled="busy || item.stock_revision == null || item.available <= 0" @click="act(() => api.adjustStock(item.sku_id,{ delta: -1, reason:'MANUAL_CORRECTION', revision:item.stock_revision }), '库存已减少 1 件')">-1 库存</button></div></div>
          </article>
        </section>

        <section v-else-if="active === 'knowledge'" class="workspace-grid">
          <article class="panel editor-panel"><div class="panel-head"><div><small>KNOWLEDGE INTAKE</small><h3>新建审核资料</h3></div></div><form class="form-grid" @submit.prevent="addKnowledge"><label class="wide">资料标题<input v-model.trim="newKnowledge.title" required maxlength="200"></label><label>可见范围<select v-model="newKnowledge.visibility"><option value="CUSTOMER_PUBLIC">顾客可见</option><option value="STAFF_ONLY">仅店员</option></select></label><label>关联商品<select v-model="newKnowledge.productId"><option value="">通用门店说明</option><option v-for="product in knowledgeProducts" :key="product.product_id" :value="product.product_id">{{product.product_name}}</option></select></label><label class="wide upload-box">导入文件（TXT / PDF / DOCX / XLSX / 图片）<input type="file" accept=".txt,.pdf,.docx,.xlsx,.png,.jpg,.jpeg" @change="importFile = ($event.target as HTMLInputElement).files?.[0] || null"><span>图片在未配置 OCR 时会安全保存并提示人工录入。</span></label><button class="ghost wide" type="button" @click="uploadKnowledge">上传解析并进入审核</button><label class="wide">或直接粘贴来源正文<textarea v-model.trim="newKnowledge.content" rows="8" placeholder="粘贴供应商说明或已获授权的商品资料。发布前必须人工核对。"></textarea></label><label>来源建议水温（℃）<input v-model="brewFacts.temperature" type="number" min="1" max="100" placeholder="无依据可留空"></label><label>来源建议投茶（克）<input v-model="brewFacts.grams" type="number" step="0.1" min="0.1" placeholder="无依据可留空"></label><label>来源建议水量（毫升）<input v-model="brewFacts.water" type="number" min="20" placeholder="无依据可留空"></label><label>来源建议首泡（秒）<input v-model="brewFacts.seconds" type="number" min="1" placeholder="无依据可留空"></label><button class="primary wide" type="submit" :disabled="!newKnowledge.content">保存正文并提交审核</button></form><details class="source-preview" v-if="imports.length"><summary>文件导入记录（{{imports.length}}）</summary><div class="mini-row" v-for="job in imports" :key="job.id"><span>{{job.title}}<small>{{job.error_code?' · 需人工处理':' · 已提取候选'}}</small><pre>{{job.warnings}}</pre></span></div></details></article>
          <article class="panel ledger-panel"><div class="panel-head"><div><small>REVIEW & PUBLISH</small><h3>资料版本</h3></div><span class="status-dot">原子发布</span></div><div v-if="!rows.length" class="soft-empty">还没有待审核资料。</div><div v-for="item in rows" :key="item.id" class="record-card"><div class="record-main"><span class="record-kicker">版本 {{ item.version_no || '—' }} · {{ item.visibility === 'STAFF_ONLY' ? '仅店员' : '顾客可见' }}</span><h4>{{ item.title }}</h4><p>片段 {{ item.chunk_count || 0 }} · {{ item.status === 'READY' ? '已审核待发布' : statusText(item.status) }}</p><details class="source-preview"><summary>核对来源正文与字段</summary><pre>{{item.source_text}}</pre></details></div><div class="record-actions"><button v-if="item.status === 'REVIEWING'" class="small primary" @click="act(() => api.approveKnowledge(item.id,item.version_id),'资料已审核并完成索引')">审核通过并索引</button><button v-if="item.status === 'READY' && isOwner" class="small primary" @click="act(() => api.publishKnowledge(item.id,item.version_id),'资料已原子发布')">发布此版本</button><button v-if="item.active_version_id && isOwner" class="small ghost" @click="act(() => api.withdrawKnowledge(item.id),'资料已撤回，顾客引用立即失效')">撤回</button></div></div></article>
        </section>

        <div v-else-if="active === 'orders'" class="stack">
          <section class="panel ledger-panel">
            <div class="panel-head"><div><small>ORDER & STOCK</small><h3>订单履约台账</h3></div><span class="status-dot">外部收银需人工登记</span></div>
            <div class="notice info">当前未接通微信支付。这里只登记商户收银凭据，不发起扣款；DEMO 为模拟支付，不计入非演示收款金额。</div>
            <div v-if="!rows.length" class="soft-empty">暂无订单。</div>
            <div v-for="item in rows" :key="item.id" class="record-card horizontal">
              <div class="record-main">
                <span class="record-kicker">{{ item.order_no }} · {{ date(item.created_at) }}</span><h4>{{ money(item.total_fen) }}</h4>
                <p>{{ item.payment_status === 'EXTERNAL_CONFIRMED' ? (item.payment_mode === 'DEMO' ? '模拟支付成功' : '外部收款已登记') : statusText(item.payment_status) }} / {{ statusText(item.fulfillment_status) }} · {{ item.payment_mode }}</p>
                <OrderDetails :order="item" />
              </div>
              <div class="record-actions">
                <button v-if="item.payment_status === 'PENDING' && item.payment_mode === 'EXTERNAL_CASHIER' && item.delivery_mode === 'PICKUP'" :disabled="busy" class="small primary" @click="confirmPayment(item.id)">登记已收款</button>
                <button v-if="['EXTERNAL_CONFIRMED','PAID'].includes(item.payment_status) && item.fulfillment_status === 'READY' && item.delivery_mode === 'EXPRESS'" :disabled="busy" class="small primary" @click="shipOrder(item.id)">录入快递发货</button>
                <button v-if="['EXTERNAL_CONFIRMED','PAID'].includes(item.payment_status) && item.delivery_mode === 'PICKUP' && ['PENDING','READY'].includes(item.fulfillment_status)" :disabled="busy" class="small primary" @click="act(() => api.fulfillOrder(item.id),'到店订单已交付')">确认到店交付</button>
              </div>
            </div>
          </section>
          <section class="panel ledger-panel">
            <div class="panel-head"><div><small>AFTER SALES</small><h3>退款审核</h3></div><span class="status-dot">退款与退货入库分离</span></div>
            <div v-if="!refunds.length" class="soft-empty compact">暂无退款申请。</div>
            <div v-for="item in refunds" :key="item.id" class="record-card horizontal">
              <div class="record-main"><span class="record-kicker">{{ item.order_no }} · {{ date(item.created_at) }}</span><h4>{{ money(item.amount_fen) }}</h4><p>{{ item.reason }} · {{ statusText(item.status) }}</p><p v-if="item.channel_reference">退款凭据：{{item.channel_reference}}</p></div>
              <div class="record-actions">
                <template v-if="isOwner && canReceiveReturn(item)">
                  <button :disabled="busy" class="small ghost" @click="receiveReturn(item.order_id,false)">退货收件（不回库）</button>
                  <button :disabled="busy" class="small ghost" @click="receiveReturn(item.order_id,true)">退货收件并回库</button>
                </template>
                <button v-if="isOwner && item.status === 'REQUESTED'" :disabled="busy" class="small primary" @click="act(() => api.approveRefund(item.id),'退款已进入处理；外部收银需确认实际退回')">审核通过</button>
                <button v-if="isOwner && item.status === 'PROCESSING' && item.payment_mode !== 'WECHAT'" :disabled="busy" class="small primary" @click="confirmRefund(item.id)">确认已退款</button>
                <button v-if="isOwner && item.status === 'PROCESSING' && item.payment_mode !== 'WECHAT'" :disabled="busy" class="small ghost" @click="act(() => api.completeRefund(item.id,false,'渠道退款失败，恢复订单支付状态'),'已记录退款失败并恢复订单状态')">登记失败</button>
              </div>
            </div>
          </section>
        </div>

        <div v-else-if="active === 'service'" class="stack"><section class="panel"><h3>开放日常试饮时段</h3><form class="form-grid" @submit.prevent="addSlot"><label>开始时间<input type="datetime-local" v-model="slotForm.startsAt" required></label><label>结束时间<input type="datetime-local" v-model="slotForm.endsAt" required></label><label>可接待人数<input type="number" v-model.number="slotForm.capacity" min="1" max="100" required></label><button class="primary" type="submit">开放预约</button></form><div class="mini-row" v-for="slot in slots" :key="slot.id"><span>{{date(slot.starts_at)}} — {{date(slot.ends_at)}}</span><b>余 {{slot.remaining}} / {{slot.capacity}} 位</b></div></section>
          <section class="workspace-grid">
            <article class="panel editor-panel"><div class="panel-head"><div><small>THEMED TASTING</small><h3>发起主题品鉴会</h3></div><span class="status-dot">P1 候补机制</span></div><form class="form-grid" @submit.prevent="addTastingEvent"><label class="wide">活动主题<input v-model.trim="newTastingEvent.title" required maxlength="120" placeholder="例如：秋日岩茶香气对照"></label><label class="wide">活动说明<textarea v-model.trim="newTastingEvent.description" required rows="4" maxlength="2000" placeholder="说明品鉴内容、适合人群和现场安排"></textarea></label><label>开始时间<input v-model="newTastingEvent.startsAt" type="datetime-local" required></label><label>结束时间<input v-model="newTastingEvent.endsAt" type="datetime-local" required></label><label>活动容量<input v-model.number="newTastingEvent.capacity" type="number" min="1" max="200" required></label><label class="check-label"><input v-model="newTastingEvent.waitlistEnabled" type="checkbox"> 满员后开放候补</label><button class="primary wide" type="submit">保存活动草稿</button></form></article>
            <article class="panel ledger-panel"><div class="panel-head"><div><small>EVENT CAPACITY</small><h3>活动名额与到场</h3></div><span class="status-dot">{{ tastingEvents.length }} 场</span></div><div v-if="!tastingEvents.length" class="soft-empty compact">尚未创建主题品鉴活动。</div><div v-for="item in tastingEvents" :key="item.id" class="record-card"><div class="record-main"><span class="record-kicker">{{ date(item.starts_at) }} · {{ statusText(item.status) }}</span><h4>{{ item.title }}</h4><p>{{ item.description }}</p><div class="meta"><b>{{ item.reserved }}/{{ item.capacity }} 人</b><span>候补 {{ item.waitlisted }}</span><span>到场 {{ item.checked_in_people }}</span></div></div><div class="record-actions"><button v-if="isOwner && item.status==='DRAFT'" :disabled="busy" class="small primary" @click="act(() => api.publishTastingEvent(item.id),'活动已审核发布')">审核发布</button><button v-if="item.status==='PUBLISHED'" class="small ghost" @click="openTastingEvent(item.id)">查看名单</button><button v-if="isOwner && ['DRAFT','PUBLISHED'].includes(item.status)" :disabled="busy" class="small ghost danger" @click="act(() => api.cancelTastingEvent(item.id),'活动与未到场报名已取消')">取消活动</button></div></div></article>
          </section>
          <section v-if="selectedTastingEvent" class="panel ledger-panel"><div class="panel-head"><div><small>ATTENDEE LIST</small><h3>品鉴会报名名单</h3></div><span class="status-dot">确认 / 候补分列</span></div><div v-if="!tastingRegistrations.length" class="soft-empty compact">暂无报名。</div><div v-for="item in tastingRegistrations" :key="item.id" class="record-card horizontal"><div class="record-main"><span class="record-kicker">{{ statusText(item.status) }} · {{ item.party_size }} 人<span v-if="item.waitlist_rank"> · 候补序号 {{ item.waitlist_rank }}</span></span><h4>{{ item.customer_name }}</h4><p>报名时间 {{ date(item.created_at) }}<span v-if="item.source_code"> · 来源 {{ item.source_code }}</span></p></div><div class="record-actions"><button v-if="item.status==='CONFIRMED'" class="small primary" @click="act(() => api.checkinTastingRegistration(item.id),'活动报名已核销')">确认到场</button></div></div></section>
          <section class="panel ledger-panel"><div class="panel-head"><div><small>IN-STORE SERVICE</small><h3>日常预约接待</h3></div><span class="status-dot">容量事务保护</span></div><div v-if="!rows.length" class="soft-empty compact">暂无预约。</div><div v-for="item in rows" :key="item.id" class="record-card horizontal"><div class="record-main"><span class="record-kicker">{{ date(item.starts_at) }} · {{ item.party_size }} 人</span><h4>{{ item.customer_name }}</h4><p>{{ statusText(item.status) }}</p></div><div class="record-actions"><button v-if="item.status === 'CONFIRMED'" class="small primary" @click="act(() => api.checkinBooking(item.id),'预约已核销')">确认到店</button></div></div></section>
        </div>

        <section v-else-if="active === 'customers'" class="panel ledger-panel full-panel"><div class="panel-head"><div><small>CUSTOMER CARE</small><h3>服务工单</h3></div><span class="status-dot">{{ rows.filter(x => ['OPEN','IN_PROGRESS'].includes(x.status)).length }} 待处理</span></div><div v-if="!rows.length" class="soft-empty">暂无服务工单。</div><div v-for="item in rows" :key="item.id" class="record-card horizontal"><div class="record-main"><span class="record-kicker">{{ item.customer_name }} · {{ date(item.created_at) }}</span><h4>{{ item.subject }}</h4><p>{{ item.description }}</p><p v-if="item.resolution_note">处理结果：{{item.resolution_note}}</p><span class="state">{{ statusText(item.status) }}</span></div><div class="record-actions"><button v-if="item.status === 'OPEN'" class="small ghost" @click="act(() => api.updateTicket(item.id,'IN_PROGRESS'),'工单已接手')">接手处理</button><button v-if="['OPEN','IN_PROGRESS'].includes(item.status)" class="small primary" @click="resolveTicket(item.id)">标记解决</button></div></div></section>

        <section v-else-if="active === 'insights'" class="insight-layout"><article class="panel"><div class="panel-head"><div><small>VERIFIED FUNNEL</small><h3>近 7 日服务漏斗</h3></div><span class="status-dot">{{ pageData.metricVersion }}</span></div><div class="insight-numbers"><div><b>{{ pageData.values?.consultations ?? 0 }}</b><span>有效咨询</span></div><div><b>{{ pageData.values?.bookings ?? 0 }}</b><span>提交预约</span></div><div><b>{{ pageData.values?.checkins ?? 0 }}</b><span>实际到店</span></div><div><b>{{ pageData.values?.paid_orders ?? 0 }}</b><span>已付款订单（含演示）</span></div></div><p class="caveat">非演示毛收款 {{ money(pageData.values?.verified_revenue_fen) }}；金额排除演示支付，尚未扣除退款。上方订单数包含演示支付及后续退款订单。</p></article><article class="panel"><div class="panel-head"><div><small>DEMO TRADE</small><h3>演示交易与售后</h3></div></div><div class="insight-numbers"><div><b>{{contestMetrics.demo_orders||0}}</b><span>模拟订单</span></div><div><b>{{contestMetrics.awaiting_shipment||0}}</b><span>待发货</span></div><div><b>{{contestMetrics.awaiting_receipt||0}}</b><span>待收货</span></div><div><b>{{contestMetrics.completed_refunds||0}}</b><span>已退款</span></div></div><p class="caveat">模拟订单金额 {{money(contestMetrics.demo_order_fen)}}；不代表真实收款。</p></article><article class="panel"><div class="panel-head"><div><small>PRODUCT & MEMBER</small><h3>商品与会员</h3></div></div><div class="insight-numbers"><div><b>{{extraRows.length}}</b><span>低库存 SKU</span></div><div><b>{{contestMetrics.customers||0}}</b><span>本店购买会员</span></div></div><div v-for="item in extraRows" :key="item.sku_id" class="mini-row"><span>{{ item.name }}</span><b>可售 {{ item.available }}</b></div></article><article class="panel"><div class="panel-head"><div><small>MARKETING & AI</small><h3>营销与 AI 使用</h3></div></div><div class="insight-numbers"><div><b>{{contestMetrics.coupon_campaigns||0}}</b><span>优惠券活动</span></div><div><b>{{contestMetrics.ai_runs||0}}</b><span>AI 运行</span></div></div></article></section>

        <AgentHandoffs v-else-if="active === 'agent-handoffs'" />
        <AccountAccess v-else-if="active === 'account'" />
        <section v-else-if="active === 'settings'" class="workspace-grid">
          <article class="panel editor-panel">
            <div class="panel-head"><div><small>STORE PROFILE</small><h3>门店设置</h3></div></div>
            <form class="form-grid" @submit.prevent="act(() => api.saveSettings(settingsForm),'门店设置已保存')"><label>门店名称<input v-model.trim="settingsForm.name" required></label><label>联系电话<input v-model.trim="settingsForm.phone"></label><label class="wide">门店地址<input v-model.trim="settingsForm.address" required></label><label class="wide">营业时间<input v-model.trim="settingsForm.businessHours" required></label><button class="primary wide" type="submit">保存门店信息</button></form>
            <div class="subsection"><div class="panel-head"><h3>员工与权限</h3><button class="small ghost" @click="createInvite">邀请店员</button></div><div v-for="item in rows" :key="item.id" class="mini-row"><span>{{ item.display_name }}</span><b>{{ item.role }}</b></div><div v-for="item in invitations.filter(x=>x.status==='PENDING')" :key="item.id" class="mini-row action-row"><span>待接受邀请 · {{ item.role }} · {{ date(item.expires_at) }}</span><span><button class="small ghost" @click="act(() => api.revokeInvitation(item.id),'邀请已撤销')">撤销</button></span></div></div>
          </article>
          <article class="panel editor-panel">
            <div class="panel-head"><div><small>CAMPAIGN & EXPERIMENT</small><h3>活动与小流量实验</h3></div></div>
            <form class="form-grid" @submit.prevent="act(() => api.createCampaign({ name:newCampaign.name,content:newCampaign.content }), '活动草稿已保存')"><label class="wide">活动名称<input v-model.trim="newCampaign.name" required></label><label class="wide">草稿内容<textarea v-model.trim="newCampaign.content" rows="4" required></textarea></label><button class="primary wide" type="submit">保存活动草稿</button></form>
            <div class="subsection"><div v-for="item in extraRows" :key="item.id" class="mini-row action-row"><span>{{ item.name }} · {{ statusText(item.status) }}</span><span><button v-if="item.status==='DRAFT'" class="small ghost" @click="act(() => api.approveCampaign(item.id),'活动文案已审核')">审核</button><button v-if="item.status==='APPROVED'" class="small primary" @click="act(() => api.activateCampaign(item.id),'活动已启用')">启用</button><button v-if="['APPROVED','ACTIVE'].includes(item.status)" class="small ghost" @click="act(() => api.endCampaign(item.id),'活动已结束')">结束</button></span></div></div>
            <div class="subsection"><div class="panel-head"><div><small>A/B EXPERIMENT</small><h3>建立可停止的实验</h3></div></div><form class="form-grid" @submit.prevent="addExperiment"><label>实验名称<input v-model.trim="newExperiment.name" required></label><label>版本（逗号分隔）<input v-model.trim="newExperiment.variants" required></label><label class="wide">假设<input v-model.trim="newExperiment.hypothesis" required></label><button class="ghost wide" type="submit">保存实验草稿</button></form>
              <div v-for="item in experiments" :key="item.id" class="experiment-row"><div class="mini-row action-row"><span>{{ item.name }} · {{ statusText(item.status) }}</span><span><button v-if="item.status==='DRAFT'" class="small primary" @click="act(() => api.startExperiment(item.id),'实验已开始稳定分流')">启动</button><button v-if="item.status==='RUNNING'" class="small ghost" @click="act(() => api.stopExperiment(item.id),'实验已停止')">停止</button><button class="small ghost" @click="loadExperimentResult(item.id)">结果</button></span></div><div v-if="experimentResults[item.id]" class="experiment-result"><span v-for="variant in experimentResults[item.id].variants" :key="variant.variant"><b>{{ variant.variant }}</b> · 曝光 {{ variant.exposed_users }} 人 · 转化 {{ variant.converted_users }} 人</span><small>仅展示描述性统计，不宣称统计显著性。</small></div></div>
            </div>
          </article>
        </section>
      </template>
      <footer>云茶社 · 为每一家用心经营的茶店 <span>{{identity.demoMode?'本地演示 / ':''}}数据以最近同步为准</span></footer>
    </main>
  </div>
</template>
