import {localDate} from './data'
export interface Span {from:string;to:string}
export function shift(date:string,days:number){
  const d=new Date(date+'T00:00:00Z')
  d.setUTCDate(d.getUTCDate()+days)
  return d.toISOString().slice(0,10)
}
export function wholeMonth(month=localDate().slice(0,7)):Span{
  const start=month+'-01'
  const end=new Date(start+'T00:00:00Z')
  end.setUTCMonth(end.getUTCMonth()+1,0)
  return {from:start,to:end.toISOString().slice(0,10)}
}
export function rangeOf(preset:string):Span{
  const today=localDate()
  if(preset==='本月')return wholeMonth()
  if(preset==='本周')return {from:shift(today,-((new Date(today+'T00:00:00Z').getUTCDay()+6)%7)),to:today}
  const day=preset==='昨天'?shift(today,-1):today
  return {from:day,to:day}
}
export function dateLabel(range:Span){
  return range.from===range.to?range.from:range.from+' 至 '+range.to
}
export function included(range:Span,d:string){return range.from<=d&&d<=range.to}
