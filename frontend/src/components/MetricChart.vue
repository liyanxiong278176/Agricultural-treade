<script setup lang="ts">
import {ref,computed,watch,onMounted,onBeforeUnmount} from 'vue'
import type {ECharts} from 'echarts/core'
import {Table2,ChartNoAxesCombined} from 'lucide-vue-next'
import {ledgerTheme,preferences} from '../theme'
import {money,quantity} from '../ui'
import DataList from './DataList.vue'
const props=defineProps<{title:string;unit:string;points:{id:string;name:string;value:number}[];type:'rank'|'line'|'bar'|'pie'}>()
const emit=defineEmits<{select:[id:string]}>()
const box=ref<HTMLDivElement>(),table=ref(false),failure=ref(false)
const series=computed(()=>props.type==='rank'?props.points.slice(0,6):props.points)
const format=(n:number)=>props.unit==='元'?money(n):quantity(n)+' '+props.unit
let chart:ECharts|undefined,observer:ResizeObserver|undefined,disposed=false
function render(){
  if(!box.value||!chart||table.value||!series.value.length||!box.value.clientWidth)return
  const theme=getComputedStyle(document.documentElement)
  const color=(k:string)=>theme.getPropertyValue('--'+k).trim()
  const green=color('green'),muted=color('muted'),rule=color('line'),ink=color('ink'),paper=color('paper')
  const ranked=props.type==='rank',pie=props.type==='pie',line=props.type==='line'&&series.value.length>1
  const data=series.value.map(p=>({name:p.name,value:p.value}))
  const category={type:'category',inverse:ranked,data:data.map(p=>ranked?p.name:p.name.slice(5)),axisTick:{show:false},axisLine:{show:false},axisLabel:{hideOverlap:true,color:muted,width:ranked?82:55,overflow:'truncate'}}
  const amount={type:'value',axisLabel:{color:muted},splitLine:{lineStyle:{color:rule}},splitNumber:4}
  chart.resize()
  chart.setOption({
    textStyle:{color:muted,fontSize:preferences.large?15:12,fontFamily:'Microsoft YaHei UI, sans-serif'},
    animationDuration:matchMedia('(prefers-reduced-motion:reduce)').matches?0:180,
    tooltip:{trigger:'item',confine:true,renderMode:'richText',backgroundColor:paper,borderColor:rule,textStyle:{color:ink},valueFormatter:format},
    color:[green,'#d2a34a','#5792b8','#7fba77','#e68b63','#8a86bf'],
    ...pie?{legend:{type:'scroll',bottom:0,textStyle:{color:muted}}}:{
      grid:{containLabel:true,top:16,bottom:8,left:6,right:ranked?68:15},
      xAxis:ranked?amount:category,yAxis:ranked?category:amount},
    series:[{data,type:pie?'pie':line?'line':'bar',barMaxWidth:18,symbolSize:7,
      ...(pie?{radius:['45%','72%'],center:['50%','44%'],label:{show:false},avoidLabelOverlap:true}
       :line?{lineStyle:{width:2.5},areaStyle:{opacity:.09},smooth:false}
       :{itemStyle:{borderRadius:ranked?[0,5,5,0]:[5,5,0,0]},label:{show:ranked,position:'right',color:ink,formatter:({value}:{value:number})=>props.unit==='元'?money(value).slice(2):quantity(value)}})}]
  },true)
}
onMounted(async()=>{
  try{
    const {init}=await import('../chart-engine')
    if(disposed||!box.value)return
    chart=init(box.value)
    chart.on('click',e=>{const point=series.value[e.dataIndex];if(point)emit('select',point.id)})
    observer=new ResizeObserver(render);observer.observe(box.value);render()
  }catch{if(!disposed){failure.value=true;table.value=true}}
})
watch([series,ledgerTheme,table,()=>preferences.large,()=>props.type],render,{flush:'post'})
onBeforeUnmount(()=>{disposed=true;observer?.disconnect();chart?.dispose()})
</script>
<template>
<section class="panel metric-chart">
  <header class="section-title"><div><h2>{{title}}</h2><small class="muted">单位 · {{unit}}{{type==='rank'&&points.length>6&&!table?'　前 6 名':''}}</small></div>
    <button v-if="points.length&&!failure" class="compact" @click="table=!table"><component :is="table?ChartNoAxesCombined:Table2" :size="15"/>{{table?'图表':'数据表'}}</button>
  </header>
  <p v-if="failure" class="muted">图表未能加载，已切换到数据表。</p>
  <p v-if="!points.length" class="empty">所选范围暂无可统计数据</p>
  <div v-show="!table&&points.length" class="chart" ref="box" role="img" :aria-label="title+'（'+unit+'）'"/>
  <DataList v-if="table&&points.length" :rows="points" :show-search="false" :scope="title" v-slot="{items}">
    <div class="table-wrap"><table><thead><tr><th>{{type==='bar'||type==='line'?'日期':'名称'}}</th><th class="numeric">{{unit}}</th></tr></thead>
      <tbody><tr v-for="point in items" :key="point.id"><td><button class="link-button" @click="emit('select',point.id)">{{point.name}}</button></td><td class="numeric">{{format(point.value)}}</td></tr></tbody>
    </table></div>
  </DataList>
</section>
</template>
<style>
.metric-chart{min-width:0}.metric-chart .section-title{border-color:var(--line);padding-bottom:10px}
.metric-chart .chart{width:100%;height:236px}
.metric-chart .empty{display:grid;place-items:center;min-height:156px}
</style>
