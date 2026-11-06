<script setup lang="ts">
import {computed,onMounted,onUnmounted,reactive,ref} from 'vue'
import * as api from './api'
import {campaignTastingEnabled} from './features'
import type {Row} from './api'
const props=defineProps<{isOwner:boolean}>()
const emit=defineEmits<{openTasting:[]}>()
const linkedTastingEnabled=campaignTastingEnabled!==false
const coupons=ref<Row[]>([]),discounts=ref<Row[]>([]),products=ref<Row[]>([]),campaigns=ref<Row[]>([])
const tastingEvents=ref<Row[]>([])
const bookableEvents=computed(()=>tastingEvents.value.filter(e=>e.status==='PUBLISHED'&&Date.parse(e.starts_at)>Date.now()))
const tastingLinks=reactive<Record<string,string>>({})
const publishedProducts=computed(()=>Array.from(new Map(products.value.filter(p=>p.product_status==='PUBLISHED').map(p=>[p.product_id,p])).values()))
const error=ref(''),notice=ref(''),busy=ref(false)
const coupon=reactive({name:'',thresholdYuan:100,discountYuan:10,pointsCost:0,totalLimit:100,startsAt:'',endsAt:''})
const discount=reactive({productId:'',percentOff:10,startsAt:'',endsAt:''})
const campaign=reactive({name:'',content:'',tastingEventId:''})
const campaignStatus=(status:string)=>({DRAFT:'草稿',APPROVED:'已审核',ACTIVE:'进行中',ENDED:'已结束'}[status]||status)
let disposed=false,loadRevision=0
onUnmounted(()=>{disposed=true;loadRevision++})
async function load(){
  const revision=++loadRevision,scope=api.currentSessionRevision()
  const current=()=>!disposed&&revision===loadRevision&&scope===api.currentSessionRevision()
  try{const result=await Promise.all([api.getCoupons(),api.getDiscounts(),api.getCatalog(),api.getCampaigns(),api.getTastingEvents()]);if(current()){[coupons.value,discounts.value,products.value,campaigns.value,tastingEvents.value]=result;for(const key of Object.keys(tastingLinks))delete tastingLinks[key];for(const item of campaigns.value)tastingLinks[item.id]=item.tasting_event_id||'';error.value=''}}
  catch(e){if(current())error.value=e instanceof Error?e.message:'加载失败'}
}
function period(startsAt:string,endsAt:string){
  const start=new Date(startsAt),end=new Date(endsAt)
  if(!Number.isFinite(start.getTime())||!Number.isFinite(end.getTime())||end<=start)throw new Error('结束时间必须晚于开始时间')
  return {startsAt:start.toISOString(),endsAt:end.toISOString()}
}
async function save(task:()=>Promise<unknown>,message:string,ownerOnly=true){
  if((ownerOnly&&!props.isOwner)||busy.value)return
  const scope=api.currentSessionRevision()
  busy.value=true;error.value='';notice.value=''
  try{await task();if(!disposed&&scope===api.currentSessionRevision()){notice.value=message;await load()}}
  catch(e){if(!disposed&&scope===api.currentSessionRevision())error.value=e instanceof Error?e.message:'操作失败'}
  finally{busy.value=false}
}
async function saveCoupon(){await save(()=>api.createCoupon({name:coupon.name,thresholdFen:Math.round(coupon.thresholdYuan*100),discountFen:Math.round(coupon.discountYuan*100),pointsCost:coupon.pointsCost,totalLimit:coupon.totalLimit,...period(coupon.startsAt,coupon.endsAt)}),'优惠券已创建')}
async function saveDiscount(){await save(()=>api.createDiscount({productId:discount.productId,percentOff:discount.percentOff,...period(discount.startsAt,discount.endsAt)}),'限时折扣已创建')}
async function saveCampaign(){
  const body=linkedTastingEnabled?{name:campaign.name,content:campaign.content,tastingEventId:campaign.tastingEventId}:{name:campaign.name,content:campaign.content}
  await save(()=>api.createCampaign(body),linkedTastingEnabled?'活动草稿已保存，审核并启用后会在用户端主题品鉴会显示':'推广文案草稿已保存。报名活动请在「预约与品鉴」创建并审核发布。',false)
}
async function linkTasting(item:Row){const event=tastingLinks[item.id];if(!event)return;await save(()=>api.linkCampaignTasting(item.id,event,item.revision),'报名品鉴会已关联；进行中的推广可在用户端主题品鉴会查看')}
const eventLabel=(event:Row)=>event.title+' · '+new Date(event.starts_at).toLocaleString('zh-CN',{hour12:false})
onMounted(load)
</script>
<template>
  <div class="stack">
    <div v-if="error" class="notice error" role="alert">{{error}}</div><div v-if="notice" class="notice success" role="status">{{notice}}</div>
    <p v-if="!isOwner" class="notice info">店员可查看营销活动、保存推广活动草稿；创建优惠券和折扣，以及审核、启用、结束推广活动需要店主账号。</p>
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
    <section class="panel">
      <div class="panel-head"><div><small>CAMPAIGNS</small><h3>推广活动</h3></div></div>
      <p v-if="linkedTastingEnabled">推广活动通过关联品鉴会开放报名。先在「预约与品鉴」创建并发布品鉴会，再在这里选择；活动审核并启用后，顾客可在「主题品鉴会」看到推广内容并报名。</p>
      <p v-else>主题品鉴会是可报名的到店活动，请到「预约与品鉴」填写活动时间、名额并审核发布。下方推广活动管理文案状态，保存或启用文案不会自动创建报名活动。</p>
      <p v-if="linkedTastingEnabled&&!bookableEvents.length" class="notice info">本店暂无已发布且未开始的品鉴会，请先到「预约与品鉴」设置活动时间、名额并发布。</p>
      <button type="button" class="ghost small" @click="emit('openTasting')">去预约与品鉴创建活动</button>
      <form @submit.prevent="saveCampaign"><fieldset class="form-grid" :disabled="busy">
        <label class="wide">活动名称<input v-model.trim="campaign.name" required></label>
        <label class="wide">草稿内容<textarea v-model.trim="campaign.content" rows="4" required></textarea></label>
        <label v-if="linkedTastingEnabled" class="wide">关联报名品鉴会<select v-model="campaign.tastingEventId" aria-label="关联报名品鉴会" required><option disabled value="">选择本店已发布的品鉴会</option><option v-for="event in bookableEvents" :key="event.id" :value="event.id">{{eventLabel(event)}}</option></select></label>
        <button class="primary wide" type="submit">保存活动草稿</button>
      </fieldset></form>
      <div class="subsection">
        <p v-if="!campaigns.length">暂无推广活动，可先保存活动草稿。</p>
        <div v-for="item in campaigns" :key="item.id" class="mini-row action-row">
          <div><span>{{item.name}} · {{campaignStatus(item.status)}}</span>
            <p v-if="item.managed_by_workflow" class="campaign-note">此活动在「推广文案生成与发布」中管理。</p>
            <template v-else-if="linkedTastingEnabled">
              <p class="campaign-note">{{item.tasting_event_title?'报名品鉴会：'+item.tasting_event_title:'未关联报名品鉴会，用户端不会显示为可报名活动。'}}</p>
              <p v-if="item.status==='ACTIVE'&&item.tasting_event_id" class="campaign-note">用户端入口：首页 → 看看近期活动 → 主题品鉴会。开始前可报名，名额和候补由关联品鉴会统一管理。</p>
              <div v-if="isOwner&&item.status!=='ENDED'&&!(item.status==='ACTIVE'&&item.tasting_event_id)" class="campaign-link">
                <select v-model="tastingLinks[item.id]" :aria-label="item.name+'关联报名品鉴会'" :disabled="busy"><option disabled value="">选择报名品鉴会</option><option v-for="event in bookableEvents" :key="event.id" :value="event.id">{{eventLabel(event)}}</option></select>
                <button class="small ghost" :disabled="busy||!tastingLinks[item.id]||tastingLinks[item.id]===item.tasting_event_id" @click="linkTasting(item)">保存关联</button>
              </div>
            </template>
          </div>
          <span v-if="isOwner&&!item.managed_by_workflow">
            <button v-if="item.status==='DRAFT'" class="small ghost" :disabled="busy" @click="save(() => api.approveCampaign(item.id),'活动文案已审核')">审核</button>
            <button v-if="item.status==='APPROVED'" class="small primary" :disabled="busy||(linkedTastingEnabled&&!item.tasting_event_id)" @click="save(() => api.activateCampaign(item.id),linkedTastingEnabled?'活动已启用，用户端主题品鉴会可查看并报名':'推广文案已启用；报名活动请在「预约与品鉴」审核发布')">{{linkedTastingEnabled?'启用并开放展示':'启用文案'}}</button>
            <button v-if="['APPROVED','ACTIVE'].includes(item.status)" class="small ghost" :disabled="busy" @click="save(() => api.endCampaign(item.id),'活动已结束')">结束</button>
          </span>
        </div>
      </div>
      <p class="campaign-note">{{linkedTastingEnabled?'结束推广会撤下推广文案，已发布品鉴会及已有报名保留。':'推广文案与报名品鉴会分别管理。'}}如需取消品鉴会，请在「预约与品鉴」操作。</p>
    </section>
  </div>
</template>
<style scoped>fieldset{border:0;padding:0;margin:0;min-width:0}.campaign-note{font-size:13px;color:#63796d;line-height:1.7;margin:10px 0}.campaign-link{display:flex;gap:12px;align-items:center;flex-wrap:wrap}.campaign-link select{max-width:100%;width:auto}.action-row>div{min-width:0}</style>
