# 2026-10-19 前后端逐步联调

环境：`http://localhost:4183`，专用MySQL `13317`、后端 `8082`，数据库 `harvest_scenario_20261018_220728_ce9135`；没有使用业务库 `harvest`。

联调标签：`联调-430422`。模拟数据、截图、接口拒绝证据和SQL快照全部保留。

## 当前结果

36步浏览器链路与截图复查已完成。发现非施药农事显示空药品字段和空明细标题，修复前回归用例复现了两处错误，修复后3条组件用例通过；真实多药间隔和零值、否仍完整展示。

修复后已从根目录执行统一入口，完整回归 `20261019-113545-c6389e` 通过：前端38条、H2与MySQL后端各70条、浏览器53条及严格场景浏览器2条，无失败、跳过或不稳定重试；Excel文件、重启持久化与数据快照阶段全部通过。

本次操作覆盖正常流程、超量拒绝、安全间隔拒绝、记录员权限、离线查询／写入限制和Excel读取；它不是所有输入组合或安卓实机的穷举验收。

## 业务账核验

| 项目 | 结果 |
| --- | --- |
| 实际采摘 | 100公斤 |
| 工资 | 100 × 0.8 = 80元 |
| 灌溉费用 | 30元，仅一笔关联费用 |
| 总成本 | 110元 |
| 两笔送货 | 20公斤100元、10公斤50元 |
| 实际收款／退款 | 120元／10元 |
| 完好退货 | 2公斤、按原价调整10元 |
| 剩余可送量 | 100 − 20 − 10 + 2 = 72公斤 |
| 当前未收／多收待处理 | 50元／20元，未自动跨新单抵扣 |
| 扣除退货后销售／当前差额 | 140元／30元，不代表最终净利润 |

## 每步截图

### 第1步：打开登录页

![第1步：打开登录页](<D:/agent_learning/Agricultural treade/docs/integration-runs/20261019-step-by-step/01-login.png>)

### 第2步：记录员登录与资料核对

![第2步：记录员登录与资料核对](<D:/agent_learning/Agricultural treade/docs/integration-runs/20261019-step-by-step/02-recorder-dashboard.png>)

### 第3步：种植档案查询

![第3步：种植档案查询](<D:/agent_learning/Agricultural treade/docs/integration-runs/20261019-step-by-step/03-batches.png>)

### 第4步：填写联调种植档案

![第4步：填写联调种植档案](<D:/agent_learning/Agricultural treade/docs/integration-runs/20261019-step-by-step/04-batch-form.png>)

### 第5步：种植档案保存并持久化

![第5步：种植档案保存并持久化](<D:/agent_learning/Agricultural treade/docs/integration-runs/20261019-step-by-step/05-batch-saved.png>)

### 第6步：填写灌溉与费用

![第6步：填写灌溉与费用](<D:/agent_learning/Agricultural treade/docs/integration-runs/20261019-step-by-step/06-activity-form.png>)

### 第7步：农事保存且成本只计一次

![第7步：农事保存且成本只计一次](<D:/agent_learning/Agricultural treade/docs/integration-runs/20261019-step-by-step/07-activity-saved.png>)

### 第8步：录入100公斤采摘

![第8步：录入100公斤采摘](<D:/agent_learning/Agricultural treade/docs/integration-runs/20261019-step-by-step/08-harvest-form.png>)

### 第9步：核对80元工资与100公斤实物量

![第9步：核对80元工资与100公斤实物量](<D:/agent_learning/Agricultural treade/docs/integration-runs/20261019-step-by-step/09-harvest-saved.png>)

### 第10步：查看工资计算依据与规则版本

![第10步：查看工资计算依据与规则版本](<D:/agent_learning/Agricultural treade/docs/integration-runs/20261019-step-by-step/10-wage-evidence.png>)

### 第11步：填写模拟客户资料

![第11步：填写模拟客户资料](<D:/agent_learning/Agricultural treade/docs/integration-runs/20261019-step-by-step/11-customer-form.png>)

### 第12步：客户保存和自动编号

![第12步：客户保存和自动编号](<D:/agent_learning/Agricultural treade/docs/integration-runs/20261019-step-by-step/12-customer-saved.png>)

### 第13步：填写20公斤、100元送货单

![第13步：填写20公斤、100元送货单](<D:/agent_learning/Agricultural treade/docs/integration-runs/20261019-step-by-step/13-delivery-form.png>)

### 第14步：核对剩余80公斤与应收100元

![第14步：核对剩余80公斤与应收100元](<D:/agent_learning/Agricultural treade/docs/integration-runs/20261019-step-by-step/14-delivery-saved.png>)

### 第15步：拒绝超量送货且无错误写入

![第15步：拒绝超量送货且无错误写入](<D:/agent_learning/Agricultural treade/docs/integration-runs/20261019-step-by-step/15-overship-rejected.png>)

### 第16步：填写实际收款120元

![第16步：填写实际收款120元](<D:/agent_learning/Agricultural treade/docs/integration-runs/20261019-step-by-step/16-receipt-form.png>)

### 第17步：核对多收待处理20元

![第17步：核对多收待处理20元](<D:/agent_learning/Agricultural treade/docs/integration-runs/20261019-step-by-step/17-account-overreceipt.png>)

### 第18步：新增第二张50元送货单

![第18步：新增第二张50元送货单](<D:/agent_learning/Agricultural treade/docs/integration-runs/20261019-step-by-step/18-second-delivery-form.png>)

### 第19步：核对新账不自动抵用多收

![第19步：核对新账不自动抵用多收](<D:/agent_learning/Agricultural treade/docs/integration-runs/20261019-step-by-step/19-no-auto-credit.png>)

### 第20步：填写实际退款10元

![第20步：填写实际退款10元](<D:/agent_learning/Agricultural treade/docs/integration-runs/20261019-step-by-step/20-refund-form.png>)

### 第21步：核对退款后多收10元、未收50元

![第21步：核对退款后多收10元、未收50元](<D:/agent_learning/Agricultural treade/docs/integration-runs/20261019-step-by-step/21-refund-account.png>)

### 第22步：登记完好退货2公斤

![第22步：登记完好退货2公斤](<D:/agent_learning/Agricultural treade/docs/integration-runs/20261019-step-by-step/22-return-form.png>)

### 第23步：核对恢复余量72公斤及退货10元

![第23步：核对恢复余量72公斤及退货10元](<D:/agent_learning/Agricultural treade/docs/integration-runs/20261019-step-by-step/23-return-stock.png>)

### 第24步：追溯种植、农事、送货与退货链路（修复前）

![第24步：追溯种植、农事、送货与退货链路（修复前）](<D:/agent_learning/Agricultural treade/docs/integration-runs/20261019-step-by-step/24-trace.png>)

### 第25步：核对人工80元、灌溉30元及成本110元

![第25步：核对人工80元、灌溉30元及成本110元](<D:/agent_learning/Agricultural treade/docs/integration-runs/20261019-step-by-step/25-costs.png>)

### 第26步：核对中心显示多收待处理

![第26步：核对中心显示多收待处理](<D:/agent_learning/Agricultural treade/docs/integration-runs/20261019-step-by-step/26-issues.png>)

### 第27步：平面图关联产量和成本

![第27步：平面图关联产量和成本](<D:/agent_learning/Agricultural treade/docs/integration-runs/20261019-step-by-step/27-map.png>)

### 第28步：390像素手机宽度检查

![第28步：390像素手机宽度检查](<D:/agent_learning/Agricultural treade/docs/integration-runs/20261019-step-by-step/28-map-mobile.png>)

### 第29步：前后端拒绝安全间隔内采摘

![第29步：前后端拒绝安全间隔内采摘](<D:/agent_learning/Agricultural treade/docs/integration-runs/20261019-step-by-step/29-safety-rejected.png>)

### 第30步：断网仍可查询已下载成本

![第30步：断网仍可查询已下载成本](<D:/agent_learning/Agricultural treade/docs/integration-runs/20261019-step-by-step/30-offline-costs.png>)

### 第31步：断网禁止新增农事

![第31步：断网禁止新增农事](<D:/agent_learning/Agricultural treade/docs/integration-runs/20261019-step-by-step/31-offline-save-blocked.png>)

### 第32步：记录员可读工资但付款接口拒绝403

![第32步：记录员可读工资但付款接口拒绝403](<D:/agent_learning/Agricultural treade/docs/integration-runs/20261019-step-by-step/32-payroll-permission.png>)

### 第33步：实际下载与读取对账Excel

![第33步：实际下载与读取对账Excel](<D:/agent_learning/Agricultural treade/docs/integration-runs/20261019-step-by-step/33-export-account.png>)

### 第34步：修复后的原始追溯记录

![第34步：灌溉不再出现空药品字段](<D:/agent_learning/Agricultural treade/docs/integration-runs/20261019-step-by-step/34-trace-fixed.png>)

### 第35步：真实施药仍保留每种药的安全间隔

![第35步：真实多药间隔完整保留](<D:/agent_learning/Agricultural treade/docs/integration-runs/20261019-step-by-step/35-spray-details-preserved.png>)

### 第36步：服务重启后最终对账

![第36步：数据与账目保持一致](<D:/agent_learning/Agricultural treade/docs/integration-runs/20261019-step-by-step/36-final-account.png>)

## 数据与接口证据

[链路数据清单](integration-data.json) · [完整SQL快照](integration-data.sql) · [安全间隔API拒绝](29-safety-api.json) · [付款权限拒绝](32-payment-permission.json) · [实际Excel](33-customer-account.xlsx) · [Excel读取结果](33-export-verification.json) · [浏览器接口记录](requests.json) · [页面错误记录](page-errors.json)

通过 `scripts/Start-Scenario.ps1 -Manifest docs/integration-runs/20261019-step-by-step/environment.json` 可再次启动这份数据；停止服务不会删除数据。

## 未验证范围

安卓实机操作、目标设备HTTPS信任和实体打印均未执行；仅验证桌面Chrome和手机宽度模拟。

[最终完整回归报告](../../regression-runs/20261019-113545-c6389e/REPORT.md)。修复前／后组件测试日志：`34-details-before-fix.log`、`34-details-after-fix.log`。
