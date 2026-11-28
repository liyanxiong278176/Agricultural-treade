<script setup lang="ts">
import {onBeforeUnmount,onMounted,ref,nextTick} from 'vue'
import type {Harvest} from '../types'
const props=defineProps<{record:Harvest;canDelete:boolean;canRestore:boolean;blockedReason:string;busy:boolean}>()
const emit=defineEmits<{increase:[];correct:[];move:[];evidence:[];history:[];remove:[];restore:[]}>()
const root=ref<HTMLElement>(),opened=ref(false),trigger=ref<HTMLButtonElement>(),panel=ref<HTMLElement>()
const position=ref({top:'0px',left:'0px',maxHeight:'400px'})
function close(restore=false){opened.value=false;if(restore)trigger.value?.focus()}
function outside(event:PointerEvent){if(!root.value?.contains(event.target as Node)&&!panel.value?.contains(event.target as Node))close()}
function focusout(){setTimeout(()=>{if(!root.value?.contains(document.activeElement)&&!panel.value?.contains(document.activeElement))close()},0)}
function scroll(event:Event){if(!panel.value?.contains(event.target as Node))close()}
async function toggle(){opened.value=!opened.value;if(opened.value){const rect=trigger.value!.getBoundingClientRect(),spaceBelow=innerHeight-rect.bottom-12,height=Math.min(380,innerHeight-24),top=spaceBelow>=height?rect.bottom+4:Math.max(12,rect.top-height-4);position.value={top:top+'px',left:Math.max(12,Math.min(innerWidth-252,rect.right-240))+'px',maxHeight:height+'px'};await nextTick();panel.value?.querySelector('button')?.focus()}}
function key(event:KeyboardEvent){if(event.key==='Escape'){event.preventDefault();event.stopPropagation();close(true)}else if(event.key==='ArrowDown'||event.key==='ArrowUp'){const buttons=Array.from(panel.value?.querySelectorAll<HTMLButtonElement>('button:not(:disabled)')||[]);if(!buttons.length)return;event.preventDefault();const index=buttons.indexOf(document.activeElement as HTMLButtonElement);buttons[(index+(event.key==='ArrowDown'?1:-1)+buttons.length)%buttons.length]?.focus()}}
onMounted(()=>{document.addEventListener('pointerdown',outside);window.addEventListener('scroll',scroll,true);window.addEventListener('resize',closeOnResize)})
function closeOnResize(){close()}
onBeforeUnmount(()=>{document.removeEventListener('pointerdown',outside);window.removeEventListener('scroll',scroll,true);window.removeEventListener('resize',closeOnResize)})
</script>
<template><div ref="root" class="record-actions" @keydown="key" @focusout="focusout"><button v-if="!record.deleted" class="compact" @click="emit('increase')">增加采摘量</button><button v-else-if="canRestore" class="compact" :disabled="busy" @click="emit('restore')">恢复</button><button ref="trigger" class="compact" :aria-expanded="opened" aria-label="更多采摘操作" @click="toggle">更多</button><Teleport to="body"><div v-if="opened" ref="panel" class="record-action-menu" :style="position" aria-label="采摘记录操作" @keydown="key" @focusout="focusout"><button v-if="!record.deleted" @click="close(true);emit('correct')">更正数量</button><button v-if="!record.deleted" @click="close(true);emit('move')">更正班组/地块</button><button @click="close(true);emit('evidence')">工资依据</button><button @click="close(true);emit('history')">修改记录</button><div v-if="!record.deleted" class="danger-action"><p v-if="!canDelete" class="muted">{{blockedReason}}</p><button class="text-danger" :disabled="busy||!canDelete" :title="blockedReason" @click="close(true);emit('remove')">删除记录</button></div></div></Teleport></div></template>
