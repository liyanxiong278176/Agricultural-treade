<script setup lang="ts">
import {ref} from 'vue'
import {boot} from '../data'
import {askAssistant,quantity,money} from '../ui'
import DataList from './DataList.vue'
defineProps<{month:string}>()
const full=ref(false)
function unitCost(s:{amount:number;weightOnly:boolean;pieceOnly:boolean;kg:number;pieces:number}){
  if(s.amount==null)return '—'
  if(s.weightOnly&&s.kg>0)return (s.amount/s.kg).toFixed(4)+' 元/公斤'
  if(s.pieceOnly&&s.pieces>0)return (s.amount/s.pieces).toFixed(4)+' 元/筐'
  return '—（数量分别统计）'
}
const tick=ref(0),plotId=ref('*'),productId=ref(''),search=ref('')
</script>
<template><div class="page-intro"><div><p class="eyebrow">数量有归属，成本可对照</p><h1>地块人工成本</h1><p class="muted">{{month}} · 按当前核算工资分摊。</p></div><div class="button-row"><button @click="askAssistant(['地块人工成本',month,boot?.plots?.find(p=>p.id===plotId)?.name||'',boot?.products.find(p=>p.id===productId)?.name||'',search])">询问经营助手</button><button @click="tick++">刷新成本</button></div></div><p class="notice">各棚成本合计等于对应采摘工资。公斤与筐分别统计，未指定地块单独列示。</p>
<div class="list-query"><label>查询关键字<input v-model="search" aria-label="成本查询" placeholder="地块或产品名称"/></label><label>地块<select v-model="plotId"><option value="*">全部地块</option><option value="">未指定地块</option><option v-for="p in boot?.plots" :key="p.id" :value="p.id">{{p.name}}</option></select></label><label>产品<select v-model="productId"><option value="">全部产品</option><option v-for="p in boot?.products" :key="p.id" :value="p.id">{{p.name}}</option></select></label><button @click="tick++">查询</button><button @click="plotId='*';productId='';search=''">重置</button></div>
<div class="mobile-view-switch no-print">
  <button :aria-pressed="!full" @click="full=false">成本摘要</button>
  <button :aria-pressed="full" @click="full=true">完整表格</button>
</div>
<DataList endpoint="/query/plot-costs" :params="{month,plotId,productId,q:search}" :refresh-key="tick" :show-search="false" scope="地块人工成本" v-slot="{items}">
<div class="mobile-summary no-print" :class="{'summary-hidden':full}">
  <article class="summary-card" v-for="(s,i) in items" :key="i">
    <header><strong>{{s.plot}} · {{s.product}}</strong><span class="amount">{{money(s.amount)}}</span></header>
    <p>计重 {{quantity(s.kg)}} 公斤 · 计件 {{quantity(s.pieces)}} 筐</p>
    <small>单位采摘人工成本 {{unitCost(s)}}</small>
  </article>
</div>
<section class="panel table-wrap responsive-data-table" :class="{'show-full-table':full}"><table><thead><tr><th>地块 / 大棚</th><th>产品</th><th class="numeric">计重 / 公斤</th><th class="numeric">计件 / 筐</th><th class="numeric">采摘人工成本 / 元</th><th class="numeric">单位采摘人工成本</th></tr></thead>
<tbody><tr v-for="(s,i) in items" :key="i">
  <td>{{s.plot}}</td><td>{{s.product}}</td>
  <td class="numeric">{{quantity(s.kg)}}</td><td class="numeric">{{quantity(s.pieces)}}</td>
  <td class="numeric">{{money(s.amount)}}</td><td class="numeric">{{unitCost(s)}}</td>
</tr></tbody></table></section></DataList></template>
