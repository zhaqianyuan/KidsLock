# 儿童锁屏 NAS 服务端

儿童锁屏 App 的 NAS 服务端：Python 服务，默认端口 `8000`。

当前发布版本：`v2.5.3`。普通包 `server_v2.5.3.zip` 与单文件包 `server_v2.5.3_single.zip` 功能一致。

> v2.5.0 新增复核接口与 `exclude_pending` 参数；App 升级后请同步更新服务端，否则在线题库的「错题反馈 / 待复核」与出题范围开关不可用。普通包需同步整个 `shared/`（包含 `partials/`），单文件包直接替换 `server.py`。

发布形态有两种，功能一致：

- **普通包** `server_<tag>.zip`：`server.py` + `shared/` 静态资源 + `VERSION`（README.md 不放入压缩包），脚本从 `shared/` 读取页面；
- **单文件包** `server_<tag>_single.zip`：只有 `server.py`，构建时把 `shared/` 资源内嵌到 `EMBEDDED_ASSETS`。

源码目录里的 `server/server.py` 是普通部署版，必须带 `shared/` 才能跑；只有 Releases 里单文件包中的 `server.py` 才是真正可独立运行的单文件服务端。

它不只提供在线题库接口，还负责：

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
| 在线题库页 | `/online-qbank` | 题库增删改查、学科、掌握度、统计、JSON/Excel 导入导出。 |

登录页和密码修改页使用 `shared/login.html`、`shared/password.html`、`shared/auth.css`、`shared/auth-modal.js`；
设备页使用 `shared/devices-page.html` 和相关静态资源。

## 运行

需要 Python 3.8+。

源码目录运行要求 `server.py` 与 `shared/` 目录在同一层（普通包形态）：

```bash
python3 server.py          # 默认 8000 端口
python3 server.py 8080     # 指定端口
```

> `shared/` 必须**整目录同步**，包含 `partials/` 子目录；只复制顶层 `*.html`（例如 `cp shared/*.html`）
> 会在启动时报 `SHARED_ASSETS_MISSING`（缺少账号入口 / 默认密码横幅片段）。
> Docker 挂载目录同理：宿主机目录里的 `shared/` 也要带 `partials/`。

单文件包里的 `server.py` 已内嵌 `shared/` 资源，单独一个文件即可运行。

发布包会在 `server.py` 同目录附带 `VERSION` 文件，用于页面标题显示发布版本；开发环境缺少该文件时显示 `dev`。

启动后：

- 电视端「在线题库」填 `http://<NAS_IP>:8000`，孩子 ID 填任意字符串（后台会自动创建）；
- 浏览器打开 `http://<NAS_IP>:8000` 登录服务端后台，可查看设备和管理在线题库。

首次启动默认密码为 `admin`，此时管理页为全局只读；登录后到「修改密码」页改密即可恢复写操作。

## Docker 部署

普通包形态需要 `server.py` + `shared/`，先放到宿主机目录，再选择下面任一种方式。

### 方式一：现成镜像（快速试用）

```yaml
services:
  python-kidslock:
    image: python:latest
    container_name: python-kidslock
    init: true
    working_dir: /usr/src/app
    volumes:
      - /config/docker/kidslock:/usr/src/app
    ports:
      - "8080:8000"
    environment:
      TZ: Asia/Shanghai
      PYTHONUNBUFFERED: "1"
    command: >
      bash -c "pip install --no-cache-dir openpyxl ping3 &&
               exec python server.py 8000"
    restart: unless-stopped
```

```bash
docker compose up -d
docker compose logs -f python-kidslock
```

特点：

- 不需要构建镜像
- 每次启动重新安装 `openpyxl`、`ping3`，启动较慢
- 默认**没有 adb**，设备页的「ADB 权限」点击会返回 `ADB_BINARY_MISSING`
- 挂载目录里的 `shared/` 必须包含 `partials/`（整目录同步；缺了会启动报 `SHARED_ASSETS_MISSING`）

#### 1.1 需要 ADB：启动时安装

```yaml
    command: >
      bash -c "if ! command -v adb >/dev/null 2>&1; then
                 apt-get update &&
                 apt-get install -y --no-install-recommends adb;
               fi &&
               pip install --no-cache-dir openpyxl ping3 &&
               exec python server.py 8000"
```

- 每次容器重建都会重新安装
- 启动更慢，且依赖外网
- 仅适合临时验证

#### 1.2 需要 ADB：挂载静态二进制

静态 adb 可从下面项目下载：

```text
https://github.com/lzhiyong/android-sdk-tools/releases/
```

下载 `android-sdk-tools-static-*.zip`，解压后 adb 位于：

```text
platform-tools/adb
```

先确认 NAS 架构：

```bash
uname -m
```

按输出放到对应目录：

| `uname -m` | 放置目录 | 下载文件 |
|---|---|---|
| `x86_64` | `tools/platform-tools/linux-x86_64/adb` | `android-sdk-tools-static-x86_64.zip` |
| `aarch64` / `arm64` | `tools/platform-tools/linux-aarch64/adb` | `android-sdk-tools-static-aarch64.zip` |
| `armv7l` / `armhf` | `tools/platform-tools/linux-armv7l/adb` | `android-sdk-tools-static-arm.zip` |
| `i386` / `i686` | `tools/platform-tools/linux-i686/adb` | `android-sdk-tools-static-x86.zip` |

示例（aarch64）：

```bash
unzip android-sdk-tools-static-aarch64.zip
mkdir -p /config/docker/kidslock/tools/platform-tools/linux-aarch64
cp platform-tools/adb /config/docker/kidslock/tools/platform-tools/linux-aarch64/adb
chmod 755 /config/docker/kidslock/tools/platform-tools/linux-aarch64/adb
/config/docker/kidslock/tools/platform-tools/linux-aarch64/adb version
```

如果 `uname -m` 不在表中，可直接设置 `ADB_PATH` 指向任意位置：

```yaml
environment:
  ADB_PATH: /usr/local/bin/adb
```

`compose` 增加挂载：

```yaml
    volumes:
      - /config/docker/kidslock:/usr/src/app
      - /config/docker/kidslock/tools/platform-tools/linux-aarch64/adb:/usr/local/bin/adb:ro
```

- x86_64 NAS 换成对应架构目录
- 静态 adb 必须与 NAS 架构匹配，且不能是会在该 NAS 上段错误的版本
- 该方式启动快，不依赖 apt

### 方式二：Dockerfile 构建（推荐）

```dockerfile
FROM python:latest

RUN apt-get update \
 && apt-get install -y --no-install-recommends adb \
 && rm -rf /var/lib/apt/lists/*

RUN pip install --no-cache-dir openpyxl==3.1.5 ping3==4.0.8

WORKDIR /usr/src/app
CMD ["python", "server.py", "8000"]
```

`docker-compose.yml`：

```yaml
services:
  python-kidslock:
    build: .
    container_name: python-kidslock
    init: true
    working_dir: /usr/src/app
    volumes:
      - /config/docker/kidslock:/usr/src/app
    ports:
      - "8080:8000"
    environment:
      TZ: Asia/Shanghai
      PYTHONUNBUFFERED: "1"
    restart: unless-stopped
```

```bash
docker compose build
docker compose up -d
```

特点：

- 内置 adb、openpyxl、ping3
- 启动快，离线运行
- 构建时需要外网
- 需要使用「ADB 权限」功能时推荐此方式

### 单文件包

只想跑单文件 `server.py` 时：

- 方式一：把 `volumes` 里的内容换成单文件 `server.py`，无需 `shared/`
- 方式二：Dockerfile 不变，挂载目录里只放 `server.py`

### 通用说明

- 容器内监听 `8000`，宿主机映射为 `8080`，电视端和浏览器都填 `http://<NAS_IP>:8080`
- `questions.json`、`devices.json`、`mastery.json`、`admin_auth.json` 会生成在挂载目录，重建容器不丢数据
- `init: true` 建议保留，用于回收 adb daemon 产生的孤儿进程
- 并发：`KIDSLOCK_MAX_WORKERS`（默认 32）/ `KIDSLOCK_MAX_CONNECTIONS`（默认 64）；多终端同时访问出现卡顿时可调大 worker
- HTTP 明文，仅限家庭可信局域网，不要把端口映射到公网

## 远程 ADB 权限（可选）

设备页 `ADB 已启用` 时会显示「ADB 权限」按钮，可通过服务端调用 adb 修改电视/盒子的：

- 无障碍
- 悬浮窗
- 电池优化
- 通知使用权
- 通知栏
- 设备所有者
- 配置文件所有者

### 设备所有者 / 配置文件所有者

两者不能同时设置。开启前会弹出确认浮窗：

```text
开启后关闭入口只有 App 内的「释放管理员」按钮；
服务端无法通过 ADB 关闭。
```

开启成功后，「关闭」只显示：

```text
需在 App 内释放管理员
```

服务端不会执行 `dpm remove-active-admin`。

### 1. 安装 adb

任选一种：

| 方式 | 说明 |
|---|---|
| Dockerfile 构建 | 推荐，见「Docker 部署 / 方式二」 |
| 现成镜像启动时安装 | 见「方式一 / 1.1」 |
| 挂载静态 adb | 见「方式一 / 1.2」 |

非 Docker 部署时，直接用发行版包：

```bash
apt-get update
apt-get install -y --no-install-recommends adb
```

### 2. adbkey（首次授权）

adb 只认 `$HOME/.android/adbkey`。如果希望复用电脑上已经授权过的 key：

```bash
mkdir -p /config/docker/kidslock/tools/platform-tools/adbkey
cp ~/.android/adbkey     /config/docker/kidslock/tools/platform-tools/adbkey/
cp ~/.android/adbkey.pub /config/docker/kidslock/tools/platform-tools/adbkey/
chmod 600 /config/docker/kidslock/tools/platform-tools/adbkey/adbkey
```

服务启动时会自动复制到容器的 `$HOME/.android/`。

首次连接仍可能需要在电视上点「允许调试」；勾选「一律允许」后不再弹窗。

也可以不用 key 文件，直接把 adb 放进镜像或 PATH；服务端按以下顺序查找：

```text
ADB_PATH
→ tools/platform-tools/adb
→ tools/platform-tools/<platform>-<arch>/adb
→ PATH
```

### 3. 验证

启动日志应出现：

```text
ADB：已安装（/usr/bin/adb）
ADB：版本 Android Debug Bridge version ...
```

没安装时：

```text
ADB：未安装（远程权限功能不可用）
```

设备页仍会显示按钮，但点击会返回 `ADB_BINARY_MISSING`。

### 4. 接口

```http
POST /api/devices/<key>/adb-grant
Content-Type: application/json

{"permission": "accessibility", "action": "on"}
```

支持的权限：

```text
accessibility
overlay
battery
notification_access
notifications
```

返回：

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
```

每次操作都会写入 `/audit` 审计页；每台设备限流 10 秒。

### 5. ROM 规则

命令模板在 `shared/adb-commands.json`，按 Android SDK 选择。

`shared/device-rom-rules.json` 可对特殊固件覆盖判断和命令，例如 TCL 关闭悬浮窗需要：

```text
appops deny + pm revoke SYSTEM_ALERT_WINDOW
```

未命中规则时回退默认策略，并在日志记录一次 `ROM 规则未命中`。

### 6. 安全提示

- adb 权限很大，仅限家庭可信局域网使用；
- 不要把服务端端口直接暴露到公网；
- 建议只在需要时开启电视的 ADB 调试；
- 审计日志默认保留 90 天，Web 端不提供删除入口。

## 设备升级（两种方式）

设备页的「远程升级」浮窗提供两种方式，不可用的方式会置灰。

### 设备所有者

```http
POST /api/devices/upgrade?key=<key>&name=...&force=0
```

- 上传 APK 或使用服务端已有 APK（`sha=<sha256>`）
- 服务端创建任务，设备下一次心跳下载并静默安装
- 需要 Device Owner 且客户端支持远程升级
- 结果由设备回传，写入任务状态

### 通过 ADB 直装

```http
POST /api/devices/<key>/adb-upgrade?sha=<sha256>
POST /api/devices/<key>/adb-upgrade?name=...   # 请求体为 APK
```

- 服务端直接执行：`connect → push → pm install -r`
- 不依赖心跳，立即返回结果
- 需要设备开启 ADB 并已授权
- 同样支持「上传新文件」和「服务端已有 APK」

失败时：

- APK 与 `updates/adb/<sha256>.failed.log` 保留
- 最多保留 5 份失败日志
- 浮窗显示「下载失败日志」：

```http
GET /api/device-updates/adb/<sha256>/log
```

### 升级审计

| 事件 | 说明 |
|---|---|
| `update_create` | 创建升级任务，`source=upload/existing` |
| `update_result` | 设备回传升级结果 |
| `adb_upgrade` | ADB 直装结果 |

## 操作审计

- 页面：`/audit`
- 接口：`GET /api/admin/audit?type=adb_grant&limit=200`
- 存储：`audit/audit-YYYYMMDD.jsonl`，按天切分，保留 90 天
- 记录：

```text
login_success / login_failed
logout
admin_post
adb_grant
update_create
update_result
adb_upgrade
```

- 审计为 append-only，Web 端不提供删除入口
- 不记录 PIN、session 原文、token、adbkey

## 免 PIN 打开管理页

设备页的「管理页」支持从服务端直接打开电视 Web 管理页，无需再输入家长 PIN。

- 仍要求先登录 NAS 管理员
- 直接访问电视 IP 时仍需要 PIN
- 打开失败时自动回退到 PIN 页面
- HTTP 部署会在心跳中明文上报刷新令牌，仅限可信家庭局域网

## 刷新令牌

电视会定期轮换用于服务端刷新的令牌；轮换期间旧令牌短暂保留，避免刷新失败。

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
- `VERSION`：发布包自动生成，内容为发布 tag，例如 `v2.0.0`；普通部署由 `server.py` 同目录读取，单文件服务端在构建时内嵌。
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
    },
    {
      "id": "math_g5_q2",
      "subject": "数学",
      "grade": 5,
      "edition": "人教版",
      "unit": "简易方程",
      "knowledge": "方程的解",
      "type": "bool",
      "difficulty": 1,
      "stem": "x = 3 是方程 5x = 15 的解。",
      "options": ["正确", "错误"],
      "answer": "正确",
      "explanation": "5 × 3 = 15，等式成立，所以 x = 3 是方程的解。"
    }
  ],
  "subjects": [
    { "name": "语文", "prefix": "chinese" },
    { "name": "数学", "prefix": "math" },
    { "name": "英语", "prefix": "english" },
    { "name": "荷兰语", "prefix": "dutch" },
    { "name": "物理", "prefix": "physics" },
    { "name": "化学", "prefix": "chemistry" },
    { "name": "生物", "prefix": "biology" },
    { "name": "历史", "prefix": "history" },
    { "name": "地理", "prefix": "geography" },
    { "name": "道德与法治", "prefix": "moral" },
    { "name": "科学", "prefix": "science" },
    { "name": "政治", "prefix": "politics" }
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

判断题（`type` 为 `bool`）的额外约定：

1. **`answer` 必须写中文「正确」或「错误」**，不能写 `true` / `false`，也不能写「对」「错」，否则报 `BOOL_ANSWER_INVALID`（「判断题答案只能是『正确』或『错误』」）；
2. **`options` 仍建议写成 `["正确","错误"]`**：服务端对判断题只校验 `answer`，不校验选项数量，但前端按两项展示，不写会显示不全；
3. **查重不比较选项**：判断题查重键为「年级 + 学科 + 题干 + `<BOOL>`」，同一个题干换个问法（哪怕答案相反）会被判为重复，导入和保存时跳过；同题干的选择题与判断题也不会互相判重；
4. **出题时选项不乱序**：只有 `choice` 会打乱选项，判断题固定保持「正确 / 错误」顺序；
5. **Excel 导入导出**：导出时 `type` 写成「判断题」，导入时「判断题」「判断」都归一为 `bool`。

示例中的 `subjects` 是服务端内置的默认学科与前缀全集；题库文件缺少 `subjects` 时，服务端会按题目实际用到的学科自动补齐，并不会把全部默认学科都写入。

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

## 接口开发文档

管理 API / TV API 的边界、通用约定、完整接口、错误码和导入查重规则已移至开发文档：

[NAS 服务端 API 开发文档](../docs/SERVER_API.md)

机器可读契约：

[`docs/server-api.yaml`](../docs/server-api.yaml)

`server-check` 会校验 OpenAPI 语法、`info.version` 与最新 tag、必需接口和公开接口标记。

---

## v2.5.3 服务端更新

- 无功能变更：`server.py` 与 2.5.1/2.5.2 相同，仅随 App 版本号重新打包；
- 已升级过 2.5.1/2.5.2 服务端的，不需要再替换。

## v2.5.2 服务端更新

- 无功能变更：`server.py` 与 2.5.1 相同，仅随 App 版本号重新打包；
- 已在 2.5.1 升级过服务端的，不需要再替换；用 2.5.2 包覆盖也安全。

## v2.5.1 服务端更新

- `_clean_playing()` 透传 `uiFallback`：设备卡片可显示「· 界面识别」，不再把回退标记剥掉；
- `list_updates()` 只返回文件真实存在的索引条目；`_cleanup_updates()` 删除旧文件后同步收口 `index.json`，升级列表不再出现失效条目；
- 发布包写入 `VERSION=v2.5.1`，管理页标题和 `/api/admin/bootstrap` 返回同一版本。

## v2.5.0 服务端更新

- 新增 `POST /api/question-review`：孩子端标记/撤销待复核，无需管理员会话（与 `/api/submit`、`/api/device/heartbeat` 同级）；
- 新增 `POST /api/questions/review-done`：家长复核完成，支持单条 `id` 或批量 `ids`，只对 `review_pending=true` 计数；
- `GET /api/next`、`GET /api/availability` 增加可选 `exclude_pending=1`：缺省保持旧行为（包含待复核题），排除后不足一轮时回退并在 `/api/next` 返回 `pending_fallback`；
- 题目新增 `review_pending` / `review_flag_at` / `review_flag_by` / `review_done_at`；保存与导入更新时保留旧的复核字段；**撤销反馈不写** `review_done_at`；
- 在线题库管理页（`shared/`）新增「待复核 / 已复核」筛选、行内徽章、编辑弹窗「复核完成」与工具条「刷新」按钮；
- 发布包写入 `VERSION=v2.5.0`，管理页标题和 `/api/admin/bootstrap` 返回同一版本。

## v2.4.0 服务端更新

- 设备页继续支持心跳/在线状态、权限、ADB、远程升级和审计；设备所有者、禁止卸载、远程升级状态改为卡片/浮窗展示。
- 管理页登录、密码修改、设备页、在线题库、审计页继续拆分模板与静态资源；`shared/` 必须整目录同步并包含 `partials/`。
- API 路径按 `app` / `device` / `admin` 命名空间整理，错误响应结构统一；设备写接口、会话过期、IPv6 同源和 HTTP 并发容量有更新。
- 审计页增加移动端布局；在线题库管理页支持前端分页和模板化表单。
- 数据文件格式未改变，原有 `questions.json`、设备心跳和升级包目录可继续使用。
- 发布包会写入 `VERSION=v2.4.0`，管理页标题和 `/api/admin/bootstrap` 返回同一版本。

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

- 服务端后台需要管理员密码登录；默认密码期间为全局只读；
- 浏览器打开 `http://<NAS_IP>:8000` 登录服务端后台，可查看设备和管理在线题库；
- HTTP 为明文传输，只适合家庭可信局域网，不要把管理端口直接暴露到公网；
- 建议只允许局域网设备访问 NAS 管理端口；
- 首次启动后请立即修改默认密码；忘记密码可用 `RESET_ADMIN_PASSWORD` 重置；
- 恢复备份、删除题库、重置掌握度等操作不可撤销，操作前请自行备份 `questions.json`。
- 更新包 `/updates/<sha256>.apk` 不鉴权，供电视端升级下载；不要上传含隐私或密钥的 APK。
