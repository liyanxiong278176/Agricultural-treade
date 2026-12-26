<script setup lang="ts">
import {ref} from 'vue'
import {ChevronDown,X} from 'lucide-vue-next'
import {localDate} from '../data'
import MonthNav from './MonthNav.vue'

const month=defineModel<string>({required:true})
const props=defineProps<{disabled:boolean}>()
const dialog=ref<HTMLDialogElement>()
const draft=ref('')
const option=(n:number)=>draft.value.slice(0,4)+'-'+String(n).padStart(2,'0')

function open(){
  draft.value=month.value
  dialog.value?.showModal()
}
function select(value:string){
  if(!props.disabled)month.value=value
  dialog.value?.close()
}
</script>

<template>
  <MonthNav :month="month" :disabled="disabled" aria-label="工资月份" @select="month=$event">
    <button class="month-trigger" type="button" :disabled="disabled" aria-haspopup="dialog" title="选择工资月份" @click="open">
      {{month.slice(0,4)}}年{{month.slice(5)}}月<ChevronDown :size="14"/>
    </button>
  </MonthNav>
  <Teleport to="body">
    <dialog ref="dialog" class="wage-calendar" aria-label="选择工资月份" @keydown.stop @click.self="dialog?.close()">
      <section>
        <header>
          <strong>选择工资月份</strong>
          <button type="button" aria-label="关闭" @click="dialog?.close()"><X :size="18"/></button>
        </header>
        <MonthNav v-if="draft" :month="draft" @select="draft=$event"/>
        <div class="months">
          <button v-for="n in 12" :key="n" type="button" :aria-pressed="option(n)===draft" @click="select(option(n))">{{n}}月</button>
        </div>
        <footer>
          <button type="button" @click="select(localDate().slice(0,7))">本月</button>
          <button type="button" class="primary" @click="select(draft)">确定</button>
        </footer>
      </section>
    </dialog>
  </Teleport>
</template>

<style scoped>
.month-nav button.month-trigger{font-weight:700;gap:3px;padding:0 4px;font-size:14px;white-space:nowrap}
.wage-calendar{margin:auto;width:min(344px,94vw);max-height:94dvh;padding:0;border:0;border-radius:16px;background:#fff;color:#223e34;box-shadow:0 18px 60px #10271f40}
.wage-calendar::backdrop{background:#0c241c66}
section{padding:16px}
header,footer{display:flex;align-items:center;justify-content:space-between}
header button,.months button{min-height:42px;background:transparent;box-shadow:none;border:0;color:inherit}
.wage-calendar .month-nav{width:100%;margin:6px 0 12px}
.months{display:grid;grid-template-columns:repeat(3,1fr);gap:6px}
.months button:hover,header button:hover{background:#32835520}
.months button[aria-pressed=true]{background:#176446;color:white}
footer{margin-top:16px}
:global(html[data-ledger-theme=dark] dialog.wage-calendar){background:#203630;color:#f1f7f5}
</style>
