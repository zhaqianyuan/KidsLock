# 设备列表远程 ADB 授权（暂缓）

状态：设计记录，未实现。

前置条件：**服务端管理端鉴权、CSRF 和操作审计完成后再实施**。当前设备页/管理页没有完善的管理员认证，直接开放「通过 HTTP 触发 ADB 命令」风险过高。

最后更新：2026-11-25

## 1. 目标

在设备列表每张卡片上增加「ADB 开启权限」按钮：

- 仅当 server 端检测到可用的 adb 时显示/启用；
- 由 server 对目标设备执行 adb 命令；
- 根据设备 Android 版本自动选择命令；
- 支持开启：无障碍、悬浮窗、电池优化白名单、通知使用权、通知权限（Android 13+）；
- 返回每项权限的执行结果，页面刷新设备状态。

## 2. 非目标

- 不做任意命令执行；
- 不允许用户输入包名、shell 命令或设备地址；
- 不替代 App 内已有的 ADB 提示文案；
- 不在设备端做静默提权；
- 本期不实现「自动发现局域网设备」。

## 3. 前置条件

### 3.1 ADB 可用

- server 所在机器能访问设备 IP 的 5555 端口；
- 设备已开启网络 ADB；
- server 的 ADB 公钥已在设备上授权（首次会弹「允许 USB 调试？」）；
- `adb devices` 状态为 `device`，不是 `unauthorized` / `offline`。

### 3.2 管理端鉴权

必须满足以下全部条件才允许开放接口：

- 管理员登录态；
- CSRF 保护；
- 只允许白名单权限；
- 请求限流；
- 操作审计日志；
- 不允许匿名访问 `/api/devices/<key>/grant`。

## 4. ADB 可执行文件

### 4.1 优先方案：检测系统 adb

```python
shutil.which("adb") or os.environ.get("ADB_PATH")
```

启动时执行 `adb version`，日志输出：

```text
ADB：已安装（版本 1.0.41）
ADB：未安装（跳过远程权限功能）
ADB：检测失败（{detail}）
```

### 4.2 平台差异

Windows：

```python
subprocess.run(
    [adb_path, "-s", addr, "shell", ...],
    capture_output=True,
    timeout=10,
    creationflags=subprocess.CREATE_NO_WINDOW,
)
```

Linux：

```python
subprocess.run(
    [adb_path, "-s", addr, "shell", ...],
    capture_output=True,
    timeout=10,
    text=True,
)
```

平台判断：`platform.system() == "Windows"`。

### 4.3 是否随 server 打包

暂不打包。原因：

- Windows / Linux、x86_64 / ARM 需要不同二进制；
- platform-tools 体积大；
- Android SDK 再分发许可需确认。

后续如需自带，放在 `server/tools/adb/<platform>/`，按平台拆分发布包，不提交仓库。

## 5. Android 版本判断

### 5.1 展示

设备页继续使用客户端心跳上报的：

```json
"android_version": "14",
"android_sdk": 34
```

### 5.2 执行命令前

以 adb 查询为准：

```bash
adb -s <ip>:5555 shell getprop ro.build.version.sdk
```

- 成功：使用返回的 SDK；
- 失败：如果心跳 `android_sdk` 存在且 `last_seen` 在 5 分钟内，使用心跳值兜底；
- 都失败：中止并提示「无法确定 Android 版本」；
- `getprop` 与心跳不一致：以 `getprop` 为准并记录日志。

分支只用整数 SDK，不解析 `android_version` 字符串；服务端校验范围 21–99。

## 6. 命令矩阵

包名固定 `com.kidslock.app`。

| 权限 | SDK < 23 | SDK 23–29 | SDK 30–32 | SDK 33+ |
|---|---|---|---|---|
| 无障碍 | 读列表后追加 | 同左 | 同左 | 先 `appops set ACCESS_RESTRICTED_SETTINGS allow`，再追加 |
| 悬浮窗 | 不支持 appops | `appops set SYSTEM_ALERT_WINDOW allow` | 同左 | 同左 |
| 电池优化 | 不适用 | `dumpsys deviceidle whitelist +com.kidslock.app` | 同左 | 同左 |
| 通知使用权 | `settings put` | 同左 | `cmd notification allow_listener` | 同左 |
| 通知权限 | 不适用 | 不适用 | 不适用 | `pm grant POST_NOTIFICATIONS` |

无障碍命令：

```bash
# 1. 读取
adb shell settings get secure enabled_accessibility_services

# 2. 追加（不覆盖其它服务）
adb shell settings put secure enabled_accessibility_services "<原列表>:com.kidslock.app/com.kidslock.app.GuardAccessibilityService"

# 3. 启用
adb shell settings put secure accessibility_enabled 1
```

通知使用权（SDK < 30）：

```bash
adb shell settings get secure enabled_notification_listeners
adb shell settings put secure enabled_notification_listeners "<原列表>:com.kidslock.app/.NowPlayingService"
```

Android 14 侧载应用无障碍开关灰色时，先执行：

```bash
adb shell appops set com.kidslock.app ACCESS_RESTRICTED_SETTINGS allow
```

## 7. 服务端接口

```http
POST /api/devices/<key>/grant
Content-Type: application/json
```

请求：

```json
{
  "permissions": ["accessibility", "overlay", "battery", "notification_access", "notifications"]
}
```

响应：

```json
{
  "ok": true,
  "results": [
    {"permission": "accessibility", "ok": true, "message": ""},
    {"permission": "overlay", "ok": false, "message": "unauthorized"},
    {"permission": "battery", "ok": true, "message": ""}
  ]
}
```

要求：

- `key` 必须对应已有设备记录；
- 只接受白名单权限值；
- 执行前检查 `adb devices` 状态；
- 每项命令独立超时，失败不中断其它项；
- 全部结果写入操作日志。

## 8. 设备页

- 卡片底部按钮：`ADB 开启权限`；
- adb 不可用 / 设备未授权 / 离线时禁用并提示原因；
- 点击后弹确认框，列出将执行的权限；
- 执行中显示进度，完成后刷新卡片；
- 响应中 `unauthorized` 时提示「请在电视上允许 ADB 调试」。

## 9. 安全边界

- 只允许固定命令和固定包名；
- 不允许把请求参数拼进 shell 字符串；
- 使用参数数组调用 `subprocess`，不使用 `shell=True`；
- 所有接口要求管理员会话 + CSRF；
- 限流，例如每设备每分钟最多 1 次；
- 操作审计：时间、管理员、设备、权限、结果；
- server 的 ADB 私钥不进入仓库、不随发布包分发。

## 10. 日志

启动：

```text
ADB：已安装（版本 ...）
ADB：未安装（跳过远程权限功能）
```

执行：

```text
[DATE] device=<key> ip=<ip> permission=accessibility result=ok
[DATE] device=<key> ip=<ip> permission=overlay result=fail reason=unauthorized
```

日志 key 放在 `shared/devices-messages.json` 的 `logs`，不在 Python 中硬编码。

## 11. 分期

### 第一期：只读检测

- 检测 adb 是否安装；
- 启动日志；
- 设备页显示「ADB 可用 / 未安装」；
- 不执行任何命令。

### 第二期：基础授权

- 完成管理端鉴权；
- 支持无障碍、悬浮窗、电池优化、通知使用权；
- 单设备确认执行；
- 完整错误提示。

### 第三期：Android 13/14 与打包

- POST_NOTIFICATIONS；
- ACCESS_RESTRICTED_SETTINGS；
- 可选自带 adb 二进制；
- 一键开启全部 + 结果汇总。

## 12. 待确认

1. adb 使用系统 PATH 还是随 server 打包？
2. 按钮是「一键全部」还是「勾选权限」？
3. 管理端鉴权采用什么方案（会话、Token、HTTP Basic）？
4. server 主要部署在 Linux NAS 还是 Windows？
5. 是否接受 server 自己生成 ADB key，并在每台电视上首次人工确认？
6. 是否允许对多台设备批量执行？

## 13. 参考

- `../docs/ADB.md`：设备实测命令和版本差异；
- `FIX_PLAN.md`：App 内 ADB 提示文案优化；
- `DEVELOPMENT_RULES.md`：构建、消息、临时文件、发布规则。
