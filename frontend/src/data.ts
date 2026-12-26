import Dexie, {type Table} from 'dexie'
import {ref,computed} from 'vue'
import type {Actor,Bootstrap,Harvest,Pending,Operation,SyncResult,Rule} from './types'

class LocalLedger extends Dexie {
  queue!:Table<Pending,string>; cache!:Table<{key:string;value:unknown},string>
  constructor(){super('farm-ledger-v1');this.version(1).stores({queue:'operationId,userId,state,createdAt',cache:'key'})}
}
export const db=new LocalLedger()
export const session=ref<{token:string;user:Actor}|null>(JSON.parse(localStorage.getItem('farm-session')||'null'))
export const boot=ref<Bootstrap|null>(null)
export const records=ref<Harvest[]>([])
export const queue=ref<Pending[]>([])
export const online=ref(navigator.onLine)
export const reachable=ref(true)
export const syncing=ref(false)
export const localError=ref('')
export const syncProgress=ref('')
export const saving=ref(false)
export const syncError=ref('')
export const lastSync=ref('')
export const pendingCount=computed(()=>queue.value.filter(q=>q.state==='pending').length)
export const conflictCount=computed(()=>queue.value.filter(q=>q.state!=='pending').length)
export class HttpError extends Error {constructor(public status:number,message:string){super(message)}}
export class OperationRejected extends Error {constructor(public result:SyncResult){super(result.message)}}
const activeSubmissions=new Set<string>()
let refreshGeneration=0
function mergeRecords(incoming:Harvest[],cached:Harvest[]){const merged=new Map(incoming.map(r=>[r.id,r]));for(const r of cached){const fresh=merged.get(r.id);if(!fresh||r.version>fresh.version)merged.set(r.id,r)}return [...merged.values()]}
export function localDate(){const d=new Date();return `${d.getFullYear()}-${String(d.getMonth()+1).padStart(2,'0')}-${String(d.getDate()).padStart(2,'0')}`}
export function activeRule(product:string,date:string):Rule|null {
  const rows=boot.value?.rules.filter(r=>r.product_id===product&&r.effective_date<=date&&(!r.end_date||r.end_date>=date)).sort((a,b)=>b.revision-a.revision)||[]
  return rows[0]?JSON.parse(rows[0].rule_json):null
}
export async function apiResponse(path:string,options:RequestInit={}):Promise<Response>{
  let response:Response
  try{response=await fetch('/api'+path,{...options,headers:{'Content-Type':'application/json',...(session.value?{Authorization:'Bearer '+session.value.token}:{}),...options.headers},signal:options.signal??AbortSignal.timeout(12000)})}catch(e){if(!options.signal?.aborted)reachable.value=false;throw e}
  reachable.value=![502,503,504].includes(response.status)&&!(response.status===500&&!response.headers.get('content-type')?.includes('json'))
  if(!response.ok){const error=await response.json().catch(()=>({message:'请求失败'}));if(response.status===401&&session.value)syncError.value='登录已过期，请重新登录；待同步记录仍保留';throw new HttpError(response.status,error.message||'请求失败')}
  return response
}
export async function api<T=any>(path:string,options:RequestInit={}):Promise<T>{
  return (await apiResponse(path,options)).json()
}
export async function loadQueue(){const uid=session.value?.user.id;const items=uid?await db.queue.where('userId').equals(uid).filter(q=>q.state!=='sending').sortBy('createdAt'):[];if(session.value?.user.id===uid)queue.value=items}
function mergeRetiredAllocations(record:any){
  if(!Array.isArray(record?.allocations))return
  const groups=new Map<string,any>()
  const sum=(a:unknown,b:unknown)=>{
    const scaled=(value:unknown)=>{const [whole,fraction='']=String(value??0).split('.');return BigInt(whole||0)*1000000n+BigInt(fraction.padEnd(6,'0').slice(0,6))}
    const value=scaled(a)+scaled(b);return `${value/1000000n}.${String(value%1000000n).padStart(6,'0')}`
  }
  for(const original of record.allocations){
    const row={...original};delete row.batch_id
    const key=JSON.stringify([row.group_id,row.plot_id]),previous=groups.get(key)
    if(!previous){groups.set(key,row);continue}
    const a=JSON.parse(previous.inputs_json),b=JSON.parse(row.inputs_json)
    for(const [name,value]of Object.entries(b.quantities||{}))a.quantities[name]=sum(a.quantities[name],value)
    if(a.totalWeight!=null||b.totalWeight!=null)a.totalWeight=sum(a.totalWeight,b.totalWeight)
    previous.inputs_json=JSON.stringify(a)
  }
  record.allocations=[...groups.values()]
}
export async function clearRetiredProductionCache(){
  await db.cache.toCollection().modify(entry=>{
    if(!entry.value||typeof entry.value!=='object')return
    const value=entry.value as any
    if(entry.key.endsWith(':bootstrap')){delete value.batches;delete value.sprays}
    if(entry.key.includes(':records:')&&Array.isArray(value))for(const record of value)mergeRetiredAllocations(record)
    if(entry.key.endsWith(':farm')&&value.rows)for(const kind of ['batch','activity','expense','costs'])delete value.rows[kind]
  })
  for(let i=localStorage.length-1;i>=0;i--){const key=localStorage.key(i);if(!key?.startsWith('farm-command:'))continue;try{if(['batch','activity','expense'].includes(JSON.parse(localStorage.getItem(key)||'{}').kind))localStorage.removeItem(key)}catch{/* Preserve other pending requests. */}}
}
export async function initialize(month:string){
  await clearRetiredProductionCache()
  if(!session.value)return
  const uid=session.value.user.id
  // Recover online requests with their original IDs after a reload.
  await db.queue.where('userId').equals(uid).filter(q=>q.state==='sending'&&!activeSubmissions.has(q.operationId)).modify({state:'pending',message:'上次提交结果尚未确认，等待自动同步'})
  const cached=await db.cache.get(uid+':bootstrap');if(session.value?.user.id!==uid)return;if(cached)boot.value=cached.value as Bootstrap
  const saved=await db.cache.get(uid+':records:'+month);if(session.value?.user.id!==uid)return;records.value=(saved?.value as Harvest[])||[]
  const last=await db.cache.get(uid+':lastSync');if(session.value?.user.id!==uid)return;lastSync.value=String(last?.value||'')
  await loadQueue()
  if(navigator.onLine){try{await refresh(month);await synchronize()}catch(e){if(!(e instanceof HttpError))reachable.value=false;syncError.value=(e as Error).message}}
}
export async function acceptEpoch(b:Bootstrap){
  if(!b.farmState)return false
  const cached=boot.value?.farmState?.epoch
  const staleQueue=await db.queue.filter(row=>row.operation.epoch!==b.farmState?.epoch).count()
  if((cached&&cached!==b.farmState.epoch)||(b.farmState.enforced&&staleQueue>0)){
    await db.transaction('rw',db.queue,db.cache,async()=>{await db.queue.clear();await db.cache.clear()})
    for(let i=localStorage.length-1;i>=0;i--){const key=localStorage.key(i);if(key?.startsWith('farm-command:'))localStorage.removeItem(key)}
    queue.value=[];records.value=[];boot.value=b;syncError.value='数据已重置，旧缓存和待传记录已作废，请重新加载';window.dispatchEvent(new Event('farm-reset'));return true
  }return false
}
export async function refresh(month:string){
  const current=session.value;if(!current)return
  const generation=++refreshGeneration
  const [b,r]=await Promise.all([api<Bootstrap>('/bootstrap'),api<Harvest[]>('/records?month='+month)])
  if(session.value?.user.id!==current.user.id||generation!==refreshGeneration)return
  await acceptEpoch(b)
  await db.transaction('rw',db.cache,async()=>{await db.cache.put({key:current.user.id+':bootstrap',value:b});const key=current.user.id+':records:'+month;const saved=await db.cache.get(key);const merged=mergeRecords(r,(saved?.value as Harvest[])||[]);await db.cache.put({key,value:merged});if(session.value?.user.id===current.user.id&&generation===refreshGeneration)records.value=mergeRecords(merged,records.value.filter(row=>row.work_date.startsWith(month)))})
  if(session.value?.user.id!==current.user.id||generation!==refreshGeneration)return
  boot.value=b;syncError.value='';reachable.value=true;window.dispatchEvent(new Event('farm-refreshed'))
  if(navigator.storage?.persist)void navigator.storage.persist()
}
async function storeOperation(operation:Operation,replaces?:string,state:Pending['state']='pending'){
  if(!session.value||!boot.value)throw new Error('请先联网登录并下载资料')
  const uid=session.value.user.id
  const prior=await db.transaction('rw',db.queue,async()=>{
    const existing=await db.queue.where('userId').equals(uid).toArray()
    if(replaces){const prior=existing.find(q=>q.operationId===replaces);if(!prior||prior.state==='sending'||(prior.state==='pending'&&prior.attempted))throw new Error('该操作已尝试发送，请先同步确认后再修改');await db.queue.delete(replaces)}
    if(existing.some(q=>q.operationId!==replaces&&q.operation.recordId===operation.recordId))throw new Error('这条记录有尚未处理的本机操作，请先同步或处理冲突')
    await db.queue.add({operationId:operation.operationId,userId:uid,operation,state,message:'已保存在本机，待同步',createdAt:Date.now(),attempted:state==='sending'});
    return existing.find(q=>q.operationId===replaces)
  })
  localError.value=''
  return prior
}
export async function enqueue(operation:Operation,replaces?:string){
  operation=JSON.parse(JSON.stringify(operation))
  if(boot.value?.farmState&&!operation.epoch)operation.epoch=boot.value.farmState.epoch
  await storeOperation(operation,replaces)
  await loadQueue();void synchronize()
}
async function cacheRecord(uid:string,record?:Harvest){
  if(!record)return
  refreshGeneration++
  const key=uid+':records:'+record.work_date.slice(0,7);const cache=await db.cache.get(key);const list=(cache?.value as Harvest[])||[]
  await db.cache.put({key,value:mergeRecords([record],list)})
}
export async function submit(operation:Operation,replaces?:string):Promise<string>{
  if(saving.value)throw new Error('正在处理上笔采摘，请稍候')
  saving.value=true
  try{return await submitOnce(operation,replaces)}
  catch(e){
    if(e instanceof Error&&/QuotaExceeded|DatabaseClosed|UnknownError|OpenFailed|InvalidState|AbortError|DataClone|TransactionInactive|ReadOnlyError/.test(e.name)){
      localError.value='本机保存失败，请检查浏览器可用空间，在同步中心核对后再操作。'
      throw new Error(localError.value)
    }
    throw e
  }finally{saving.value=false}
}
async function submitOnce(operation:Operation,replaces?:string):Promise<string>{
  // Freeze nested form metadata as a plain payload before IndexedDB or any await.
  operation=JSON.parse(JSON.stringify(operation))
  if(boot.value?.farmState&&!operation.epoch)operation.epoch=boot.value.farmState.epoch
  if(!navigator.onLine){await enqueue(operation,replaces);return '已保存在本机，联网后自动同步'}
  const current=session.value;if(!current)throw new Error('请先登录')
  const uid=current.user.id
  activeSubmissions.add(operation.operationId)
  let prior:Pending|undefined
  try{
    // Keep a crash-recovery receipt locally; normal online submissions never appear in the sync queue.
    prior=await storeOperation(operation,replaces,'sending')
    let result:SyncResult
    try{result=await api<SyncResult>('/records/operate',{method:'POST',headers:{Authorization:'Bearer '+current.token},body:JSON.stringify(operation)})}
    catch(e){
      if(e instanceof HttpError&&e.status>=400&&e.status<500)throw e
      reachable.value=false
      await db.queue.update(operation.operationId,{state:'pending',message:'提交结果尚未确认，等待自动同步'})
      await loadQueue()
      return '暂时无法确认提交结果，已保存在本机，稍后自动同步'
    }
    if(result.status!=='ACCEPTED')throw new OperationRejected(result)
    await db.transaction('rw',db.cache,db.queue,async()=>{await cacheRecord(uid,result.record);await db.queue.delete(operation.operationId)})
    if(session.value?.user.id===uid)await loadQueue()
    return operation.action==='DELETE'?'删除成功':operation.action==='RESTORE'?'恢复成功':'保存成功'
  }catch(e){
    if(e instanceof HttpError||e instanceof OperationRejected){
      await db.transaction('rw',db.cache,db.queue,async()=>{await db.queue.delete(operation.operationId);if(prior)await db.queue.put(prior);if(e instanceof OperationRejected)await cacheRecord(uid,e.result.record)})
      await loadQueue()
    }
    throw e
  }finally{activeSubmissions.delete(operation.operationId)}
}
let inFlight:Promise<void>|null=null
export function synchronize(){
  if(!session.value||!navigator.onLine)return Promise.resolve()
  if(inFlight)return inFlight
  inFlight=runSync().finally(()=>{inFlight=null});return inFlight
}
async function runSync(){
  if(!session.value||!navigator.onLine)return
  const current=session.value;const uid=current.user.id
  async function work(){
    if(session.value?.user.id!==uid)return
    syncing.value=true;syncProgress.value='';syncError.value=''
    try{
      if(boot.value?.farmState||!reachable.value){
        const fresh=await api<Bootstrap>('/bootstrap',{headers:{Authorization:'Bearer '+current.token}})
        if(session.value?.user.id!==uid||await acceptEpoch(fresh)||session.value?.user.id!==uid)return
        if(JSON.stringify(boot.value)!==JSON.stringify(fresh)){
          await db.cache.put({key:uid+':bootstrap',value:fresh})
          if(session.value?.user.id!==uid)return
          boot.value=fresh
        }
      }
      const pending=await db.transaction('rw',db.queue,async()=>{const list=(await db.queue.where('userId').equals(uid).filter(q=>q.state==='pending').sortBy('createdAt')).slice(0,100);for(const item of list)await db.queue.update(item.operationId,{attempted:true});return list})
      if(!pending.length||session.value?.user.id!==uid)return
      syncProgress.value='0/'+pending.length
      let processed=0
      const result=await api<{operationId:string;result:SyncResult}[]>('/sync',{method:'POST',headers:{Authorization:'Bearer '+current.token},body:JSON.stringify(pending.slice(0,100).map(q=>q.operation))})
      for(const item of result){
        const row=pending.find(p=>p.operationId===item.operationId);if(!row)continue
        if(item.result.status==='ACCEPTED'){
          const record=item.result.record
          await db.transaction('rw',db.cache,db.queue,async()=>{
            if(record){refreshGeneration++;const key=uid+':records:'+record.work_date.slice(0,7);const cache=await db.cache.get(key);const list=(cache?.value as Harvest[])||[];await db.cache.put({key,value:mergeRecords([record],list)})}
            await db.queue.delete(item.operationId)
          })
        }else await db.queue.update(item.operationId,{state:item.result.status==='REJECTED'?'rejected':'conflict',message:item.result.message,result:item.result})
        syncProgress.value=(++processed)+'/'+pending.length
      }
      lastSync.value=new Date().toLocaleString('zh-CN');await db.cache.put({key:uid+':lastSync',value:lastSync.value});reachable.value=true
      window.dispatchEvent(new Event('farm-synced'))
    }catch(e){syncError.value=(e as Error).message;if(!(e instanceof HttpError))reachable.value=false}
    finally{if(session.value?.user.id===uid)await loadQueue();syncing.value=false}
  }
  if(navigator.locks)await navigator.locks.request('farm-sync-'+uid,work);else await work()
}
export async function discard(id:string){
  await db.transaction('rw',db.queue,async()=>{
    const item=await db.queue.get(id)
    if(!item||item.userId!==session.value?.user.id)throw new Error('操作已变化，请刷新后核对')
    if(item.state==='sending'||item.state==='pending'&&item.attempted)throw new Error('这笔操作已尝试提交，请先确认提交结果')
    await db.queue.delete(id)
  })
  await loadQueue()
}
export async function login(username:string,password:string){
  const current=await api<{token:string;user:Actor}>('/login',{method:'POST',body:JSON.stringify({username,password})});session.value=current;localStorage.setItem('farm-session',JSON.stringify(current));boot.value=null;records.value=[];queue.value=[]
}
export async function logout(){
  const current=session.value
  localStorage.removeItem('farm-session');session.value=null;boot.value=null;records.value=[];queue.value=[]
  lastSync.value='';syncError.value='';localError.value=''
  try{if(current&&navigator.onLine)await fetch('/api/logout',{method:'POST',headers:{Authorization:'Bearer '+current.token},signal:AbortSignal.timeout(3000)})}catch{/* Offline logout preserves queued operations for the original account. */}
}
window.addEventListener('online',()=>{online.value=true;void synchronize()})
window.addEventListener('offline',()=>{online.value=false;reachable.value=false})
document.addEventListener('visibilitychange',()=>{if(document.visibilityState==='visible'){online.value=navigator.onLine;void synchronize()}})
setInterval(()=>{if(document.visibilityState==='visible')void synchronize()},15000)
