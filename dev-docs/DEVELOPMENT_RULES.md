# 开发规则

本文件是详细规则的唯一来源；`AGENTS.md` 只做入口摘要。

NAS 服务端 API 边界、通用约定、接口和错误码见 [`docs/SERVER_API.md`](../docs/SERVER_API.md)。

## 0. 文档边界

- `docs/` 放面向使用者的文档、接口说明和 OpenAPI 契约。
- `dev-docs/` 只放内部开发规则与其守卫基线（`DEVELOPMENT_RULES.md`、`frontend-layering-allowlist.json`、`copy-layering-baseline.json`）。
- README 只描述当前功能、安装和使用方式；不展示内部修复计划，也不链接任何修复计划文档。
- 修复计划属于**本地文档**，只放在工作区 `local-docs/`，不进入仓库。
- OpenAPI 契约固定放在 `docs/server-api.yaml`，不移动到 `tests/`。
- `tests/` 只放测试、校验脚本和测试夹具，不放对外接口契约。
- 移动开发文档时，必须同步更新 `AGENTS.md`、README、CI 路径和所有相对链接。
- `build.yml` 的 `paths-ignore` 必须覆盖 `dev-docs/**`，避免只改内部文档时触发 APK 构建。

## 1. 变更影响与构建

| 修改内容 | APK | 后端测试 |
|---|---|---|
| `server/server.py` | 否 | 是 |
| `server/README.md` | 否 | 否 |
| `docs/**` | 否 | 否 |
| `dev-docs/**` | 否 | 否 |
| `tests/**` | 否 | 是 |
| `scripts/**` | 否 | 是 |
| `app/**` | 是 | 视情况 |
| `AndroidManifest.xml` | 是 | 否 |
| `gradle/**`、`build.gradle` | 是 | 否 |
| `shared/**` | 先判断 | 是 |

`shared/**` 会被 App 内置题库打包，因此修改 shared 时需要判断是否影响 APK；无论是否构建 APK，都必须跑后端测试。

只做后端或文档修改时，不生成 APK 测试包。

APK 默认通过 GitHub Actions 构建；只有 CI 不可用或用户明确要求时才手工构建，且先说明原因。测试包版本以最近一次 Release 的 tag 为准，只有用户明确要求时才出指定版本。

## 2. 分层：代码、资源与页面

适用于 `server.py`、`shared/`、`app/src/main/assets/web-remote/`、`WebRemoteServer.java`（D-35/D-36）。

### 2.1 目录与职责

```text
server/server.py     只负责后端
shared/              HTML/CSS/JS 公共资源
```

- 设备页资源：`devices-page.html`、`devices.css`、`devices-common.js`；
- 题库页资源：`admin-page.html`、`admin.css`、`admin-common.js`；
- 公共资源：`common.css`、`common.js`；
- App 独有页面（Web 远程管理）：`app/src/main/assets/web-remote/`，不进入 server 包；
- 页面按需加载，不加载无关资源。

### 2.2 后端不输出页面

- 后端只返回数据、`code` 与参数，不拼页面 HTML/JS；
- `WebRemoteServer` 不得出现 `<div>`/`<table>`/`<html>` 等页面标签，错误页也一样；
- `server.py` 不得拼接页面片段，页面结构只在 `shared/*.html` 模板里；
- 模板 token 只用于数据替换，不用于输出整段 HTML。

### 2.3 HTML / JS / CSS 分离

- HTML 不写内联 `<script>`（`type="application/json"` 数据块除外）和 `style=`；
- HTML 不写 `onclick`/`oninput`/`onchange`，统一 `data-action` 或 JS 绑定；
- 动态显隐优先切换 class，不直接写 `element.style.*`；数值型样式（如进度条宽度）可用动态 `style.width`；
- 页面/组件资源改动后同步抬高 `?v=`（见 2.5）。

### 2.4 公共资源优先

新增或修改样式、脚本时，先判断是否会出现在多个页面：

1. **多个页面共用**（例如版本号徽标、按钮、toast、状态胶囊）→ 写进 `common.css` / `common.js`，不要在各页面的 `admin.css`、`devices.css` 里各复制一份；
2. **单页专用** → 才放该页的 `admin.css`、`devices.css`；
3. 已经重复的样式，修改时顺手合并到公共文件并删除各页面副本，不保留两份定义。

判断依据：同一个类名或同一段样式规则出现在 2 个及以上页面，就属于公共资源。

共用样式不带页面前缀（如 `.admin-version`）；单页专用样式可带前缀（如 `.devices-page .status`）。

### 2.5 资源缓存版本

`shared/*.html` 里引用 CSS/JS 时带 `?v=N`，浏览器据此判断是否重新下载。改动了被引用的文件，必须同步抬高版本号，否则用户浏览器继续用旧文件：

- **修改或搬走某个文件里的规则**（如把样式从 `admin.css` 搬到 `common.css`）→ 这两个文件在所有引用它们的 HTML 里，对应 `?v=N` 都要加 1；
- 只被一个页面引用的文件，改哪个就升哪个页面的版本号；
- `common.css` 被登录页、密码页、设备页、题库页同时引用，修改后这 4 个页面的 `?v=` 都要加 1；`common.js` 只被设备页、题库页引用，改它则升这 2 个页面。不要只改本次动到的页面。

### 2.6 API 路径命名空间

新增接口先按归属放命名空间，不再往 `/api/` 根堆 App/运维接口：

| 前缀 | 归属 | 示例 |
|---|---|---|
| `/api/*`（其余） | 在线与内置题库共用协议 | `/api/questions`、`/api/next`、`/api/submit`、`/api/device/heartbeat`、`/api/admin/bootstrap` |
| `/api/app/*` | App 内置 Web 服务专属 | `/api/app/web-sso`、`/api/app/refresh`、`/api/app/adb`、`/api/app/settings/apps`、`/api/app/update/install` |
| `/api/devices/*` | 设备运维 | `/api/devices`、`/api/devices/rename`、`/api/devices/<key>/adb-grant` |
| `/api/device-updates` | 服务端 APK 列表与 ADB 升级日志 | `/api/device-updates`、`/api/device-updates/adb/{sha256}/log` |
| `/api/admin/*` | 管理运维 | `/api/admin/bootstrap`、`/api/admin/password`、`/api/admin/audit` |

页面路径：`/online-qbank`（在线题库）、`/builtin-qbank`（内置题库）、`/devices`、`/audit`、`/login`、`/password`；不再使用 `/admin`、`/builtin-admin`。

规则：

- App 专属接口不得放在 `/api/*` 根，NAS 专属接口不得放在 `/api/app/*`；
- `/api/devices/` 下的 `upgrade`、`port`、`clear`、`refresh`、`delete`、`merge`、`rename` 是保留字，设备 key 不得与它们重名；
- 路径改名**不保留别名、不做 302**：旧路径直接 404，由测试断言（`tests/test_api_contract.py` 的 `test_route_renames_cutover`、`tests/test_p2_guards.py` 的 `test_api_paths_are_app_namespaced`）；
- NAS 接口写进 `docs/SERVER_API.md` 与 `docs/server-api.yaml`；App 专属接口文档只放本地 `local-docs/APP_WEB_API.md`；
- 跨端调用（如 NAS 请求设备 `POST /api/app/refresh`）要求两端同版本，旧版本会 404。

## 3. 文案与消息

文案分两类：后端消息（错误/日志/状态）与前端文案（原生 `strings.xml`、Web 静态 HTML 与 `TEXT` 表）。

### 3.1 后端消息（errors / logs / status）

```text
errors：错误、校验失败、接口异常
logs：启动、依赖、探测日志
status：在线、离线、Web 状态
```

题库后台使用 `shared/admin-messages.json`；设备后台使用 `shared/devices-messages.json`。

规则：

- 顶层分类小写；
- 消息 key 全大写；
- 不把后端文案硬编码进 Python/Java 业务代码；
- Python 使用 `admin_msg(section, key)` 或 `devices_msg(section, key)`；
- Java 内置题库使用 `AdminMessages.get(section, key, ...)`；
- NAS 消息不要求 code 化；内置题库错误**继续返回 `error` 文本**（与在线题库一致，见 D-37），`code` 同时返回供程序判断。

### 3.2 前端文案

- `strings.xml` 只放 Android 原生界面文案；
- App Web 页面文案归前端资源：静态 HTML 直接硬编码，JS 动态文案进页面 `TEXT` 表（每个页面/组件一个表，如 `SETTINGS_TEXT`、`TEXT`）；
- 占位符统一用 `fill(TEXT.x, [...])`；新增 API code 时同步补对应 `TEXT` 映射；
- 不再使用 `shared/ui-messages.json`；Web 不新增 `web_*`，也不新增「Java 读 `strings.xml` → token 注入」的 token 文案；
- 学科名、题型别名、答案值、字段名等协议数据不是 UI 文案，允许留在 Java，但需注释说明。

### 3.3 迁移与历史硬编码

1. 新增后端错误、状态、日志必须进入 JSON（3.1）；新增前端文案按 3.2 归属；
2. 旧代码逐步迁移；
3. 检查工具先报告、后阻断；
4. 只检查新增或修改行，或使用基线白名单（见 §4）。

## 4. 守卫与执行

- 存量债务登记在 `dev-docs/frontend-layering-allowlist.json`，只减不增；不允许口头豁免；确需新增例外时写明原因和清理计划。
- CI 运行 `scripts/check_frontend_layering.py --strict`：只要「当前值 > allowlist」就失败，债务只能降。
- CI 同时运行 `scripts/check_copy_layering.py --strict`（D-34）：`WebRemoteServer` 不得新增中文字面量，页面不得新增 `web_*` 文案。
- 清理完成后必须运行对应脚本的 `--update` 同步基线，否则上限仍是旧数字，别人加回旧数量也拦不住。
- 改前端/文案前先跑一次，确认没有新增违规；清理批次按 allowlist 逐项销账。

## 5. 临时文件

- 临时脚本、调试 JSON、截图、日志不提交；
- 操作完成后删除；
- 不在仓库根目录堆积临时目录；
- 不把临时文件打进发布包。

## 6. 兼容性

- 保持旧 App 的 `/api/next`、`/api/submit` 等接口；
- 新接口可选，旧后台 404/超时不能影响主流程；
- 心跳、探测、设备状态失败不能影响取题、锁屏、答题；
- 修改旧接口前先确认兼容影响。

### 6.1 提前拒绝请求体时必须先读掉 body（踩过的坑）

2026-11-27 实测发现：请求体超限时若**直接返回 413 并关闭连接**，客户端的数据还在发送中，内核会回 TCP RST，客户端收到 `ConnectionResetError` / `IncompleteRead`，**看不到 413 响应**。

规则：

- 任何“提前拒绝请求体”的分支（413 超限、400 长度非法等），在写响应前**先有上限地读掉 body**（例如 `min(Content-Length, 上限 + 1MB)`），再返回错误；
- App 侧（`WebRemoteServer.drainQuietly`）与服务端（`H._drain_body`）都必须这样做，新增接口时别漏；
- 只在上限内读，避免被超大请求拖死；超出上限的部分直接放弃连接是可接受的。

## 7. 发布检查

- 是否需要 APK；
- server 单文件和 server zip 是否都更新；
- Release 说明是否更新；
- API 合同测试是否通过；
- 旧 App 是否能继续取题；
- 临时文件是否已清理。

## 8. 代码修改习惯

- 修改前先确认影响范围；
- 不直接改 `main`，除非用户明确要求；
- 大范围重构先给清单并确认；
- 不删除用户数据；
- 不覆盖未确认的配置；
- 修改后说明构建、安装、测试状态。
