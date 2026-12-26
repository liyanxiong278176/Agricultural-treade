<script setup lang="ts">
import {matchesWorkerRow,workerDirectory} from '../workerSearch'
import {ref,computed,watch} from 'vue'
import {Plus,Search,Sun,Sunset,CloudUpload,MessageCircle,SlidersHorizontal} from 'lucide-vue-next'
import {session,records,queue,boot,online,reachable,localDate,db} from '../data'
import {rangeOf,wholeMonth,included,dateLabel,type Span} from '../range'
import type {Harvest} from '../types'
import type {AssistantSource} from '../assistant'
import {askAssistant,money,refreshVersion} from '../ui'
import DataList from './DataList.vue'
import RecordActions from './RecordActions.vue'
import PeriodPicker from './PeriodPicker.vue'
const props=defineProps<{source?:AssistantSource;operating?:string|null;blockedDelete:(r:Harvest)=>string;canRestore:(r:Harvest)=>boolean;recent?:string}>()
const emit=defineEmits<{create:[];continuous:[];edit:[r:Harvest,mode:'ADD'|'MOVE'|'CORRECT'];evidence:[r:Harvest];history:[r:Harvest];operate:[r:Harvest,action:'DELETE'|'RESTORE'];sync:[]}>()
const isAdmin=computed(()=>session.value?.user.role==='ADMIN')
const span=ref<Span>(rangeOf(isAdmin.value?'本月':'今天'))
const fromDate=computed(()=>span.value.from),toDate=computed(()=>span.value.to)
const query=ref(''),period=ref('ALL'),showDeleted=ref(false),filterGroup=ref('*'),filterProduct=ref(''),workerId=ref(''),recordId=ref(''),pricing=ref(false)
const ledgerList=ref<InstanceType<typeof DataList>>(),moreFilters=ref(false),fullLedgerTable=ref(false)
const advancedCount=computed(()=>Number(filterGroup.value!=='*')+Number(!!filterProduct.value)+Number(showDeleted.value)+Number(!!workerId.value)+Number(pricing.value)+Number(!!recordId.value))
const advancedSummary=computed(()=>[filterGroup.value!=='*'?(boot.value?.groups?.find(g=>g.id===filterGroup.value)?.name||'未分组'):'',boot.value?.products.find(p=>p.id===filterProduct.value)?.name,showDeleted.value?'含已删除':'',workerId.value?boot.value?.workers.find(w=>w.id===workerId.value)?.name:'',pricing.value?'计价异常':'',recordId.value?'指定记录':''].filter(Boolean).join(' · '))
function resetLedgerFilters(){query.value='';period.value='ALL';filterGroup.value='*';filterProduct.value='';showDeleted.value=false;recordId.value='';workerId.value='';pricing.value=false}
watch(()=>props.source,source=>{
 if(!source)return
 resetLedgerFilters()
 const month=wholeMonth(source.month)
 span.value={from:source.from||source.date||month.from,to:source.to||source.date||month.to}
 query.value=source.search||'';filterProduct.value=source.productId||'';workerId.value=source.workerId||'';recordId.value=source.recordId||'';pricing.value=source.kind==='pricing'
},{immediate:true})
watch(span,()=>{recordId.value=''},{flush:'sync'})
const params=computed(()=>({month:fromDate.value.slice(0,7),range:true,q:query.value,from:fromDate.value,to:toDate.value,productId:filterProduct.value,period:period.value==='ALL'?'':period.value,groupId:filterGroup.value,deleted:showDeleted.value,workerId:workerId.value,recordId:recordId.value,pricing:pricing.value}))
const localRows=computed(()=>queue.value.filter(q=>included(span.value,q.operation.workDate)))
const cached=ref<Harvest[]>([])
watch([span,refreshVersion,records,online,reachable],async(_v,_old,onCleanup)=>{
  let stale=false;onCleanup(()=>stale=true)
  const uid=session.value?.user.id
  if(!uid)return
  const prefix=uid+':records:'
  const saved=await db.cache.where('key').between(prefix+fromDate.value.slice(0,7),prefix+toDate.value.slice(0,7),true,true).toArray().catch(()=>[])
  if(!stale&&uid===session.value?.user.id)cached.value=saved.flatMap(s=>s.value as Harvest[])
},{immediate:true})
const visible=computed(()=>cached.value.filter(r=>(!workerId.value||r.worker_id===workerId.value)&&(!recordId.value||r.id===recordId.value)&&(!pricing.value||!!r.pricing_error)&&(showDeleted.value||!r.deleted)&&(filterGroup.value==='*'||(r.groups?.length?r.groups.some(g=>g.group_id===filterGroup.value):filterGroup.value===''))&&(!fromDate.value||r.work_date>=fromDate.value)&&(!toDate.value||r.work_date<=toDate.value)&&(!filterProduct.value||r.product_id===filterProduct.value)&&(period.value==='ALL'||r.period===period.value)&&(matchesWorkerRow(r.worker_id,r.worker_code,r.worker_name,undefined,query.value)||r.product_name.toLowerCase().includes(query.value.trim().toLowerCase()))))
function quantitySummary(r:Harvest){return r.quote?.parts.map(p=>p.quantity+' '+(p.type==='PIECE'?'筐':'公斤')+(r.quote!.parts.length>1?'（'+p.label+'）':'')).join(' / ')||'工作量待核对'}
</script>
<template>
  <div class="page-intro ledger-intro">
    <h1>采摘账本</h1>
    <div class="button-row">
      <button class="icon-button" aria-label="询问经营助手" title="询问经营助手" @click="askAssistant(['采摘账本',dateLabel(span),advancedSummary,query,period==='AM'?'上午':period==='PM'?'下午':period==='FD'?'全天':''])"><MessageCircle :size="17"/></button>
      <button @click="emit('continuous')" title="Alt+C">连续录入</button>
      <button class="primary" @click="emit('create')" title="Alt+N"><Plus :size="18"/>记一笔采摘</button>
    </div>
  </div>
  <PeriodPicker v-model="span" yesterday/>
  <div class="ledger-toolbar new-toolbar">
    <label class="search-box"><Search :size="18"/><input v-model="query" type="search" placeholder="姓名、工号、电话、默认班组或产品" aria-label="搜索采摘记录" @keydown.enter="ledgerList?.reload()"/></label>
    <div class="segmented"><button v-for="(name,k) in {ALL:'全部',AM:'上午',PM:'下午',FD:'全天'}" :key="k" :aria-pressed="period===k" @click="period=k">{{name}}</button></div>
    <button class="filters-trigger" :aria-expanded="moreFilters" @click="moreFilters=!moreFilters"><SlidersHorizontal :size="16"/>筛选{{advancedCount?' ('+advancedCount+')':''}}</button>
    <div class="advanced-filters" :class="{'filters-open':moreFilters}">
      <label>作业班组<select v-model="filterGroup"><option value="*">全部班组</option><option value="">未分组</option><option v-for="g in boot?.groups" :key="g.id" :value="g.id">{{g.name}}</option></select></label>
      <label>产品<select v-model="filterProduct"><option value="">全部产品</option><option v-for="p in boot?.products" :key="p.id" :value="p.id">{{p.name}}</option></select></label>
      <label class="check-label"><input v-model="showDeleted" type="checkbox"/>含已删除</label>
      <button class="compact" @click="resetLedgerFilters">清除筛选</button>
    </div>
    <p v-if="advancedCount" class="filter-summary">{{advancedSummary}} <button class="link-button" @click="resetLedgerFilters">清除</button></p>
  </div>
  <div class="mobile-view-switch no-print"><button :aria-pressed="!fullLedgerTable" @click="fullLedgerTable=false">采摘摘要</button><button :aria-pressed="fullLedgerTable" @click="fullLedgerTable=true">完整表格</button></div>
  <div v-if="localRows.length" class="notice"><CloudUpload :size="18"/> 本机还有 {{localRows.length}} 项操作待处理，以下账本尚未全部包含。<button class="compact" @click="emit('sync')">查看本机记录</button></div>
  <DataList ref="ledgerList" endpoint="/query/records" :params="params" :rows="visible" :refresh-key="refreshVersion" :show-search="false" scope="采摘账本">
    <template #default="{items}"><div class="mobile-summary no-print" :class="{'summary-hidden':fullLedgerTable}"><article v-for="r in items" :key="r.id" class="summary-card" :class="{deleted:r.deleted,'recently-saved':r.id===recent}"><header><div><strong>{{r.worker_name}}</strong><small>{{r.worker_code}} · 默认班组 {{(r.group_name===undefined?workerDirectory.get(r.worker_id)?.group_name:r.group_name)||'未分组'}} · {{r.work_date}} {{r.period==='AM'?'上午':r.period==='FD'?'全天':'下午'}}</small></div><span class="tag" :class="r.deleted?'neutral':r.pricing_error?'error':r.settled?'info':'neutral'">{{r.deleted?'已删除':r.pricing_error?'计价异常':r.settled?'历史存档':'已入账'}}</span></header><p><strong>{{r.product_name}}</strong><span class="amount">{{r.pricing_error?'待核对':money(r.quote?.amount)}}</span></p><p class="summary-quantity">{{quantitySummary(r)}}</p><details v-if="r.allocations?.length||r.note"><summary>查看班组、地块及备注</summary><p v-for="a in r.allocations" :key="JSON.stringify([a.group_id,a.plot_id])">{{a.group_name}} · {{a.plot_name}}</p><p v-if="r.note">{{r.note}}</p></details><RecordActions :record="r" :can-delete="!blockedDelete(r)" :can-restore="canRestore(r)" :blocked-reason="blockedDelete(r)" :busy="!!props.operating||queue.some(q=>q.operation.recordId===r.id)" @increase="emit('edit',r,'ADD')" @correct="emit('edit',r,'CORRECT')" @move="emit('edit',r,'MOVE')" @evidence="emit('evidence',r)" @history="emit('history',r)" @remove="emit('operate',r,'DELETE')" @restore="emit('operate',r,'RESTORE')"/></article></div><section class="panel table-wrap ledger-table responsive-data-table" :class="{'show-full-table':fullLedgerTable}"><table><thead><tr><th>工人 / 工号</th><th>采摘日期</th><th>时段</th><th>产品</th><th>工作量</th><th class="numeric">核算工资</th><th>最近修改</th><th>状态</th><th>操作</th></tr></thead><tbody><tr v-for="r in items" :key="r.id" :class="{deleted:r.deleted,'recently-saved':r.id===recent}"><td><strong>{{r.worker_name}}</strong><small>{{r.worker_code}} · 默认班组 {{(r.group_name===undefined?workerDirectory.get(r.worker_id)?.group_name:r.group_name)||'未分组'}}</small></td><td>{{r.work_date}}<small v-if="r.note" :title="r.note" class="note-preview">{{r.note}}</small></td><td><span class="period-label"><Sun v-if="r.period==='AM'" :size="15"/><Sunset v-else :size="15"/>{{r.period==='AM'?'上午':r.period==='FD'?'全天':'下午'}}</span></td><td>{{r.product_name}}<template v-if="!r.allocations?.length"><small v-for="g in r.groups" :key="g.group_id">{{g.group_name}}</small><small v-if="!r.groups?.length">未分组</small></template><small v-for="a in r.allocations" :key="JSON.stringify([a.group_id,a.plot_id])">{{a.group_name}} · {{a.plot_name}}</small></td><td class="numeric"><template v-if="r.quote?.parts.length"><span v-for="(p,i) in r.quote.parts" :key="i" class="quantity-line">{{p.quantity}} {{p.type==='PIECE'?'筐':'公斤'}}<small v-if="r.quote.parts.length>1">{{p.label}}</small></span></template><span v-else>—</span></td><td class="numeric amount">{{r.pricing_error?'待核对':money(r.quote?.amount)}}</td><td>{{r.updated_name}}<small>版本 {{r.version}}</small></td><td><span class="tag" :class="r.deleted?'neutral':r.pricing_error?'error':r.settled?'info':'neutral'">{{r.deleted?'已删除':r.pricing_error?'计价异常':r.settled?'历史存档':'已入账'}}</span></td><td><RecordActions :record="r" :can-delete="!blockedDelete(r)" :can-restore="canRestore(r)" :blocked-reason="blockedDelete(r)" :busy="!!props.operating||queue.some(q=>q.operation.recordId===r.id)" @increase="emit('edit',r,'ADD')" @correct="emit('edit',r,'CORRECT')" @move="emit('edit',r,'MOVE')" @evidence="emit('evidence',r)" @history="emit('history',r)" @remove="emit('operate',r,'DELETE')" @restore="emit('operate',r,'RESTORE')"/></td></tr></tbody></table></section></template>
    <template #empty><p>{{query||advancedCount||period!=='ALL'?'没有符合条件的采摘记录':dateLabel(span)+' 暂无采摘记录'}}</p>
      <div class="button-row"><button v-if="query||advancedCount||period!=='ALL'" @click="resetLedgerFilters">清除筛选</button><button @click="emit('create')">记一笔采摘</button></div>
    </template>
  </DataList>
</template>
<style>
.new-toolbar{display:flex;align-items:center;gap:10px;flex-wrap:wrap}
.new-toolbar .search-box{flex:1 1 195px;min-width:0}
.new-toolbar .advanced-filters{display:flex;align-items:end;gap:12px;flex-wrap:wrap}
.new-toolbar .advanced-filters label{margin:0}
.new-toolbar .filters-trigger{display:none}
.new-toolbar .filter-summary{flex:1 0 100%;margin:0}
@media screen and (max-width:1100px){
  .new-toolbar .filters-trigger{display:inline-flex}
  .new-toolbar .advanced-filters{display:none;flex-basis:100%}
  .new-toolbar .advanced-filters.filters-open{display:flex}
}
@media screen and (max-width:600px){
  .workspace .ledger-intro h1{display:none}
  .workspace .ledger-intro .button-row{width:100%;justify-content:space-between}
  .workspace .ledger-intro .button-row .primary{flex:1}
  .ledger-toolbar.new-toolbar{display:grid;grid-template-columns:1fr auto;padding:10px;margin-bottom:8px;gap:6px}
  .new-toolbar .search-box{grid-column:1/-1}
  .new-toolbar .segmented button{flex:auto;padding-inline:3px!important}
  .new-toolbar .advanced-filters,.new-toolbar .filter-summary{grid-column:1/-1}
  .mobile-view-switch{margin:6px 0}
  .summary-card .summary-quantity{font-size:var(--body-size);margin:5px 0}
}
</style>
