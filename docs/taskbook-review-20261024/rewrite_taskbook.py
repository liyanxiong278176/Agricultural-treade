from pathlib import Path
from copy import deepcopy
from zipfile import ZipFile, ZIP_DEFLATED
import re,json,hashlib,sys
from lxml import etree as E
from docx import Document
from docx.oxml import OxmlElement
from docx.oxml.ns import qn

ROOT=Path(__file__).parent
TARGET=Path('D:/Users/A2781/Desktop/李焱雄+任务书.docx')
BACKUP=ROOT/'李焱雄+任务书-修改前.docx'
TEXT='''一、主要任务
1.文献调研与技术准备：查阅智慧农业发展、农场管理信息化、采摘用工核算和农产品来源追查等方面的国内外文献，结合农业生产管理应用需求[1]、农业信息互联的可靠性与场景适配研究[2]、生产信息协同研究[3]及种植业溯源研究[4]，梳理本课题的应用背景与研究基础。掌握Spring Boot后端开发、Vue前端交互、MySQL数据管理及浏览器本机存储的基本方法，分析单基地中小农场的人员规模、作业方式和网络条件，完成技术选型与可行性论证，形成与采摘核算主线相关的文献阅读记录。
2.需求分析：区分老板与记录员两类操作角色，参考农场管理系统使用动机和易用性研究[5][6]，梳理采摘录入、往日补录、数量更正、产品计价、工资核对及付款等业务流程，完成用例图、需求清单和角色权限矩阵。老板负责账号、产品计费规则与工资付款，记录员负责授权范围的录入、更正和核对，工人以业务档案管理。明确实际采摘日期与上传时间、当前工资与历史付款的区别，界定哪些业务可以离线保存、哪些操作要求联网。
3.系统设计：借鉴农场管理系统功能组织及生产与财务信息衔接的研究思路[7][8]，采用前后端分离与模块化单体架构，按接口层、业务层和数据访问层划分职责。梳理账号、工人、产品、计费规则、采摘记录、操作回执、工资快照、付款及种植批次等实体，完成数据库ER图、关键表结构、唯一约束与索引设计。结合地块空间展示的应用研究[9]，明确二维示意图与地块编号的关联，图形位置不用于推算实际面积。绘制总体架构图、采摘核算流程图与离线同步时序图。
4.系统开发：结合Spring Boot与Vue全栈开发资料[10]，后端开发业务接口，采用JdbcTemplate访问MySQL，使用Maven管理依赖，实现身份认证、服务端角色权限、输入校验、事务处理及操作留痕；前端采用Vue 3与TypeScript完成组件化页面。老板端实现账号与基础资料管理、产品规则配置、工资查询与付款登记、报表及日志；记录员端实现采摘录入、历史更正、离线保存与同步、每日核对和工资依据查看。电脑与手机浏览器使用相同业务口径，查询、打印和导出均按授权范围提供。
5.采摘核算与工资特色模块：以工人、实际日期、上午或下午时段和产品确定唯一业务记录，数量增加调整原记录，补录与更正保留原因。支持公斤、斤、克换算与扣皮计算，容器数量仅参与扣皮，不重复生成计件工资。产品规则按版本保存，支持计件、计重及分段核算，按实际采摘日期选择适用规则；先计算单笔阶段合计并舍入到分，再汇总工资。展示阶段数量、单价、规则版本及金额，数量更正更新当前应发与未付，原付款和历史快照保持可查，老板登记付款时保存对应工人的账目差额快照。
6.弱网同步与协作模块：使用IndexedDB保存采摘数据与待发送操作，页面缓存支持准备完成后的离线重开。每项操作采用固定标识，恢复连接后以原标识补传，通过服务端回执识别重传；数据库业务唯一约束识别重复劳动登记，版本校验处理多人修改冲突。明确区分本机保存、发送中、结果未知、正式入账和冲突待核对，在线业务拒绝保留输入，不进入待同步队列；断网或结果未知时保留操作，冲突不自动覆盖或相加。账号切换隔离本机记录与积压操作。
7.生产经营关联与报表模块：结合农业数据治理与全过程关联研究[11]，统一工人、产品、地块和批次编号，以种植批次及实际采摘日期组织采收来源。生产履历、安全间隔检查、送货退货、损耗与客户收退款围绕采摘来源和去向组织，相关修改联网提交；工资折算量与实物数量分别处理，送货不超过有效余量，费用关联不重复计入。报表按工人、产品、地块和日期查询，工资与成本可追查来源；筐与公斤分列统计，打印及导出包含全部匹配数据，离线查询明确显示本机已缓存范围。
8.系统测试：围绕正常流程、角色权限和异常边界设计测试用例，采用独立核算表对照计件计重结果，检查规则版本、阶段分配、扣皮和舍入。对重复新增、重复请求、响应丢失、页面重开、多人同时更正、并发付款与超量送货设置实验，核对拒绝后的数据库状态。通过前端单元、后端数据库、浏览器/API、导出文件内容及重启持久化测试检查业务链路，记录测试环境、输入、预期值和实际结果，保留日志、截图和失败证据。
9.论文撰写与成果整理：按GB/T 7714—2015著录参考文献[12]，正文按绪论、相关技术、需求分析、系统设计、系统实现、系统测试、总结与展望组织。用架构图、ER图、流程图、关键实现和测试结果说明方案，使业务规则、程序行为与实验依据对应。整理系统源代码、数据库结构与迁移脚本、部署及使用说明、测试资料和演示材料，说明运行条件与适用边界。
二、具体要求
1.论文要求：结构完整，包含中英文摘要与关键词、正文、图表、参考文献及致谢；相关技术说明选型依据，需求分析提供用例与权限矩阵，系统设计提供架构、数据模型与关键流程，实现部分解释核心处理过程，测试部分列示样例、实验条件及真实结果。引用按首次出现顺序编号，图表与数据来源清楚，不把设计指标写成已经取得的实验结论。
2.设计要求：采摘登记、更正、计价、工资核对与付款形成完整链路，页面操作与后台规则一致。角色权限在服务端执行，记录员不能修改产品计费规则或登记工资付款，任何角色均不能直接删除已进入历史账目快照的采摘记录。当前应发减累计付款得到未付，多付如实提示，不自动生成退款；工资付款属于线下支付事实登记，不接入支付平台。
3.数据与运行要求：关键业务、回执与审计按事务提交，金额使用十进制精确运算。扣皮由服务端按配置版本重算，分摊合计等于原数量或金额；历史配置和付款事实不随更正覆盖。数据库迁移与启动说明完整，系统可按说明在本地独立运行。测试使用专用环境及数据，不连接演示业务库；表格导入先预览，任一行错误整批不提交。
4.交付与过程要求：提交系统源码、数据库脚本、部署与操作说明、测试报告、演示材料及毕业论文，按学院规定完成外文资料阅读、翻译和阶段材料。代码结构清楚，关键业务逻辑有说明，接口输入、权限及异常反馈可查；演示数据标明用途，性能、使用效果及设备检查结论均有对应证据。
三、实验环节技术指标要求
1.核算与功能指标：建立不少于30组独立核算样例，覆盖计件、计重、分段边界、半筐步长、单位换算、扣皮、逐笔舍入及价格版本。系统计算与独立预期金额到分一致，数量与成本分摊合计一致；核心流程、权限、业务唯一性和历史快照保护用例全部通过，异常拒绝后错误写入为0。不得以降低关键用例通过比例容纳账目错误。
2.同步与并发指标：构造100项合法待传操作，同一操作标识累计重传不少于10次，重复执行数为0；断网保存、刷新重开和恢复连接过程中，已明确本机保存的操作丢失数为0。同版本记录被两人同时更正时，仅一个更新成功，另一个得到冲突信息且输入保留；并发付款不超过最新未付，并发送货不超过有效余量。
3.响应与容量指标：在固定配置的独立局域网环境，以10万条采摘记录和20个并发会话测试，预热后连续采样5分钟，核心分页查询和合法单笔保存接口的P95响应时间不超过2秒，非预期请求错误率低于1%。后台正常且无业务冲突时，100项积压操作从触发发送到获得全部明确回执不超过60秒。记录硬件、软件、数据与网络条件，权限拒绝和冲突单独统计。
4.质量与验收指标：统一自动化入口的必选阶段全部执行，无失败、跳过或不稳定重试；打印与导出内容和全部匹配数据一致，后端重启后业务数据保留。密码安全存储，登录态和权限校验有效，手机宽度下主要操作可用。安卓实机的受信HTTPS、离线重开与恢复同步及实体打印分别检查并留证，桌面模拟和打印预览不代替实际设备验收。'''

count=len(re.findall(r'[\u4e00-\u9fff]',TEXT))
assert count>=2000,count
doc=Document(BACKUP)
tc=doc.tables[0].cell(4,0)._tc
body_pr=deepcopy(doc.tables[0].cell(4,0).paragraphs[2]._p.pPr)
head_pr=deepcopy(doc.tables[0].cell(4,0).paragraphs[0]._p.pPr)
ns={'w':'http://schemas.openxmlformats.org/wordprocessingml/2006/main'}
refcell=doc.tables[0].cell(6,0)
titles={}
for p in refcell.paragraphs:
    m=re.match(r'\[(\d+)\]\s*(.+)',p.text)
    if m: titles[int(m[1])]=m[2]
assert len(titles)==12
# Full publication titles, excluding author and publication details, for hover text.
hover={1:'全国智慧农业行动计划（2024—2028年）',2:'中国大田作物智慧种植目标、关键技术与区域模式',3:'装备与信息协同促进现代智慧农业发展研究',4:'基于区块链和星际文件系统的种植业农产品溯源模型',5:'How to encourage farmers to digitize? A study on user typologies and motivations of farm management information systems',6:'Adoption and perception of farm management information systems by future Swiss farm managers – An online study',7:'Dairy Farm Management Information Systems',8:'Integration of Farm Financial Accounting and Farm Management Information Systems for Better Sustainability Reporting',9:'Web Mapping for Farm Management Information Systems: A Review and Australian Orchard Case Study',10:'Spring Boot + Vue.js全栈开发从入门到实战（IntelliJ IDEA版·微课视频版）',11:'粮食生产大数据平台研究进展与展望',12:'信息与文献 参考文献著录规则 GB/T 7714—2015'}
for child in list(tc):
    if child.tag!=qn('w:tcPr'):tc.remove(child)
def elem(name,**attrs):
    x=OxmlElement('w:'+name)
    for k,v in attrs.items():x.set(qn('w:'+k),str(v))
    return x
def run(s,sup=False,bold=False):
    r=elem('r');pr=elem('rPr')
    pr.append(elem('rFonts',ascii='Times New Roman',hAnsi='Times New Roman',eastAsia='宋体'))
    pr.append(elem('sz',val=21));pr.append(elem('color',val='000000'))
    if sup:pr.append(elem('vertAlign',val='superscript'))
    if bold:pr.append(elem('b'))
    r.append(pr);t=elem('t');t.set('{http://www.w3.org/XML/1998/namespace}space','preserve');t.text=s;r.append(t)
    return r
for line in TEXT.splitlines():
    heading=bool(re.match(r'^[一二三]、',line))
    p=elem('p');pr=deepcopy(head_pr if heading else body_pr)
    for tag in ['spacing','keepNext','keepLines','pageBreakBefore']:
        for x in pr.findall(qn('w:'+tag)):pr.remove(x)
    pr.append(elem('spacing',before=105,after=105,beforeLines=50,afterLines=50,line=240,lineRule='auto'))
    pr.append(elem('keepNext',val=0));pr.append(elem('pageBreakBefore',val=0))
    p.append(pr)
    start=0
    for m in re.finditer(r'\[(\d+)\]',line):
        p.append(run(line[start:m.start()],bold=heading))
        n=int(m.group(1));link=elem('hyperlink',anchor=f'task_ref_{n:02}',history=1,tooltip=hover[n])
        link.append(run(m.group(),sup=True));p.append(link);start=m.end()
    p.append(run(line[start:],bold=heading));tc.append(p)

# Every source package part outside the document body is retained verbatim.
payload=E.tostring(doc._element,encoding='UTF-8',xml_declaration=True,standalone=True)
working=ROOT/'revised.docx'
with ZipFile(BACKUP) as src,ZipFile(working,'w',ZIP_DEFLATED) as out:
    for item in src.infolist():out.writestr(item,payload if item.filename=='word/document.xml' else src.read(item.filename))
new=Document(working)
old=Document(BACKUP)
changed=[]
for i,(a,b) in enumerate(zip(old.tables[0].rows,new.tables[0].rows)):
    if a._tr.xml!=b._tr.xml:changed.append(i)
assert changed==[4],changed
first=list(dict.fromkeys(map(int,re.findall(r'\[(\d+)\]',TEXT))))
assert first==list(range(1,13)),first
anchors={x.get(qn('w:name')) for x in new._element.findall('.//w:bookmarkStart',ns)}
links=new._element.findall('.//w:hyperlink',ns)
assert len(links)==12 and all(x.get(qn('w:anchor')) in anchors for x in links)
with ZipFile(BACKUP) as a,ZipFile(working) as b:
    parts=[n for n in a.namelist() if a.read(n)!=b.read(n)]
assert parts==['word/document.xml'],parts
(ROOT/'revised-text.txt').write_text(TEXT,encoding='utf-8')
record={'target':str(TARGET),'backup':str(BACKUP),'chinese_characters':count,'references':12,'foreign_papers':5,'citation_links':len(links),'first_citation_order_correct':True,'all_targets_exist':True,'changed_table_rows_0based':changed,'changed_package_parts':parts,'schedule_and_identity_and_reference_list_unchanged':True,'before_sha256':hashlib.sha256(BACKUP.read_bytes()).hexdigest(),'after_sha256':hashlib.sha256(working.read_bytes()).hexdigest()}
(ROOT/'verification.json').write_text(json.dumps(record,ensure_ascii=False,indent=2),encoding='utf-8')
print(json.dumps(record,ensure_ascii=False,indent=2))
