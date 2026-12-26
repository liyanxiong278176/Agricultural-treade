<script setup lang="ts">
import DatePicker from './DatePicker.vue'
import {computed,ref,onMounted,watch} from 'vue'
import {boot,localDate,session} from '../data'
import {farmRows as rows,farmDownloaded,farmError,loadFarm,saveFarm,farmPending,retryFarm,newFarmForm,nameOf,type FarmRow as Row} from '../farm'
import {askAssistant,useDraft,askReason,money,refreshVersion} from '../ui'
import {wholeMonth} from '../range'
import type {AssistantSource} from '../assistant'
import SalesOverview from './SalesOverview.vue'
const props=defineProps<{month:string;source?:AssistantSource}>()
const tabs:Record<string,string>={overview:'经营概览',lots:'产品库存',delivery:'送货销售',accounts:'客户货款',customer:'客户资料'}
const titles:Record<string,string>={customer:'客户资料',delivery:'送货单',receipt:'收款',refund:'退款',loss:'损耗',stock:'库存调整',return:'退货'}
const tab=ref('overview'),search=ref(''),from=ref(''),to=ref(''),customer=ref(''),product=ref(''),filter=ref('全部客户'),range=ref(wholeMonth(props.month))
const error=ref(''),notice=ref(''),busy=ref(false),weight=ref('jin')
const kind=ref(''),form=ref<Row>({}),original=ref<Row>(),why=ref('')
const edits=useDraft(()=>[form.value,why.value],()=>!!kind.value)
const clients=computed(()=>rows.value.customer||[])
const products=computed(()=>boot.value?.products||[])
const list=(key:string):Row[]=>rows.value[key]||[]
const active=(key:string)=>list(key).filter(r=>!r.void)
const client=(id:string)=>nameOf('customer',id)
const item=(id:string)=>products.value.find(p=>p.id===id)?.name||'—'
const pid=(l:Row)=>l.productId||list('lots').find(r=>r.id===l.lotId)?.productId||''
const unit=(u:string)=>u==='piece'?'筐':u==='jin'?'斤':'公斤'
const round=(n:number)=>Math.round(n*1e6)/1e6
const amount=(r:Row)=>r.lines.reduce((s:number,l:Row)=>s+Number(l.amount||0),0)
const estimate=computed(()=>form.value.lines?.reduce((s:number,l:Row)=>s+Math.round(Number(l.price)*Number(l.saleQty)*100||0),0)/100||0)
function pair(r:Row,key=''){
 const kg=Number(r[key+'kg']),pieces=Number(r[key+'piece'])
 return [kg?round(kg*(weight.value==='jin'?2:1))+unit(weight.value):'',pieces?round(pieces)+'筐':''].filter(Boolean).join(' / ')||'0'
}
const stock=(id:string)=>pair(list('inventory').find(r=>r.id===id)||{})
const account=(id:string)=>list('accounts').find(r=>r.customerId===id)||{}
const balance=(id:string)=>Number(account(id).unpaid||0)-Number(account(id).over||0)
function label(v:number){return Math.abs(v)<0.005?'已结清':(v<0?'预付 ':'欠款 ')+money(Math.abs(v))}
const match=(s:string)=>s.toLowerCase().includes(search.value.trim().toLowerCase())
const within=(d:string)=>(!from.value||d>=from.value)&&(!to.value||d<=to.value)
const accounts=computed(()=>list('accounts').filter(a=>match(a.name)&&(
 filter.value==='全部客户'||filter.value===(a.unpaid>0?'有欠款':a.over>0?'有预付':'已结清')
)).sort((a,b)=>b.unpaid-a.unpaid))
const todayPaid=computed(()=>active('receipt').filter(r=>r.date===localDate()).reduce((s,r)=>s+Number(r.amount),0))
const total=(k:string)=>list('accounts').reduce((s,a)=>s+Number(a[k]),0)
function open(key:string,date='',id=''){
 tab.value=key==='receipt'||key==='refund'||key==='credit'?'accounts':key==='return'?'delivery':tabs[key]?key:'lots'
 search.value='';customer.value='';product.value=id;filter.value='全部客户'
 from.value=date;to.value=date;notice.value='';error.value=''
}
function statement(id:string){open('accounts');customer.value=id}
function overviewLink(key:string,date?:string,id?:string){
 open(key,date,id)
 if(!date&&key==='delivery'){from.value=range.value.from;to.value=range.value.to}
}
async function reload(){
 try{await loadFarm();farmError.value=''}catch(e){error.value=(e as Error).message}
}
onMounted(()=>{
 const src=props.source
 if(src?.kind){open(src.kind);search.value=src.search||'';customer.value=src.customerId||'';from.value=src.from||'';to.value=src.to||''}
 void reload()
})
watch(refreshVersion,reload)
function addLine(){form.value.lines.push({lineId:crypto.randomUUID(),productId:'',stockUnit:'kg',saleUnit:weight.value,price:'',saleQty:'',stockQty:''})}
function choose(l:Row){
 const inv=list('inventory').find(r=>r.id===l.productId)
 l.stockUnit=inv?.piece&&!inv.kg?'piece':'kg'
 l.saleUnit=l.stockUnit==='piece'?'piece':weight.value
}
const cross=(l:Row)=>(l.stockUnit==='piece')!==(l.saleUnit==='piece')
function start(k:string,id='',old?:Row){
 original.value=old;why.value='';error.value='';notice.value=''
 const r:Row=old?JSON.parse(JSON.stringify(old)):{...newFarmForm(k),date:localDate(),customerId:id,productId:'',type:'opening',stockUnit:weight.value,method:'微信'}
 form.value=r
 if(k==='customer'){r.active??=true;r.opening??=0;r.openingType??='debt'}
 if(k==='delivery'){
  if(!old){r.lines=[];addLine();r.collected=0}
  for(const l of r.lines){l.productId=pid(l);l.price??=''}
 }
 if(k==='return'&&old)for(const l of r.lines)l.productId=pid(l)
 if(k==='return'&&!old){r.deliveryId=id;r.lines=[];returnLines()}
 if(k==='loss'||k==='stock'){r.productId=old?pid(r):id;if(!old)r.stockUnit=weight.value}
 kind.value=k;edits.remember()
}
const source=computed(()=>list('delivery').find(d=>d.id===form.value.deliveryId))
function returnLines(){form.value.lines=source.value?.lines.map((l:Row)=>({lineId:l.lineId,productId:pid(l),stockUnit:l.stockUnit,quantity:'',disposition:'GOOD'}))||[]}
async function close(){if(!busy.value&&await edits.canClose()){kind.value='';error.value=''}}
async function commit(k:string,data:Row,old?:Row,reason='',print=false){
 if(busy.value)return
 busy.value=true;error.value=''
 try{
  const result:any=await saveFarm(k,data,old,reason)
  kind.value='';notice.value=titles[k]+'已保存';await reload()
  if(print&&result?.document)await output(ticket(result.document),false)
 }catch(e){error.value=(e as Error).message}finally{busy.value=false}
}
function submit(print=false){
 const r=JSON.parse(JSON.stringify(form.value))
 if(kind.value==='delivery')for(const l of r.lines){
  if(!cross(l))l.stockQty=l.saleUnit==='jin'?round(Number(l.saleQty)/2):Number(l.saleQty)
  if(l.price==='')l.price=null
 }
 if(kind.value==='return'){r.lines=r.lines.filter((l:Row)=>Number(l.quantity)>0);if(!original.value||r.automatic)r.amount=null}
 if(['stock','loss'].includes(kind.value)&&r.stockUnit==='jin'){r.stockUnit='kg';r.quantity=round(r.quantity/2)}
 void commit(kind.value,r,original.value,why.value,print)
}
async function cancel(k:string,r:Row){
 const reason=await askReason({title:'作废这笔'+titles[k]+'？',detail:'仅用于误录。已收到的钱需要单独核对，作废送货不会撤销收款。',action:'作废误录'})
 if(reason)await commit(k,{void:true},r,reason)
}
async function retry(){
 try{await retryFarm();kind.value='';farmError.value='';notice.value='已确认上次提交'}catch(e){error.value=(e as Error).message}
}
function lastReceipt(id:string){
 return active('receipt').filter(r=>r.customerId===id).map(r=>r.date).sort().at(-1)||'—'
}
const flows=computed(()=>{
 const id=customer.value
 let cents=Math.round(Number(account(id).opening||0)*100)
 const events:{k:string,r:Row,detail:string,change:number}[]=[]
 for(const k of ['delivery','return','receipt','refund'])for(const r of active(k)){
  if(r.customerId!==id)continue
  const v=k==='delivery'?amount(r):Number(r.amount||0)
  const detail=k==='delivery'?summary(r):k==='return'?r.lines.map((l:Row)=>item(pid(l))+l.quantity+unit(l.stockUnit)).join('、'):r.method
  events.push({k,r,detail,change:Math.round(v*100)*(['receipt','return'].includes(k)?-1:1)})
 }
 events.sort((a,b)=>a.r.date.localeCompare(b.r.date)||String(a.r.createdAt||'').localeCompare(String(b.r.createdAt||'')))
 let opening=cents
 const lines=events.filter(e=>{
  if(from.value&&e.r.date<from.value)opening+=e.change
  return within(e.r.date)
 }).map(e=>{opening+=e.change;return {...e,balance:opening/100}})
 return {lines,closing:opening/100,initial:(opening-lines.reduce((s,e)=>s+e.change,0))/100}
})
function summary(d:Row){return d.lines.map((l:Row)=>item(pid(l))+' '+l.saleQty+unit(l.saleUnit)+(l.price==null?'（待定价）':' × '+l.price+'元')).join('、')}
const deliveries=computed(()=>list('delivery').filter(d=>within(d.date)&&(!customer.value||customer.value===d.customerId)&&(!product.value||d.lines.some((l:Row)=>pid(l)===product.value))&&match(client(d.customerId)+summary(d)+d.code)).sort((a,b)=>b.date.localeCompare(a.date)))
const destinations=computed(()=>deliveries.value.filter(d=>!d.void).flatMap(d=>d.lines.filter((l:Row)=>pid(l)===product.value).map((l:Row)=>({d,l}))))
type Sheet=(string|number)[][]
function ticket(d:Row):Sheet{
 return [['送货单',client(d.customerId),d.date,d.code],['产品','数量','单位','单价（元）','金额（元）'],...d.lines.map((l:Row)=>[item(pid(l)),l.saleQty,unit(l.saleUnit),l.price??'待定价',l.amount??'待定价']),['已定价合计',money(amount(d))],['备注',d.note||''],['客户签收','__________________']]
}
const bill=computed<Sheet>(()=>[['客户对账单',client(customer.value),from.value||'期初',to.value||localDate()],['期初余额',label(flows.value.initial)],['日期','内容','业务','余额变化（元）','余额'],...flows.value.lines.map(e=>[e.r.date,e.detail,titles[e.k],e.change/100,label(e.balance)]),['期末余额',label(flows.value.closing)]])
async function output(sheet:Sheet,excel:boolean){
 try{
  if(excel){
   const res=await fetch('/api/farm/sheet',{method:'POST',headers:{'Content-Type':'application/json',Authorization:'Bearer '+session.value?.token},body:JSON.stringify(sheet)})
   if(!res.ok)throw new Error('导出失败，请检查连接或缩短日期范围')
   const url=URL.createObjectURL(await res.blob()),a=document.createElement('a')
   a.href=url;a.download=sheet[0].slice(0,2).join('-')+'.xlsx';a.click();setTimeout(()=>URL.revokeObjectURL(url),1000)
  }else{
   const frame=document.createElement('iframe');frame.style.cssText='position:fixed;left:-10000px;width:800px'
   document.body.append(frame)
   const doc=frame.contentDocument!,table=doc.createElement('table')
   table.style.cssText='width:100%;border-collapse:collapse;font:14px sans-serif'
   for(const line of sheet){const tr=table.insertRow();for(const value of line){const cell=tr.insertCell();cell.textContent=String(value);cell.style.cssText='border:1px solid #888;padding:10px;overflow-wrap:anywhere'}}
   doc.body.append(table);frame.contentWindow!.print();setTimeout(()=>frame.remove(),60000)
  }
 }catch(e){error.value=(e as Error).message}
}
</script>
<template>
<section class="farm-business">
<header class="page-intro"><div><h1>销售经营</h1><small>上次更新 {{farmDownloaded||'正在加载…'}}</small></div>
<div class="button-row"><button @click="askAssistant(['销售经营',tabs[tab],search])">询问经营助手</button><button @click="reload">刷新业务资料</button></div></header>
<nav class="farm-tabs"><button v-for="(name,k) in tabs" :class="{primary:tab===k}" @click="open(String(k))">{{name}}</button></nav>
<p v-if="error||farmError" role="alert" class="notice danger">{{error||farmError}}</p><p v-if="notice" class="notice success">{{notice}}</p>
<p v-if="farmPending" class="notice"><button @click="retry">确认上笔提交</button></p>
<template v-if="rows.inventory">
<SalesOverview v-if="tab==='overview'" v-model="range" @create="start" @open="overviewLink" @detail="d=>{open('delivery');search=d.code}" @account="a=>statement(a.id)"/>
<template v-else>
<div class="button-row tools">
<template v-if="tab==='accounts'&&customer"><button @click="statement('')">返回客户列表</button><h2>{{client(customer)}} · {{label(balance(customer))}}</h2></template>
<input v-else v-model="search" type="search" :placeholder="tab==='lots'?'查找产品':tab==='delivery'?'查找客户、产品、单号':'查找客户'"/>
<template v-if="tab==='delivery'||(tab==='accounts'&&customer)">
<DatePicker v-model="from" label="开始日期" :max="to"/>至<DatePicker v-model="to" label="结束日期" :min="from"/>
<button @click="from=to=''">全部日期</button></template>
<template v-if="tab==='lots'">
<select v-model="weight" aria-label="重量单位"><option value="jin">斤</option><option value="kg">公斤</option></select>
<button @click="start('stock',product)">期初库存 / 盘点</button><button @click="start('loss',product)">登记损耗</button>
</template>
<template v-if="tab==='delivery'"><select v-model="product" aria-label="产品"><option value="">全部产品</option><option v-for="p in products" :value="p.id">{{p.name}}</option></select>
<button class="primary" @click="start('delivery')">＋ 新增送货</button></template>
<button v-if="tab==='customer'" class="primary" @click="start('customer')">＋ 新增客户</button>
<template v-if="tab==='accounts'"><button class="primary" @click="start('receipt',customer)">登记收款</button>
<button @click="start('refund',customer)">退款</button>
<template v-if="customer"><button @click="output(bill,false)">打印对账单</button><button @click="output(bill,true)">导出 Excel</button></template></template>
</div>
<template v-if="tab==='lots'">
<div class="panel table-wrap"><table><thead><tr><th>产品</th><th>累计采收</th><th>已销售（扣退货）</th><th>损耗</th><th>期初及调整</th><th>当前库存</th><th>操作</th></tr></thead>
<tbody><tr v-for="r in rows.inventory.filter(r=>match(r.name))" :key="r.id"><td>{{r.name}}</td><td>{{pair(r,'harvest')}}</td><td>{{pair(r,'sold')}}</td><td>{{pair(r,'loss')}}</td><td>{{pair(r,'adjust')}}</td><td><strong>{{pair(r)}}</strong> <span v-if="r.shortage" class="tag error">负库存 · 待核对</span></td><td><button @click="product=product===r.id?'':r.id">{{product===r.id?'收起':'查看去向'}}</button></td></tr></tbody></table></div>
<div v-if="product" class="panel table-wrap"><h2>{{item(product)}} · 销售去向</h2>
<table><thead><tr><th>日期</th><th>客户</th><th>销售数量</th><th>单价</th><th>金额</th></tr></thead>
<tbody><tr v-for="{d,l} in destinations"><td>{{d.date}}</td><td><button class="link-button" @click="statement(d.customerId)">{{client(d.customerId)}}</button></td><td>{{l.saleQty}}{{unit(l.saleUnit)}}</td><td>{{l.price??'待定价'}}</td><td>{{l.amount==null?'待定价':money(l.amount)}}</td></tr></tbody></table>
<p v-if="!destinations.length">暂无销售记录</p></div>
<details v-for="key in ['stock','loss']" class="panel"><summary>{{titles[key]}}记录</summary>
<div v-for="r in list(key).filter(r=>!product||pid(r)===product)" class="button-row">{{r.date}} · {{item(pid(r))}} {{r.type==='opening'?'期初':r.type==='increase'?'盘盈':r.type==='decrease'?'盘亏':'损耗'}} {{r.quantity}}{{unit(r.stockUnit)}} · {{r.reason}}
<span v-if="r.void">已作废</span><template v-else><button @click="start(key,'',r)">修改</button><button @click="cancel(key,r)">作废误录</button></template></div></details>
</template>
<template v-if="tab==='customer'"><div class="panel table-wrap"><table><thead><tr><th>客户</th><th>联系人</th><th>电话</th><th>地址</th><th>期初余额</th><th>操作</th></tr></thead>
<tbody><tr v-for="r in clients.filter(r=>match(r.name+r.phone))"><td>{{r.name}} {{r.active===false?'（停用）':''}}</td><td>{{r.contact}}</td><td>{{r.phone}}</td><td>{{r.address}}</td><td>{{label(account(r.id).opening||0)}}</td><td><button @click="start('customer','',r)">编辑</button> <button @click="statement(r.id)">对账</button></td></tr></tbody></table></div></template>
<template v-if="tab==='delivery'">
<div class="panel table-wrap"><table><thead><tr><th>送货日期</th><th>客户</th><th>产品与数量</th><th>已定价金额</th><th>操作</th></tr></thead>
<tbody><tr v-for="d in deliveries" :key="d.id"><td>{{d.date}}<small>{{d.code}}</small></td><td>{{client(d.customerId)}}</td><td>{{summary(d)}}</td><td>{{money(amount(d))}}</td><td>
<span v-if="d.void">已作废</span><div v-else class="button-row"><button @click="start('delivery','',d)">修改 / 补价</button><button @click="start('return',d.id)">退货</button><button @click="output(ticket(d),false)">打印</button><button @click="output(ticket(d),true)">Excel</button><button @click="cancel('delivery',d)">作废</button></div>
</td></tr></tbody></table><p v-if="!deliveries.length">暂无匹配的送货记录</p></div>
<details class="panel"><summary>退货记录</summary><div class="button-row" v-for="r in list('return')">{{r.date}} {{client(r.customerId)}} <span v-for="l in r.lines">{{item(pid(l))}} {{l.quantity}}{{unit(l.stockUnit)}} · {{l.disposition==='GOOD'?'完好':l.disposition==='LOSS'?'损坏':'待核对'}}</span>
{{r.reason}} {{r.amount==null?'待定价':money(r.amount)}}<span v-if="r.void">已作废</span><template v-else><button @click="start('return','',r)">更正</button><button @click="cancel('return',r)">作废</button></template></div></details>
</template>
<template v-if="tab==='accounts'&&!customer">
<div class="metrics-sales"><div v-for="[name,v] in [['累计未收',total('unpaid')],['今日收款',todayPaid],['客户预付',total('over')]]" class="panel"><small>{{name}}</small><strong>{{money(Number(v))}}</strong></div></div>
<div class="button-row"><button v-for="v in ['全部客户','有欠款','已结清','有预付']" :class="{primary:filter===v}" @click="filter=v">{{v}}</button></div>
<p class="muted">累计应收已扣退货，实收已扣退款。当前余额包含期初欠款或预付。</p><div class="panel table-wrap"><table><thead><tr><th>客户</th><th>累计应收</th><th>累计实收</th><th>当前余额</th><th>最近收款日期</th><th>操作</th></tr></thead>
<tbody><tr v-for="a in accounts" :key="a.customerId"><td><button class="link-button" @click="statement(a.customerId)">{{a.name}}</button><small v-if="a.pendingOrders">{{a.pendingOrders}} 单待定价</small></td><td>{{money(a.sales-a.returns)}}</td><td>{{money(a.received-a.refunded)}}</td>
<td><strong class="tag" :class="a.unpaid?'error':a.over?'warning':'good'">{{label(a.unpaid-a.over)}}</strong></td><td>{{lastReceipt(a.customerId)}}</td>
<td><button @click="start(a.over?'refund':'receipt',a.customerId)">{{a.over?'退款':'收款'}}</button> <button @click="statement(a.customerId)">对账</button></td></tr></tbody></table><p v-if="!accounts.length">暂无匹配客户</p></div>
</template>
<div v-if="tab==='accounts'&&customer" class="panel table-wrap"><p>期初 {{label(flows.initial)}}　期末 {{label(flows.closing)}}</p>
<table><thead><tr><th>日期</th><th>业务</th><th>明细</th><th>余额变化</th><th>剩余余额</th><th>操作</th></tr></thead>
<tbody><tr v-for="e in flows.lines" :key="e.r.id"><td>{{e.r.date}}</td><td>{{titles[e.k]}}</td><td>{{e.detail}} {{e.r.note}}</td><td>{{money(e.change/100)}}</td><td>{{label(e.balance)}}</td><td>
<button @click="start(e.k,'',e.r)">查看 / 修改</button><button v-if="['refund','receipt'].includes(e.k)" @click="cancel(e.k,e.r)">作废</button></td></tr></tbody></table></div>
</template></template>
<div v-if="kind" class="modal-shade side-sheet" @click.self="close"><section class="modal" role="dialog" aria-modal="true">
<header class="modal-head"><h2>{{original?'修改':'登记'}}{{titles[kind]}}</h2><button @click="close">关闭</button></header>
<form @submit.prevent="submit(($event as SubmitEvent).submitter?.id==='print-sale')">
<fieldset class="editor-fields" :disabled="busy">
<div class="form-grid">
<template v-if="kind==='customer'">
<label>客户名称<input v-model.trim="form.name" required/></label><label>联系人<input v-model="form.contact"/></label>
<label>电话<input v-model="form.phone"/></label><label>地址<input v-model="form.address"/></label>
<label>期初类型<select v-model="form.openingType"><option value="debt">期初欠款</option><option value="prepaid">期初预付款</option></select></label>
<label>期初金额（元）<input v-model.number="form.opening" type="number" min="0" step=".01" required/></label>
<label class="check-label"><input type="checkbox" v-model="form.active"/>启用客户</label>
</template>
<template v-else>
<label v-if="['delivery','receipt','refund'].includes(kind)">客户<select v-model="form.customerId" required :disabled="!!original&&kind!=='delivery'"><option value="">选择客户</option><option v-for="r in clients.filter(r=>r.active!==false||r.id===form.customerId)" :value="r.id">{{r.name}}</option></select></label>
<label>实际日期<DatePicker label="实际日期" v-model="form.date" required :max="localDate()"/></label>
</template>
<template v-if="kind==='stock'||kind==='loss'">
<label>产品<select required v-model="form.productId"><option value="">选择产品</option><option v-for="p in products" :value="p.id">{{p.name}}</option></select>库存 {{stock(form.productId)}}</label>
<label v-if="kind==='stock'">类型<select required v-model="form.type"><option value="opening">期初库存</option><option value="increase">盘盈（增加）</option><option value="decrease">盘亏（减少）</option></select></label>
<label>本次数量<input type="number" required min=".000001" step="any" v-model.number="form.quantity"/></label>
<label>单位<select v-model="form.stockUnit"><option v-for="u in ['jin','kg','piece']" :value="u">{{unit(u)}}</option></select></label>
</template>
</div>
<template v-if="kind==='delivery'">
<div class="panel form-grid" v-for="(l,i) in form.lines" :key="l.lineId">
<label>产品<select v-model="l.productId" required @change="choose(l)"><option value="">选择产品</option><option v-for="p in products" :value="p.id">{{p.name}}</option></select></label>
<label>库存 {{stock(l.productId)}}<select v-model="l.stockUnit"><option value="kg">按重量出库</option><option value="piece">按筐出库</option></select></label>
<label>销售数量<input type="number" min=".000001" step="any" required v-model.number="l.saleQty"/></label>
<label>销售单位<select v-model="l.saleUnit"><option v-for="u in ['jin','kg','piece']" :value="u">{{unit(u)}}</option></select></label>
<label v-if="cross(l)">实际出库（{{unit(l.stockUnit)}}）<input type="number" min=".000001" step="any" required v-model.number="l.stockQty"/></label>
<label>单价（元 / {{unit(l.saleUnit)}}）<input type="number" step=".0001" min="0" placeholder="留空待定价" v-model.number="l.price"/></label>
<button v-if="form.lines.length>1" type="button" @click="form.lines.splice(i,1)">移除产品</button></div>
<button type="button" @click="addLine">＋ 添加产品</button>
<p>已定价合计 <strong>{{money(estimate)}}</strong></p>
<label v-if="!original">本次收款（元）<input type="number" v-model.number="form.collected" min="0" step=".01"/></label>
<p v-if="!original">本单剩余 {{label(estimate-Number(form.collected))}} · 客户累计 {{label(balance(form.customerId)+estimate-Number(form.collected))}}</p>
</template>
<template v-if="kind==='return'">
<label>原送货单<select required v-model="form.deliveryId" :disabled="!!original" @change="returnLines"><option value="">选择送货单</option><option v-for="d in active('delivery')" :value="d.id">{{d.date}} {{client(d.customerId)}} {{summary(d)}}</option></select></label>
<div class="form-grid" v-for="l in form.lines">
<label>{{item(pid(l))}}退回数量（{{unit(l.stockUnit)}}）<input type="number" min="0" step="any" v-model.number="l.quantity" placeholder="未退可留空"/></label>
<label>处理<select v-model="l.disposition"><option value="GOOD">完好，恢复库存</option><option value="LOSS">损坏，计入损耗</option></select></label>
</div></template>
<template v-if="kind==='receipt'||kind==='refund'">
<p>当前 {{label(balance(form.customerId))}}</p>
<label>本次{{titles[kind]}}（元）<input v-model.number="form.amount" type="number" min=".01" step=".01" required/></label>
<button v-if="kind==='receipt'&&!original&&balance(form.customerId)>0" type="button" @click="form.amount=balance(form.customerId)">全部收清</button>
<p>保存后 {{label(balance(form.customerId)+(kind==='receipt'?-1:1)*(Number(form.amount)-Number(original?.amount||0)))}}</p>
</template>
<label v-if="['receipt','refund'].includes(kind)||(kind==='delivery'&&!original&&form.collected>0)">收付款方式<select required v-model="form.method"><option v-for="m in ['微信','支付宝','现金','银行转账','其他']">{{m}}</option><option v-if="original">{{original.method}}</option></select></label>
<label v-if="['stock','loss','return','refund'].includes(kind)">业务原因<input required v-model.trim="form.reason"/></label>
<label>备注<input v-model="form.note"/></label>
<label v-if="original">修改原因<input required v-model.trim="why"/></label>
</fieldset>
<p v-if="error" class="notice danger">{{error}}</p>
<div class="modal-actions"><button type="button" @click="close">取消</button><button class="primary" :disabled="busy">保存{{titles[kind]}}</button><button v-if="kind==='delivery'" id="print-sale" :disabled="busy">保存并打印</button></div>
</form></section></div>
</section></template>
<style scoped>
.farm-tabs,.tools{display:flex;gap:8px;flex-wrap:wrap;margin:18px 0;align-items:center}
.tools input,.tools select{width:auto;max-width:100%}
.panel{margin-block:14px;padding:16px}
.metrics-sales{display:grid;grid-template-columns:repeat(3,1fr);gap:12px}
.metrics-sales strong{display:block;font-size:1.5rem;margin-top:8px;font-variant-numeric:tabular-nums}
.table-wrap{overflow:auto}
td small{display:block}
summary{cursor:pointer;font-weight:600}
details .button-row{padding-block:10px;border-bottom:1px solid var(--line)}
.editor-fields{display:grid;gap:12px}
@media(max-width:720px){.metrics-sales{grid-template-columns:1fr;gap:4px}.metrics-sales .panel{display:flex;align-items:center;justify-content:space-between;margin:0}.tools input{flex:1;min-width:125px}.farm-tabs{gap:4px}.farm-tabs button{padding-inline:9px}.table-wrap table{min-width:620px}}
</style>