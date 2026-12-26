import {ref,watch} from 'vue'
import {api,boot,db,HttpError,session,online,localDate} from './data'
export type FarmRow=Record<string,any>
export const farmRows=ref<Record<string,FarmRow[]>>({})
export const farmDownloaded=ref('')
export const farmError=ref('')
export const farmPending=ref(false)
function readPending(){
  farmPending.value=!!session.value&&!!pendingFarm()
}
watch(()=>session.value?.user.id,()=>{
  farmRows.value={}
  farmDownloaded.value=''
  farmError.value=''
  readPending()
},{immediate:true,flush:'sync'})
window.addEventListener('farm-reset',readPending)
window.addEventListener('storage',event=>{
  if(event.key===null||event.key==='farm-command:'+session.value?.user.id)readPending()
})
export const farmKinds=['customer','delivery','return','loss','receipt','refund','credit','stock','inventory','lots','accounts','issues']
export function nameOf(kind:string,id:string){return farmRows.value[kind]?.find(r=>r.id===id)?.name||id||'—'}
export function farmAmount(v:unknown){return v==null||v===''||!Number.isFinite(Number(v))?'—':Number(v).toLocaleString('zh-CN',{minimumFractionDigits:2,maximumFractionDigits:2})}
export function pendingFarm(){
  const key='farm-command:'+session.value?.user.id,raw=localStorage.getItem(key)
  if(raw){try{if(['layout','plot-map','batch','activity','expense','costs'].includes(JSON.parse(raw).kind)){localStorage.removeItem(key);return null}}catch{/* Keep unrelated incomplete requests for review. */}}
  return raw
}
export async function clearRetiredMapData(){
  for(let i=localStorage.length-1;i>=0;i--){
    const key=localStorage.key(i);if(!key?.startsWith('farm-command:'))continue
    try{if(['layout','plot-map','batch','activity','expense','costs'].includes(JSON.parse(localStorage.getItem(key)||'{}').kind))localStorage.removeItem(key)}catch{/* Preserve non-map requests. */}
  }
  await db.cache.toCollection().modify(entry=>{
    if(!entry.key.endsWith(':farm'))return
    const value=entry.value as {rows?:Record<string,FarmRow[]>}
    if(value?.rows)for(const kind of ['layout','batch','activity','expense','costs'])delete value.rows[kind]
  })
  for(const kind of ['layout','batch','activity','expense','costs'])delete farmRows.value[kind]
}
export async function loadFarm(){
  await clearRetiredMapData()
  const current=session.value;if(!current)return
  const key=current.user.id+':farm';const saved=await db.cache.get(key)
  if(session.value?.user.id!==current.user.id)return
  if(saved){const c=saved.value as any;if(c.formatVersion===3&&c.epoch===boot.value?.farmState?.epoch){farmRows.value=c.rows;farmDownloaded.value=c.date}else{farmRows.value={};farmDownloaded.value='';await db.cache.delete(key)}}else{farmRows.value={};farmDownloaded.value=''}
  if(!online.value)return
  const rows:Record<string,FarmRow[]>={};await Promise.all(farmKinds.map(async kind=>{rows[kind]=await api<FarmRow[]>('/farm/all/'+kind)}))
  if(session.value?.user.id!==current.user.id)return
  const date=new Date().toLocaleString('zh-CN');await db.cache.put({key,value:{rows,date,epoch:boot.value?.farmState?.epoch,formatVersion:3}});if(session.value?.user.id===current.user.id){farmRows.value=rows;farmDownloaded.value=date}
}
function removeRequest(key:string,raw:string){
  if(localStorage.getItem(key)===raw)localStorage.removeItem(key)
  readPending()
}
export async function retryFarm(){
  const current=session.value;if(!current)return
  pendingFarm()
  const key='farm-command:'+current.user.id,raw=localStorage.getItem(key);if(!raw)return
  try{const result=await api('/farm/operate',{method:'POST',headers:{Authorization:'Bearer '+current.token},body:raw});removeRequest(key,raw);if(session.value?.user.id===current.user.id)await loadFarm();return result}
  catch(e){if(e instanceof HttpError&&[400,409,422].includes(e.status))removeRequest(key,raw);throw e}
}
export async function saveFarm(kind:string,body:FarmRow,existing?:FarmRow,reason=''){
  if(['layout','plot-map','batch','activity','expense','costs'].includes(kind))throw new Error('该业务功能已移除')
  if(!online.value)throw new Error('此操作需要联网保存')
  if(pendingFarm())throw new Error('上一笔提交结果尚未确认，请先点击“确认上笔提交”')
  const uid=session.value?.user.id;if(!uid)throw new Error('请先登录')
  const request={operationId:crypto.randomUUID(),epoch:boot.value?.farmState?.epoch||'legacy',id:existing?.id||crypto.randomUUID(),kind,version:(kind==='plot'?existing?.revision:existing?.version)||null,reason,body:JSON.parse(JSON.stringify(body))}
  const raw=JSON.stringify(request),key='farm-command:'+uid;localStorage.setItem(key,raw)
  try{const result=await api('/farm/operate',{method:'POST',body:raw});removeRequest(key,raw);return result}
  catch(e){if(e instanceof HttpError&&[400,409,422].includes(e.status))removeRequest(key,raw);else if(session.value?.user.id===uid)farmError.value='提交结果尚未确认，请点击“确认上笔提交”，不要重复新建。';readPending();throw e}
}
export function newFarmForm(kind:string):FarmRow {
  const date=localDate()
  switch(kind){
    case 'customer':return {name:'',contact:'',phone:'',address:'',note:'',active:true}
    case 'delivery':return {customerId:'',date,lines:[{lineId:crypto.randomUUID(),lotId:'',stockUnit:'kg',stockQty:'',saleUnit:'kg',saleQty:'',price:''}]}
    case 'return':return {deliveryId:'',date,reason:'',amount:'',lines:[{lineId:'',quantity:'',disposition:'PENDING'}]}
    case 'loss':return {lotId:'',date,stockUnit:'kg',quantity:'',reason:''}
    case 'receipt':case 'refund':case 'credit':return {customerId:'',date,amount:'',method:'现金',reason:'',pending:false,allocations:[]}
    default:return {}
  }
}
