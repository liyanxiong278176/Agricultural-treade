<script setup lang="ts">
import {defineAsyncComponent,ref,computed,nextTick,onMounted,watch,onBeforeUnmount} from 'vue'
import {CloudUpload,Plus,Search,Sun,Sunset,CheckCircle2,X,TriangleAlert} from 'lucide-vue-next'
import WorkspaceShell from './components/WorkspaceShell.vue'
import LoginPage from './components/LoginPage.vue'
import ConflictComparison from './components/ConflictComparison.vue'
import ConfirmAction from './components/ConfirmAction.vue'
import {ask,answer,assistantFilters,discardChanges,errorText,hasEdits,money,refreshVersion} from './ui'
import {useRegisterSW} from 'virtual:pwa-register/vue'
import {prepareOfflineShell} from './offline-shell'
import {session,boot,records,queue,online,reachable,saving,initialize,refresh,login,logout,localDate,submit,api,synchronize,db,activeRule} from './data'
import type {Harvest,Operation,Pending} from './types'
import PageLoading from './components/PageLoading.vue'
import PageLoadError from './components/PageLoadError.vue'
import LedgerPage from './components/LedgerPage.vue'
const recent=ref('')
import {farmPending} from './farm'
const Dashboard=defineAsyncComponent({loader:()=>import('./components/Dashboard.vue'),loadingComponent:PageLoading,errorComponent:PageLoadError,delay:0})
const AssistantPage=defineAsyncComponent({loader:()=>import('./components/AssistantPage.vue'),loadingComponent:PageLoading,errorComponent:PageLoadError,delay:0})
import type {AssistantSource} from './assistant'
import RecordEditor from './components/RecordEditor.vue'
const SyncCenter=defineAsyncComponent({loader:()=>import('./components/SyncCenter.vue'),loadingComponent:PageLoading,errorComponent:PageLoadError,delay:0})
const CatalogPage=defineAsyncComponent({loader:()=>import('./components/CatalogPage.vue'),loadingComponent:PageLoading,errorComponent:PageLoadError,delay:0})
const PayrollPage=defineAsyncComponent({loader:()=>import('./components/PayrollPage.vue'),loadingComponent:PageLoading,errorComponent:PageLoadError,delay:0})
const DailyReviewPage=defineAsyncComponent({loader:()=>import('./components/DailyReviewPage.vue'),loadingComponent:PageLoading,errorComponent:PageLoadError,delay:0})
import DataList from './components/DataList.vue'
const ImportPage=defineAsyncComponent({loader:()=>import('./components/ImportPage.vue'),loadingComponent:PageLoading,errorComponent:PageLoadError,delay:0})
const PlotCostsPage=defineAsyncComponent({loader:()=>import('./components/PlotCostsPage.vue'),loadingComponent:PageLoading,errorComponent:PageLoadError,delay:0})
const WageEvidence=defineAsyncComponent(()=>import('./components/WageEvidence.vue'))
const evidenceRecord=ref<any>(null)
const FarmPage=defineAsyncComponent({loader:()=>import('./components/FarmPage.vue'),loadingComponent:PageLoading,errorComponent:PageLoadError,delay:0})
const page=ref(session.value && location.hash==='#assistant'?'assistant':'dashboard'),month=ref(localDate().slice(0,7)),payrollMonth=ref(''),error=ref(''),toast=ref(''),loading=ref(false),logging=ref(false)
let toastTimer:ReturnType<typeof setTimeout>|undefined
function clearToast(){if(toastTimer!==undefined)clearTimeout(toastTimer);toastTimer=undefined;toast.value=''}
function showToast(message:string){clearToast();toast.value=message;toastTimer=setTimeout(clearToast,3000)}
const editing=ref(false),selected=ref<Harvest|null>(null),preserved=ref<Operation|null>(null),conflictId=ref<string|undefined>(),logs=ref<any[]>([]),auditDetail=ref<any|null>(null)
const entryMode=ref<'ADD'|'CORRECT'|'MOVE'>('ADD'),continuous=ref(false),historyRows=ref<any[]|null>(null),historyId=ref('')
async function history(r:Harvest){historyId.value=r.id;try{historyRows.value=await api('/records/'+r.id+'/history')}catch(e){error.value=(e as Error).message}}
function auditQuantity(raw:string){const row=JSON.parse(raw);if(!row?.inputs_json)return '首次登记';const input=JSON.parse(row.inputs_json);const rule=activeRule(row.product_id,row.work_date);const unit=input.weightUnit==='jin'?'斤':input.weightUnit==='g'?'克':'公斤';return input.totalWeight!=null?input.totalWeight+' '+unit:Object.entries(input.quantities||{}).map(([key,value])=>{const stage=rule?.stages.find(s=>s.key===key);return (stage?.label||'工作量')+'：'+value+' '+(stage?.type==='PIECE'?'筐':unit)}).join(' / ')}
function increase(r:Harvest){edit(r);entryMode.value='ADD'}
function quantitySummary(r:Harvest){return r.quote?.parts.map(p=>p.quantity+' '+(p.type==='PIECE'?'筐':'公斤')+(r.quote!.parts.length>1?'（'+p.label+'）':'')).join(' / ')||'工作量待核对'}
function startContinuous(){create();continuous.value=true}
const autoConflict=ref<Pending|null>(null)
const operating=ref<string|null>(null)
const notifiedConflicts=new Set<string>()
watch(queue,(items)=>{const item=items.find(q=>q.result?.status==='VERSION_CONFLICT'&&q.result.record&&!q.result.record.deleted&&['CREATE','UPDATE'].includes(q.operation.action)&&!notifiedConflicts.has(q.operationId));if(item&&!autoConflict.value){notifiedConflicts.add(item.operationId);autoConflict.value=item}})
function resolveVersion(keepInput:boolean){const q=autoConflict.value;if(!q?.result?.record)return;autoConflict.value=null;page.value='sync';edit(q.result.record,keepInput?q.operation:null,q.operationId)}
const assistantSource=ref<AssistantSource>()
const isAdmin=computed(()=>session.value?.user.role==='ADMIN')
const pages=['dashboard','catalog','imports','records','daily','sync','payroll','plots','farm','assistant']
const assistantOpen=ref(page.value==='assistant')
if(assistantOpen.value)page.value='dashboard'
let previousScroll=0
function openAssistant(event:Event){void go('assistant',undefined,(event as CustomEvent<string[]>).detail)}
function returnFromAssistant(restore=true){
  assistantOpen.value=false
  assistantFilters.value=[]
  window.history.replaceState(null,'',location.pathname+location.search)
  if(restore)void nextTick(()=>window.scrollTo(0,previousScroll))
}
function keydown(e:KeyboardEvent){
  if(!session.value||assistantOpen.value||e.defaultPrevented||e.repeat||e.isComposing||e.ctrlKey||e.metaKey||e.shiftKey||!e.altKey)return
  if(document.querySelector('[aria-modal=true]')||(e.target as HTMLElement).closest('input,textarea,select,[contenteditable]'))return
  if(e.code==='KeyN'||e.code==='KeyC'){e.preventDefault();e.code==='KeyN'?create():startContinuous()}
}
function blockedDelete(r:Harvest){return deleteBlockedReason(r)||(queue.value.some(q=>q.operation.recordId===r.id)?'请先同步或处理这条记录的本机操作':'')}
const shellReady=ref(false)
const {offlineReady:cachedShell,needRefresh,updateServiceWorker}=useRegisterSW({immediate:true,onRegisteredSW(){void prepareOfflineShell(import.meta.env.DEV).then(()=>{shellReady.value=true}).catch(()=>{shellReady.value=false})},onRegisterError(){shellReady.value=false}})
const offlineReady=computed(()=>shellReady.value&&(cachedShell.value||!!navigator.serviceWorker.controller))
async function reload(){if(!session.value)return;loading.value=true;error.value='';try{await refresh(month.value);refreshVersion.value++;if(page.value==='audit'&&isAdmin.value)logs.value=await api('/audit')}catch(e){error.value=(e as Error).message}finally{loading.value=false}}
async function signIn(username:string,password:string){if(logging.value)return;logging.value=true;error.value='';try{await login(username,password);payrollMonth.value='';await initialize(month.value);page.value='dashboard'}catch(e){error.value=errorText(e)}finally{logging.value=false}}
async function go(key:string,source?:AssistantSource,filters:string[]=[]){
  if(saving.value||hasEdits()&&!await discardChanges())return
  if(key==='assistant'){
    previousScroll=window.scrollY
    assistantFilters.value=filters
    assistantOpen.value=true
    window.history.replaceState(null,'',location.pathname+location.search+'#assistant')
    return
  }
  if(assistantOpen.value)returnFromAssistant(false)
  if(key===page.value&&!source)return
  assistantSource.value=source
  if(key==='payroll')payrollMonth.value=source?.month||payrollMonth.value||localDate().slice(0,7)
  else if(source?.month)month.value=source.month
  page.value=key;error.value='';window.scrollTo(0,0)
  if(key==='audit'||key==='records')void reload()
}
function openAssistantSource(source:AssistantSource){
  const target=source.page==='weights'?'catalog':source.page
  if(pages.includes(target)||(target==='audit'&&isAdmin.value))go(target,{...source,page:target})
}
function create(){entryMode.value='ADD';continuous.value=false;if(!boot.value){error.value='请先联网下载基础资料';return}selected.value=null;preserved.value=null;conflictId.value=undefined;editing.value=true}
function edit(r:Harvest|null,p:Operation|null=null,cid?:string){entryMode.value=p?.entry?.mode||'CORRECT';continuous.value=false;selected.value=r;preserved.value=p;conflictId.value=cid;editing.value=true}
async function saved(message:string,keepOpen=false,recordId?:string){recent.value=recordId||'';refreshVersion.value++;if(!keepOpen)editing.value=false;showToast(message);await reloadCached()}
async function reloadCached(){if(!session.value)return;const cached=await db.cache.get(session.value.user.id+':records:'+month.value);if(cached)records.value=cached.value as Harvest[]}
async function operate(r:Harvest,action:'DELETE'|'RESTORE'){
  if(operating.value)return
  if(action==='DELETE'&&!canDelete(r)){error.value=deleteBlockedReason(r);return}
  const deleting=action==='DELETE'
  if(!await ask({title:deleting?'删除这笔采摘记录？':'恢复这笔采摘记录？',detail:[r.worker_name+' · '+r.work_date+' '+(r.period==='AM'?'上午':r.period==='FD'?'全天':'下午'),r.product_name+' · '+quantitySummary(r)+' · '+money(r.quote?.amount),deleting?'删除后会更新采摘和工资统计。保留操作日志，误删可以恢复。':'恢复后重新计入采摘和工资统计。'].join('\n'),danger:deleting,action:deleting?'确认删除':'确认恢复'}))return
  operating.value=r.id;error.value='';clearToast()
  try{const message=await submit({operationId:crypto.randomUUID(),action,recordId:r.id,workerId:r.worker_id,workDate:r.work_date,period:r.period,productId:r.product_id,inputs:JSON.parse(r.inputs_json),note:r.note,version:r.version,reason:action==='DELETE'?'删除误记记录':'恢复误删记录'});showToast(message)}catch(e){error.value=(e as Error).message}finally{operating.value=null;refreshVersion.value++;await reloadCached()}
}
function canEdit(r:Harvest){return !r.deleted}
function canRestore(r:Harvest){return isAdmin.value||(!r.settled&&(r.work_date===localDate()||r.created_by===session.value?.user.id))}
function deleteBlockedReason(r:Harvest){if(r.settled)return '该记录已纳入工资存档，不能直接删除，请通过更正处理';return isAdmin.value||r.created_by===session.value?.user.id?'':'仅可删除自己录入且尚未纳入工资存档的记录'}
function canDelete(r:Harvest){return !deleteBlockedReason(r)}
async function signOut(){
  if(saving.value||hasEdits()&&!await discardChanges())return
  const remaining=queue.value.length+Number(farmPending.value)
  if(remaining&&!await ask({title:'仍有 '+remaining+' 项本机操作',detail:'退出后仍归原账号保留，重新登录原账号才能继续同步。',action:'退出登录'}))return
  assistantOpen.value=false;assistantFilters.value=[];assistantSource.value=undefined;answer(false);recent.value=''
  editing.value=false;evidenceRecord.value=null;selected.value=null;preserved.value=null;conflictId.value=undefined;autoConflict.value=null;auditDetail.value=null;historyRows.value=null;logs.value=[];clearToast();error.value='';notifiedConflicts.clear();page.value='dashboard';await logout()}
const actionNames:Record<string,string>={ADD_QUANTITY:'增加采摘量',CORRECT_QUANTITY:'更正数量',DAILY_SIGN:'确认每日核对',PRINT_TEMPLATE:'调整打印模板',SAVE_GROUPS:'维护班组',SAVE_BASKETS:'维护筐重',CREATE:'新增记录',UPDATE:'修改记录',DELETE:'删除记录',RESTORE:'恢复记录',SETTLE:'确认月结',SUPPLEMENT:'确认补结算',PAYROLL_REPORT:'生成月度工资核对表',PUBLISH_RULE:'发布计费规则',SAVE_WORKERS:'维护工人',SAVE_PRODUCTS:'维护产品',SAVE_CATEGORIES:'维护类别',SAVE_USERS:'维护账号',SAVE_GROSSWEIGHTS:'维护毛重配置',PAYROLL_SNAPSHOT:'付款时保存账目快照',DEMO_INIT:'初始化演示资料'}
async function synced(){await reloadCached();if(navigator.onLine)await reload()}
onMounted(async()=>{window.addEventListener('ledger-assistant',openAssistant);window.addEventListener('keydown',keydown);try{await initialize(month.value)}catch(e){error.value=errorText(e)};window.addEventListener('farm-synced',synced)})
onBeforeUnmount(()=>{window.removeEventListener('ledger-assistant',openAssistant);window.removeEventListener('keydown',keydown);window.removeEventListener('farm-synced',synced);clearToast()})
watch(month,async()=>{await initialize(month.value)})
watch(isAdmin,(v)=>{if(!v&&!['dashboard','records','sync','daily','plots','farm','payroll','imports','catalog','assistant'].includes(page.value))page.value='dashboard'})
watch(session,(value)=>{if(!value){if(location.hash==='#assistant')window.history.replaceState(null,'',location.pathname+location.search)}})
</script>
<template>
  <LoginPage v-if="!session||logging" :busy="logging" :error="error" @login="signIn"/>
  <template v-else>
    <AssistantPage v-if="assistantOpen" :key="session.user.id" @source="openAssistantSource" @back="returnFromAssistant" @logout="signOut"/>
    <WorkspaceShell v-show="!assistantOpen" :page="page" :loading="loading" v-model:month="month" @go="go" @logout="signOut" @refresh="reload" @create="create">
      <template #banner><div v-if="needRefresh" class="update-banner no-print"><span>有新版本可用，本机未同步数据会保留。</span><button :disabled="!!queue.length||hasEdits()||saving" @click="updateServiceWorker()">{{queue.length?'请先处理待同步记录':'更新页面'}}</button></div>
      </template>
        <p v-if="error" class="notice danger" role="alert">{{error}}</p>
        <Dashboard v-if="page==='dashboard'" :month="month" @navigate="go" @continuous="startContinuous" @create="create"/>
        <LedgerPage v-if="page==='records'" :source="assistantSource" :recent="recent" :operating="operating" :blocked-delete="blockedDelete" :can-restore="canRestore"
          @sync="go('sync')" @edit="(r,mode)=>{edit(r);entryMode=mode}" @evidence="evidenceRecord=$event" @history="history" @operate="operate" @create="create" @continuous="startContinuous"/>
        <SyncCenter v-if="page==='sync'" @farm="go('farm')" @edit="edit" @changed="reloadCached"/>
        <DailyReviewPage v-if="page==='daily'" :key="assistantSource?.date" :initial-date="assistantSource?.date" @edit="r=>edit(r)" @evidence="evidenceRecord=$event"/>
        <ImportPage v-if="page==='imports'" :month="month"/>
        <PlotCostsPage v-if="page==='plots'" :month="month"/>
        <FarmPage v-if="page==='farm'" :key="JSON.stringify(assistantSource)" :month="month" :source="assistantSource" @navigate="go"/><PayrollPage v-if="page==='payroll'" v-model:month="payrollMonth" @issued="reload"/>
        <CatalogPage v-if="page==='catalog'" :key="assistantSource?.kind" :month="month" :recorder-view="!isAdmin" :initial-kind="assistantSource?.kind"/>
        <template v-if="page==='audit'&&isAdmin"><div class="page-intro"><div><p class="eyebrow">每一次变动，都留有记录</p><h1>操作日志</h1><p class="muted">显示最近 500 次业务操作，包含操作者、时间和前后数据。</p></div></div><DataList endpoint="/query/audit" :rows="logs" scope="操作日志" v-slot="{items}"><section class="panel table-wrap"><table><thead><tr><th>操作时间</th><th>操作人</th><th>行为</th><th>原因</th><th>明细</th></tr></thead><tbody><tr v-for="l in items" :key="l.id"><td>{{l.created_at}}</td><td>{{l.actor_name}}</td><td>{{actionNames[l.action]||l.action}}</td><td>{{l.reason||'—'}}</td><td><button class="compact" @click="auditDetail=l">查看前后值</button></td></tr></tbody></table><div v-if="!logs.length" class="empty">暂无操作日志。</div></section></DataList></template>
        <footer class="page-footer"><span>田间账本 · 农场采摘计件计重管理</span><span><CheckCircle2 :size="14"/>{{offlineReady?'离线页面已准备':'离线能力请先联网准备并验证'}}</span></footer>

    </WorkspaceShell>
  </template>
  <RecordEditor v-if="editing" :record="selected" :preserved="preserved" :conflict-id="conflictId" :mode="entryMode" :continuous="continuous" @close="editing=false" @saved="saved"/>
  <div v-if="autoConflict&&!editing&&!assistantOpen&&!hasEdits()" class="modal-shade"><section class="modal" role="alertdialog" aria-modal="true" aria-labelledby="version-conflict-title"><div class="modal-head"><h2 id="version-conflict-title">记录已被更新</h2><button class="icon-button" aria-label="稍后处理" @click="autoConflict=null"><X/></button></div><ConflictComparison v-if="autoConflict.result?.record" :current="autoConflict.result.record" :inputs="autoConflict.operation.inputs" :mode="autoConflict.operation.entry?.mode" :action="autoConflict.operation.action" :group="autoConflict.operation.entry?.groupId" :plot="autoConflict.operation.entry?.plotId" :target-group="autoConflict.operation.entry?.targetGroupId" :target-plot="autoConflict.operation.entry?.targetPlotId" :note="autoConflict.operation.note"/><p class="muted">再次提交仍检查最新版本；选择稍后处理也不会丢失输入。</p><div class="modal-actions"><button @click="resolveVersion(false)">以最新数量重新修改</button><button class="primary" @click="resolveVersion(true)">保留我的输入，核对后重提</button></div></section></div>
  <WageEvidence v-if="evidenceRecord" :record="evidenceRecord" @close="evidenceRecord=null"/><div v-if="historyRows" class="modal-shade" @click.self="historyRows=null"><section class="modal wide-modal" role="dialog" aria-modal="true" aria-label="数量修改记录"><div class="modal-head"><h2>数量修改记录</h2><button class="icon-button" aria-label="关闭" @click="historyRows=null"><X/></button></div><DataList endpoint="/query/history" :params="{recordId:historyId}" :rows="historyRows" scope="数量修改记录" v-slot="{items}"><div v-for="l in items" :key="l.id" class="history-item"><strong>{{actionNames[l.action]||l.action}} · {{l.actor_name}}</strong><small>{{l.created_at}}</small><p>{{l.reason||'—'}}</p><p v-if="JSON.parse(l.after_json)?.quantity_operation">班组：{{boot?.groups?.find(g=>g.id===JSON.parse(l.after_json).quantity_operation.groupId)?.name||'未分组'}}</p><div class="form-grid"><div><h3>修改前数量</h3><pre>{{auditQuantity(l.before_json)}}</pre></div><div><h3>修改后数量</h3><pre>{{auditQuantity(l.after_json)}}</pre></div></div></div></DataList><p v-if="!historyRows.length">暂无修改记录。</p></section></div>
  <div v-if="auditDetail" class="modal-shade" @click.self="auditDetail=null"><section class="modal wide-modal" role="dialog" aria-modal="true" aria-label="操作前后数据"><div class="modal-head"><h2>{{actionNames[auditDetail.action]||auditDetail.action}}</h2><button class="icon-button" aria-label="关闭" @click="auditDetail=null"><X/></button></div><p>{{auditDetail.actor_name}} · {{auditDetail.created_at}}</p><h3>操作前</h3><pre>{{JSON.stringify(JSON.parse(auditDetail.before_json),null,2)}}</pre><h3>操作后</h3><pre>{{JSON.stringify(JSON.parse(auditDetail.after_json),null,2)}}</pre></section></div>
  <div v-if="toast" class="toast" role="status"><TriangleAlert v-if="/未确认|无法确认|本机/.test(toast)" :size="20"/><CheckCircle2 v-else :size="20"/>{{toast}}</div>
  <ConfirmAction/>
</template>
