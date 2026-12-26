import {computed} from 'vue'
import {boot} from './data'
import type {Worker} from './types'

// Older offline caches store groups separately from workers.
const groupNames=computed(()=>new Map(boot.value?.groups?.map(g=>[g.id,g.name])))
export const workerDirectory=computed(()=>new Map(boot.value?.workers.map(w=>[w.id,{
  ...w,group_name:groupNames.value.get(w.group_id||'')??w.group_name
}])))

export function matchesWorker(w:Pick<Worker,'name'|'code'|'phone'|'group_name'>,query:string){
  const q=query.trim().toLowerCase()
  return !q||[w.code,w.name,w.phone,w.group_name].some(value=>value?.toLowerCase().includes(q))
}

export function matchesWorkerRow(id:string,code:string,name:string,groupName:string|null|undefined,query:string){
  const worker=workerDirectory.value.get(id)
  return matchesWorker({code,name,phone:worker?.phone||'',
    group_name:groupName===undefined?worker?.group_name:groupName},query)
}
