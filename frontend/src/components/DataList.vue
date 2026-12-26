<script setup lang="ts">
import {computed,ref,watch,onMounted,onBeforeUnmount} from 'vue'
import {api,online,reachable} from '../data'
const props=withDefaults(defineProps<{rows?:any[];endpoint?:string;params?:Record<string,any>;searchLabel?:string;localMatch?:(row:any,query:string)=>boolean;showSearch?:boolean;refreshKey?:any;scope?:string;loading?:boolean;failure?:string;emptyText?:string}>(),{rows:()=>[],params:()=>({}),searchLabel:'查询关键字',showSearch:true,scope:'数据列表',loading:false,failure:'',emptyText:'没有符合查询条件的数据。请调整或清除筛选。'})
const emit=defineEmits<{loaded:[result:any];filtered:[rows:any[]];reset:[];retry:[];loading:[value:boolean]}>()
const query=ref(''),page=ref(1),size=ref(20),remote=ref<any[]>([]),total=ref(0),busy=ref(false),error=ref(''),fallback=ref(false)
let generation=0,timer:ReturnType<typeof setTimeout>|undefined
const filtered=computed(()=>props.rows.filter(row=>!query.value.trim()||(props.localMatch?props.localMatch(row,query.value):JSON.stringify(row).toLocaleLowerCase().includes(query.value.trim().toLocaleLowerCase()))))
const local=computed(()=>!props.endpoint||!online.value||!reachable.value||fallback.value)
const count=computed(()=>local.value?filtered.value.length:total.value)
const pages=computed(()=>Math.max(1,Math.ceil(count.value/size.value)))
const items=computed(()=>local.value?filtered.value.slice((page.value-1)*size.value,page.value*size.value):remote.value)
// Keep the same table and its scroll position while an unchanged query refreshes.
const refreshing=computed(()=>busy.value&&!local.value&&remote.value.length>0&&!props.loading)
const pending=computed(()=>busy.value||props.loading)
const failure=computed(()=>props.failure||error.value)
async function load(){
  clearTimeout(timer)
  const version=++generation;error.value='';fallback.value=false
  if(!props.endpoint||!online.value||!reachable.value){busy.value=false;return}
  busy.value=true
  try{
    const params=new URLSearchParams(Object.entries({...props.params,q:query.value||props.params.q||'',page:page.value,size:size.value}).filter(([,value])=>value!==undefined&&value!==null).map(([key,value])=>[key,String(value)]))
    const result=await api(props.endpoint+'?'+params)
    if(version!==generation)return
    if(!Array.isArray(result.items)||!Number.isSafeInteger(result.total)||result.total<0)throw new Error('列表数据格式无效，请刷新后重试')
    remote.value=result.items;total.value=result.total;emit('loaded',result)
    if(page.value>Math.max(1,Math.ceil(result.total/size.value))){page.value=Math.max(1,Math.ceil(result.total/size.value));return}
  }catch(e){if(version===generation){error.value=(e as Error).message;fallback.value=true}}
  finally{if(version===generation)busy.value=false}
}
function reset(){query.value='';page.value=1;emit('reset');void load()}
function retry(){emit('retry');void load()}
watch(()=>props.endpoint,()=>{query.value='';page.value=1})
watch([query,()=>props.endpoint,()=>JSON.stringify(props.params)],()=>{generation++;page.value=1;remote.value=[];total.value=0;error.value='';fallback.value=false;busy.value=!!props.endpoint&&online.value&&reachable.value;clearTimeout(timer);timer=setTimeout(load,180)})
watch(size,()=>{page.value=1;void load()})
watch([page,online,reachable,()=>props.refreshKey],()=>{void load()})
watch(()=>props.rows,()=>{if(page.value>pages.value)page.value=pages.value;if(props.endpoint&&props.refreshKey===undefined)void load()},{deep:true})
watch(filtered,rows=>emit('filtered',rows),{immediate:true})
watch(busy,value=>emit('loading',value),{immediate:true,flush:'sync'})
void load()
onMounted(()=>window.addEventListener('farm-refreshed',load))
onBeforeUnmount(()=>{generation++;clearTimeout(timer);window.removeEventListener('farm-refreshed',load)})
defineExpose({reload:load,allRows:filtered,query})
</script>
<template><section class="data-list" :aria-label="scope" :aria-busy="pending">
  <div v-if="showSearch" class="list-query no-print"><label>{{searchLabel}}<input v-model="query" :aria-label="searchLabel" maxlength="100" placeholder="输入名称、工号或关键字" @keydown.enter.prevent="load"/></label><slot name="filters"/><button :disabled="busy" @click="load">查询</button><button @click="reset">重置</button></div>
  <p v-if="endpoint&&local&&!pending" class="notice no-print">{{!props.rows.length?'本机暂无此范围的可用资料，请联网刷新后再查看。':!online||!reachable?'当前仅显示本机已下载的数据，可能不是完整账目。':'查询未完成，当前仅显示本机已下载的数据。'}}</p>
  <div v-if="failure&&!pending" class="notice danger no-print" role="alert"><span>未能读取{{scope}}：{{failure}}</span><button @click="retry">重试</button></div>
  <div v-if="pending&&!refreshing" class="list-loading no-print" role="status"><span>正在读取{{scope}}…</span><div class="loading-line"/><div class="loading-line"/><div class="loading-line"/></div>
  <template v-else-if="!props.failure"><div class="list-result" :inert="refreshing"><slot :items="items" :total="count" :busy="pending" :page="page"/></div>
    <div v-if="!items.length&&!failure&&!(endpoint&&local)" class="list-empty no-print" role="status"><slot name="empty"><p>{{emptyText}}</p><button v-if="showSearch&&query" @click="reset">清除筛选</button></slot></div>
    <div v-if="pages>1||size!==20&&count>10" class="pagination no-print" :aria-label="scope+'分页'"><span>共 {{count}} 条 · 第 {{page}} / {{pages}} 页</span><label>每页<select v-model.number="size" aria-label="每页条数"><option :value="10">10条</option><option :value="20">20条</option><option :value="50">50条</option></select></label><button v-if="pages>1" :disabled="page<=1||pending" @click="page--">上一页</button><button v-if="pages>1" :disabled="page>=pages||pending" @click="page++">下一页</button></div>
    <span v-else-if="!failure&&count>0" class="muted no-print">共 {{count}} 条</span>
  </template>
</section></template>
