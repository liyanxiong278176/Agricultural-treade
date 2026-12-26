<script setup lang="ts">
import {matchesWorker} from '../workerSearch'
import {computed,nextTick,ref,watch,useId,onMounted,onBeforeUnmount} from 'vue'
import type {Worker} from '../types'
const props=defineProps<{modelValue:string;workers:Worker[];currentWorker?:Worker;disabled?:boolean}>()
const emit=defineEmits<{'update:modelValue':[value:string];searching:[value:boolean]}>()
const id='worker-'+useId(),query=ref(''),open=ref(false),index=ref(0),input=ref<HTMLInputElement>(),pending=ref(false),root=ref<HTMLElement>(),pointerInList=ref(false)
const selected=computed(()=>props.currentWorker||props.workers.find(w=>w.id===props.modelValue))
const options=computed(()=>props.workers.filter(w=>matchesWorker(w,query.value)))
let focusingChosen=false
watch(()=>props.modelValue,()=>{query.value='';open.value=false;index.value=0;pending.value=false;emit('searching',false)})
watch(options,()=>index.value=0)
function pick(w:Worker){pending.value=false;emit('searching',false);emit('update:modelValue',w.id);query.value='';open.value=false;void nextTick(()=>{focusingChosen=true;input.value?.focus();focusingChosen=false})}
function type(value:string){query.value=value;open.value=true;pending.value=true;emit('searching',true)}
function blur(event:FocusEvent){if(!root.value?.contains(event.relatedTarget as Node)&&!pointerInList.value)open.value=false}
function outside(event:PointerEvent){if(!root.value?.contains(event.target as Node)){pointerInList.value=false;open.value=false}}
onMounted(()=>document.addEventListener('pointerdown',outside));onBeforeUnmount(()=>document.removeEventListener('pointerdown',outside))
function show(){if(!props.disabled&&!focusingChosen){open.value=true;index.value=Math.max(0,options.value.findIndex(w=>w.id===props.modelValue))}}
function key(event:KeyboardEvent){
  if(event.isComposing||event.ctrlKey||event.metaKey||event.altKey)return
  if(event.key==='ArrowDown'||event.key==='ArrowUp'){event.preventDefault();if(!open.value){show();return}index.value=(index.value+(event.key==='ArrowDown'?1:-1)+options.value.length)%Math.max(options.value.length,1);void nextTick(()=>document.getElementById(id+'-'+index.value)?.scrollIntoView({block:'nearest'}))}
  else if(event.key==='Enter'&&open.value){event.preventDefault();const option=options.value[index.value];if(option)pick(option)}
  else if(event.key==='Escape'&&(open.value||pending.value)){event.preventDefault();event.stopPropagation();open.value=false;query.value='';pending.value=false;emit('searching',false)}
  else if(event.key==='Tab')open.value=false
}
function focus(){input.value?.focus();show()}
defineExpose({focus})
</script>
<template><div ref="root" class="worker-picker" @focusout="blur" @pointerdown.capture="pointerInList=!!($event.target as Element).closest('[role=listbox]')"><label :for="id">工人（必选）</label><div class="worker-picker-input"><input :id="id" ref="input" :value="open||pending?query:(selected?selected.code+' · '+selected.name+' · '+(selected.group_name||'未分组'):'')" role="combobox" aria-label="工人" autocomplete="off" :disabled="disabled" :aria-expanded="open" :aria-controls="id+'-options'" :aria-activedescendant="open&&options.length?id+'-'+index:undefined" aria-autocomplete="list" placeholder="姓名、工号、电话或默认班组" @focus="show" @click="show" @input="type(($event.target as HTMLInputElement).value)" @keydown="key"/><button v-if="modelValue&&!disabled" type="button" aria-label="清除工人选择" @click="emit('update:modelValue','');focus()">清除</button></div><ul v-if="open" :id="id+'-options'" role="listbox" aria-label="匹配工人" class="worker-options"><li v-for="(w,i) in options" :id="id+'-'+i" :key="w.id" role="option" :aria-selected="w.id===modelValue" :class="{highlighted:index===i}" @mousedown.prevent @click="pick(w)" @mouseenter="index=i">{{w.code}} · {{w.name}} · {{w.group_name||'未分组'}}<small v-if="!w.active">已停用 · 历史记录</small></li><li v-if="!options.length" role="presentation">没有匹配的工人，请更换关键词，或取消“只看本组工人”。</li></ul><small v-if="selected&&!workers.some(w=>w.id===modelValue)" class="muted">已选工人不在当前筛选范围；如需更换，请从匹配列表重新选择。</small><small v-if="pending" class="muted" role="status">请从匹配列表选择工人；按Escape取消搜索，保留原选择。</small><small v-if="open" class="muted" role="status">匹配 {{options.length}} 人，使用上下箭头选择，Enter确认</small></div></template>

