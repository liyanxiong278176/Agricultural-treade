<script setup lang="ts">
import {computed,nextTick,onBeforeUnmount,onMounted,ref,watch} from 'vue'
import {Download,Printer,MessageCircle,X} from 'lucide-vue-next'
import {api,HttpError,online,queue,reachable,session} from '../data'
import type {Payroll,PayrollReport,PayWorker} from '../types'
import DataList from './DataList.vue'
import {askAssistant,quantity,refreshVersion,ask} from '../ui'
import PayrollComparison from './PayrollComparison.vue'
import PayrollSignoffTable from './PayrollSignoffTable.vue'
import WageEvidence from './WageEvidence.vue'

const month=defineModel<string>('month',{required:true})
const emit=defineEmits<{issued:[]}>()
const evidenceWorker=ref(''),query=ref(''),tick=ref(0),error=ref(''),busy=ref(false)
const summary=ref<{earned:number}|null>(null),matchedCount=ref(0),exporting=ref(false)
const draft=ref<Payroll|null>(null),printReport=ref<PayrollReport|null>(null)
const reportId=ref(''),tab=ref('工资明细'),fullTable=ref(false),snapshot=ref('')
const overall=ref<{count:number;earned:number;weightKg:number;pieces:number}|null>(null)
const previous=ref<PayrollReport|null>(null),viewing=ref<PayrollReport|null>(null)
const issuedUnknown=ref(false)
watch([online,reachable],()=>{summary.value=null;overall.value=null})
watch(tab,()=>{snapshot.value='';query.value='';summary.value=null})
watch(refreshVersion,()=>tick.value++)
async function viewReport(id:string){
 if(busy.value)return
 busy.value=true;error.value=''
 try{
   const report=await api<PayrollReport>('/payroll/reports/'+id)
   if(month.value===report.month)viewing.value=report
 }catch(e){error.value=(e as Error).message}finally{busy.value=false}
}
async function closeDraft(){
 if(busy.value)return
 if(issuedUnknown.value&&!await ask({title:'出表结果尚未确认',detail:'请优先重试原请求，或关闭后先查看核对表版本，避免重复出表。',action:'关闭并查看版本',cancel:'继续核对'}))return
 draft.value=null
 if(issuedUnknown.value){tab.value='核对表版本';tick.value++}
 issuedUnknown.value=false
}
const params=computed(()=>({month:month.value,q:query.value}))
const owner=computed(()=>session.value?.user.role==='ADMIN')
const pending=computed(()=>queue.value.some(item=>item.operation.workDate.startsWith(month.value)))
const money=(value:number)=>value==null||!Number.isFinite(Number(value))?'—':Number(value).toLocaleString('zh-CN',{minimumFractionDigits:2,maximumFractionDigits:2})
const ready=computed(()=>online.value&&reachable.value&&!pending.value)

watch(month,()=>{
  draft.value=null
  evidenceWorker.value='';overall.value=null;viewing.value=null;snapshot.value=''
  error.value=''
  summary.value=null
})
watch(params,()=>{summary.value=null;matchedCount.value=0},{flush:'sync'})
function selectMonth(event:Event){
  const input=event.target as HTMLInputElement
  if(input.value&&input.validity.valid)month.value=input.value
  else input.value=month.value
}
function afterPrint(){printReport.value=null}
onMounted(()=>window.addEventListener('afterprint',afterPrint))
onBeforeUnmount(()=>window.removeEventListener('afterprint',afterPrint))

async function review(){
  if(!ready.value||busy.value)return

  const selectedMonth=month.value
  error.value=''
  busy.value=true
  try{
    const result=await api<Payroll>('/payroll?'+new URLSearchParams({month:selectedMonth}))
    if(month.value!==selectedMonth){return}
    if(!result.workers.length)throw new Error('该月没有可出表的采摘工资记录')
    const history=await api<{items:{id:string}[]}>('/query/payroll-reports?month='+selectedMonth+'&size=1')
    const prior=history.items[0]?await api<PayrollReport>('/payroll/reports/'+history.items[0].id):null
    if(month.value!==selectedMonth||!ready.value){return}
    previous.value=prior
    issuedUnknown.value=false
    draft.value=result
    reportId.value=crypto.randomUUID()

  }catch(e){if(month.value===selectedMonth)error.value=(e as Error).message}finally{busy.value=false}
}
async function issue(){
  const current=draft.value
  if(!current||!ready.value||busy.value)return

  busy.value=true
  error.value=''
  try{
    const report=await api<PayrollReport>('/payroll/reports',{
      method:'POST',body:JSON.stringify({id:reportId.value,month:current.month,fingerprint:current.fingerprint})
    })
    if(month.value!==report.month)return
    draft.value=null
    printReport.value=report
    tick.value++
    await nextTick()
    requestAnimationFrame(()=>window.print())
    emit('issued')

  }catch(e){

    error.value=(e as Error).message
    if(e instanceof HttpError&&e.status===409){draft.value=null;issuedUnknown.value=false}
    else if(!(e instanceof HttpError)||e.status>=500){issuedUnknown.value=true;error.value='出表结果尚未确认。请联网后确认原请求，避免重复生成。'}
  }finally{busy.value=false}
}
async function exportExcel(){
  if(exporting.value||!summary.value||!matchedCount.value||!online.value||!reachable.value)return
  const scope=query.value.trim()?'筛选-'+matchedCount.value+'人':'全员'
  exporting.value=true
  const selectedMonth=month.value
  error.value=''
  try{
    const response=await fetch('/api/payroll/export?'+new URLSearchParams(params.value),{
      headers:{Authorization:'Bearer '+session.value?.token}
    })
    if(!response.ok)throw new Error((await response.json()).message)
    const url=URL.createObjectURL(await response.blob())
    const link=document.createElement('a')
    link.href=url
    link.download='工资账本-'+selectedMonth+'-'+scope+'.xlsx'
    link.click()
    setTimeout(()=>URL.revokeObjectURL(url),1000)
  }catch(e){if(month.value===selectedMonth)error.value=(e as Error).message}finally{exporting.value=false}
}
</script>

<template>
  <div class="payroll-screen no-print">
    <div class="page-intro">
      <div><h1>月度工资</h1><p class="muted">{{month}} · 按有效采摘记录核算应发工资</p></div>
      <div class="button-row">
        <button aria-label="询问经营助手" title="询问经营助手" class="icon-button" @click="askAssistant(['月度工资',month,query])"><MessageCircle :size="17"/></button>
        <button v-if="tab==='工资明细'" :disabled="exporting||!summary||!matchedCount||!online||!reachable" @click="exportExcel"><Download :size="17"/>{{exporting?'正在导出…':query.trim()?'导出筛选结果（'+(summary?matchedCount:'…')+'人）':'导出全员 Excel'}}</button>
        <button v-if="owner" class="primary" :disabled="busy||!ready||!!error&&issuedUnknown" @click="review"><Printer :size="17"/>预览本月全员核对表</button>
      </div>
    </div>
    <p v-if="error&&!draft" class="notice danger" role="alert">{{error}}</p>
    <p v-if="owner&&pending" class="notice">请处理该月本机待同步记录后再出表。</p>
    <div class="month-tabs">
      <label class="month-control">工资月份<input type="month" :value="month" :disabled="busy||exporting" min="0001-01" max="9999-12" required @change="selectMonth"/></label>
      <div class="segmented"><button v-for="name in ['工资明细','核对表版本','历史核算快照']" :key="name" :aria-pressed="tab===name" @click="tab=name">{{name}}</button></div>
    </div>
    <p v-if="!online||!reachable" class="notice">工资核算及版本查询需要连接后台。<button @click="emit('issued')">重新连接</button></p>
    <template v-if="tab==='工资明细'">
      <section class="finance-kpis wages-overall">
        <div><span>本月应发工资</span><strong>{{overall?'¥ '+money(overall.earned):'—'}}</strong></div>
        <div><span>工资人数</span><strong>{{overall?overall.count+' 人':'—'}}</strong></div>
        <div><span>采摘重量</span><strong>{{overall?quantity(overall.weightKg)+' 公斤':'—'}}</strong></div>
        <div><span>采摘筐数</span><strong>{{overall?quantity(overall.pieces)+' 筐':'—'}}</strong></div>
      </section>
      <div class="list-query"><label>工人姓名 / 工号<input v-model="query" aria-label="工资查询" placeholder="查询工人姓名或工号" type="search"/></label><div class="button-row"><button @click="tick++">查询</button><button @click="query='';tick++">清除工人筛选</button></div></div>
      <p class="notice">当前查询 {{summary?matchedCount+' 人 · 应发合计 ¥ '+money(summary.earned):'等待读取'}}。应发金额不代表已付款。正式核对表始终包含本月全员。</p>
      <div class="mobile-view-switch"><button :aria-pressed="!fullTable" @click="fullTable=false">工资摘要</button><button :aria-pressed="fullTable" @click="fullTable=true">完整表格</button></div>
    <DataList :key="month" endpoint="/query/payroll" :params="params" :refresh-key="tick" :show-search="false" scope="月度工资" @loading="value=>{if(value){summary=null;overall=null}}" @loaded="result=>{summary=result.summary;matchedCount=result.total;overall=result.overall}"><template #default="{items}">
      <div class="mobile-summary" :class="{'summary-hidden':fullTable}">
        <article v-for="w in items" :key="w.workerId" class="summary-card">
          <header><strong>{{w.name}} · {{w.code}}</strong><strong class="amount">¥ {{money(w.earned)}}</strong></header>
          <p>{{quantity(w.pieces)}} 筐 · {{quantity(w.weightKg)}} 公斤</p>
          <button @click="evidenceWorker=w.workerId" class="compact">查看明细与依据</button>
        </article>
      </div>
      <section class="panel table-wrap payroll-table responsive-data-table" :class="{'show-full-table':fullTable}"><table>
        <thead><tr><th>工人</th><th class="numeric">采摘筐数</th><th class="numeric">采摘公斤数</th><th class="numeric">应发工资</th><th>操作</th></tr></thead>
        <tbody><tr v-for="w in (items as PayWorker[])" :key="w.workerId"><td><strong>{{w.name}}</strong><small>{{w.code}}</small></td><td class="numeric">{{quantity(w.pieces)}}</td><td class="numeric">{{quantity(w.weightKg)}}</td><td class="numeric"><button class="link-button" @click="evidenceWorker=w.workerId">{{money(w.earned)}}</button></td><td><button class="compact" @click="evidenceWorker=w.workerId">计算依据与变化</button></td></tr></tbody>
      </table></section></template><template #empty><p>{{query?'未找到匹配的工人。试试姓名或工号，或清除工人筛选。':'本月暂无采摘工资。请核对工资月份；如有漏记，请到采摘账本补录。'}}</p><button v-if="query" @click="query=''">清除工人筛选</button></template>
    </DataList>
    </template>
    <DataList v-else-if="tab==='核对表版本'" :key="'reports'+month" endpoint="/query/payroll-reports" :show-search="false" :params="{month}" :refresh-key="tick" scope="核对表版本" empty-text="该月尚未生成正式工资核对表。" v-slot="{items,page}">
      <div class="panel"><div v-for="(r,index) in items" :key="r.id" class="list-row">
        <div><strong>第 {{r.version}} 版</strong> <span v-if="page===1&&index===0" class="tag good">最新版本</span><p class="muted">{{r.creator_name}} · {{String(r.created_at).replace('T',' ')}}</p></div>
        <button :disabled="busy" @click="viewReport(r.id)">查看版本</button>
      </div></div>
    </DataList>
    <DataList v-else :key="'snapshots'+month" endpoint="/query/settlements" :params="{month}" :show-search="false" scope="历史核算快照" empty-text="本月没有历史核算快照。" v-slot="{items}">
      <div v-for="s in items" :key="s.id" class="panel">
        <div class="list-row"><span>{{s.created_at}} · {{s.kind==='SUPPLEMENT'?'补充核算':'工资核算'}}</span><button @click="snapshot=snapshot===s.id?'':s.id">{{snapshot===s.id?'收起':'查看明细'}}</button></div>
        <DataList v-if="snapshot===s.id" endpoint="/query/settlement-lines" :params="{settlementId:s.id}" scope="历史核算明细" v-slot="{items:lines}">
          <div v-for="l in lines" :key="l.id" class="list-row">{{l.worker_name}} <span>¥ {{money(l.amount)}}</span></div>
        </DataList>
      </div>
    </DataList>
    <div v-if="viewing" class="modal-shade" @click.self="viewing=null">
      <section class="modal wide-modal" role="dialog" aria-modal="true" aria-label="核对表历史版本">
        <div class="modal-head"><h2>历史版本</h2><button aria-label="关闭" class="icon-button" @click="viewing=null"><X/></button></div>
        <PayrollSignoffTable :month="viewing.month" :workers="viewing.workers" :report="viewing"/>
      </section>
    </div>
    <div v-if="draft" class="modal-shade" @click.self="closeDraft">
      <section class="modal wide-modal" role="dialog" aria-modal="true" aria-label="预览工资核对表">
        <div class="modal-head"><h2>预览工资核对表</h2><button aria-label="关闭" :disabled="busy" @click="closeDraft">关闭</button></div>
        <p v-if="draft" class="notice">正式出表后，表内采摘记录只能留痕更正。汇总表包含该月全部工人，签字后请保管纸表。</p>
        <p v-if="error" class="notice danger" role="alert">{{error}}</p>
        <PayrollComparison :draft="draft" :previous="previous"/>
        <PayrollSignoffTable v-if="draft" :month="draft.month" :workers="draft.workers"/>
        <div v-if="draft" class="modal-actions"><button class="primary" :disabled="busy||!ready" @click="issue">{{busy?'正在确认…':issuedUnknown?'确认原请求并打印':'正式生成并打印'}}</button></div>
      </section>
    </div>
    <WageEvidence v-if="evidenceWorker" :worker-id="evidenceWorker" :month="month" @close="evidenceWorker=''"/>
  </div>
  <div v-if="printReport" class="payroll-print-area">
    <PayrollSignoffTable :month="printReport.month" :workers="printReport.workers" :report="printReport"/>
  </div>
</template>

<style>
@media screen {.payroll-print-area{display:none}}
@media print {
  body:has(.payroll-print-area) .app-layout,
  body:has(.payroll-print-area) .workspace,
  body:has(.payroll-print-area) main {display:block;position:static;margin:0;padding:0;width:auto;min-width:0;max-width:none;overflow:visible}
  body:has(.payroll-print-area) :is(.offline-banner,.update-banner,.workspace main > :not(.payroll-print-area)) {display:none!important}
  .payroll-print-area,.payroll-print-area * {visibility:visible}
  .payroll-print-area {font-size:11pt;color:#000}
  .payroll-print-area .table-wrap {overflow:visible}
  .payroll-print-area table {width:100%;border-collapse:collapse;min-width:0}
  .payroll-print-area th,.payroll-print-area td {color:#000;background:#fff;border:1px solid #555;padding:8px 6px;white-space:normal}
  .payroll-print-area thead {display:table-header-group}
  .payroll-print-area tr {break-inside:avoid}
  .payroll-print-area .wage-total td {font-weight:bold}
  .payroll-print-area td:nth-last-child(2) {min-width:30mm;height:12mm}
  .payroll-print-area td:last-child {min-width:23mm}
}
</style>
