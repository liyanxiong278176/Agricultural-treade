<script setup lang="ts">
import {computed} from 'vue'
import {farmRows,nameOf,type FarmRow} from '../farm'
import {boot} from '../data'
import {money} from '../ui'
import {aggregate,salesSummary} from '../insights'
import type {Span} from '../range'
import PeriodPicker from './PeriodPicker.vue'
import MetricChart from './MetricChart.vue'
const range=defineModel<Span>({required:true})
const emit=defineEmits<{create:[kind:string];open:[kind:string,date?:string,product?:string];account:[r:FarmRow];detail:[r:FarmRow]}>()
const totals=computed(()=>salesSummary(farmRows.value,range.value))
const unpaid=computed(()=>aggregate(farmRows.value.accounts.filter(a=>a.unpaid>0),a=>a.customerId,a=>nameOf('customer',a.customerId),a=>Number(a.unpaid)))
const byProduct=computed(()=>{
  const products=new Map(boot.value?.products.map(p=>[p.id,p.name]))
  const lots=new Map(farmRows.value.lots.map(l=>[l.id,l.productId]))
  return aggregate<FarmRow>(totals.value.priced,l=>lots.get(l.lotId)||'',l=>products.get(lots.get(l.lotId))||'未指定产品',l=>Number(l.amount)).filter(p=>p.value>0)
})
const recent=computed(()=>[...totals.value.orders].sort((a,b)=>b.date.localeCompare(a.date)||String(b.updatedAt).localeCompare(String(a.updatedAt))).slice(0,6))
</script>
<template>
<div class="no-print">
  <PeriodPicker v-model="range"/>
  <div class="finance-kpis">
    <button @click="emit('open','delivery')"><span>期间销售额</span><strong>{{money(totals.sales)}}</strong></button>
    <button @click="emit('open','receipt')"><span>期间实际收款</span><strong>{{money(totals.received)}}</strong></button>
    <button @click="emit('open','accounts')"><span>累计未收货款</span><strong>{{money(totals.unpaid)}}</strong></button>
    <button @click="emit('open','accounts')"><span>客户预付</span><strong>{{money(totals.over)}}</strong></button>
  </div>
  <p class="muted scope-note">期间 {{totals.orders.length}} 笔有效送货，{{totals.pending}} 笔含待定价明细。销售额统计已定价部分，未扣退货。实际收款按收款日期统计，未收和多收为累计余额。</p>
  <div class="quick-routes">
    <button @click="emit('create','delivery')">＋ 新增送货</button>
    <button @click="emit('create','receipt')">登记收款</button>
    <button @click="emit('create','return')">登记退货</button>
    <button @click="emit('open','accounts')">客户对账</button>
  </div>
  <div class="insight-grid">
    <MetricChart type="line" title="销售金额趋势" unit="元" :points="totals.trend" @select="emit('open','delivery',$event)"/>
    <MetricChart type="rank" title="客户累计未收货款" unit="元" :points="unpaid" @select="id=>emit('account',{id})"/>
    <MetricChart type="pie" title="产品销售占比" unit="元" :points="byProduct" @select="id=>emit('open','delivery',undefined,id)"/>
    <div class="panel"><div class="section-title"><h2>最近送货</h2><button class="link-button" @click="emit('open','delivery')">查看全部</button></div>
      <button v-for="o in recent" :key="o.id" class="order-preview" @click="emit('detail',o)">
        <span>{{nameOf('customer',o.customerId)}} <small>{{o.date}}</small></span>
        <strong>{{o.lines.some((l:FarmRow)=>l.amount==null)?'含待定价':money(o.lines.reduce((s:number,l:FarmRow)=>s+Number(l.amount),0))}}</strong>
      </button>
      <p v-if="!recent.length" class="empty">所选日期暂无有效送货</p>
    </div>
  </div>
</div>
</template>
<style>
.app-layout .order-preview{display:flex;justify-content:space-between;padding:8px 0;border:0;border-radius:0;align-items:center;width:100%;border-bottom:1px solid var(--line);background:transparent;color:var(--ink);text-align:left}
.order-preview small{display:block;color:var(--muted)}
.order-preview strong{color:var(--green)}
</style>
