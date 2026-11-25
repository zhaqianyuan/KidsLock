package com.kidslock.app;

import android.app.admin.DeviceAdminReceiver;

/**
 * 设备管理员接收器（配合 Device Owner / Profile Owner 使用）。
 *
 * 普通安装的应用无法阻止系统卸载；在电脑上执行一次：
 *   adb shell dpm set-device-owner com.kidslock.app/.KidsDeviceAdminReceiver
 * 或（部分设备支持）：
 *   Android 6+：adb shell dpm set-profile-owner --user 0 com.kidslock.app/.KidsDeviceAdminReceiver
 *   Android 5.1：adb shell dpm set-profile-owner com.kidslock.app/.KidsDeviceAdminReceiver 0
 * 设为 owner 后，才能在设置里启用「禁止卸载」。
 *
 * 需要卸载时，先在 App 设置页点「释放管理员」；不要用 dpm remove-active-admin，
 * 该命令要求 Receiver 声明 android:testOnly，本项目 release 包不满足。
 */
public class KidsDeviceAdminReceiver extends DeviceAdminReceiver {
}
