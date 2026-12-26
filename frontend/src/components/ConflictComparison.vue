<script setup lang="ts">
import {computed} from 'vue'
import {activeRule,boot} from '../data'
import {inputsLabel} from '../entry'
import {money} from '../ui'
import type {Harvest,Inputs,Entry} from '../types'
const props=defineProps<{current:Harvest;inputs:Inputs;mode?:Entry['mode'];group?:string;plot?:string;targetGroup?:string;targetPlot?:string;action?:string;note?:string}>()
const operation=computed(()=>props.action==='DELETE'?'请求删除':props.action==='RESTORE'?'请求恢复':props.mode==='MOVE'?'转移归属':props.action==='CREATE'?'独立新增':props.mode==='ADD'?'本次增加量':'本次填写的累计量')
const location=(g?:string,p?:string)=>(boot.value?.groups?.find(i=>i.id===g)?.name||'未分组')+' · '+(boot.value?.plots?.find(i=>i.id===p)?.name||'未指定地块')
const mine=computed(()=>inputsLabel(props.inputs,props.current.rule||activeRule(props.current.product_id,props.current.work_date)))
const theirs=computed(()=>props.current.deleted?'已删除':inputsLabel(JSON.parse(props.current.inputs_json),props.current.rule))
</script>
<template>
<div class="comparison conflict-compare">
  <div><small>后台最新 · {{current.updated_name}} · 版本 {{current.version}}</small>
    <strong>{{theirs}}</strong>
    <span v-for="a in current.allocations" :key="a.group_id+'-'+a.plot_id">{{a.group_name}} · {{a.plot_name}} · {{inputsLabel(JSON.parse(a.inputs_json),current.rule)}}</span>
    <span v-if="!current.deleted">核算工资 {{money(current.quote?.amount)}}</span>
    <span v-if="current.note&&note!==current.note">备注 {{current.note}}</span>
  </div>
  <div><small>我的输入 · {{operation}}</small><strong v-if="mode!=='MOVE'" :class="{'changed-input':mine!==theirs}">{{mine}}</strong>
    <span>{{location(group,plot)}}</span>
    <strong v-if="mode==='MOVE'" class="changed-input">→ {{location(targetGroup,targetPlot)}}</strong>
    <span v-if="note&&note!==current.note">备注 {{note}}</span>
  </div>
</div>
</template>
<style>
.conflict-compare>div{min-width:0;overflow-wrap:anywhere}.conflict-compare span{display:block}.comparison .changed-input{color:var(--warn)}
</style>
