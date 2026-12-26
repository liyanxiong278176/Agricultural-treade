<script setup lang="ts">
import DatePicker from './DatePicker.vue'
import MonthNav from './MonthNav.vue'
import {matchesWorker,workerDirectory} from '../workerSearch'
import {computed,ref,onMounted,watch} from 'vue'
import {Plus,Pencil,X,ArrowUp,ArrowDown,FlaskConical,Check} from 'lucide-vue-next'
import {ask,askAssistant,quantity,useDraft,refreshVersion,errorText} from '../ui'
import {activeRule,online,reachable} from '../data'
import {wholeMonth} from '../range'
import DataList from './DataList.vue'
import {boot,api,refresh,localDate} from '../data'
import type {Rule,Stage,Inputs,Quote,Product} from '../types'
const props=defineProps<{month:string;recorderView?:boolean;initialKind?:string}>()
const groupFilter=ref('*'),categoryFilter=ref(''),fullTable=ref(false),activeFilter=ref(''),catalogList=ref<any>(null),tick=ref(0)
const allowedTabs=computed(()=>props.recorderView?['workers','groups','plots','baskets']:['workers','groups','plots','baskets','categories','products','users'])
function startingTab(kind?:string){return kind&&allowedTabs.value.includes(kind)?kind:props.recorderView?'plots':'workers'}
const tab=ref(startingTab(props.initialKind)),error=ref(''),success=ref(''),busy=ref(false),users=ref<any[]>([]),form=ref<any>(null),ruleProduct=ref<Product|null>(null)
watch(()=>props.initialKind,kind=>{tab.value=startingTab(kind)})
const rows=computed<any[]>(()=>tab.value==='workers'?[...workerDirectory.value.values()]:tab.value==='categories'?boot.value?.categories||[]:tab.value==='products'?boot.value?.products||[]:tab.value==='groups'?boot.value?.groups||[]:tab.value==='baskets'?boot.value?.baskets||[]:tab.value==='plots'?boot.value?.plots||[]:users.value)
async function loadUsers(){users.value=await api('/users')}
onMounted(()=>{if(!props.recorderView)loadUsers().catch(e=>error.value=e.message)})
function edit(row?:any){form.value={warn_kg:null,warn_pieces:null,name:'',code:'',phone:'',areaM2:'',categoryId:'',username:'',role:'RECORDER',password:'',groupId:'',weightKg:'',active:true,...row,...(row?.area_m2!=null?{areaM2:String(row.area_m2)}:{}),...(row?.group_id?{groupId:row.group_id}:{}),...(row?.weight_kg?{weightKg:row.weight_kg}:{}),...(row?.display_name?{name:row.display_name}:{}),...(row?.category_id?{categoryId:row.category_id}:{})};error.value='';formEdits.remember()}
async function save(){
  if(busy.value||!form.value)return
  if(form.value.id&&!form.value.active&&!await ask({title:'确认停用这项资料？',detail:form.value.name+' · 停用后不能用于新的业务选择，历史记录仍保留。',action:'确认停用',danger:true}))return
  busy.value=true;error.value=''
  try{
    const value=form.value
    await api('/catalog/'+tab.value,{method:'POST',body:JSON.stringify(value)})
    form.value=null;success.value='资料已保存';tick.value++
    if(catalogList.value)catalogList.value.query=value.name
    await refresh(props.month)
    if(!props.recorderView)await loadUsers()
  }catch(e){error.value=errorText(e)}finally{busy.value=false}
}
const scope=ref('MONTH');
const rule=ref<Rule>({mode:'SEGMENTS',stages:[]}),effective=ref(localDate().slice(0,7)+'-01'),reason=ref(''),trialInput=ref<Inputs>({quantities:{},totalWeight:null,weightUnit:'kg'}),quote=ref<Quote|null>(null)
function configure(p:Product){effective.value=props.month+'-01';scope.value='MONTH';ruleProduct.value=p;const existing=boot.value?.rules.filter(r=>r.product_id===p.id).sort((a,b)=>b.effective_date.localeCompare(a.effective_date)||b.revision-a.revision)[0];rule.value=existing?JSON.parse(existing.rule_json):{mode:'SEGMENTS',stages:[]};if(!rule.value.stages.length)addStage();quote.value=null;error.value='';reason.value='';trialInput.value={quantities:{},totalWeight:null,weightUnit:'kg'};ruleEdits.remember()}
function addStage(){rule.value.stages.push({key:'stage_'+crypto.randomUUID().slice(0,8),label:'采摘计件',type:'PIECE',rate:'3',kgPerPiece:null,limit:null,min:null,max:null})}
function move(index:number,offset:number){const list=rule.value.stages;[list[index],list[index+offset]]=[list[index+offset],list[index]];quote.value=null}
function payload(){return {mode:rule.value.mode,stages:rule.value.stages.map(s=>Object.fromEntries(Object.entries(s).map(([k,v])=>[k,v===''?null:v])))}}
const sections=[
 {name:'人员管理',tabs:[['workers','工人'],['groups','班组']]},
 {name:'生产资料',tabs:[['plots','地块 / 大棚'],['baskets','筐重']]},
 {name:'产品计价',tabs:[['categories','产品类别'],['products','产品与计费']]},
 {name:'系统管理',tabs:[['users','登录账号']]}
]
const labels=Object.fromEntries(sections.flatMap(s=>s.tabs))
const hints:Record<string,string>={
 workers:'默认班组用于筛选工人，采摘时可另选班组。',groups:'班组用于采摘归属和每日核对筛选。',plots:'维护采摘地块或大棚，实际面积可后补。',
 baskets:'单筐重量以公斤维护，采摘时按实际筐数扣除。',products:'每种产品独立计费，可试算工资并设置数量提醒。',
 categories:'类别用于整理产品，具体计费方式在产品中设置。',users:'维护登录账号、使用状态及老板和记录员角色。'}
const groups=computed(()=>sections.map(s=>({...s,tabs:s.tabs.filter(t=>allowedTabs.value.includes(t[0]))})).filter(s=>s.tabs.length))
const filteredRows=computed(()=>rows.value.filter(r=>(!activeFilter.value||String(!!r.active)===activeFilter.value)&&(tab.value!=='workers'||groupFilter.value==='*'||groupFilter.value===(r.group_id||''))&&(tab.value!=='products'||!categoryFilter.value||categoryFilter.value===r.category_id)))
function resetFilters(){activeFilter.value='';groupFilter.value='*';categoryFilter.value=''}
watch(tab,()=>{resetFilters();success.value='';error.value='';fullTable.value=false})
const formEdits=useDraft(()=>form.value,()=>!!form.value)
const ruleEdits=useDraft(()=>[payload(),scope.value,effective.value,reason.value,trialInput.value],()=>!!ruleProduct.value)
async function closeForm(){if(!busy.value&&await formEdits.canClose()){form.value=null;error.value=''}}
async function closeRule(){if(!busy.value&&await ruleEdits.canClose()){ruleProduct.value=null;error.value=''}}
function describe(r:Rule|null){
 if(!r)return '未配置适用规则'
 return (r.mode==='ALLOCATE'?'按总重量分配':'分段填写')+' · '+r.stages.map(s=>s.label+' '+s.rate+' 元/'+(s.type==='PIECE'?'筐':'公斤')+(s.kgPerPiece?'（'+s.kgPerPiece+' 公斤/筐）':'')+(s.limit?' 上限 '+s.limit:'')+(s.min!=null&&s.min!==''?' 最低 '+s.min:'')+(s.max!=null&&s.max!==''?' 最高 '+s.max:'')).join(' / ')
}
const start=computed(()=>scope.value==='MONTH'?effective.value.slice(0,7)+'-01':effective.value)
const previous=computed(()=>ruleProduct.value?activeRule(ruleProduct.value.id,start.value):null)
const trialBusy=ref(false)
async function trial(){
 if(trialBusy.value||busy.value)return
 trialBusy.value=true;error.value='';quote.value=null
 const snapshot=()=>JSON.stringify({rule:payload(),inputs:trialInput.value})
 const trialDate=effective.value
 const body=snapshot()
 try{const result=await api<Quote>('/rules/trial',{method:'POST',body});if(effective.value===trialDate&&snapshot()===body)quote.value=result}
 catch(e){error.value=errorText(e)}finally{trialBusy.value=false}
}
async function publish(){
 error.value=''
 if(busy.value||!ruleProduct.value)return
 if(!reason.value.trim()||!effective.value){error.value='请填写生效日期及调整原因';return}
 busy.value=true
 try{
  const product=ruleProduct.value,scopeText=scope.value==='MONTH'?effective.value.slice(0,7)+' 整月追溯':'自 '+effective.value+' 起'
  const params=new URLSearchParams({productId:product.id,from:start.value,...(scope.value==='MONTH'?{to:wholeMonth(effective.value.slice(0,7)).to}:{})})
  const affected=await api<{records:number;workers:number}>('/rules/impact?'+params)
  if(!await ask({title:'确认发布'+product.name+'计费规则？',detail:[scopeText+' · 当前涉及 '+affected.records+' 笔采摘，'+affected.workers+' 人','生效首日原规则 · '+describe(previous.value),'本次规则 · '+describe(rule.value),'应发工资按适用日期重新核算，历史快照保留。'].join('\n'),action:'确认发布'}))return
  await api('/rules',{method:'POST',body:JSON.stringify({productId:product.id,effectiveDate:start.value,rule:payload(),reason:reason.value,scope:scope.value})})
  ruleProduct.value=null;success.value='产品计费规则已保存，应发工资按适用日期重新核算，历史快照保留'
  await refresh(props.month);tick.value++
 }catch(e){error.value=errorText(e)}finally{busy.value=false}
}
function invalidate(){quote.value=null}
watch(effective,invalidate)
</script>
<template><div class="catalog-layout">
  <aside class="panel catalog-nav">
    <section v-for="g in groups" :key="g.name"><h3>{{g.name}}</h3><button v-for="[key,label] in g.tabs" :key="key" :aria-pressed="tab===key" @click="tab=key">{{label}}</button></section>
  </aside>
  <div class="catalog-main">
  <div class="page-intro"><div><h1>{{labels[tab]}}</h1><p class="muted">{{hints[tab]}}</p></div>
    <div class="button-row"><button v-if="tab!=='users'" @click="askAssistant(['基础资料',labels[tab],catalogList?.query])">询问经营助手</button><button class="primary" :disabled="!online||!reachable" @click="edit()"><Plus :size="18"/>新增{{tab==='products'?'产品':labels[tab]}}</button></div>
  </div>
  <p v-if="success" class="notice success" role="status">{{success}}</p><p v-if="error&&!form&&!ruleProduct" class="notice danger">{{error}}</p>
  <div class="mobile-view-switch"><button :aria-pressed="!fullTable" @click="fullTable=false">资料摘要</button><button :aria-pressed="fullTable" @click="fullTable=true">完整表格</button></div>
  <DataList ref="catalogList" :local-match="tab==='workers'?matchesWorker:undefined" :search-label="tab==='workers'?'工号、姓名、电话或默认班组':'查询关键字'" :endpoint="'/query/catalog/'+tab" :params="{active:activeFilter,groupId:groupFilter,categoryId:categoryFilter}" :refresh-key="tick+refreshVersion" :rows="filteredRows" scope="基础资料" @reset="resetFilters"><template #filters><label v-if="tab==='workers'">默认班组<select v-model="groupFilter"><option value="*">全部班组</option><option value="">未分组</option><option v-for="g in boot?.groups" :key="g.id" :value="g.id">{{g.name}}</option></select></label>
    <label v-if="tab==='products'">所属类别<select v-model="categoryFilter"><option value="">全部类别</option><option v-for="c in boot?.categories" :key="c.id" :value="c.id">{{c.name}}</option></select></label>
    <label>使用状态<select v-model="activeFilter" aria-label="资料使用状态"><option value="">全部</option><option value="true">使用中</option><option value="false">已停用</option></select></label></template><template #default="{items}">
      <div class="mobile-summary" :class="{'summary-hidden':fullTable}"><article v-for="r in items" :key="r.id" class="summary-card">
        <header><strong>{{tab==='workers'?r.code:tab==='users'?r.username:r.name}}</strong><span class="tag" :class="r.active?'good':'neutral'">{{r.active?'使用中':'已停用'}}</span></header>
        <p>{{tab==='workers'?r.name+' · '+(r.group_name||'未分组')+' · '+(r.phone||'未填电话'):tab==='users'?r.display_name+' · '+(r.role==='ADMIN'?'老板':'记录员'):tab==='products'?boot?.categories.find(c=>c.id===r.category_id)?.name:tab==='baskets'?r.weight_kg+' 公斤/个':tab==='groups'?'用于录入、查询和核对表筛选':tab==='plots'?'实际面积：'+(r.area_m2==null?'未填写':r.area_m2+' 平方米'):'仅用于归类管理'}}</p><small v-if="tab==='products'">{{describe(activeRule(r.id,localDate()))}}<br v-if="r.warn_kg||r.warn_pieces"/>{{r.warn_kg?'提醒 '+r.warn_kg+' 公斤 ':''}}{{r.warn_pieces?'提醒 '+r.warn_pieces+' 筐':''}}</small><div class="button-row"><button class="compact" @click="edit(r)"><Pencil :size="14"/>编辑</button><button v-if="tab==='products'" class="compact" @click="configure(r)">配置计费规则</button></div>
      </article></div>
      <div class="panel table-wrap responsive-data-table" :class="{'show-full-table':fullTable}"><table><thead><tr><th>{{tab==='workers'?'工号':tab==='users'?'账号':'名称'}}</th><th>{{tab==='products'?'所属类别':'详细信息'}}</th><th>状态</th><th>操作</th></tr></thead><tbody><tr v-for="r in items" :key="r.id"><td><strong>{{tab==='workers'?r.code:tab==='users'?r.username:r.name}}</strong></td><td>{{tab==='workers'?r.name+' · '+(r.group_name||'未分组')+' · '+(r.phone||'未填电话'):tab==='users'?r.display_name+' · '+(r.role==='ADMIN'?'老板':'记录员'):tab==='products'?boot?.categories.find(c=>c.id===r.category_id)?.name:tab==='baskets'?r.weight_kg+' 公斤/个':tab==='groups'?'用于录入、查询和核对表筛选':tab==='plots'?'实际面积：'+(r.area_m2==null?'未填写':r.area_m2+' 平方米'):'仅用于归类管理'}}<small v-if="tab==='products'">{{describe(activeRule(r.id,localDate()))}}<br v-if="r.warn_kg||r.warn_pieces"/>{{r.warn_kg?'提醒 '+r.warn_kg+' 公斤 ':''}}{{r.warn_pieces?'提醒 '+r.warn_pieces+' 筐':''}}</small></td><td><span class="tag" :class="r.active?'good':'neutral'">{{r.active?'使用中':'已停用'}}</span></td><td><div class="button-row"><button class="compact" @click="edit(r)"><Pencil :size="14"/>编辑</button><button v-if="tab==='products'" class="compact" @click="configure(r)">配置计费规则</button></div></td></tr></tbody></table></div></template><template #empty><p>{{!rows.length?'暂无资料，点击新增开始维护。':'没有符合条件的资料，请调整筛选。'}}</p><button @click="resetFilters();catalogList.query=''">清除筛选</button></template></DataList>
  </div></div>
  <div v-if="form" class="modal-shade side-sheet" @click.self="closeForm"><section class="modal" role="dialog" aria-modal="true" aria-label="编辑基础资料"><div class="modal-head"><h2>{{form.id?'编辑资料':'新增资料'}}</h2><button class="icon-button" aria-label="关闭" @click="closeForm"><X/></button></div><form @submit.prevent="save"><label>{{tab==='users'?'显示姓名':'名称'}}<input v-model="form.name" maxlength="80" required/></label><label v-if="tab==='plots'">地块实际面积（平方米，可后补）<input v-model="form.areaM2" type="number" min="0.000001" max="1000000000" step="0.000001"/></label><template v-if="tab==='workers'"><label>工号<input v-model="form.code" maxlength="40" required/></label><label>联系方式<input v-model="form.phone" maxlength="40"/></label><label>默认班组<select v-model="form.groupId"><option value="">未分组</option><option v-for="g in boot?.groups?.filter(g=>g.active||g.id===form.groupId)" :key="g.id" :value="g.id">{{g.name}}</option></select></label><p class="muted">默认班组用于筛选人员。实际录入时可选其他班组，修改资料不会改变历史数量归属。</p></template><label v-if="tab==='baskets'">单筐重（公斤）<input v-model="form.weightKg" type="number" min="0.000001" step="any" required/></label><label v-if="tab==='products'">所属类别<select v-model="form.categoryId" required><option value="" disabled>选择类别</option><option v-for="c in boot?.categories" :key="c.id" :value="c.id">{{c.name}}</option></select></label><fieldset v-if="tab==='products'" class="editor-fields reminder-fields"><legend>本次录入数量提醒</legend><p class="muted">留空关闭，超出时由录入人确认。按总重量分配的产品只比较输入净重。</p>
    <div class="form-grid"><label>重量提醒值（公斤）<input type="number" min="0.000001" max="10000000" step="0.000001" v-model="form.warn_kg" placeholder="关闭"/></label>
    <label>计件提醒值（筐）<input type="number" min="0.000001" max="10000000" step="0.000001" v-model="form.warn_pieces" placeholder="关闭"/></label></div>
    </fieldset><template v-if="tab==='users'"><label>登录账号<input v-model="form.username" required pattern="[a-zA-Z0-9_-]{3,40}"/></label><label>{{form.id?'新密码（留空不修改）':'初始密码'}}<input v-model="form.password" type="password" minlength="8" maxlength="72" :required="!form.id" autocomplete="new-password"/></label><label>角色<select v-model="form.role"><option value="RECORDER">记录员</option><option value="ADMIN">老板</option></select></label></template><label class="check-label"><input v-model="form.active" type="checkbox"/>启用</label><p v-if="error" class="notice danger">{{error}}</p><div class="modal-actions"><button type="button" @click="closeForm">取消</button><button class="primary" :disabled="busy||!online" data-quick-submit>{{busy?'正在保存…':'保存资料'}}</button></div></form></section></div>
  <div v-if="ruleProduct" class="modal-shade side-sheet"><section class="modal rule-modal" role="dialog" aria-modal="true" aria-label="配置计费规则"><div class="modal-head"><div><p class="eyebrow">{{ruleProduct.name}} · 独立计费规则</p><h2>配置并保存计费规则</h2></div><button class="icon-button" aria-label="关闭" @click="closeRule"><X/></button></div>
    <div class="version-check"><h3>计费规则对比</h3><p>生效首日原规则 · {{describe(previous)}}</p><p>调整后 · {{describe(rule)}}</p><details><summary>查看历史规则</summary><p v-for="v in boot?.rules.filter(v=>v.product_id===ruleProduct?.id)" :key="v.id">{{v.effective_date}} 至 {{v.end_date||'长期'}} · {{describe(JSON.parse(v.rule_json))}}</p></details></div>
    <fieldset class="editor-fields" :disabled="busy"><div @input="invalidate" @change="invalidate"><div class="form-grid"><label>适用范围<select v-model="scope"><option value="MONTH">指定月份（整月追溯调整）</option><option value="FROM_DATE">自指定日期起（新规则 / 降价）</option></select></label><div v-if="scope==='MONTH'">生效月份<MonthNav aria-label="生效月份" :month="effective.slice(0,7)" @select="effective=$event+'-01'"/></div><label v-else>生效日期<DatePicker label="生效日期" v-model="effective" required/></label><label>工作量分配方式<select v-model="rule.mode"><option value="SEGMENTS">分段填写各部分数量</option><option value="ALLOCATE">按总重量和规则顺序分配</option></select></label></div><p class="notice">{{rule.mode==='SEGMENTS'?'记录员按各阶段填写互不重叠的工作量。阶段顺序和条件由老板设置。':'记录员填写总重量；阶段按下列顺序从剩余重量取量。计件需设置每筐标准公斤数，可设阶段上限。剩余重量未分配完时不允许保存。'}}</p>
    <article v-for="(s,i) in rule.stages" :key="s.key" class="stage-card"><div class="section-title"><h3>优先级 {{i+1}}</h3><div class="button-row"><button class="icon-button" :disabled="i===0" aria-label="上移" @click="move(i,-1)"><ArrowUp :size="16"/></button><button class="icon-button" :disabled="i===rule.stages.length-1" aria-label="下移" @click="move(i,1)"><ArrowDown :size="16"/></button><button class="text-danger" :disabled="rule.stages.length===1" @click="rule.stages.splice(i,1);invalidate()">移除</button></div></div><div class="form-grid"><label>阶段名称<input v-model="s.label" maxlength="60"/></label><label>计费方式<select v-model="s.type"><option value="PIECE">计件 · 筐（步长 0.5）</option><option value="WEIGHT">计重 · 公斤</option></select></label><label>单价（元/{{s.type==='PIECE'?'筐':'公斤'}}）<input v-model="s.rate" type="number" min="0" step="0.0001"/></label><label v-if="rule.mode==='ALLOCATE'&&s.type==='PIECE'">每筐标准重量（公斤）<input v-model="s.kgPerPiece" type="number" min="0.000001" step="any"/></label><label>本阶段数量上限（可留空）<input v-model="s.limit" type="number" min="0" :step="s.type==='PIECE'?0.5:'any'"/></label><label>适用数量下限（可留空）<input v-model="s.min" type="number" min="0" step="any"/></label><label>适用数量上限（可留空）<input v-model="s.max" type="number" min="0" step="any"/></label></div></article><button :disabled="rule.stages.length>=6" @click="addStage();invalidate()"><Plus :size="16"/>增加计费阶段</button><label>调整原因<input v-model="reason" maxlength="500" placeholder="例如：本月番茄计件单价上调" required/></label><p class="muted">追溯涨价请选择目标月份第一天；降价请选择实际生效日期。历史快照保留，更改后应发工资按最新核算更新。试算仅供核对，不写入业务记录。</p></div>
    <section class="trial-panel"><h3><FlaskConical :size="18"/>用示例数据试算</h3><div class="form-grid"><label v-if="rule.mode==='ALLOCATE'">总重量<input v-model="trialInput.totalWeight" type="number" min="0" step="any" @input="invalidate"/></label><template v-else><label v-for="s in rule.stages" :key="s.key">{{s.label}}（{{s.type==='PIECE'?'筐':'所选重量单位'}}）<input v-model="trialInput.quantities[s.key]" type="number" min="0" :step="s.type==='PIECE'?0.5:'any'" @input="invalidate"/></label></template><label>重量单位<select v-model="trialInput.weightUnit" @change="invalidate"><option value="kg">公斤</option><option value="jin">斤</option><option value="g">克</option></select></label></div><button :disabled="trialBusy||!online" @click="trial"><FlaskConical :size="16"/>试算工资</button><div v-if="quote" class="quote-result"><p v-for="(p,i) in quote.parts" :key="i">{{p.label}}：{{p.quantity}}{{p.type==='PIECE'?'筐':'公斤'}} × {{p.rate}} 元 = {{p.amount}} 元</p><strong>本笔工资 ¥ {{Number(quote.amount).toFixed(2)}}</strong></div></section></fieldset><p v-if="error" class="notice danger" role="alert">{{error}}</p><div class="modal-actions"><button @click="closeRule">取消</button><button class="primary" :disabled="busy||trialBusy||!online" @click="publish"><Check :size="17"/>确认并发布规则</button></div>
  </section></div>
</template>
<style>
.catalog-layout{display:grid;grid-template-columns:168px minmax(0,1fr);align-items:start;gap:var(--gap)}
.app-layout .catalog-nav.panel{padding:14px}
.catalog-nav section+section{border-top:1px solid var(--line);padding-top:14px;margin-top:14px}
.catalog-nav h3{font-size:var(--aux);color:var(--muted);margin:0 10px 6px}
.app-layout .catalog-nav button{width:100%;justify-content:flex-start;padding-inline:10px;border:1px solid transparent;background:transparent;color:var(--ink)}
.app-layout .catalog-nav button[aria-pressed=true]{color:var(--green);background:var(--leaf-soft);font-weight:700}
.catalog-main{min-width:0}.catalog-main td{white-space:normal;overflow-wrap:anywhere}.catalog-main td:nth-child(2){min-width:160px}.catalog-main td:last-child{min-width:110px}
.catalog-main .button-row{gap:5px}
.catalog-main .summary-card .button-row{margin-top:12px}
.reminder-fields{padding:12px;background:var(--leaf-soft)}
@media(max-width:1100px){
  .catalog-layout{grid-template-columns:minmax(0,1fr)}
  .app-layout .catalog-nav.panel{display:flex;flex-wrap:wrap;gap:8px}
  .catalog-nav section{flex:1 1 124px;min-width:0}
  .catalog-nav section+section{border:0;margin:0;padding:0}
  .app-layout .catalog-nav button{padding-inline:6px;min-height:42px}
}
</style>
