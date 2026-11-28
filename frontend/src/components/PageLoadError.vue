<script setup lang="ts">
function reload(){window.location.reload()}
</script>
<template><section class="notice danger" role="alert"><p>页面资源未能加载，请检查网络后重新打开。本机已保存的待同步操作会保留。</p><button @click="reload">重新打开页面</button></section></template>
