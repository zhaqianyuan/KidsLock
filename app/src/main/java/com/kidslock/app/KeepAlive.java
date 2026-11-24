package com.kidslock.app;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.util.Log;

/**
 * 保活 / 自恢复工具。
 *
 * 解决的问题：
 * 1. 服务被系统或电视 ROM 清理后无人拉起 —— 用「心跳 + 闹钟看门狗」定期检查并重启；
 * 2. 计时只在 Handler 里走表，电视待机（CPU 休眠）时不执行 —— 用「到期闹钟」兜底锁屏；
 * 3. 各处零散调用 startForegroundService，异常未捕获 —— 统一入口并兜住异常。
 */
public final class KeepAlive {

    private static final String TAG = "KeepAlive";

    /** 家长临时解锁（保持孩子模式，进入自由窗口）。 */
    public static final String ACTION_UNLOCK = "com.kidslock.app.ACTION_UNLOCK";
    /** 孩子答对后进入自由观看窗口。 */
    public static final String ACTION_FREE_WINDOW = "com.kidslock.app.ACTION_FREE_WINDOW";
    /** 计时到期闹钟触发。 */
    public static final String ACTION_TIMER_EXPIRED = "com.kidslock.app.ACTION_TIMER_EXPIRED";

    /** 看门狗检查间隔：5 分钟。 */
    public static final long WATCHDOG_INTERVAL_MS = 5 * 60 * 1000L;
    /** 服务心跳超过 90 秒未更新，视为 LockService 已被清理。 */
    public static final long SERVICE_HEARTBEAT_STALE_MS = 90 * 1000L;

    public static final int SERVICE_IDLE = 0;
    public static final int SERVICE_RUNNING = 1;
    public static final int SERVICE_STALE = 2;
    public static final int SERVICE_STOPPED = 3;

    private static final int REQ_WATCHDOG = 1201;
    private static final int REQ_TIMER = 1202;

    private KeepAlive() {
    }

    /** 启动（或重启）锁屏服务；被系统拦截时只记录日志，不让调用方崩溃。 */
    public static void startService(Context context, String action) {
        if (context == null) return;
        Context ctx = context.getApplicationContext();
        Intent intent = new Intent(ctx, LockService.class);
        if (action != null) intent.setAction(action);
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                ctx.startForegroundService(intent);
            } else {
                ctx.startService(intent);
            }
        } catch (Exception e) {
            Log.w(TAG, "startService failed: " + action, e);
        }
    }

    /** 当前是否需要常驻：孩子模式 +（已锁屏 或 计时中）。 */
    public static boolean needKeepAlive(PrefManager pref) {
        return pref.isChildMode() && (pref.isLocked() || pref.isTimerActive());
    }

    /** 服务心跳是否新鲜（用来判断 LockService 是否还活着）。 */
    public static boolean isServiceHeartbeatFresh(PrefManager pref) {
        long last = pref.getServiceHeartbeatAt();
        return last > 0 && System.currentTimeMillis() - last < SERVICE_HEARTBEAT_STALE_MS;
    }

    /** 后台服务状态：无需常驻 / 运行中 / 心跳过期 / 无心跳。 */
    public static int serviceState(PrefManager pref) {
        if (!needKeepAlive(pref)) return SERVICE_IDLE;
        long last = pref.getServiceHeartbeatAt();
        if (last <= 0) return SERVICE_STOPPED;
        return System.currentTimeMillis() - last < SERVICE_HEARTBEAT_STALE_MS
                ? SERVICE_RUNNING : SERVICE_STALE;
    }

    // ==================== 看门狗 ====================

    /** 安排下一次看门狗检查。 */
    public static void armWatchdog(Context context) {
        armWatchdog(context, WATCHDOG_INTERVAL_MS);
    }

    public static void armWatchdog(Context context, long delayMs) {
        AlarmManager am = (AlarmManager) context.getSystemService(Context.ALARM_SERVICE);
        if (am == null) return;
        long triggerAt = System.currentTimeMillis() + Math.max(1000L, delayMs);
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, watchdogIntent(context));
            } else {
                am.set(AlarmManager.RTC_WAKEUP, triggerAt, watchdogIntent(context));
            }
        } catch (Exception e) {
            Log.w(TAG, "armWatchdog failed", e);
        }
    }

    public static void cancelWatchdog(Context context) {
        AlarmManager am = (AlarmManager) context.getSystemService(Context.ALARM_SERVICE);
        if (am == null) return;
        try {
            am.cancel(watchdogIntent(context));
        } catch (Exception ignore) {
        }
    }

    private static PendingIntent watchdogIntent(Context context) {
        Intent intent = new Intent(context, WatchdogReceiver.class);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) flags |= PendingIntent.FLAG_IMMUTABLE;
        return PendingIntent.getBroadcast(context, REQ_WATCHDOG, intent, flags);
    }

    // ==================== 计时到期闹钟 ====================

    /**
     * 在计时结束时安排一次「到点锁屏」。
     * 待机（Doze）下 while-idle 闹钟仍会触发，避免电视待机时 Handler 不走表导致不锁屏。
     */
    public static void armTimerExpiry(Context context, long triggerAtWall) {
        if (triggerAtWall <= 0) return;
        AlarmManager am = (AlarmManager) context.getSystemService(Context.ALARM_SERVICE);
        if (am == null) return;
        PendingIntent pi = timerIntent(context);
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                if (am.canScheduleExactAlarms()) {
                    am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtWall, pi);
                } else {
                    // 没有精确闹钟权限时退化为 while-idle 闹钟（仍能在待机时触发）
                    am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtWall, pi);
                }
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtWall, pi);
            } else {
                am.setExact(AlarmManager.RTC_WAKEUP, triggerAtWall, pi);
            }
        } catch (Exception e) {
            Log.w(TAG, "armTimerExpiry failed, fallback to inexact", e);
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                    am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtWall, pi);
                } else {
                    am.set(AlarmManager.RTC_WAKEUP, triggerAtWall, pi);
                }
            } catch (Exception ignore) {
            }
        }
    }

    public static void cancelTimerExpiry(Context context) {
        AlarmManager am = (AlarmManager) context.getSystemService(Context.ALARM_SERVICE);
        if (am == null) return;
        try {
            am.cancel(timerIntent(context));
        } catch (Exception ignore) {
        }
    }

    private static PendingIntent timerIntent(Context context) {
        Intent intent = new Intent(context, LockService.class).setAction(ACTION_TIMER_EXPIRED);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) flags |= PendingIntent.FLAG_IMMUTABLE;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            return PendingIntent.getForegroundService(context, REQ_TIMER, intent, flags);
        }
        return PendingIntent.getService(context, REQ_TIMER, intent, flags);
    }
}
