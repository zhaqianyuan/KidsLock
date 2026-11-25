# 儿童锁屏 NAS 服务端

儿童锁屏 App 的 NAS 服务端：单文件 Python 服务，默认端口 `8000`。

它不是单纯的在线题库接口，还负责：

- 电视端出题、答题结果回传、设备心跳和在线状态；
- 设备信息列表、强制刷新、合并、清理和手动端口；
- 管理员登录、密码修改、默认密码只读和会话管理；
- 在线题库、学科、掌握度、每日统计和 JSON / Excel 导入导出。

Excel 导入导出需要 `openpyxl`，未安装也不影响出题和答题。

## 服务端界面

| 页面 | 路径 | 作用 |
|---|---|---|
| 登录页 | `/login` | 管理员密码登录；仅密码，无用户名。 |
| 密码修改页 | `/password` | 修改管理员密码；默认密码期间管理端为全局只读。 |
| 设备信息列表页 | `/devices` | 查看心跳、在线状态、Web 端口、权限和版本；支持强制刷新、合并、清理、修改端口。 |
| 在线题库页 | `/admin` | 题库增删改查、学科、掌握度、统计、JSON/Excel 导入导出。 |

登录页和密码修改页使用 `shared/login.html`、`shared/password.html`、`shared/auth.css`、`shared/auth-modal.js`；
设备页使用 `shared/devices-page.html` 和相关静态资源。

## 运行

需要 Python 3.8+。

```bash
python3 server.py          # 默认 8000 端口
python3 server.py 8080     # 指定端口
```

发布包会在 `server.py` 同目录附带 `VERSION` 文件，用于页面标题显示发布版本；开发环境缺少该文件时显示 `dev`。

启动后：

- 电视端「在线题库」填 `http://<NAS_IP>:8000`，孩子 ID 填任意字符串（后台会自动创建）；
- 浏览器打开 `http://<NAS_IP>:8000/devices` 查看设备，`/admin` 管理题库；
- 管理后台需要密码登录，只应在家庭可信局域网使用，不要映射到公网。

首次启动默认密码为 `admin`，此时管理页为全局只读；登录后到「修改密码」页改密即可恢复写操作。

## 管理认证

- 仅密码登录，无用户名；
- 默认密码 `admin`，使用 PBKDF2 哈希保存；
- 默认密码期间只读：除修改密码、导出题库和电视端接口外，其他写操作返回 `403 PASSWORD_CHANGE_REQUIRED`；
- 设备心跳、取题、答题上报接口不需要登录；
- 忘记密码：在 `server.py` 同目录放置 `RESET_ADMIN_PASSWORD` 文件后重启，密码恢复为 `admin`；
- 凭据文件缺失且没有重置标记时，服务端拒绝启动。

安装 Excel 支持：

```bash
pip install openpyxl
```

## 数据文件

- `questions.json`：固定使用 `server/questions.json`；启动时如果不存在，会自动生成一个空题库文件（`questions: []`、`subjects: []`、`meta: {}`），不再回退到 App 内置题库。
- `questions.json.bak`：恢复接口使用的最近一次备份。
- `devices.json`：设备心跳、在线状态、Web 端口、权限/版本和最近探测结果，运行时自动生成，已加入 `.gitignore`。
- `mastery.json`：运行时自动生成，保存每个孩子的知识点掌握度和每日答题统计，已加入 `.gitignore`。
- `admin_auth.json`：管理员密码哈希、盐和默认密码标记，已加入 `.gitignore`。
- `admin_state.json`：初始化标记，用于区分首次启动和凭据文件丢失，已加入 `.gitignore`。
- `RESET_ADMIN_PASSWORD`：显式重置标记，重启后恢复默认密码；已加入 `.gitignore`。
- `VERSION`：发布包自动生成，内容为发布 tag，例如 `v1.5.4`；普通部署由 `server.py` 同目录读取，单文件服务端在构建时内嵌。
- `shared/`：管理页共享资源，包括：
  - 题库页：`admin-page.html`、`admin.css`、`admin-common.js`、`admin-core.js`、`admin-api.js`、`admin-page.js`、`admin-boot.js`、`admin-shell.js`、`admin-question-form.js`、`admin-subject-panel.js`、`admin-import-panel.js`、`admin-mastery.js`；
  - 设备页：`devices-page.html`、`devices.css`、`devices-common.js`；
  - 认证页：`login.html`、`password.html`、`auth.css`、`auth-modal.js`；
  - 文案：`admin-messages.json`、`devices-messages.json`。
- `admin-messages.json`：管理后台错误码和业务提示文案。

保存采用「临时文件 + `os.replace`」原子替换，避免写入过程中损坏题库。

## 数据模型

题库文件：

```json
{
  "questions": [
    {
      "id": "math_g5_q1",
      "subject": "数学",
      "grade": 5,
      "edition": "人教版",
      "unit": "小数乘法",
      "knowledge": "小数乘小数",
      "type": "choice",
      "difficulty": 1,
      "stem": "0.25 × 0.4 = ?",
      "options": ["0.1", "1", "0.01", "0.25"],
      "answer": "0.1",
      "explanation": "先按整数乘法计算，再点小数点。"
    }
  ],
  "subjects": [
    { "name": "数学", "prefix": "math" }
  ],
  "meta": {}
}
```

字段说明：

| 字段 | 类型 | 说明 |
|---|---|---|
| `id` | string | 题目唯一 ID，建议 `<prefix>_g<grade>_q<n>` |
| `subject` | string | 学科名称 |
| `grade` | int | 1–9，对应小学 1–6 年级、初一–初三 |
| `edition` | string | 教材版本，如「人教版」 |
| `unit` | string | 单元 |
| `knowledge` | string | 知识点，用于掌握度 |
| `type` | string | `choice`（选择题）或 `bool`（判断题） |
| `difficulty` | int | 1–5 |
| `stem` | string | 题干 |
| `options` | array | 选择题选项；判断题固定为「正确 / 错误」 |
| `answer` | string | 选择题必须是选项之一；判断题必须是「正确」或「错误」 |
| `explanation` | string | 解析 |

`subjects[].prefix` 用于生成题目 ID，格式约束：

```text
[a-z][a-z0-9_]*
```

默认学科缩写词：

| 学科 | 缩写 |
|---|---|
| 语文 | `chinese` |
| 数学 | `math` |
| 英语 | `english` |
| 荷兰语 | `dutch` |
| 物理 | `physics` |
| 化学 | `chemistry` |
| 生物 | `biology` |
| 历史 | `history` |
| 地理 | `geography` |
| 道德与法治 | `moral` |
| 科学 | `science` |
| 政治 | `politics` |

未知学科会按「学科名转小写、移除非 `a-z0-9` 字符」生成；为空时为 `subj`，首字符不是字母时补 `subj`。缩写词冲突时追加 `2`、`3`……

## 管理 API 与 TV API 的边界

- `/api/admin/bootstrap`、`/api/questions*`、`/api/subjects`、`/api/import`、`/api/export.*`、`/api/restore`、`/api/reset`、`/api/mastery*`、`/api/devices*` 属于 **admin API**：需要管理员登录；在线和内置题库使用同一套题库路径、参数、成功响应和错误结构。
- `/api/availability`、`/api/next`、`/api/submit`、`/api/device/heartbeat` 属于 **TV API**：只由在线服务端提供，不需要管理员登录，继续保持旧版兼容响应。
- 管理页负责题库和设备维护；TV API 负责电视端取题、心跳和回传，两者不要混用。

## 通用约定

- 请求 / 响应均为 UTF-8。
- Admin API 成功响应通常为 `{"ok": true, ...}`。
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
| `/admin` | GET | 在线题库管理页 |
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
| `/api/questions` | GET | 读取完整题库 |
| `/api/questions/save` | POST | 新增或更新单道题 |
| `/api/questions/delete` | POST | 批量删除题目 |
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
| `/api/device/heartbeat` | POST | 电视端心跳、Web 状态和设备信息上报 |

---

## Admin API

### GET /admin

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
  "path": "/path/to/questions.json",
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

### GET /api/questions

返回完整题库。

```json
{
  "ok": true,
  "path": "/path/to/questions.json",
  "data": {
    "questions": [],
    "subjects": [],
    "meta": {}
  }
}
```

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

### GET /api/next

电视端取题。保持旧版响应结构。

### POST /api/submit

回传答题结果和今日统计。保持旧版响应结构。

TV API 的提示和错误继续按旧版兼容方式返回，不使用 admin API 的统一错误码。

---

## 常见 Admin 错误码

| 错误码 | 含义 |
|---|---|
| `ID_INVALID` | 题目 ID 格式错误 |
| `ID_EXISTS` / `ID_CONFLICT` | ID 已存在或冲突 |
| `ID_NOT_FOUND` | 删除时题目不存在 |
| `QUESTION_REQUIRED` | 缺少题目数据 |
| `STEM_REQUIRED` | 题干为空 |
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

## 发布版本

发布 tag 构建时，工作流会：

1. 把 tag 写入 `dist/server/VERSION`；
2. 普通服务端 ZIP 包含 `VERSION`；
3. 单文件服务端 ZIP 在构建时把版本写入 `server.py`。

因此：

```text
普通部署：server.py 同目录读取 VERSION
单文件部署：server.py 已内嵌 VERSION
开发环境：没有 VERSION 时显示 dev
```

管理页标题和 `/api/admin/bootstrap` 的 `version` 均来自同一值。

---

## 安全提示

- 管理接口和 Web 管理页没有鉴权，只适合家庭可信局域网；
- 不要把管理端口直接暴露到公网；
- 建议只允许局域网设备访问 NAS 管理端口；
- 恢复备份、删除题库、重置掌握度等操作不可撤销，操作前请自行备份 `questions.json`。
