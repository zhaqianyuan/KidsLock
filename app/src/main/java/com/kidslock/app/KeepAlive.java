package com.kidslock.app;

import android.app.AlarmManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.util.Log;

import androidx.core.app.NotificationCompat;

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

    private static final String KEEPALIVE_CHANNEL_ID = "kids_keepalive";
    private static final int KEEPALIVE_NOTIFICATION_ID = 0x4B60;
    private static final int REQ_KEEPALIVE_NOTIFY = 1203;
    /** 同一条失败提醒最多 10 分钟一次，避免看门狗每 5 分钟刷屏。 */
    private static final long START_BLOCKED_NOTIFY_MS = 10 * 60 * 1000L;
    private static volatile long lastStartBlockedAt;

    /** 家长临时解锁（保持孩子模式，进入自由窗口）。 */
    public static final String ACTION_UNLOCK = "com.kidslock.app.ACTION_UNLOCK";
    /** 孩子答对后进入自由观看窗口。 */
    public static final String ACTION_FREE_WINDOW = "com.kidslock.app.ACTION_FREE_WINDOW";
    /** 计时到期闹钟触发。 */
    public static final String ACTION_TIMER_EXPIRED = "com.kidslock.app.ACTION_TIMER_EXPIRED";
    /** 锁屏拉起兜底：由系统闹钟启动 LockService，再由服务启动答题页。 */
    public static final String ACTION_LAUNCH_LOCK = "com.kidslock.app.ACTION_LAUNCH_LOCK";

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
    private static final int REQ_LOCK_LAUNCH = 1203;

    private KeepAlive() {
    }

    /**
     * 启动（或重启）锁屏服务。
     *
     * @return true 表示系统接受了启动请求；false 表示被拦（Android 12+ 后台 FGS 限制等），
     *         此时会补一条可见通知，让家长点一下即可恢复守护（复审 N-04）。
     */
    public static boolean startService(Context context, String action) {
        if (context == null) return false;
        Context ctx = context.getApplicationContext();
        Intent intent = new Intent(ctx, LockService.class);
        if (action != null) intent.setAction(action);
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                ctx.startForegroundService(intent);
            } else {
                ctx.startService(intent);
            }
            return true;
        } catch (Exception e) {
            Log.w(TAG, "startService failed: " + action, e);
            notifyStartBlocked(ctx);
            return false;
        }
    }

    /** 后台启动被系统拒绝时发一条可点击的通知：点击即由用户触发，可绕过 FGS 限制。 */
    private static void notifyStartBlocked(Context context) {
        long now = System.currentTimeMillis();
        if (now - lastStartBlockedAt < START_BLOCKED_NOTIFY_MS) return;
        lastStartBlockedAt = now;
        try {
            NotificationManager nm = (NotificationManager)
                    context.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm == null) return;
            if (Build.VERSION.SDK_INT >= 33
                    && context.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)
                    != android.content.pm.PackageManager.PERMISSION_GRANTED) {
                return;
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                NotificationChannel channel = new NotificationChannel(
                        KEEPALIVE_CHANNEL_ID,
                        context.getString(R.string.keepalive_channel_name),
                        NotificationManager.IMPORTANCE_DEFAULT);
                nm.createNotificationChannel(channel);
            }
            Intent restart = new Intent(context, LockService.class);
            int flags = PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE;
            PendingIntent pending = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                    ? PendingIntent.getForegroundService(context, REQ_KEEPALIVE_NOTIFY, restart, flags)
                    : PendingIntent.getService(context, REQ_KEEPALIVE_NOTIFY, restart, flags);
            Notification n = new NotificationCompat.Builder(context, KEEPALIVE_CHANNEL_ID)
                    .setSmallIcon(android.R.drawable.ic_lock_idle_lock)
                    .setContentTitle(context.getString(R.string.keepalive_failed_title))
                    .setContentText(context.getString(R.string.keepalive_failed_text))
                    .setStyle(new NotificationCompat.BigTextStyle()
                            .bigText(context.getString(R.string.keepalive_failed_text)))
                    .setPriority(NotificationCompat.PRIORITY_DEFAULT)
                    .setAutoCancel(true)
                    .setContentIntent(pending)
                    .build();
            nm.notify(KEEPALIVE_NOTIFICATION_ID, n);
        } catch (Exception e) {
            Log.w(TAG, "notify start blocked failed", e);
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

    public static void armLockLaunch(Context context, long delayMs) {
        if (context == null) return;
        AlarmManager am = (AlarmManager) context.getSystemService(Context.ALARM_SERVICE);
        if (am == null) return;
        long triggerAt = System.currentTimeMillis() + Math.max(100L, delayMs);
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, lockLaunchIntent(context));
            } else {
                am.setExact(AlarmManager.RTC_WAKEUP, triggerAt, lockLaunchIntent(context));
            }
        } catch (Exception e) {
            Log.w(TAG, "armLockLaunch failed", e);
        }
    }

    public static void cancelLockLaunch(Context context) {
        if (context == null) return;
        AlarmManager am = (AlarmManager) context.getSystemService(Context.ALARM_SERVICE);
        if (am == null) return;
        try {
            am.cancel(lockLaunchIntent(context));
        } catch (Exception ignore) {
        }
    }

    private static PendingIntent lockLaunchIntent(Context context) {
        Intent intent = new Intent(context, LockService.class).setAction(ACTION_LAUNCH_LOCK);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) flags |= PendingIntent.FLAG_IMMUTABLE;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            return PendingIntent.getForegroundService(context, REQ_LOCK_LAUNCH, intent, flags);
        }
        return PendingIntent.getService(context, REQ_LOCK_LAUNCH, intent, flags);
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
