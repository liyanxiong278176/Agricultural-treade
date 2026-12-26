<script setup lang="ts">
import DatePicker from './DatePicker.vue'
import {matchesWorkerRow} from '../workerSearch'
import {computed,onMounted,onBeforeUnmount,ref,watch} from 'vue'
import {ask,money,askAssistant,refreshVersion} from '../ui'
import {shift} from '../range'
import {ChevronLeft,ChevronRight,MessageCircle} from 'lucide-vue-next'
import DataList from './DataList.vue'
import {X,Check} from 'lucide-vue-next'
import {api,boot,localDate,queue,online,reachable} from '../data'
import type {Harvest,Inputs,Rule} from '../types'
type Column='code'|'name'|'groups'|'am'|'pm'|'amWage'|'pmWage'|'total'|'fd'|'fdWage'
interface DayWorker {group_name?:string|null;workerId:string;code:string;name:string;records:Harvest[];fingerprint:string;status:'SIGNED'|'UNSIGNED'|'RESIGN';amWage:number;pmWage:number;fdWage:number;total:number;valid:boolean;signature?:{signer_name:string;signed_at:string}}
const names:Record<Column,string>={code:'工号',name:'姓名',groups:'各班组采摘量',am:'上午工作量',pm:'下午工作量',amWage:'上午工资（元）',pmWage:'下午工资（元）',total:'当天工资（元）',fd:'全天工作量',fdWage:'全天工资（元）'}
const props=defineProps<{initialDate?:string}>()
const date=ref(props.initialDate||localDate()),group=ref('*'),status=ref('ALL'),workers=ref<DayWorker[]>([])
const columns:Column[]=['code','name','groups','am','pm','fd','amWage','pmWage','fdWage','total']
const emit=defineEmits<{edit:[r:Harvest];evidence:[r:Harvest]}>()
const dailySearch=ref(''),detailId=ref('')
const detailIndex=computed(()=>visible.value.findIndex(w=>w.workerId===detailId.value))
const detail=computed(()=>visible.value[detailIndex.value])
const progress=computed(()=>workers.value.length?Math.round(counts.value.SIGNED*100/workers.value.length):0)
const options={ALL:'全部',UNSIGNED:'未核对',RESIGN:'需重新核对',SIGNED:'已核对'}
const counts=computed(()=>{
  const values={ALL:workers.value.length,SIGNED:0,RESIGN:0,UNSIGNED:0}
  for(const w of workers.value)values[w.status]++
  return values
})
const fullTable=ref(false)
const error=ref(''),message=ref(''),busy=ref(false),loadedDate=ref('')
let generation=0
const pending=computed(()=>queue.value.some(q=>q.operation.workDate===date.value))
const ready=computed(()=>!!date.value&&date.value<=localDate()&&!busy.value&&!error.value&&!pending.value&&online.value&&reachable.value&&loadedDate.value===date.value)
const visible=computed<DayWorker[]>(()=>workers.value.filter(w=>matchesWorkerRow(w.workerId,w.code,w.name,w.group_name,dailySearch.value)&&(status.value==='ALL'||w.status===status.value)&&(group.value==='*'||w.records.some(r=>group.value===''?!r.groups?.length||r.groups.some(g=>g.group_id===''):r.groups?.some(g=>g.group_id===group.value)))))
async function load(){const n=++generation,selectedDate=date.value
if(!selectedDate||selectedDate>localDate()){error.value='请选择不晚于今天的核对日期';workers.value=[];loadedDate.value='';busy.value=false;return}
busy.value=true;error.value='';message.value='';if(selectedDate!==loadedDate.value){workers.value=[];loadedDate.value=''}try{const result=await api('/daily?date='+selectedDate);if(n!==generation){return}if(result.date!==selectedDate||!Array.isArray(result.workers))throw new Error('返回的核对日期或账目格式不一致，请重试');workers.value=result.workers;loadedDate.value=result.date;if(!detail.value)detailId.value='';}catch(e){if(n===generation)error.value=(e as Error).message;}finally{if(n===generation)busy.value=false}}
watch(date,()=>{detailId.value='';void load()},{flush:'sync'})
watch(refreshVersion,()=>{void load()})
watch([online,reachable],([connected,available])=>{if(!connected||!available)loadedDate.value='';else if(!busy.value)void load()});onMounted(()=>{void load();window.addEventListener('farm-synced',updated)})
function updated(){void load()}
onBeforeUnmount(()=>{generation++;window.removeEventListener('farm-synced',updated)})
function raw(input:Inputs,rule?:Rule){const q=Object.entries(input.quantities||{}).map(([key,n])=>`${rule?.stages.find(s=>s.key===key)?.label||key} ${Number(n)}${rule?.stages.find(s=>s.key===key)?.type==='PIECE'?'筐':input.weightUnit==='jin'?'斤':input.weightUnit==='g'?'克':'公斤'}`);if(input.totalWeight!=null)q.push(`${Number(input.totalWeight)}${input.weightUnit==='jin'?'斤':input.weightUnit==='g'?'克':'公斤'}`);return q.join(' / ')||'0'}
function quantities(w:DayWorker,period:string){return w.records.filter(r=>r.period===period).map(r=>`${r.product_name}：${raw(JSON.parse(r.inputs_json),(r as Harvest&{rule?:Rule}).rule)}`).join('；')||'—'}
function groups(w:DayWorker){return w.records.flatMap(r=>r.groups?.length?r.groups.map(g=>`${r.period==='AM'?'上午':r.period==='FD'?'全天':'下午'} ${g.group_name} · ${r.product_name}：${raw(JSON.parse(g.inputs_json),(r as Harvest&{rule?:Rule}).rule)}`):[`${r.period==='AM'?'上午':r.period==='FD'?'全天':'下午'} 未分组 · ${r.product_name}：${raw(JSON.parse(r.inputs_json),(r as Harvest&{rule?:Rule}).rule)}`])}
const targets=computed(()=>visible.value.filter(w=>w.valid&&w.status!=='SIGNED'))
async function markAll(){
  const rows=targets.value, day=date.value
  if(!ready.value||pending.value||!rows.length||!await ask({title:'确认批量核对？',detail:day+' · 当前筛选范围内 '+rows.length+' 人（含所有分页）',action:'确认核对'}))return
  let count=0, failure=''
  busy.value=true
  try{
    for(const w of rows){
      if(day!==date.value||pending.value)throw new Error('日期或待同步操作发生变化')
      await api('/daily/sign',{method:'POST',body:JSON.stringify({workerId:w.workerId,date:day,fingerprint:w.fingerprint})})
      count++
    }
  }catch(e){failure=(e as Error).message}
  finally{await load();message.value='已核对 '+count+' 人';if(failure)error.value=failure;busy.value=false}
}
async function mark(w:DayWorker){
  if(!ready.value||!w.valid||!visible.value.some(row=>row.workerId===w.workerId&&row.fingerprint===w.fingerprint)){error.value='核对账目尚未就绪，请刷新后再登记核对';return}
  if(pending.value){error.value='请先处理当天待同步操作，再核对';return}
  if(!await ask({title:'确认当天工作量和工资？',detail:date.value+' · '+w.name+'（'+w.code+'） · '+money(w.total)+'\n核对只确认当天工作量和应发工资，不代表已付款。',action:'确认核对'}))return
  if(!ready.value||!visible.value.some(row=>row.workerId===w.workerId&&row.fingerprint===w.fingerprint)){error.value='账目已有变化，请刷新后核对';return}
  busy.value=true;error.value='';try{await api('/daily/sign',{method:'POST',body:JSON.stringify({workerId:w.workerId,date:date.value,fingerprint:w.fingerprint})});await load();message.value='已核对'}catch(e){error.value=(e as Error).message}finally{busy.value=false}
}
const statusName=(s:string)=>s==='SIGNED'?'已核对':s==='RESIGN'?'需重新核对':'未核对'
</script>
<template><div class="page-intro no-print"><div><p class="eyebrow">每日工作量与工资</p><h1>每日核对</h1><p class="muted">同一工人的跨组工作放在一起，工资只列一次。</p></div><div class="button-row"><button aria-label="询问经营助手" class="icon-button" @click="askAssistant(['每日核对',date,dailySearch,group==='*'?'':boot?.groups?.find(g=>g.id===group)?.name||'未分组',status==='ALL'?'':statusName(status)])"><MessageCircle :size="17"/></button></div></div>
  <section class="panel daily-desk no-print">
    <div class="date-stepper">
      <button aria-label="前一天" :disabled="!date" @click="date=shift(date,-1)"><ChevronLeft :size="18"/></button>
      <DatePicker label="核对日期" v-model="date" :max="localDate()" required/>
      <button aria-label="后一天" :disabled="!date||date>=localDate()" @click="date=shift(date,1)"><ChevronRight :size="18"/></button>
      <button @click="date=localDate()">今天</button>
    </div>
    <template v-if="loadedDate===date&&date&&!error">
      <button class="primary" :disabled="!ready||pending||!targets.length" @click="markAll">批量核对（{{targets.length}}）</button><div class="sign-meter"><span>当天核对进度</span><progress :value="progress" max="100"/><strong>{{counts.SIGNED}} / {{counts.ALL}} 人 · {{progress}}%</strong></div>
      <div class="button-row review-states">
        <button v-for="(name,key) in options" :key="key" :aria-pressed="status===key" @click="status=key">{{name}} <b>{{counts[key]}}</b></button>
      </div>
    </template>
    <div class="review-filter">
      <input v-model="dailySearch" aria-label="核对查询" placeholder="姓名、工号、电话或默认班组" type="search"/>
      <select aria-label="实际作业班组" v-model="group"><option value="*">全部作业班组</option><option value="">未分组</option><option v-for="g in boot?.groups" :key="g.id" :value="g.id">{{g.name}}</option></select>
      <button :disabled="busy" @click="load">刷新核对表</button>
    </div>
  </section>
  <p class="notice no-print">核对仅确认工作量和应发工资，不代表已付款。</p>
  <p v-if="pending" class="notice danger no-print">当天有待处理的本机操作，请先同步，再登记核对。</p><p v-if="!online" class="notice no-print">每日核对需要联网读取最新账目。</p>
  <p v-if="message" class="notice success no-print" role="status">{{message}}</p>
  <div class="mobile-view-switch no-print"><button :aria-pressed="!fullTable" @click="fullTable=false">核对摘要</button><button :aria-pressed="fullTable" @click="fullTable=true">完整表格</button></div><DataList :rows="visible" :show-search="false" :loading="busy" :failure="error" :empty-text="dailySearch||status!=='ALL'||group!=='*'?'没有符合条件的工人，请调整姓名、班组或核对状态。':'当天暂无采摘核对记录，请核对日期或到采摘账本查看。'" scope="每日核对" @retry="load" v-slot="{items}"><section class="daily-review-area"><h2>每日采摘核对表</h2><p>{{loadedDate||date}} · {{visible.length}} 人 · {{group==='*'?'全部班组':group===''?'未分组':boot?.groups?.find(g=>g.id===group)?.name}}<span v-if="status!=='ALL'"> · {{statusName(status)}}</span></p>
    <div class="mobile-summary daily-summary no-print" :class="{'summary-hidden':fullTable}"><article v-for="w in items" :key="w.workerId" class="summary-card"><header><div><button class="link-button" @click="detailId=w.workerId">{{w.name}} · 核对</button><small>{{w.code}} · 默认班组 {{w.group_name||'未分组'}} · {{loadedDate}}</small></div><span class="tag" :class="w.status==='SIGNED'?'good':w.status==='RESIGN'?'error':'warning'">{{statusName(w.status)}}</span></header><p><strong>当天应发工资</strong><span class="amount">{{w.valid?money(w.total):'待核对'}}</span></p><dl><dt>上午工作量</dt><dd>{{quantities(w,'AM')}}</dd><dt>下午工作量</dt><dd>{{quantities(w,'PM')}}</dd><dt>全天工作量</dt><dd>{{quantities(w,'FD')}}</dd></dl><details><summary>查看完整班组、工作量和工资明细</summary><p v-for="(line,i) in groups(w)" :key="i">{{line}}</p><p>上午工资 {{Number(w.amWage).toFixed(2)}} 元 · 下午工资 {{Number(w.pmWage).toFixed(2)}} 元 · 全天工资 {{Number(w.fdWage).toFixed(2)}} 元</p><p v-if="w.signature">{{w.signature.signer_name}} · {{w.signature.signed_at}}</p></details><button v-if="w.status!=='SIGNED'" :disabled="!ready||!w.valid" @click="mark(w)">确认核对</button></article></div><div class="panel table-wrap daily-table responsive-data-table" :class="{'show-full-table':fullTable}"><table><thead><tr><th v-for="c in columns" :key="c" :data-col="c" :class="{numeric:['amWage','pmWage','fdWage','total'].includes(c)}">{{names[c]}}</th><th class="no-print">核对状态 / 操作</th></tr></thead><tbody><tr v-for="w in items" :key="w.workerId"><td v-for="c in columns" :key="c" :data-col="c" :class="{numeric:['amWage','pmWage','fdWage','total'].includes(c)}"><template v-if="c==='code'">{{w.code}}</template><template v-else-if="c==='name'"><button class="link-button" @click="detailId=w.workerId">{{w.name}}</button><small>默认班组 {{w.group_name||'未分组'}}</small></template><template v-else-if="c==='groups'"><div v-for="(line,i) in groups(w)" :key="i" class="group-line">{{line}}</div></template><template v-else-if="c==='am'||c==='pm'||c==='fd'">{{quantities(w,c.toUpperCase())}}</template><template v-else>{{w.valid?money(w[c]).slice(2):'待核对'}}</template></td><td class="no-print"><button class="link-button" @click="detailId=w.workerId">核对明细</button> <span class="tag" :class="w.status==='SIGNED'?'good':w.status==='RESIGN'?'error':'warning'">{{statusName(w.status)}}</span><small v-if="w.signature">{{w.signature.signer_name}} · {{w.signature.signed_at}}</small><button v-if="w.status!=='SIGNED'" class="compact" :disabled="!ready||!w.valid" @click="mark(w)"><Check :size="14"/>确认核对</button></td></tr></tbody></table></div>
  </section></DataList>
  <div v-if="detail" class="modal-shade side-sheet no-print" @click.self="detailId=''">
    <section class="modal" role="dialog" aria-modal="true" aria-label="工人核对详情">
      <header class="modal-head"><h2>{{detail.name}} · {{detail.code}}</h2><button class="icon-button" aria-label="关闭" @click="detailId=''"><X/></button></header>
      <div class="statement-head"><span>{{date}} · {{statusName(detail.status)}}</span><strong>{{detail.valid?money(detail.total):'计价待核对'}}</strong></div>
      <section v-for="slot in (['AM','PM','FD'] as const)" :key="slot" class="day-period">
        <h3>{{slot==='AM'?'上午':slot==='FD'?'全天':'下午'}} · {{detail.valid?money(slot==='AM'?detail.amWage:slot==='FD'?detail.fdWage:detail.pmWage):'待核对'}}</h3>
        <div v-for="r in detail.records.filter(r=>r.period===slot)" :key="r.id" class="worker-line">
          <strong>{{r.product_name}} · {{raw(JSON.parse(r.inputs_json),r.rule)}}</strong>
          <p v-for="a in r.allocations" :key="a.group_id+a.plot_id">{{a.group_name}} · {{a.plot_name}} · {{raw(JSON.parse(a.inputs_json),r.rule)}}</p>
          <p v-for="(p,index) in r.quote?.parts" :key="index">{{p.label}} · {{p.quantity}} {{p.type==='PIECE'?'筐':'公斤'}} × {{p.rate}} 元 = {{p.amount}} 元</p>
          <div class="button-row"><button class="link-button" @click="emit('evidence',r)">查看原始采摘与依据</button><button class="compact" :disabled="pending||!ready" @click="emit('edit',r)">更正数量</button></div>
        </div>
        <p v-if="!detail.records.some(r=>r.period===slot)" class="muted">没有采摘记录</p>
      </section>
      <div class="modal-actions"><button :disabled="detailIndex<=0" @click="detailId=visible[detailIndex-1].workerId">上一人</button><button :disabled="detailIndex>=visible.length-1" @click="detailId=visible[detailIndex+1].workerId">下一人</button>
        <button v-if="detail.status!=='SIGNED'" class="primary" :disabled="!ready||!detail.valid" @click="mark(detail)">确认核对</button></div>
    </section>
  </div>
</template>
