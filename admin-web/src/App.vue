<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import * as api from './api'
import type { Row, Section } from './api'

const authenticated = ref(false), demoAvailable = ref(false), demo = ref(false), loading = ref(false), busy = ref(false)
const error = ref(''), notice = ref(''), search = ref(''), active = ref<Section | 'overview'>('overview')
const summary = ref<api.Overview | null>(null), rows = ref<Row[]>([])
const credentials = reactive({ username: '', password: '' })
const dialog = ref<{ kind: 'status' | 'credential'; row: Row; section: 'tenants' | 'stores' | 'users' } | null>(null)
const action = reactive({ reason: '', username: '', password: '' })
let requestId = 0
const nav: { id: Section | 'overview'; title: string; caption: string; icon: string }[] = [
  { id: 'overview', title: '平台概览', caption: 'OVERVIEW', icon: '01' },
  { id: 'tenants', title: '商家租户', caption: 'TENANTS', icon: '02' },
  { id: 'stores', title: '门店管理', caption: 'STORES', icon: '03' },
  { id: 'users', title: '用户与账号', caption: 'ACCOUNTS', icon: '04' },
  { id: 'knowledge', title: '知识状态', caption: 'KNOWLEDGE', icon: '05' },
  { id: 'audit', title: '管理审计', caption: 'AUDIT', icon: '06' }
]
const current = computed(() => nav.find(n => n.id === active.value)!)
const filtered = computed(() => rows.value.filter(r => Object.values(r).some(v => String(v ?? '').toLowerCase().includes(search.value.toLowerCase()))))
const columns = computed(() => ({
  tenants: [['name','商家名称'],['status','状态'],['store_count','门店数'],['published_products','在售商品']],
  stores: [['name','门店'],['tenant_name','所属商家'],['address','地址'],['staff_count','有效成员'],['status','状态']],
  users: [['display_name','用户'],['memberships','身份 / 门店'],['username','工作台登录名'],['status','状态']],
  knowledge: [['title','资料名称'],['tenant_name','资料归属'],['visibility','可见范围'],['version_no','最新版本'],['status','最新版本状态'],['chunk_count','分块数']],
  audit: [['created_at','操作时间'],['action','操作'],['resource_type','对象类型'],['resource_id','对象标识'],['detail','记录']]
}[active.value as Section] || []))
const metricLabels = [['tenants','商家租户','家'],['active_stores','运营门店','家'],['active_users','有效用户','人'],['reviewing_versions','待审核知识','版'],['recent_ai_runs','24h AI 运行','次'],['recent_ai_failures','24h AI 失败','次'],['open_tickets','未结工单','件']]
const labels: Record<string,string> = { ACTIVE:'启用',DISABLED:'停用',REVIEWING:'待审核',PUBLISHED:'已发布',READY:'可发布',DRAFT:'草稿',INVALID:'失效',CUSTOMER_PUBLIC:'顾客可见',STAFF_ONLY:'仅商家' }
const text = (value: string | number | null | undefined) => value == null ? '—' : labels[String(value)] || String(value)
function fail(e: unknown) { error.value = e instanceof Error ? e.message : '操作失败' }
async function load() {
  const id = ++requestId, page = active.value
  loading.value = true; error.value = ''; rows.value = []
  try {
    if (page === 'overview') { const result = await api.overview(); if(id === requestId) summary.value = result }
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
onMounted(async () => {
  try { demoAvailable.value = (await api.runtime()).demoMode; if(api.hasToken()) { summary.value = await api.overview(); authenticated.value = true } }
  catch(e) { api.clearSession(); fail(e) }
})
</script>

<template>
  <main v-if="!authenticated" class="login-layout">
    <section class="login-story"><div class="brand-mark">茶</div><p class="eyebrow">CLOUDTEA / ADMINISTRATION</p><h1>秩序清晰，<br>服务长青。</h1><p>云茶社平台管理系统</p><div class="login-foot">独立管理员身份 · 可追溯管理操作<br>商家经营请使用商家工作台</div></section>
    <section class="login-form"><p class="eyebrow">ADMIN ACCESS</p><h2>登录平台管理</h2><p class="muted">使用部署时配置的平台管理员账号。店主和店员账号不能进入此系统。</p>
      <form @submit.prevent="enter(false)"><label>管理员账号<input v-model.trim="credentials.username" autocomplete="username" required pattern="[a-zA-Z0-9_.-]{3,64}" placeholder="管理员登录名"></label><label>密码<input v-model="credentials.password" type="password" autocomplete="current-password" required maxlength="72"></label><p v-if="error" class="error" role="alert">{{ error }}</p><button class="primary" :disabled="busy">{{ busy ? '验证身份中…' : '安全登录 →' }}</button></form>
      <button v-if="demoAvailable" class="demo-button" :disabled="busy" @click="enter(true)">进入本地演示（管理员）</button><p v-if="demoAvailable" class="muted small">当前环境开启了开发身份。部署上线前必须关闭。</p>
    </section>
  </main>
  <div v-else class="admin-shell">
    <aside class="sidebar"><div class="brand"><span class="brand-mark">茶</span><div><strong>云茶社</strong><small>平台管理 · ADMIN</small></div></div><nav aria-label="平台管理导航"><button v-for="item in nav" :key="item.id" :class="{ selected: active === item.id }" :aria-current="active === item.id ? 'page' : undefined" @click="navigate(item.id)"><span>{{ item.icon }}</span>{{ item.title }}</button></nav><div class="scope-note"><span class="scope-dot"></span>平台级管理权限<p>独立于顾客和商家身份<br>所有修改记录审计</p></div><button class="logout" @click="leave">退出登录 ↗</button></aside>
    <main class="workspace"><header class="topbar"><span>云茶社 / {{ current.title }}</span><span class="environment">{{ demo ? '本地演示环境' : '管理员会话' }}</span></header>
      <div class="page-title"><div><p class="eyebrow">{{ current.caption }}</p><h1>{{ current.title }}</h1></div><button class="secondary" :disabled="loading" @click="load">{{ loading ? '同步中…' : '刷新数据 ↻' }}</button></div>
      <p v-if="error && !dialog" role="alert" class="error">{{ error }}</p><p v-if="notice" role="status" class="notice">{{ notice }}</p>
      <template v-if="active === 'overview'"><p class="muted">{{ summary?.definition }}。这里只处理平台治理，门店订单与顾客服务由商家工作台承接。</p><div class="metrics"><article v-for="([key,label,unit],index) in metricLabels" :key="key" class="metric"><span class="metric-index">0{{ index+1 }}</span><p>{{ label }}</p><strong>{{ loading ? '…' : summary?.metrics[key] ?? '—' }}<small>{{ unit }}</small></strong></article></div><section class="overview-note"><h2>三端独立，职责明确</h2><div class="surface-grid"><article><b>顾客小程序</b><p>选茶、订单、冲泡与智能服务</p></article><article><b>商家工作台</b><p>商品、库存、预约与人工服务</p></article><article><b>平台管理</b><p>租户、门店、账号与知识状态</p></article></div><p class="muted small">数据更新时间：{{ summary ? new Date(summary.asOf).toLocaleString('zh-CN') : '—' }}</p></section></template>
      <section v-else class="data-panel"><div class="table-toolbar"><p>{{ filtered.length }} 条记录<span class="muted"> / {{ active === 'audit' ? '最近 200 条管理操作' : '最多显示 500 条' }}</span></p><label class="search-label"><span class="sr-only">筛选当前列表</span><input v-model="search" type="search" placeholder="筛选当前列表…"></label></div><p v-if="active === 'knowledge'" class="table-hint">展示各资料的最新版本状态；审核和发布仍由对应商家负责。最新版本不一定是当前生效版本。</p><div class="table-scroll"><table><thead><tr><th v-for="col in columns" :key="col[0]">{{ col[1] }}</th><th v-if="['tenants','stores','users'].includes(active)">管理操作</th></tr></thead><tbody><tr v-for="row in filtered" :key="String(row.id)"><td v-for="col in columns" :key="col[0]"><span v-if="col[0] === 'status'" :class="['badge', row.status === 'ACTIVE' || row.status === 'PUBLISHED' ? 'positive' : 'neutral']">{{ text(row[col[0]]) }}</span><span v-else-if="col[0] === 'created_at'">{{ new Date(String(row[col[0]])).toLocaleString('zh-CN') }}</span><span v-else :class="{ mono: ['resource_id','detail'].includes(col[0]) }">{{ text(row[col[0]]) }}</span></td><td v-if="['tenants','stores','users'].includes(active)" class="row-actions"><button @click="openAction(row,'status')">{{ row.status === 'ACTIVE' ? '停用' : '启用' }}</button><button v-if="active === 'users' && row.memberships !== '顾客'" @click="openAction(row,'credential')">配置商家登录</button></td></tr><tr v-if="loading || !filtered.length"><td :colspan="columns.length+1" class="empty">{{ loading ? '正在查询数据库…' : '没有符合条件的记录' }}</td></tr></tbody></table></div></section>
    </main>
    <div v-if="dialog" class="modal-backdrop" @keydown.esc="!busy && (dialog = null)"><section class="modal" role="dialog" aria-modal="true" aria-labelledby="action-title"><p class="eyebrow">CONFIRM ADMINISTRATION ACTION</p><h2 id="action-title">{{ dialog.kind === 'status' ? (dialog.row.status === 'ACTIVE' ? '停用记录' : '启用记录') : '配置商家登录账号' }}</h2><p>{{ dialog.row.name || dialog.row.display_name }}</p><form @submit.prevent="submitAction"><template v-if="dialog.kind === 'status'"><p class="muted">停用后相关账号会话将失效，重新启用不会恢复旧会话。该操作不会删除业务数据。</p><label>操作原因<textarea v-model.trim="action.reason" required minlength="5" maxlength="300" rows="3" placeholder="至少 5 个字，写明管理依据"></textarea></label></template><template v-else><p class="muted">仅配置已有商家成员的登录凭据，不授予新角色。保存后旧的商家 Web 会话将失效。</p><label>登录名<input v-model.trim="action.username" required pattern="[a-zA-Z0-9_.-]{3,64}" autocomplete="off"></label><label>新密码<input v-model="action.password" type="password" required minlength="12" maxlength="72" autocomplete="new-password"></label><p class="small muted">至少 12 个字符，UTF-8 长度不超过 72 字节。请通过可信渠道交给账号本人。</p></template><p v-if="error" class="error" role="alert">{{ error }}</p><div class="modal-actions"><button type="button" class="secondary" :disabled="busy" @click="dialog = null; action.password = ''">取消</button><button class="primary" :disabled="busy">{{ busy ? '保存中…' : '确认并记录审计' }}</button></div></form></section></div>
  </div>
</template>
