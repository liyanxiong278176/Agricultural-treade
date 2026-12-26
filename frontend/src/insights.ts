import type {Harvest,Inputs} from './types'
import type {FarmRow} from './farm'
import {included,type Span} from './range'

// The overview has the converted weight. Offline records include the original input and rule.
export function harvested(row:Harvest){
  if(row.pricing_error||!row.quote)return []
  if(row.harvestWeightKg!=null)return [{type:'WEIGHT',quantity:row.harvestWeightKg}]
  if(row.rule?.mode==='ALLOCATE'){
    const input:Inputs=JSON.parse(row.inputs_json)
    const kg=Number(input.totalWeight)/({kg:1,jin:2,g:1000}[input.weightUnit])
    return [{type:'WEIGHT',quantity:kg}]
  }
  return row.quote.parts
}

export function sums(rows:Harvest[]){
  let earned=0,kg=0,pcs=0,errors=0
  for(const row of rows){
    if(row.pricing_error||!row.quote){errors++;continue}
    earned+=Math.round(Number(row.quote.amount)*100)
    for(const part of harvested(row)){
      if(part.type==='WEIGHT')kg+=Number(part.quantity)
      else pcs+=Number(part.quantity)
    }
  }
  return {kg:Number(kg.toFixed(9)),pcs,earned:earned/100,errors}
}
export function aggregate<T>(rows:T[],key:(row:T)=>string,label:(row:T)=>string,value:(row:T)=>number,byDate=false){
  const map=new Map<string,{id:string;name:string;value:number}>()
  for(const row of rows){
    const id=key(row),n=value(row)
    if(!Number.isFinite(n))continue
    const point=map.get(id)||{id,name:label(row),value:0}
    point.value+=n
    map.set(id,point)
  }
  return [...map.values()].map(p=>({...p,value:Number(p.value.toFixed(9))})).sort((a,b)=>byDate?a.id.localeCompare(b.id):b.value-a.value)
}
export function salesSummary(rows:Record<string,FarmRow[]>,range:Span){
  const inRange=(r:FarmRow)=>!r.void&&included(range,r.date)
  const orders=rows.delivery.filter(inRange),receipts=rows.receipt.filter(inRange)
  const total=(values:FarmRow[],field:string)=>values.reduce((n,r)=>n+Math.round(Number(r[field])*100),0)/100
  const priced=orders.flatMap(o=>o.lines.filter((l:FarmRow)=>l.amount!=null).map((l:FarmRow)=>({...l,date:o.date})))
  return {orders,priced,sales:total(priced,'amount'),received:total(receipts,'amount'),unpaid:total(rows.accounts,'unpaid'),over:total(rows.accounts,'over'),
    pending:orders.filter(o=>o.lines.some((l:FarmRow)=>l.amount==null)).length,
    trend:aggregate<FarmRow>(priced,r=>r.date,r=>r.date,r=>Number(r.amount),true)}
}
