<script setup lang="ts">
import DatePicker from './DatePicker.vue'
import {workerDirectory} from '../workerSearch'
import {computed,ref,watch,nextTick,onMounted,onBeforeUnmount} from 'vue'
import {Save,X,Sun,Sunset} from 'lucide-vue-next'
import {boot,records,activeRule,localDate,submit,OperationRejected,queue,online,session} from '../data'
import type {Harvest,Inputs,Operation,SyncResult,Weighing} from '../types'
import {api,db,reachable} from '../data'
import {preferences} from '../theme'
import {ask,protectForm,money} from '../ui'
import {type BasketDraft,compatible,mapFields,thresholds,unitLabel,unitFactor,inputsLabel} from '../entry'
import EntryEstimate from './EntryEstimate.vue'
import ConflictComparison from './ConflictComparison.vue'
import WeightField from './WeightField.vue'
import WorkerPicker from './WorkerPicker.vue'
const props=defineProps<{record?:Harvest|null;preserved?:Operation|null;conflictId?:string;mode?:'ADD'|'CORRECT'|'MOVE';continuous?:boolean}>()
const emit=defineEmits<{close:[];saved:[message:string,keepOpen?:boolean,recordId?:string]}>()
const empty=():Inputs=>({quantities:{},totalWeight:null,weightUnit:'kg',weighings:{}})
const worker=ref(''),product=ref(''),date=ref(localDate()),period=ref<'AM'|'PM'|'FD'>(new Date().getHours()<12?'AM':'PM'),group=ref(''),plot=ref(''),targetPlot=ref(''),source=ref(''),note=ref(''),reason=ref(''),error=ref(''),busy=ref(false),onlyGroup=ref(false)
const inputs=ref<Inputs>(empty()),currentVersion=ref<number|null>(null),conflict=ref<SyncResult|null>(null),latest=ref<Harvest|null>(null),cycle=ref(0)
const keepEntering=ref(!!props.continuous)
const quantityEdited=ref(!!props.preserved)
let lastAutoNote=''
let editingNote=false
const mode=computed(()=>props.preserved?(props.preserved.entry?.mode||(props.preserved.action==='CREATE'?'ADD':'CORRECT')):props.mode||(props.record?'CORRECT':'ADD'))
const drafts=ref<Record<string,BasketDraft>>({})
const overlap=ref(false)
const looking=ref(false),lookupError=ref(''),lookupResult=ref<Harvest|null>(null)
const lookupDone=ref(false)
const scopeChanged=ref('')
const bar=ref<HTMLElement>()
const sheet=ref<HTMLElement>()
const recentWorkers=ref<string[]>([])
const recentOptions=computed(()=>recentWorkers.value.map(id=>workers.value.find(w=>w.id===id)).filter(w=>!!w))
const currentProduct=computed(()=>boot.value?.products.find(p=>p.id===product.value))
const retained=computed(()=>[
  boot.value?.groups?.find(g=>g.id===group.value)?.name||'未分组',
  boot.value?.plots?.find(p=>p.id===plot.value)?.name||'未指定地块',
  ...(rule.value?.mode==='ALLOCATE'||rule.value?.stages.some(s=>s.type==='WEIGHT')?[unitLabel(inputs.value.weightUnit)]:[]),
  ...Object.values(drafts.value).map(v=>v.enabled?'扣筐重 · '+(boot.value?.baskets?.find(b=>b.id===v.basketId)?.name||'待选筐重'):'直接填净重')
].join(' · '))
function resetQuantities(keep=false){
  const unit=inputs.value.weightUnit
  drafts.value=keep?Object.fromEntries(Object.entries(drafts.value).map(([key,d])=>[key,{...d,total:'',count:'',basketId:boot.value?.baskets?.some(b=>b.active&&b.id===d.basketId)?d.basketId:''}])):{}
  inputs.value=empty()
  if(keep)inputs.value.weightUnit=unit
  cycle.value++
}
const entered=computed(()=>Object.values(drafts.value).some(d=>!!d.total||!!d.count)||inputs.value.totalWeight!=null&&inputs.value.totalWeight!==''||Object.values(inputs.value.quantities).some(q=>q!==''&&q!=null))
async function changeScope(kind:'product'|'date',e:Event|string){
  const previous=kind==='product'?product:date
  let next:string
  if(typeof e==='string')next=e
  else{
    const field=e.target as HTMLSelectElement
    next=field.value
    field.value=previous.value
  }
  if(previous.value===next)return
  if(!next||kind==='date'&&next>localDate()){error.value='请选择有效的实际采摘日期，不可晚于今天';return}
  const before=rule.value
  const after=activeRule(kind==='product'?next:product.value,kind==='date'?next:date.value)
  if(before&&after&&compatible(before,after)){
    if(entered.value)scopeChanged.value='已保留工作量，请核对新条件下的数量和预计工资。'
    inputs.value.quantities=mapFields(inputs.value.quantities,before,after)
    drafts.value=mapFields(drafts.value,before,after)
    inputs.value.weighings=mapFields(inputs.value.weighings||{},before,after)
    cycle.value++
  }else{
    if(entered.value&&!await ask({title:'录入条件已变化',detail:'新条件的计费方式与当前输入不兼容，切换后需要重新填写工作量。',action:'切换并重新填写',cancel:'取消切换'}))return
    resetQuantities()
  }
  error.value=''
  previous.value=next
}
function changeUnit(event:Event){
  const field=event.target as HTMLSelectElement
  const next=field.value as Inputs['weightUnit']
  const old=inputs.value.weightUnit
  field.value=old
  if(next===old)return
  const values=Object.entries(drafts.value).map(([key,d])=>d.enabled?d.total:key==='totalWeight'?inputs.value.totalWeight:inputs.value.quantities[key])
  for(const value of values){
    if(value==null||value==='')continue
    const converted=Number(value)*unitFactor(next)/unitFactor(old)
    if(converted>10000000||Math.abs(converted-Number(converted.toFixed(6)))>1e-10){
      error.value='换算后会超出重量范围或六位小数精度，已保留原单位和数量。'
      return
    }
  }
  error.value=''
  inputs.value.weightUnit=next
}
function updateViewport(){
  if(!sheet.value)return
  const v=window.visualViewport
  sheet.value.style.height=(v?.height||window.innerHeight)+'px'
  sheet.value.style.top=(v?.offsetTop||0)+'px'
}
function showFieldError(){
  void nextTick(()=>bar.value?.scrollIntoView({block:'center'}))
}
watch(error,message=>{if(message)showFieldError()})
function resetAfterEntry(){
  worker.value='';resetQuantities(true);note.value='';lastAutoNote='';editingNote=false;reason.value='';currentVersion.value=null;latest.value=null;scopeChanged.value=''
}
const matched=computed(()=>props.record||(props.preserved?.action==='CREATE'?null:lookupDone.value?lookupResult.value:records.value.find(r=>r.worker_id===worker.value&&r.product_id===product.value&&r.work_date===date.value&&r.period===period.value)||null))
const target=computed(()=>latest.value||matched.value)
const rule=computed(()=>activeRule(product.value,date.value)),late=computed(()=>date.value<localDate())
const workers=computed(()=>[...workerDirectory.value.values()].filter(w=>(w.active||w.id===worker.value)&&(!onlyGroup.value||(w.group_id||'')===group.value)))
const compositions=computed(()=>target.value?.allocations?.length?target.value.allocations:[{group_id:target.value?.groups?.[0]?.group_id||'',plot_id:'',group_name:target.value?.groups?.[0]?.group_name||'未分组',plot_name:'未指定地块',inputs_json:target.value?.inputs_json||'{}'}])
function sourceKey(g:string,p:string){return JSON.stringify([g,p])}
async function selectSource(event:Event){
  const field=event.target as HTMLSelectElement
  const next=field.value
  field.value=source.value
  const row=compositions.value.find(r=>sourceKey(r.group_id,r.plot_id)===next)
  if(!row||next===source.value)return
  if(mode.value==='CORRECT'&&quantityEdited.value&&!await ask({title:'切换原班组与地块？',detail:'切换后将读取所选归属的原数量，尚未提交的工作量修改会丢失。',action:'切换归属',cancel:'继续填写',danger:true}))return
  source.value=next
  group.value=row.group_id
  plot.value=row.plot_id
  quantityEdited.value=false
  loadGroup()
}
const sourceAvailable=computed(()=>compositions.value.some(r=>sourceKey(r.group_id,r.plot_id)===source.value))
const groupOptions=computed(()=>(boot.value?.groups||[]).filter(g=>g.active||mode.value==='CORRECT'&&target.value?.groups?.some(r=>r.group_id===g.id)))
function loadGroup(){
  if(mode.value!=='CORRECT')return
  drafts.value={}
  const r=target.value;if(!r)return
  const g=r.allocations?.find(g=>g.group_id===group.value&&g.plot_id===plot.value)||(!r.allocations?.length&&plot.value===''?r.groups?.find(g=>g.group_id===group.value):undefined)
  inputs.value=g?JSON.parse(g.inputs_json):!r.groups?.length&&group.value===''?JSON.parse(r.inputs_json):empty()
  inputs.value.weighings={};cycle.value++
}
watch(()=>props.record,r=>{
  if(r){worker.value=r.worker_id;product.value=r.product_id;date.value=r.work_date;period.value=r.period;note.value=r.note;currentVersion.value=r.version;group.value=r.allocations?.[0]?.group_id||r.groups?.[0]?.group_id||'';plot.value=r.allocations?.[0]?.plot_id||'';source.value=sourceKey(group.value,plot.value);loadGroup()}
  if(props.preserved){const p=props.preserved;if(!r){worker.value=p.workerId;product.value=p.productId;date.value=p.workDate;period.value=p.period}group.value=p.entry?.groupId||'';plot.value=p.entry?.plotId||'';targetPlot.value=p.entry?.targetPlotId||'';source.value=sourceKey(group.value,plot.value);if(mode.value==='MOVE'){group.value=p.entry?.targetGroupId??p.entry?.groupId??'';plot.value=p.entry?.targetPlotId??p.entry?.plotId??'';}inputs.value=JSON.parse(JSON.stringify(p.entry?.inputs||p.inputs));inputs.value.weighings??={};note.value=p.note;reason.value=p.reason}
},{immediate:true})
watch([worker,product,date,period],async(values,previous,onCleanup)=>{
  if(props.record)return
  const [w,p,d,t]=values
  let cancelled=false
  onCleanup(()=>cancelled=true)
  if(lastAutoNote&&note.value===lastAutoNote)note.value=''
  lastAutoNote=''
  overlap.value=false;latest.value=null;lookupResult.value=null;lookupError.value='';lookupDone.value=false
  currentVersion.value=matched.value?.version??null
  looking.value=false
  if(props.preserved?.action==='CREATE')return
  if(!w||!p||!d)return
  if(entered.value&&previous.length)scopeChanged.value='已保留工作量，请核对工人、产品和时段。'
  looking.value=true
  try{
    let sameDay:Harvest[]=[]
    if(online.value&&reachable.value){
      const params=new URLSearchParams({month:d.slice(0,7),from:d,to:d,workerId:w,productId:p,deleted:'true'})
      sameDay=(await api<{items:Harvest[]}>('/query/records?'+params)).items
    }else{
      const saved=await db.cache.get(session.value?.user.id+':records:'+d.slice(0,7))
      sameDay=((saved?.value as Harvest[]|undefined)||records.value).filter(r=>r.worker_id===w&&r.product_id===p&&r.work_date===d)
    }
    if(cancelled)return
    overlap.value=sameDay.some(r=>!r.deleted&&r.period!==t&&(r.period==='FD'||t==='FD'))
    if(overlap.value)lookupError.value='该工人当天已登记此产品，全天和半天不能同时登记。'
    const result=sameDay.find(r=>r.period===t)||null
    lookupResult.value=result;lookupDone.value=true
    currentVersion.value=result?.version??null
    if(!editingNote&&!note.value&&result?.note){lastAutoNote=result.note;note.value=lastAutoNote}
  }catch(e){if(!cancelled)lookupError.value='暂时无法核对后台记录，将用本机资料判断，提交时再次核对。'}
  finally{if(!cancelled)looking.value=false}
},{immediate:true})
function capture(key:string,w:Weighing|undefined){inputs.value.weighings??={};if(w)inputs.value.weighings[key]=w;else delete inputs.value.weighings[key]}
function resolveConflict(keep:boolean){const r=conflict.value?.record;if(!r)return;latest.value=r;currentVersion.value=r.version;if(!keep){if(mode.value==='ADD')resetQuantities();else loadGroup();note.value=r.note;reason.value=''};conflict.value=null;error.value=''}
const summary=computed(()=>target.value?.quote?.parts.map(p=>`${p.quantity}${p.type==='PIECE'?'筐':'公斤'}`).join(' / '))
const picker=ref<InstanceType<typeof WorkerPicker>>(),baseline=ref(''),lastReceipt=ref(''),workerSearching=ref(false)
const draftState=()=>JSON.stringify([worker.value,product.value,date.value,period.value,group.value,plot.value,targetPlot.value,source.value,note.value,reason.value,inputs.value,drafts.value])
const dirty=computed(()=>workerSearching.value||!!baseline.value&&draftState()!==baseline.value)
const actionLabel=computed(()=>mode.value==='MOVE'?'保存班组/地块归属':mode.value==='CORRECT'?'保存正确累计量':target.value?'保存本次增加量':'保存采摘')

const canLeave=protectForm(()=>dirty.value)
async function requestClose(){if(!busy.value&&await canLeave())emit('close')}
onMounted(async()=>{
  await nextTick();baseline.value=draftState();updateViewport()
  window.visualViewport?.addEventListener('resize',updateViewport)
  window.visualViewport?.addEventListener('scroll',updateViewport)
})
onBeforeUnmount(()=>{
  window.visualViewport?.removeEventListener('resize',updateViewport)
  window.visualViewport?.removeEventListener('scroll',updateViewport)

})
async function save(keep=false){
  if(busy.value)return
  if(looking.value){error.value='正在核对已有采摘记录，请稍候';return}
  error.value='';if(conflict.value){error.value='请先核对最新记录';return}
  if(workerSearching.value){error.value='工人搜索尚未确认。请从匹配列表选择，或按Escape保留原工人。';picker.value?.focus();return}
  if(!worker.value){error.value='尚未选择工人。请按姓名、工号、电话或默认班组搜索，再从匹配列表选择。';picker.value?.focus();return}
  if(!product.value||!rule.value){error.value='所选产品在该日期没有可用计费规则。请核对产品和日期，或联系老板配置。';return}
  if(target.value?.deleted){error.value='原记录已删除，请先在账本恢复原记录';return}
  if(mode.value!=='ADD'&&!sourceAvailable.value){error.value='原班组或地块已变化，请重新选择已有归属';return}
  if(mode.value!=='ADD'&&!reason.value.trim()){error.value='更正必须填写原因';return}
  if(late.value&&!target.value&&!note.value.trim()){error.value='往日补录必须填写说明';return}
  if(mode.value==='MOVE'&&(!target.value||source.value===sourceKey(group.value,plot.value))){error.value='请修改所属班组或地块';return}
  if(date.value>localDate()){error.value='不能录入未来日期';return}
  if(overlap.value){error.value=lookupError.value;return}
  if(queue.value.some(q=>q.operationId!==props.conflictId&&q.operation.workerId===worker.value&&q.operation.productId===product.value&&q.operation.workDate===date.value&&(q.operation.period===period.value||q.operation.period==='FD'||period.value==='FD'))){error.value='本机已有时段重叠的记录待处理，请先同步或核对';return}
  busy.value=true
  let focusNext=false
  try{
    const checks=mode.value==='MOVE'?[]:thresholds(currentProduct.value,rule.value,inputs.value)
    if(checks.length&&!await ask({title:'请核对本次采摘数量',detail:[currentProduct.value?.name,...checks].join('\n'),cancel:'返回修改',action:'确认数量正确'}))return
    if(mode.value!=='ADD'&&target.value){
      const before=target.value
      const change=mode.value==='MOVE'?'新归属 · '+retained.value:'所选班组与地块更正为 '+inputsLabel(inputs.value,rule.value)
      if(!await ask({title:mode.value==='MOVE'?'确认更正归属？':'确认更正累计量？',detail:[before.worker_name+' · '+before.work_date+' · '+before.product_name,'原记录 '+summary.value+' · '+money(before.quote?.amount),change,'原因 · '+reason.value].join('\n'),action:'确认更正'}))return
    }
    const clean:Inputs={...inputs.value,quantities:Object.fromEntries(Object.entries(inputs.value.quantities).filter(([key])=>rule.value?.stages.some(s=>s.key===key)))}
    const r=target.value
    const operation:Operation={operationId:crypto.randomUUID(),action:r?'UPDATE':'CREATE',recordId:r?.id||props.preserved?.recordId||crypto.randomUUID(),workerId:worker.value,workDate:date.value,period:period.value,productId:product.value,inputs:clean,note:note.value,version:currentVersion.value??r?.version??null,reason:reason.value,entry:{mode:mode.value,groupId:group.value,plotId:plot.value,...(mode.value==='MOVE'?{groupId:JSON.parse(source.value)[0],plotId:JSON.parse(source.value)[1],targetGroupId:group.value,targetPlotId:plot.value}:{}),inputs:clean}}
    const message=await submit(operation,props.conflictId)
    const disposition=message==='保存成功'?'accepted':'local'

    const who=boot.value?.workers.find(w=>w.id===worker.value)
    const quantity=inputsLabel(clean,rule.value)
    lastReceipt.value=`上一笔${disposition==='accepted'?'已入账':'已保存本机，待同步'}：${who?.name||''} ${who?.code||''} · ${boot.value?.products.find(p=>p.id===product.value)?.name||''} · ${quantity}。${message}`
    recentWorkers.value=[worker.value,...recentWorkers.value.filter(id=>id!==worker.value)].slice(0,4)
    const stay=keep&&!props.record&&!props.conflictId
    if(stay){keepEntering.value=true;resetAfterEntry();await nextTick();await nextTick();baseline.value=draftState();focusNext=true;}
    emit('saved',message,stay,operation.recordId)
  }catch(e){error.value='未保存：'+(e as Error).message;if(e instanceof OperationRejected&&e.result.status==='VERSION_CONFLICT'){conflict.value=e.result;showFieldError()}}
  finally{busy.value=false;if(focusNext){await nextTick();picker.value?.focus()}}
}
</script>
<template><div ref="sheet" class="modal-shade side-sheet harvest-sheet" @click.self="requestClose"><section class="modal editor" role="dialog" aria-modal="true" aria-labelledby="editor-title" :aria-busy="busy">
  <div class="modal-head"><div><p class="eyebrow">田间采摘 · {{keepEntering?'连续录入':mode==='MOVE'?'更正归属':mode==='CORRECT'?'更正数量':target?'增加采摘量':'新增采摘'}}</p><h2 id="editor-title">{{keepEntering?'连续录入':mode==='MOVE'?'更正班组与地块归属':mode==='CORRECT'?'更正采摘数量':target?'增加采摘量':'记一笔采摘'}}</h2></div><button class="field-toggle compact" :aria-pressed="preferences.field" @click="preferences.field=!preferences.field">田间模式</button><button class="icon-button" aria-label="关闭" :disabled="busy" @click="requestClose"><X/></button></div>
  <p v-if="lastReceipt" class="notice success last-receipt" role="status">{{lastReceipt}}</p><div class="editor-context" aria-label="本次采摘信息"><strong>{{workerDirectory.get(worker)?.name||'请选择工人'}} · {{boot?.products.find(p=>p.id===product)?.name||'请选择产品'}}</strong><span>{{date}} · {{period==='AM'?'上午':period==='FD'?'全天':'下午'}} · {{mode==='MOVE'?'更正归属':mode==='CORRECT'?'更正累计量':target?'本次增加量':'新增采摘'}}</span><span v-if="keepEntering||product">{{retained}}</span></div><p v-if="scopeChanged||lookupError" class="notice">{{lookupError||scopeChanged}}</p><p v-if="target" class="notice">原记录总量：{{summary||'待核对'}}。{{mode==='ADD'?'只填写本次增加量，保存后累计到原记录。':'核对所选数量组成，其他组成保持不变。'}}</p>
  <p v-if="target?.settled" class="notice">该记录已有账目快照，更正必须填写原因，原账单保留，应发工资会按最新数量更新。</p>
  <form @submit.prevent="save(keepEntering)"><fieldset class="editor-fields" :disabled="busy"><div class="form-grid entry-date"><label>实际采摘日期<DatePicker label="实际采摘日期" :model-value="date" @update:model-value="changeScope('date',$event)" :max="localDate()" :disabled="!!record" required/></label><fieldset class="period-field"><legend>采摘时段</legend><div class="segmented"><button type="button" :disabled="!!record" :class="{selected:period==='AM'}" @click="period='AM'"><Sun :size="17"/>上午</button><button type="button" :disabled="!!record" :class="{selected:period==='PM'}" @click="period='PM'"><Sunset :size="17"/>下午</button><button type="button" :disabled="!!record" :class="{selected:period==='FD'}" @click="period='FD'">全天</button></div></fieldset></div>
    <label v-if="mode!=='ADD'&&(compositions.length>1||!sourceAvailable)">选择原班组与地块<select :value="source" @change="selectSource" aria-label="原数量组成" required><option v-if="!sourceAvailable" value="" disabled>请重新选择归属</option><option v-for="c in compositions" :key="sourceKey(c.group_id,c.plot_id)" :value="sourceKey(c.group_id,c.plot_id)">{{c.group_name}} · {{c.plot_name}}</option></select></label>
    <template v-if="mode!=='CORRECT'">
    <label>本次所属班组（选填）<select v-model="group" aria-label="本次所属班组"><option value="">未分组</option><option v-for="g in groupOptions" :key="g.id" :value="g.id">{{g.name}}</option></select></label>
    <label>地块 / 大棚（选填）<select v-model="plot" aria-label="本次地块"><option value="">未指定地块</option><option v-for="p in boot?.plots?.filter(p=>p.active||target?.allocations?.some(a=>a.plot_id===p.id))" :key="p.id" :value="p.id">{{p.name}}</option></select></label>
    </template>
    <p v-if="mode==='MOVE'" class="notice">直接修改上方所属班组或地块，只转移选中的数量组成；总数量、工资不变。仅改地块无需重新核对。</p>
    <label v-if="!record&&boot?.groups?.length" class="check-label"><input v-model="onlyGroup" type="checkbox"/>只看本组工人</label>
    <div class="form-grid worker-fields"><WorkerPicker ref="picker" v-model="worker" @searching="workerSearching=$event" :workers="workers" :current-worker="workerDirectory.get(worker)" :disabled="!!record||busy"/><label>产品<select aria-label="产品" :value="product" @change="changeScope('product',$event)" :disabled="!!record" required><option value="" disabled>选择产品</option><optgroup v-for="c in boot?.categories.filter(c=>c.active)" :key="c.id" :label="c.name"><option v-for="p in boot?.products.filter(p=>p.active&&p.category_id===c.id)" :key="p.id" :value="p.id">{{p.name}}</option></optgroup></select></label></div>
    <div v-if="!record&&recentOptions.length" class="button-row recent-picks">最近录入<button v-for="w in recentOptions" :key="w.id" class="compact" type="button" @click="worker=w.id">{{w.name}} · {{w.code}}</button></div>
    <section v-if="rule&&mode!=='MOVE'" class="quantity-panel" @input="quantityEdited=true"><h3>{{mode==='ADD'?(target?'本次增加的工作量':'本次采摘量'):'本班组、本地块正确累计工作量'}}</h3><p class="muted">工资按整个时段的总量应用产品规则，班组数量不单独计薪。</p>
      <label v-if="rule.mode==='ALLOCATE'||rule.stages.some(s=>s.type==='WEIGHT')">重量单位<select aria-label="重量单位" :value="inputs.weightUnit" @change="changeUnit"><option value="kg">公斤</option><option value="jin">斤</option><option value="g">克</option></select></label>
      <WeightField v-if="rule.mode==='ALLOCATE'" :key="'total'+cycle" label="采摘总重量" :unit="inputs.weightUnit" v-model="inputs.totalWeight" :draft="drafts.totalWeight" @draft="drafts.totalWeight=$event" :capture="inputs.weighings?.totalWeight" @update:capture="capture('totalWeight',$event)"/>
      <template v-else><div v-for="s in rule.stages" :key="s.key+cycle"><WeightField v-if="s.type==='WEIGHT'" :label="s.label" :unit="inputs.weightUnit" v-model="inputs.quantities[s.key]" :draft="drafts[s.key]" @draft="drafts[s.key]=$event" :capture="inputs.weighings?.[s.key]" @update:capture="capture(s.key,$event)"/><label v-else>{{s.label}}（筐）<input :aria-label="s.label" v-model="inputs.quantities[s.key]" type="number" min="0" step="0.5" inputmode="decimal" placeholder="筐数"/></label></div></template>
    </section><p v-else-if="product&&!rule" class="notice danger">该日期没有可用的产品计费规则，请联系老板配置。</p>
    <EntryEstimate v-if="rule&&mode!=='MOVE'&&!looking" :inputs="inputs" :target="target" :rule="rule" :mode="mode" :date="date" :product="product" :group="group" :plot="plot"/>
    <label>{{late&&!target?'补录说明（必填）':'备注（选填）'}}<textarea v-model="note" @input="lastAutoNote='';editingNote=true" :required="late&&!target" maxlength="1000" rows="2"/></label>
    <label v-if="target||mode==='CORRECT'">修改原因{{mode!=='ADD'||target?.settled||late?'（必填）':'（选填）'}}<input v-model="reason" maxlength="1000" :required="mode!=='ADD'||!!target?.settled||late" :aria-label="mode!=='ADD'||target?.settled||late?'修改原因（必填）':'修改原因'" placeholder="说明更正或增加情况"/></label>
    <div v-if="conflict?.record" class="notice" role="alert"><ConflictComparison :current="conflict.record" :inputs="inputs" :mode="mode" :group="group" :plot="plot" :note="note"/><p>该记录已被【{{conflict.record.updated_name}}】更新，当前最新数量为 {{conflict.record.quote?.parts.map(p=>`${p.quantity}${p.type==='PIECE'?'筐':'公斤'}`).join(' / ')}}。输入仍保留，请核对。</p><div class="button-row"><button type="button" @click="resolveConflict(false)">以最新数量重新修改</button><button type="button" @click="resolveConflict(true)">保留我的输入，核对后重提</button></div></div>
    <p v-if="error" ref="bar" class="notice danger" role="alert">{{error}}</p><div class="modal-actions"><p class="muted">{{looking?'核对中…':online&&reachable?'联网提交':'先保存到本机'}}</p>
    <button v-if="!record&&!conflictId" type="button" :disabled="busy||looking" @click="e=>{if((e.currentTarget as HTMLButtonElement).form?.reportValidity())save(!keepEntering)}">{{keepEntering?'保存并退出':'保存并继续'}}</button>
    <button class="primary" data-quick-submit :disabled="busy||looking"><Save :size="18"/>{{busy?'保存中…':keepEntering?'保存并继续':actionLabel}}</button></div>
  </fieldset></form></section></div></template>
