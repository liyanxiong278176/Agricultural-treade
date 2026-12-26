<script setup lang="ts">
defineProps<{month?:string}>()
</script>

<template>
  <div class="harvest-ticket" aria-hidden="true">
    <div class="ticket-top"><span>田间账本</span><span class="ticket-mark">禾</span></div>
    <div class="ticket-title">采摘记录</div>
    <div class="ticket-period">{{month || '按日记录'}}<span>上午 / 下午 / 全天</span></div>
    <div class="ticket-units"><div><strong>筐</strong><span>计件</span></div><div><strong>公斤</strong><span>计重</span></div></div>
    <div class="ticket-bottom"><span>每一份劳动 · 有据可查</span><i></i></div>
  </div>
</template>
