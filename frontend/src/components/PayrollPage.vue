<script setup lang="ts">
import PayrollMonthPicker from './PayrollMonthPicker.vue'
import {computed,ref,watch} from 'vue'
import {Download,MessageCircle} from 'lucide-vue-next'
import {boot,online,queue,reachable,session} from '../data'
import type {PayWorker} from '../types'
import DataList from './DataList.vue'
import {askAssistant,quantity,refreshVersion} from '../ui'
import WageEvidence from './WageEvidence.vue'

const month=defineModel<string>('month',{required:true})
const emit=defineEmits<{refresh:[]}>()
const evidenceWorker=ref(''),query=ref(''),tick=ref(0),error=ref('')
const fullTable=ref(false)
const groupId=ref('*'),exporting=ref(false)
const filtered=computed(()=>!!query.value.trim()||groupId.value!=='*')
const groupName=computed(()=>groupId.value==='*'?'':boot.value?.groups?.find(g=>g.id===groupId.value)?.name||'未分组')
const summary=ref<{count:number;earned:number;weightKg:number;pieces:number}|null>(null)
watch(refreshVersion,()=>tick.value++)
const params=computed(()=>({month:month.value,q:query.value,groupId:groupId.value}))
const pending=computed(()=>queue.value.some(item=>item.operation.workDate.startsWith(month.value)))
const money=(value:number)=>value==null||!Number.isFinite(Number(value))?'—':Number(value).toLocaleString('zh-CN',{minimumFractionDigits:2,maximumFractionDigits:2})
watch([params,online,reachable],()=>{
  error.value=''
  evidenceWorker.value=''
  summary.value=null
},{flush:'sync'})
function resetFilters(){
  query.value=''
  groupId.value='*'
}
async function exportExcel(){
  if(exporting.value||!summary.value?.count||!online.value||!reachable.value)return
  const scope=filtered.value?'筛选-'+summary.value.count+'人':'全员'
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
        <button aria-label="询问经营助手" title="询问经营助手" class="icon-button" @click="askAssistant(['月度工资',month,query,groupName])"><MessageCircle :size="17"/></button>
        <button class="primary" :disabled="exporting||!summary?.count||!online||!reachable" @click="exportExcel"><Download :size="17"/>{{exporting?'正在导出…':'导出筛选结果 Excel'}}</button>
      </div>
    </div>
    <p v-if="error" class="notice danger" role="alert">{{error}}</p>
    <p v-if="pending" class="notice">本月有本机待同步记录，工资和导出仅包含后台已接收的采摘。</p>
    <div class="month-tabs">
      <div class="month-control">工资月份<PayrollMonthPicker v-model="month" :disabled="exporting"/></div>
    </div>
    <p v-if="!online||!reachable" class="notice">工资核算需要连接后台。<button @click="emit('refresh')">重新连接</button></p>
      <section class="finance-kpis wages-overall">
        <div><span>{{filtered?'应发工资合计':'本月应发工资'}}</span><strong>{{summary?'¥ '+money(summary.earned):'—'}}</strong></div>
        <div><span>工资人数</span><strong>{{summary?summary.count+' 人':'—'}}</strong></div>
        <div><span>采摘重量</span><strong>{{summary?quantity(summary.weightKg)+' 公斤':'—'}}</strong></div>
        <div><span>采摘筐数</span><strong>{{summary?quantity(summary.pieces)+' 筐':'—'}}</strong></div>
      </section>
      <div class="list-query">
        <label>工人查询<input v-model="query" :disabled="exporting" aria-label="工资查询" placeholder="姓名、工号、电话或默认班组" type="search" @keyup.enter="tick++"/></label>
        <label>默认班组<select v-model="groupId" :disabled="exporting" aria-label="默认班组">
          <option value="*">全部班组</option>
          <option value="">未分组</option>
          <option v-for="g in boot?.groups" :key="g.id" :value="g.id">{{g.name}}</option>
        </select></label>
        <div class="button-row">
          <button :disabled="exporting" @click="tick++">查询</button>
          <button :disabled="exporting" @click="resetFilters">重置</button>
        </div>
      </div>
      <p class="notice">按工人当前默认班组筛选，包含本人当月跨组工资。导出包含全部匹配工人，签名和签字日期在最右侧。</p>
      <div class="mobile-view-switch"><button :aria-pressed="!fullTable" @click="fullTable=false">工资摘要</button><button :aria-pressed="fullTable" @click="fullTable=true">完整表格</button></div>
    <DataList :key="month" endpoint="/query/payroll" :params="params" :refresh-key="tick" :show-search="false" scope="月度工资" @loading="value=>{if(value){summary=null}}" @loaded="result=>{summary=result.summary}"><template #default="{items}">
      <div class="mobile-summary" :class="{'summary-hidden':fullTable}">
        <article v-for="w in items" :key="w.workerId" class="summary-card">
          <header><strong>{{w.name}} · {{w.code}} · 默认班组 {{w.group_name||'未分组'}}</strong><strong class="amount">¥ {{money(w.earned)}}</strong></header>
          <p>{{quantity(w.pieces)}} 筐 · {{quantity(w.weightKg)}} 公斤</p>
          <button @click="evidenceWorker=w.workerId" class="compact">查看明细与依据</button>
        </article>
      </div>
      <section class="panel table-wrap payroll-table responsive-data-table" :class="{'show-full-table':fullTable}"><table>
        <thead><tr><th>工人</th><th class="numeric">采摘筐数</th><th class="numeric">采摘公斤数</th><th class="numeric">应发工资</th><th>操作</th></tr></thead>
        <tbody><tr v-for="w in (items as PayWorker[])" :key="w.workerId"><td><strong>{{w.name}}</strong><small>{{w.code}} · 默认班组 {{w.group_name||'未分组'}}</small></td><td class="numeric">{{quantity(w.pieces)}}</td><td class="numeric">{{quantity(w.weightKg)}}</td><td class="numeric"><button class="link-button" @click="evidenceWorker=w.workerId">{{money(w.earned)}}</button></td><td><button class="compact" @click="evidenceWorker=w.workerId">计算依据与变化</button></td></tr></tbody>
      </table></section></template><template #empty><p>{{filtered?'当前筛选没有匹配的工人，请调整班组或查询条件。':'本月暂无采摘工资。请核对工资月份；如有漏记，请到采摘账本补录。'}}</p><button v-if="filtered" @click="resetFilters">清除筛选</button></template>
    </DataList>
    <WageEvidence v-if="evidenceWorker" :worker-id="evidenceWorker" :month="month" @close="evidenceWorker=''"/>
  </div>
</template>
