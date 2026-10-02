<script setup lang="ts">
import {computed,onMounted,onUnmounted,reactive,ref} from 'vue'
import * as api from './api'
import type {Row} from './api'
const props=defineProps<{isOwner:boolean}>()
const coupons=ref<Row[]>([]),discounts=ref<Row[]>([]),products=ref<Row[]>([]),campaigns=ref<Row[]>([])
const publishedProducts=computed(()=>Array.from(new Map(products.value.filter(p=>p.product_status==='PUBLISHED').map(p=>[p.product_id,p])).values()))
const error=ref(''),notice=ref(''),busy=ref(false)
const coupon=reactive({name:'',thresholdYuan:100,discountYuan:10,pointsCost:0,totalLimit:100,startsAt:'',endsAt:''})
const discount=reactive({productId:'',percentOff:10,startsAt:'',endsAt:''})
let disposed=false,loadRevision=0
onUnmounted(()=>{disposed=true;loadRevision++})
async function load(){
  const revision=++loadRevision,scope=api.currentSessionRevision()
  const current=()=>!disposed&&revision===loadRevision&&scope===api.currentSessionRevision()
  try{const result=await Promise.all([api.getCoupons(),api.getDiscounts(),api.getCatalog(),api.getCampaigns()]);if(current()){[coupons.value,discounts.value,products.value,campaigns.value]=result;error.value=''}}
  catch(e){if(current())error.value=e instanceof Error?e.message:'加载失败'}
}
function period(startsAt:string,endsAt:string){
  const start=new Date(startsAt),end=new Date(endsAt)
  if(!Number.isFinite(start.getTime())||!Number.isFinite(end.getTime())||end<=start)throw new Error('结束时间必须晚于开始时间')
  return {startsAt:start.toISOString(),endsAt:end.toISOString()}
}
async function save(task:()=>Promise<unknown>,message:string){
  if(!props.isOwner||busy.value)return
  const scope=api.currentSessionRevision()
  busy.value=true;error.value='';notice.value=''
  try{await task();if(!disposed&&scope===api.currentSessionRevision()){notice.value=message;await load()}}
  catch(e){if(!disposed&&scope===api.currentSessionRevision())error.value=e instanceof Error?e.message:'创建失败'}
  finally{busy.value=false}
}
async function saveCoupon(){await save(()=>api.createCoupon({name:coupon.name,thresholdFen:Math.round(coupon.thresholdYuan*100),discountFen:Math.round(coupon.discountYuan*100),pointsCost:coupon.pointsCost,totalLimit:coupon.totalLimit,...period(coupon.startsAt,coupon.endsAt)}),'优惠券已创建')}
async function saveDiscount(){await save(()=>api.createDiscount({productId:discount.productId,percentOff:discount.percentOff,...period(discount.startsAt,discount.endsAt)}),'限时折扣已创建')}
onMounted(load)
</script>
<template>
  <div class="stack">
    <div v-if="error" class="notice error" role="alert">{{error}}</div><div v-if="notice" class="notice success" role="status">{{notice}}</div>
    <p v-if="!isOwner" class="notice info">店员可查看营销活动；创建优惠券和折扣需要店主账号。</p>
    <section class="panel"><h3>优惠券与积分兑换</h3><p>积分成本设为 0 可免费领取；每位用户每期最多领取一张。</p>
      <form v-if="isOwner" @submit.prevent="saveCoupon"><fieldset class="form-grid" :disabled="busy">
        <label>活动名称<input v-model.trim="coupon.name" required></label>
        <label>满额（元）<input v-model.number="coupon.thresholdYuan" type="number" min="0" step="0.01" required></label>
        <label>减额（元）<input v-model.number="coupon.discountYuan" type="number" min="0.01" step="0.01" required></label>
        <label>积分成本<input v-model.number="coupon.pointsCost" type="number" min="0" required></label>
        <label>总发行量<input v-model.number="coupon.totalLimit" type="number" min="1" required></label>
        <label>开始<input v-model="coupon.startsAt" type="datetime-local" required></label>
        <label>结束<input v-model="coupon.endsAt" type="datetime-local" required></label>
        <button class="primary" :disabled="busy">创建优惠券</button>
      </fieldset></form>
      <div v-for="item in coupons" :key="item.id" class="mini-row"><span>{{item.name}} · 满 ¥{{Number(item.threshold_fen)/100}} 减 ¥{{Number(item.discount_fen)/100}}</span><b>{{item.issued}} / {{item.total_limit}}</b></div>
    </section>
    <section class="panel"><h3>限时折扣</h3>
      <form v-if="isOwner" @submit.prevent="saveDiscount"><fieldset class="form-grid" :disabled="busy">
        <label>在售商品<select v-model="discount.productId" required><option disabled value="">选择商品</option><option v-for="p in publishedProducts" :key="p.product_id" :value="p.product_id">{{p.product_name}}</option></select></label>
        <label>优惠百分比<input v-model.number="discount.percentOff" type="number" min="1" max="99" required></label>
        <label>开始<input v-model="discount.startsAt" type="datetime-local" required></label>
        <label>结束<input v-model="discount.endsAt" type="datetime-local" required></label>
        <button class="primary" :disabled="busy">创建折扣</button>
      </fieldset></form>
      <div v-for="item in discounts" :key="item.id" class="mini-row"><span>{{products.find(p=>p.product_id===item.product_id)?.product_name || item.product_id}} · 减 {{item.percent_off}}%</span><b>{{item.status}}</b></div>
    </section>
    <section class="panel"><h3>推广活动</h3><div v-for="item in campaigns" :key="item.id" class="mini-row"><span>{{item.name}}</span><b>{{item.status}}</b></div></section>
  </div>
</template>
<style scoped>fieldset{border:0;padding:0;margin:0;min-width:0}</style>
