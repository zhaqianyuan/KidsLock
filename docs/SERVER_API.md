# NAS 服务端 API 开发文档

本文是 NAS 服务端（`server/server.py`）的开发和接口约定，面向修改服务端代码或接入 API 的开发者。
用户部署、页面入口和日常操作说明见 [`server/README.md`](../server/README.md)。

机器可读的 OpenAPI 契约见 [`server-api.yaml`](server-api.yaml)，CI 会校验其语法、版本和必需接口。

## 管理 API 与 TV API 的边界

- `/api/admin/bootstrap`、`/api/questions*`、`/api/subjects`、`/api/import`、`/api/export.*`、`/api/restore`、`/api/reset`、`/api/mastery*`、`/api/devices*` 属于 **admin API**：需要管理员登录；在线和内置题库使用同一套题库路径、参数、成功响应和错误结构。
- `/api/availability`、`/api/next`、`/api/submit`、`/api/device/heartbeat` 属于 **TV API**：只由在线服务端提供，不需要管理员登录，继续保持旧版兼容响应。
- 管理页负责题库和设备维护；TV API 负责电视端取题、心跳和回传，两者不要混用。

## 通用约定

- 请求 / 响应均为 UTF-8。
- Admin API 成功响应通常为 `{"ok": true, ...}`。
- 路径改名**不保留兼容别名**：旧路径（如 `/api/updates`、`/api/audit`、页面 `/admin`）直接返回 404，由 `tests/test_api_contract.py` 的 `test_route_renames_cutover` 断言。
- Admin API 错误统一为：

```json
{
  "ok": false,
  "code": "ERROR_CODE",
  "field": "field_name_or_empty",
  "error": "人类可读错误信息"
}
```

- TV API 保持旧版兼容响应，不强制使用上面的 admin 错误结构。
- `update=1`、`update=true`、`update=yes` 均表示「新增 + 更新导入」。
- 日期使用服务端本地时区。
- 管理接口需要管理员登录；默认密码期间只读，写操作返回 `403 PASSWORD_CHANGE_REQUIRED`。
- 电视端 API 不要求管理员登录，但只应在家庭可信局域网使用。

## API 总览

### 管理页面

| 接口 | 方法 | 用途 |
|---|---|---|
| `/login` | GET / POST | 管理员登录页与登录提交 |
| `/logout` | GET | 退出登录并清除会话 |
| `/password` | GET | 管理员密码修改页 |
| `/devices` | GET | 设备信息列表页 |
| `/online-qbank` | GET | 在线题库管理页 |
| `/audit` | GET | 操作审计日志页 |
| `/api/admin/password` | POST | 修改管理员密码（默认密码只读期间仍允许） |

### Admin API

| 接口 | 方法 | 用途 |
|---|---|---|
| `/api/admin/bootstrap` | GET | 管理页启动数据、版本和功能开关 |
| `/api/devices` | GET | 设备列表、在线状态和诊断信息 |
| `/api/devices/clear` | POST | 清理全部设备记录 |
| `/api/devices/delete` | POST | 删除单台设备 |
| `/api/devices/merge` | POST | 合并设备记录 |
| `/api/devices/port` | POST | 设置手动 Web 端口 |
| `/api/devices/refresh` | POST | 请求电视强制刷新 Web 状态 |
| `/api/devices/upgrade` | POST | 上传 APK 或使用已有 APK 创建远程升级任务 |
| `/api/device-updates` | GET | 服务端已存 APK 列表 |
| `/api/devices/{key}/adb-grant` | POST | 通过 ADB 开关设备权限 |
| `/api/devices/{key}/adb-upgrade` | POST | 通过 ADB 直接安装 APK |
| `/api/device-updates/adb/{sha256}/log` | GET | 下载 ADB 升级失败日志 |
| `/api/admin/audit` | GET | 查询审计事件 |
| `/api/questions` | GET | 读取完整题库 |
| `/api/questions/save` | POST | 新增或更新单道题 |
| `/api/questions/delete` | POST | 批量删除题目 |
| `/api/questions/review-done` | POST | 清除题目的「待复核」标记（D-42） |
| `/api/subjects` | GET | 学科列表及题目数量 |
| `/api/subjects` | POST | 学科新增 / 修改 / 删除 |
| `/api/import` | POST | 导入 JSON / XLSX |
| `/api/export.json` | GET | 导出完整 JSON |
| `/api/export.xlsx` | GET | 导出 Excel |
| `/api/restore` | POST | 恢复 `questions.json.bak` |
| `/api/reset` | POST | 在线端固定返回 501 |
| `/api/mastery` | GET | 掌握度与每日统计 |
| `/api/mastery/reset` | POST | 重置掌握度 |

### TV API

| 接口 | 方法 | 用途 |
|---|---|---|
| `/api/availability` | GET | 按年级 / 学科 / 版本统计可用题量 |
| `/api/next` | GET | 电视端取题 |
| `/api/submit` | POST | 回传答题结果与今日统计 |
| `/api/question-review` | POST | 孩子端标记题目待复核（D-42，无需管理员会话） |
| `/api/device/heartbeat` | POST | 电视端心跳、Web 状态和设备信息上报 |

---

## Admin API

### GET /online-qbank

返回管理后台 HTML，无参数。

功能包括：

- 题目列表、多关键字搜索、学科 / 年级 / 题型 / 单元 / 知识点筛选；
- 重复题筛选；
- 新增 / 编辑 / 删除题目；
- 学科管理；
- 掌握度查看与重置；
- JSON / Excel 导入导出；
- 每日统计查看；
- 标题显示发布版本。

### GET /api/admin/bootstrap

返回管理页启动数据和功能开关。

响应示例：

```json
{
  "ok": true,
  "mode": "online",
  "title": "在线题库 · 编辑器",
  "version": "v1.5.4",
  "headerIcon": "fa-pen-to-square",
  "headerIconColor": "#1d6f9c",
  "subtitle": "正在读取题库文件...",
  "subtitleIcon": "fa-database",
  "footerNote": "",
  "path": "questions.json",
  "bank": {
    "questions": [],
    "subjects": [],
    "meta": {}
  },
  "meta": {},
  "features": {
    "mastery": true,
    "excel": true,
    "restore": true,
    "reset": false,
    "appEligible": false,
    "backToWeb": false,
    "autoId": false,
    "importMenu": true
  }
}
```

`version` 来自 `VERSION` 文件；没有时为 `dev`。

`path` 只返回文件名（如 `questions.json`），不暴露服务器绝对路径。

### GET /api/devices

返回设备列表、在线状态和诊断信息。

```json
{
  "ok": true,
  "version": "v1.5.4",
  "devices": []
}
```

`version` 与 `/api/admin/bootstrap` 同源，设备页标题徽标使用。

响应还包含：

- `adb_available`：服务端是否安装 adb
- 设备级 `permissions`：无障碍、悬浮窗、通知使用权、通知栏
- `update_supported`：客户端是否支持远程升级
- `last_upgrade`：最近升级版本、时间、来源
- `foreground` / `playing` / `status`：当前前台、播放、状态

### POST /api/devices/upgrade

上传 APK 或使用服务端已有 APK，为指定设备创建远程升级任务。

```http
POST /api/devices/upgrade?key=<key>&name=<apk>&force=0
Content-Type: application/octet-stream
<APK 二进制>
```

使用已有 APK：

```http
POST /api/devices/upgrade?key=<key>&sha=<sha256>&force=0
```

- `force=1` 允许同版本重装
- 任务由设备下一次心跳领取
- 返回 `task`，包含 `task_id/sha256/size/status`

### POST /api/devices/{key}/web-sso

生成一次性免 PIN 登录地址。

```json
{"ok": true, "url": "http://192.168.21.103:8081/#sso=..."}
```

- 仅管理员会话可调用
- 地址 60 秒内有效
- 打开后电视端自动建立 Web 会话
- 失败时前端回退到 PIN 页面

失败码：

```text
WEB_SSO_UNAVAILABLE
```

### GET /api/device-updates

返回服务端已保存的 APK。实际下载地址 `/updates/<sha256>.apk` **不鉴权**，供电视端升级使用；不要上传含隐私或密钥的 APK。

```json
{
  "ok": true,
  "files": [
    {
      "sha256": "925c92e6...",
      "original_name": "kidslock-v2.3.3-release.apk",
      "size": 5517976,
      "uploaded_at": 1795999458017
    }
  ]
}
```

### POST /api/devices/{key}/adb-grant

通过 ADB 开关设备权限。

```json
{"permission": "accessibility", "action": "on"}
```

权限：

```text
accessibility
overlay
battery
notification_access
notifications
device_owner
profile_owner
```

设备所有者与配置文件所有者互斥；开启需要设备满足 dpm 条件。
关闭这两项不执行命令，返回：

```text
OWNER_RELEASE_IN_APP：需在 App 内释放管理员
```

同时设置两种所有者返回：

```text
OWNER_CONFLICT：设备所有者与配置文件所有者不能同时设置
```

成功：

```json
{"ok": true, "permission": "accessibility", "action": "on", "sdk": 28}
```

失败码：

```text
ADB_NOT_ENABLED
ADB_PORT_CLOSED
ADB_UNAUTHORIZED
ADB_UNSUPPORTED_SDK
ADB_BINARY_MISSING
ADB_TIMEOUT
ADB_RATE_LIMITED
ADB_FAILED
OWNER_RELEASE_IN_APP
OWNER_CONFLICT
```

- 每设备 10 秒限流
- 执行后回读系统状态，未生效返回 `ADB_FAILED`
- 操作写入 `/api/admin/audit` 的 `adb_grant`

### POST /api/devices/{key}/adb-upgrade

通过 ADB 直接安装 APK。

上传新 APK：

```http
POST /api/devices/<key>/adb-upgrade?name=<apk>
Content-Type: application/octet-stream
<APK 二进制>
```

使用已有 APK：

```http
POST /api/devices/<key>/adb-upgrade?sha=<sha256>
```

成功：

```json
{"ok": true, "method": "adb", "sha256": "...", "name": "...", "output": "Success"}
```

失败：

```json
{
  "ok": false,
  "code": "ADB_INSTALL_FAILED",
  "error": "...",
  "sha256": "...",
  "log_url": "/api/device-updates/adb/<sha256>/log"
}
```

- 失败保留 APK 与日志，最多 5 份
- 成功后服务端 APK 仍保留在 `/api/device-updates`
- 写入审计 `adb_upgrade`

### GET /api/device-updates/adb/{sha256}/log

下载 ADB 升级失败日志，返回 `text/plain`。

### GET /api/admin/audit

查询审计事件。

```http
GET /api/admin/audit?type=adb_grant&limit=200
```

- 事件：`login_success`、`login_failed`、`logout`、`admin_post`、`adb_grant`、`update_create`、`update_result`、`adb_upgrade`
- 日志按天存储在 `audit/audit-YYYYMMDD.jsonl`，保留 90 天

### GET /api/questions

返回完整题库。

```json
{
  "ok": true,
  "path": "questions.json",
  "data": {
    "questions": [],
    "subjects": [],
    "meta": {}
  }
}
```

`path` 同为文件名；`data` 为题库快照。

题目对象可能带「待复核」字段（D-42，只增不改）：

| 字段 | 类型 | 说明 |
|---|---|---|
| `review_pending` | bool | 待复核；缺省视为 false |
| `review_flag_at` | int | 最近一次被反馈的毫秒时间戳 |
| `review_flag_by` | string | 反馈来源（`child_id`） |
| `review_done_at` | int | 最近一次复核完成的毫秒时间戳 |

保存题目（`/api/questions/save`）时，请求体没带上述字段则保留原值；导入更新同 ID 时同样保留。

### POST /api/questions/save

保存单道题。请求体：

```json
{
  "question": {
    "id": "math_g5_q1",
    "subject": "数学",
    "grade": 5,
    "stem": "0.25 × 0.4 = ?",
    "options": ["0.1", "1"],
    "answer": "0.1",
    "type": "choice",
    "difficulty": 1
  },
  "old_id": ""
}
```

`old_id` 非空时表示编辑，允许修改 ID。

成功：

```json
{ "ok": true, "question": { "id": "math_g5_q1" } }
```

### POST /api/questions/delete

批量删除题目。请求体：

```json
{ "ids": ["math_g5_q1", "math_g5_q2"] }
```

成功：

```json
{ "ok": true, "deleted": 2 }
```

### POST /api/questions/review-done

家长复核完成：清除「待复核」标记（D-42）。请求体支持单条或批量：

```json
{ "id": "math_g5_q1" }
```

```json
{ "ids": ["math_g5_q1", "math_g5_q2"] }
```

成功：

```json
{ "ok": true, "updated": 1 }
```

- 只对 `review_pending=true` 的题计数；重复调用返回 `updated: 0`；
- 同时写入 `review_done_at`；`review_flag_*` 保留不动，便于追查。

### GET /api/subjects

返回学科列表及题目数量。

```json
{
  "ok": true,
  "subjects": [
    { "name": "数学", "prefix": "math", "count": 123 }
  ]
}
```

### POST /api/subjects

请求体：

```json
{ "action": "add", "subject": { "name": "数学", "prefix": "math" } }
```

支持：

- `add`：新增学科；
- `update`：修改学科，需 `old_name`；
- `delete`：删除学科，需 `name`。

成功：

```json
{ "ok": true, "result": { "name": "数学", "prefix": "math" } }
```

删除成功返回删除结果。学科被题目使用、名称或前缀冲突时会返回对应错误码。

### POST /api/import

导入 JSON 或 Excel。

```text
POST /api/import?type=json&update=0
POST /api/import?type=xlsx&update=1
```

请求体为文件原始字节。

成功：

```json
{
  "ok": true,
  "added": 10,
  "updated": 2,
  "skipped_dup": 1,
  "skipped_invalid": 0,
  "skipped_options_high": 0,
  "skipped_options_low": 0,
  "count": 11,
  "skipped_blank_rows": 0
}
```

`update=0` 时只新增；`update=1` 时按 ID 更新已有题目、新增未匹配题目。

### GET /api/export.json

导出完整题库 JSON，带下载文件名。

### GET /api/export.xlsx

导出 Excel。缺少 `openpyxl` 时返回 501 `FEATURE_UNAVAILABLE`。

### POST /api/restore

恢复 `questions.json.bak`。

- 备份不存在：404 `BACKUP_NOT_FOUND`
- 备份无效：500 `RESTORE_FAILED`

成功：

```json
{ "ok": true }
```

### POST /api/reset

在线端不支持恢复内置默认题库，固定返回：

```json
{
  "ok": false,
  "code": "FEATURE_UNAVAILABLE",
  "field": "",
  "error": "在线题库不支持恢复默认题库"
}
```

HTTP 501。

### GET /api/mastery

返回所有孩子的掌握度和每日统计。

### POST /api/mastery/reset

请求体：

```json
{ "child_id": "child1" }
```

或清空全部：

```json
{ "all": true }
```

成功：

```json
{ "ok": true, "removed": "child1", "count": 3 }
```

---

## TV API

TV API 只由在线服务端提供，内置题库不实现。

### GET /api/availability

按年级 / 学科 / 版本统计可用题量。保持旧版响应结构。

可选参数 `exclude_pending=1`：排除待复核题后统计；缺省保持旧行为（包含）。

### GET /api/next

电视端取题。保持旧版响应结构。

可选参数 `exclude_pending=1`：排除待复核题（D-42）。缺省或 `0` 时**保持旧行为（包含待复核题）**，旧客户端不受影响。

排除后若剩余题量不足一轮，服务端会回退为包含待复核题，并在响应里返回 `"pending_fallback": true`，客户端可据此提示家长。

### POST /api/question-review

孩子端反馈「这道题有问题」，把题目标记为待复核（D-42）。**不需要管理员会话**（与 `/api/submit`、`/api/device/heartbeat` 同级），由局域网内的设备直接调用。

请求体：

```json
{ "question_id": "chinese_g7_q12", "child_id": "test107", "pending": true }
```

成功：

```json
{ "ok": true, "pending": true }
```

- `pending=false` 表示撤销反馈（孩子再点一次）：只清 `review_pending`，**不写** `review_done_at`（撤销不等于复核完成）；`review_flag_*` 作为历史保留；
- 题目不存在返回 `404 + ID_NOT_FOUND`（统一错误结构）；
- 内置题库不走这个接口：App 直接改本地 `questions.json`。

### POST /api/submit

回传答题结果和今日统计。保持旧版响应结构。

`results` 必须是 JSON 数组，元素为对象且带非空 `knowledge`；其它元素会被忽略（不再返回 500）。`child_id` 为空时不写掌握度，只返回 `{"ok": true}`。

TV API 的提示和错误继续按旧版兼容方式返回，不使用 admin API 的统一错误码。

---

## 请求体与字段限制

请求体按接口限制，超限返回 `413 PAYLOAD_TOO_LARGE`：

| 接口 | 上限 |
|---|---|
| `/api/questions/save`、`/api/questions/delete`、`/api/questions/review-done`、`/api/question-review` | 256 KB |
| `/api/subjects`、`/api/mastery/reset` | 64 KB |
| `/api/import` | 32 MB |
| `/api/device/heartbeat`、`/api/devices/*` | 16 KB |
| 其它 | 256 KB |

字段级上限（超限返回 `400 FIELD_TOO_LONG`，`field` 指向具体字段）：

| 字段 | 上限 |
|---|---|

| `id` | 64 |
| `subject` / `edition` | 32 |
| `unit` / `knowledge` | 64 |
| `stem` | 2000 |
| 单个 `options` 项 | 200 |
| `options` 数量 | 12 |
| `explanation` | 4000 |

内置题库页（App）使用同一套数值，两侧提示文案共用 `shared/admin-messages.json`。

---

## 常见 Admin 错误码

| 错误码 | 含义 |
|---|---|
| `ID_INVALID` | 题目 ID 格式错误 |
| `ID_EXISTS` / `ID_CONFLICT` | ID 已存在或冲突 |
| `ID_NOT_FOUND` | 删除时题目不存在 |
| `QUESTION_REQUIRED` | 缺少题目数据 |
| `STEM_REQUIRED` | 题干为空 |
| `FIELD_TOO_LONG` | 字段超长（`field` 指向该字段） |
| `PAYLOAD_TOO_LARGE` | 请求体超过该接口上限 |
| `GRADE_INVALID` | 年级不合法 |
| `ANSWER_REQUIRED` / `ANSWER_NOT_IN_OPTIONS` | 答案为空或不在选项内 |
| `DUPLICATE_QUESTION` | 内容重复 |
| `SAVE_FAILED` | 保存失败 |
| `SUBJECT_NAME_REQUIRED` | 学科名称为空 |
| `SUBJECT_PREFIX_REQUIRED` / `SUBJECT_PREFIX_INVALID` | 学科缩写词缺失或格式错误 |
| `SUBJECT_EXISTS` / `SUBJECT_PREFIX_IN_USE` | 学科名或前缀冲突 |
| `SUBJECT_NOT_FOUND` | 学科不存在 |
| `SUBJECT_IN_USE` | 学科仍被题目使用 |
| `IMPORT_JSON_PARSE_FAILED` / `IMPORT_XLSX_PARSE_FAILED` | 导入文件解析失败 |
| `IMPORT_JSON_EMPTY` / `IMPORT_XLSX_EMPTY` | 导入文件没有有效题目 |
| `IMPORT_WRITE_FAILED` | 导入写入失败 |
| `BACKUP_NOT_FOUND` | 没有可恢复备份 |
| `RESTORE_FAILED` | 恢复备份失败 |
| `FEATURE_UNAVAILABLE` | 当前端不支持该功能 |
| `BAD_JSON` / `BAD_PARAMS` | 请求格式或参数错误 |
| `NOT_FOUND` | 接口不存在 |
| `API_ERROR` | 未分类兜底错误 |

字段级错误的 `field` 会指向具体字段，例如 `id`、`stem`、`answer`、`name`、`prefix`。

---

## 导入与查重规则

- 导入按题目 ID 区分「仅新增」和「新增 + 更新」；
- 仅新增：忽略文件 ID，重新生成 `<prefix>_g<grade>_q<n>`，内容重复跳过；
- 新增 + 更新：按 ID 匹配并覆盖，未匹配到的新题生成 ID；内容重复跳过；
- 导入和保存题目时，查重键为「年级 + 学科 + 题干 + 选项」；
- 列表「疑似重复」与重复筛选暂不按年级区分；
- 学科、题干会合并连续空白并去首尾空格；
- 选择题选项去空、去首尾空格、排序后比较；
- 判断题只比较年级 + 学科 + 题干；
- Excel 导入导出选项使用 `" | "`（空格 + 竖线 + 空格）分隔；Excel 题型导出为「选择题 / 判断题」，导入兼容旧值 `choice` / `bool`。

---
