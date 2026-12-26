<script setup lang="ts">
import {computed} from 'vue'
import {ChevronLeft,ChevronRight,ChevronsLeft,ChevronsRight} from 'lucide-vue-next'

const props=defineProps<{month:string;min?:string;max?:string;disabled?:boolean}>()
const emit=defineEmits<{select:[month:string]}>()
const limits=computed(()=>[props.min?.slice(0,7)||'0001-01',props.max?.slice(0,7)||'9999-12'])
const steps=[
  {delta:-12,label:'上一年',icon:ChevronsLeft},{delta:-1,label:'上个月',icon:ChevronLeft},
  {delta:1,label:'下个月',icon:ChevronRight},{delta:12,label:'下一年',icon:ChevronsRight}
]
function target(delta:number){
  const [year,month]=props.month.split('-').map(Number)
  const index=year*12+month-1+delta
  const y=Math.floor(index/12)
  if(y<1||y>9999)return ''
  const next=String(y).padStart(4,'0')+'-'+String(index%12+1).padStart(2,'0')
  return next>=limits.value[0]&&next<=limits.value[1]?next:''
}
</script>
<template>
  <span class="month-nav" role="group">
    <template v-for="s in steps" :key="s.delta">
      <slot v-if="s.delta===1"><strong aria-live="polite">{{month.slice(0,4)}}年{{month.slice(5)}}月</strong></slot>
      <button type="button" :disabled="disabled||!target(s.delta)" :aria-label="s.label" :title="s.label" @click="emit('select',target(s.delta))"><component :is="s.icon" :size="18"/></button>
    </template>
  </span>
</template>
<style scoped>
span.month-nav{display:inline-flex;max-width:100%;align-items:center;justify-content:space-between;gap:2px;white-space:nowrap;color:inherit;font-size:14px;font-variant-numeric:tabular-nums}
.month-nav strong{min-width:6.4em;text-align:center}
.month-nav button{min-height:36px;min-width:34px;padding:0;border:0;box-shadow:none;background:transparent;color:inherit}
.month-nav button:enabled:hover{background:#32835520}
@media(pointer:coarse){.month-nav button{min-height:42px;min-width:35px}}
</style>
