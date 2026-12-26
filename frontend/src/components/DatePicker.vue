<script setup lang="ts">
import {computed,ref} from 'vue'
import {CalendarDays,X} from 'lucide-vue-next'
import MonthNav from './MonthNav.vue'
import {localDate} from '../data'

const props=defineProps<{modelValue:string;label:string;disabled?:boolean;required?:boolean;min?:string;max?:string}>()
const emit=defineEmits<{'update:modelValue':[date:string]}>()
const dialog=ref<HTMLDialogElement>()
const month=ref('')
const days=computed(()=>{
  const start=new Date(month.value+'-01T00:00:00Z')
  const offset=(start.getUTCDay()+6)%7
  start.setUTCMonth(start.getUTCMonth()+1,0)
  return {offset,count:start.getUTCDate()}
})
const iso=(day:number)=>month.value+'-'+String(day).padStart(2,'0')
function allowed(date:string){
  return (!props.min||date>=props.min)&&(!props.max||date<=props.max)
}
function open(){
  let date=props.modelValue||localDate()
  if(props.min&&date<props.min)date=props.min
  if(props.max&&date>props.max)date=props.max
  month.value=date.slice(0,7)
  dialog.value?.showModal()
}
function pick(date:string){
  dialog.value?.close()
  emit('update:modelValue',date)
}
</script>
<template>
  <button type="button" class="date-trigger" :disabled="disabled" :aria-label="label" aria-haspopup="dialog" @click="open">
    <CalendarDays :size="16"/>{{modelValue||label}}
  </button>
  <Teleport to="body">
    <dialog ref="dialog" @keydown.stop class="farm-calendar" :aria-label="label" @click.self="dialog?.close()">
      <section>
        <header><strong>{{label}}</strong><button type="button" aria-label="关闭日历" @click="dialog?.close()"><X :size="16"/></button></header>
        <MonthNav v-if="month" :month="month" :min="min" :max="max" @select="month=$event"/>
        <div class="days">
          <small v-for="w in '一二三四五六日'" :key="w">{{w}}</small>
          <button v-for="n in days.count" :key="iso(n)" type="button" :aria-label="iso(n)" :style="n===1?{gridColumnStart:days.offset+1}:{}"
            :disabled="!allowed(iso(n))" :aria-pressed="iso(n)===modelValue" @click="pick(iso(n))">{{n}}</button>
        </div>
        <footer><button v-if="!required" type="button" @click="pick('')">清空</button><button type="button" :disabled="!allowed(localDate())" @click="pick(localDate())">今天</button></footer>
      </section>
    </dialog>
  </Teleport>
</template>
<style scoped>
button.date-trigger{min-width:0;white-space:nowrap;gap:6px;font-variant-numeric:tabular-nums}
.farm-calendar{margin:auto;padding:0;border:none;border-radius:16px;width:min(348px,95vw);max-height:94dvh;box-shadow:0 18px 60px #10271f40;color:#223e34;background:#fff}
.farm-calendar::backdrop{background:#0c241c66}
.farm-calendar section{padding:16px}
header,footer{display:flex;align-items:center;justify-content:space-between}
.farm-calendar .month-nav{width:100%;margin:8px 0}
.days{display:grid;grid-template-columns:repeat(7,1fr);gap:2px;text-align:center;align-items:center}
.days small{padding:6px 0;opacity:.8}
.days button,header button{padding:0;min-width:0;min-height:40px;border:0;box-shadow:none;color:inherit;background:transparent}
header button{width:36px}
.days button:disabled{opacity:.3}
.days button:enabled:hover{background:#26704f24}
.days button[aria-pressed=true]:enabled{background:#176446;color:white}
footer{margin-top:10px;gap:8px;justify-content:flex-end}
:global(html[data-ledger-theme=dark] dialog.farm-calendar){background:#203630;color:#f1f7f5}
</style>
