# 儿童锁屏 · 电视答题锁屏（家长/孩子模式）

一款面向所有 **Android TV / 电视盒子** 的儿童锁屏应用（不限品牌）。改造自开源 KidsLock：把原"计时→到期锁屏"升级为"**答题通关 → 自由窗口 → 到期再锁**"循环，题目按孩子的**年级 / 教材 / 科目 / 学习进度**自动生成。

## 功能

- **家长模式**：不弹出任何题目，正常使用电视。
- **孩子模式**：
  - 开机自动弹出题目（默认 3 道），**全部答对才放行**看电视；
  - 从家长模式切到孩子模式后**立即开始计时**，到点弹出题目；
  - 错题即重做本轮（重新抽题），直到本轮全对；
  - 每间隔 N 分钟（默认 10）再弹出题目，依次循环；
  - 答完即时反馈，错题给出**参考答案 + 解析**。
- **主动答题**：设置页「主动答题」可随时进入答题界面练习；**答题期间锁屏计时暂停**，点「退出答题」（无需 PIN）或按返回键退出后**计时继续**。
- **出题范围**：可多选参与出题的学科；每个学科可单独指定教材版本，或选「任意版本」（默认任意版本）。
- **答错后跳转**：可设为「延时 N 秒自动进入下一题」或「任意按键/点击屏幕才进入下一题」，秒数用 ± 按钮调整（默认 3 秒）。
- **题目自适应**：内置人教版 5 年级语数英；支持 1–9 年级，弱项优先 + 间隔重复选题（掌握度越低 / 越久未练，越优先出现）。
- **在线题库（可选）**：填写 NAS 后台地址即可联网拉题、回传答题进度；断网或后台不可用时自动回退内置题库，离线照常可用。
- **家长 PIN / 设置模式**：**孩子模式 → 家长模式必须验证家长 PIN**；**家长模式 → 孩子模式无需 PIN**。孩子/家长模式下都可以点「进入设置模式」验证 PIN 后修改配置，**锁屏计时不会中断**；设置模式 **30 秒无修改自动退出**（离开设置页也立即退出）。修改家长 PIN 仍需先验证原 PIN。
- **出题间隔**：1–120 分钟，用「−10 / −1 / +1 / +10」步进调节；孩子模式计时中修改后，会按新间隔重新开始计时。
- **应用列表筛选（桌面模式）**：开启桌面模式后，设置里以图标宫格（每行 10 个）多选/全选需要显示的应用，只有勾选的应用才会出现在桌面宫格中；修改后返回桌面自动生效。聚焦某个应用后可用「← 左移 / 右移 →」调整桌面上的排列顺序。
- **版本信息**：设置页顶部显示当前版本号（如 `v1.0.5`）。
- **防卸载（可选）**：把应用设为「设备所有者」后，可在设置模式开启「禁止卸载」，电视上无法卸载，只能用 adb 处理（见下文）。
- **防绕过权限（可选）**：设置页可查看/开启「锁屏守护（无障碍）」与「悬浮窗权限」，电视设置没有入口时可弹出 adb 命令（见下文）。
- **桌面模式（可选，默认关闭）**：设为默认桌面后开机由系统直接启动，不依赖开机广播、也不需要悬浮窗；未锁屏时以「图标 + 名称」宫格展示电视应用。
- **防绕过**：全屏悬浮锁屏 + 拦截 HOME / 返回键 + 重启持久化（关机再开仍锁）。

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

### 方法三：U盘安装
将 `app-universal-debug.apk` 拷贝到 U 盘，电视「文件管理」中找到并安装（需先开启「允许安装未知来源应用」）。

## 使用流程

1. **首次打开**：电视桌面「全部应用」找到「儿童锁屏」图标打开。
2. **设置参数**（点「进入设置模式」验证 PIN；孩子/家长模式都可以，计时不中断；30 秒无修改自动退出）：
   - 模式：家长模式 / 孩子模式（孩子 → 家长 需 PIN；家长 → 孩子 无需 PIN）
   - 年级：1–9（默认 5）
   - 出题范围：勾选学科（至少一科），每个学科可点「版本」选择教材或「任意版本」
   - 间隔分钟：看电视多久后再次弹题（默认 10，范围 1–120，用 −10/−1/+1/+10 调节；计时中修改会按新间隔重新计时）
   - 题数：每轮题目数（默认 3）
   - 答错后跳转：延时 N 秒自动 / 任意操作才跳转（秒数用 ± 调整）
   - 家长 PIN：默认 1234，建议修改（修改需先验证原 PIN）
   - 在线题库（可选）：点"配置服务器/孩子ID"填 NAS 后台地址（如 `http://192.168.1.10:8000`）与孩子ID，保存后自动测试连接
   - 应用列表筛选（开启桌面模式后出现）：勾选要在桌面宫格显示的应用，支持全选/全不选
3. **切换到孩子模式** → 立即开始计时，到点弹题；点「开启孩子模式（立即锁屏）」可跳过等待直接锁屏。
4. **主动答题**（可选）：孩子模式下点「主动答题（暂停计时）」进入练习，答题时计时暂停，退出后继续。
5. **答题解锁**：屏幕显示科目 + 题干 + 4 个选项，遥控器方向键选择、确认提交；本轮全对方可进入电视。
6. **家长解锁**：锁屏界面输入 PIN 临时放行。

## 锁屏防绕过机制

- 全屏悬浮窗覆盖层遮挡桌面
- 遥控器 HOME 键被拦截，无法回桌面
- 返回键无效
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
│  │  ├─ GuardAccessibilityService.java  # 锁屏守护（无障碍）
│  │  ├─ KidsDeviceAdminReceiver.java    # 设备管理员（防卸载）
│  │  ├─ PinKeypadDialog.java     # 遥控器 PIN 键盘
│  │  ├─ QuestionBank.java        # 题库（内置 + 在线拉取）
│  │  └─ PrefManager.java         # 设置/状态持久化（含心跳、开机记录、应用筛选）
│  ├─ assets/questions.json       # 内置题库（人教版 5 年级语数英）
│  └─ res/
│     ├─ layout/                  # 设置页 / 锁屏页 / 桌面宫格（activity_kids_home、item_home_app、activity_home_boot）
│     ├─ drawable/                # 按钮与宫格高亮样式
│     └─ xml/                     # 无障碍服务、设备管理员配置
└─ server/                        # 可选 NAS 题库后台（Python）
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

## 防绕过权限（可选）

设置页「防绕过权限」区域显示两项状态，点按钮会先尝试打开电视系统设置；**如果电视设置里没有对应入口，会弹出 adb 命令提示**（均需在设置模式下操作）：

- **锁屏守护（无障碍）**：锁屏期间检测前台应用，切到桌面/设置等自动把答题界面拉回前台。
  电视设置无入口时：
  ```bash
  adb shell settings put secure enabled_accessibility_services com.kidslock.app/.GuardAccessibilityService
  adb shell settings put secure accessibility_enabled 1
  ```
- **悬浮窗权限**：用于全屏覆盖层拦截，防止直接回到桌面。
  电视设置无入口时：
  ```bash
  adb shell appops set com.kidslock.app SYSTEM_ALERT_WINDOW allow
  ```

执行后回到设置页，状态会变为「已开启」。

## 自启动与后台保活（v1.0.5 新增）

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
- 无障碍服务连上时（`onServiceConnected`）若处于锁屏状态，会立即把答题界面拉回前台。

### 开机自启的硬性条件（电视盒子实测）

1. **必须是真正重启**：用遥控器「重启」或拔电源，按遥控器「关机」多半只是待机，不会发开机广播；
2. **首次安装后先手动打开一次本应用**：处于 stopped 状态的应用收不到开机广播；
3. **悬浮窗权限（强推荐）或锁屏守护（无障碍）**：Android 10+ 不允许普通应用后台启动界面，
   没有这两项之一时，开机只会恢复计时状态，不会自动弹出答题界面（诊断区会显示「上次锁屏：未显示」）；
   收不到开机广播或不想给悬浮窗时，可用「桌面模式」兜底（见下）。
4. 电视厂商的「自启动 / 后台运行」白名单（如有）需要额外放行。

> 说明：应用被「强制停止」后系统不再投递开机广播、闹钟也会被清空，这是 Android 自身机制，任何应用都无法绕过。
> 设备所有者（Device Owner）模式下系统允许后台启动界面，可以不用悬浮窗；普通安装则必须给悬浮窗或无障碍。

### 系统没有设置入口时（按钮会弹出 adb 提示）

- 电池优化白名单：`adb shell dumpsys deviceidle whitelist +com.kidslock.app`
- 通知权限（Android 13+）：`adb shell pm grant com.kidslock.app android.permission.POST_NOTIFICATIONS`
- 通知放行（appops 兜底）：`adb shell cmd appops set com.kidslock.app POST_NOTIFICATION allow`
- 应用信息 / 自启动：`adb shell am start -a android.settings.APPLICATION_DETAILS_SETTINGS -d package:com.kidslock.app`
- 悬浮窗：`adb shell appops set com.kidslock.app SYSTEM_ALERT_WINDOW allow`
- 锁屏守护（无障碍）：`adb shell settings put secure enabled_accessibility_services com.kidslock.app/.GuardAccessibilityService` + `adb shell settings put secure accessibility_enabled 1`

### 桌面模式（开机自启兜底，默认关闭，推荐给收不到开机广播的盒子）

部分电视盒子会拦截第三方应用的 `BOOT_COMPLETED`（实测斐讯 T1），此时可以：

1. 设置模式 → 点「桌面模式：关（设为默认电视桌面）」把它打开；
   - 只有打开后，本应用才会注册成桌面候选（`KidsHomeAlias`），默认状态不会干扰系统桌面选择；
2. 在系统的默认桌面设置里选择「儿童锁屏」；没有入口时在电脑执行：
   `adb shell cmd package set-home-activity com.kidslock.app/.KidsHomeAlias`
3. 之后开机时系统会直接启动本应用桌面：
   - 孩子模式 + 开机自动锁屏 → 立即进入答题锁屏；
   - 未锁屏时显示应用列表，可正常打开电视应用；
   - **不依赖开机广播，也不需要悬浮窗权限**（桌面本身在前台，拉起答题页不受后台启动限制）。
4. **应用列表筛选**：桌面模式开启后，设置页会出现「应用列表筛选」：
   - 以**图标宫格**展示（每行 10 个、铺满屏幕宽度），点击图标切换是否显示，支持「全选 / 全不选」；
   - **调整顺序**：先把焦点移到某个应用，再点「← 左移 / 右移 →」，桌面宫格会按新顺序排列；
   - 未配置过筛选时默认显示全部应用；配置空列表时桌面不显示任何应用；
   - **修改后返回桌面会自动重建应用列表**，无需手动刷新。
5. 退出桌面模式：设置页把「桌面模式」关掉，再到系统里把默认桌面改回原桌面。
   关闭后本应用会重新出现在电视的应用列表里（声明为 HOME 的应用会被部分桌面隐藏）。

> 说明：桌面模式开启后若 15 秒内没有把「儿童锁屏」设为默认桌面（例如又选了别的桌面），
> 应用会自动关闭桌面模式，避免每次开机弹「选择桌面应用」。
> 旧版本动态启用/禁用 `LockScreenHome` 别名的逻辑已移除，它正是反复弹选择框的原因。
>
> **覆盖安装新版本后若又弹「选择主界面应用」**：部分系统会清除已选的默认桌面。
> 设置页会显示「桌面模式：开（未设为默认，请先设置）」，重新选一次即可；
> 升级时检测到默认桌面丢失会自动关闭桌面模式，避免开机一直弹框。
> 设备所有者模式下应用会设置持久化默认桌面，不会再询问。

## 注意事项

- 安装后需给予「开机自启」「后台运行」权限；部分电视/电视盒子的安全中心（厂商自带的清理、自启动管理）可能拦截后台，请将本应用加入白名单。
- 内置题库默认 5 年级人教版语数英；扩充题库见上层 `tv-quiz-lock/` 文档（后台 `/ui` 或批量 JSON 导入）。
- 题库答案经人工核对；若接入 LLM 生成变式，须保证参考答案正确。
