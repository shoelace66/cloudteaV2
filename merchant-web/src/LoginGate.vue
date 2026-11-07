<script setup lang="ts">
import { onMounted, onUnmounted, reactive, ref } from 'vue'
import App from './App.vue'
import * as api from './api'
const ready=ref(false), demo=ref(false), error=ref(''), code=ref(''), pollToken=ref(''), busy=ref(false)
const mode=ref<'password'|'invitation'|'approval'>('password'), demoRole=ref<'owner'|'staff'>('owner'), sessionVersion=ref(0)
const stores=ref<{ store_id:string; store_name:string }[]>([])
const form=reactive({username:'',password:'',displayName:'',invitationCode:'',storeId:''})
async function init() {
  error.value=''
  try { const runtime=await api.runtime(); demo.value=runtime.demoMode; api.setDemoMode(demo.value)
    if(demo.value || sessionStorage.getItem('cloudtea-token')) { await api.getDashboard(); ready.value=true }
  } catch(e) { error.value=e instanceof Error ? e.message : '连接失败'; api.clearToken() }
}
async function begin() { busy.value=true; error.value=''; try { const result=await api.beginLogin(); code.value=result.approvalCode; pollToken.value=result.pollToken } catch(e) { error.value=String(e) } finally { busy.value=false } }
async function exchange() { busy.value=true; error.value=''; try { const result=await api.exchangeLogin(pollToken.value); if(result.status==='WAITING')error.value='请先在已登录的商家工作台或账户授权页确认登录'; else { api.saveToken(result.accessToken); await init() } } catch(e) { error.value=String(e) } finally { busy.value=false } }
async function login() {
  if(busy.value)return
  busy.value=true; error.value=''
  try {
    const result=mode.value==='invitation'
      ? await api.registerInvitation({username:form.username,password:form.password,displayName:form.displayName,invitationCode:form.invitationCode})
      : await api.passwordLogin({username:form.username,password:form.password,...(form.storeId?{storeId:form.storeId}:{})})
    if(result.status==='SELECT_STORE'){ stores.value=result.stores; return }
    api.saveToken(result.accessToken);form.password='';form.invitationCode='';stores.value=[];await init()
  } catch(e) { error.value=e instanceof Error?e.message:'登录失败' } finally { busy.value=false }
}
async function logout() {
  const request=api.logout()
  api.clearToken(); ready.value=false; code.value=''; pollToken.value=''; form.password=''
  try { await request } catch(e) { error.value=e instanceof Error?e.message:'本地已退出，服务端会话注销暂未确认。' }
}
async function switchDemo() { api.setDemoActor(demoRole.value); sessionVersion.value++; await init() }
function switchMode(value:'password'|'invitation'|'approval'){mode.value=value;error.value='';stores.value=[];form.storeId='';form.password=''}
const unsubscribe=api.onSessionChange(reason=>{ if(reason==='SESSION_CLEARED') { ready.value=false; sessionVersion.value++ } })
onMounted(init)
onUnmounted(unsubscribe)
</script>
<template>
  <div v-if="ready"><div class="session-bar"><span>{{ demo ? '本地演示 · 虚构门店数据' : '商家身份已验证 · 独立 Web 工作台' }}</span><label v-if="demo">演示角色 <select v-model="demoRole" @change="switchDemo"><option value="owner">店主</option><option value="staff">店员</option></select></label><button v-if="!demo" @click="logout">退出登录</button></div><App :key="sessionVersion" /></div>
  <main v-else class="login-card"><p class="eyebrow">CLOUDTEA / 知茶智坊</p><h1>登录商家工作台</h1><p>店主和店员统一在 Web 端处理商品、订单、预约与顾客服务。顾客小程序不再承载店员业务。</p>
    <nav class="login-tabs" aria-label="选择登录方式"><button :class="{active:mode==='password'}" @click="switchMode('password')">账号登录</button><button :class="{active:mode==='invitation'}" @click="switchMode('invitation')">邀请加入</button><button :class="{active:mode==='approval'}" @click="switchMode('approval')">已登录设备授权</button></nav>
    <p v-if="error" role="alert">{{error}}</p>
    <form v-if="mode!=='approval'" @submit.prevent="login"><label v-if="mode==='invitation'">店主提供的邀请口令<input v-model.trim="form.invitationCode" required pattern="[a-zA-Z0-9]{24,80}" autocomplete="off"></label><label v-if="mode==='invitation'">显示姓名<input v-model.trim="form.displayName" required maxlength="80" autocomplete="name"></label><label>登录名<input v-model.trim="form.username" required pattern="[a-zA-Z0-9_.-]{3,64}" autocomplete="username"></label><label>密码<input v-model="form.password" required :minlength="mode==='invitation'?12:undefined" maxlength="72" type="password" :autocomplete="mode==='invitation'?'new-password':'current-password'"></label><label v-if="stores.length">选择门店<select v-model="form.storeId" required><option value="" disabled>请选择门店</option><option v-for="store in stores" :key="store.store_id" :value="store.store_id">{{store.store_name}}</option></select></label><p class="hint">{{mode==='invitation'?'邀请加入会创建独立商家账号。密码至少 12 个字符，且不超过 72 个 UTF-8 字节。已有账号请登录后在「账户授权」中接受邀请。':'首次登录请联系平台管理员，为已有商家身份配置工作台账号。'}}</p><button class="submit" :disabled="busy">{{busy?'正在验证…':mode==='invitation'?'接受邀请并进入工作台':'进入商家工作台'}}</button></form>
    <section v-else><p>在另一台已登录商家工作台的「账户授权」中确认此码；也可使用绑定微信账户的授权页。仅确认本人发起的登录。</p><strong v-if="code" class="login-code">{{code}}</strong><p v-if="code">登录码 5 分钟内有效。</p><button class="submit" :disabled="busy" @click="begin">{{code?'重新获取登录码':'获取登录码'}}</button><button v-if="code" class="submit" :disabled="busy" @click="exchange">已确认，进入工作台</button></section><button class="retry" @click="init">重新连接服务</button>
  </main>
</template>
<style scoped>
.session-bar{padding:6px 20px;background:#e6eee8;color:#245346;font-size:12px;display:flex;align-items:center;justify-content:space-between;gap:12px}.session-bar button,.session-bar select{padding:2px 12px}.session-bar label{display:flex;align-items:center;gap:8px}.login-card{max-width:580px;margin:7vh auto;padding:36px;background:#fff;border:1px solid #dce5de;border-radius:24px;line-height:1.8}.eyebrow{font-size:11px;letter-spacing:.15em;color:#668470}.login-card h1{font-size:28px}.login-card label{display:grid;gap:5px;font-size:14px;margin-top:14px}.login-card input,.login-card select{border:1px solid #bdcfc2;padding:10px;border-radius:7px;width:100%;font:inherit}.submit{display:block;width:100%;margin-top:16px;padding:12px;background:#245346;color:white;border:0;border-radius:10px;cursor:pointer}.login-code{display:block;font-size:30px;letter-spacing:5px}.login-card [role=alert]{color:#a33;background:#fff2eb;padding:12px;border-radius:7px}.login-tabs{display:flex;gap:6px;border-bottom:1px solid #dce5de;padding:12px 0}.login-tabs button{background:none;border:0;padding:8px 10px;color:#738579;cursor:pointer}.login-tabs button.active{background:#e6eee8;border-radius:6px;color:#245346}.hint{font-size:12px;color:#778479}.retry{border:0;background:none;margin-top:20px;color:#647d69;cursor:pointer}button:disabled{opacity:.55;cursor:wait}@media(max-width:600px){.login-card{margin:20px 12px;padding:24px}.login-tabs button{font-size:12px;padding:8px}.session-bar{flex-wrap:wrap}}
</style>
