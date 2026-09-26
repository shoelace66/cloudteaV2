<script setup lang="ts">
import { ref } from 'vue'
import * as api from './api'
const approvalCode=ref(''), invitationCode=ref(''), checked=ref(false), busy=ref(false), error=ref(''), notice=ref('')
async function approve(){
  if(!checked.value||busy.value)return
  busy.value=true;error.value='';notice.value=''
  try{await api.approveWebLogin(approvalCode.value.toUpperCase());notice.value='已批准。请回到目标设备点击进入工作台。';approvalCode.value='';checked.value=false}catch(e){error.value=e instanceof Error?e.message:'授权失败'}finally{busy.value=false}
}
async function accept(){
  if(busy.value)return
  busy.value=true;error.value='';notice.value=''
  try{await api.acceptInvitation(invitationCode.value);notice.value='邀请已接受。请退出并重新使用账号登录，在门店选择中进入新门店；当前会话仍属于原门店。';invitationCode.value=''}catch(e){error.value=e instanceof Error?e.message:'接受邀请失败'}finally{busy.value=false}
}
</script>
<template><div class="access-grid"><p v-if="error" class="error wide" role="alert">{{error}}</p><p v-if="notice" class="notice wide" role="status">{{notice}}</p><section class="access-card"><p class="eyebrow">DEVICE AUTHORIZATION</p><h2>确认另一台设备登录</h2><p>只输入本人设备显示的登录码。批准后该设备会获得当前门店的商家身份。</p><form @submit.prevent="approve"><label>12 位登录码<input v-model.trim="approvalCode" required pattern="[a-fA-F0-9]{12}" maxlength="12" autocomplete="off" placeholder="ABCDEF123456"></label><label class="confirmation"><input v-model="checked" type="checkbox" required>这是我本人发起的商家登录</label><button class="primary" :disabled="busy||!checked">确认授权</button></form></section><section class="access-card"><p class="eyebrow">STORE INVITATION</p><h2>接受门店邀请</h2><p>已有账号可在此加入店主邀请的门店，不会取得其他门店权限。新员工可在登录页选择「邀请加入」。</p><form @submit.prevent="accept"><label>邀请口令<input v-model.trim="invitationCode" required pattern="[a-zA-Z0-9]{24,80}" autocomplete="off" placeholder="粘贴店主提供的邀请口令"></label><button class="primary" :disabled="busy">接受门店邀请</button></form></section></div></template>
<style scoped>.access-grid{display:grid;grid-template-columns:1fr 1fr;gap:20px}.access-card{padding:28px;background:white;border:1px solid #dce5de;border-radius:16px}.access-card h2{margin:8px 0 18px}.access-card p{font-size:13px;color:#6b7f70;line-height:1.8}.eyebrow{font-size:10px!important;letter-spacing:.15em}.access-card label{display:grid;gap:10px;margin:20px 0;font-size:13px}.access-card input:not([type=checkbox]){border:1px solid #c4d2c6;padding:12px;border-radius:8px;width:100%;font:inherit}.access-card .confirmation{display:flex;align-items:center}.access-card .primary{padding:11px 20px}.wide{grid-column:1/-1}.error{color:#a33}.notice{background:#e6eee8;color:#245346;padding:15px;border-radius:10px}@media(max-width:800px){.access-grid{grid-template-columns:1fr}}</style>
