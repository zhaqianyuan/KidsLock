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

### Android 版本选择

| 操作 | Android 5 | Android 7 / 9 | Android 11+ |
|---|---|---|---|
| 无障碍 | 可用；空值用 delete | 可用；先读原列表 | 可用；先读原列表 |
| 悬浮窗 | 安装时权限，appops 不支持 | `appops allow/deny` | `appops allow/deny` |
| 电池优化 | 无 deviceidle，不适用 | `dumpsys deviceidle`，注意引号 | `dumpsys` 或 `cmd deviceidle` |
| 通知开启 | `settings put` | `settings put` | `cmd notification allow_listener` 或 settings |
| 通知关闭 | `settings delete` | `settings delete` | `cmd notification disallow_listener` |

## 3. 设备实测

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
- 无障碍空值用 `settings delete`。

## 4. 与 App 内提示的差异

| 权限 | App 内提示 | 本文建议 | 结论 |
|---|---|---|---|
| 无障碍开启 | 直接覆盖 enabled_accessibility_services | 先读取原列表，再追加本应用 | 不一致；直接覆盖会清掉系统服务 |
| 无障碍关闭 | 清空列表 + accessibility_enabled 0 | 只移除本应用；清空仅作兜底 | 不一致；会关闭全部无障碍 |
| 悬浮窗 | `appops set ... allow/deny` | 相同 | 一致（Android 6+） |
| 电池开启 | `dumpsys deviceidle whitelist +pkg` | 相同 | 一致 |
| 电池关闭 | `dumpsys deviceidle whitelist -pkg` | 加引号 | TCL 上必须注意引号 |
| 通知开启 | settings 或 `cmd notification allow_listener` | 按 Android 版本选择 | 基本一致 |
| 通知关闭 | `cmd notification disallow_listener` | Android 7/9 用 settings delete | Android 版本差异 |

## 5. 覆盖安装后恢复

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

## 6. 常见问题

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