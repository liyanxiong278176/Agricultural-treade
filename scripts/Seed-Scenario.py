"""Build and assert realistic retained data using public authenticated APIs only."""
import argparse, datetime as dt, json, uuid, urllib.request, urllib.error
from pathlib import Path
p=argparse.ArgumentParser();p.add_argument('--base',default='http://127.0.0.1:8082');p.add_argument('--output',required=True);a=p.parse_args()
if a.base!='http://127.0.0.1:8082':raise SystemExit('Scenario seeding is restricted to isolated backend 8082')
out=Path(a.output);out.mkdir(parents=True,exist_ok=True)
def uid():return str(uuid.uuid4())
def call(path,body=None,token=None,expected=200):
    req=urllib.request.Request(a.base+'/api'+path,data=json.dumps(body,ensure_ascii=False).encode() if body is not None else None,headers={'Content-Type':'application/json',**({'Authorization':'Bearer '+token} if token else {})})
    try:
        with urllib.request.urlopen(req,timeout=60) as r: status=r.status;raw=r.read()
    except urllib.error.HTTPError as e:status=e.code;raw=e.read()
    if status!=expected:raise AssertionError(f'{path}: expected {expected}, got {status}: {raw.decode()}')
    return json.loads(raw)
admin=call('/login',{'username':'admin','password':'Farm@2026'})['token'];recorder=call('/login',{'username':'recorder','password':'Farm@2026'})['token']
boot=call('/bootstrap',token=admin);epoch=boot['farmState']['epoch']
assert boot['farmState']['enforced'] is True and epoch!='legacy'
today=dt.datetime.now(dt.timezone(dt.timedelta(hours=8))).date()
def day(offset):return (today+dt.timedelta(days=offset)).isoformat()
checks=[]
def check(label,condition):
    if not condition:raise AssertionError(label)
    checks.append(label)
def catalog(kind,body):return call('/catalog/'+kind,body,admin)
def save(kind,body,old=None,why='真实场景核对'):
    data={'operationId':uid(),'epoch':epoch,'kind':kind,'id':old['id'] if old else uid(),'body':body,'version':old['version'] if old else None,'reason':why}
    result=call('/farm/operate',data,recorder)['document'];return result
category=catalog('categories',{'name':'场景瓜果类'})
group=catalog('groups',{'name':'采摘一组'})
workers=[catalog('workers',{'name':name,'code':f'SC{i+1:03}','phone':'13800000000','groupId':group['id']}) for i,name in enumerate(['张建国','李秀兰','王海生','陈春梅','刘志强','赵玉芳'])]
plots=[catalog('plots',{'name':name}) for name in ['一号番茄棚','二号黄瓜棚','露天试验地']]
products=[catalog('products',{'name':name,'categoryId':category['id']}) for name in ['场景番茄','场景黄瓜']]
for product in products:
    call('/rules',{'productId':product['id'],'effectiveDate':day(-60),'reason':'真实场景初始规则','scope':'FROM_DATE','rule':{'mode':'SEGMENTS','stages':[{'key':'main','label':'采摘净重','type':'WEIGHT','rate':'0.8'}]}},admin)
batches=[]
for i,(plot,product,label,nospray) in enumerate([(plots[0],products[0],'一号棚秋茬番茄',True),(plots[0],products[0],'一号棚新茬番茄',True),(plots[1],products[1],'二号棚秋茬黄瓜',False),(plots[2],products[0],'露地试验番茄',True)]):
    batches.append(save('batch',{'name':label,'plotId':plot['id'],'productId':product['id'],'start':day(-50+i*4),'end':'','noSpray':nospray,'area':str(400+i*100)}))
save('activity',{'batchId':batches[2]['id'],'date':day(-25),'type':'施药','description':'按标签施药，等待全部安全间隔后采摘','operator':'陈春梅','drugs':[{'name':'场景药品甲（模拟）','quantity':'10','unit':'克','days':7},{'name':'场景药品乙（模拟）','quantity':'5','unit':'克','days':10}],'cost':'80'})
for b in batches:
    save('activity',{'batchId':b['id'],'date':day(-28),'type':'施肥','description':'按本茬实际用量登记追肥','operator':'王海生','cost':'120'})
harvests=[]
for offset in range(-10,0):
    for i,w in enumerate(workers):
        batch=batches[(i+offset)%3];qty=25+i*3+abs(offset)%5
        op={'operationId':uid(),'recordId':uid(),'action':'CREATE','workerId':w['id'],'workDate':day(offset),'period':'AM','productId':batch['productId'],'inputs':{'quantities':{'main':str(qty)},'totalWeight':None,'weightUnit':'kg'},'note':'真实场景历史采摘补录','version':None,'reason':'','entry':{'mode':'ADD','groupId':group['id'],'plotId':batch['plotId'],'batchId':batch['id'],'inputs':{'quantities':{'main':str(qty)},'totalWeight':None,'weightUnit':'kg'}},'epoch':epoch}
        harvests.append(call('/records/operate',op,recorder)['record'])
lots=call('/farm/all/lots',token=admin)
check('连续十天、六名工人采摘记录正式入账',len(harvests)==60 and len(lots)>10)
customers=[save('customer',{'name':name,'contact':contact,'phone':'13900000000','address':'本地配送收货点','active':True}) for name,contact in [('惠民蔬菜配送','王经理'),('丰收生鲜店','李老板'),('学校食堂','赵师傅'),('社区团购','陈团长')]]
def delivery(customer,lot,qty,price):return save('delivery',{'customerId':customer['id'],'date':day(0),'lines':[{'lineId':uid(),'lotId':lot['id'],'stockUnit':'kg','stockQty':str(qty),'saleUnit':'kg','saleQty':str(qty),'price':price}]})
orders=[delivery(customers[0],lots[0],20,'5'),delivery(customers[0],lots[1],20,'6'),delivery(customers[1],lots[2],20,None),delivery(customers[2],lots[3],20,'5')]
receipt=save('receipt',{'customerId':customers[0]['id'],'date':day(0),'amount':'270','method':'微信','pending':False,'allocations':[]})
accounts=call('/farm/all/accounts',token=admin);account=next(x for x in accounts if x['customerId']==customers[0]['id'])
check('跨单收款结清220元且保留多收50元',float(account['over'])==50 and float(account['unpaid'])==0)
neworder=delivery(customers[0],lots[4],10,'5');account=next(x for x in call('/farm/all/accounts',token=admin) if x['customerId']==customers[0]['id'])
check('多收不自动抵扣新货款',float(account['over'])==50 and float(account['unpaid'])==50)
save('credit',{'customerId':customers[0]['id'],'date':day(0),'amount':'20','reason':'客户同意抵新货款20元','allocations':[]})
save('refund',{'customerId':customers[0]['id'],'date':day(0),'amount':'10','method':'微信','reason':'实际退还10元多收款'})
account=next(x for x in call('/farm/all/accounts',token=admin) if x['customerId']==customers[0]['id'])
check('实际抵扣与退款后多收待处理20元、新单未收30元',float(account['over'])==20 and float(account['unpaid'])==30)
save('receipt',{'customerId':customers[1]['id'],'date':day(0),'amount':'100','method':'现金','pending':True,'allocations':[]})
ret=save('return',{'deliveryId':orders[3]['id'],'date':day(0),'reason':'实际退回2公斤，核实完好','lines':[{'lineId':orders[3]['lines'][0]['lineId'],'quantity':'2','disposition':'GOOD'}]})
save('loss',{'lotId':lots[5]['id'],'date':day(0),'stockUnit':'kg','quantity':'2','reason':'分拣发现烂果2公斤'})
save('expense',{'date':day(-12),'category':'种苗','amount':'1000','allocations':[{'batchId':batches[0]['id'],'amount':'600'},{'batchId':batches[1]['id'],'amount':'400'}]})
for i,plot in enumerate(plots):
    call('/farm/operate',{'operationId':uid(),'id':plot['id'],'kind':'plot','epoch':epoch,'version':plot['revision'],'reason':'录入地块实际面积','body':{'name':plot['name'],'area':str(400+i*100)}},recorder)
save('hold',{'lotId':lots[-1]['id'],'paused':True,'reason':'模拟质量待核对，已暂停新增送货'})
bad={'operationId':uid(),'kind':'delivery','id':uid(),'epoch':epoch,'body':{'customerId':customers[0]['id'],'date':day(0),'lines':[{'lineId':uid(),'lotId':lots[0]['id'],'stockUnit':'kg','stockQty':'999999','saleUnit':'kg','saleQty':'999999','price':'5'}]}}
call('/farm/operate',bad,recorder,409);checks.append('超量送货被拒绝且没有错误写入')
invalid={'operationId':uid(),'recordId':uid(),'action':'CREATE','workerId':workers[0]['id'],'workDate':day(-20),'period':'PM','productId':batches[2]['productId'],'inputs':{'quantities':{'main':'10'},'weightUnit':'kg'},'note':'验证间隔期拒绝','entry':{'mode':'ADD','groupId':group['id'],'plotId':batches[2]['plotId'],'batchId':batches[2]['id'],'inputs':{'quantities':{'main':'10'},'weightUnit':'kg'}},'epoch':epoch}
call('/records/operate',invalid,recorder,400);checks.append('施药间隔未满采摘被拒绝')
month=today.strftime('%Y-%m');wages=call('/payroll?month='+month,token=admin)
capture={'id':uid(),'month':month,'fingerprint':wages['fingerprint']}
check('记录员可查看工资',bool(call('/payroll?month='+month,token=recorder)))
call('/payroll/reports',capture,recorder,403);checks.append('正式工资核对表仍为老板权限')
if wages['workers']:
    report=call('/payroll/reports',capture,admin)
    check('月度工资核对表覆盖整月全部工人',len(report['workers'])==len(wages['workers']))
call('/payments',{},admin,410);checks.append('工资付款登记接口已停用')
final={kind:call('/farm/all/'+kind,token=admin) for kind in ['batch','activity','lots','delivery','return','loss','customer','accounts','expense','costs','plot','issues']}
check('地块实际面积独立登记且未丢失',all(any(p['id']==plot['id'] and float(p['area_m2'])==400+i*100 for p in final['plot']) for i,plot in enumerate(plots)))
call('/farm/all/layout',token=admin,expected=410);checks.append('旧地图读取已退役，不能恢复图形')
check('追溯链接来源及客户',bool(call('/farm/trace?lotId='+lots[0]['id'],token=admin)['deliveries']))
check('场景不存在负余量',not any(l['shortage'] for l in final['lots']))
check('成本包含人工和关联农事费用',any(float(c['labor'])>0 and float(c['other'])>0 for c in final['costs']))
manifest={'createdAt':dt.datetime.now(dt.timezone.utc).isoformat(),'epoch':epoch,'checks':checks,'counts':{k:len(v) for k,v in final.items()},'harvestRecords':len(harvests),'accounts':final['accounts'],'batchIds':[b['id'] for b in batches]}
(out/'scenario.json').write_text(json.dumps(manifest,ensure_ascii=False,indent=2),encoding='utf-8')
(out/'scenario-data.json').write_text(json.dumps(final,ensure_ascii=False,indent=2),encoding='utf-8')
print(json.dumps(manifest,ensure_ascii=False,indent=2))
