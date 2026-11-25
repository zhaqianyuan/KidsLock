# 代码审查发现清单（2026-11-25）

本文件是一次全仓审查的结论快照，**只记录问题，不含修复**。目的是先沉淀、快速回顾，再决定处理顺序。

审查基线：`main` @ `252e206`（`style: Android 版本字号与 App 版本一致 (#98)`）

审查范围：仓库全部 118 个文件（106 个文本文件逐字节核对），重点覆盖 `server/server.py`、`app/src/main/java/` 全部 Java、`shared/` 前端资源与两份文案 JSON、`tests/`、CI 工作流、`AndroidManifest.xml`、Gradle 配置。

已有测试状态：`tests/test_api_contract.py`（18 项）与 `tests/test_strings_resources.py`（5 项）全部通过。**下列问题全部是现有测试覆盖不到的。** 因此把它们当回归基线之前，需要先补测试。

---

## 快速回顾

| 严重度 | 数量 | 一句话概括 |
|---|---|---|
| 严重 | 3 | 探测线程死循环；后端零认证；App 默认 PIN 未强制修改 |
| 高 | 12 | 并发与锁使用错误、请求体无上限、会话与线程治理缺失、每日限额反向生效、锁屏守护可绕过 |
| 中 | 12 | 资源泄漏、主线程阻塞、占位符不代入、信息泄露、规则偏差 |
| 低 | 8 | 死代码、硬编码文案、协议加固缺口 |

**如果只修三件**：`P-01`（一行）、`P-02`/`P-03`（两条锁屏绕过路径）、`P-09`（核心管控反失效）。

---

## 严重

### P-01 设备探测线程退化为死循环，且每轮写盘

- 位置：`server/server.py:792-829`
- 现象：`PROBE_WAKE` 是 `threading.Event`，但全仓库**没有任何一处 `PROBE_WAKE.clear()`**（只有 3 处 `set()`、2 处 `wait()`）。一旦被 `set()` 过一次（心跳、合并设备、改端口都会触发），事件永久置位，`wait(PROBE_INTERVAL_SEC)` 立即返回，`while True` 不再受任何节流。
- 证据：用等价代码复现，单次 `set()` 后 1 秒内循环 **4001 次**。
- 影响：探测线程持续对每台设备做 `socket.create_connection` + `ping`，并在 `server.py:826` 每轮 `_save_devices_unlocked()` 原子重写 `devices.json`（含 `fsync`）。NAS 上表现为 CPU 打满 + 磁盘持续写入，并加速 eMMC/SSD 磨损。
- 修复方向：`PROBE_WAKE.wait(interval)` 之后立即 `clear()`；或改 `threading.Condition` + 时间戳节流。

### P-02 管理后台零认证，答题机可直接调用破坏性接口

- 位置：`server/server.py:1963`（`ThreadingHTTPServer(("0.0.0.0", port), H)`）、`server.py:1335-1430`、`server.py:1670-1933`
- 现象：`server.py` 中与鉴权相关的代码**只有一行错误码映射**（`server.py:1279` `if status == 401: return "UNAUTHORIZED"`），没有任何 401 会被真正返回。`server/README.md:25/139/497` 明确写了「管理接口无鉴权，只适合内网」，属有意为之。
- 影响：威胁模型不成立。`/api/questions/delete`、`/api/restore`、`/api/subjects`、`/api/devices/clear` 全部无保护。孩子手上的电视或同一 LAN 上任何设备，一条 `curl -X POST .../api/questions/delete -d '{"ids":[...]}'` 即可清空题库；题库清空后 `/api/next` 返回空数组，答题解锁直接失效。**这是一条可通过局域网完成的锁屏绕过。**
- 修复方向：至少给写操作加启动时生成、打印到控制台的 token；更好的是读写分端口或分路径前缀。

### P-03 App 内嵌 Web 管理默认 PIN 为 `1234`，登录不校验是否仍为默认值

- 位置：`app/.../PrefManager.java:152`、`app/.../WebRemoteServer.java:508-531`
- 现象：`DEFAULT_PARENT_PIN = "1234"`；`isUsingDefaultPin()` 只用于在 dashboard 上显示一行黄色警告（`WebRemoteServer.java:1208-1211`），**登录逻辑本身完全放行**。PIN 明文存 `SharedPreferences`，用 `String.equals` 比较（非常量时间）。
- 影响：家长开启 Web 远程却没改 PIN 时，同局域网任何人用 `1234` 即可登录，可远程解锁、切家长模式、清空题库。而该 PIN 同时也是实体锁屏的解锁口令。
- 修复方向：启用 Web 远程时若 `isUsingDefaultPin()` 为真，拒绝启动服务或拒绝登录；PIN 改存哈希；比较改常量时间。

---

## 高

### P-04 多个 POST 接口不校验请求体大小；服务器线程数无上限

- 位置：`server/server.py:1771-1772`、`1792-1793`、`1821-1822`、`1895-1896`
- 现象：只有 `/api/device/heartbeat` 与 `/api/devices/*` 做了 `8192` 上限；`/api/questions/save`、`/api/questions/delete`、`/api/subjects`、`/api/import`、`/api/mastery/reset`、`/api/submit` 全部裸读 `self.rfile.read(n)`。`ThreadingHTTPServer` 每请求一线程，且 `class H` **没有设置 `timeout`**；`do_POST` 里 `int(Content-Length)` 遇到非数字还会抛未捕获 `ValueError`。
- 影响：局域网内若干慢连接即可耗尽线程与内存。
- 修复方向：`class H` 加 `timeout = 30`；抽统一 `_read_body(limit)`；`int()` 包 try/except。

### P-05 `mastery` 字典跨线程无锁读写，可在写盘时崩溃

- 位置：`server/server.py:250`、`838-850`、`1902-1927`、`1404-1407`
- 现象：`MASTERY_LOCK` 只保护 `json.dump` 那一段；所有对 `mastery` 的读改写都在锁外（`1878-1887`、`1902-1927`）。而 `/api/mastery` 的读（`1404-1406`）用的是 `BANK_LOCK` —— **拿错了锁**。
- 影响：两台电视同时 `/api/submit`，或一边提交一边有人打开掌握度页面，就会在 `json.dump` 遍历过程中改动字典，抛 `RuntimeError: dictionary changed size during iteration`，掌握度数据可能损坏。
- 修复方向：把「改 `mastery` + 写盘」整体纳入 `MASTERY_LOCK`；`/api/mastery` 改用 `MASTERY_LOCK`。

### P-06 `_snapshot()` → `save_bank()` 之间读改写非原子（丢更新）

- 位置：`server/server.py:859-862`、`905-909`、`1582-1666`、`951-1031`
- 现象：`_merge_imported`、`op_add_subject`、`op_update_subject`、`op_delete_subject` 都是「取锁→深拷贝→放锁→改→再取锁→写盘」的模式，中间窗口期另一个请求的写入会被整体覆盖。对比 `/api/questions/save`（`1744-1753`）是把读改写完整包在 `BANK_LOCK` 内，写法不统一。
- 修复方向：抽 `_mutate_bank(fn)`，把读改写收进同一临界区。

### P-07 Web 会话滑动续期 + 落盘 + 改 PIN 不失效

- 位置：`app/.../WebRemoteServer.java:628-652`、`525`、`MainActivity.java:1511`
- 现象：每次请求都把过期时间重置为「当前 + 30 分钟」，**没有绝对上限**；token 明文写入 `SharedPreferences` 并在进程重启后回灌（`loadSessions`）；Cookie 的 `Max-Age=86400` 与服务端 30 分钟语义自相矛盾；`setParentPin` 不清理任何会话，`stop()` 也不清。
- 影响：改 PIN 踢不掉已泄露的 Cookie，只有重启 App 并等 30 分钟以上才可能自然过期。

### P-08 内嵌 HTTP 服务每连接一个裸 `Thread`，无上限无池化

- 位置：`app/.../WebRemoteServer.java:160-181`，配合 `readHeaders`（`2583-2593`）
- 现象：`acceptLoop` 对每个连接 `new Thread(...)`；`setSoTimeout(10000)` 只约束单次 `read`，`readHeaders` 循环无总字节预算。
- 影响：持续慢速发字节即可让线程永久挂住；线程耗尽 → OOM / 被 LMK 杀掉 → 锁屏前台服务掉线，**等于一次 DoS 式锁屏绕过**。

### P-09 收紧「每日时长限制」反而清零已用时长，孩子多拿时间

- 位置：`app/.../PrefManager.java:674-699`（判定见 `702-705`）
- 现象：家长把上限从 3 小时调到 1 小时，代码执行 `editor.putLong(KEY_DAILY_WATCH_SECONDS, 0)`，把「今日已用」清零，`isDailyLimitReached()` 立刻变 false。反复点 `btnDailyMinPlus/Minus` 可无限续命。注释写「总时长不回退」，但判定实际用的是 `KEY_DAILY_WATCH_SECONDS`，与注释不符。
- 影响：核心管控功能反向失效 —— 收紧管控反而放宽。

### P-10 锁屏态没有周期兜底，只靠一次无障碍事件

- 位置：`app/.../GuardAccessibilityService.java:227-249`、`app/.../LockService.java:384-392`
- 现象：锁屏后 `isRestrictionActive()` 因 `!pref.isLocked()` 为假，`fallbackTick` 停摆，守护退化为被动回调，且只监听 `TYPE_WINDOW_STATE_CHANGED`。
- 影响：播放器内切台 / PiP 常只发 `TYPE_WINDOW_CONTENT_CHANGED` → 漏判；事件丢一次即永久失守，孩子可在被压住的窗口里长时间观看。

### P-11 `onInterrupt` 后服务永久半初始化

- 位置：`app/.../GuardAccessibilityService.java:585-590` 与 `115-116`
- 现象：`onInterrupt` 注销监听、停掉 `fallbackTick`，但 `pref` 仍非空；系统重新 `onServiceConnected` 时 `initializeService()` 第一行 `if (pref != null) return;` 直接短路。
- 影响：配置改动不再实时生效、`fallbackTick` 永不重启、`DeviceHeartbeat` 不补启，只能杀进程恢复。

### P-12 内置题库后台 7 处错误文案占位符不代入（用户可见）

- 位置：`app/.../WebRemoteServer.java:99-101`（3 参构造不传 `pairs`）；抛出点 `2172`、`2212`、`2213`、`2230`、`2236`、`2238`、`2258`
- 现象：`ApiException(int status, String code, String field)` 调用 `AdminMessages.get("errors", code)`，**没有传占位符参数**。而文案含占位符，例如 `admin-messages.json:16` `"SUBJECT_EXISTS": "学科「{name}」已存在"`。
- 影响：家长在 App 内置题库后台改学科时，会看到字面的「学科「{name}」已存在」。对应 Python 侧 `server/server.py:987` 传参是正确的，说明这是 Java 侧漏改。

| 位置 | code | 用户实际看到 |
|---|---|---|
| `WebRemoteServer.java:2172` | `SUBJECT_IN_USE` | 学科「{name}」下仍有 {count} 道题目… |
| `WebRemoteServer.java:2212`、`2236` | `SUBJECT_EXISTS` | 学科「{name}」已存在 |
| `WebRemoteServer.java:2213`、`2238` | `SUBJECT_PREFIX_IN_USE` | 缩写词「{prefix}」已被使用 |
| `WebRemoteServer.java:2230` | `SUBJECT_NOT_FOUND` | 学科「{name}」不存在 |
| `WebRemoteServer.java:2258` | `ID_CONFLICT` | ID 冲突：{ids} |

- 修复方向：改用 4 参构造，例如 `new ApiException(400, "SUBJECT_EXISTS", "name", AdminMessages.get("errors", "SUBJECT_EXISTS", "name", name))`。

### P-13 请求体仅凭 `Content-Length` 分配，且题库字段无长度上限

- 位置：`app/.../WebRemoteServer.java:214-221`、`2053`
- 现象：`contentLength` 完全信任客户端，声明多少就 `new byte[contentLength]`（上限 50 万）；`>= 500000` 时静默变成空数组、不报错也不排空。`/api/questions/save` 把客户端传来的整个 `question` 对象原样并入并落盘，`stem`/`options` 无长度与数量校验。
- 影响：与 P-08 叠加即内存放大；题库文件可被单条超长题干或海量选项无限撑大。

### P-14 重量级操作共用同一把实例锁，且锁内做磁盘 IO / PackageManager / 网络请求

- 位置：`app/.../WebRemoteServer.java:1967`、`1796`、`1494`
- 现象：`handleBuiltinApi` 与 `appIcon` 都是实例级 `synchronized`（同一监视器）；`appIcon` 在持锁下写盘与编解码 `Bitmap`；`coverageBlock` 在渲染设置页时发起最坏 7 秒外部 HTTP 请求，而设置页会为每个应用调用一次 `appIcon`。
- 影响：一个 `/api/import` 大请求能阻塞整站图标与 API；反之渲染设置页时持锁数秒，其他连接被串行化，配合 P-08 极易「页面转圈」。

### P-15 `bank` 字段非 `volatile`

- 位置：`app/.../WebRemoteServer.java:92`、`2373-2375`
- 现象：`reloadBank()` 在连接线程中赋值，其他连接线程读取，无 happens-before（`synchronized` 只覆盖 `handleBuiltinApi`，读取方不在其中）。
- 影响：导入/保存后刷新页面仍可能长期看到旧学科与旧题量；ARM 弱内存模型下可持续整个进程生命周期。

---

## 中

### P-16 单题校验失败时 `code` 与 `error` 不匹配

- 位置：`server/server.py:1738-1742`
- 现象：`"code"` 恒为 `ANSWER_INVALID`，但 `error` 文案按实际原因生成（如「缺少题干」）。
- 影响：前端若按 `code` 分支会误判。

### P-17 泄露服务器绝对路径

- 位置：`server/server.py:1377`、`1395`
- 现象：`/api/admin/bootstrap` 与 `/api/questions` 把 `BANK`（如 `/volume1/kidslock/questions.json`）明文返回给任意 LAN 客户端。

### P-18 设置页 1Hz 全量刷新

- 位置：`app/.../MainActivity.java:149-155`（`updateStatus` 内部见 `1644`、`2237`、`2401-2458`）
- 现象：每秒跑一遍，内含多次 `Settings.Secure` 读取、题库全量 `countForScope` 扫描、`NetworkInterface` 枚举网卡、两次 JSON 反序列化。
- 影响：电视 SoC 上持续掉帧与功耗升高，抬高被系统清理的概率 —— 反而损害锁屏可靠性。

### P-19 `loadCurrent()` 无边界保护

- 位置：`app/.../LockScreenActivity.java:680-694`
- 现象：`round.get(roundIndex)`、`current.options`、`current.stem.length()` 全是裸调用。
- 影响：服务端下发题目缺 `options`/`stem` 即 NPE 崩溃；崩溃时前台服务仍在锁定态 → 黑屏 = 等效锁屏绕过。

### P-20 `ACTION_LOCK_NOW` 在家长模式下产生僵尸前台服务

- 位置：`app/.../LockService.java:131-137`
- 现象：`startForeground` 已执行，却直接 `return START_NOT_STICKY`，既不 `stopSelf()` 也不 `stopForeground()`。
- 影响：常驻通知消不掉、服务空跑、状态自检读数错误。

### P-21 `SharedPreferences` 读改写非原子

- 位置：`app/.../PrefManager.java:725-736`（同型：`903-910`、`922-932`、`1194-1196`、`1288-1298`、`1353-1368`）
- 现象：`getX() + delta` 再 `apply()`。调用方是 `LockService` 的 handler 线程与 `WebRemoteServer` 的多个连接线程，会真并发命中同一键。
- 影响：时长统计少记（孩子多看）、答题统计与掌握度被覆盖、PIN 失败计数丢失削弱锁定。

### P-22 Web 登录限速只在内存、只按 IP、与 App 内锁定脱钩

- 位置：`app/.../WebRemoteServer.java:533-567`
- 现象：计数在内存 `HashMap`，服务重启即清零；维度只有来源 IP；`PrefManager.recordPinFailure()` 那套锁定在 Web 路径上从未被调用。
- 影响：4 位 PIN 仅 1 万种组合，多主机协同或反复触发服务重启即可显著提速暴力破解。

### P-23 `start()` bind 失败泄漏 `ServerSocket`；`stop()` 不关闭在途连接

- 位置：`app/.../WebRemoteServer.java:136-158`
- 现象：`bind` 抛异常时局部 `socket` 既未 close 也未交出；`stop()` 只关监听套接字，已 accept 的连接与线程不受影响，也不 join。
- 影响：端口冲突（开机时两处都会拉起服务）反复重试会累积 fd；「已关闭」后旧连接仍能改配置。

### P-24 `/api/submit` 对 `results` 元素不做类型校验

- 位置：`server/server.py:1902-1907`
- 现象：`results` 元素非 dict 时 `r.get()` 抛未捕获 `AttributeError`（500）；`child_id` 为空会创建 `mastery[""]` 脏键。

### P-25 `_probe_loop` 吞掉所有异常

- 位置：`server/server.py:827-828`
- 现象：`except Exception: pass`，探测长期失效也无任何日志。
- 影响：与「日志需进 JSON」的规则精神相悖，故障不可诊断。

### P-26 两个管理页从外部 CDN 加载 Font Awesome，无 SRI

- 位置：`shared/admin-page.html:7`、`shared/devices-page.html:7`
- 现象：引用 `cdnjs.cloudflare.com` 上的 `font-awesome/6.0.0-beta3`（2021 年预发布版），无 `integrity`/`crossorigin`。
- 影响：这是局域网/离线部署（`server.py` 自己就是静态资源服务器，`ASSET_FILES` 只映射本地文件），**无外网时两个页面全部图标变空白方块**；CDN 被篡改可注入任意 CSS；与「后端自托管静态资源」的架构相矛盾。

### P-27 前端防御缺口（当前不可利用，但属真实缺陷）

| 位置 | 问题 |
|---|---|
| `shared/admin-shell.js:98-108` | 同一行 `title`/`version`/`subtitle` 都过了 `esc()`，**只有 `headerIcon`/`headerIconColor`/`subtitleIcon` 没过**，而它们来自 `/api/admin/bootstrap`。当前是硬编码常量所以安全，一旦可配置即可注入 `style`/`class` 属性 |
| `shared/common.js:10-12` | `escapeAttr()` 只转义 `"`，与语义更宽的 `escapeHtml()` 混用。当前都用在带引号属性里所以安全，但 `&` 未转义会让 `data-cid`/`title` 读回值与显示值不一致 |
| `shared/admin-shell.js:170` | `setStatus()` 用 `innerHTML` 拼 `text`，而同文件 `toast`/`showPageWarn`/`showFormError` 全用 `textContent`。当前传的是前端字面量，不是 XSS |
| `shared/admin-page.js:306-309` | 把 `#saveStatus` 的 `innerHTML` 读出再拼回 `innerHTML`（HTML round-trip），会放大上一条的任何注入 |
| `shared/devices-common.js:132-135` | `web_url` 直接进 `href`，未校验 scheme。当前 `_web_url()` 强制拼 `http://` 所以安全，但这是唯一「后端给什么就放进 href 什么」的地方 |
| `shared/admin-shell.js:39,45` | 工具栏用字符串拼内联 `onclick`，使站点无法启用 CSP |

> 交叉核验结论：`shared/` 全部 18 个文件、31 处 `innerHTML` 逐处检查，来自后端的数据（题目各字段、学科名、设备字段、`e.message`、`path`）均经过 `esc()`/`escapeHtml()`/`textContent`；无 `eval`/`new Function`/`document.write`/`srcdoc`。**未发现可利用的 XSS。**

### P-28 题库页 `<head>` 同步预加载 3 个「点按钮才用」的模块

- 位置：`shared/admin-page.html:16-18`
- 现象：静态引入 `admin-question-form.js`、`admin-subject-panel.js`、`admin-import-panel.js`（约 26KB），只在 `openAdd()`/`openSubjects()`/`pickJson()` 时才需要。
- 影响：阻塞首屏解析。同仓库 `admin-mastery.js` 已用 `admin-boot.js:145-163` 的 `loadScript()` 演示了正确做法，此处属遗留不一致。

---

## 低

### P-29 7 个孤儿文案 key，其中 4 个「只当 code、文案永不取用」

- 位置：`shared/admin-messages.json`
- 清单：`SUBJECT_NAME_PREFIX_REQUIRED`（早期合并校验遗留）、`METHOD_NOT_ALLOWED`（admin 这份是重复定义，设备侧同名 key 在用）、`FEATURE_UNAVAILABLE`、`MASTERY_ERROR`、`STATIC_ERROR`、`IMPORT_FAILED`、`OPERATION_FAILED`（只出现在 `_error_code()` 返回值里）
- 连带隐患：`_error_code()` 返回裸 code，而 `server/server.py:1293-1297` 在 `error` 为空时 `obj["error"] = text or obj["code"]`。目前所有错误响应都显式带了 `error` 所以走不到，但将来任一处 `_send_json(500, {...})` 漏写 `error`，用户就会看到英文码。

### P-30 `MainActivity` 缺少 `onDestroy`

- 位置：`app/.../MainActivity.java:712`、`2287`、`132`
- 现象：`handler.postDelayed(this::verifyHomeModeEnabled, 1000)` 从未 `removeCallbacks`；`onPause` 只清了三个 runnable；`appBlockDialog` 字段无释放。已确认全类无 `onDestroy()`。
- 影响：关掉设置页后仍有 UI 更新（偶发 `WindowLeaked`）；旋转时可能在不可见窗口上重建弹窗。

### P-31 `LockScreenActivity.onDestroy` 未清 Handler 回调

- 位置：`app/.../LockScreenActivity.java:119`、`742-764`、`1079`、`1172`
- 现象：多处 `postDelayed`（`onRoundComplete` 700ms、`loadCurrent` 900ms、`loadRound`、`checkPin` 200ms），`onDestroy` 未 `removeCallbacksAndMessages(null)`。
- 影响：销毁后仍操作已销毁的 View；`checkPin` 可能解锁一个已关闭的界面。

### P-32 `loadRound()` 无互斥，多线程回写 `round`/`roundIndex`

- 位置：`app/.../LockScreenActivity.java:427-446`、`517-534`、`762-764`
- 现象：4 条路径会触发 `loadRound()`，每次新起裸 `Thread` 拉题；晚到结果覆盖先到结果并归零 `roundIndex`。
- 影响：题目跳变、重复计数、`round.get(roundIndex)` 越界崩溃。

### P-33 后台裸 `Thread` 回调无生命周期与代际校验

- 位置：`app/.../MainActivity.java:1568`、`2585`
- 现象：对比 `LockScreenActivity:517-518` 有 `isFinishing()||isDestroyed()` 判断，`MainActivity` 这两处没有。`requestAvailabilityIfNeeded` 用 `availabilityKey` 去重，但后返回的旧请求会 `clear()` 覆盖新结果；`fetchAvailability` 返回 null 后 key 已被占用，scope 不变就**再也不重试**。
- 影响：毁销瞬间回调；在线题量提示长期停留在旧学科数字或降级显示。

### P-34 `openNotificationAccessSettings` 用 `resolveActivity` 判断入口，与文件内既有策略自相矛盾

- 位置：`app/.../MainActivity.java:2055-2062`（对比 `1301-1312`）
- 现象：同文件 `1301-1312` 注释明确写「Android 11+ 包可见性限制会让 `resolveActivity` 返回 null，所以用『调用失败再降级』」，并提供了 `tryStart()`。此处没有用。
- 影响：Android 11+ 上系统设置页存在也可能被判「无入口」，直接弹 adb 帮助，把家长引向错误操作。

### P-35 Web 开关「先写 prefs 再启服务」，失败不回滚

- 位置：`app/.../MainActivity.java:675-685`、`1589-1600`；`WebRemoteService.java:79-82`
- 现象：`setWebRemoteEnabled(true)` 先落盘，`startWebService()` 失败只 toast 不改状态；`onResume`（`209-211`）每次再拉，端口冲突时陷入「反复拉起—反复失败」静默循环。
- 影响：设置项读写与实际运行态不一致，家长以为已在网页端管理。

### P-36 规则偏差：硬编码文案与构建可复现性

| 位置 | 问题 | 规则依据 |
|---|---|---|
| `app/src/main/AndroidManifest.xml:39` | `android:label="选择受限应用"` 硬编码中文，会出现在系统应用信息页 | AGENTS.md「App 原生文案统一 `strings.xml`」 |
| `app/.../MainActivity.java:2478`、`2708`、`2780` | `" · "`、`"✓ "/"○ "`、`"、"` 拼接符散落在 Java | 同上（风险最低，建议先改） |
| `gradle/wrapper/gradle-wrapper.properties:3` | 声明 `gradle-8.5`，但仓库**未提交 `gradlew`/`gradlew.bat`/`gradle-wrapper.jar`**，CI 硬编码下载 **8.4** 并注释承认「仓库未提交 gradle wrapper 脚本」 | DEVELOPMENT_RULES §1/§7；clone 后无法用 `./gradlew` 复现 CI 构建 |
| 仓库根 | `FIX_PLAN.md`（规划稿）、`gen_icons.py`（一次性工具）堆在根目录 | DEVELOPMENT_RULES §5「不在仓库根目录堆积临时目录」；宜移入 `docs/` 或 `scripts/` |

> 说明：`QuestionBank.java`（119 处）与 `WebRemoteServer.java`（25 处）的中文字面量是**学科名与教材版本名，同时是 `SharedPreferences` 存储值与 `/api/next` 参数**，属跨端数据契约，不能简单迁 `strings.xml`，需要连同存储契约与接口参数一起改。`MainActivity` 本体 100% 走 `R.string`，做得很干净。

### P-37 死代码与遗留配置

- 位置：`app/.../PrefManager.java:42`、`154`、`207-213`
- 现象：`KEY_WATCH_LIMIT_MIN`、`getEdition()`、`setEdition()` 全仓库无调用点；真正的版本配置走 `KEY_SUBJECT_SCOPE`（`217-321`）。`DEFAULT_EDITION = "人教版"` 对「数学」这类多版本学科并不成立（`QuestionBank.java:54-56` 列了 9 种）；也没有从 `KEY_EDITION` 迁移到 `subject_scope` 的代码。
- 影响：老版本用户曾写过 `edition` 的话，其设置会被静默忽略。

---

## 规则符合性小结

| 规则 | 结论 |
|---|---|
| §2 后端文案进 JSON、key 全大写、分类小写 | **主体合规**。`admin_msg`/`devices_msg` 45+17 处字面量、49 个动态取值、34 条含占位符条目全部命中，格式 0 违规；**唯一缺口是 P-12 的 Java 侧 7 处占位符漏传** |
| 前端文案（题库页可留 JS/HTML） | 合规 |
| §4 前后端分离、按需加载 | 页面资源矩阵合规（设备页/题库页互不串资源）；`admin-mastery.js` 按需加载是正确示范；P-28 的三处是遗留不一致 |
| §7 API 合同测试 | **有缺口**：`docs/admin-api.yaml` 只覆盖 15 个题库类端点，**完全没有 `/api/devices`、`/api/device/heartbeat`、`/api/devices/{delete,merge,port,clear}`**（零命中）。设备侧既无合同文档也无测试 |
| §5 临时文件 | P-36 最后一行的两项 |
| §8 不直接改 `main` | 本文件通过独立分支 + PR 提交，未改动 `main` |

---

## 补测试建议

现有两个测试文件全绿但不覆盖上述任何问题。建议按优先级补：

1. **`PROBE_WAKE` 节流回归**：注入一次 `set()`，断言 1 秒内循环次数 ≤ 2。
2. **消息占位符检查**：扩展现有 key 覆盖测试，检查含 `{...}` 的条目在 Python **与 Java** 两侧是否都传了参数（可直接拦住 P-12）。
3. **写接口鉴权/限长**：对 `/api/questions/delete` 等断言无凭据时拒绝、超长 body 时 400。
4. **`mastery` 并发**：并发 `/api/submit` + `/api/mastery`，断言无异常、数据不丢。
5. **设备接口合同**：补齐 `docs/admin-api.yaml` 的设备侧端点。

---

## 待决策

- 上述问题**均未处理**，本次仅落盘记录。
- 已确认不做的两项：`audit_messages.py`（临时核对脚本，可收编进 `scripts/` 或删除）暂留工作区，未提交。
- 下次处理时的建议入口：`P-01`（一行）→ `P-02`/`P-03`（封堵两条锁屏绕过）→ `P-09`（核心管控反失效）→ `P-05`/`P-04`（崩溃与 DoS）。