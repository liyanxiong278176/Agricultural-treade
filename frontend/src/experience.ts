import {ref} from 'vue'
type Task='harvest-add'|'harvest-correct'|'harvest-move'|'daily-read'|'payroll-preview'|'payroll-issue'
type Outcome='accepted'|'local'|'success'|'failed'|'cancelled'
type Sample={kind:'task';task:Task;outcome:Outcome;durationMs:number}|{kind:'performance';metric:'LCP'|'CLS'|'INP-estimate';value:number}
// Memory-only, bounded, opt-in observation. Never accepts names, input, URLs or ledger data.
export const experienceEnabled=ref(false)
export const experienceCount=ref(0)
let samples:Sample[]=[],observers:PerformanceObserver[]=[],flushMetrics:(()=>void)|undefined,observationEpoch=0
const limit=300
function append(sample:Sample){if(!experienceEnabled.value)return;samples=[...samples,sample].slice(-limit);experienceCount.value=samples.length}
export function beginTask(task:Task){const start=performance.now(),enabled=experienceEnabled.value,epoch=observationEpoch;let done=false;return(outcome:Outcome)=>{if(done)return;done=true;if(enabled&&epoch===observationEpoch)append({kind:'task',task,outcome,durationMs:Math.round(performance.now()-start)})}}
export function setExperienceEnabled(enabled:boolean){
  flushMetrics?.();observers.forEach(o=>o.disconnect());observers=[];flushMetrics=undefined
  observationEpoch++
  experienceEnabled.value=enabled
  if(!enabled)return
  let lcp:number|undefined,cls=0,windowValue=0,windowStart=0,lastShift=0
  const interactions=new Map<number,number>()
  function observe(type:string,callback:(entries:PerformanceEntry[])=>void){try{const observer=new PerformanceObserver(list=>callback(list.getEntries()));observer.observe({type,buffered:false,...(type==='event'?{durationThreshold:40}:{})});observers.push(observer)}catch{/* Browser does not expose this metric. */}}
  observe('largest-contentful-paint',entries=>{lcp=entries.at(-1)?.startTime})
  observe('layout-shift',entries=>{for(const entry of entries){const shift=entry as PerformanceEntry&{value:number;hadRecentInput:boolean};if(shift.hadRecentInput)continue;if(shift.startTime-lastShift>1000||shift.startTime-windowStart>5000){windowValue=0;windowStart=shift.startTime}windowValue+=shift.value;lastShift=shift.startTime;cls=Math.max(cls,windowValue)}})
  observe('event',entries=>{for(const entry of entries){const id=(entry as PerformanceEntry&{interactionId?:number}).interactionId;if(id){interactions.set(id,Math.max(interactions.get(id)||0,entry.duration));if(interactions.size>500)interactions.delete(interactions.keys().next().value!)}}})
  flushMetrics=()=>{if(lcp!==undefined){append({kind:'performance',metric:'LCP',value:Math.round(lcp)});lcp=undefined}if(cls>0){append({kind:'performance',metric:'CLS',value:Number(cls.toFixed(4))});cls=0}if(interactions.size){const ordered=[...interactions.values()].sort((a,b)=>b-a);append({kind:'performance',metric:'INP-estimate',value:ordered[Math.min(ordered.length-1,Math.floor(ordered.length/50))]!});interactions.clear()}}
}
export function clearExperience(){observationEpoch++;observers.forEach(o=>o.disconnect());observers=[];flushMetrics=undefined;experienceEnabled.value=false;samples=[];experienceCount.value=0}
export function exportExperience(){flushMetrics?.();const blob=new Blob([JSON.stringify({schema:1,note:'仅本次标签页主动开启期间；INP为观测估计，不是全站p75；未采集身份、账目或输入内容',samples},null,2)],{type:'application/json'});const url=URL.createObjectURL(blob),a=document.createElement('a');a.href=url;a.download='本机体验观察.json';a.click();setTimeout(()=>URL.revokeObjectURL(url),1000)}
document.addEventListener('visibilitychange',()=>{if(document.visibilityState==='hidden')flushMetrics?.()})
