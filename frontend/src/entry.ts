import type {Inputs,Rule,Product} from './types'
import {quantity} from './ui'

export type BasketDraft={enabled:boolean;basketId:string;total:string;count:string}
export const unitFactor=(unit:string)=>unit==='jin'?2:unit==='g'?1000:1
export const unitLabel=(unit:string)=>unit==='jin'?'斤':unit==='g'?'克':'公斤'
export function inputsLabel(input:Inputs,rule?:Rule|null){
  if(input.totalWeight!=null&&input.totalWeight!=='')return quantity(input.totalWeight)+' '+unitLabel(input.weightUnit)
  return Object.entries(input.quantities||{}).filter(([,value])=>value!=null&&value!=='').map(([key,value])=>{
    const stage=rule?.stages.find(s=>s.key===key)
    return (stage?stage.label+' ':'')+quantity(value)+' '+(stage?.type==='PIECE'?'筐':stage?unitLabel(input.weightUnit):'（单位待核对）')
  }).join(' / ')||'—'
}
export function thresholds(product:Product|undefined,rule:Rule,input:Inputs){
  if(!product)return []
  let kg=Number(input.totalWeight||0)/unitFactor(input.weightUnit),pieces=0
  if(rule.mode==='SEGMENTS')for(const stage of rule.stages){
    const n=Number(input.quantities[stage.key]||0)
    if(stage.type==='WEIGHT')kg+=n/unitFactor(input.weightUnit)
    else pieces+=n
  }
  const messages:string[]=[]
  if(product.warn_kg&&kg>product.warn_kg)messages.push('本次 '+quantity(kg)+' 公斤，提醒值 '+quantity(product.warn_kg)+' 公斤')
  if(product.warn_pieces&&pieces>product.warn_pieces)messages.push('本次 '+quantity(pieces)+' 筐，提醒值 '+quantity(product.warn_pieces)+' 筐')
  return messages
}
export function compatible(a:Rule|null,b:Rule|null){
  if(!a||!b||a.mode!==b.mode)return false
  if(a.mode==='ALLOCATE')return true
  return a.stages.length===b.stages.length&&a.stages.every((s,i)=>s.type===b.stages[i].type&&(a.stages.length===1||s.label===b.stages[i].label))
}
export function mapFields<T>(values:Record<string,T>,a:Rule,b:Rule):Record<string,T>{
  if(a.mode==='ALLOCATE')return values
  const result:Record<string,T>={}
  a.stages.forEach((stage,i)=>{if(values[stage.key]!=null)result[b.stages[i].key]=values[stage.key]})
  return result
}
