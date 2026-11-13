package com.kidslock.app;

import android.app.admin.DeviceAdminReceiver;

/**
 * 设备管理员接收器（配合 Device Owner 使用）。
 *
 * 普通安装的应用无法阻止系统卸载；只有在电脑上执行一次
 *   adb shell dpm set-device-owner com.kidslock.app/.KidsDeviceAdminReceiver
 * 把本应用设为「设备所有者」后，才能在设置里启用「禁止卸载」。
 * 此时电视上无法卸载；需要卸载时先用 adb 移除设备所有者：
 *   adb shell dpm remove-active-admin com.kidslock.app/.KidsDeviceAdminReceiver
 */
public class KidsDeviceAdminReceiver extends DeviceAdminReceiver {
}
