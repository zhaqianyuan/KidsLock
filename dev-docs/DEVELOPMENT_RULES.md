# 开发规则

本文件是详细规则的唯一来源；`AGENTS.md` 只做入口摘要。

NAS 服务端 API 边界、通用约定、接口和错误码见 [`docs/SERVER_API.md`](../docs/SERVER_API.md)。

## 0. 文档边界

- `docs/` 放面向使用者的文档、接口说明和 OpenAPI 契约。
- `dev-docs/` 放内部开发规则、修复计划、远程授权记录等开发文档。
- README 只描述当前功能、安装和使用方式；不展示内部修复计划，不链接 `FIX_PLAN.md`。
- `FIX_PLAN.md` 属于内部开发文档，只放在 `dev-docs/`。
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

## 2. 后端消息

后端消息分为三类：

```text
errors：错误、校验失败、接口异常
logs：启动、依赖、探测日志
status：在线、离线、Web 状态
```

题库后台使用：

```text
shared/admin-messages.json
```

设备后台使用：

```text
shared/devices-messages.json
```

规则：

- 顶层分类小写；
- 消息 key 全大写；
- 不把后端文案硬编码进 Python/Java 业务代码；
- Python 使用 `admin_msg(section, key)` 或 `devices_msg(section, key)`；
- Java 内置题库使用 `AdminMessages.get(section, key, ...)`。

## 3. 历史硬编码

题库前端静态文案可以继续放在 HTML/JS；App 原生文案已统一到 `strings.xml`，新增文案必须进资源，不再写进 Java（见文末「前端文案」）。

后端错误、日志、状态文案必须进入 JSON；旧代码如有残留，按以下策略迁移：

1. 新增后端错误、状态、日志必须进入 JSON；
2. 旧代码逐步迁移；
3. 检查工具先报告、后阻断；
4. 只检查新增或修改行，或使用基线白名单。

## 4. 前后端分离

```text
server/server.py     只负责后端
shared/              HTML/CSS/JS 公共资源
```

- 设备页资源：`devices-page.html`、`devices.css`、`devices-common.js`；
- 题库页资源：`admin-page.html`、`admin.css`、`admin-common.js`；
- 公共资源：`common.css`、`common.js`；
- App 独有页面（Web 远程管理）：`app/src/main/assets/web-remote/`，不进入 server 包；
- 页面按需加载，不加载无关资源；
- 不在 server.py 中拼接页面 HTML。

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


## 前端文案

- 前端不再使用 `shared/ui-messages.json`。
- 题库前端静态文案直接保留在 JS/HTML。
- 不为前端静态文案新增 JSON 文案层。
- App 原生文案统一使用 `strings.xml`，不在 Java 中硬编码。
