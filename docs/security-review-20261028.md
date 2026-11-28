# 2026-10-28 安全测试记录

## 执行范围

本轮在隔离环境加入 `SecurityStorageTest.java` 与 `security-compatibility.spec.ts`。分别验证密码使用 BCrypt 摘要、会话令牌只存 SHA-256 摘要；未登录或伪造令牌访问受保护接口返回 401；记录员付款与发布规则返回 403；账号接口不返回密码和令牌摘要；带 SQL 注入形态的工人查询作为普通检索词处理。原有登出、停用即时失效、导入校验、服务端权限和幂等用例仍纳入完整回归。实际通过数量以对应 `REPORT.md` 为准。

## 依赖审计

- 2026-10-28 通过官方 npm registry 的首次在线审计，在升级前报告生产依赖 1 项中危、完整依赖树 11 项（其中高危 1、严重 2）。原始结果位于 `docs/regression-runs/20261028-152450-6255e2/npm-audit-production.json` 与同目录 `npm-audit-all.json`。
- 生产告警涉及 Apache ECharts 6.1.0 之前的 `Lines` 系列提示框 XSS，公告为 [GHSA-fgmj-fm8m-jvvx](https://github.com/advisories/GHSA-fgmj-fm8m-jvvx)。当前项目使用柱状图、饼图和折线图，没有使用 `Lines` 系列；仍将 ECharts 升至 6.1.0，减少后续误用风险。
- 同步升级 Vitest 至 5.0.5、Vite 至 6.4.0、happy-dom 至 21.0.4；升级后前端 38 项单元测试和生产构建专项通过。`npm audit --offline` 返回 0 项，但该模式不代表实时公告核对；升级后的在线审计请求因 TLS 连接断开失败，故**实时依赖审计仍未验证**。
- 最终统一回归 `20261028-155417-51a338` 的前端 39 项、后端 H2/MySQL 各 101 项、浏览器 57 项和严格场景 4 项全部通过；该批次的 `npm-audit-all.json` 保留在线审计 TLS 错误原文，因此没有把离线缓存审计的 0 项写成实时结论。

## 边界

上述接口与依赖测试不等于完整渗透测试，未对公网部署、第三方身份提供方或移动系统证书进行验收。演示账号和本机无密码 MySQL 仅按项目 README 的回环地址演示范围使用，不应作为公网部署配置。
