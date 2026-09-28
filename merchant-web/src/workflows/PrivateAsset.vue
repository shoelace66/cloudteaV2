<script setup lang="ts">
import { ref, watch, onBeforeUnmount } from 'vue'
import { onSessionChange } from '../api'
import { blob } from './api'
const props=defineProps<{id:string;alt?:string}>()
const url=ref(''),failed=ref(false);let request:AbortController|undefined
function reset(){request?.abort();if(url.value)URL.revokeObjectURL(url.value);url.value=''}
watch(()=>props.id,async id=>{reset();failed.value=false;if(!id)return;const current=new AbortController();request=current
  try{const file=await blob(id,current.signal);if(!current.signal.aborted)url.value=URL.createObjectURL(file)}catch{if(!current.signal.aborted)failed.value=true}
},{immediate:true})
const unsubscribe=onSessionChange(reset)
onBeforeUnmount(()=>{reset();unsubscribe()})
</script>
<template><img v-if="url" :src="url" :alt="alt||'商品推广预览'"><div v-else class="asset-placeholder">{{failed?'素材暂不可读取':'正在载入预览…'}}</div></template>
<style scoped>img{display:block;width:100%;height:auto;object-fit:contain;border-radius:12px}.asset-placeholder{padding:30px;background:#f2f1eb;color:#6e776e;text-align:center;border-radius:12px}</style>
