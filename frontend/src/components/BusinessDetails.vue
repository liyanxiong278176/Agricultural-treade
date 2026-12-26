<script setup lang="ts">
import {computed} from 'vue'
import {nameOf,farmRows} from '../farm'
import {boot} from '../data'
defineOptions({name:'BusinessDetails'})
const props=defineProps<{value:any}>()
const labels:Record<string,string>={name:'名称',code:'编号',date:'实际日期',start:'种植日期',end:'结束日期',noSpray:'明确未施药',area:'实际面积',note:'备注',type:'农事类型',description:'操作内容',operator:'实际操作人',cost:'已登记成本（元）',category:'费用类别',amount:'金额（元）',allocations:'分配明细',batchId:'种植批次',plotId:'地块',productId:'产品',customerId:'客户',customerName:'客户名称',deliveryId:'送货单',lotId:'采收批次',stockUnit:'实际货量单位',stockQty:'实际取走数量',saleUnit:'销售单位',saleQty:'销售计价数量',price:'销售单价',lines:'明细',quantity:'数量',reason:'原因',disposition:'退货核对结果',method:'收退款方式',pending:'待定价／待核对',void:'已作废',active:'启用',phone:'电话',contact:'联系人',address:'收货地址',drugs:'药品明细',unit:'用量单位',days:'安全间隔（天）',labor:'采摘人工成本（元）',other:'其他生产费用（元）',sales:'销售金额（元）',difference:'销售减已登记成本差额（元）',kg:'公斤',piece:'筐',perKg:'每公斤已登记成本（元）',unpaid:'未收货款（元）',over:'多收待处理（元）',received:'实际收款（元）',refunded:'实际退款（元）',returns:'退货金额（元）',pendingReceipt:'待核对收款（元）',orders:'送货对账',returnAmount:'退货调整（元）',due:'调整后应收（元）',paid:'已抵货款（元）',pendingOrders:'待定价送货单数',financialConflict:'收退款需核对',paused:'暂停送货',resolution:'处理说明',sourceName:'采摘来源',plotName:'地块名称',productName:'产品名称',harvests:'采摘记录',harvestKg:'实际采摘公斤',harvestPiece:'实际采摘筐数',shortage:'数量短缺',activities:'生产履历',deliveries:'送货去向',losses:'损耗',lot:'采收批次',batch:'种植档案',context:'核对依据',title:'事项',median:'近期数量中位数',sampleCount:'比较样本数',worker_name:'工人',work_date:'采摘日期',period:'时段',notice:'统计范围说明',updatedAt:'最近更新',version:'版本',photos:'现场照片',ruleVersion:'适用计费规则',effective_date:'生效日期',end_date:'适用结束日期',revision:'规则版本',change_reason:'规则调整原因'}
Object.assign(labels,{worker_code:'工号',product_id:'产品',plot_id:'地块',customer_id:'客户',reviewed:'已核对无误',dismissible:'可确认核对',allocationMode:'货款分配方式',remaining:'剩余数量',created_at:'创建时间'})
const excluded=new Set(['batch','batchId','activities','drugs','photos','cost','other','difference','perKg'])
const known=(key:string)=>!!labels[key]&&!excluded.has(key)
const object=(value:any)=>value!==null&&typeof value==='object'
const entries=computed(()=>object(props.value)&&!Array.isArray(props.value)?Object.entries(props.value).filter(([key,value])=>known(key)&&value!==undefined):[])
const fields=computed(()=>entries.value.filter(([,value])=>!object(value)))
const sections=computed(()=>entries.value.filter(([,value])=>object(value)))
const columns=computed(()=>{
  const keys=new Set<string>()
  if(Array.isArray(props.value))for(const row of props.value)if(object(row)&&!Array.isArray(row))for(const key of Object.keys(row))if(known(key))keys.add(key)
  return [...keys]
})
function sourceName(id:string){const source=farmRows.value.lots?.find(row=>row.id===id);return source?`${source.date} · ${source.sourceName}`:id||'—'}
function display(k:string,v:any){
  if(v===null||v===undefined||v==='')return ['price','amount'].includes(k)&&v===null?'待定价':'—'
  if(k==='plotId'||k==='plot_id')return boot.value?.plots?.find(p=>p.id===v)?.name||v
  if(k==='productId'||k==='product_id')return boot.value?.products?.find(p=>p.id===v)?.name||v
  if(k==='customerId'||k==='customer_id')return nameOf('customer',v)
  if(k==='lotId')return sourceName(v)
  if(k==='deliveryId')return farmRows.value.delivery?.find(row=>row.id===v)?.code||v
  if(typeof v==='boolean')return v?'是':'否'
  return ({kg:'公斤',jin:'斤',g:'克',piece:'筐',GOOD:'可再次送货',LOSS:'损耗',PENDING:'待核对',AM:'上午',PM:'下午',FD:'全天',AUTO:'按旧账优先',MANUAL:'手动分配'} as Record<string,string>)[String(v)]||v
}
</script>
<template>
  <div class="business-details business-tables">
    <div v-if="Array.isArray(value)" class="table-wrap business-table-wrap">
      <table v-if="columns.length">
        <caption class="sr-only">业务明细列表</caption>
        <thead><tr><th scope="col">序号</th><th v-for="key in columns" :key="key" scope="col">{{labels[key]}}</th></tr></thead>
        <tbody><tr v-for="(row,i) in value" :key="row.id||i"><td>{{i+1}}</td><td v-for="key in columns" :key="key"><BusinessDetails v-if="object(row[key])" :value="row[key]"/><span v-else>{{display(key,row[key])}}</span></td></tr></tbody>
      </table>
      <table v-else><thead><tr><th scope="col">序号</th><th scope="col">内容</th></tr></thead><tbody><tr v-for="(row,i) in value" :key="i"><td>{{i+1}}</td><td><BusinessDetails v-if="object(row)" :value="row"/><span v-else>{{row??'—'}}</span></td></tr><tr v-if="!value.length"><td colspan="2" class="detail-empty">暂无记录</td></tr></tbody></table>
    </div>
    <template v-else-if="object(value)">
      <div v-if="fields.length" class="table-wrap business-table-wrap"><table class="detail-fields"><caption class="sr-only">业务基本信息</caption><thead><tr><th scope="col">项目</th><th scope="col">内容</th></tr></thead><tbody><tr v-for="[key,item] in fields" :key="key"><th scope="row">{{labels[key]}}</th><td>{{display(key,item)}}</td></tr></tbody></table></div>
      <section v-for="[key,item] in sections" :key="key" class="detail-section"><h3>{{labels[key]}}</h3><BusinessDetails :value="item"/></section>
      <p v-if="!entries.length" class="detail-empty">暂无可展示的业务信息</p>
    </template>
    <span v-else>{{value??'—'}}</span>
  </div>
</template>
<style scoped>
.business-tables{min-width:0}.business-table-wrap{max-width:100%;overflow:auto;border:1px solid var(--line,#dce6e0);border-radius:8px}.business-tables table{width:100%;border-collapse:collapse;font-size:13px}.business-tables th,.business-tables td{padding:12px 14px;text-align:left;vertical-align:top;line-height:1.7;white-space:normal;overflow-wrap:anywhere;min-width:100px;border-bottom:1px solid var(--line,#dce6e0)}.business-tables thead th{background:#f4f7f5;font-weight:600;white-space:nowrap}.business-tables tbody tr:last-child>th,.business-tables tbody tr:last-child>td{border-bottom:0}.detail-fields>tbody>tr>th{width:190px;min-width:130px;background:#fafcfb;color:var(--muted,#62746c);font-weight:500}.detail-section{margin-top:20px}.detail-section>h3{margin:0 0 10px;font-size:15px}.detail-empty{padding:16px;color:var(--muted,#62746c)}@media(max-width:600px){.business-tables th,.business-tables td{padding:10px 12px}.detail-fields>tbody>tr>th{width:125px;min-width:100px}}@media print{.business-table-wrap{overflow:visible;border-radius:0}.business-tables th,.business-tables td{min-width:0;border:1px solid #777;padding:5px;color:#000}.business-tables thead{display:table-header-group}.business-tables tr{break-inside:avoid}}
</style>
