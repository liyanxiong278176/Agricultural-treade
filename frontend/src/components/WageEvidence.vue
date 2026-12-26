<script setup lang="ts">
import {computed,ref,onMounted,onBeforeUnmount} from 'vue'
import {api} from '../data'
import {farmAmount} from '../farm'
import {money,quantity} from '../ui'
import {unitFactor} from '../entry'
import DataList from './DataList.vue'
const props=defineProps<{month?:string;workerId?:string;record?:any}>()
const emit=defineEmits<{close:[]}>()
const lines=ref<any[]>([]),history=ref<any[]>([]),error=ref(''),selected=ref<any>(null),loading=ref(true),historyLoading=ref(false),historyError=ref('')
let generation=0,disposed=false
const sortedLines=computed(()=>[...lines.value].sort((a,b)=>String(b.record.work_date).localeCompare(String(a.record.work_date))||String(b.record.period).localeCompare(String(a.record.period))||String(b.record.created_at||'').localeCompare(String(a.record.created_at||''))||String(b.record.id).localeCompare(String(a.record.id))))
const sortedHistory=computed(()=>[...history.value].sort((a,b)=>String(b.created_at).localeCompare(String(a.created_at))||String(b.id).localeCompare(String(a.id))))
function parse(raw:any){if(raw&&typeof raw==='object')return raw;try{return JSON.parse(raw)}catch{return null}}
function inputs(record:any){return parse(record.inputs_json)||{}}
function unit(input:any){return input?.weightUnit==='jin'?'斤':input?.weightUnit==='g'?'克':'公斤'}
function weighings(input:any):[string,any][]{return Object.entries(input?.weighings||{})}
function after(h:any){return parse(h.after_json)||{}}
function historyInput(h:any){return after(h).quantity_operation?.inputs||parse(after(h).inputs_json)||{}}
const actions:Record<string,string>={CREATE:'新增',ADD:'增加数量',UPDATE:'更正',CORRECT:'更正',DELETE:'删除',RESTORE:'恢复',REPRICE:'重新计价',MOVE:'更正归属',ADD_QUANTITY:'增加采摘量',CORRECT_QUANTITY:'更正数量',MOVE_PLOT:'更正班组/地块'}
function quantities(record:any){return record?.quote?.parts?.map((p:any)=>`${p.label}：${p.quantity} ${p.type==='PIECE'?'筐':'公斤'}`).join('；')||'—'}
const view=ref(props.record?'依据':'日期')
const breakdown=computed(()=>{
 const byDay=view.value==='日期'
 const group=new Map<string,{name:string;lines:any[];pieces:number;weight:number;cents:number}>()
 for(const l of sortedLines.value){
    const r=l.record,key=byDay?r.work_date:r.product_id
    const row=group.get(key)||{name:byDay?r.work_date:r.product_name,lines:[] as any[],pieces:0,weight:0,cents:0}
    row.lines.push(l)
    row.cents+=Math.round(Number(l.amount)*100)
    if(r.rule?.mode==='ALLOCATE'){
      const input=inputs(r)
      row.weight+=Number(input.totalWeight)/unitFactor(input.weightUnit)
    }else for(const p of r.quote?.parts||[]){
      if(p.type==='PIECE')row.pieces+=Number(p.quantity)
      else row.weight+=Number(p.quantity)
    }
    group.set(key,row)
 }
 return [...group.values()]
})
function closeEvidence(){generation++;selected.value=null;history.value=[];historyError.value='';historyLoading.value=false}
async function evidence(r:any){
  const current=++generation;selected.value=r;history.value=[];historyError.value='';historyLoading.value=true
  try{const result=await api('/records/'+r.id+'/history');if(!disposed&&current===generation)history.value=result}
  catch(e){if(!disposed&&current===generation)historyError.value=(e as Error).message}
  finally{if(!disposed&&current===generation)historyLoading.value=false}
}
async function load(){
  loading.value=true;error.value=''
  try{const result=props.record?[{record:props.record,amount:props.record.quote?.amount}]:(await api('/payroll?month='+props.month)).lines.filter((l:any)=>l.record.worker_id===props.workerId);if(disposed)return;lines.value=result}
  catch(e){if(!disposed)error.value=(e as Error).message}
  finally{if(!disposed)loading.value=false}
}
onMounted(load)
onBeforeUnmount(()=>{disposed=true;generation++})
</script>

<template>
  <div class="modal-shade side-sheet" @click.self="emit('close')">
    <section class="modal wage-modal" role="dialog" aria-modal="true" aria-labelledby="wage-evidence-title">
      <div class="modal-head"><h2 id="wage-evidence-title">{{sortedLines[0]?.record?.worker_name}} · 工资计算依据与变化</h2><button @click="emit('close')">关闭</button></div>
      <p class="muted">按采摘日期倒序，同一天下午在上午之前。阶段金额先合计，每笔四舍五入到分，月工资为各笔金额之和。1 公斤＝2 斤＝1000 克。</p>
      <div v-if="!record" class="segmented wage-views"><button v-for="tab in ['日期','产品','依据']" :key="tab" :aria-pressed="view===tab" @click="view=tab">{{tab==='依据'?'计算依据与变化':'按'+tab}}</button></div>
      <template v-if="!record&&view!=='依据'&&!loading&&!error">
        <details v-for="row in breakdown" :key="row.name" class="breakdown">
          <summary>{{row.name}} · {{quantity(row.pieces)}} 筐 / {{quantity(row.weight)}} 公斤 <strong>{{money(row.cents/100)}}</strong></summary>
          <button v-for="line in row.lines" :key="line.record.id" class="worker-line link-button" @click="evidence(line.record)">{{view==='日期'?line.record.product_name:line.record.work_date}} · {{line.record.period==='AM'?'上午':line.record.period==='FD'?'全天':'下午'}} · {{quantities(line.record)}} · {{money(line.amount)}} ›</button>
        </details>
        <p v-if="!breakdown.length" class="empty">本月没有该工人的有效采摘记录</p>
      </template>
      <DataList v-else :rows="sortedLines" :loading="loading" :failure="error" scope="工资计算明细" search-label="工人、日期或产品" @retry="load" v-slot="{items}">
        <div class="table-wrap evidence-table"><table>
          <caption class="sr-only">工资逐笔计算明细，按采摘日期和时段倒序</caption>
          <thead><tr><th>采摘日期 / 时段</th><th>工人 / 产品</th><th>采摘数量与计费单价</th><th class="numeric">本笔工资</th><th>适用计费规则</th><th>扣筐重依据</th><th>更正记录</th></tr></thead>
          <tbody><tr v-for="l in items" :key="l.record.id" :class="{'selected-evidence':selected?.id===l.record.id}">
            <td>{{l.record.work_date}}<small>{{l.record.period==='AM'?'上午':l.record.period==='FD'?'全天':'下午'}}</small></td>
            <td><strong>{{l.record.worker_name}}</strong><small>{{l.record.product_name}}</small></td>
            <td><table class="stage-table"><thead><tr><th>阶段</th><th>计薪数量</th><th>单价</th><th>精确金额</th></tr></thead><tbody><tr v-for="(p,i) in l.record.quote?.parts" :key="i"><td>{{p.label}}</td><td>{{p.quantity}} {{p.type==='PIECE'?'筐':'公斤'}}</td><td>{{p.rate}} 元／{{p.type==='PIECE'?'筐':'公斤'}}</td><td>{{p.amount}} 元</td></tr></tbody></table><span v-if="!l.record.quote?.parts?.length">暂无计费明细</span></td>
            <td class="numeric"><strong>¥{{farmAmount(l.record.quote?.amount)}}</strong><template v-if="l.settled!==undefined"><small>旧核算确认 ¥{{farmAmount(l.settled)}}</small><small>差额 ¥{{farmAmount(l.delta)}}</small></template></td>
            <td class="evidence-wrap"><template v-if="l.record.ruleVersion"><strong>版本 {{l.record.ruleVersion.revision}}</strong><small>生效：{{l.record.ruleVersion.effective_date}}</small><small v-if="l.record.ruleVersion.end_date">截止：{{l.record.ruleVersion.end_date}}</small><small>{{l.record.ruleVersion.change_reason||'未填写调整原因'}}</small></template><span v-else>暂无规则版本信息</span></td>
            <td class="evidence-wrap"><div v-for="[key,w] in weighings(inputs(l.record))" :key="key" class="weighing-line">总量 {{w.gross}} {{unit(inputs(l.record))}} − <template v-if="w.basketWeight!=null">单筐重 {{w.basketWeight}} {{unit(inputs(l.record))}} × {{w.count}} 筐</template><template v-else>扣重 {{w.tare}} {{unit(inputs(l.record))}}</template><small>筐重配置版本：{{w.basketRevision||'历史版本'}}</small></div><span v-if="!weighings(inputs(l.record)).length">未记录扣筐重依据</span></td>
            <td><button class="compact" :aria-pressed="selected?.id===l.record.id" @click="evidence(l.record)">查看更正依据</button></td>
          </tr></tbody>
        </table></div>
      </DataList>

    </section>
  </div>
  <Teleport to="body">
    <div v-if="selected" class="modal-shade correction-shade" @click.self="closeEvidence">
      <section class="modal wage-modal evidence-history" role="dialog" aria-modal="true" aria-labelledby="correction-evidence-title">
        <div class="modal-head"><h2 id="correction-evidence-title">更正及扣筐重依据</h2><button aria-label="关闭" @click="closeEvidence">关闭</button></div>
        <p>{{selected.worker_name}} · {{selected.work_date}} {{selected.period==='AM'?'上午':selected.period==='FD'?'全天':'下午'}} · {{selected.product_name}}</p>
        <p class="muted">按操作时间倒序排列。</p>
        <DataList :key="selected.id" :rows="sortedHistory" :show-search="false" :loading="historyLoading" :failure="historyError" scope="工资变更经过" empty-text="该笔记录暂无操作留痕。" @retry="evidence(selected)" v-slot="{items}">
          <div class="table-wrap history-table"><table><thead><tr><th>操作时间</th><th>操作人 / 行为</th><th>原因</th><th>更正前数量</th><th>更正后数量</th><th class="numeric">原金额</th><th class="numeric">新金额</th><th class="numeric">变化金额</th><th>扣筐重依据</th></tr></thead><tbody><tr v-for="h in items" :key="h.id">
            <td>{{h.created_at}}</td><td>{{h.actor_name}}<small>{{actions[h.action]||h.action}}</small></td><td class="evidence-wrap">{{h.reason||'首次登记／操作留痕'}}</td>
            <td class="evidence-wrap">{{quantities(after(h).calculation_before)}}</td><td class="evidence-wrap">{{quantities(after(h).calculation_after)}}</td>
            <td class="numeric">{{after(h).calculation_before?'¥'+farmAmount(after(h).calculation_before.quote?.amount):'—'}}</td><td class="numeric">{{after(h).calculation_after?'¥'+farmAmount(after(h).calculation_after.quote?.amount):'—'}}</td><td class="numeric">{{after(h).calculation_before&&after(h).calculation_after?'¥'+farmAmount(Number(after(h).calculation_after.quote?.amount||0)-Number(after(h).calculation_before.quote?.amount||0)):'—'}}</td>
            <td class="evidence-wrap"><div v-for="[key,w] in weighings(historyInput(h))" :key="key" class="weighing-line">总量 {{w.gross}} {{unit(historyInput(h))}} − <template v-if="w.basketWeight!=null">单筐重 {{w.basketWeight}} {{unit(historyInput(h))}} × {{w.count}} 筐</template><template v-else>扣重 {{w.tare}} {{unit(historyInput(h))}}</template><small>筐重配置版本：{{w.basketRevision||'历史版本'}}</small></div><span v-if="!weighings(historyInput(h)).length">未记录扣筐重依据</span></td>
          </tr></tbody></table></div>
        </DataList>
      </section>
    </div>
  </Teleport>
</template>

<style scoped>
.wage-modal{width:min(1480px,96vw);max-width:1480px}.evidence-table,.history-table{border:1px solid var(--line);border-radius:8px;overflow:auto}.evidence-table>table{min-width:1240px;width:100%}.history-table>table{min-width:1000px;width:100%}td{vertical-align:top}.evidence-wrap{white-space:normal;min-width:170px;max-width:260px;overflow-wrap:anywhere}small{display:block;line-height:1.7;margin-top:5px}.stage-table{min-width:350px;width:100%;border-collapse:collapse}.stage-table th,.stage-table td{padding:8px;font-size:12px;white-space:nowrap}.selected-evidence>td{background:var(--leaf-soft,#eaf3ef)}.weighing-line+.weighing-line{border-top:1px solid var(--line);padding-top:8px;margin-top:8px}.correction-shade{position:fixed;inset:0;z-index:500;display:flex;align-items:center;justify-content:center;padding:20px}.evidence-history{margin:0;max-height:90dvh;overflow:auto}.evidence-history .modal-head{position:sticky;top:-27px;background:var(--paper,#fff);z-index:2}.evidence-history h2{font-size:20px}.numeric{font-variant-numeric:tabular-nums}.numeric small{white-space:nowrap}.wage-modal>.muted{line-height:1.8}@media(max-width:800px){.wage-modal{width:100%;padding:18px}.modal-head h2{font-size:19px}.correction-shade{padding:12px}.evidence-history{border-radius:12px;max-height:90dvh}.evidence-history .modal-head{top:-18px}.evidence-history h2{font-size:19px}}
</style>
