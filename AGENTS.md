# KidsLock 开发约定

本文件是进入仓库后的第一份开发约束，只列入门规则；详细说明、表格和示例统一见 `dev-docs/DEVELOPMENT_RULES.md`。

## 入口规则

- **构建与测试**：先判断改动类型，按 `dev-docs/DEVELOPMENT_RULES.md` §1 决定是否构建 APK、是否跑后端测试；**APK 默认走 GitHub Actions**，只有 CI 不可用或用户明确要求时才手工构建，且先说明原因。
- **后端消息**：错误、日志、状态文案必须进 `shared/admin-messages.json` 或 `shared/devices-messages.json`，不硬编码；详见开发规则 §3.1。
- **前后端分离**：`server/server.py` 只做后端；页面资源放 `shared/`；App 独有 Web 管理页放 `app/src/main/assets/web-remote/`；详见开发规则 §2。
- **公共资源优先**：多个页面共用的样式/脚本写进 `common.css` / `common.js`，不要各页面复制；改动后同步抬高引用页面的 `?v=`；详见开发规则 §2。
- **临时文件**：不提交、不进发布目录，用完删除；优先使用工作区外 scratch；详见开发规则 §5。
- **兼容与发布**：保持 `/api/next`、`/api/submit` 等旧接口兼容；发版检查详见开发规则 §6–§7。
- **代码习惯**：不直接改 `main`，除非用户明确要求；大范围重构先给清单；详见开发规则 §8。
- **API 路径**：共享协议留 `/api/*`，App 专属进 `/api/app/*`，设备运维进 `/api/devices/*`，管理运维进 `/api/admin/*`；页面用 `/online-qbank`、`/builtin-qbank`；路径改名不留别名（旧路径 404）。详见开发规则 §2.6。
- **分层与文案**：后端只回数据/code，不拼 HTML；HTML 不写内联 script/style/事件；`strings.xml` 只放原生文案，App Web 文案在前端 `TEXT` 表（静态 HTML 可直接硬编码）；不再使用 `shared/ui-messages.json`；NAS 消息沿用 `shared/*-messages.json`，内置题库错误仍返回 `error` 文本（D-37）。详见开发规则 §2/§3，存量债务见 allowlist。
