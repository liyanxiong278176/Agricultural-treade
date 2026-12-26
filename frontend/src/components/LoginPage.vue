<script setup lang="ts">
import {ref} from 'vue'
import {ArrowRight,Eye,EyeOff,UserRound,LockKeyhole} from 'lucide-vue-next'
defineProps<{busy:boolean;error:string}>()
const emit=defineEmits<{login:[account:string,password:string]}>()
const demo=import.meta.env.VITE_FARM_DEMO==='true'
const account=ref(demo?'admin':''),password=ref(''),visible=ref(false)
</script>
<template>
<main class="sign-in">
  <section class="orchard">
    <a class="brand" href="/"><img src="/farm.svg" alt=""/><span>田间账本<small>HARVEST LEDGER</small></span></a>
    <h1>每一份收获，<br>都值得记清楚。</h1>
  </section>
  <section class="credentials">
    <form @submit.prevent="!busy&&emit('login',account.trim(),password)" :aria-busy="busy">
      <div class="brand"><img src="/farm.svg" alt=""/><span>田间账本<small>HARVEST LEDGER</small></span></div>
      <h2>欢迎回来</h2>
      <p>登录田间账本，继续今天的农场工作。</p>
      <label for="account">登录账号</label>
      <div class="signin-field"><UserRound :size="19"/><input id="account" v-model="account" required autocomplete="username" placeholder="请输入账号"/></div>
      <label for="password">登录密码</label>
      <div class="signin-field"><LockKeyhole :size="19"/><input id="password" v-model="password" :type="visible?'text':'password'" autocomplete="current-password" required placeholder="请输入密码"/>
        <button type="button" class="icon-button" :aria-label="visible?'隐藏密码':'显示密码'" @click="visible=!visible"><EyeOff v-if="visible" :size="19"/><Eye v-else :size="19"/></button>
      </div>
      <p v-if="error" class="notice danger" role="alert">{{error}}</p>
      <button class="primary" :disabled="busy||!account.trim()||!password">{{busy?'正在登录…':'登录账本'}} <ArrowRight :size="19"/></button>
      <small>首次登录需要联网，下载资料后可离线记录采摘。</small>
      <details v-if="demo" class="demo-accounts"><summary>本地演示账号</summary><p>老板：admin<br/>记录员：recorder / recorder2<br/>初始密码：Farm@2026</p></details>
    </form>
  </section>
</main>
</template>
<style>
.sign-in{min-height:100dvh;display:grid;grid-template-columns:56% 1fr;background:var(--paper);color:var(--ink)}
.orchard{padding:clamp(32px,5vh,64px) 8%;background:#dfefdc url('/harvest-morning.webp') 46% 50% / cover no-repeat;color:#103c32}
.orchard h1{margin-top:clamp(24px,5vh,60px);font-family:'STSong','Songti SC','SimSun',serif;font-size:clamp(32px,min(4vw,6vh),70px);font-weight:700;letter-spacing:.04em;line-height:1.32}
.sign-in .brand{padding:0}.orchard .brand small{color:#416550}
.credentials{display:grid;place-items:center;padding:36px}
.credentials .brand{display:none}
.credentials form{width:min(100%,376px)}
.credentials h2{font-size:32px;letter-spacing:.04em}
.credentials p,.credentials small{color:var(--muted);font-size:15px;line-height:1.7}
.credentials p{margin:10px 0 36px}
.credentials label{display:block;font-size:15px;font-weight:600;margin:20px 0 8px}
.signin-field{display:flex;align-items:center;color:var(--muted);border-radius:9px;border:1px solid var(--line-strong,#bacec5);padding:0 6px 0 14px;background:var(--surface-input,var(--canvas))}
.signin-field:focus-within{outline:3px solid var(--leaf-soft);border-color:var(--green)}
.signin-field input,.signin-field input:focus{padding:12px;min-width:0;min-height:50px;flex:1;margin:0;font-size:16px;background:transparent;border:0;outline:none;box-shadow:none;color:var(--ink)}
.credentials button.primary{width:100%;margin:28px 0 16px;min-height:50px;font-size:16px}
.credentials small{font-size:13px;display:block;text-align:center}
.credentials p.danger{color:var(--red);margin:16px 0 0}
@media(max-aspect-ratio:1/1),(min-aspect-ratio:19/10){.orchard{background-size:100% auto;background-position:center bottom}}
@media(max-width:800px){.sign-in{display:block}.orchard{display:none}.credentials{min-height:95dvh;padding:24px}.credentials .brand{display:flex;margin-bottom:44px;color:var(--green)}.credentials h2{font-size:26px}.credentials p{margin-bottom:20px}}
</style>
