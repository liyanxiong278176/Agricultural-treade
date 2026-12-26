<script setup lang="ts">
import {ref,computed,watch,onBeforeUnmount} from 'vue'
import {Plus,ClipboardCheck,ArrowUpRight,NotebookPen,CloudUpload,TriangleAlert,ChevronRight,Wallet,MessageCircle,RefreshCw} from 'lucide-vue-next'
import type {Harvest} from '../types'
import type {FarmRow} from '../farm'
import type {AssistantSource} from '../assistant'
import {api,session,db,records,queue,online,reachable,localDate} from '../data'
import {askAssistant,money,quantity,errorText,refreshVersion} from '../ui'
import {rangeOf,included,dateLabel,type Span} from '../range'
import {aggregate,salesSummary,sums,harvested} from '../insights'
import PeriodPicker from './PeriodPicker.vue'
import MetricChart from './MetricChart.vue'
const props=defineProps<{month:string}>()
const emit=defineEmits<{navigate:[page:string,source?:AssistantSource];create:[];continuous:[]}>()
const admin=computed(()=>session.value?.user.role==='ADMIN')
const span=ref<Span>(rangeOf(admin.value?'本月':'今天'))
const rows=ref<Harvest[]>([]),finance=ref<Record<string,FarmRow[]>|null>(null)
const error=ref(''),salesError=ref(''),busy=ref(false),salesBusy=ref(false),cached=ref(false)
const metric=ref<'kg'|'pcs'|'earned'>('kg')
const metrics={kg:'公斤',pcs:'筐',earned:'元'}
const titles={kg:'采摘重量',pcs:'采摘筐数',earned:'核算工资'}
let version=0
async function load(){
  const id=++version,uid=session.value?.user.id
  if(!uid)return
  error.value='';salesError.value='';busy.value=true;cached.value=false
  finance.value=null;rows.value=[]
  const {from,to}=span.value
  const active=()=>version===id&&session.value?.user.id===uid
  if(admin.value&&online.value&&reachable.value){
    salesBusy.value=true
    void Promise.all(['delivery','receipt','accounts'].map(async kind=>[kind,await api<FarmRow[]>('/farm/all/'+kind)] as const))
      .then(pairs=>{if(active())finance.value=Object.fromEntries(pairs)})
      .catch(e=>{if(active())salesError.value=errorText(e)})
      .finally(()=>{if(active())salesBusy.value=false})
  }else salesBusy.value=false
  try{
    if(!online.value||!reachable.value)throw new Error(online.value?'后台未连接':'离线模式')
    const result=await api<Harvest[]>('/query/overview?'+new URLSearchParams({from,to}))
    if(active())rows.value=result
  }catch(e){
    if(!active())return
    if(!online.value||!reachable.value){
      const saved=await db.cache.get(uid+':records:'+from.slice(0,7)).catch(()=>null)
      if(!active())return
      if(from.slice(0,7)===to.slice(0,7)&&saved){
        rows.value=(saved.value as Harvest[]).filter(r=>!r.deleted&&included({from,to},r.work_date)).sort((a,b)=>String(b.updated_at).localeCompare(String(a.updated_at)))
        cached.value=true
        return
      }
    }
    error.value=errorText(e)
  }finally{if(active())busy.value=false}
}
watch([span,online,refreshVersion],load,{immediate:true})
watch(reachable,available=>{if(available&&online.value&&!busy.value&&(cached.value||error.value||salesError.value))void load()})
onBeforeUnmount(()=>{version++})
const totals=computed(()=>sums(rows.value))
const count=computed(()=>new Set(rows.value.map(r=>r.worker_id)).size)
const sales=computed(()=>finance.value?salesSummary(finance.value,span.value):null)
const salesCards=computed(()=>sales.value?[
  ['期间销售额',money(sales.value.sales),'delivery'],['期间实际收款',money(sales.value.received),'receipt'],
  ['累计未收货款',money(sales.value.unpaid),'accounts'],['客户预付',money(sales.value.over),'accounts']]:[])
const charts=computed(()=>{
  const valid=rows.value.filter(r=>!!r.quote&&!r.pricing_error)
  const value=(r:Harvest)=>sums([r])[metric.value]
  const matched=valid.filter(r=>metric.value==='earned'||harvested(r).some(part=>part.type===(metric.value==='kg'?'WEIGHT':'PIECE')))
  return {dates:aggregate(matched,r=>r.work_date,r=>r.work_date,value,true),
    products:aggregate(matched,r=>r.product_id,r=>r.product_name,value),
    workers:aggregate(valid,r=>r.worker_id,r=>r.worker_name+' · '+r.worker_code,r=>Number(r.quote!.amount))}
})
function openLedger(filter:Partial<AssistantSource>={}){
 const source={page:'records',label:'明细',scope:'采摘',...span.value,...filter}
 emit('navigate','records',{...source,month:source.from.slice(0,7)})
}
function openSales(kind:string,date?:string){
  emit('navigate','farm',{page:'farm',label:'经营概览',scope:'销售',kind,...(kind==='accounts'?{}:date?{from:date,to:date}:span.value)})
}
function quantities(row:Harvest){return harvested(row).map(p=>quantity(p.quantity)+(p.type==='WEIGHT'?' 公斤':' 筐')).join(' / ')||'待核对'}
</script>
<template>
<div class="overview">
  <div class="page-intro">
    <div><h1>{{admin?'农场概览':'今日工作台'}}</h1><p v-if="!admin" class="muted">{{localDate()}} · {{session?.user.name}}</p></div>
    <div class="button-row">
      <button v-if="admin" @click="askAssistant(['农场概览',dateLabel(span)])"><MessageCircle :size="17"/>询问经营助手</button>
      <button class="primary" @click="emit('create')"><Plus :size="18"/>记一笔采摘</button>
    </div>
  </div>
  <PeriodPicker v-if="admin" v-model="span"/>
  <div v-if="queue.length||totals.errors" class="task-alert">
    <button v-if="queue.length" @click="emit('navigate','sync')"><CloudUpload :size="18"/>本机 {{queue.length}} 项待处理，统计未必包含这些操作<ChevronRight :size="16"/></button>
    <button v-if="totals.errors" @click="openLedger({kind:'pricing'})"><TriangleAlert :size="18"/>{{totals.errors}} 笔计价异常，未计入数量和工资<ChevronRight :size="16"/></button>
  </div>
  <div v-if="busy" class="list-loading" role="status">正在汇总采摘账目…<div class="loading-line"/></div>
  <p v-else-if="error" class="notice danger" role="alert">未能读取采摘统计 · {{error}} <button @click="load">重试</button></p>
  <template v-else>
    <p v-if="cached" class="notice">仅汇总本机已下载的采摘记录，可能不完整。</p>
    <div class="harvest-kpis">
      <button class="lead-number" @click="openLedger()"><span>{{admin?'期间核算工资':'今日采摘记录'}}<ArrowUpRight :size="17"/></span><strong>{{admin?money(totals.earned):rows.length+' 笔'}}</strong></button>
      <button @click="openLedger()"><span>参与工人</span><strong>{{count}} <small>人</small></strong></button>
      <button @click="openLedger()"><span>采摘重量</span><strong>{{quantity(totals.kg)}} <small>公斤</small></strong></button>
      <button @click="openLedger()"><span>采摘筐数</span><strong>{{quantity(totals.pcs)}} <small>筐</small></strong></button>
    </div>
  </template>
  <template v-if="admin">
    <div v-if="sales" class="finance-kpis">
      <button v-for="[title,total,kind] in salesCards" :key="title" @click="openSales(kind)"><span>{{title}}<ArrowUpRight :size="15"/></span><strong>{{total}}</strong></button>
    </div>
    <p v-if="sales" class="scope-note muted">采摘量同月度工资口径，总重分配只计实际公斤。销售额按已定价送货明细汇总，未扣退货。收款按实收日统计，未收和多收为累计余额。{{sales.pending?'另有 '+sales.pending+' 单含待定价明细。':''}}</p>
    <p v-else-if="salesBusy" class="muted" role="status">正在读取销售与货款…</p>
    <p v-else class="notice">销售统计暂不可用 · {{salesError||'请联网查看'}} <button v-if="online" class="compact" @click="load">重试</button></p>
  </template>
  <nav class="quick-routes" aria-label="常用操作">
    <button @click="emit('continuous')"><NotebookPen :size="19"/>连续录入</button>
    <button @click="emit('navigate','daily')"><ClipboardCheck :size="19"/>每日核对</button>
    <button v-if="admin" @click="emit('navigate','payroll')"><Wallet :size="19"/>月度工资</button>
    <button v-else @click="emit('navigate','sync')"><CloudUpload :size="19"/>同步中心</button>
  </nav>
  <template v-if="admin&&!busy&&(rows.length||sales?.trend.length)">
    <div class="chart-picker"><h2>采摘分析</h2>
      <div class="segmented"><button v-for="(label,k) in titles" :key="k" :aria-pressed="metric===k" @click="metric=k">{{label}}</button></div>
    </div>
    <div class="insight-grid">
      <template v-if="!error">
        <MetricChart :type="metric==='earned'?'line':'bar'" :title="'每日'+titles[metric]" :unit="metrics[metric]" :points="charts.dates" @select="day=>openLedger({from:day,to:day})"/>
        <MetricChart type="rank" :title="'产品'+titles[metric]+'排行'" :unit="metrics[metric]" :points="charts.products" @select="id=>openLedger({productId:id})"/>
      </template>
      <MetricChart v-if="sales" type="line" title="每日销售金额" unit="元" :points="sales.trend" @select="openSales('delivery',$event)"/>
      <MetricChart v-if="!error" type="rank" title="工人工资排行" unit="元" :points="charts.workers" @select="id=>openLedger({workerId:id})"/>
    </div>
  </template>
  <section v-if="!busy&&!error" class="panel recent-records">
    <div class="section-title"><h2>最近采摘 <small class="muted">共 {{rows.length}} 笔</small></h2><button class="link-button" @click="openLedger()">查看全部 <ArrowUpRight :size="16"/></button></div>
    <button v-for="r in rows.slice(0,6)" :key="r.id" class="recent-line" @click="openLedger({recordId:r.id,workerId:r.worker_id,from:r.work_date,to:r.work_date})">
      <div><strong>{{r.worker_name}}</strong><small>{{r.worker_code}}</small></div>
      <span>{{r.work_date.slice(5)}} · {{r.period==='AM'?'上午':r.period==='FD'?'全天':'下午'}}</span>
      <span>{{r.product_name}}</span><strong>{{quantities(r)}}</strong><span class="amount">{{r.quote?money(r.quote.amount):'待核对'}}</span>
    </button>
    <p v-if="!rows.length" class="empty">{{cached?'本机没有此范围的采摘记录':'所选日期暂无采摘记录'}} <button class="link-button" @click="emit('create')">记一笔采摘</button></p>
  </section>
</div>
</template>
