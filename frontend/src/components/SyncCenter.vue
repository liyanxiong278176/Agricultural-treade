<script setup lang="ts">
import {ref,computed} from 'vue'
import {farmPending} from '../farm'
import {ask} from '../ui'
import ConflictComparison from './ConflictComparison.vue'
import {online,localError,saving} from '../data'
import DataList from './DataList.vue'
import {RefreshCw,CheckCircle2,AlertTriangle,CloudUpload} from 'lucide-vue-next'
import {queue,pendingCount,conflictCount,synchronize,syncing,lastSync,syncError,discard,submit,loadQueue,boot,db,activeRule} from '../data'
import type {Harvest,Operation,Pending} from '../types'
const emit=defineEmits<{farm:[];edit:[record:Harvest|null,preserved:Operation|null,conflictId:string];changed:[]}>()
const error=ref(''),state=ref('')
const choices={conflict:'数据冲突',rejected:'校验失败',unknown:'等待确认',pending:'待上传'}
function category(q:Pending):keyof typeof choices{return q.state==='pending'&&!q.attempted?'pending':q.state==='conflict'?'conflict':q.state==='rejected'?'rejected':'unknown'}
const counts=computed(()=>Object.keys(choices).map(k=>{const key=k as keyof typeof choices;return {key,title:choices[key],count:queue.value.filter(q=>category(q)===key).length}}))
const searchable=computed(()=>queue.value.filter(q=>!state.value||category(q)===state.value).map(q=>({...q,searchText:label(q)})).sort((a,b)=>Object.keys(choices).indexOf(category(a))-Object.keys(choices).indexOf(category(b))))
const actions={CREATE:'新增采摘',UPDATE:'修改采摘',DELETE:'删除采摘',RESTORE:'恢复采摘'}
const working=ref(false)
async function run(task:()=>Promise<void>){
  if(working.value||syncing.value||saving.value)return
  working.value=true;error.value=''
  try{await task()}catch(e){error.value=(e as Error).message}finally{working.value=false}
}
function label(q:Pending){return `${boot.value?.workers.find(w=>w.id===q.operation.workerId)?.name||'工人'} · ${q.operation.workDate} ${q.operation.period==='AM'?'上午':q.operation.period==='FD'?'全天':'下午'} · ${boot.value?.products.find(p=>p.id===q.operation.productId)?.name||'产品'}`}
function quantity(q:Pending){if(q.operation.entry?.mode==='MOVE')return '归属：'+(boot.value?.groups?.find(g=>g.id===q.operation.entry?.groupId)?.name||'未分组')+' / '+(boot.value?.plots?.find(p=>p.id===q.operation.entry?.plotId)?.name||'未指定地块')+' → '+(boot.value?.groups?.find(g=>g.id===(q.operation.entry?.targetGroupId??q.operation.entry?.groupId))?.name||'未分组')+' / '+(boot.value?.plots?.find(p=>p.id===q.operation.entry?.targetPlotId)?.name||'未指定地块')+'（总量与工资不变）';const input=q.operation.inputs;const unit=input.weightUnit==='kg'?'公斤':input.weightUnit==='jin'?'斤':'克';if(input.totalWeight!==null)return '总重量 '+input.totalWeight+' '+unit;const rule=activeRule(q.operation.productId,q.operation.workDate);return Object.entries(input.quantities).map(([key,value])=>{const stage=rule?.stages.find(s=>s.key===key);return `${stage?.label||key} ${value} ${stage?.type==='PIECE'?'筐':unit}`}).join(' / ')}
async function remove(q:Pending){if(await ask({title:'舍弃这项本机操作？',detail:label(q)+'\n'+quantity(q)+'\n仅舍弃本机操作，不删除后台记录。请确认已核对。',action:'确认舍弃',danger:true})){await discard(q.operationId);emit('changed')}}
async function edit(q:Pending,preserve:boolean){if(!q.result?.record)return;emit('edit',q.result.record,preserve?q.operation:null,q.operationId)}
async function restore(q:Pending){try{if(!q.result?.record||!await ask({title:'恢复原采摘记录？',detail:label(q)+' · 原记录将重新计入统计。',action:'确认恢复'}))return;const r=q.result.record;await submit({...q.operation,operationId:crypto.randomUUID(),action:'RESTORE',recordId:r.id,version:r.version,inputs:JSON.parse(r.inputs_json)},q.operationId);emit('changed')}catch(e){error.value=(e as Error).message}}
async function retry(q:Pending){await db.queue.update(q.operationId,{state:'pending'});await loadQueue();await synchronize()}
</script>
<template><div class="page-intro"><div><p class="eyebrow">从本机到农场账本</p><h1>同步中心</h1><p class="muted">待同步与冲突都保留在这台设备，切换账号后仍归原账号所有。</p></div><button class="primary" :disabled="syncing||working||!online||saving" @click="run(synchronize)"><RefreshCw :size="18" :class="{spin:syncing}"/>{{syncing?'正在同步':'立即同步'}}</button></div>
  <p v-if="farmPending" class="notice">有 1 笔销售经营提交结果待确认，请先核对原请求。<button @click="emit('farm')">前往销售经营</button></p>
  <div class="sync-metrics"><button v-for="item in counts" :key="item.key" :aria-pressed="state===item.key" :class="{'needs-review':item.count&&['conflict','rejected'].includes(item.key)}" @click="state=state===item.key?'':item.key">{{item.title}}<strong>{{item.count}}</strong></button></div>
  <p class="muted">最近一次同步处理时间 · {{lastSync||'暂无回执'}} <button v-if="state" class="link-button" @click="state=''">查看全部</button></p>
  <p v-if="syncError||error||localError" class="notice danger">{{error||localError||syncError}}</p>
  <div v-if="!queue.length&&!localError" class="empty panel"><CheckCircle2 :size="42"/><h2>没有待处理的本机采摘操作</h2><p>新的离线记录会先保存在这里，联网后自动发送。</p></div>
  <DataList v-if="queue.length" :rows="searchable" scope="同步操作" v-slot="{items}"><article v-for="q in items" :key="q.operationId" class="panel sync-item"><div class="section-title"><h3>{{label(q)}}</h3><span class="tag" :class="q.state==='pending'?'warning':'error'">{{choices[category(q)]}}</span></div><p>{{q.message}}</p><p class="muted">本机数量：{{quantity(q)}}</p><p class="muted">{{new Date(q.createdAt).toLocaleString('zh-CN')}} · {{actions[q.operation.action as keyof typeof actions]}}</p>
    <ConflictComparison v-if="q.result?.record" :current="q.result.record" :inputs="q.operation.inputs" :mode="q.operation.entry?.mode" :action="q.operation.action" :group="q.operation.entry?.groupId" :plot="q.operation.entry?.plotId" :target-group="q.operation.entry?.targetGroupId" :target-plot="q.operation.entry?.targetPlotId" :note="q.operation.note"/>
    <p v-if="q.result?.status==='VERSION_CONFLICT'" class="notice">该记录已被【{{q.result.record?.updated_name}}】更新。你的输入已保留，请核对后再次提交；提交仍会检查最新版本。</p>
    <fieldset class="editor-fields button-row" :disabled="working||saving||syncing"><button v-if="category(q)==='unknown'" :disabled="!online" @click="run(synchronize)">确认提交结果</button><button v-if="q.state==='pending'&&!q.attempted&&q.operation.action==='CREATE'" @click="emit('edit',null,q.operation,q.operationId)">编辑本机记录</button><template v-if="q.result?.record&&!q.result.record.deleted&&['CREATE','UPDATE'].includes(q.operation.action)"><button @click="edit(q,false)">以最新记录重新修改</button><button v-if="q.result.status==='VERSION_CONFLICT'" class="primary" @click="edit(q,true)">保留我的输入，核对后重提</button></template><p v-if="q.result?.record&&['DELETE','RESTORE'].includes(q.operation.action)" class="notice">请核对后台记录。可舍弃本机操作后，回到账本按最新状态处理。</p><button v-if="q.result?.record?.deleted&&q.operation.action!=='DELETE'" class="primary" @click="run(()=>restore(q))">恢复原记录</button><button v-if="q.state==='rejected'" :disabled="!online" @click="run(()=>retry(q))">重新校验</button><button v-if="category(q)!=='unknown'" class="text-danger" @click="run(()=>remove(q))">舍弃本机操作</button></fieldset>
  </article></DataList>
</template>
