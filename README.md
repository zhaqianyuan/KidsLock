# 儿童锁屏 · 电视答题锁屏（家长/孩子模式）

一款面向所有 **Android TV / 电视盒子** 的儿童锁屏应用（不限品牌）。改造自开源 KidsLock：把原"计时→到期锁屏"升级为"**答题通关 → 自由窗口 → 到期再锁**"循环，题目按孩子的**年级 / 教材 / 科目 / 学习进度**自动生成。

## 近期更新（v1.5.4）

- 在线题库与内置题库的 admin API 进一步统一：题库启动、单题保存、批量删除、学科、导入导出、恢复等共用同一套路径和错误结构；TV 出题接口保持旧版兼容。
- 管理页支持字段下内联错误、字段聚焦、选项不足提示、首次提交失败后的实时校验；保存状态移入副标题。
- 搜索支持空格分隔多关键字，所有关键字都命中才显示。
- 掌握度列表适配旧版手机浏览器，今日有无答题数据的文字对齐。
- 新增答题界面方向设置：自动（跟随系统旋转）/ 横屏（默认）/ 竖屏；竖屏使用独立布局，主动答题和锁屏答题共用。
- 题库标题显示发布版本；在线版本来自服务端发布 tag，内置版本来自 APK versionName。
- Web 远程切换到家长模式后，会自动关闭仍在前台的锁屏/主动答题页。
- 修复 PIN 页面旋转后返回题目内容空白；PIN 页面上下居中。

## 功能

- **家长模式**：不弹出任何题目，正常使用电视。
- **孩子模式**：
  - 开机自动弹出题目（默认 3 道），**全部答对才放行**看电视；
  - 从家长模式切到孩子模式后**立即开始计时**，到点弹出题目；
  - 错题即重做本轮（重新抽题），直到本轮全对；
  - 每间隔 N 分钟（默认 10）再弹出题目，依次循环；
  - 答完即时反馈，错题给出**参考答案 + 解析**。
- **主动答题**：设置页「主动答题」可随时进入答题界面练习；**答题期间锁屏计时暂停**，点「退出答题」（无需 PIN）或按返回键退出后**计时继续**。
- **答题界面方向**：设置页可选择「自动（跟随系统）/ 横屏（默认）/ 竖屏」；竖屏选项纵向排列，主动答题和锁屏答题共用；电视端隐藏该设置并强制横屏。
- **出题范围**：按年级提供学科与教材版本清单（1–6 年级 6 科、7–9 年级 9 科，详见下文「出题学科与教材版本」）；可多选参与出题的学科，每个学科可单独指定教材版本或「任意版本」（默认任意版本）。
- **答错后跳转**：可设为「延时 N 秒自动进入下一题」或「任意按键/点击屏幕才进入下一题」，秒数用 ± 按钮调整（默认 3 秒）。
- **题目自适应**：内置人教版 5 年级语数英；支持 1–9 年级，弱项优先 + 间隔重复选题（掌握度越低 / 越久未练，越优先出现）。
- **在线题库（可选）**：填写 NAS 后台地址即可联网拉题、回传答题进度；断网或后台不可用时自动回退内置题库，离线照常可用。
- **题库管理（内置 / 在线）**：电视端内置题库管理页（`/builtin-admin`）支持多关键字搜索、筛选、重复题筛选、批量删除、JSON 导入导出、学科增删改；在线题库 NAS 后台支持完整题库管理、Excel / JSON 导入导出、掌握度统计。
- **教材版本前缀匹配**：App 取题和题库管理页判断“是否可选”时，都按版本前缀匹配，例如选择「人教版」可命中「人教版（2024）」。
- **家长留言**：Web 后台可给孩子发送留言；电视端优先全屏悬浮显示，显示期间暂停间隔计时，退出后继续计时；Web 当前状态显示「家长留言（计时暂停）」。
- **家长 PIN / 设置模式**：**孩子模式 → 家长模式必须验证家长 PIN**；**家长模式 → 孩子模式无需 PIN**。孩子/家长模式下都可以点「进入设置模式」验证 PIN 后修改配置，**锁屏计时不会中断**；设置模式 **30 秒无修改自动退出**（离开设置页也立即退出）。修改家长 PIN 仍需先验证原 PIN。
- **出题间隔**：1–120 分钟，用「−10 / −1 / +1 / +10」步进调节；孩子模式计时中修改后，会按新间隔重新开始计时。
- **每日自由观看总时长（可选）**：可设置 1 分钟 ~ 23 小时 59 分（0 小时 0 分 = 关闭），支持开关和小时/分钟步进。只累计孩子模式自由观看时间；**系统桌面、儿童锁屏设置页、锁屏答题、主动答题暂停、息屏/待机均不计**。达到上限立即锁屏，答完本轮也不解锁，继续下一轮，直到家长 PIN / Web 解锁或第二天；只有**每日上限循环答题**时家长解锁才清零当天剩余，普通间隔锁屏解锁不清零。在设置页或 Web 修改限制时长 / 关闭限制后，如果新设置下不再超限，会自动退出锁屏答题并恢复计时；仍超限则保持锁屏。设置页显示「今日可观看剩余」和「今日已观看总时长」（后者不随解锁回退，只按天清零）。
- **今日统计**：设置页和 Web 页显示今日答题总数、答对数、答错数（锁屏答题 + 主动答题都计入）、今日答题轮数（锁屏 / 主动分开）、今日可观看剩余、今日已观看总时长；每天 0 点自动清零。
- **应用列表筛选（桌面模式）**：开启桌面模式后，设置里以图标宫格（每行 10 个）多选/全选需要显示的应用，只有勾选的应用才会出现在桌面宫格中；修改后返回桌面自动生效。
- **桌面调整应用顺序（孩子/家长模式都可用）**：在桌面把焦点移到某个应用，按遥控器**菜单键**进入调整模式，用**上下左右**移动图标位置，按**确认键或再次按菜单键**保存并退出（长按确认键也可进入调整模式）。
- **版本信息**：设置页顶部显示当前版本号（如 `v1.5.4`）。
- **防卸载（可选）**：把应用设为「设备所有者」后，可在设置模式开启「禁止卸载」，电视上无法卸载，只能用 adb 处理（见下文）。
- **防绕过权限（可选）**：设置页可查看/开启「锁屏守护（无障碍）」与「悬浮窗权限」，电视设置没有入口时可弹出 adb 命令（见下文）。
- **Web 远程管理（可选，默认关闭）**：在设置里开启后，电脑/手机浏览器访问电视地址（默认 8080 端口）即可远程修改模式、年级、学科版本、间隔、题数、答错跳转、在线题库、每日时长限制，并查看版本、当前状态/倒计时、今日统计和上次锁屏诊断；锁屏时还可远程家长解锁。进入网页需要家长 PIN 登录，仅限可信局域网使用。
- **桌面模式（可选，默认关闭）**：设为默认桌面后开机由系统直接启动，不依赖开机广播、也不需要悬浮窗；未锁屏时以「图标 + 名称」宫格展示电视应用。开启时会**校验系统 HOME 候选**：部分电视/盒子（如斐讯 T1）会过滤第三方桌面，此时会提示「本机系统不支持第三方桌面」并自动关闭桌面模式，避免误以为已生效。
- **防绕过**：全屏悬浮锁屏 + 无障碍守护 + 拦截 HOME / 返回键 + 重启持久化（关机再开仍锁）。

## 安装方法

### 方法一：GitHub Actions 自动出包（推荐，无需本地 Android Studio）
1. 把本仓库推送到**你自己的** GitHub 仓库（不要推到上游 wplleo/kidslock）。
2. 仓库 **Actions** 自动构建，完成后在 **Artifacts** 下载 `tv-quiz-lock-apk`，内含 `app-universal-debug.apk`。
3. 打 Release 时 APK 也会自动附在 Release 资源里。

### 方法二：adb 安装
```bash
adb connect <电视IP>:5555
adb install app-universal-debug.apk
```

### 创维电视（酷开 6.20）开启 ADB

创维电视的 ADB 开关可能不在常规「开发者选项」中，可通过工厂菜单开启：

1. 进入：

```text
设置 → 关于本机 → 本机信息
```

2. 用遥控器缓慢、准确地依次按下：

```text
上、上、下、下、左、右、左、右
```

3. 进入工厂菜单后，打开：

```text
高级设置 → 其他 → ADB 开关
```

4. 确认电视和电脑在同一局域网，然后执行：

```bash
adb connect <电视IP>:5555
adb devices
adb install -r app-universal-release.apk
```

注意：

- 不同酷开版本的工厂菜单名称可能略有差异；
- 工厂菜单只修改 ADB 开关，不要改动其他显示/硬件参数；
- 操作前建议确认电视 IP，避免连接到错误设备；
- 开启 ADB 后请在可信局域网使用，不用时建议关闭。

### TCL 电视（V8 系统）开启 ADB 与安装

TCL V8 系统的 ADB 开关通常不在常规开发者选项中，可按以下步骤打开：

1. 进入：

```text
设置 → 关于 → 本机信息（或“系统信息”）
```

2. 在 1 秒内，用遥控器快速依次按下：

```text
上、下、左、右
```

3. 页面底部或侧边通常会显示“更多”或直接的 ADB 开关，点击开启即可。

4. 确认电视和电脑在同一局域网后，通过 ADB 安装：

```bash
adb connect <电视IP>:5555
adb devices
adb install -r app-universal-release.apk
```

### TCL V8：U盘安装失败时

如果 U 盘安装失败，建议改用 ADB 安装。

如果 ADB 安装提示：

```text
Failure [INSTALL_FAILED_VERIFICATION_FAILURE]
```

需要先关闭 ADB 安装校验：

```bash
adb shell settings put global verifier_verify_adb_installs 0
```

实测通常只需执行这一条命令。

如果仍然提示校验失败，再执行：

```bash
adb shell settings put global package_verifier_enable 0
```

然后重新安装：

```bash
adb install -r app-universal-release.apk
```

### ADB 权限开关（TCL V8 / 斐讯 T1 / 创维，无系统入口）

TCL V8、斐讯 T1、创维电视的部分系统版本没有无障碍、悬浮窗、电池优化、通知使用权入口，可用 ADB 开关。以下命令在 TCL `ak30a5`（Android 9 / SDK 28）、斐讯 T1 `q201`（Android 7.1.2 / SDK 25）、创维 106（Android 5 / SDK 21）上实测。

#### 1. 无障碍（锁屏守护）

> **修改前必须先读取原列表：**
>
> ```bash
> adb shell settings get secure enabled_accessibility_services
> ```
>
> 不要直接 `settings put secure enabled_accessibility_services com.kidslock.app/...` 覆盖原值。否则会把系统自带的无障碍服务一起清掉，例如 TCL 的“小T助手”。

TCL 系统已有自己的无障碍服务，直接用 App 内提示的命令会覆盖整个服务列表。开启前先读取原列表：

```bash
adb shell settings get secure enabled_accessibility_services
```

开启本应用时，把本应用追加到原列表末尾：

```bash
adb shell settings put secure enabled_accessibility_services "<原列表>:com.kidslock.app/.GuardAccessibilityService"
adb shell settings put secure accessibility_enabled 1
```

例如 TCL 实测原列表为：

```text
com.tcl.walleve/com.tcl.walleve.accessibility.AiAccessibilityService:com.tcl.walleve/com.tcl.walleve.platform.accessibility.AiAccessibilityService
```

开启后为：

```text
com.tcl.walleve/com.tcl.walleve.accessibility.AiAccessibilityService:com.tcl.walleve/com.tcl.walleve.platform.accessibility.AiAccessibilityService:com.kidslock.app/.GuardAccessibilityService
```

> TCL 实测如果短类名 `com.kidslock.app/.GuardAccessibilityService` 没有绑定，可改用完整类名：
>
> ```text
> com.kidslock.app/com.kidslock.app.GuardAccessibilityService
> ```
>
> 110 最终使用的是完整类名；`dumpsys activity processes` 能看到 `ConnectionRecord ... GuardAccessibilityService`。

只关闭本应用时，从列表中移除本应用、保留其它服务：

```bash
adb shell settings put secure enabled_accessibility_services "<去掉本应用后的列表>"
```

只有确认没有其它无障碍服务时，才使用清空命令：

```bash
adb shell settings put secure enabled_accessibility_services ""
adb shell settings put secure accessibility_enabled 0
```

> App 内“关闭锁屏守护”提示的正是清空命令，会同时关闭 TCL 自带的小T助手等无障碍服务；实际使用应优先按上面方式只移除本应用。

#### 2. 悬浮窗权限

开启：

```bash
adb shell appops set com.kidslock.app SYSTEM_ALERT_WINDOW allow
```

关闭：

```bash
adb shell appops set com.kidslock.app SYSTEM_ALERT_WINDOW deny
```

查看：

```bash
adb shell appops get com.kidslock.app SYSTEM_ALERT_WINDOW
```

TCL 实测结果：

```text
SYSTEM_ALERT_WINDOW: allow / deny
```

#### 3. 电池优化白名单

开启：

```bash
adb shell dumpsys deviceidle whitelist +com.kidslock.app
```

关闭：

```bash
adb shell "dumpsys deviceidle whitelist -com.kidslock.app"
```

> TCL 上把整条 shell 命令加引号更可靠；不加引号时可能出现 `Package must be prefixed with +, -, or =: .kidslock.app`。`cmd deviceidle whitelist -com.kidslock.app` 在 TCL 上也复现了同样问题，移除时建议用带引号的 `dumpsys` 形式。

查看：

```bash
adb shell dumpsys deviceidle whitelist | findstr kidslock
```

TCL 实测结果：

```text
user,com.kidslock.app,10051
```

#### 4. 通知使用权（读取播放器标题）

推荐开启：

```bash
adb shell cmd notification allow_listener com.kidslock.app/.NowPlayingService
```

也可以使用：

```bash
adb shell settings put secure enabled_notification_listeners com.kidslock.app/.NowPlayingService
```

关闭：

```bash
adb shell cmd notification disallow_listener com.kidslock.app/.NowPlayingService
```

查看：

```bash
adb shell settings get secure enabled_notification_listeners
```

> `settings put secure enabled_notification_listeners` 会覆盖原列表，只保留本应用；系统里已有其它通知使用权应用时，优先使用 `cmd notification allow_listener`。

TCL 实测结果：

```text
com.kidslock.app/com.kidslock.app.NowPlayingService
```

#### 与 App 内提示命令的对应关系

| 权限 | App 内提示 | 本文命令 | 结论 |
|---|---|---|---|
| 无障碍开启 | 直接 `settings put secure enabled_accessibility_services com.kidslock.app/.GuardAccessibilityService` | 先读取原列表，再追加本应用；TCL 可改用完整类名 | **不完全一致**：App 提示会覆盖 TCL 原有服务，且短类名在 TCL 可能不绑定 |
| 无障碍关闭 | 清空 `enabled_accessibility_services` 并设 `accessibility_enabled 0` | 推荐只移除本应用；清空命令仅作兜底 | **不完全一致**：App 提示会关闭全部无障碍服务 |
| 悬浮窗开启 | `appops set ... SYSTEM_ALERT_WINDOW allow` | 相同 | 一致 |
| 悬浮窗关闭 | `appops set ... SYSTEM_ALERT_WINDOW deny` | 相同 | 一致 |
| 电池白名单开启 | `dumpsys deviceidle whitelist +com.kidslock.app` | 相同 | 一致 |
| 电池白名单关闭 | `dumpsys deviceidle whitelist -com.kidslock.app` | 加引号：`adb shell "dumpsys deviceidle whitelist -com.kidslock.app"` | 基本一致，但 TCL 上必须注意引号 |
| 通知使用权开启 | `settings put secure enabled_notification_listeners ...` 或 `cmd notification allow_listener ...` | 相同 | 一致 |
| 通知使用权关闭 | `cmd notification disallow_listener ...` | 相同 | 一致 |

#### TCL 110 最终状态

实测设备：

```text
192.168.21.110
model: ak30a5
Android 9 / SDK 28
```

最终四项均为开启：

```text
无障碍：enabled_accessibility_services 使用完整类名
        com.kidslock.app/com.kidslock.app.GuardAccessibilityService
        accessibility_enabled = 1
悬浮窗：SYSTEM_ALERT_WINDOW: allow
电池：  user,com.kidslock.app,10051
通知：  com.kidslock.app/com.kidslock.app.NowPlayingService
```

#### 斐讯 T1（103）实测

设备：

```text
IP：192.168.21.103
model：q201
Android：7.1.2 / SDK 25
```

最终四项均为开启：

```text
无障碍：com.kidslock.app/.GuardAccessibilityService
        accessibility_enabled = 1
悬浮窗：SYSTEM_ALERT_WINDOW: allow
电池：  user,com.kidslock.app,10049
通知：  com.kidslock.app/.NowPlayingService
```

TCL 与斐讯 T1 的差异：

- 无障碍：斐讯 T1 使用短类名 `com.kidslock.app/.GuardAccessibilityService` 即可；
- 通知：Android 7.1.2 没有 `cmd notification`，执行 `cmd notification allow_listener` 会返回 `No shell command implementation`，必须用：
  ```bash
  adb shell settings put secure enabled_notification_listeners com.kidslock.app/.NowPlayingService
  ```
  关闭时用：
  ```bash
  adb shell settings delete secure enabled_notification_listeners
  ```
  再按需恢复。
- 无障碍清空：在某些 Windows/adb 组合下，`settings put secure enabled_accessibility_services ""` 的空参数会被丢掉，返回 `settings` 用法提示。可用：
  ```bash
  adb shell settings delete secure enabled_accessibility_services
  adb shell settings put secure accessibility_enabled 0
  ```
  或把整条命令作为一个引号字符串传给 `adb shell`。
- 电池移除：斐讯 T1 与 TCL 一样，建议给 `-com.kidslock.app` 命令加引号：
  ```bash
  adb shell "dumpsys deviceidle whitelist -com.kidslock.app"
  ```

#### 命令规整规则

不同 Android 版本建议按下面选择命令：

| 操作 | Android 7 / 9（TCL V8、斐讯 T1） | Android 11+ |
|---|---|---|
| 通知开启 | `settings put secure enabled_notification_listeners ...` | `cmd notification allow_listener ...` 或 settings |
| 通知关闭 | `settings delete secure enabled_notification_listeners` | `cmd notification disallow_listener ...` |
| 电池移除 | 加引号的 `dumpsys deviceidle whitelist -pkg` | 同左，或 `cmd deviceidle` |
| 无障碍 | 保留原列表，追加/移除本应用 | 同左 |

不建议在 README 中把所有设备都写成“清空无障碍列表/覆盖通知列表”的命令；这两类操作会影响系统里其它无障碍或通知使用权应用，应按设备实际列表处理。

#### 创维 106 实测

设备：

```text
IP：192.168.21.106
model：8H87_G7200
Android：5.1 / SDK 21
```

最终状态：

```text
无障碍：com.kidslock.app/.GuardAccessibilityService
        accessibility_enabled = 1
悬浮窗：dumpsys appops 中 SYSTEM_ALERT_WINDOW: mode=0（允许）
通知：  com.kidslock.app/.NowPlayingService
```

创维 Android 5 的差异：

- **无障碍**：原列表只有本应用；用 `settings delete` 关闭再重新 `settings put` 开启，最终恢复：
  ```bash
  adb shell settings delete secure enabled_accessibility_services
  adb shell settings put secure accessibility_enabled 0
  # 重新开启
  adb shell settings put secure enabled_accessibility_services com.kidslock.app/.GuardAccessibilityService
  adb shell settings put secure accessibility_enabled 1
  ```
- **悬浮窗**：Android 5 的悬浮窗是安装时权限，`appops set com.kidslock.app SYSTEM_ALERT_WINDOW ...` 返回 `Unknown operation string: SYSTEM_ALERT_WINDOW`，无法像 Android 7/9 那样用 appops 关闭/开启。实际状态在 `dumpsys appops` 中为 `mode=0`（允许）。
- **电池优化**：Android 5 没有 `deviceidle` 服务，执行 `dumpsys deviceidle whitelist` 返回 `Can't find service: deviceidle`；该版本没有 Doze/电池优化白名单，应用会按“无需忽略”处理。
- **通知使用权**：Android 5 没有 `cmd notification`，用：
  ```bash
  adb shell settings delete secure enabled_notification_listeners
  adb shell settings put secure enabled_notification_listeners com.kidslock.app/.NowPlayingService
  ```

#### Android 5 与 App 提示的差异

| 权限 | App 内提示 | Android 5 实际 |
|---|---|---|
| 无障碍 | 设置 enabled_accessibility_services | 可用，但空字符串可能失败，建议 `settings delete` |
| 悬浮窗 | `appops set ... SYSTEM_ALERT_WINDOW` | 不支持该 appops 操作；权限为安装时授予 |
| 电池优化 | `dumpsys deviceidle whitelist` | 无 deviceidle 服务，不适用 |
| 通知使用权 | `settings put secure enabled_notification_listeners` | 可用；无 `cmd notification` |

### 方法三：U盘安装
将 `app-universal-debug.apk` 拷贝到 U 盘，电视「文件管理」中找到并安装（需先开启「允许安装未知来源应用」）。

## 使用流程

1. **首次打开**：电视桌面「全部应用」找到「儿童锁屏」图标打开。
2. **设置参数**（点「进入设置模式」验证 PIN；孩子/家长模式都可以，计时不中断；30 秒无修改自动退出）：
   - 模式：家长模式 / 孩子模式（孩子 → 家长 需 PIN；家长 → 孩子 无需 PIN）
   - 年级：1–9（默认 5）
   - 出题范围：按当前年级显示学科（1–6 年级 6 科 / 7–9 年级 9 科），勾选学科（至少一科），每个学科可点「版本」选择教材或「任意版本」
   - 间隔分钟：看电视多久后再次弹题（默认 10，范围 1–120，用 −10/−1/+1/+10 调节；计时中修改会按新间隔重新计时）
   - 题数：每轮题目数（默认 3）
   - 每日自由观看总时长：开关 + 小时（0–23）/分钟（0–59），0:00 = 关闭；到上限立即锁屏并循环答题；只有每日上限循环答题时家长解锁才清零剩余，普通间隔锁屏解锁不清零
   - 答错后跳转：延时 N 秒自动 / 任意操作才跳转（秒数用 ± 调整）
   - 家长 PIN：默认 1234，建议修改（修改需先验证原 PIN）
   - 在线题库（可选）：点"配置服务器/孩子ID"填 NAS 后台地址（如 `http://192.168.1.10:8000`）与孩子ID，保存后自动测试连接
   - 应用列表筛选（开启桌面模式后出现）：勾选要在桌面宫格显示的应用，支持全选/全不选
3. **切换到孩子模式** → 立即开始计时，到点弹题；点「开启孩子模式（立即锁屏）」可跳过等待直接锁屏。
4. **主动答题**（可选）：孩子模式下点「主动答题（暂停计时）」进入练习，答题时计时暂停，退出后继续。
5. **答题解锁**：屏幕显示科目 + 题干 + 4 个选项，遥控器方向键选择、确认提交；本轮全对方可进入电视。
6. **家长解锁**：锁屏界面输入 PIN 临时放行；普通间隔锁屏解锁**不清零**每日剩余，只有每日上限循环答题时解锁才清零剩余（今日已观看总时长始终保留）。
7. **查看今日统计**：设置页「当前状态」下方显示今日答题总数/对/错、答题轮数（锁屏/主动）、今日可观看剩余、今日已观看总时长；Web 页顶部同样显示。

## 出题学科与教材版本

设置页/Web 页按当前年级显示以下学科与版本；选择「任意版本」表示不限制教材版本。题库暂未覆盖所选学科/版本时，会回退到同年级其他题目，避免锁屏无题可出。

### 1–6 年级

| 学科 | 可选教材版本 |
|---|---|
| 语文 | 人教版 |
| 数学 | 人教版、苏教版、沪教版、北师大版、冀教版、青岛版、西南大学版、北京版、鲁教版 |
| 英语 | 人教版、译林版、沪教版、外研版、教科版、北师大版、冀教版、北京版、鲁科版、湘教版、粤教版、川教版、重大版、湘少版、接力版、闽教版、科普版、辽师大版、陕旅版、清华版 |
| 地理 | 鲁教版、中图版 |
| 生物 | 鲁科版 |
| 道德与法治 | 人教版 |

### 7–9 年级（初一–初三）

| 学科 | 可选教材版本 |
|---|---|
| 语文 | 人教版 |
| 数学 | 人教版、苏科版、沪教版、北师大版、鲁教版、冀教版、浙教版、沪科版、青岛版、北京版、湘教版、华东师大版 |
| 英语 | 人教版、译林版、沪教版、沪外教版、外研版、教科版、北师大版、鲁教版、冀教版、仁爱版 |
| 历史 | 人教版 |
| 地理 | 人教版、鲁教版、中图版、湘教版、粤教版、商务版、晋教版、仁爱版 |
| 生物 | 人教版、苏教版、苏科版、沪教版、北师大版、北京版、鲁科版、冀少版、济南版 |
| 物理 | 人教版、苏科版、沪科版、教科版、鲁科版、北师大版 |
| 化学 | 人教版、沪科版、沪教版、鲁教版、科粤版、北京版、仁爱版 |
| 道德与法治 | 人教版 |

## Web 远程管理（可选，默认关闭）

1. 设置模式 →「Web 远程管理」点开启（默认关闭）；点「端口」可修改端口（默认 8080，范围 1024–65535，**开启/修改时会检测端口是否被占用**）；
2. 开启后设置页会显示完整访问地址，例如 `http://192.168.1.10:8080`；
3. 同一局域网内的电脑/手机浏览器打开该地址，输入**家长 PIN** 登录；
4. 网页里可远程设置：运行模式（孩子/家长）、出题年级、学科与教材版本、出题间隔、解锁题数、答错后跳转方式、在线题库服务器与孩子ID、每日自由观看总时长（开关 + 小时/分钟，0:00 = 关闭）；修改每日限制后，若不再超限会自动退出锁屏答题，仍超限则保持锁屏；切换到家长模式会自动关闭锁屏/主动答题页；
5. 网页顶部显示：版本号、当前模式、当前状态（已锁屏 / 自由观看剩余 / 主动答题暂停 / 家长留言（计时暂停））和今日统计（答题总数/对/错、答题轮数、今日可观看剩余、今日已观看总时长）；
6. 锁屏时网页会显示「远程家长解锁」按钮；普通间隔锁屏解锁不清零剩余，每日上限循环答题时解锁才清零剩余（总时长保留）；
7. 关闭「Web 远程管理」开关即停止服务。

> 说明：HTTP 明文传输，仅建议在家庭可信局域网使用；会话 30 分钟过期，PIN 错误会计入电视端同一套失败锁定。

## 题库后台与管理

### 在线题库（NAS）

`server/server.py` 是单文件 Python 题库后台，提供：

- 电视端出题 `/api/next`、答题结果回传 `/api/submit`；
- 浏览器管理后台 `/admin`：题目增删改查、学科管理、掌握度、Excel / JSON 导入导出；
- 按年级、学科、教材版本（支持前缀匹配）和掌握度取题。

完整接口、参数和导入规则见 [`server/README.md`](server/README.md)。

### 内置题库（电视端）

电视端 Web 管理页：

```text
http://<电视IP>:8080/builtin-admin
```

需先在电视设置中开启「Web 远程管理」，并用家长 PIN 登录。

支持：

- 搜索、学科 / 年级 / 题型 / 单元 / 知识点筛选；
- 重复题筛选与「疑似重复」标识；
- 批量删除、JSON 导入导出；
- 学科新增 / 重命名 / 修改缩写词 / 删除；
- 新增 / 编辑题目，年级下拉（小学 1–6、初一–初三）；
- 判断题在「正确 / 错误」选项上点选，正确为绿色高亮、错误为红色高亮；
- 导入方式「仅新增」「新增 + 更新」；
- 列表局部刷新，不整页重载。

内置题库使用 App 私有目录中的可写副本：

```text
filesDir/questions.json
filesDir/questions.json.bak
```

App 升级不会覆盖用户修改；「恢复默认」会先备份当前文件。完整在线 schema 会被接受，App 不认识的字段在编辑时保留。

### 导入与查重规则（在线 / 内置一致）

- 导入按题目 ID 区分「仅新增」和「新增 + 更新」；
- 仅新增：忽略文件 ID，重新生成 `<prefix>_g<grade>_q<n>`，内容重复跳过；
- 新增 + 更新：按 ID 匹配并覆盖，未匹配到的新题生成 ID；内容重复跳过；
- 导入和保存题目时，查重键为「年级 + 学科 + 题干 + 选项」；
- 列表「疑似重复」与重复筛选暂不按年级区分；
- 学科、题干会合并连续空白并去首尾空格；
- 选择题选项去空、去首尾空格、排序后比较；
- 判断题只比较年级 + 学科 + 题干；
- Excel 导入导出选项使用 `" | "`（空格 + 竖线 + 空格）分隔；Excel 题型导出为「选择题 / 判断题」，导入兼容旧值 `choice` / `bool`。

## 锁屏防绕过机制

- 全屏悬浮窗覆盖层遮挡桌面
- 遥控器 HOME 键被拦截，无法回桌面
- 返回键无效
- 无障碍守护：锁屏期间切到桌面/设置等自动把答题界面拉回前台
- 每日自由观看超限：立即锁屏，答完本轮继续下一轮，直到家长解锁或第二天
- 锁屏标题：间隔锁屏显示「今日可观看剩余X小时Y分」；每日超限显示「今日观看已经超X小时Y分，需家长解锁」
- 关机重启 → 锁屏界面自动弹出（状态存 SharedPreferences）

## 项目结构

```
kidslock/
├─ .github/workflows/build.yml    # GitHub Actions 自动构建 APK
├─ app/src/main/
│  ├─ AndroidManifest.xml         # 清单（权限 / 开机接收器 / 桌面模式别名）
│  ├─ java/com/kidslock/app/
│  │  ├─ MainActivity.java        # 设置界面 + 自启动/保活诊断
│  │  ├─ LockScreenActivity.java  # 答题锁屏
│  │  ├─ LockService.java         # 前台服务（计时/锁屏守护/悬浮窗/心跳）
│  │  ├─ KeepAlive.java           # 保活工具（看门狗/到期闹钟/安全启动服务）
│  │  ├─ WatchdogReceiver.java    # 心跳看门狗（被系统清理后自动拉起服务）
│  │  ├─ BootReceiver.java        # 开机/升级/改时间接收器
│  │  ├─ KidsHomeActivity.java    # 桌面模式（图标宫格 + 锁屏入口）
│  │  ├─ HomeBootActivity.java    # 桌面模式直接启动入口（解锁前显示「正在启动」）
│  │  ├─ WebRemoteService.java    # Web 远程管理前台服务（保持 HTTP 服务常驻）
│  │  ├─ WebRemoteServer.java     # 内嵌 HTTP 服务（PIN 登录 + 远程设置页面）
│  │  ├─ NetUtils.java            # 局域网地址工具（展示 Web 访问地址）
│  │  ├─ GuardAccessibilityService.java  # 锁屏守护（无障碍）+ 开机补启服务/自动锁屏兜底
│  │  ├─ KidsDeviceAdminReceiver.java    # 设备管理员（防卸载）
│  │  ├─ PinKeypadDialog.java     # 遥控器 PIN 键盘
│  │  ├─ QuestionBank.java        # 题库（内置 + 在线拉取，版本前缀匹配）
│  │  ├─ BuiltinBank.java         # 内置题库可写副本 / 备份 / 恢复
│  │  ├─ BuiltinAdminPage.java    # 内置题库 Web 管理页
│  │  └─ PrefManager.java         # 设置/状态持久化（心跳、开机记录、应用筛选、每日限制/统计）
│  ├─ assets/questions.json       # 内置题库（人教版 5 年级语数英）
│  └─ res/
│     ├─ layout/                  # 设置页 / 锁屏页 / 桌面宫格（activity_kids_home、item_home_app、activity_home_boot）
│     ├─ drawable/                # 按钮与宫格高亮样式
│     └─ xml/                     # 无障碍服务、设备管理员配置
├─ shared/                        # 题库管理页共享 HTML / CSS / JS / 消息字典
├─ server/                        # 可选 NAS 题库后台（Python）
```

## 技术参数

- 最低支持：Android 5.0 (API 21)
- 兼容 Android 6.0.1 (API 23)：未使用 API 26+ 接口；在线拉题走后台线程，明文 HTTP 已允许（`usesCleartextTraffic`）
- 目标版本：Android 13 (API 33)
- 编译版本：API 34
- 架构：armeabi-v7a / arm64-v8a（universal 包覆盖主流电视与电视盒子）

## 编译方法

- **自动**：推送到 GitHub 即由 Actions 用 AGP 8.2 + Gradle 8.4 + JDK 17 构建。已配置签名密钥时产出**正式签名**的 `app-universal-release.apk`；未配置时回退 debug 包 `app-universal-debug.apk`。
- **本地**：需 JDK 17 与 Android SDK（platforms;android-34、build-tools;34.0.0）。
  ```bash
  export JAVA_HOME=<JDK17路径>
  export ANDROID_HOME=<SDK路径>
  ./gradle-dist/bin/gradle assembleDebug   # 或自备 wrapper: ./gradlew assembleDebug
  ```
- **正式签名发布**：CI Secrets 已配置（`KEYSTORE_BASE64` / `KEYSTORE_PASSWORD` / `KEY_ALIAS` / `KEY_PASSWORD`），tag 发版自动走 `assembleRelease`。

## 发版（版本号按 tag 自动生成）

在 GitHub 上新建 Release（或推送 tag）即可，tag 形如 `v1.2.3`：

- `versionName` = tag 去掉前缀 `v` → `1.2.3`
- `versionCode` = `major*10000 + minor*100 + patch` → `v1.2.3` 得 `10203`
- CI 自动构建签名 APK 并附到 Release 资源
- 服务端发布包会写入 `VERSION`（例如 `v1.5.4`），普通 ZIP 由 `server.py` 读取，单文件 ZIP 在构建时内嵌；管理页标题显示同一版本。

非 tag 构建（push main / 手动 Run workflow）自动使用**最近一次发版 tag** 的版本号（如最近发版是 `v1.0.1`，平时出包也是 `1.0.1` / `10001`）；仓库还没有任何 tag 时用默认 `1.0.0` / `10000`。

> 提示：minor / patch 建议保持在 0–99，避免 versionCode 与更高版本冲突。

## 防止卸载（可选，需设备所有者）

普通安装的 APK 无法阻止系统卸载。若要在电视上禁止卸载（设置模式下可开关）：

1. 电视**不要登录任何账号**（已登录需先恢复出厂设置），安装本应用后，在电脑上执行一次：
   ```bash
   adb shell dpm set-device-owner com.kidslock.app/.KidsDeviceAdminReceiver
   ```
2. 打开应用 → 家长模式 → 进入设置模式 →「防卸载」区域会显示「设备所有者：已设置」，点「禁止卸载」开启。
3. 开启后电视上无法卸载本应用；需要卸载时：
   ```bash
   adb shell dpm remove-active-admin com.kidslock.app/.KidsDeviceAdminReceiver
   adb uninstall com.kidslock.app
   ```

注意：

- 未设置设备所有者时该开关无法生效，点击会弹出操作指引。
- 一旦设为设备所有者，系统本身就会禁止从电视卸载；恢复需 adb 或恢复出厂设置。
- 设置页「防卸载」区域会显示「解除设备所有者（恢复普通安装）」按钮（仅设备所有者可见），确认后解除 DO、清除防卸载；再次设置 DO 仍需 adb，且通常要求电视无账号，部分情况需恢复出厂。

## 防绕过权限（可选）

设置页「防绕过权限」区域显示状态，点按钮会先尝试打开电视系统设置；如果系统没有对应入口，会弹出 adb 命令提示。以下操作均需先进入设置模式。

- **锁屏守护（无障碍）**：锁屏期间检测前台应用，切到桌面/设置等会自动把答题界面拉回前台；同时作为收不到开机广播设备的开机自启兜底。
- **悬浮窗权限**：用于全屏覆盖层拦截，防止直接回到桌面。电视设置无入口时：

```bash
adb shell appops set com.kidslock.app SYSTEM_ALERT_WINDOW allow
```

### 无障碍开启 / 关闭（ADB）

#### 开启

普通安装（电视设置没有无障碍入口时）：

```bash
adb shell settings put secure enabled_accessibility_services com.kidslock.app/.GuardAccessibilityService
adb shell settings put secure accessibility_enabled 1
```

Android 13/14 侧载应用可能会提示「受限制的设置」。如果直接执行上面的命令后 `enabled_accessibility_services` 被清空，先允许本应用的受限设置，再重新开启：

```bash
adb shell appops set com.kidslock.app ACCESS_RESTRICTED_SETTINGS allow
adb shell settings put secure enabled_accessibility_services com.kidslock.app/.GuardAccessibilityService
adb shell settings put secure accessibility_enabled 1
```

也可以手动操作：电视「设置 → 应用 → 儿童锁屏 → 右上角菜单 → 允许受限制的设置」，再进入「无障碍 → 已下载的应用 → 儿童锁屏」开启。

#### 关闭

```bash
adb shell settings delete secure enabled_accessibility_services
adb shell settings put secure accessibility_enabled 0
```

如果当前系统不接受 `delete`，也可以显式写入空值：

```bash
adb shell settings put secure enabled_accessibility_services ""
adb shell settings put secure accessibility_enabled 0
```

注意：以上关闭命令会清空电视上所有无障碍服务，适合电视只有本应用一个无障碍服务的场景。如果还有其他无障碍服务，建议在系统设置里只关闭「儿童锁屏」。

#### 验证

```bash
adb shell settings get secure enabled_accessibility_services
adb shell dumpsys accessibility | grep -i kidslock
```

开启成功时，第一项应显示：

```text
com.kidslock.app/.GuardAccessibilityService
```

`dumpsys` 中应能看到「儿童锁屏」服务，并包含：

```text
TYPE_WINDOW_STATE_CHANGED
TYPE_WINDOW_CONTENT_CHANGED
```

#### 重新开启

关闭后需要重新使用时，重复「开启」步骤即可：

```bash
adb shell settings put secure enabled_accessibility_services com.kidslock.app/.GuardAccessibilityService
adb shell settings put secure accessibility_enabled 1
```

### 覆盖安装后无障碍失效 / 受限制的设置重新出现

Android 13/14 对侧载应用启用了「受限制的设置」。覆盖安装新 APK 后，系统可能重新把：

```text
ACCESS_RESTRICTED_SETTINGS
```

设为 `ignore`，导致无障碍、通知使用权等设置再次被限制；部分电视/盒子还会在应用更新时解绑无障碍服务。

这不一定是 App 数据丢了，而是系统级授权状态被重新评估。

#### 判断是覆盖安装还是卸载重装

```bash
adb shell dumpsys package com.kidslock.app | findstr /i "firstInstallTime lastUpdateTime installerPackageName"
```

- `firstInstallTime` 没变：通常是覆盖安装，App 数据一般还在；
- `firstInstallTime` 变了：基本是卸载后重装，App 数据和部分系统授权会丢失；
- 签名不一致时，Android 也会强制卸载旧版，同样会丢数据。

#### 覆盖安装后恢复步骤

1. 保持同签名，使用覆盖安装，不要先执行 `adb uninstall`：

```bash
adb install -r app-universal-release.apk
```

2. 重新允许受限设置：

```bash
adb shell appops set com.kidslock.app ACCESS_RESTRICTED_SETTINGS allow
```

电视有入口时，也可以手动进入：

```text
设置 → 应用 → 儿童锁屏 → 右上角菜单 → 允许受限制的设置
```

3. 重新开启无障碍：

```bash
adb shell settings put secure enabled_accessibility_services com.kidslock.app/.GuardAccessibilityService
adb shell settings put secure accessibility_enabled 1
```

4. 验证：

```bash
adb shell settings get secure enabled_accessibility_services
adb shell settings get secure accessibility_enabled
adb shell dumpsys accessibility | grep -i kidslock
adb shell appops get com.kidslock.app ACCESS_RESTRICTED_SETTINGS
```

#### 说明

- 无障碍开启状态保存在系统 `Secure Settings`，不是 App 自己的配置文件中；
- 「允许受限制的设置」是系统对当前安装的豁免，通常不会永久跨 APK 更新保留；
- 每次覆盖安装后可能需要重新允许一次，再重新开启无障碍；
- 这是 Android 的安全机制，应用无法永久绕过。

## 自启动与后台保活（v1.0.5 起，v1.3.0 增强）

设置页新增「自启动与后台（诊断）」区域，可直接看到：

- **开机广播**：累计收到次数、最近一次时间、`LOCKED_BOOT_COMPLETED`（直接启动）次数；
- **开机自启测试**：点一次后重启，回来即可确认「这次开机广播到底有没有收到」；
- **后台服务**：锁屏/计时期间服务的心跳时间，用于判断是否被系统或电视 ROM 清理；
- **上次锁屏**：触发时间 + 真实结果（悬浮窗覆盖 / 直接拉起答题页 / 未显示及原因）；
- **电池优化**：是否已加入白名单，未加入时可一键申请；
- **通知权限**（Android 13+）：前台服务通知是否可见；
- **应用信息 / 自启动管理**：跳到系统应用详情页，多数电视的「自启动」「后台运行」开关在这里；
- **开机自动锁屏**：可单独关闭（关闭后开机只恢复计时，不立即锁屏）。

后台保障机制：

- 计时期间持有 `PARTIAL_WAKE_LOCK`，电视待机时计时不再停走；
- 计时结束同时安排 `AlarmManager` 闹钟兜底，待机或进程被杀也能准点锁屏；
- 每 5 分钟一次心跳看门狗（`WatchdogReceiver`），服务被系统清理后自动拉起；
- 安装新版本（`MY_PACKAGE_REPLACED`）或系统时间/时区变化后自动恢复锁屏/计时；
- 计时改为 wall clock + `elapsedRealtime` 双基准，把系统时间往回调不会延长观看时长；
- 开机/到点后若后台启动被系统拦截，会在几分钟内持续重试拉起答题页，并用常驻通知兜底；
- 无障碍服务连上时（`onServiceConnected`）若处于锁屏状态，会立即把答题界面拉回前台；
- 无障碍服务连上时还会补启 Web/锁屏服务，并在「开机自动锁屏」开启时立即锁定（适配 T1 等收不到开机广播的设备，详见下文）。

### 开机自启的硬性条件（电视盒子实测）

1. **必须是真正重启**：用遥控器「重启」或拔电源，按遥控器「关机」多半只是待机，不会发开机广播；
2. **首次安装后先手动打开一次本应用**：处于 stopped 状态的应用收不到开机广播；
3. **悬浮窗权限（强推荐）或锁屏守护（无障碍）**：Android 10+ 不允许普通应用后台启动界面，
   没有这两项之一时，开机只会恢复计时状态，不会自动弹出答题界面（诊断区会显示「上次锁屏：未显示」）；
   收不到开机广播的设备，可优先用「锁屏守护（无障碍）」兜底（v1.3.0，见下），桌面模式不是唯一选择。
4. 电视厂商的「自启动 / 后台运行」白名单（如有）需要额外放行。

> 说明：应用被「强制停止」后系统不再投递开机广播、闹钟也会被清空，这是 Android 自身机制，任何应用都无法绕过。
> 设备所有者（Device Owner）模式下系统允许后台启动界面，可以不用悬浮窗；普通安装则必须给悬浮窗或无障碍。

### 无障碍作为开机自启兜底（v1.3.0）

部分设备（实测斐讯 T1）收不到 `BOOT_COMPLETED`，即使给全权限也不会自动启动。此时只要「锁屏守护（无障碍）」保持开启，系统在开机后绑定无障碍服务时会回调 `GuardAccessibilityService.onServiceConnected()`，应用会：

- 补启 `WebRemoteService`（Web 远程管理开启时）和 `LockService`；
- 如果「开机自动锁屏」开启、当前是孩子模式且未锁屏 → **立即进入锁屏答题**，不再等计时到点；
- 使用 `Settings.Global.BOOT_COUNT` 记录本次开机是否已自动锁屏，同一次开机内解锁后无障碍重绑不会再次锁屏；
- 重启后先用 wall clock 重建计时基准，避免 `elapsedRealtime` 归零导致计时错误；
- 用户未解锁（FBE）时跳过，避免读取加密存储失败。

注意事项：

- 依赖无障碍服务保持开启；用户关闭无障碍、应用被 force-stop 后不会触发；
- 「开机自动锁屏」开启时必然显示锁屏界面；关闭时只启动后台服务，不显示桌面/设置；
- Android 10+ 仍可能拦截后台启动界面，此时继续依赖悬浮窗/全屏通知兜底（应用已有重试）。

### 系统没有设置入口时（按钮会弹出 adb 提示）

- 电池优化白名单：`adb shell dumpsys deviceidle whitelist +com.kidslock.app`
- 通知权限（Android 13+）：`adb shell pm grant com.kidslock.app android.permission.POST_NOTIFICATIONS`
- 通知放行（appops 兜底）：`adb shell cmd appops set com.kidslock.app POST_NOTIFICATION allow`
- 应用信息 / 自启动：`adb shell am start -a android.settings.APPLICATION_DETAILS_SETTINGS -d package:com.kidslock.app`
- 悬浮窗：`adb shell appops set com.kidslock.app SYSTEM_ALERT_WINDOW allow`
- 锁屏守护（无障碍）：见上文「无障碍开启 / 关闭（ADB）」

### Android 5.0 酷开电视（106 实测）

部分创维/酷开电视运行 Android 5.0（API 21），系统设置里没有独立的无障碍、悬浮窗权限、电池优化、通知使用权入口。实测处理方式如下。

#### 无障碍（锁屏守护）

电视没有无障碍设置入口时，可用 ADB 开启：

```bash
adb shell settings put secure enabled_accessibility_services com.kidslock.app/.GuardAccessibilityService
adb shell settings put secure accessibility_enabled 1
```

关闭：

```bash
adb shell settings delete secure enabled_accessibility_services
adb shell settings put secure accessibility_enabled 0
```

验证：

```bash
adb shell settings get secure enabled_accessibility_services
adb shell settings get secure accessibility_enabled
adb shell dumpsys accessibility
```

#### 通知使用权

电视没有通知使用权入口时：

```bash
adb shell settings put secure enabled_notification_listeners com.kidslock.app/.NowPlayingService
```

关闭：

```bash
adb shell settings delete secure enabled_notification_listeners
```

验证：

```bash
adb shell settings get secure enabled_notification_listeners
adb shell dumpsys notification | grep -i kidslock
```

#### 悬浮窗权限

Android 5.0 没有 Android 6.0+ 的悬浮窗运行时授权和 AppOps 入口，`SYSTEM_ALERT_WINDOW` 是安装时权限。该电视的 `appops` 命令也不支持 `SYSTEM_ALERT_WINDOW`，无法通过 ADB 单独开关。

本应用已声明：

```text
android.permission.SYSTEM_ALERT_WINDOW
```

在 Android 5.0 上无需额外授权；没有设置入口属于系统版本差异，不是应用漏申请。

#### 电池优化

电池优化/Doze 从 Android 6.0 才开始提供，Android 5.0 没有：

```text
电池优化白名单
dumpsys deviceidle
```

因此该电视没有入口、也没有可执行的 ADB 白名单命令，属于系统不支持。

#### 106 实测结果

```text
Android 5.0 / API 21
无障碍：可开启、可关闭
通知使用权：可开启、可关闭
悬浮窗：安装时权限，无独立开关
电池优化：系统不支持
```

### 桌面模式（可选，默认关闭，仅部分设备支持）

部分电视盒子会拦截第三方应用的 `BOOT_COMPLETED`（实测斐讯 T1），桌面模式是可选的开机兜底；但部分盒子还会在系统层过滤第三方 HOME 候选（T1 即如此），这类设备请改用「锁屏守护（无障碍）」兜底。

1. 设置模式 → 点「桌面模式：关（设为默认电视桌面）」把它打开；
   - 只有打开后，本应用才会注册成桌面候选（`KidsHomeAlias`），默认状态不会干扰系统桌面选择；
2. 在系统的默认桌面设置里选择「儿童锁屏」；没有入口时在电脑执行：
   `adb shell cmd package set-home-activity com.kidslock.app/.KidsHomeAlias`
   （需先确保设置页已显示「桌面模式：开」；若命令报 `cannot be home`，说明本机不支持第三方桌面，见下方说明。）
3. 之后开机时系统会直接启动本应用桌面：
   - 孩子模式 + 开机自动锁屏 → 立即进入答题锁屏；
   - 未锁屏时显示应用列表，可正常打开电视应用；
   - **不依赖开机广播，也不需要悬浮窗权限**（桌面本身在前台，拉起答题页不受后台启动限制）。
4. **应用列表筛选**：桌面模式开启后，设置页会出现「应用列表筛选」：
   - 以**图标宫格**展示（每行 10 个、铺满屏幕宽度），点击图标切换是否显示，支持「全选 / 全不选」；
   - **调整顺序（在桌面操作）**：把焦点移到应用上，按遥控器**菜单键**进入调整模式；
     用上下左右移动图标，按**确认键或再次按菜单键**保存退出（长按确认键也可进入）；
   - 未配置过筛选时默认显示全部应用；配置空列表时桌面不显示任何应用；
   - **修改后返回桌面会自动重建应用列表**，无需手动刷新。
5. 退出桌面模式：设置页把「桌面模式」关掉，再到系统里把默认桌面改回原桌面。
   关闭后本应用会重新出现在电视的应用列表里（声明为 HOME 的应用会被部分桌面隐藏）。

> 说明：桌面模式只由用户手动开关，应用不会自动关闭桌面模式。
>
> 开启桌面模式后，应用会查询系统 HOME 候选列表：
> - 本应用出现在候选中 → 设置页诊断显示「HOME 候选：本应用」，可正常设为默认桌面；
> - 本机不把本应用列为候选（部分电视/盒子会过滤第三方桌面，实测斐讯 T1，真实 Activity 也一样）→
>   提示「本机系统不支持第三方桌面」并**自动回滚关闭桌面模式**，避免用户误以为已生效；诊断显示「HOME 候选：仅系统桌面」。
>
> **覆盖安装新版本后若又弹「选择主界面应用」**：部分系统会清除已选的默认桌面。
> 设置页会显示「桌面模式：开（未设为默认，请先设置）」，重新选一次即可；
> 设备所有者模式下应用会设置持久化默认桌面，通常不会再询问。

## 注意事项

- 安装后需给予「开机自启」「后台运行」权限；部分电视/电视盒子的安全中心（厂商自带的清理、自启动管理）可能拦截后台，请将本应用加入白名单。
- 内置题库默认 5 年级人教版语数英；扩充题库可在电视端 `/builtin-admin` 或 NAS 后台 `/admin` 管理，导入格式与 API 见 [`server/README.md`](server/README.md)。
- 题库答案经人工核对；若接入 LLM 生成变式，须保证参考答案正确。
