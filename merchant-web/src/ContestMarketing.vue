<script setup lang="ts">
import {onMounted,reactive,ref} from 'vue'
import * as api from './api'
import type {Row} from './api'
const coupons=ref<Row[]>([]),discounts=ref<Row[]>([]),products=ref<Row[]>([]),campaigns=ref<Row[]>([])
const error=ref(''),notice=ref(''),busy=ref(false)
const coupon=reactive({name:'',thresholdYuan:100,discountYuan:10,pointsCost:0,totalLimit:100,startsAt:'',endsAt:''})
const discount=reactive({productId:'',percentOff:10,startsAt:'',endsAt:''})
async function load(){try{[coupons.value,discounts.value,products.value,campaigns.value]=await Promise.all([api.getCoupons(),api.getDiscounts(),api.getCatalog(),api.getCampaigns()]);error.value=''}catch(e){error.value=e instanceof Error?e.message:'加载失败'}}
async function saveCoupon(){busy.value=true;try{await api.createCoupon({name:coupon.name,thresholdFen:Math.round(coupon.thresholdYuan*100),discountFen:Math.round(coupon.discountYuan*100),pointsCost:coupon.pointsCost,totalLimit:coupon.totalLimit,startsAt:new Date(coupon.startsAt).toISOString(),endsAt:new Date(coupon.endsAt).toISOString()});notice.value='优惠券已创建';await load()}catch(e){error.value=e instanceof Error?e.message:'创建失败'}finally{busy.value=false}}
async function saveDiscount(){busy.value=true;try{await api.createDiscount({productId:discount.productId,percentOff:discount.percentOff,startsAt:new Date(discount.startsAt).toISOString(),endsAt:new Date(discount.endsAt).toISOString()});notice.value='限时折扣已创建';await load()}catch(e){error.value=e instanceof Error?e.message:'创建失败'}finally{busy.value=false}}
onMounted(load)
</script>
<template>
  <div class="stack"><div v-if="error" class="notice error">{{error}}</div><div v-if="notice" class="notice success">{{notice}}</div>
    <section class="panel"><h3>优惠券与积分兑换</h3><p>积分成本设为 0 可免费领取；每位用户每期最多领取一张。</p><form class="form-grid" @submit.prevent="saveCoupon"><label>活动名称<input v-model.trim="coupon.name" required></label><label>满额（元）<input v-model.number="coupon.thresholdYuan" type="number" min="0" step="0.01" required></label><label>减额（元）<input v-model.number="coupon.discountYuan" type="number" min="0.01" step="0.01" required></label><label>积分成本<input v-model.number="coupon.pointsCost" type="number" min="0" required></label><label>总发行量<input v-model.number="coupon.totalLimit" type="number" min="1" required></label><label>开始<input v-model="coupon.startsAt" type="datetime-local" required></label><label>结束<input v-model="coupon.endsAt" type="datetime-local" required></label><button class="primary" :disabled="busy">创建优惠券</button></form><div v-for="item in coupons" :key="item.id" class="mini-row"><span>{{item.name}} · 满 ¥{{Number(item.threshold_fen)/100}} 减 ¥{{Number(item.discount_fen)/100}}</span><b>{{item.issued}} / {{item.total_limit}}</b></div></section>
    <section class="panel"><h3>限时折扣</h3><form class="form-grid" @submit.prevent="saveDiscount"><label>在售商品<select v-model="discount.productId" required><option disabled value="">选择商品</option><option v-for="p in products.filter(x=>x.product_status==='PUBLISHED')" :key="p.product_id" :value="p.product_id">{{p.product_name}}</option></select></label><label>优惠百分比<input v-model.number="discount.percentOff" type="number" min="1" max="99" required></label><label>开始<input v-model="discount.startsAt" type="datetime-local" required></label><label>结束<input v-model="discount.endsAt" type="datetime-local" required></label><button class="primary" :disabled="busy">创建折扣</button></form><div v-for="item in discounts" :key="item.id" class="mini-row"><span>{{item.product_id}} · 减 {{item.percent_off}}%</span><b>{{item.status}}</b></div></section>
    <section class="panel"><h3>推广活动</h3><div v-for="item in campaigns" :key="item.id" class="mini-row"><span>{{item.name}}</span><b>{{item.status}}</b></div></section>
  </div>
</template>
