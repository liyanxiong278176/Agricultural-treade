<script setup lang="ts">
import {computed,nextTick,onBeforeUnmount,onMounted,ref,watch} from 'vue'
import {Download,Printer} from 'lucide-vue-next'
import {api,HttpError,online,queue,reachable,session} from '../data'
import type {Payroll,PayrollReport,PayWorker} from '../types'
import DataList from './DataList.vue'
import PayrollSignoffTable from './PayrollSignoffTable.vue'
import WageEvidence from './WageEvidence.vue'
import {beginTask} from '../experience'

const month=defineModel<string>('month',{required:true})
const emit=defineEmits<{issued:[]}>()
const evidenceWorker=ref(''),query=ref(''),tick=ref(0),error=ref(''),busy=ref(false)
const summary=ref<{earned:number}|null>(null),matchedCount=ref(0),exporting=ref(false),legacySnapshot=ref<string|null>(null)
const draft=ref<Payroll|null>(null),historyReport=ref<PayrollReport|null>(null),printReport=ref<PayrollReport|null>(null)
const reportId=ref('')
const params=computed(()=>({month:month.value,q:query.value}))
const owner=computed(()=>session.value?.user.role==='ADMIN')
const pending=computed(()=>queue.value.some(item=>item.operation.workDate.startsWith(month.value)))
const money=(value:number)=>Number(value||0).toLocaleString('zh-CN',{minimumFractionDigits:2,maximumFractionDigits:2})
const ready=computed(()=>online.value&&reachable.value&&!pending.value)

watch(month,()=>{
  draft.value=null
  historyReport.value=null
  legacySnapshot.value=null
  evidenceWorker.value=''
  error.value=''
  summary.value=null
})
watch(params,()=>{summary.value=null;matchedCount.value=0},{flush:'sync'})
function selectMonth(event:Event){
  const input=event.target as HTMLInputElement
  if(input.validity.valid)month.value=input.value
  else input.value=month.value
}
function afterPrint(){printReport.value=null}
onMounted(()=>window.addEventListener('afterprint',afterPrint))
onBeforeUnmount(()=>window.removeEventListener('afterprint',afterPrint))

async function review(){
  if(!ready.value||busy.value)return
  const finish=beginTask('payroll-preview')
  const selectedMonth=month.value
  error.value=''
  busy.value=true
  try{
    const result=await api<Payroll>('/payroll?'+new URLSearchParams({month:selectedMonth}))
    if(month.value!==selectedMonth){finish('cancelled');return}
    if(!result.workers.length)throw new Error('该月没有可出表的采摘工资记录')
    draft.value=result
    reportId.value=crypto.randomUUID()
    finish('success')
  }catch(e){finish('failed');if(month.value===selectedMonth)error.value=(e as Error).message}finally{busy.value=false}
}
async function issue(){
  const current=draft.value
  if(!current||!ready.value||busy.value)return
  const finish=beginTask('payroll-issue')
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
    finish('success')
  }catch(e){
    finish('failed')
    error.value=(e as Error).message
    if(e instanceof HttpError&&e.status===409)draft.value=null
  }finally{busy.value=false}
}
async function showHistory(id:string){
  const selectedMonth=month.value
  error.value=''
  try{
    const report=await api<PayrollReport>('/payroll/reports/'+id)
    if(month.value===selectedMonth)historyReport.value=report
  }catch(e){if(month.value===selectedMonth)error.value=(e as Error).message}
}
async function exportExcel(){
  if(exporting.value)return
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
    link.download='工资账本-'+selectedMonth+'.xlsx'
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
        <button :disabled="exporting" @click="exportExcel"><Download :size="17"/>{{exporting?'正在导出…':'导出 Excel'}}</button>
        <button v-if="owner" class="primary" :disabled="busy||!ready" @click="review"><Printer :size="17"/>预览本月全员核对表</button>
      </div>
    </div>
    <p v-if="error&&!draft" class="notice danger" role="alert">{{error}}</p>
    <p v-if="owner&&pending" class="notice">请处理该月本机待同步记录后再出表。</p>
    <section class="payroll-summary"><div><span>当前查询应发合计</span><strong>{{summary?'¥ '+money(summary.earned):'—'}}</strong></div><p>{{month}} · {{summary?'匹配 '+matchedCount+' 人':'等待读取查询结果'}}<br/>应发金额不代表已付款</p></section><p class="notice">正式核对表包含本月全部有工资的工人，不受下方工人筛选影响。</p>
    <div class="list-query"><label>工资月份<input type="month" :value="month" min="0001-01" max="9999-12" required @change="selectMonth"/></label><label>工人姓名 / 工号<input v-model="query" aria-label="工资查询" placeholder="查询工人姓名或工号"/></label><div class="button-row"><button @click="tick++">查询</button><button @click="query='';tick++">清除工人筛选</button></div></div>
    <DataList :key="month" endpoint="/query/payroll" :params="params" :refresh-key="tick" :show-search="false" scope="月度工资" @loading="value=>{if(value)summary=null}" @loaded="result=>{summary=result.summary;matchedCount=result.total}"><template #default="{items}">
      <section class="panel table-wrap payroll-table"><table>
        <thead><tr><th>工人</th><th class="numeric">采摘筐数</th><th class="numeric">采摘公斤数</th><th class="numeric">应发工资</th><th>操作</th></tr></thead>
        <tbody><tr v-for="w in (items as PayWorker[])" :key="w.workerId"><td><strong>{{w.name}}</strong><small>{{w.code}}</small></td><td class="numeric">{{w.pieces}}</td><td class="numeric">{{w.weightKg}}</td><td class="numeric">{{money(w.earned)}}</td><td><button class="compact" @click="evidenceWorker=w.workerId">计算依据与变化</button></td></tr></tbody>
      </table></section></template><template #empty><p>{{query?'未找到匹配的工人。试试姓名或工号，或清除工人筛选。':'本月暂无采摘工资。请核对工资月份；如有漏记，请到采摘账本补录。'}}</p><button v-if="query" @click="query=''">清除工人筛选</button></template>
    </DataList>
    <div class="two-column">
      <section class="panel">
        <h3>月度工资核对表版本</h3>
        <DataList :key="month" endpoint="/query/payroll-reports" :params="{month}" :refresh-key="tick" :show-search="false" scope="月报版本" v-slot="{items}">
          <div v-for="r in items" :key="r.id" class="list-row"><div><strong>第 {{r.version}} 版</strong><small>{{r.created_at}} · {{r.creator_name}}</small></div><button class="compact" @click="showHistory(r.id)">查看版本</button></div>
        </DataList>
      </section>
      <details class="panel history-panel">
        <summary>历史工资核算快照</summary>
        <DataList :key="month" endpoint="/query/settlements" :params="{month}" :show-search="false" scope="历史账目快照" empty-text="本月没有历史工资核算快照。正式出表记录请查看月度工资核对表版本。" v-slot="{items}">
          <div v-for="s in items" :key="s.id" class="list-row"><div><strong>{{s.kind==='MONTHLY'?'账目快照':'调整快照'}}</strong><small>{{s.created_at}}</small></div><button class="compact" @click="legacySnapshot=s.id">查看快照</button></div>
        </DataList>
      </details>
    </div>
    <div v-if="draft||historyReport" class="modal-shade" @click.self="!busy&&(draft=null,historyReport=null)">
      <section class="modal wide-modal" role="dialog" aria-modal="true" :aria-label="draft?'预览工资核对表':'月报历史版本'">
        <div class="modal-head"><h2>{{draft?'预览工资核对表':'月报历史版本'}}</h2><button aria-label="关闭" :disabled="busy" @click="draft=null;historyReport=null">关闭</button></div>
        <p v-if="draft" class="notice">正式出表后，表内采摘记录只能留痕更正。汇总表包含该月全部工人，签字后请保管纸表。</p>
        <p v-if="error" class="notice danger" role="alert">{{error}}</p>
        <PayrollSignoffTable v-if="draft" :month="draft.month" :workers="draft.workers"/>
        <PayrollSignoffTable v-else-if="historyReport" :month="historyReport.month" :workers="historyReport.workers" :report="historyReport"/>
        <div v-if="draft" class="modal-actions"><button class="primary" :disabled="busy||!ready" @click="issue">正式生成并打印</button></div>
      </section>
    </div>
    <div v-if="legacySnapshot" class="modal-shade" @click.self="legacySnapshot=null">
      <section class="modal wide-modal" role="dialog" aria-modal="true" aria-label="历史工资核算快照">
        <div class="modal-head"><h2>历史账目明细快照</h2><button aria-label="关闭" @click="legacySnapshot=null">关闭</button></div>
        <DataList endpoint="/query/settlement-lines" :params="{settlementId:legacySnapshot}" scope="快照明细" v-slot="{items}"><div class="table-wrap"><table><thead><tr><th>工人</th><th>采摘日期 / 时段</th><th>产品</th><th class="numeric">本次确认金额</th></tr></thead><tbody><tr v-for="l in items" :key="l.id"><td>{{l.worker_name}}</td><td>{{JSON.parse(l.snapshot_json).record.work_date}} {{JSON.parse(l.snapshot_json).record.period==='AM'?'上午':'下午'}}</td><td>{{JSON.parse(l.snapshot_json).record.product_name}}</td><td class="numeric">{{money(l.amount)}}</td></tr></tbody></table></div></DataList>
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
