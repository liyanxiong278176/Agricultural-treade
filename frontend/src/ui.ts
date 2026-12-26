import {computed, onBeforeUnmount, ref, shallowRef, type Ref} from 'vue'

export const money=(amount:unknown)=>amount==null||amount===''||!Number.isFinite(Number(amount))?'—':'¥ '+Number(amount).toLocaleString('zh-CN',{minimumFractionDigits:2,maximumFractionDigits:2})
export const quantity=(n:number|string)=>Number(n).toLocaleString('zh-CN',{maximumFractionDigits:12})
export const errorText=(e:unknown)=>e instanceof Error?(/Failed to fetch|networkerror|timeout|aborted/i.test(e.message)?'连接暂时中断，请检查网络并重试':e.message):'暂时无法完成操作，请重试'

export interface Question {title:string;detail:string;action:string;cancel?:string;danger?:boolean;reason?:string}
export const question=shallowRef<Question|null>(null)
let resolveQuestion: ((accepted:boolean)=>void)|undefined
export function ask(options:Question):Promise<boolean>{
  if(question.value)return Promise.resolve(false)
  question.value=options
  return new Promise(resolve=>{resolveQuestion=resolve})
}
export function answer(accepted:boolean){
  question.value=null
  resolveQuestion?.(accepted)
  resolveQuestion=undefined
}
export const reasonInput=ref('')
export async function askReason(options:Question){
  if(question.value)return ''
  reasonInput.value=''
  return await ask(options)?reasonInput.value.trim():''
}
export function discardChanges(){
  return ask({title:'有尚未保存的内容',detail:'离开后将放弃本次修改，已保存的账目不会受影响。',action:'放弃修改',cancel:'继续填写',danger:true})
}
const guards=new Set<()=>boolean>()
export function protectForm(dirty:()=>boolean){
  guards.add(dirty)
  onBeforeUnmount(()=>guards.delete(dirty))
  return async()=>!dirty()||await discardChanges()
}
export function hasEdits(){return [...guards].some(fn=>fn())}
window.addEventListener('beforeunload',e=>{if(hasEdits()){e.preventDefault();e.returnValue=true}})

export const refreshVersion=ref(0)
export const assistantFilters=ref<string[]>([])
export function askAssistant(filters:string[]){
  window.dispatchEvent(new CustomEvent('ledger-assistant',{detail:filters.filter(Boolean)}))
}
export function useDraft(snapshot:()=>unknown,open:Ref<boolean> | (()=>boolean)){
  const baseline=ref('')
  const key=()=>JSON.stringify(snapshot())
  function remember(){baseline.value=key()}
  const dirty=computed(()=>Boolean(typeof open==='function'?open():open.value)&&baseline.value!==''&&baseline.value!==key())
  const canClose=protectForm(()=>dirty.value)
  return {remember,canClose,dirty}
}
