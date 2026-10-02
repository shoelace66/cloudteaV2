<script setup lang="ts">
import { computed } from 'vue'
import type { Row } from './api'

const props = defineProps<{ order: Row }>()
const address = computed<Record<string, unknown> | null>(() => {
  try {
    const value = typeof props.order.address_snapshot === 'string'
      ? JSON.parse(props.order.address_snapshot) : props.order.address_snapshot
    return value && typeof value === 'object' && !Array.isArray(value) ? value : null
  } catch { return null }
})
const money = (value: unknown) => `¥${(Number(value || 0) / 100).toFixed(2)}`
</script>

<template>
  <div class="order-details">
    <p>配送方式：{{ order.delivery_mode === 'EXPRESS' ? '快递配送' : '到店自提' }}</p>
    <ul><li v-for="(line,index) in order.items || []" :key="index">{{ line.name }} × {{ line.quantity }} · 单价 {{ money(line.unitPriceFen) }}</li></ul>
    <p v-if="order.discount_fen">订单优惠：{{ money(order.discount_fen) }}</p>
    <template v-if="order.delivery_mode === 'EXPRESS'">
      <div v-if="address" class="address"><strong>收货信息</strong><p>{{ address.recipient }} · {{ address.phone }}</p><p>{{ address.province }}{{ address.city }}{{ address.district }}{{ address.detail }}</p></div>
      <p v-else>收货地址缺失或无法读取，请核对后再发货。</p>
    </template>
    <p v-if="order.external_trade_ref">外部收款凭据：{{ order.external_trade_ref }}</p>
  </div>
</template>

<style scoped>
.order-details{overflow-wrap:anywhere;font-size:13px}.order-details ul{padding-left:18px;line-height:1.8}.address{margin-top:10px;padding:12px;background:#f4f7f1;border-radius:8px}.address p{margin:5px 0}
</style>
