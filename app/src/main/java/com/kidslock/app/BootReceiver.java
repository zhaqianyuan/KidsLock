package com.kidslock.app;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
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
    private static final String ACTION_USER_UNLOCKED = "android.intent.action.USER_UNLOCKED";
    /** 本机升级后延迟拉起 Web 服务，避免 MY_PACKAGE_REPLACED 单次启动失败。 */
    static final String ACTION_POST_UPDATE_RESTART = "com.kidslock.app.POST_UPDATE_RESTART";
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

        // FBE 设备：解锁前不能读 credential encrypted 存储；解锁后补启动服务和锁屏。
        if (ACTION_USER_UNLOCKED.equals(action)) {
            if (isUserLocked(context)) return;
            PrefManager pref = new PrefManager(context);
            DeviceHeartbeat.start(context);
        UpdateManager.cleanupStaleFiles(context);
        UpdateManager.recordStartupVersion(context);
        UpdateManager.checkPending(context);
            handleBoot(context, pref);
            return;
        }

        // 用户还没解锁时读不到 credential 加密的 SharedPreferences，
        // 直接返回，等解锁后由桌面/服务处理，避免 receiver 崩溃。
        if (isUserLocked(context)) {
            recordLockedBoot(context);
            Log.i(TAG, "user locked, defer handling: " + action);
            return;
        }

        PrefManager pref = new PrefManager(context);
        DeviceHeartbeat.start(context);
        UpdateManager.cleanupStaleFiles(context);
        UpdateManager.recordStartupVersion(context);
        UpdateManager.checkPending(context);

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
        } else if (Intent.ACTION_MY_PACKAGE_REPLACED.equals(action)) {
            // 覆盖安装新版本时，系统可能会清除「默认桌面」的选择。
            // 若桌面模式还开着但已经不是默认桌面，下次开机就会弹「选择主界面应用」，
            // 这里直接关掉桌面模式（只留原桌面），用户重新开启并选择即可。
            if (pref.isHomeModeEnabled() && !isDefaultHome(context)) {
                pref.setHomeModeEnabled(false);
                Log.i(TAG, "default home lost after upgrade, desktop mode disabled");
            }
            handleReconcile(context, pref);
        } else if (ACTION_POST_UPDATE_RESTART.equals(action)) {
            handleReconcile(context, pref);
        } else if (Intent.ACTION_TIME_CHANGED.equals(action)
                || Intent.ACTION_TIMEZONE_CHANGED.equals(action)) {
            handleReconcile(context, pref);
        }
    }

    /** 当前默认桌面是否为本应用。 */
    private boolean isDefaultHome(Context context) {
        try {
            Intent home = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME);
            ResolveInfo info = context.getPackageManager()
                    .resolveActivity(home, PackageManager.MATCH_DEFAULT_ONLY);
            return info != null && info.activityInfo != null
                    && context.getPackageName().equals(info.activityInfo.packageName);
        } catch (Exception e) {
            return false;
        }
    }

    /** 设备是否还没解锁（FBE）。解锁前 credential 加密存储不可用。 */
    private boolean isUserLocked(Context context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N) return false;
        try {
            android.os.UserManager um =
                    (android.os.UserManager) context.getSystemService(Context.USER_SERVICE);
            return um != null && !um.isUserUnlocked();
        } catch (Exception e) {
            return false;
        }
    }

    private void recordLockedBoot(Context context) {        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N) return;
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
        // 开机恢复 Web 远程管理（家长/孩子模式都要可用）
        if (pref.isWebRemoteEnabled()) {
            startWebService(context);
        }

        // 家长模式/家长时段：不弹题；重启前锁着也要清掉残留锁状态，不恢复锁屏（D-44）
        if (!pref.isChildMode()) {
            Log.i(TAG, "Parent mode, no lock on boot");
            pref.setLocked(false);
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
        if (pref.isWebRemoteEnabled()) {
            startWebService(context);
        }
        if (!pref.isChildMode()) {
            pref.setLocked(false);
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

    private void startWebService(Context context) {
        try {
            Intent intent = new Intent(context, WebRemoteService.class);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent);
            } else {
                context.startService(intent);
            }
        } catch (Exception e) {
            Log.w(TAG, "start web service failed", e);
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
