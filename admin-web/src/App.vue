<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import * as api from './api'
import type { Row, Section } from './api'

const authenticated = ref(false), demoAvailable = ref(false), demo = ref(false), loading = ref(false), busy = ref(false)
const error = ref(''), notice = ref(''), search = ref(''), active = ref<Section | 'overview'>('overview')
const summary = ref<api.Overview | null>(null), rows = ref<Row[]>([])
const contest = ref<Record<string,number>>({})
const publicDocs = ref<Row[]>([])
const publicDraft = reactive({title:'',content:''})
const services = reactive({ key:'VISION_AI',enabled:false,baseUrl:'',model:'',credentialEnv:'' })
const credentials = reactive({ username: '', password: '' })
const dialog = ref<{ kind: 'status' | 'credential'; row: Row; section: 'tenants' | 'stores' | 'users' } | null>(null)
const action = reactive({ reason: '', username: '', password: '' })
let requestId = 0
const nav: { id: Section | 'overview'; title: string; caption: string; icon: string }[] = [
  { id: 'users', title: '用户账号管理', caption: 'ACCOUNTS', icon: '01' },
  { id: 'knowledge', title: '茶品信息管理', caption: 'KNOWLEDGE', icon: '02' },
  { id: 'overview', title: '数据统计看板', caption: 'OVERVIEW', icon: '03' },
  { id: 'external-services', title: '系统接口资源管理', caption: 'SERVICES', icon: '04' },
  { id: 'complaints', title: '投诉与建议管理', caption: 'FEEDBACK', icon: '05' }
]
const current = computed(() => nav.find(n => n.id === active.value) || {title:active.value,caption:'DETAIL'})
const filtered = computed(() => rows.value.filter(r => Object.values(r).some(v => String(v ?? '').toLowerCase().includes(search.value.toLowerCase()))))
const columns = computed(() => ({
  tenants: [['name','商家名称'],['status','状态'],['store_count','门店数'],['published_products','在售商品']],
  stores: [['name','门店'],['tenant_name','所属商家'],['address','地址'],['staff_count','有效成员'],['status','状态']],
  users: [['display_name','用户'],['memberships','身份 / 门店'],['username','工作台登录名'],['status','状态']],
  knowledge: [['title','资料名称'],['tenant_name','资料归属'],['visibility','可见范围'],['version_no','最新版本'],['status','最新版本状态'],['chunk_count','分块数']],
  audit: [['created_at','操作时间'],['action','操作'],['resource_type','对象类型'],['resource_id','对象标识'],['detail','记录']]
  ,complaints: [['created_at','提交时间'],['customer_name','用户'],['store_name','门店'],['kind','类型'],['content','内容'],['status','状态'],['reply','回复']]
  ,'external-services': [['service_key','服务'],['enabled','启用'],['base_url','地址'],['model','模型'],['credential_env','凭据环境变量']]
}[active.value as Section] || []))
const metricLabels = [['tenants','商家租户','家'],['active_stores','运营门店','家'],['active_users','有效用户','人'],['reviewing_versions','待审核知识','版'],['recent_ai_runs','24h AI 运行','次'],['recent_ai_failures','24h AI 失败','次'],['open_tickets','未结工单','件']]
const labels: Record<string,string> = { ACTIVE:'启用',DISABLED:'停用',REVIEWING:'待审核',PUBLISHED:'已发布',READY:'可发布',DRAFT:'草稿',INVALID:'失效',CUSTOMER_PUBLIC:'顾客可见',STAFF_ONLY:'仅商家' }
const text = (value: string | number | null | undefined) => value == null ? '—' : labels[String(value)] || String(value)
function fail(e: unknown) { error.value = e instanceof Error ? e.message : '操作失败' }
async function load() {
  const id = ++requestId, page = active.value
  loading.value = true; error.value = ''; rows.value = []
  try {
    if (page === 'overview') { const [result,contestData] = await Promise.all([api.overview(),api.contestOverview()]); if(id === requestId){summary.value = result;contest.value=contestData} }
    else if(page === 'knowledge'){const [result,docs]=await Promise.all([api.list(page),api.publicKnowledge()]);if(id===requestId){rows.value=result;publicDocs.value=docs}}
    else { const result = await api.list(page); if(id === requestId) rows.value = result }
  } catch(e) { if(id === requestId) fail(e) } finally { if(id === requestId) loading.value = false }
}
function navigate(id: Section | 'overview') { active.value = id; search.value = ''; notice.value = ''; load() }
async function enter(isDemo = false) {
  busy.value = true; error.value = ''
  try {
    if(isDemo) api.useDemo(true)
    else await api.login(credentials.username, credentials.password)
    summary.value = await api.overview(); authenticated.value = true; demo.value = isDemo; credentials.password = ''
  } catch(e) { api.clearSession(); fail(e) } finally { busy.value = false }
}
async function leave() { try { await api.logout() } catch(e) { fail(e) } finally { authenticated.value = false; demo.value = false; summary.value = null; rows.value = []; active.value = 'overview' } }
function openAction(row: Row, kind: 'status' | 'credential') {
  if(!['tenants','stores','users'].includes(active.value)) return
  action.reason = ''; action.username = String(row.username || ''); action.password = ''
  dialog.value = { kind, row, section: active.value as 'tenants' | 'stores' | 'users' }; error.value = ''
}
async function submitAction() {
  if(!dialog.value || busy.value) return
  busy.value = true; error.value = ''
  try {
    const d = dialog.value
    if(d.kind === 'status') await api.changeStatus(d.section,String(d.row.id),d.row.status === 'ACTIVE' ? 'DISABLED' : 'ACTIVE',action.reason)
    else await api.setCredential(String(d.row.id),action.username,action.password)
    dialog.value = null; action.password = ''; notice.value = '操作已保存，管理审计中可查看记录。'; await load()
  } catch(e) { fail(e) } finally { busy.value = false }
}
async function saveService(){busy.value=true;error.value='';try{await api.saveService(services.key,{enabled:services.enabled,baseUrl:services.baseUrl,model:services.model,credentialEnv:services.credentialEnv});notice.value='服务配置已保存';await load()}catch(e){fail(e)}finally{busy.value=false}}
async function testService(key:string){busy.value=true;error.value='';try{const result=await api.testService(key);notice.value=`${key}：${result.status}（HTTP ${result.httpStatus}）。${result.note}`}catch(e){fail(e)}finally{busy.value=false}}
async function handleComplaint(row:Row,status:string){const reply=window.prompt('填写给用户的回复',String(row.reply||''));if(reply===null)return;busy.value=true;try{await api.updateComplaint(String(row.id),status,reply);await load();notice.value='处理状态已更新'}catch(e){fail(e)}finally{busy.value=false}}
async function createKnowledge(){busy.value=true;error.value='';try{await api.createPublicKnowledge(publicDraft.title,publicDraft.content);publicDraft.title='';publicDraft.content='';await load();notice.value='公共茶知识已提交审核'}catch(e){fail(e)}finally{busy.value=false}}
async function knowledgeAction(row:Row,action:'revise'|'approve'|'publish'|'withdraw'){busy.value=true;error.value='';try{const id=String(row.id),version=String(row.version_id);if(action==='revise'){const content=window.prompt('编辑公共茶知识正文',String(row.source_text||''));if(content===null)return;await api.revisePublicKnowledge(id,content)}else await api.publicKnowledgeAction(id,version,action);await load();notice.value='公共茶知识状态已更新'}catch(e){fail(e)}finally{busy.value=false}}
async function withdrawMerchant(row:Row){if(!window.confirm(`撤回商家资料“${row.title}”？撤回后茶顾问将不再检索此资料。`))return;busy.value=true;error.value='';try{await api.withdrawMerchantKnowledge(String(row.id));await load();notice.value='商家资料已撤回并记录审计'}catch(e){fail(e)}finally{busy.value=false}}
onMounted(async () => {
  try { demoAvailable.value = (await api.runtime()).demoMode; if(api.hasToken()) { summary.value = await api.overview(); authenticated.value = true } }
  catch(e) { api.clearSession(); fail(e) }
})
</script>

<template>
  <main v-if="!authenticated" class="login-layout">
    <section class="login-story"><div class="brand-mark">茶</div><p class="eyebrow">CLOUDTEA / ADMINISTRATION</p><h1>秩序清晰，<br>服务长青。</h1><p>知茶智坊平台管理系统</p><div class="login-foot">独立管理员身份 · 可追溯管理操作<br>商家经营请使用商家工作台</div></section>
    <section class="login-form"><p class="eyebrow">ADMIN ACCESS</p><h2>登录平台管理</h2><p class="muted">使用部署时配置的平台管理员账号。店主和店员账号不能进入此系统。</p>
      <form @submit.prevent="enter(false)"><label>管理员账号<input v-model.trim="credentials.username" autocomplete="username" required pattern="[a-zA-Z0-9_.-]{3,64}" placeholder="管理员登录名"></label><label>密码<input v-model="credentials.password" type="password" autocomplete="current-password" required maxlength="72"></label><p v-if="error" class="error" role="alert">{{ error }}</p><button class="primary" :disabled="busy">{{ busy ? '验证身份中…' : '安全登录 →' }}</button></form>
      <button v-if="demoAvailable" class="demo-button" :disabled="busy" @click="enter(true)">进入本地演示（管理员）</button><p v-if="demoAvailable" class="muted small">当前环境开启了开发身份。部署上线前必须关闭。</p>
    </section>
  </main>
  <div v-else class="admin-shell">
    <aside class="sidebar"><div class="brand"><span class="brand-mark">茶</span><div><strong>知茶智坊</strong><small>平台管理 · ADMIN</small></div></div><nav aria-label="平台管理导航"><button v-for="item in nav" :key="item.id" :class="{ selected: active === item.id }" :aria-current="active === item.id ? 'page' : undefined" @click="navigate(item.id)"><span>{{ item.icon }}</span>{{ item.title }}</button></nav><div class="scope-note"><span class="scope-dot"></span>平台级管理权限<p>独立于顾客和商家身份<br>所有修改记录审计</p></div><button class="logout" @click="leave">退出登录 ↗</button></aside>
    <main class="workspace"><header class="topbar"><span>知茶智坊 / {{ current.title }}</span><span class="environment">{{ demo ? '本地演示环境' : '管理员会话' }}</span></header>
      <div class="page-title"><div><p class="eyebrow">{{ current.caption }}</p><h1>{{ current.title }}</h1></div><button class="secondary" :disabled="loading" @click="load">{{ loading ? '同步中…' : '刷新数据 ↻' }}</button></div>
      <p v-if="error && !dialog" role="alert" class="error">{{ error }}</p><p v-if="notice" role="status" class="notice">{{ notice }}</p>
      <div class="subnav"><button @click="navigate('users')">用户</button><button @click="navigate('tenants')">商家</button><button @click="navigate('stores')">门店</button><button @click="navigate('knowledge')">茶品知识</button><button @click="navigate('audit')">管理审计</button></div>
      <template v-if="active === 'overview'"><p class="muted">{{ summary?.definition }}。演示交易另列，不代表真实收款。</p><div class="metrics"><article v-for="([key,label,unit],index) in metricLabels" :key="key" class="metric"><span class="metric-index">0{{ index+1 }}</span><p>{{ label }}</p><strong>{{ loading ? '…' : summary?.metrics[key] ?? '—' }}<small>{{ unit }}</small></strong></article></div><section class="overview-note"><h2>参赛演示数据</h2><p>模拟订单 {{contest.demo_orders||0}} 笔 · 模拟订单金额 ¥{{((contest.demo_order_fen||0)/100).toFixed(2)}} · 已完成模拟退款 {{contest.demo_refunds||0}} 笔</p><p>在售商品 {{contest.published_products||0}} 件 · AI 运行 {{contest.ai_runs||0}} 次 · 待处理投诉建议 {{contest.open_complaints||0}} 件</p></section></template>
      <section v-else-if="active === 'external-services'" class="data-panel"><div class="table-toolbar"><h2>外部服务配置</h2><span>凭据由后端环境变量提供，页面不显示密钥</span></div><div class="table-scroll"><table><thead><tr><th>服务</th><th>启用</th><th>模型</th><th>地址</th><th>凭据状态</th><th>调用数</th><th>操作</th></tr></thead><tbody><tr v-for="row in rows" :key="String(row.service_key)"><td>{{row.service_key}}</td><td>{{row.enabled}}</td><td>{{row.model}}</td><td>{{row.base_url}}</td><td>{{row.credential_configured?'已配置':'未配置'}}</td><td>{{row.usage_calls}}</td><td><button :disabled="busy" @click="testService(String(row.service_key))">检查连通性</button></td></tr></tbody></table></div><form class="service-form" @submit.prevent="saveService"><label>服务<select v-model="services.key"><option>TEXT_AI</option><option>VISION_AI</option><option>ASR</option></select></label><label>启用<input v-model="services.enabled" type="checkbox"></label><label>HTTPS 服务地址<input v-model.trim="services.baseUrl" required></label><label>模型名<input v-model.trim="services.model" required></label><label>凭据环境变量<input v-model.trim="services.credentialEnv" placeholder="如 VISION_API_KEY"></label><button class="primary" :disabled="busy">保存配置</button></form></section>
      <section v-else class="data-panel"><template v-if="active==='knowledge'"><h2>平台公共茶知识</h2><p class="table-hint">管理员维护的平台资料可被茶顾问检索；商家资料仍按归属隔离。</p><form class="service-form" @submit.prevent="createKnowledge"><label>资料名称<input v-model.trim="publicDraft.title" required maxlength="200"></label><label>正文<textarea v-model.trim="publicDraft.content" required maxlength="20000" rows="4"></textarea></label><button class="primary" :disabled="busy">提交公共资料</button></form><div class="table-scroll"><table><thead><tr><th>名称</th><th>版本</th><th>状态</th><th>操作</th></tr></thead><tbody><tr v-for="row in publicDocs" :key="String(row.id)"><td>{{row.title}}</td><td>{{row.version_no}}</td><td>{{row.status}}</td><td class="row-actions"><button @click="knowledgeAction(row,'revise')">修订</button><button v-if="row.status==='REVIEWING'" @click="knowledgeAction(row,'approve')">审核</button><button v-if="row.status==='READY'" @click="knowledgeAction(row,'publish')">发布</button><button v-if="row.active_version_id" @click="knowledgeAction(row,'withdraw')">撤回</button></td></tr></tbody></table></div><h2>商家茶知识治理</h2></template><div class="table-toolbar"><p>{{ filtered.length }} 条记录</p><label class="search-label"><span class="sr-only">筛选当前列表</span><input v-model="search" type="search" placeholder="筛选当前列表…"></label></div><div class="table-scroll"><table><thead><tr><th v-for="col in columns" :key="col[0]">{{ col[1] }}</th><th v-if="['tenants','stores','users','complaints','knowledge'].includes(active)">管理操作</th></tr></thead><tbody><tr v-for="row in filtered" :key="String(row.id)"><td v-for="col in columns" :key="col[0]"><span v-if="col[0] === 'status'" :class="['badge', row.status === 'ACTIVE' || row.status === 'PUBLISHED' ? 'positive' : 'neutral']">{{ text(row[col[0]]) }}</span><span v-else-if="col[0] === 'created_at'">{{ new Date(String(row[col[0]])).toLocaleString('zh-CN') }}</span><span v-else :class="{ mono: ['resource_id','detail'].includes(col[0]) }">{{ text(row[col[0]]) }}</span></td><td v-if="['tenants','stores','users','complaints','knowledge'].includes(active)" class="row-actions"><template v-if="active==='complaints'"><button @click="handleComplaint(row,'HANDLING')">受理</button><button @click="handleComplaint(row,'CLOSED')">回复并关闭</button></template><template v-else-if="active==='knowledge'"><button v-if="row.active_version_id&&row.tenant_name!=='平台公共资料'" @click="withdrawMerchant(row)">治理撤回</button></template><template v-else><button @click="openAction(row,'status')">{{ row.status === 'ACTIVE' ? '停用' : '启用' }}</button><button v-if="active === 'users' && row.memberships !== '顾客'" @click="openAction(row,'credential')">配置商家登录</button></template></td></tr><tr v-if="loading || !filtered.length"><td :colspan="columns.length+1" class="empty">{{ loading ? '正在查询数据库…' : '没有符合条件的记录' }}</td></tr></tbody></table></div></section>
    </main>
    <div v-if="dialog" class="modal-backdrop" @keydown.esc="!busy && (dialog = null)"><section class="modal" role="dialog" aria-modal="true" aria-labelledby="action-title"><p class="eyebrow">CONFIRM ADMINISTRATION ACTION</p><h2 id="action-title">{{ dialog.kind === 'status' ? (dialog.row.status === 'ACTIVE' ? '停用记录' : '启用记录') : '配置商家登录账号' }}</h2><p>{{ dialog.row.name || dialog.row.display_name }}</p><form @submit.prevent="submitAction"><template v-if="dialog.kind === 'status'"><p class="muted">停用后相关账号会话将失效，重新启用不会恢复旧会话。该操作不会删除业务数据。</p><label>操作原因<textarea v-model.trim="action.reason" required minlength="5" maxlength="300" rows="3" placeholder="至少 5 个字，写明管理依据"></textarea></label></template><template v-else><p class="muted">仅配置已有商家成员的登录凭据，不授予新角色。保存后旧的商家 Web 会话将失效。</p><label>登录名<input v-model.trim="action.username" required pattern="[a-zA-Z0-9_.-]{3,64}" autocomplete="off"></label><label>新密码<input v-model="action.password" type="password" required minlength="12" maxlength="72" autocomplete="new-password"></label><p class="small muted">至少 12 个字符，UTF-8 长度不超过 72 字节。请通过可信渠道交给账号本人。</p></template><p v-if="error" class="error" role="alert">{{ error }}</p><div class="modal-actions"><button type="button" class="secondary" :disabled="busy" @click="dialog = null; action.password = ''">取消</button><button class="primary" :disabled="busy">{{ busy ? '保存中…' : '确认并记录审计' }}</button></div></form></section></div>
  </div>
</template>
<style>
.subnav{display:flex;flex-wrap:wrap;gap:8px;margin:0 0 20px}
.subnav button{border:1px solid #dbe4d7;background:#f7faf5;color:#355d40;border-radius:6px;padding:8px 12px;cursor:pointer}
.service-form{display:grid;grid-template-columns:repeat(auto-fit,minmax(190px,1fr));gap:16px;padding:24px;border-top:1px solid #e6eadd;align-items:end}
.service-form label{display:flex;flex-direction:column;gap:7px;font-size:13px;color:#48634d}
.service-form input,.service-form select,.service-form textarea{font:inherit;padding:10px;border:1px solid #cdd9cc;border-radius:5px;background:#fff;max-width:100%}
.service-form textarea{min-height:92px}
.service-form input[type=checkbox]{width:20px;height:20px}
.data-panel>h2{font-size:19px;margin:24px}
</style>
