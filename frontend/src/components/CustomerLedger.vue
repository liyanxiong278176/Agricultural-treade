<script setup lang="ts">
import {computed,ref} from 'vue'
import {money} from '../ui'
import {farmRows,type FarmRow,nameOf} from '../farm'
import BusinessDetails from './BusinessDetails.vue'
const props=defineProps<{customer:FarmRow}>()
const emit=defineEmits<{create:[kind:string]}>()
const kinds:Record<string,string>={delivery:'送货',return:'退货',receipt:'收款',refund:'退款',credit:'抵扣'}
const filter=ref('')
const lines=computed(()=>{
 const orders=farmRows.value.delivery?.filter(r=>r.customerId===props.customer.customerId)||[]
 const ids=new Set(orders.map(o=>o.id))
 return Object.keys(kinds).filter(k=>!filter.value||filter.value===k)
   .flatMap(kind=>(farmRows.value[kind]||[]).filter(row=>kind==='return'?ids.has(row.deliveryId):row.customerId===props.customer.customerId)
    .map(row=>({kind,row})))
   .sort((a,b)=>b.row.date.localeCompare(a.row.date)||String(b.row.updatedAt).localeCompare(String(a.row.updatedAt)))
})
function amount(kind:string,row:FarmRow){
 if(kind!=='delivery')return row.amount==null?'待核对':money(row.amount)
 return row.lines.some((l:FarmRow)=>l.amount==null)?'含待定价':money(row.lines.reduce((sum:number,l:FarmRow)=>sum+Number(l.amount),0))
}
</script>
<template>
  <div class="statement-head">
    <div><h3>{{nameOf('customer',customer.customerId)}}</h3>累计未收货款</div><strong>{{money(customer.unpaid)}}</strong>
  </div>
  <p>多收待处理 {{money(customer.over)}} · 待核对收款 {{money(customer.pendingReceipt)}} · 待定价 {{customer.pendingOrders}} 单</p>
  <div class="button-row">
    <button v-for="k in ['receipt','refund','credit']" :key="k" @click="emit('create',k)">{{k==='credit'?'多收抵货款':'登记'+kinds[k]}}</button>
  </div>
  <details class="breakdown"><summary>逐单对账及抵扣明细</summary><BusinessDetails :value="customer"/></details>
  <div class="segmented"><button :aria-pressed="!filter" @click="filter=''">全部流水</button><button v-for="(label,k) in kinds" :key="k" :aria-pressed="filter===k" @click="filter=String(k)">{{label}}</button></div>
  <details v-for="{row,kind} in lines" :key="kind+row.id" class="breakdown">
    <summary>{{row.date}} · {{kinds[kind]}} {{row.void?'（已作废）':''}}<strong>{{amount(kind,row)}}</strong></summary>
    <BusinessDetails :value="row"/>
  </details>
  <p v-if="!lines.length" class="muted">没有对应的流水</p>
</template>
