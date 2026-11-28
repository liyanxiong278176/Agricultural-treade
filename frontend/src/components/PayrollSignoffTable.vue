<script setup lang="ts">
import type {PayrollReport,PayWorker} from '../types'
defineProps<{month:string;workers:PayWorker[];report?:PayrollReport}>()
function cents(value:number){return Math.round(Number(value)*100)}
function money(value:number){return Number(value).toLocaleString('zh-CN',{minimumFractionDigits:2,maximumFractionDigits:2})}
</script>

<template>
  <section class="payroll-signoff">
    <h3>{{month}} 月度工资核对表</h3>
    <p v-if="report">第 {{report.version}} 版 · {{report.generatedAt}} · {{report.generatedBy}}<br/>版本编号 {{report.id}}</p>
    <p>签字确认本人当月采摘量和应发工资。</p>
    <div class="table-wrap"><table>
      <thead><tr><th>工号</th><th>姓名</th><th>采摘筐数</th><th>采摘公斤数</th><th>应发工资（元）</th><th>签名</th><th>签字日期</th></tr></thead>
      <tbody>
        <tr v-for="worker in workers" :key="worker.workerId">
          <td>{{worker.code}}</td><td>{{worker.name}}</td><td class="numeric">{{worker.pieces}}</td>
          <td class="numeric">{{worker.weightKg}}</td><td class="numeric">{{money(worker.earned)}}</td>
          <td>{{worker.resign?'需补签':''}}</td><td></td>
        </tr>
        <tr class="wage-total"><td colspan="4">应发合计</td><td class="numeric">{{money(report?.total??workers.reduce((sum,w)=>sum+cents(w.earned),0)/100)}}</td><td colspan="2"></td></tr>
      </tbody>
    </table></div>
  </section>
</template>
