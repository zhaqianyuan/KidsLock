package com.kidslock.app;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Build;
import android.util.Log;

/**
 * 开机 / 直接启动 / 升级 / 修改时间 接收器。
 *
 * 1. 开机：记录时间戳与次数；孩子模式下恢复锁屏，开了「开机自动锁屏」则立即锁屏；
 * 2. LOCKED_BOOT_COMPLETED：FBE 设备解锁前也会到达，只写 device-protected 存储，
 *    用于诊断「开机广播到底有没有到达应用」；
 * 3. 升级（MY_PACKAGE_REPLACED）或修改系统时间：只做状态对齐。
 *
 * 注意：Android 10+ 限制后台启动 Activity，这里的 startActivity 只是「尽力而为」，
 * 真正兜底靠 LockService 的悬浮窗 / 无障碍 / 全屏通知。
 */
public class BootReceiver extends BroadcastReceiver {

    private static final String TAG = "BootReceiver";
    private static final String ACTION_QUICKBOOT = "android.intent.action.QUICKBOOT_POWERON";
    private static final String ACTION_VENDOR_BOOT = "com.android.intent.action.BOOT_COMPLETED";
    private static final String ACTION_LOCKED_BOOT = "android.intent.action.LOCKED_BOOT_COMPLETED";
    private static final String DIRECT_BOOT_PREF = "kids_lock_directboot";

    @Override
    public void onReceive(Context context, Intent intent) {
        String action = intent == null ? null : intent.getAction();
        if (action == null) return;
        Log.i(TAG, "received: " + action);

        // 直接启动（FBE 设备解锁前）：普通 SharedPreferences 可能还不可用
        if (ACTION_LOCKED_BOOT.equals(action)) {
            recordLockedBoot(context);
            return;
        }

        PrefManager pref = new PrefManager(context);

        if (Intent.ACTION_BOOT_COMPLETED.equals(action)
                || ACTION_QUICKBOOT.equals(action)
                || ACTION_VENDOR_BOOT.equals(action)) {
            long now = System.currentTimeMillis();
            pref.setLastBootAt(now);
            pref.incrementBootCount();
            if (pref.getBootTestPendingAt() > 0) {
                // 设置页点过「开机自启测试」：这次真的收到了
                pref.setBootTestOkAt(now);
                pref.setBootTestPendingAt(0);
            }
            handleBoot(context, pref);
        } else if (Intent.ACTION_MY_PACKAGE_REPLACED.equals(action)
                || Intent.ACTION_TIME_CHANGED.equals(action)
                || Intent.ACTION_TIMEZONE_CHANGED.equals(action)) {
            handleReconcile(context, pref);
        }
    }

    private void recordLockedBoot(Context context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N) return;
        try {
            Context dp = context.createDeviceProtectedStorageContext();
            SharedPreferences sp = dp.getSharedPreferences(DIRECT_BOOT_PREF, Context.MODE_PRIVATE);
            sp.edit()
                    .putInt("locked_boot_count", sp.getInt("locked_boot_count", 0) + 1)
                    .putLong("locked_boot_at", System.currentTimeMillis())
                    .apply();
            Log.i(TAG, "locked boot recorded");
        } catch (Exception e) {
            Log.w(TAG, "record locked boot failed", e);
        }
    }

    private void handleBoot(Context context, PrefManager pref) {
        // 家长模式：不弹题，直接返回
        if (!pref.isChildMode()) {
            Log.i(TAG, "Parent mode, no lock on boot");
            return;
        }

        // 重启后单调时钟归零，先按 wall clock 重建计时基准
        pref.rebaseTimerElapsed();

        // 已经处于锁定状态 → 恢复锁屏守护
        if (pref.isLocked()) {
            Log.i(TAG, "Device was locked, restoring lock screen");
            pref.setHomeAliasEnabled(context, true);
            KeepAlive.startService(context, null);
            openLockScreen(context);
            return;
        }

        // 开机自启（孩子模式）→ 立即锁屏，先答题后观看
        if (pref.isAutoStart()) {
            Log.i(TAG, "Child mode auto start, locking now");
            pref.setLocked(true);
            pref.setHomeAliasEnabled(context, true);
            pref.stopTimer();
            KeepAlive.startService(context, null);
            openLockScreen(context);
        } else if (pref.isTimerActive()) {
            // 没开「开机自动锁屏」但有未走完的计时：恢复计时服务
            Log.i(TAG, "Resuming free-window timer after boot");
            KeepAlive.startService(context, null);
        }
    }

    /** 升级 / 改时间后对齐状态：该锁的恢复守护，该计时的恢复计时。 */
    private void handleReconcile(Context context, PrefManager pref) {
        if (!pref.isChildMode()) {
            KeepAlive.cancelWatchdog(context);
            KeepAlive.cancelTimerExpiry(context);
            return;
        }
        if (pref.isLocked() || pref.isTimerActive()) {
            Log.i(TAG, "Reconcile after upgrade/time change");
            KeepAlive.startService(context, null);
        }
        if (pref.isLocked()) {
            openLockScreen(context);
        }
    }

    private void openLockScreen(Context context) {
        try {
            Intent lockIntent = new Intent(context, LockScreenActivity.class);
            lockIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                    | Intent.FLAG_ACTIVITY_CLEAR_TASK
                    | Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS);
            context.startActivity(lockIntent);
        } catch (Exception e) {
            // Android 10+ 无悬浮窗/无障碍时会被系统拦截，服务内的覆盖层/通知会兜底
            Log.w(TAG, "start lock screen failed, service fallback will handle it", e);
        }
    }
}
