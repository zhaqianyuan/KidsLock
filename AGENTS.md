# KidsLock 开发约定

本文件是进入仓库后的第一份开发约束。先读本文件，再按 `docs/DEVELOPMENT_RULES.md` 执行。

## 构建规则

- 只修改 `server/`、`docs/`、`tests/`、`scripts/`：不构建 APK。
- 只修改 App 相关代码（`app/`、Gradle、Manifest、布局、Java）：构建 APK。
- 修改 `shared/`：先判断是否会被 App 内置题库打包进 APK；会影响时构建 APK，否则跑后端检查。
- 手工构建前，先在回复中说明为什么需要构建。

## 后端消息

- 后端错误、日志、状态文案不得继续硬编码在 Python/Java 业务代码里。
- 题库后台：`shared/admin-messages.json`。
- 设备后台：`shared/devices-messages.json`。
- JSON 顶层分类小写：`errors` / `logs` / `status`。
- 消息 key 全大写。
- Python：
  - `admin_msg("errors", "BAD_JSON", detail=...)`
  - `devices_msg("status", "ONLINE")`
- Java：
  - `AdminMessages.get("errors", "BAD_JSON", "detail", value)`

## 前端与后端分离

- `server/server.py` 只负责路由、API、持久化、探测等后端逻辑。
- HTML、CSS、JS 放在仓库根 `shared/`。
- 设备页与题库页按需加载资源，不加载无关资源。
- 共享资源使用 `common.css` / `common.js`；各页面专用资源分别命名。
- App 独有页面（Web 远程管理）资源放 `app/src/main/assets/web-remote/`，不进入 server 包；`shared/` 只放 App 与 server 共用的页面。

## 临时文件

- 临时脚本、JSON、下载文件不提交，不进入发布目录。
- 临时操作优先使用工作区外的 scratch 目录。
- 生成 `patch_*.py` 等脚本后，用完删除。

## 兼容与发布

- 保持旧 App 的 `/api/next`、`/api/submit` 等接口兼容。
- 新接口默认可选，旧后台 404/超时不得影响主流程。
- 发版前检查 APK、server 单文件包、server zip 包和 Release 说明。
- 不修改 `main`，除非用户明确要求。

## 文档

详细规则见 `docs/DEVELOPMENT_RULES.md`。


## 前端文案

- 前端不再使用 `shared/ui-messages.json`。
- 题库前端静态文案直接保留在 JS/HTML。
- 不为前端静态文案新增 JSON 文案层。
- App 原生文案统一使用 `strings.xml`，不在 Java 中硬编码。
