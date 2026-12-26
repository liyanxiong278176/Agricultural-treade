<script setup lang="ts">
import {computed} from 'vue'
import {money} from '../ui'
import type {Payroll,PayrollReport} from '../types'
const props=defineProps<{draft:Payroll;previous:PayrollReport|null}>()
const total=computed(()=>props.draft.workers.reduce((sum,w)=>sum+Math.round(w.earned*100),0)/100)
const changes=computed(()=>{
 const previous=new Map(props.previous?.workers.map(w=>[w.workerId,w]))
 const list=props.draft.workers.map(w=>{
   const old=previous.get(w.workerId)
   previous.delete(w.workerId)
   const status=!old?'新增':old.workFingerprint!==w.workFingerprint?'需补签':''
   return {id:w.workerId,name:w.name+' · '+w.code,status,old:old?.earned,current:w.earned as number|undefined}
 }).filter(d=>d.status)
 for(const w of previous.values())list.push({id:w.workerId,name:w.name+' · '+w.code,status:'本版未列入',old:w.earned,current:undefined})
 return list
})
</script>
<template>
<section class="version-check">
  <h3>{{previous?'预计第 '+(previous.version+1)+' 版':'首次生成'}} · 全月 {{draft.workers.length}} 人 · {{money(total)}}</h3>
  <template v-if="previous">
    <p>与第 {{previous.version}} 版相比，新增 {{changes.filter(c=>c.status==='新增').length}} 人，工作量或工资变化 {{changes.filter(c=>c.status==='需补签').length}} 人。应发合计变化 {{money(total-previous.total)}}。</p>
    <details v-if="changes.length"><summary>查看变化明细（{{changes.length}} 人）</summary>
      <p v-for="c in changes" :key="c.id">{{c.name}} · {{c.status}} · {{money(c.old)}} → {{money(c.current)}}</p>
    </details><p v-else>与上一版核对结果相同。</p>
  </template>
</section>
</template>
