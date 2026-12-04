# ADB 调试、安装与权限

本文集中说明儿童锁屏 App 的 ADB 相关操作：

- TCL V8、创维电视的 ADB 开关；
- ADB 安装和校验失败处理；
- 无障碍、悬浮窗、电池优化、通知使用权的 ADB 开关；
- TCL V8、斐讯 T1、创维电视的实测差异；
- App 内 ADB 提示命令与实际命令的对照。

> ADB 命令会修改系统设置，请只在自己的设备上使用；不要在不清楚原值的情况下直接覆盖无障碍或通知使用权列表。

## 1. ADB 连接与安装

```bash
adb connect <电视IP>:5555
adb devices
adb install -r app-universal-release.apk
```

### 创维电视（酷开 6.20）开启 ADB

部分创维电视的 ADB 开关不在常规「开发者选项」中，可通过工厂菜单开启：

1. 进入：

```text
设置 → 关于本机 → 本机信息
```

2. 用遥控器缓慢、准确地依次按下：

```text
上、上、下、下、左、右、左、右
```

3. 进入工厂菜单后打开：

```text
高级设置 → 其他 → ADB 开关
```

4. 回到电脑执行：

```bash
adb connect <电视IP>:5555
adb devices
adb install -r app-universal-release.apk
```

注意：

- 不同酷开版本的工厂菜单名称可能略有差异；
- 工厂菜单只修改 ADB 开关，不要改动其他显示/硬件参数；
- 开启 ADB 后请在可信局域网使用，不用时建议关闭。

### TCL V8 开启 ADB 与安装

1. 进入：

```text
设置 → 关于 → 本机信息（或“系统信息”）
```

2. 在 1 秒内，用遥控器快速依次按下：

```text
上、下、左、右
```

3. 页面底部或侧边通常会显示“更多”或直接的 ADB 开关，点击开启即可。

4. 确认电视和电脑在同一局域网后执行：

```bash
adb connect <电视IP>:5555
adb devices
adb install -r app-universal-release.apk
```

### TCL V8：U盘安装失败时

如果 U 盘安装失败，可改用 ADB 安装。

如果 ADB 安装提示：

```text
Failure [INSTALL_FAILED_VERIFICATION_FAILURE]
```

先关闭 ADB 安装校验：

```bash
adb shell settings put global verifier_verify_adb_installs 0
```

实测通常只需这一条。仍失败再执行：

```bash
adb shell settings put global package_verifier_enable 0
```

然后重新安装：

```bash
adb install -r app-universal-release.apk
```

### ADB 未授权

如果 `adb devices` 显示：

```text
unauthorized
```

需要在电视上接受当前电脑的调试授权。没有 TV 端确认时，任何 `settings`、`appops`、`dumpsys` 命令都无法执行。

若电视没有弹窗：

1. 关闭再打开 ADB 开关；
2. 在 ADB 菜单中撤销 USB 调试授权；
3. 重新执行：
   ```bash
   adb kill-server
   adb connect <电视IP>:5555
   adb devices
   ```
4. 在电视上选择允许，最好勾选“始终允许”。

## 2. 权限 ADB 开关

### 重要：无障碍先读取原列表

修改无障碍前必须先读取：

```bash
adb shell settings get secure enabled_accessibility_services
```

不要直接用：

```bash
adb shell settings put secure enabled_accessibility_services com.kidslock.app/.GuardAccessibilityService
```

覆盖原值，否则会把系统自带的无障碍服务一起清掉。

### 无障碍（锁屏守护）

读取原列表：

```bash
adb shell settings get secure enabled_accessibility_services
```

Android 7/9 上，把本应用追加到原列表：

```bash
adb shell settings put secure enabled_accessibility_services "<原列表>:com.kidslock.app/.GuardAccessibilityService"
adb shell settings put secure accessibility_enabled 1
```

TCL V8 实测如果短类名没有绑定，改用完整类名：

```text
com.kidslock.app/com.kidslock.app.GuardAccessibilityService
```

开启示例：

```bash
adb shell settings put secure enabled_accessibility_services "<原列表>:com.kidslock.app/com.kidslock.app.GuardAccessibilityService"
adb shell settings put secure accessibility_enabled 1
```

只关闭本应用时，从列表中移除本应用，保留其它服务：

```bash
adb shell settings put secure enabled_accessibility_services "<去掉本应用后的列表>"
```

只有确认没有其它无障碍服务时，才使用清空命令：

```bash
adb shell settings delete secure enabled_accessibility_services
adb shell settings put secure accessibility_enabled 0
```

在某些 Windows/adb 组合下，`settings put ... ""` 的空参数会丢失并返回用法提示，优先用 `settings delete` 或把整条命令作为一个引号字符串传给 `adb shell`。

验证：

```bash
adb shell settings get secure enabled_accessibility_services
adb shell settings get secure accessibility_enabled
adb shell dumpsys activity processes | grep -i GuardAccessibility
```

### 悬浮窗权限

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

Android 5 不支持该 appops 操作，悬浮窗是安装时权限，详见下文。

### 电池优化白名单

开启：

```bash
adb shell dumpsys deviceidle whitelist +com.kidslock.app
```

关闭：

```bash
adb shell "dumpsys deviceidle whitelist -com.kidslock.app"
```

查看：

```bash
adb shell dumpsys deviceidle whitelist | findstr kidslock
```

给 `-com.kidslock.app` 加引号更可靠；TCL 上不加引号可能返回：

```text
Package must be prefixed with +, -, or =: .kidslock.app
```

`cmd deviceidle whitelist -com.kidslock.app` 在 TCL 上也可能失败。Android 5 没有 `deviceidle` 服务，详见下文。

### 通知使用权

Android 11+ 推荐：

```bash
adb shell cmd notification allow_listener com.kidslock.app/.NowPlayingService
```

Android 7/9 使用：

```bash
adb shell settings put secure enabled_notification_listeners com.kidslock.app/.NowPlayingService
```

关闭：

```bash
adb shell cmd notification disallow_listener com.kidslock.app/.NowPlayingService
```

Android 7/9 关闭：

```bash
adb shell settings delete secure enabled_notification_listeners
```

查看：

```bash
adb shell settings get secure enabled_notification_listeners
```

`settings put secure enabled_notification_listeners` 会覆盖原列表，只保留本应用；系统里已有其它通知使用权应用时，优先使用 `cmd notification allow_listener`。

### Android 13/14 补充

允许通知（Android 13+ 有 POST_NOTIFICATIONS）：

```bash
adb shell pm grant com.kidslock.app android.permission.POST_NOTIFICATIONS
```

仍然不行时用 appops 放行：

```bash
adb shell appops set com.kidslock.app POST_NOTIFICATION allow
```

侧载应用无障碍开关灰色 / 提示「受限制」：

```bash
adb shell appops set com.kidslock.app ACCESS_RESTRICTED_SETTINGS allow
adb shell appops get com.kidslock.app ACCESS_RESTRICTED_SETTINGS
```

全屏通知、精确闹钟（App 用到时可选放行）：

```bash
adb shell appops set com.kidslock.app USE_FULL_SCREEN_INTENT allow
adb shell appops set com.kidslock.app SCHEDULE_EXACT_ALARM allow
```

### Android 版本选择

| 操作 | Android 5 | Android 7 / 9 | Android 11+ |
|---|---|---|---|
| 无障碍 | 可用；空值用 delete | 可用；先读原列表 | 可用；先读原列表 |
| 悬浮窗 | 安装时权限，appops 不支持 | `appops allow/deny` | `appops allow/deny` |
| 电池优化 | 无 deviceidle，不适用 | `dumpsys deviceidle`，注意引号 | `dumpsys` 或 `cmd deviceidle` |
| 通知开启 | `settings put` | `settings put` | `cmd notification allow_listener` 或 settings |
| 通知关闭 | `settings delete` | `settings delete` | `cmd notification disallow_listener` |

## 3. 设备所有者 / 配置文件所有者

设备所有者（Device Owner）或配置文件所有者（Profile Owner）都能调用 `setUninstallBlocked`；只有设备所有者能用 DPM 持久锁定默认桌面。

### 前置检查

```bash
adb shell dpm list-owners
adb shell dumpsys device_policy | findstr /i "Device Owner"
adb shell dumpsys account | findstr /i "Account"
adb shell pm list users
adb shell pm list features | findstr /i "device_admin managed_users"
```

条件：

- 当前没有其它 device owner / profile owner；
- 账号数为 0（电视上有账号时先在系统里删除，或恢复出厂）；
- 只有 User 0；
- 系统 features 包含 `android.software.device_admin`；
- ADB 已授权。

`device_provisioned=1`、`user_setup_complete=1` 不一定是硬条件：T1 在系统已配置完成的情况下仍能设置成功；部分 ROM 会要求恢复出厂。

如果 `pm list features` 里没有 `android.software.device_admin`，**设备所有者和配置文件所有者都无法设置**，与账号、ADB、包名无关。日志会提示：

```text
Cannot set ... as device owner/profile owner for user 0
because device does not have the android.software.device_admin feature.
```

X96 就是这种情况，详见第 4 节。

### 3.1 设置设备所有者

```bash
adb shell dpm set-device-owner com.kidslock.app/.KidsDeviceAdminReceiver
```

成功输出类似：

```text
Success: Device owner set to package ComponentInfo{com.kidslock.app/com.kidslock.app.KidsDeviceAdminReceiver}
Active admin set to component {com.kidslock.app/com.kidslock.app.KidsDeviceAdminReceiver}
```

验证：

```bash
adb shell dumpsys device_policy | findstr /i "Device Owner"
```

`adb install -r` 覆盖安装不会丢失设备所有者。

### 3.2 设置配置文件所有者（Profile Owner）

Android 6+：

```bash
adb shell dpm set-profile-owner --user 0 com.kidslock.app/.KidsDeviceAdminReceiver
```

Android 5.1（参数顺序不同，用户 ID 在最后）：

```bash
adb shell dpm set-profile-owner com.kidslock.app/.KidsDeviceAdminReceiver 0
```

成功输出类似：

```text
Success: Profile owner set to package ComponentInfo{com.kidslock.app/com.kidslock.app.KidsDeviceAdminReceiver}
```

验证：

```bash
adb shell dpm list-owners
```

注意：

- 部分 Android 版本/ROM 只允许在受管用户（managed profile）上设置 Profile Owner，主用户 User 0 会失败；
- 系统缺少 `android.software.device_admin` 时直接失败；
- Profile Owner 不能设置所有设备级策略，也不能用 DPM 持久锁定默认桌面；
- 能设置时，App 的「禁止卸载」开关可用，释放入口为「释放管理员」。

### 禁止卸载

- **owner 身份本身就会阻止卸载**：只要当前是 Device Owner 或 Profile Owner，系统不允许卸载本应用，必须先 `clearDeviceOwnerApp` / `clearProfileOwner`。所以对自家应用来说，开关开着或关着，结果都是「卸不掉」；
- 「禁止卸载」开关额外调用 `DevicePolicyManager.setUninstallBlocked`，属于第二层保险：
  - owner 被异常清除（OEM 清理、系统异常）时，标记仍在，还能拦住一次；
  - 实测错误码不同：开关开启时 `adb uninstall` 返回 `DELETE_FAILED_OWNER_BLOCKED`；
- **清除顺序有硬性要求**：必须先 `setUninstallBlocked(false)` 再清 owner，否则清完 owner 就再也清不掉这个标记（App 的「释放管理员」就是按这个顺序实现的）；
- adb 没有设置或查询这个标记的子命令；`isUninstallBlocked` 只能由 App 在 API 24+ 查询；
- Device Owner 和 Profile Owner 都可以调用 `setUninstallBlocked`。

### 解除与卸载

1. 在 App 设置页点「释放管理员」；新版会先 `setUninstallBlocked(false)`，再：
   - Device Owner：`clearDeviceOwnerApp`；
   - Profile Owner：`clearProfileOwner`；
   - 最后 `removeActiveAdmin`；
2. 确认 owner 已清空：

```bash
adb shell dpm list-owners
adb shell dumpsys device_policy | findstr /i "Device Owner"
```

3. 卸载：

```bash
adb uninstall com.kidslock.app
```

注意：

- 不要在释放前直接 `adb uninstall`，可能返回 `DELETE_FAILED_OWNER_BLOCKED`；
- 释放后仍返回 `DELETE_FAILED_OWNER_BLOCKED`，说明 `setUninstallBlocked` 标记残留：重新设 owner → App 内关闭「禁止卸载」→ 再释放；或恢复出厂；
- 不要用 `dpm remove-active-admin`：Receiver 没有声明 `testOnly`，各版本都会失败。

## 4. 设备实测

### TCL V8

```text
model：ak30a5
Android：9 / SDK 28
```

最终四项：

```text
无障碍：完整类名 com.kidslock.app/com.kidslock.app.GuardAccessibilityService
        accessibility_enabled = 1
悬浮窗：SYSTEM_ALERT_WINDOW: allow
电池：  user,com.kidslock.app,10051
通知：  com.kidslock.app/com.kidslock.app.NowPlayingService
```

TCL 自带“小T助手”无障碍服务，修改时必须保留原列表；短类名未绑定，实际使用完整类名。

### 斐讯 T1

```text
model：q201
Android：7.1.2 / SDK 25
```

最终四项：

```text
无障碍：com.kidslock.app/.GuardAccessibilityService
        accessibility_enabled = 1
悬浮窗：SYSTEM_ALERT_WINDOW: allow
电池：  user,com.kidslock.app,10049
通知：  com.kidslock.app/.NowPlayingService
```

Android 7.1.2 没有 `cmd notification`，通知使用权必须用 `settings`；电池移除命令要加引号。

设备所有者：`dpm set-device-owner` 成功；旧版本解除后曾残留卸载拦截，新版本已改为先清 `setUninstallBlocked` 再解除。

### X96

```text
model：ross
Android：14 / SDK 34
```

测试结果：

```text
dpm list-owners → no owners
dumpsys account → 无账号
pm list features → 无 android.software.device_admin
```

```text
dpm set-device-owner --user 0 com.kidslock.app/.KidsDeviceAdminReceiver
→ Cannot set ... as device owner for user 0
  because device does not have the android.software.device_admin feature.

dpm set-profile-owner --user 0 com.kidslock.app/.KidsDeviceAdminReceiver
→ Cannot set ... as profile owner for user 0
  同样因为缺少 android.software.device_admin
```

结论：

- X96 的 ROM 不提供 `android.software.device_admin`；
- Device Owner 和 Profile Owner 都无法设置；
- 该系统上不能用 `setUninstallBlocked` 实现系统级防卸载；
- 只能换支持该 feature 的固件/ROM、root 方案或外置 MDM。

### 创维电视

```text
model：8H87_G7200
Android：5.1 / SDK 21
```

最终状态：

```text
无障碍：com.kidslock.app/.GuardAccessibilityService
        accessibility_enabled = 1
悬浮窗：dumpsys appops 中 SYSTEM_ALERT_WINDOW: mode=0
通知：  com.kidslock.app/.NowPlayingService
```

Android 5：

- 悬浮窗是安装时权限，`appops set ... SYSTEM_ALERT_WINDOW` 返回 `Unknown operation string`，无法单独开关；
- 没有 `deviceidle`，电池优化不适用；
- 没有 `cmd notification`，通知使用权用 `settings`；
- 无障碍空值用 `settings delete`；
- `dpm` 没有 `list-owners`、`remove-active-admin`，用 `dumpsys device_policy` 查看管理员状态。

#### 创维 owner 实测

前置：

```text
pm list features → 有 android.software.device_admin
dumpsys account → 无账号
pm list users → 仅 User 0
dumpsys device_policy → 无 com.kidslock.app admin
```

配置文件所有者：

```bash
adb shell dpm set-profile-owner com.kidslock.app/.KidsDeviceAdminReceiver 0
```

结果：

```text
Success: Active admin and profile owner set to
{com.kidslock.app/com.kidslock.app.KidsDeviceAdminReceiver} for user 0
```

- App 设置页显示「配置文件所有者：已设置」；
- 开启「禁止卸载」后执行 `adb uninstall com.kidslock.app`，未完成卸载，App 仍在；
- App 内「释放管理员」后，`dumpsys device_policy` 中 admin 清空。

设备所有者：

```bash
adb shell dpm set-device-owner com.kidslock.app/.KidsDeviceAdminReceiver
```

结果：

```text
Success: Device owner set to package com.kidslock.app
Active admin set to component {com.kidslock.app/com.kidslock.app.KidsDeviceAdminReceiver}
```

- App 设置页显示「设备所有者：已设置」；
- 再次通过 App「释放管理员」解除；
- 最终 `dumpsys device_policy` 无 `com.kidslock.app` admin，App 保留安装。

### TCL 电视

```text
model：ak30a5
Android：9 / SDK 28
```

#### 自启动（重要）

TCL 有一套自定义自启动管控，底层是 appop `APP_AUTO_START`，**默认 deny**：

```bash
adb shell cmd appops get com.kidslock.app APP_AUTO_START
# APP_AUTO_START: ignore; rejectTime=...
```

被拦截时表现为：

- 覆盖安装后进程不恢复、Web 服务不起（`MY_PACKAGE_REPLACED` 被拒）；
- 开机不自动启动（`BOOT_COMPLETED` 被拒）；
- 电视里的「应用 → 管理 → 应用自启动」「电视卫士 → 应用自启动」是**显示层**：
  「自动管理」开着，把单个应用设成「已开启」无效，退出或重启后会被改回「已关闭」。

修复（一次性，重启后仍生效）：

```bash
adb shell cmd appops set com.kidslock.app APP_AUTO_START allow
```

验证要点：

- 设为 `allow` 后，普通 `adb install -r` 会**自动**拉起进程、恢复服务与 Web；
- 重启后 `APP_AUTO_START` 仍是 `allow`，且开机自启生效；
- 对照：同机其它第三方应用（如视频类）开机时仍被拒，`rejectTime` 正好是开机时刻。

注意：**TCL 重启后 ADB 开关会自动关闭**，需要先重新打开 ADB 才能连接排查。

#### 配置文件所有者：成功

前置检查全部满足：有 `android.software.device_admin`、`Accounts: 0`、仅 User 0、无既有 owner。
系统里另有 `com.tcl.ttvs/com.tcl.multimodemanager.DeviceAdminModeReceiver`（TCL 多模式管理的普通 admin），不影响第三方设置 owner。

```bash
adb shell dpm set-profile-owner --user 0 com.kidslock.app/.KidsDeviceAdminReceiver
```

```text
Success: Active admin and profile owner set to {com.kidslock.app/com.kidslock.app.KidsDeviceAdminReceiver} for user 0
```

- App 设置页与 NAS 设备页均显示「配置文件所有者：已设置」；
- 打开「禁止卸载」后执行 `adb uninstall com.kidslock.app`：

```text
Failure [DELETE_FAILED_OWNER_BLOCKED]
```

  App 与数据均保留（`firstInstallTime` 不变）。

#### 设备所有者：成功

释放 Profile Owner（App 内「释放管理员」）后：

```bash
adb shell dpm set-device-owner com.kidslock.app/.KidsDeviceAdminReceiver
```

```text
Success: Device owner set to package ComponentInfo{com.kidslock.app/com.kidslock.app.KidsDeviceAdminReceiver}
Active admin set to component {com.kidslock.app/com.kidslock.app.KidsDeviceAdminReceiver}
```

- `dumpsys device_policy` 显示 `Device Owner: package=com.kidslock.app, User ID: 0`；
- **远程重启实测有效**，且重启后 owner 身份保留、自启仍然生效；
- 注意：`dpm remove-active-admin` 对非 testOnly admin 会抛 `SecurityException: Attempt to remove non-test admin`，**DO 只能靠 App 内「释放管理员」解除**，否则需恢复出厂。

## 5. App 内提示对照

App 内的 ADB 提示现在由 [`shared/adb-commands.json`](../shared/adb-commands.json) 生成（按权限与 Android SDK 分段），本表只做人工对照。

| 权限 | App 内提示 | 本文建议 | 结论 |
|---|---|---|---|
| 无障碍开启 | 先读原列表再追加；TCL 可用完整类名 | 先读取原列表，再追加本应用 | 已一致（Android 5 / 6+ 文案） |
| 无障碍关闭 | 只移除本应用；清空仅作兜底 | 只移除本应用；清空仅作兜底 | 已一致 |
| 悬浮窗 | Android 5 提示不支持；6+ 用 appops | 相同 | 已按版本分流 |
| 电池开启 | Android 5 提示不适用；6+ 用 deviceidle | 相同 | 已按版本分流 |
| 电池关闭 | 6+ 提示 TCL 需要引号 | 加引号 | 已一致 |
| 通知开启 | 10 及以下用 settings；11+ 用 cmd notification | 按 Android 版本选择 | 已按版本分流 |
| 通知关闭 | 10 及以下用 settings delete；11+ 用 cmd notification | 按 Android 版本选择 | 已按版本分流 |

## 6. 覆盖安装后恢复

Android 13/14 对侧载应用启用「受限制的设置」。覆盖安装后可能需要：

```bash
adb shell appops set com.kidslock.app ACCESS_RESTRICTED_SETTINGS allow
```

然后重新开启无障碍。判断是覆盖安装还是卸载重装：

```bash
adb shell dumpsys package com.kidslock.app | findstr /i "firstInstallTime lastUpdateTime installerPackageName"
```

- `firstInstallTime` 没变：通常是覆盖安装；
- `firstInstallTime` 变了：基本是卸载重装；
- 签名不一致时，Android 会强制卸载旧版。

## 7. 常见问题

### `INSTALL_FAILED_VERIFICATION_FAILURE`

```bash
adb shell settings put global verifier_verify_adb_installs 0
```

必要时再执行：

```bash
adb shell settings put global package_verifier_enable 0
```

### `Can't find service: deviceidle`

Android 5 没有 Doze/电池优化，属于系统不支持，不是命令写错。

### `No shell command implementation`（cmd notification）

Android 7/9 没有 `cmd notification`，改用 `settings`。

### `Package must be prefixed with +, -, or =`

电池移除命令的 `-` 被 shell 解析，使用：

```bash
adb shell "dumpsys deviceidle whitelist -com.kidslock.app"
```

### `unauthorized`

在电视上接受 ADB 授权；没有授权时所有权限命令都无法执行。