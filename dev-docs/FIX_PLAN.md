# 后续修复计划

## App 内 ADB 提示文案优化

状态：P0 受限设置/无障碍、P1 悬浮窗/电池/通知使用权、P2 Web 实际监听状态已完成；P2 AdbHelp 统一生成暂缓，版本文案改用资源限定符；Web 端口操作入口待做。

### 背景

当前 ADB 命令已经按 Android 5 / 7 / 9 / 11+ 和不同设备做过实测，但 App 内仍有多处硬编码提示，部分内容已经和实测结果不一致。X96 的无障碍入口存在，但侧载应用受“受限制的设置”限制，点击后直接进入系统无障碍页，App 没有机会显示 ADB 提示。

### P0：受限制的设置提示

- Android 13/14 点击无障碍时，先显示轻提示：
  - 将打开系统无障碍设置；
  - 如果开关灰色或提示“受限制”，先允许受限设置；
  - 提供“继续打开设置”和“查看受限设置方法”。
- 无障碍页面保留常驻入口：
  - “无障碍开关灰色？查看受限设置方法”。
- 从系统设置返回后检查无障碍是否真正开启：
  - 未开启且 Android 13+ 时，再显示受限设置帮助；
  - 不再只根据 `startActivity` 是否成功判断。
- 受限设置帮助包含：
  - 设置 → 应用 → 儿童锁屏 → 右上角菜单 → 允许受限制的设置；
  - `adb shell appops set com.kidslock.app ACCESS_RESTRICTED_SETTINGS allow`；
  - `adb shell appops get com.kidslock.app ACCESS_RESTRICTED_SETTINGS`。
- 可辅助读取 `ACCESS_RESTRICTED_SETTINGS` AppOps 状态，但最终以返回后无障碍是否开启为准。

### P0：无障碍提示

- 开启前先提示读取原列表，禁止直接覆盖。
- 开启命令改为在原列表后追加本应用。
- TCL 等设备补充完整类名：
  - `com.kidslock.app/com.kidslock.app.GuardAccessibilityService`。
- 关闭时优先只移除本应用，不再默认清空所有无障碍服务。
- 清空命令只作为兜底，并明确提示会关闭全部无障碍服务。
- 处理空字符串参数在部分 Windows/adb 组合下失效的问题，优先使用 `settings delete`。

### P1：悬浮窗提示

- Android 5：提示悬浮窗是安装时权限，不支持 appops 单独开关。
- Android 6+：显示 `appops set ... SYSTEM_ALERT_WINDOW allow/deny`。
- Android 5 不显示会报 `Unknown operation string` 的命令。

### P1：电池优化提示

- Android 5：提示没有 `deviceidle`，电池优化不适用。
- Android 6+：
  - 移除白名单使用带引号命令：
    ```bash
    adb shell "dumpsys deviceidle whitelist -com.kidslock.app"
    ```
  - 补充 `cmd deviceidle` 备用命令。
  - 验证命令不再只依赖 Windows 的 `findstr`。

### P1：通知使用权提示

- Android 7/9：
  - 开启使用 `settings put secure enabled_notification_listeners`；
  - 关闭使用 `settings delete`；
  - 明确提示没有 `cmd notification`。
- Android 11+：
  - 优先使用 `cmd notification allow_listener`；
  - 关闭使用 `cmd notification disallow_listener`。
- 提醒 `settings put` 会覆盖原通知使用权列表。
- 关闭本应用时不要误删其它监听器。

### P2：AdbHelp 统一生成

当前实现：版本文案用 `values-v23` / `values-v30` / `values-v33` 资源限定符，Java 只负责弹窗；`AdbHelp` 工具类暂不新建，后续如需动态命令再评估。

- 固定标题、说明、注意事项放入 `strings.xml`。
- 动态命令和版本判断放入 `AdbHelp` 工具类：
  - `accessibility(context, disable)`
  - `overlay(context, disable)`
  - `battery(context, disable)`
  - `notificationAccess(context, disable)`
  - `restrictedSettings(context)`
- 不使用大而全的 `Map<String, String>` 命令字典。
- `MainActivity` 只负责弹窗，不自行拼长命令。
- 保持 `../docs/ADB.md`、`AdbHelp` 和 App 提示三者一致。

### P2：Web 服务提示

已完成「设置页显示实际监听状态」：`WebRemoteService.isHttpRunning()` 为真才显示访问地址，否则显示端口被占用/服务未启动。以下为待做项：

- Web 端口占用通知增加可操作入口：
  - 修改端口；
  - 关闭再开启 Web 远程管理；
  - 后续支持自动重试/备用端口。
- 设置页显示实际监听状态，而不是只显示开关状态。

### 验收

- Android 13/14 侧载设备：无障碍入口存在但开关受限时，用户能看到明确指引。
- TCL：无障碍开启不会覆盖系统原有服务。
- 创维 Android 5：悬浮窗和电池优化提示符合系统能力。
- Android 7/9：通知使用权提示不再出现不可用的 `cmd notification`。
- App 提示与 `../docs/ADB.md` 命令一致。
- 不直接修改代码，需确认后再实施。