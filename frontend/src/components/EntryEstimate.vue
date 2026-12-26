<script setup lang="ts">
import {ref,computed,watch} from 'vue'
import {api,online,reachable} from '../data'
import type {Inputs,Harvest,Quote,Rule} from '../types'
import {money,quantity,errorText} from '../ui'
import {inputsLabel} from '../entry'
const props=defineProps<{product:string;date:string;inputs:Inputs;rule:Rule;target:Harvest|null;mode:string;group:string;plot:string}>()
const estimate=ref<Quote>(),waiting=ref(false),failure=ref('')
const payload=computed(()=>JSON.stringify({productId:props.product,date:props.date,recordId:props.target?.id,version:props.target?.version,mode:props.mode,groupId:props.group,plotId:props.plot,inputs:props.inputs}))
const amount=(q:Quote|undefined)=>q?.parts.map(p=>quantity(p.quantity)+(p.type==='PIECE'?' 筐':' 公斤')).join(' / ')||'—'
const filled=computed(()=>props.rule.mode==='ALLOCATE'?props.inputs.totalWeight!=null&&props.inputs.totalWeight!=='':Object.values(props.inputs.quantities).some(v=>v!=null&&v!==''))
watch([payload,online,reachable],([body],_previous,onCleanup)=>{
  estimate.value=undefined;failure.value='';waiting.value=false
  if(!filled.value||!online.value||!reachable.value||props.target?.deleted)return
  let ignored=false
  waiting.value=true
  const timer=setTimeout(async()=>{
    try{
      const next=await api<Quote>('/records/estimate',{method:'POST',body})
      if(!ignored)estimate.value=next
    }catch(e){if(!ignored)failure.value=errorText(e)}
    finally{if(!ignored)waiting.value=false}
  },260)
  onCleanup(()=>{ignored=true;clearTimeout(timer)})
},{immediate:true})
</script>
<template>
  <div v-if="filled||target" class="entry-estimate" aria-live="polite">
    <p v-if="target"><span>原记录合计</span><strong>{{amount(target.quote)}}</strong></p>
    <p v-if="target"><span>{{mode==='ADD'?'本次增加':'所选归属更正为'}}</span><strong>{{inputsLabel(inputs,rule)}}</strong></p>
    <p v-if="estimate"><span>{{target?'变更后合计':'计薪工作量'}}</span><strong>{{amount(estimate)}}</strong></p>
    <p v-if="estimate"><span>预计核算工资</span><strong class="amount"><small v-if="target">{{money(target.quote?.amount)}} → </small>{{money(estimate.amount)}}</strong></p>
    <small v-if="waiting">正在试算…</small>
    <small v-else-if="!online||!reachable">离线暂无法试算，工资以同步后核算为准。</small>
    <small v-else-if="failure" class="text-danger">暂无法试算 · {{failure}}</small>
    <small v-else-if="estimate">{{estimate.parts.map(p=>p.label+' '+quantity(p.quantity)+' × '+quantity(p.rate)+' 元').join(' ＋ ')}}</small>
  </div>
</template>
