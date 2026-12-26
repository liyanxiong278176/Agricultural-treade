<script setup lang="ts">
import {X, RotateCcw} from 'lucide-vue-next'
import {preferences as p,resetPreferences} from '../theme'
const emit=defineEmits<{close:[]}>()
</script>
<template>
<div class="modal-shade" @click.self="emit('close')">
  <section class="modal preferences" role="dialog" aria-modal="true" aria-labelledby="prefs-title">
    <header class="modal-head"><h2 id="prefs-title">个人设置</h2><button class="icon-button" aria-label="关闭" @click="emit('close')"><X/></button></header>
    <p class="muted">更改立即生效，仅保存在本机当前账号。</p>
    <div class="pref-row">外观主题<div class="segmented">
      <button v-for="mode in (['light','dark','system'] as const)" :key="mode" :aria-pressed="p.appearance===mode" @click="p.appearance=mode">{{({light:'浅色',dark:'深色',system:'跟随系统'})[mode]}}</button>
    </div></div>
    <div v-for="(options,key) in ({large:['文字大小','标准','大字号'],compact:['电脑表格','标准','紧凑'],collapsed:['电脑侧栏','展开','收起'],field:['手机田间模式','关闭','开启']} as const)" :key="key" class="pref-row">{{options[0]}}
      <div class="segmented"><button v-for="(label,i) in options.slice(1)" :key="label" :aria-pressed="p[key]===!!i" @click="p[key]=!!i">{{label}}</button></div>
    </div>
    <div class="pref-row"><button @click="resetPreferences"><RotateCcw :size="16"/>恢复默认</button><button class="primary" @click="emit('close')">完成</button></div>
  </section>
</div>
</template>
