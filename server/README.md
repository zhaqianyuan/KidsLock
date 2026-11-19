# 题库后台服务（NAS）

儿童锁屏 App 的在线题库后端：单文件 Python 服务，默认端口 `8000`。

- 提供电视端出题、答题结果回传接口；
- 提供浏览器管理后台 `/admin`；
- 支持 JSON / Excel 导入导出、学科管理、掌握度统计；
- Excel 导入导出需要 `openpyxl`，不安装也能正常出题和答题。

## 运行

需要 Python 3.8+。

```bash
python3 server.py          # 默认 8000 端口
python3 server.py 8080     # 指定端口
```

启动后：

- 电视端「在线题库」填 `http://<NAS_IP>:8000`，孩子 ID 填任意字符串（后台会自动创建）；
- 浏览器打开 `http://<NAS_IP>:8000/admin` 管理题库；
- 管理后台本身无需登录，只应在家庭可信局域网使用，不要映射到公网。

安装 Excel 支持：

```bash
pip install openpyxl
```

## 数据文件

- `questions.json`：固定使用 `server/questions.json`；启动时如果不存在，会自动生成一个空题库文件（`questions: []`、`subjects: []`、`meta: {}`），不再回退到 App 内置题库。
- `admin.css`：题库管理页公共样式。NAS 部署时建议与 `server.py` 放在同一目录；在仓库内直接运行时会自动回退读取 `../shared/admin.css`。
- `admin-common.js`：题库管理页共享校验规则和提示文案。NAS 部署时与 `server.py`、`admin.css` 放在同一目录；仓库开发时回退读取 `../shared/admin-common.js`。
- `admin-core.js`：题库管理页共享筛选/查重核心。NAS 部署时与上述文件放在同一目录；仓库开发时回退读取 `../shared/admin-core.js`。
- `admin-list.js`：题库管理页共享列表渲染和选择控制。NAS 部署时与上述文件放在同一目录；仓库开发时回退读取 `../shared/admin-list.js`。
- `admin-page.js`：题库管理页面板和表单初始化。NAS 部署时与上述文件放在同一目录；仓库开发时回退读取 `../shared/admin-page.js`。
- `admin-mastery.js`：在线题库掌握度模块。NAS 部署时与上述文件放在同一目录；仓库开发时回退读取 `../shared/admin-mastery.js`。
- `admin-boot.js`：题库管理页启动入口。NAS 部署时与上述文件放在同一目录；仓库开发时回退读取 `../shared/admin-boot.js`。
- `admin-api.js`：题库管理页共享 API 适配层。NAS 部署时与上述文件放在同一目录；仓库开发时回退读取 `../shared/admin-api.js`。
- `admin-question-form.js`：题库管理页共享新增/编辑题目表单。NAS 部署时与上述文件放在同一目录；仓库开发时回退读取 `../shared/admin-question-form.js`。
- `admin-subject-panel.js`：题库管理页共享学科管理弹窗。NAS 部署时与上述文件放在同一目录；仓库开发时回退读取 `../shared/admin-subject-panel.js`。
- `admin-import-panel.js`：题库管理页共享导入弹窗。NAS 部署时与上述文件放在同一目录；仓库开发时回退读取 `../shared/admin-import-panel.js`。
- `admin-shell.js`：题库管理页共享工具栏。NAS 部署时与上述文件放在同一目录；仓库开发时回退读取 `../shared/admin-shell.js`。
- `admin-repository.js`：题库管理页统一仓储接口。NAS 部署时与上述文件放在同一目录；仓库开发时回退读取 `../shared/admin-repository.js`。
- `mastery.json`：运行时自动生成，保存每个孩子的知识点掌握度和每日答题统计，已加入 `.gitignore`。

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

未知学科会按「学科名转小写、去除非 `a-z0-9` 字符」生成；为空时为 `subj`，首字符不是字母时补 `subj`。缩写词冲突时追加 `2`、`3`……

## 通用约定

- 请求 / 响应均为 UTF-8。
- JSON 响应通常为 `{"ok": true, ...}` 或 `{"ok": false, "error": "..."}`。
- 部分只读接口直接返回数据，没有 `ok` 字段。
- `update=1`、`update=true`、`update=yes` 均表示「新增 + 更新导入」。
- 日期使用服务端本地时区。
- 管理接口无鉴权，只适合内网。

## API 总览

| 接口 | 方法 | 用途 |
|---|---|---|
| `/admin` | GET | 浏览器题库管理后台 |
| `/api/questions` | GET | 读取完整题库（调试 / 备份） |
| `/api/subjects` | GET | 学科列表与题目数量 |
| `/api/mastery` | GET | 掌握度与每日统计 |
| `/api/export.json` | GET | 导出完整 JSON |
| `/api/export.xlsx` | GET | 导出 Excel |
| `/api/availability` | GET | 按年级 / 学科 / 版本统计可用题量 |
| `/api/next` | GET | 电视端取题 |
| `/api/save` | POST | 保存完整题库 |
| `/api/subjects` | POST | 学科新增 / 修改 / 删除 |
| `/api/import.json` | POST | 导入 JSON |
| `/api/import.xlsx` | POST | 导入 Excel |
| `/api/mastery/reset` | POST | 重置掌握度 |
| `/api/submit` | POST | 回传答题结果与今日统计 |

---

## GET /admin

返回管理后台 HTML。

无参数。

功能包括：

- 题目列表、搜索、学科 / 年级 / 题型 / 单元 / 知识点筛选；
- 重复题筛选；
- 新增 / 编辑 / 删除题目；
- 学科管理；
- 掌握度查看与重置；
- JSON / Excel 导入导出；
- 每日统计查看。

---

## GET /api/questions

返回完整题库。

无参数。

响应：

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

主要用于调试和备份。

---

## GET /api/subjects

返回学科列表及每个学科的题目数量。

无参数。

响应：

```json
{
  "ok": true,
  "subjects": [
    { "name": "数学", "prefix": "math", "count": 123 }
  ]
}
```

---

## GET /api/mastery

返回所有孩子的掌握度和每日统计。

无参数。

响应：

```json
{
  "ok": true,
  "mastery": {
    "child1": {
      "小数乘小数": 0.65
    }
  },
  "stats": {
    "child1": {
      "2026-11-17": {
        "answered": 12,
        "correct": 10,
        "wrong": 2,
        "lock_rounds": 2,
        "practice_rounds": 1,
        "watch_seconds": 3600
      }
    }
  },
  "today": "2026-11-17",
  "all_knowledge": ["小数乘小数"],
  "path": "/path/to/mastery.json"
}
```

掌握度范围 `0.0–1.0`，默认 `0.5`。

---

## GET /api/export.json

导出完整题库 JSON。

无参数，返回附件 `questions.json`。

---

## GET /api/export.xlsx

导出 Excel。

无参数，返回附件 `questions.xlsx`。

工作表：

- 第一个工作表「题库」：题目；
- `meta`：元数据；
- `学科`：学科与缩写词。

题目列：

```text
ID | 学科 | 年级 | 版本 | 单元 | 知识点 | 题型 | 难度 | 题目 | 选项（用 | 分隔） | 答案 | 解析
```

规则：

- 题型导出为「选择题 / 判断题」；
- 选项使用 `" | "`（空格 + 竖线 + 空格）拼接；
- 需要 `openpyxl`，否则返回 500。

---

## GET /api/availability

按年级、学科、教材版本统计可用题量，用于设置页显示覆盖情况。

参数：

| 参数 | 必填 | 说明 |
|---|---|---|
| `grade` | 是 | 1–9 |
| `subjects` | 否 | 学科列表，逗号分隔；也可用多次 `subjects=` 或兼容参数 `subject=` |
| `edition` | 否 | 版本列表，逗号分隔 |
| `edition_match` | 否 | `prefix` 表示版本前缀匹配，否则精确匹配 |

`subjects` / `edition` 对应规则：

- 一个 `edition`：应用到所有学科；
- 多个 `edition`：按 `subjects` 顺序一一对应；
- 某个学科没有对应版本：视为任意版本；
- 不传 `subjects`：返回该年级全部学科；此时 `edition` 不参与过滤。

响应：

```json
{
  "subjects": [
    { "subject": "数学", "strict": 20, "any": 25 }
  ]
}
```

- `strict`：符合指定版本的题量；
- `any`：该学科该年级任意版本题量。

---

## GET /api/next

电视端取题接口。

参数：

| 参数 | 必填 | 默认 | 说明 |
|---|---|---|---|
| `child_id` | 否 | `""` | 孩子 ID，用于掌握度排序 |
| `count` | 否 | `3` | 本轮题数，最小 1 |
| `grade` | 是 | — | 年级 1–9 |
| `subjects` | 否 | — | 学科列表，逗号分隔；也支持多次或 `subject=` |
| `edition` | 否 | — | 版本列表，逗号分隔 |
| `edition_match` | 否 | — | `prefix` 表示前缀匹配，否则精确匹配 |

行为：

- 先按年级过滤；
- 有 `subjects` 时按学科过滤；
- 有版本时按学科对应版本过滤；版本为空表示任意版本；
- `edition_match=prefix` 时使用 `题目版本.startsWith(所选版本)`；
- 过滤后为空直接返回空数组，不跨年级回退；
- 每个学科优先取 1 题，剩余名额按掌握度低 / 随机补足；
- 选择题选项会乱序，判断题保持原样。

响应：

```json
{
  "questions": [
    {
      "id": "math_g5_q1",
      "subject": "数学",
      "grade": 5,
      "edition": "人教版",
      "type": "choice",
      "stem": "0.25 × 0.4 = ?",
      "options": ["0.1", "1", "0.01", "0.25"],
      "answer": "0.1"
    }
  ]
}
```

参数非法返回 400。

---

## POST /api/save

保存完整题库，会整体替换 `questions.json`。

请求体：完整题库 JSON。

```json
{
  "questions": [],
  "subjects": [],
  "meta": {}
}
```

校验：

- `questions` 必须是数组；
- `type=bool`：答案必须是「正确 / 错误」；
- `type=choice`：必须有选项，答案必须在选项中；
- 查重按「年级 + 学科 + 题干 + 选项」，同年级同内容会拒绝保存；
- 未传 `subjects` 时会自动补齐。

响应：

```json
{ "ok": true }
```

> 该接口不会自动生成题目 ID；新增题目的 ID 由管理页生成。

---

## POST /api/subjects

学科管理。

请求体：

### 新增

```json
{
  "action": "add",
  "subject": { "name": "科学", "prefix": "science" }
}
```

### 修改

```json
{
  "action": "update",
  "old_name": "科学",
  "subject": { "name": "自然科学", "prefix": "science" }
}
```

行为：

- 修改学科名会同步更新该学科下所有题目的 `subject`；
- 修改缩写词会把该学科下以旧缩写开头的题目 ID 改为新缩写；
- ID 冲突时拒绝；
- 缩写词必须匹配 `[a-z][a-z0-9_]*`。

### 删除

```json
{ "action": "delete", "name": "科学" }
```

该学科下仍有题目时拒绝删除。

响应：

```json
{ "ok": true, "result": { "...": "..." } }
```

---

## POST /api/import.json

导入 JSON。

查询参数：

| 参数 | 说明 |
|---|---|
| `update=1` | 新增 + 更新；不传或 `0` 为仅新增 |

请求体：JSON 文件原始内容（`application/json` 或直接字节流均可）。

支持格式：

```json
{
  "questions": [],
  "subjects": [],
  "meta": {}
}
```

也支持直接传题目数组。

导入策略：

### 仅新增

- 忽略文件中的 ID；
- 重新生成 `<prefix>_g<grade>_q<n>`；
- 内容重复跳过；
- 缺 ID 自动生成。

### 新增 + 更新

- 按文件 ID 匹配已有题目；
- 匹配到则整题替换；
- 未匹配到则生成新 ID 后新增；
- 内容重复跳过。

查重键：

```text
年级 + 学科 + 题干 + 选项
```

- 学科 / 题干合并连续空白并去首尾空格；
- 选择题选项去空、去首尾空格、排序；
- 判断题只比较年级 + 学科 + 题干；
- 不同年级同内容不算重复。

响应：

```json
{
  "ok": true,
  "added": 10,
  "updated": 2,
  "skipped": 0,
  "skipped_dup": 1,
  "count": 584,
  "skipped_blank_rows": 0
}
```

---

## POST /api/import.xlsx

导入 Excel。

查询参数：

| 参数 | 说明 |
|---|---|
| `update=1` | 新增 + 更新；不传或 `0` 为仅新增 |

请求体：`.xlsx` 原始字节。

Excel 要求：

- 第一个工作表为题目；
- 必须有 `ID` 列；
- 列名见 `/api/export.xlsx`；
- 题型支持「选择题 / 判断题」，并兼容旧值 `choice` / `bool`；
- 选项只按 `" | "` 拆分，不兼容旧的无空格 `A|B|C` 文件；
- 空行会跳过；
- `meta` 工作表可携带元数据；
- `学科` 工作表可携带学科与缩写词；
- `update=1` 且 ID 匹配时按 ID 更新。

导入合并规则与 `/api/import.json` 完全一致。

响应同 JSON 导入，并额外包含：

```json
{ "skipped_blank_rows": 0 }
```

---

## POST /api/mastery/reset

重置掌握度。

请求体二选一：

```json
{ "all": true }
```

或：

```json
{ "child_id": "child1" }
```

响应：

```json
{
  "ok": true,
  "removed": "child1",
  "count": 3
}
```

---

## POST /api/submit

电视端回传答题结果和今日统计。

请求格式：`application/x-www-form-urlencoded`。

参数：

| 参数 | 必填 | 说明 |
|---|---|---|
| `child_id` | 是 | 孩子 ID |
| `results` | 否 | JSON 数组字符串，每题 `{ "knowledge": "知识点", "correct": true }` |
| `stats` | 否 | JSON 对象字符串，今日统计；旧 App 不传也兼容 |

`results` 更新掌握度：

```text
答对：+0.15，最高 1.0
答错：-0.20，最低 0.0
```

`stats` 支持字段：

```json
{
  "date": "2026-11-17",
  "answered": 12,
  "correct": 10,
  "wrong": 2,
  "lock_rounds": 2,
  "practice_rounds": 1,
  "watch_seconds": 3600
}
```

统计按 `child_id + date` 保存到 `mastery.json`。

响应：

```json
{ "ok": true }
```

---

## 管理页查重与列表查重的区别

- 导入、保存：按「年级 + 学科 + 题干 + 选项」查重；
- 列表「疑似重复」标识、重复筛选：按「学科 + 题干 + 选项」查重，不区分年级。

所以不同年级的同内容题可以导入 / 保存，但列表仍可能显示为疑似重复。

## 安全提示

- `/admin`、`/api/save`、`/api/import.*`、`/api/subjects` 都没有鉴权；
- 仅建议在家庭可信局域网使用；
- 不要直接映射到公网；
- 建议定期备份 `questions.json`。
