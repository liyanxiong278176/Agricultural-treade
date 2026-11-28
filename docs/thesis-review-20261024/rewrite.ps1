$ErrorActionPreference='Stop'
$target='D:/Users/A2781/Desktop/李焱雄-拟题审批表.doc'
$qa='D:/agent_learning/Agricultural treade/docs/thesis-review-20261024'
$paragraphs=@(
'本课题拟设计并实现一个基于Spring Boot与Vue的农场采摘产量核算管理系统，面向单基地中小型果蔬农场的采摘登记、计件计重工资核算和日常账目核对等场景。针对采摘人员集中、产品与地块交叉、田间网络不稳定，以及纸质记录和分散电子表格难以统一管理的问题，围绕“采摘登记—规则计价—工资核对”的业务过程，构建以采摘数量记录、多种计薪方式和弱网数据补传为主要内容的管理系统。通过关联实际采摘日期、产品计价规则、记录更正与付款信息，为农场管理者和记录员提供可查询、可解释的业务账本，支持采摘数量、工资金额及历史凭据之间的核对。',
'系统划分为老板端与记录员端，工人作为业务档案管理，不要求每名工人注册账号。老板端主要包括账号与基础资料管理、产品计费规则维护、工资查询与付款登记、统计报表和操作日志等功能；记录员端主要包括采摘录入、往日补录、数量更正、离线保存与同步、每日核对和工资依据查看等功能，并在服务端按角色控制操作权限。课题特色主要体现在三个方面：一是将工人、实际日期、上午或下午时段和产品关联起来，统一记录采摘数量，支持单位换算与扣皮计算，数量调整保留原因及前后值；二是按产品保存计费规则版本，支持计件、计重和分段核算，根据实际采摘日期选择适用规则，展示各阶段数量、单价与金额，更正后更新当前工资，同时保留历史付款和账目快照；三是结合田间弱网场景，在本机保存采摘数据，恢复连接后补传，区分网络重传、重复登记与多人修改冲突，保留冲突内容供核对处理。种植批次、生产履历、送货退货及地块展示等关联功能围绕采摘来源和去向组织，不改变实际采摘量与工资核算的对应关系。',
'技术路线采用前后端分离与模块化单体结构，后端以Spring Boot组织业务接口，结合JdbcTemplate与MySQL完成数据访问和持久化，负责身份校验、角色权限、工资计算、事务处理及操作留痕；前端采用Vue构建电脑和手机浏览器下的交互界面，使用IndexedDB与页面缓存支持已准备资料范围内的采摘离线操作。通过业务唯一约束、固定操作标识、服务端回执与版本校验，处理重复提交和并发修改，明确本机保存与正式入账的区别。课题以采摘核算为主线控制功能范围，难点主要在于不同计薪规则下的结果一致性、弱网补传中的数据恢复，以及数量更正后当前工资与历史凭据的衔接。通过核算样例对照、角色权限测试、断网恢复和并发冲突测试评价系统设计，形成需求分析、系统设计、功能实现与测试相互对应的软件工程实践。'
)
$body=$paragraphs -join "`r"
$count=[regex]::Matches($body,'[\u4e00-\u9fff]').Count
if($count -lt 700){throw "课题介绍汉字不足700：$count"}
$body | Set-Content -Encoding utf8 "$qa/revised-introduction.txt"
$w=New-Object -ComObject Word.Application
$w.Visible=$false
$w.DisplayAlerts=0
try {
    $d=$w.Documents.Open($target,$false,$false)
    if($d.ReadOnly){throw '目标文件被占用，未执行写入'}
    $r=$d.Tables.Item(1).Cell(5,2).Range.Duplicate
    $r.End=$r.End-2
    $old=$r.Text
    if(!$old.StartsWith('本课题拟面向中小型果蔬农场') -and !$old.StartsWith('本课题拟设计并实现一个基于Spring Boot')){throw '目标内容与预期不符，停止替换'}
    $before=$d.Content.Text
    $r.Text=$body
    $d.Sections.Item($d.Sections.Count).PageSetup.SectionStart=0
    $after=$d.Content.Text
    $expected=$before.Replace($old,$body)
    if($after -cne $expected){throw '检测到课题介绍以外的正文变化'}
    $d.Save()
    $record=[ordered]@{Target=$target;ChineseCharacters=$count;ParagraphCount=$paragraphs.Count;OnlyIntroductionChanged=$true;ExpectedText=$expected;Reference='D:/Users/A2781/Documents/xwechat_files/wxid_5omuxyyifiw252_b539/msg/file/2026-10/杜易君-拟题审批表+任务书.doc'}
    $record | ConvertTo-Json -Depth 4 | Set-Content -Encoding utf8 "$qa/edit-record.json"
    $d.SaveAs([ref]"$qa/after-final.docx",[ref]12)
    $d.PrintRevisions=$false
    $d.SaveAs([ref]"$qa/after-final.pdf",[ref]17)
    Write-Output "已写回原DOC，课题介绍$count 个汉字，共3段。"
} finally {
    try{$d.Close(0)}catch{}
    try{$w.Quit()}catch{}
}
