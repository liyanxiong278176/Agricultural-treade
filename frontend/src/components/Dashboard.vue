<script setup lang="ts">
import {computed,onMounted,onBeforeUnmount,ref,watch,nextTick} from 'vue'
import type {ECharts} from 'echarts/core'
import {Sprout,NotebookPen,Users,Coins,ArrowUpRight} from 'lucide-vue-next'
import {records,boot} from '../data'
import DataList from './DataList.vue'
import {ledgerTheme} from '../theme'
defineProps<{month:string}>()
const emit=defineEmits<{navigate:[page:string];create:[]}>()
const valid=computed(()=>records.value.filter(r=>!r.deleted))
const amount=computed(()=>valid.value.reduce((n,r)=>n+Number(r.quote?.amount||0),0))
const metric=ref('money')
const unit=computed(()=>metric.value==='money'?'元':metric.value==='WEIGHT'?'公斤':'筐')
const metricName=computed(()=>metric.value==='money'?'工资':metric.value==='WEIGHT'?'采摘重量':'采摘筐数')
const tableGroup=ref('product')
const dataRows=computed(()=>{
  const values=new Map<string,number>()
  for(const r of valid.value){const name=tableGroup.value==='worker'?r.worker_name:tableGroup.value==='day'?r.work_date:r.product_name;const value=metric.value==='money'?Number(r.quote?.amount||0):(r.quote?.parts||[]).filter(p=>p.type===metric.value).reduce((sum,p)=>sum+Number(p.quantity),0);values.set(name,(values.get(name)||0)+value)}
  return [...values].map(([name,value])=>({name,value})).sort((a,b)=>tableGroup.value==='day'?a.name.localeCompare(b.name):b.value-a.value)
})
const chartA=ref<HTMLElement>(),chartB=ref<HTMLElement>(),chartC=ref<HTMLElement>()
let charts:ECharts[]=[],initializeChart:typeof import('../chart-engine')['init']|undefined,disposed=false
const chartReady=ref(false),chartError=ref('')
async function prepareCharts(){try{const engine=await import('../chart-engine');if(disposed)return;initializeChart=engine.init;render();chartReady.value=true}catch{if(!disposed)chartError.value='统计图资源未能加载。下方统计数据表仍可查看，联网后可重新打开页面。'}}
function reopen(){window.location.reload()}
function render(){
  if(!initializeChart||!chartA.value||!chartB.value||!chartC.value)return
  if(!charts.length)charts=[initializeChart(chartA.value),initializeChart(chartB.value),initializeChart(chartC.value)]
  const byProduct:Record<string,number>={},byWorker:Record<string,number>={},days:Record<string,number>={}
  for(const r of valid.value){const value=metric.value==='money'?Number(r.quote?.amount||0):(r.quote?.parts||[]).filter(p=>p.type===metric.value).reduce((sum,p)=>sum+Number(p.quantity),0);if(value===0)continue;byProduct[r.product_name]=(byProduct[r.product_name]||0)+value;byWorker[r.worker_name]=(byWorker[r.worker_name]||0)+value;days[r.work_date]=(days[r.work_date]||0)+value}
  const names=Object.keys(byProduct).sort((a,b)=>byProduct[a]-byProduct[b]);const palette=getComputedStyle(document.documentElement);const color=palette.getPropertyValue('--green').trim();const text=palette.getPropertyValue('--muted').trim();const line=palette.getPropertyValue('--line').trim();const paper=palette.getPropertyValue('--paper').trim();const dark=ledgerTheme.value==='dark'
  for(const chart of charts)chart.setOption({textStyle:{color:text},tooltip:{backgroundColor:paper,borderColor:line,textStyle:{color:text}},legend:{textStyle:{color:text}}})
  charts[0].setOption({textStyle:{fontFamily:'Microsoft YaHei, sans-serif',color:text},tooltip:{trigger:'axis'},grid:{left:65,right:30,top:15,bottom:25},xAxis:{axisLabel:{color:text},nameTextStyle:{color:text},type:'value',name:unit.value,splitLine:{lineStyle:{color:line}}},yAxis:{axisLabel:{color:text},nameTextStyle:{color:text},type:'category',data:names,axisLine:{show:false},axisTick:{show:false}},series:[{type:'bar',data:names.map(n=>byProduct[n]),barWidth:20,itemStyle:{color,borderRadius:[0,4,4,0]}}]})
  charts[1].setOption({color:['#195C48','#548E77','#9DC2AE','#B88724','#7F929D','#476D83'],tooltip:{trigger:'item',formatter:'{b}: {c} '+unit.value+' ({d}%)'},legend:{bottom:0,type:'scroll'},series:[{type:'pie',radius:['45%','70%'],center:['50%','43%'],data:Object.entries(byWorker).map(([name,value])=>({name,value})),label:{show:false},itemStyle:{borderWidth:3,borderColor:paper}}]})
  const dates=Object.keys(days).sort();charts[2].setOption({tooltip:{trigger:'axis'},grid:{left:55,right:25,top:25,bottom:30},xAxis:{axisLabel:{color:text},nameTextStyle:{color:text},type:'category',data:dates.map(d=>d.slice(5)),boundaryGap:false,axisLine:{lineStyle:{color:line}}},yAxis:{axisLabel:{color:text},nameTextStyle:{color:text},type:'value',name:metricName.value+' / '+unit.value,splitLine:{lineStyle:{color:line}}},series:[{type:'line',smooth:true,data:dates.map(d=>days[d]),symbolSize:6,lineStyle:{color,width:3},itemStyle:{color},areaStyle:{color:dark?palette.getPropertyValue('--leaf-soft').trim():'#e5eee2'}}]})
}
const resize=()=>charts.forEach(c=>c.resize())
onMounted(()=>void prepareCharts());watch(valid,async()=>{await nextTick();render()},{deep:true});window.addEventListener('resize',resize);onBeforeUnmount(()=>{disposed=true;window.removeEventListener('resize',resize);charts.forEach(c=>c.dispose())})
watch([metric,ledgerTheme],render)
</script>
<template><div class="page-intro"><div><p class="eyebrow">每一份收获，都有据可查</p><h1>农场概览<span class="title-dot">.</span></h1><p class="muted">{{month}} · {{boot?.user.role==='ADMIN'?'农场全量账本':'你可查看的采摘记录'}}</p></div><button class="primary" @click="emit('create')"><NotebookPen :size="18"/>记一笔采摘</button></div>
  <div class="stats-grid"><article class="stat"><Coins/><span>本月核算工资</span><strong>¥ {{amount.toLocaleString('zh-CN',{minimumFractionDigits:2,maximumFractionDigits:2})}}</strong><small>根据当前已接收记录核算</small></article><article class="stat"><NotebookPen/><span>采摘记录</span><strong>{{valid.length}}<small>笔</small></strong><small>按工人、日期、时段、产品归档</small></article><article class="stat"><Users/><span>本月参与工人</span><strong>{{new Set(valid.map(r=>r.worker_id)).size}}<small>人</small></strong><small>多名记录员协作，按工人汇总</small></article><article class="stat"><Sprout/><span>在用产品</span><strong>{{boot?.products.filter(p=>p.active).length||0}}<small>种</small></strong><small>计费规则分别配置在具体产品</small></article></div>
  <section class="operations-hub" aria-label="日常工作快捷入口"><div class="hub-heading"><span class="hub-icon"><Sprout :size="24"/></span><div><p class="eyebrow">农场日常工作</p><h2>从采摘记录，到月末核算</h2><p class="muted">按实际采摘日期归档，核对工作量，汇总月度工资。</p></div></div><div class="hub-actions"><button @click="emit('navigate','records')"><NotebookPen :size="20"/><span><strong>采摘账本</strong><small>查看与维护采摘记录</small></span><ArrowUpRight :size="17"/></button><button @click="emit('navigate','daily')"><Users :size="20"/><span><strong>每日核对</strong><small>核对当天工作量与工资</small></span><ArrowUpRight :size="17"/></button><button @click="emit('navigate','payroll')"><Coins :size="20"/><span><strong>月度工资</strong><small>查看月度汇总与出表</small></span><ArrowUpRight :size="17"/></button></div></section>
  <div class="ledger-toolbar"><span class="muted">统计口径 · 只比较同一单位的工作量</span><div class="segmented"><button :class="{selected:metric==='money'}" @click="metric='money'">工资金额</button><button :class="{selected:metric==='WEIGHT'}" @click="metric='WEIGHT'">重量 / 公斤</button><button :class="{selected:metric==='PIECE'}" @click="metric='PIECE'">计件 / 筐</button></div></div><div class="charts-grid"><section class="panel"><div class="section-title"><h3>产品{{metricName}}排行</h3><span class="muted">单位：{{unit}}</span></div><div ref="chartA" class="chart" :aria-busy="!chartReady&&!chartError" role="img" :aria-label="'各产品'+metricName+'柱状图，单位'+unit"/></section><section class="panel"><div class="section-title"><h3>工人{{metricName}}占比</h3><span class="muted">当前可见记录</span></div><div ref="chartB" class="chart" :aria-busy="!chartReady&&!chartError" role="img" :aria-label="'工人'+metricName+'占比饼图，单位'+unit"/></section><section class="panel wide"><div class="section-title"><h3>每日{{metricName}}趋势</h3><span class="muted">按实际采摘日期</span></div><div ref="chartC" class="chart" :aria-busy="!chartReady&&!chartError" role="img" :aria-label="'每日'+metricName+'趋势图，单位'+unit"/></section></div>
<p v-if="chartError" class="notice danger" role="alert">{{chartError}}<button @click="reopen">重新打开页面</button></p><details class="panel chart-data"><summary>查看统计数据表 · {{metricName}} / {{unit}}</summary><p class="muted">与上方图表使用相同月份、有效记录和统计单位。</p><label>汇总方式<select v-model="tableGroup" aria-label="统计数据汇总方式"><option value="product">按产品</option><option value="worker">按工人</option><option value="day">按采摘日期</option></select></label><DataList :rows="dataRows" :show-search="false" scope="统计数据" v-slot="{items}"><div class="table-wrap"><table><thead><tr><th>{{tableGroup==='worker'?'工人':tableGroup==='day'?'采摘日期':'产品'}}</th><th class="numeric">{{metricName}}（{{unit}}）</th></tr></thead><tbody><tr v-for="row in items" :key="row.name"><td>{{row.name}}</td><td class="numeric">{{Number(row.value).toLocaleString('zh-CN',{maximumFractionDigits:2})}}</td></tr></tbody></table></div></DataList></details></template>
