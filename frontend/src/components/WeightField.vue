<script setup lang="ts">
import {computed,ref,watch,watchPostEffect,useId} from 'vue'
import {boot} from '../data'
import {unitFactor,type BasketDraft} from '../entry'
import type {Weighing} from '../types'
const props=defineProps<{label:string;unit:string;modelValue:string|null|undefined;capture?:Weighing;draft?:BasketDraft}>()
const emit=defineEmits<{'update:modelValue':[value:string];'update:capture':[value:Weighing|undefined];draft:[value:BasketDraft]}>()
const deductBaskets=ref(props.draft?.enabled??!!props.capture),total=ref(props.draft?.total??props.capture?.gross??''),basketId=ref(props.draft?.basketId??props.capture?.basketId??''),count=ref<number|string>(props.draft?.count??props.capture?.count??'')
const factor=computed(()=>props.unit==='jin'?2:props.unit==='g'?1000:1)
const unitName=computed(()=>props.unit==='jin'?'斤':props.unit==='g'?'克':'公斤')
const basket=computed(()=>boot.value?.baskets?.find(w=>w.id===basketId.value))
const inUnit=(kg:any)=>Number((Number(kg||0)*factor.value).toFixed(6))
const basketWeight=computed(()=>inUnit(basket.value?.weight_kg))
const deduction=computed(()=>Number((basketWeight.value*Number(count.value)).toFixed(6)))
const ready=computed(()=>String(total.value).trim()!==''&&Number.isFinite(Number(total.value))&&Number(total.value)>=0&&!!basket.value?.active&&Number.isInteger(Number(count.value))&&Number(count.value)>=1&&Number(count.value)<=100000)
const net=computed(()=>Math.round((Number(total.value)-deduction.value)*1e6)/1e6)
let manualWeight=''
watch(deductBaskets,enabled=>{
  if(enabled)manualWeight=String(props.modelValue??'')
  else if(!ready.value||net.value<0)emit('update:modelValue',manualWeight)
})
const totalInput=ref<HTMLInputElement|null>(null),errorId='weight-error-'+useId()
watchPostEffect(()=>totalInput.value?.setCustomValidity(!ready.value?'请填写有效总量、筐重和筐数':net.value<0?'总量不能小于筐重×筐数':''))
function update(){
  emit('draft',{enabled:deductBaskets.value,basketId:basketId.value,total:String(total.value),count:String(count.value)})
  if(!deductBaskets.value){emit('update:capture',undefined);return}
  if(!ready.value){emit('update:capture',undefined);emit('update:modelValue','');return}
  emit('update:capture',{gross:String(total.value),tare:String(deduction.value),basketId:basketId.value,basketRevision:basket.value!.revision||1,basketWeight:String(basketWeight.value),count:Number(count.value)})
  emit('update:modelValue',String(net.value))
}
watch(()=>props.unit,(unit,previous)=>{
  if(manualWeight!=='')manualWeight=String(Number(manualWeight)/unitFactor(previous)*unitFactor(unit))
  if(!deductBaskets.value&&props.modelValue!=null&&props.modelValue!=='')emit('update:modelValue',String(Math.round(Number(props.modelValue)/unitFactor(previous)*unitFactor(unit)*1e6)/1e6))
  if(String(total.value).trim()!==''&&Number.isFinite(Number(total.value)))total.value=String(Math.round(Number(total.value)/unitFactor(previous)*unitFactor(unit)*1e6)/1e6)
})
watch([deductBaskets,total,basketId,count,()=>props.unit,()=>basket.value?.revision,()=>basket.value?.active,basketWeight],update,{immediate:true})
</script>
<template><div class="weight-field">
<label class="check-label"><input v-model="deductBaskets" type="checkbox"/>{{label}}：按总量扣筐重</label>
<div v-if="deductBaskets" class="quantity-panel tare-card">
  <div class="form-grid"><label>总量（{{unitName}}）<input ref="totalInput" v-model="total" aria-label="总量" :aria-describedby="ready&&net<0?errorId:undefined" :aria-invalid="ready&&net<0?true:undefined" type="number" min="0" max="10000000" step="0.000001" inputmode="decimal" required placeholder="填写本次含筐总量"/></label>
  <label>筐重<select v-model="basketId" aria-label="筐重" required><option value="" disabled>选择筐重</option><option v-for="b in boot?.baskets?.filter(b=>b.active)" :key="b.id" :value="b.id">{{b.name}} · {{inUnit(b.weight_kg)}} {{unitName}}/个</option></select></label>
  <label>筐数<input v-model.number="count" aria-label="筐数" type="number" min="1" max="100000" step="1" required/></label></div>
  <p v-if="basketId&&!basket?.active" class="notice" role="alert">原筐重已停用，请重新选择。</p>
  <p v-if="!boot?.baskets?.some(w=>w.active)" class="notice">请先到“基础资料”的“筐重”维护单筐重量。老板和记录员均可维护。</p>
  <p v-if="ready&&net<0" :id="errorId" class="notice danger" role="alert">总量小于应扣筐重。请核对含筐总量、筐重和筐数。</p><p v-if="ready" :class="net<0?'notice danger':'notice'"><strong>净重 {{net}} {{unitName}}</strong> · 扣除 {{Number(deduction.toFixed(6))}} {{unitName}}<br>净重 ＝ 总量 {{total}} {{unitName}} − 筐重 {{basketWeight}} {{unitName}} × 筐数 {{count}}</p>
  <small class="muted">本处筐数仅用于扣除空筐重量，工资按净重计算。总量不能小于应扣筐重。</small>
</div>
<label :class="{'weight-result':deductBaskets}">{{deductBaskets?'净重（'+label+'）':label}}
<input :aria-label="deductBaskets?'净重':label" :value="deductBaskets?(ready?net:''):modelValue" :readonly="deductBaskets" @input="!deductBaskets&&emit('update:modelValue',($event.target as HTMLInputElement).value)" type="number" min="0" step="any" inputmode="decimal" required :placeholder="deductBaskets?'填写总量、筐重和筐数后自动计算':'已扣筐的净重'"/>
</label>
</div></template>
