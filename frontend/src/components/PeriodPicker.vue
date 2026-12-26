<script setup lang="ts">
import DatePicker from './DatePicker.vue'
import {computed,ref,watch} from 'vue'
import {CalendarRange,ChevronLeft,ChevronRight} from 'lucide-vue-next'
import {type Span,dateLabel,rangeOf,wholeMonth,shift} from '../range'
const range=defineModel<Span>({required:true})
const props=defineProps<{yesterday?:boolean}>()
const open=ref(false),draft=ref({...range.value})
const presets=computed(()=>props.yesterday?['今天','昨天','本周','本月']:['今天','本周','本月'])
const active=computed(()=>presets.value.find(v=>dateLabel(rangeOf(v))===dateLabel(range.value)))
function pick(p:string){range.value=rangeOf(p);open.value=false}
function step(n:number){
  const m=range.value.from.slice(0,7)
  if(dateLabel(range.value)===dateLabel(wholeMonth(m))){
    range.value=wholeMonth(shift(n>0?range.value.to:range.value.from,n).slice(0,7))
  }else{
    const days=Math.round((Date.parse(range.value.to)-Date.parse(range.value.from))/86400000)+1
    range.value={from:shift(range.value.from,n*days),to:shift(range.value.to,n*days)}
  }
}
function apply(){if(draft.value.from&&draft.value.from<=draft.value.to){range.value={...draft.value};open.value=false}}
watch(range,()=>draft.value={...range.value})
</script>
<template>
<div class="period-picker no-print">
  <div class="segmented"><button v-for="p in presets" :key="p" :aria-pressed="!open&&p===active" @click="pick(p)">{{p}}</button>
    <button :aria-expanded="open" :aria-pressed="open||!active" @click="draft={...range};open=!open"><CalendarRange :size="16"/>自定义</button>
  </div>
  <div v-if="!open" class="period-dates">
    <button class="icon-button" aria-label="上一时段" @click="step(-1)"><ChevronLeft :size="17"/></button>
    <button class="range-label" @click="draft={...range};open=true">{{dateLabel(range)}}</button>
    <button class="icon-button" aria-label="下一时段" @click="step(1)"><ChevronRight :size="17"/></button>
  </div>
  <form v-else @submit.prevent="apply">
    <DatePicker label="开始日期" required v-model="draft.from" min="0001-01-01" max="9999-12-31"/>
    <DatePicker label="结束日期" required v-model="draft.to" :min="draft.from" max="9999-12-31"/>
    <button class="primary" :disabled="!draft.from||!draft.to||draft.from>draft.to">应用</button>
  </form>
</div>
</template>
<style>
.period-picker,.period-dates,.period-picker form{display:flex;align-items:center;gap:10px;flex-wrap:wrap}
.period-picker{margin-bottom:var(--gap);justify-content:space-between}
.period-picker form{display:grid;grid-template-columns:1fr 1fr auto;max-width:100%}
.period-picker input{margin:0;max-width:155px}
.period-dates{gap:0;flex-wrap:nowrap}
.period-dates .range-label{background:transparent;color:var(--ink);border:0;padding:4px;font-size:var(--aux);font-weight:600}
.period-dates .icon-button{width:32px;padding:2px}
@media(max-width:600px){.period-picker{gap:3px;justify-content:center}.period-picker .segmented{width:100%;flex-wrap:nowrap!important}.period-picker .segmented button{flex:auto;white-space:nowrap;padding-inline:4px!important;font-size:var(--aux)}.period-picker form{grid-template-columns:1fr 1fr}.period-picker form button{grid-column:1/-1}.period-picker input{width:100%;padding:6px}}
</style>
