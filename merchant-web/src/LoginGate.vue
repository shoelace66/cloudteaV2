<script setup lang="ts">
import { onMounted, ref } from 'vue'
import App from './App.vue'
import * as api from './api'
const ready=ref(false), demo=ref(false), error=ref(''), code=ref(''), pollToken=ref(''), busy=ref(false)
async function init() {
  try { const runtime=await api.runtime(); demo.value=runtime.demoMode; api.setDemoMode(demo.value)
    if(demo.value || sessionStorage.getItem('cloudtea-token')) { await api.getDashboard(); ready.value=true }
  } catch(e) { error.value=e instanceof Error ? e.message : '连接失败'; api.clearToken() }
}
async function begin() { busy.value=true; error.value=''; try { const result=await api.beginLogin(); code.value=result.approvalCode; pollToken.value=result.pollToken } catch(e) { error.value=String(e) } finally { busy.value=false } }
async function exchange() { busy.value=true; error.value=''; try { const result=await api.exchangeLogin(pollToken.value); if(result.status==='WAITING')error.value='请先在小程序确认登录'; else { api.saveToken(result.accessToken); await init() } } catch(e) { error.value=String(e) } finally { busy.value=false } }
async function logout() { try { await api.logout() } finally { api.clearToken(); ready.value=false; code.value=''; pollToken.value='' } }
onMounted(init)
</script>
<template>
  <div v-if="ready"><div class="session-bar">{{ demo ? '本地演示 · 虚构门店数据' : '已通过微信确认商家身份' }}<button v-if="!demo" @click="logout">退出登录</button></div><App /></div>
  <main v-else class="login-card"><p>CLOUDTEA / 云茶社</p><h1>登录商家工作台</h1><p>在已登录的小程序「我的 → 确认电脑登录」中输入下方登录码。仅店主和店员可进入。</p><p v-if="error" role="alert">{{error}}</p><strong v-if="code" class="login-code">{{code}}</strong><p v-if="code">登录码 5 分钟内有效。只确认本人发起的登录。</p><button :disabled="busy" @click="begin">{{code?'重新获取登录码':'获取登录码'}}</button><button v-if="code" :disabled="busy" @click="exchange">已在手机确认，进入工作台</button><button @click="init">重新连接服务</button></main>
</template>
<style scoped>
.session-bar{padding:6px 20px;background:#e6eee8;color:#245346;font-size:12px;display:flex;justify-content:space-between}.session-bar button{padding:2px 12px}.login-card{max-width:540px;margin:12vh auto;padding:36px;background:#fff;border:1px solid #dce5de;border-radius:24px;line-height:1.8}.login-card button{display:block;width:100%;margin-top:16px;padding:12px;background:#245346;color:white;border:0;border-radius:12px;cursor:pointer}.login-code{display:block;font-size:30px;letter-spacing:5px}.login-card [role=alert]{color:#a33}
</style>
