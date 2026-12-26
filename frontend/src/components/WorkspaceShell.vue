<script setup lang="ts">
import MonthNav from './MonthNav.vue'
import {computed,ref,onBeforeUnmount,onMounted} from 'vue'
import {LayoutDashboard,NotebookPen,CloudUpload,Wallet,Boxes,ScrollText,LogOut,RefreshCw,Plus,Sun,Moon,Sprout,WifiOff,ChevronRight,Menu,MessageCircle,PanelLeft,CheckCheck,Settings2,ChevronDown,FileUp,ClipboardCheck,Ellipsis,MapPin,X,TriangleAlert,CloudOff} from 'lucide-vue-next'
import {session,queue,online,reachable,syncing,syncError,conflictCount,localError,syncProgress} from '../data'
import {preferences as prefs,ledgerTheme,toggleLedgerTheme} from '../theme'
import {farmPending} from '../farm'
import Preferences from './Preferences.vue'
const props=defineProps<{page:string;loading:boolean;month:string}>()
const emit=defineEmits<{go:[page:string];create:[];logout:[];refresh:[];'update:month':[value:string]}>()
const admin=computed(()=>session.value?.user.role==='ADMIN')
const menu=ref(false),settings=ref(false),userMenu=ref(false),account=ref<HTMLDivElement>()
const groups=computed(()=>[
 {name:'日常工作',items:[
  {key:'dashboard',name:admin.value?'农场概览':'今日工作台',icon:LayoutDashboard},
  {key:'records',name:'采摘账本',icon:NotebookPen},
  {key:'daily',name:'每日核对',icon:ClipboardCheck},
  {key:'payroll',name:'月度工资',icon:Wallet}]},
 {name:'经营管理',items:[
  {key:'farm',name:'销售经营',icon:Sprout},
  {key:'plots',name:'地块人工成本',icon:MapPin},
  {key:'assistant',name:'经营助手',icon:MessageCircle}]},
 {name:'资料与管理',items:[
  {key:'catalog',name:'基础资料',icon:Boxes},
  {key:'imports',name:'资料批量导入',icon:FileUp},
  {key:'sync',name:'同步中心',icon:CloudUpload},
  ...(admin.value?[{key:'audit',name:'操作日志',icon:ScrollText}]:[])]}
])
const group=computed(()=>groups.value.find(g=>g.items.some(i=>i.key===props.page)))
const title=computed(()=>group.value?.items.find(i=>i.key===props.page)?.name)
const mobile=computed(()=>[
 {key:'dashboard',name:'首页',icon:LayoutDashboard},
 {key:'records',name:'账本',icon:NotebookPen},
 {key:'create',name:'采摘',icon:Plus},
 admin.value?{key:'payroll',name:'工资',icon:Wallet}:{key:'daily',name:'核对',icon:ClipboardCheck},
 {key:'more',name:'更多',icon:Ellipsis}
])
const status=computed(()=>{
 const n=queue.value.length,total=n+Number(farmPending.value),tail=total?' · '+total+' 笔':''
 const unknown=queue.value.filter(q=>q.state==='pending'&&q.attempted).length+Number(farmPending.value)
 if(localError.value)return {text:'本机保存失败',icon:TriangleAlert,tone:'danger'}
 if(!online.value)return {text:'离线'+tail,icon:WifiOff,tone:'warn'}
 if(!reachable.value)return {text:'后台未连接'+tail,icon:CloudOff,tone:'warn'}
 if(syncing.value&&n)return {text:'同步中 '+syncProgress.value,icon:RefreshCw,tone:'info'}
 if(conflictCount.value)return {text:conflictCount.value+' 笔需核对',icon:TriangleAlert,tone:'danger'}
 if(unknown)return {text:unknown+' 笔待确认',icon:CloudUpload,tone:'warn'}
 if(syncError.value)return {text:'同步异常',icon:TriangleAlert,tone:'danger'}
 if(n)return {text:n+' 笔待上传',icon:CloudUpload,tone:'warn'}
 return {text:'已同步',icon:CheckCheck,tone:'good'}
})
function choose(key:string){
 userMenu.value=false
 if(key==='more'){menu.value=true;return}
 menu.value=false
 if(key==='create')emit('create')
 else emit('go',key)
}
function outside(e:Event){if(!account.value?.contains(e.target as Node))userMenu.value=false}
function escape(e:KeyboardEvent){if(e.key==='Escape'){userMenu.value=false;menu.value=false}}
const desktop=matchMedia('(min-width:801px)')
function closeMenu(){menu.value=false}
onMounted(()=>{document.addEventListener('pointerdown',outside);document.addEventListener('keydown',escape);desktop.addEventListener('change',closeMenu)})
onBeforeUnmount(()=>{document.removeEventListener('pointerdown',outside);document.removeEventListener('keydown',escape);desktop.removeEventListener('change',closeMenu)})
</script>
<template>
<div class="app-layout" :class="{collapsed:prefs.collapsed}">
  <aside class="sidebar" :class="{open:menu}" :role="menu?'dialog':undefined" :aria-modal="menu||undefined" aria-label="全部功能">
    <div class="brand-area"><a class="brand" href="#" @click.prevent="choose('dashboard')" aria-label="田间账本首页"><img src="/farm.svg" alt=""><span>田间账本<small>HARVEST LEDGER</small></span></a>
      <button v-if="menu" class="icon-button" aria-label="关闭" @click="menu=false"><X/></button>
    </div>
    <nav aria-label="主导航"><section v-for="g in groups" :key="g.name" class="nav-group">
      <h2>{{g.name}}</h2>
      <button v-for="n in g.items" :key="n.key" :aria-label="n.name" :title="n.name" :class="{active:page===n.key}" :aria-current="page===n.key?'page':undefined" @click="choose(n.key)">
        <component :is="n.icon" :size="19"/><span>{{n.name}}</span><b v-if="n.key==='sync'&&queue.length" class="nav-count">{{queue.length}}</b>
      </button>
    </section></nav>
    <div class="sidebar-bottom"><button @click="menu=false;settings=true" title="个人设置" aria-label="个人设置"><Settings2 :size="19"/><span>个人设置</span></button></div>
  </aside>
  <button v-if="menu" class="menu-backdrop" aria-label="收起导航" @click="menu=false"/>
  <div class="workspace">
    <header class="topbar">
      <div class="breadcrumbs">
        <button class="desktop-menu icon-button" :aria-label="prefs.collapsed?'展开侧栏':'收起侧栏'" @click="prefs.collapsed=!prefs.collapsed"><PanelLeft :size="19"/></button>
        <button class="mobile-menu icon-button" aria-label="打开导航" @click="menu=true"><Menu :size="21"/></button>
        <span>{{group?.name}}</span><ChevronRight :size="14"/><strong>{{title}}</strong>
      </div>
      <div class="topbar-right">
        <button class="sync-state" :class="status.tone" @click="choose('sync')" :title="localError||syncError||'查看同步状态'"><component :is="status.icon" :size="17"/>{{status.text}}</button>
        <button class="icon-button top-refresh" type="button" :disabled="loading" title="刷新资料与账本" aria-label="刷新资料与账本" @click="emit('refresh')"><RefreshCw :size="17" :class="{spin:loading}"/></button>
        <button class="icon-button theme-toggle" :aria-label="ledgerTheme==='dark'?'切换浅色模式':'切换深色模式'" @click="toggleLedgerTheme"><Sun v-if="ledgerTheme==='dark'" :size="19"/><Moon v-else :size="19"/></button>
        <div class="account" ref="account" @focusout="e=>{if(!account?.contains(e.relatedTarget as Node))userMenu=false}">
          <button class="profile-trigger" :aria-expanded="userMenu" aria-label="账号菜单" @click="userMenu=!userMenu"><span class="avatar">{{session?.user.name.slice(-1)}}</span><span>{{session?.user.name}}</span><ChevronDown :size="15"/></button>
          <div v-if="userMenu" class="profile-menu">
            <strong>{{session?.user.name}} · {{admin?'老板':'记录员'}}</strong>
            <small>{{session?.user.username}}</small>
            <button @click="userMenu=false;settings=true"><Settings2 :size="17"/>个人设置</button>
            <button @click="userMenu=false;emit('refresh')"><RefreshCw :size="17"/>刷新资料与账本</button>
            <button @click="userMenu=false;emit('logout')"><LogOut :size="17"/>退出登录</button>
          </div>
        </div>
      </div>
    </header>
    <div v-if="!online||!reachable||localError" class="offline-banner no-print" role="status"><WifiOff :size="18"/><span>{{localError||(!online?'离线模式，采摘记录保存在本机，联网后自动同步。':'暂时无法连接后台，请核实提交结果。')}}</span><button v-if="page!=='sync'" @click="choose('sync')">查看记录</button></div>
    <slot name="banner"/>
    <main>
      <div v-if="['plots','imports','catalog'].includes(page)" class="workspace-controls">
        <div class="month-control">账本月份<MonthNav :month="month" :disabled="loading" aria-label="账本月份" @select="emit('update:month',$event)"/></div>
      </div>
      <slot/>
    </main>
  </div>
  <nav class="bottom-nav" aria-label="常用功能">
    <button v-for="n in mobile" :key="n.key" :class="{active:page===n.key,quick:n.key==='create'}" :aria-label="n.key==='create'?'记一笔采摘':n.name" :aria-current="page===n.key?'page':undefined" @click="choose(n.key)"><component :is="n.icon" :size="21"/><span>{{n.name}}</span></button>
  </nav>
  <Preferences v-if="settings" @close="settings=false"/>
</div>
</template>
