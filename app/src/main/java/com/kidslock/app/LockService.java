package com.kidslock.app;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;

import java.util.Set;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.PixelFormat;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.provider.Settings;
import android.util.Log;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.LayoutInflater;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.FrameLayout;

import androidx.core.app.NotificationCompat;

/**
 * 前台服务，三种工作：
 * 1. 计时模式：每秒检查观看时长，到时间触发锁屏。
 * 2. 锁屏守护模式：检测锁屏状态，必要时拉起 LockScreenActivity。
 * 3. 悬浮窗覆盖层：锁屏时覆盖桌面，拦截孩子操作，引导回到锁屏界面。
 *
 * 保活相关（v1.0.5）：
 * - 计时期间持有 PARTIAL_WAKE_LOCK，避免电视待机时 Handler 不走表；
 * - 同时在计时结束时安排 AlarmManager 闹钟，待机/被清理后也能准点锁屏；
 * - 每 5 分钟安排一次心跳看门狗，服务被 ROM 清理后由 WatchdogReceiver 拉起；
 * - 无法使用悬浮窗/无障碍时，用全屏 Intent 通知兜底把答题界面弹出来。
 */
public class LockService extends Service {

    private static final String TAG = "LockService";
    private static final String CHANNEL_ID = "kids_lock_timer";
    private static final String CHANNEL_ALERT_ID = "kids_lock_alert";
    public static final String ACTION_LOCK_NOW = "com.kidslock.app.action.LOCK_NOW";
    private static final int NOTIFICATION_ID = 1001;
    private static final int ALERT_NOTIFICATION_ID = 1002;

    /** 心跳写入最小间隔，避免每秒都写 SharedPreferences。 */
    private static final long HEARTBEAT_WRITE_INTERVAL_MS = 5_000L;
    /** 锁屏守护轮询间隔（用自身可见性判断，不再依赖 getRunningTasks）。 */
    private static final long WATCHDOG_TICK_MS = 2_000L;
    /** 单次观看增量上限：时钟跳变/服务重启时丢弃异常 delta，避免把 epoch 秒写入统计。 */
    private static final long MAX_TICK_DELTA_SECONDS = 300L;

    private PrefManager pref;
    private Handler handler;
    private Runnable tickRunnable;
    private Runnable watchdogRunnable;
    private PowerManager.WakeLock wakeLock;
    private long lastHeartbeatWrite;
    private long lastAlertAt;
    private int tickCount;
    /** 上次统计每日自由观看时长的时间点。 */
    private long lastWatchTickAt;
    /** 当前默认桌面包名缓存，用于排除桌面停留时间。 */
    private String homePackage = "";
    private long homePackageCheckedAt;
    /** 锁屏界面重试：开机/到点时若系统拦截后台启动，持续重试一段时间。 */
    private int lockUiAttempts;
    private static final int MAX_LOCK_UI_ATTEMPTS = 24;
    /** 上次常驻通知文案，用于去重。 */
    private String lastNotificationText;
    /** 静默尝试的截止时间；到点仍没显示才升级到通知兜底（D-17）。 */
    private long lockEscalateAt;
    private boolean lockStartAttemptPending;
    private static final long LOCK_START_VERIFY_MS = 2000L;

    private WindowManager windowManager;
    private View overlayView;
    /** 覆盖层是否真的被 WindowManager 接受；系统拒绝时 addView 可能不抛异常。 */
    private boolean overlayAttached;
    /** 覆盖层被系统拒绝后的冷却时间，避免每 2 秒重复 addView。 */
    private long overlayRetryAt;
    private long accessibilityFallbackAt;
    private int accessibilityFallbackAttempts;
    private boolean accessibilityFirstAttempted;
    /** 最近一次远程/答题解锁进入自由观看的时间，日程 tick 用其避免立刻重锁。 */
    private long lastFreeWindowAt;
    private static final long OVERLAY_RETRY_MS = 15_000L;
    private static final long ACCESSIBILITY_FALLBACK_COOLDOWN_MS = 1_500L;
    private static final int MAX_ACCESSIBILITY_FALLBACKS = 4;
    /** 静默尝试多久仍没显示，才升级到通知兜底（D-17）。 */
    private static final long LOCK_ESCALATE_MS = 1500L;
    /** 无障碍优先时，等待 Activity 到前台的窗口；超时后回到悬浮层/通知。 */
    private static final long ACCESSIBILITY_FIRST_TIMEOUT_MS = 1200L;

    /** 当前服务实例（同进程），用于锁屏界面主动收起覆盖层。 */
    private static LockService sInstance;
    /** 锁屏答题界面是否在前台：在前台时不再叠加覆盖层，避免挡住答题界面。 */
    private static volatile boolean lockScreenVisible;

    /**
     * 由 LockScreenActivity 的 onResume/onPause 调用：标记答题界面是否在前台，
     * 在前台时主动收起已显示的覆盖层。
     */
    public static void hideOverlayForPrompt() {
        LockService service = sInstance;
        if (service != null) service.hideOverlay();
    }

    public static void setLockScreenVisible(boolean visible) {
        lockScreenVisible = visible;
        LockService service = sInstance;
        if (visible) {
            if (service != null) {
                service.lockStartAttemptPending = false;
                        service.hideOverlay();
                service.overlayRetryAt = 0;
                service.accessibilityFallbackAt = 0;
                service.accessibilityFallbackAttempts = 0;
                service.accessibilityFirstAttempted = false;
                service.handler.removeCallbacks(service.accessibilityFirstTimeoutRunnable);
                if (service.pref != null && service.pref.isLocked()) {
                    // Activity 确实到了前台，诊断状态必须从 overlay 切到 activity。
                    service.pref.setLastLockSurface("activity");
                    service.pref.setLastLockShown(true);
                    service.pref.setLastLockError("");
                }
            }
        }
    }

    /**
     * 是否有锁屏 UI 真正可见（答题页在前台，或悬浮层已挂载）。
     * 无障碍只在此时消费 HOME，避免锁屏失败时把用户困在当前应用。
     */
    public static boolean isLockUiActive() {
        LockService service = sInstance;
        return lockScreenVisible || (service != null && service.overlayAttached);
    }

    @Override
    public void onCreate() {
        super.onCreate();
        sInstance = this;
        pref = new PrefManager(this);
        handler = new Handler(Looper.getMainLooper());
        windowManager = (WindowManager) getSystemService(Context.WINDOW_SERVICE);
        createNotificationChannels();
        Log.i(TAG, "LockService created");
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        // 任何一次服务启动都补启心跳：进程重启后心跳线程不会自己回来
        DeviceHeartbeat.start(this);
        try {
            startForeground(NOTIFICATION_ID, buildNotification());
        } catch (Exception e) {
            // 通知被关闭或 ROM 限制时不要让服务启动直接抛异常
            Log.w(TAG, "startForeground failed", e);
        }

        String action = intent == null ? null : intent.getAction();

        // 孩子答对/远程解锁：先在日程早退之前收掉覆盖层，否则日程 tick 会看到旧 UI 又锁回去。
        if (KeepAlive.ACTION_FREE_WINDOW.equals(action)) {
            hideOverlay();
            stopLockAlert();
            cancelLockUiRetries();
            lastFreeWindowAt = System.currentTimeMillis();
        }

        // 日程模式：即使当前是家长时段，服务也要保持运行以等待下一个时段边界
        if (pref.isScheduleMode()) {
            startScheduleTicking();
            return START_STICKY;
        }

        if (ACTION_LOCK_NOW.equals(action)) {
            if (pref.isChildMode()) {
                triggerLock();
                return START_STICKY;
            }
            // 家长模式不需要锁屏服务：和下面的通用分支共用同一套清理（复审 R-14）
            stopEverything();
            return START_NOT_STICKY;
        }

        // 家长临时解锁：停计时、收覆盖层、停服务
        if (KeepAlive.ACTION_UNLOCK.equals(action)) {
            Log.i(TAG, "ACTION_UNLOCK received");
            unlockAndStop();
            return START_NOT_STICKY;
        }

        // 家长模式不参与锁屏：清理可能残留的锁定/计时状态并退出
        if (!pref.isChildMode()) {
            Log.i(TAG, "Parent mode, service stopping");
            pref.setLocked(false);
            pref.stopTimer();
            stopEverything();
            return START_NOT_STICKY;
        }

        touchHeartbeat(true);

        // 计时到期闹钟：正常走向 triggerLock；家长答题暂停/已解锁时忽略
        if (KeepAlive.ACTION_TIMER_EXPIRED.equals(action)
                && !pref.isLocked() && pref.isTimerActive()
                && !pref.isTimerPaused()) {
            // 暂停/恢复后旧闹钟可能按旧时间触发：没真正到期就重排，别提前锁屏（复审 N-29）
            if (!pref.isTimerExpired()) {
                Log.i(TAG, "Timer alarm fired early, re-arming");
                KeepAlive.armTimerExpiry(this, pref.getTimerEndTime());
                return START_STICKY;
            }
            Log.i(TAG, "Timer expired alarm fired");
            if (skipIntervalLockAndRestart()) return START_STICKY;
            triggerLock();
            return START_STICKY;
        }

        // 已锁屏 → 进入锁屏守护模式
        if (pref.isLocked()) {
            Log.i(TAG, "Device locked, starting lock watchdog");
            KeepAlive.armWatchdog(this);
            startWatchdog();
            beginLockUi();
            return START_STICKY;
        }

        // 计时器未激活 → 停止服务
        if (!pref.isTimerActive()) {
            Log.i(TAG, "Timer not active, stopping service");
            stopLockAlert();
            KeepAlive.cancelTimerExpiry(this);
            KeepAlive.cancelWatchdog(this);
            releaseWakeLock();
            stopForeground(true);
            stopSelf();
            return START_NOT_STICKY;
        }

        // 如果已经超时，直接锁屏
        if (pref.isTimerExpired()) {
            Log.i(TAG, "Timer expired, locking now");
            if (skipIntervalLockAndRestart()) return START_STICKY;
            triggerLock();
            return START_STICKY;
        }

        // 开始计时循环
        startTicking();
        return START_STICKY;
    }

    /**
     * 间隔锁屏模式判断：全局关或前台在白名单内时跳过本次间隔锁屏。
     * 只影响「间隔锁屏」；每日限时、观看统计、奖励时长、应用/关键词限制都不受影响。
     */
    private boolean skipIntervalLockAndRestart() {
        String mode = pref.getIntervalLockMode();
        boolean skip;
        if (PrefManager.INTERVAL_MODE_OFF.equals(mode)) {
            skip = true;
        } else if (PrefManager.INTERVAL_MODE_WHITELIST.equals(mode)) {
            String fg = pref.getForegroundPackage();
            Set<String> whitelist = pref.getIntervalLockWhitelist();
            skip = fg != null && !fg.isEmpty() && !whitelist.isEmpty() && whitelist.contains(fg);
        } else {
            skip = false;
        }
        if (!skip) return false;
        Log.i(TAG, "Interval lock skipped by mode: " + mode);
        pref.startTimer(pref.getIntervalMinutes());
        KeepAlive.armTimerExpiry(this, pref.getTimerEndTime());
        return true;
    }

    /** 家长模式的统一收尾：闹钟、唤醒锁、覆盖层、通知、服务本身一次清干净。 */
    private void stopEverything() {
        stopScheduleTicking();
        hideOverlay();
        stopLockAlert();
        cancelLockUiRetries();
        releaseWakeLock();
        KeepAlive.cancelTimerExpiry(this);
        KeepAlive.cancelWatchdog(this);
        stopForeground(true);
        stopSelf();
    }

    // ==================== 日程模式 ====================

    private Runnable scheduleRunnable;

    private void stopScheduleTicking() {
        if (scheduleRunnable != null) {
            handler.removeCallbacks(scheduleRunnable);
            scheduleRunnable = null;
        }
    }

    private void startScheduleTicking() {
        stopScheduleTicking();
        scheduleRunnable = new Runnable() {
            @Override
            public void run() {
                tickSchedule();
            }
        };
        // 日程模式可能在孩子时段内启动/重启：首 tick 前先建立基准，
        // 否则 lastWatchTickAt=0 会把当前 epoch 秒当成观看增量（2026-12-04 事故）。
        lastWatchTickAt = System.currentTimeMillis();
        handler.post(scheduleRunnable);
    }

    /** 日程模式：按当前有效模式启动/释放孩子锁屏，不重置每日已用时长。 */
    private void tickSchedule() {
        if (!pref.isScheduleMode()) {
            stopScheduleTicking();
            if (pref.isChildMode()) {
                // Dashboard / 设置页已切回孩子模式：保留服务，交给 onStartCommand 的锁屏链路。
                if (pref.isLocked()) {
                    Log.i(TAG, "schedule left, keep child lock ui");
                    startWatchdog();
                    return;
                }
                stopEverything();
                return;
            }
            // 切到家长模式：释放日程锁屏后再停止服务。
            releaseScheduleParent();
            stopEverything();
            return;
        }
        boolean child = pref.isChildMode();
        String lastScheduleMode = pref.getLastScheduleEffectiveMode();
        if (child && PrefManager.MODE_PARENT.equals(lastScheduleMode)) {
            pref.setLastScheduleEffectiveMode(PrefManager.MODE_CHILD);
            if (!pref.isLocked()) {
                Log.i(TAG, "schedule entered child period, send parent notice");
                PromptManager.showMessage(this, getString(R.string.schedule_child_notice));
            }
        } else if (!child && !PrefManager.MODE_PARENT.equals(lastScheduleMode)) {
            pref.setLastScheduleEffectiveMode(PrefManager.MODE_PARENT);
        } else if (lastScheduleMode.isEmpty()) {
            pref.setLastScheduleEffectiveMode(child ? PrefManager.MODE_CHILD : PrefManager.MODE_PARENT);
        }
        if (child && !pref.isLocked() && isLockUiActive()
                && !pref.isTimerActive()
                && System.currentTimeMillis() - lastFreeWindowAt > 3_000L) {
            // 刚切日程/模式竞态下可能只清了 locked，旧答题页或悬浮层还在：
            // 孩子时段应当保持锁屏，先把状态校正回来，避免“状态自由观看、界面仍锁着”。
            Log.i(TAG, "schedule child with stale lock ui, restoring locked");
            pref.setLocked(true);
        }
        if (child) {
            if (pref.isLocked()) {
                startWatchdog();
                // 日程孩子时段也走统一入口，遵守“无障碍优先 -> 悬浮层 -> 通知”。
                attemptLockUi();
            } else if (pref.isDailyLimitReached()) {
                pref.clearReward();
                triggerLock();
                return;
            } else {
                if (!pref.isTimerActive()) {
                    pref.startTimer(pref.getIntervalMinutes());
                    KeepAlive.armTimerExpiry(this, pref.getTimerEndTime());
                }
                if (pref.isTimerExpired()) {
                    if (!skipIntervalLockAndRestart()) triggerLock();
                    return;
                }
                long now = System.currentTimeMillis();
                if (lastWatchTickAt <= 0) {
                    // 服务刚启动/切换时段：只建立基准，不把开机以来的时间算成观看时长
                    lastWatchTickAt = now;
                } else {
                    if (shouldCountDailyWatch()) {
                        long deltaSec = (now - lastWatchTickAt) / 1000;
                        if (deltaSec > 0 && deltaSec <= MAX_TICK_DELTA_SECONDS) {
                            pref.addDailyWatchSeconds(deltaSec);
                            // D-43：奖励只在观看时扣减；暂停/关机期间不扣
                            pref.consumeReward();
                        } else if (deltaSec > MAX_TICK_DELTA_SECONDS) {
                            Log.w(TAG, "skip abnormal schedule delta: " + deltaSec);
                        }
                    }
                    lastWatchTickAt = now;
                }
                touchHeartbeat(false);
                updateNotification();
            }
        } else {
            releaseScheduleParent();
            lastWatchTickAt = System.currentTimeMillis();
        }
        handler.postDelayed(scheduleRunnable, child ? 1000 : 3000);
    }

    /** 家长时段：关闭孩子锁屏，但保留当天已用时长。 */
    private void releaseScheduleParent() {
        if (pref.isLocked()) {
            pref.setLocked(false);
            pref.setHomeAliasEnabled(this, false);
        }
        // 即使 locked 已被外部清掉，也要收掉可能残留的旧锁屏界面。
        hideOverlay();
        stopLockAlert();
        cancelLockUiRetries();
        releaseWakeLock();
        KeepAlive.cancelTimerExpiry(this);
        KeepAlive.cancelWatchdog(this);
        LockScreenActivity.finishForScheduleParent();
        pref.stopTimer();
    }

    // ==================== 计时模式 ====================

    private void startTicking() {
        // 切换到计时（自由窗口）模式时，先停掉锁屏守护
        if (watchdogRunnable != null) {
            handler.removeCallbacks(watchdogRunnable);
            watchdogRunnable = null;
        }
        if (tickRunnable != null) {
            handler.removeCallbacks(tickRunnable);
        }

        touchHeartbeat(true);
        acquireTimerWakeLock();
        lastWatchTickAt = System.currentTimeMillis();
        // 启动快照：用于核对「这次运行开始时，今日已经用了多少」
        pref.recordServiceStart(pref.getDailyUsedSeconds());
        KeepAlive.armTimerExpiry(this, pref.getTimerEndTime());
        KeepAlive.armWatchdog(this);
        stopLockAlert();

        tickRunnable = new Runnable() {
            @Override
            public void run() {
                if (pref.isLocked()) {
                    // 已被锁屏接管，切换为守护模式
                    startWatchdog();
                    showOverlayIfPermitted();
                    scheduleEscalation();
                    return;
                }
                if (pref.isTimerExpired()) {
                    if (skipIntervalLockAndRestart()) return;
                    triggerLock();
                    return;
                }
                // 每日自由观看总时长统计（桌面/设置页/待机/主动答题暂停均不计）
                long now = System.currentTimeMillis();
                if (lastWatchTickAt <= 0) {
                    lastWatchTickAt = now;
                } else {
                    if (shouldCountDailyWatch()) {
                        long deltaSec = (now - lastWatchTickAt) / 1000;
                        if (deltaSec > 0 && deltaSec <= MAX_TICK_DELTA_SECONDS) {
                            pref.addDailyWatchSeconds(deltaSec);
                            // D-43：奖励只在观看时扣减；暂停/关机期间不扣
                            pref.consumeReward();
                        } else if (deltaSec > MAX_TICK_DELTA_SECONDS) {
                            Log.w(TAG, "skip abnormal tick delta: " + deltaSec);
                        }
                    }
                    lastWatchTickAt = now;
                }
                // 达到每日上限：立即锁屏答题
                if (pref.isChildMode() && pref.isDailyLimitReached()) {
                    Log.i(TAG, "Daily free watch limit reached, locking");
                    pref.clearReward();
                    triggerLock();
                    return;
                }
                touchHeartbeat(false);
                tickCount++;
                // 每 30 秒按最新结束时间刷新一次到期闹钟（暂停期间不排，避免把闹钟设到过去时刻）
                if (tickCount % 30 == 0 && !pref.isTimerPaused()) {
                    KeepAlive.armTimerExpiry(LockService.this, pref.getTimerEndTime());
                }
                // 每 60 秒续一次唤醒锁：锁超时可能只有 120 秒，5 分钟续期会中途失效（复审 N-30）
                if (tickCount % 60 == 0) {
                    acquireTimerWakeLock();
                    // 最后活动快照：每分钟一次，断电后也能看出关机前的大致用量
                    pref.recordServiceLastAlive(pref.getDailyUsedSeconds());
                }
                // 更新通知
                updateNotification();
                // 每秒检查
                handler.postDelayed(this, 1000);
            }
        };
        handler.post(tickRunnable);
    }

    /** 是否应把当前这一秒计入每日自由观看时长。 */
    private boolean shouldCountDailyWatch() {
        if (!pref.isChildMode() || pref.isTimerPaused()) return false;
        try {
            PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
            if (pm != null && !pm.isInteractive()) return false; // 待机/息屏不计
        } catch (Exception ignore) {
        }
        if (isSettingsForeground()) return false;
        if (isForegroundHome()) return false;
        return true;
    }

    private boolean isSettingsForeground() {
        if (!pref.isSettingsVisible()) return false;
        String fg = pref.getForegroundPackage();
        if (fg == null || fg.isEmpty()) return true; // 无无障碍时信任 Activity 生命周期标志
        if (!getPackageName().equals(fg)) return false;
        String cls = pref.getForegroundClass();
        return cls == null || cls.isEmpty() || cls.endsWith("MainActivity");
    }

    /** 前台是否为当前系统默认桌面（桌面模式开启时可能是本应用）。 */
    private boolean isForegroundHome() {
        String fg = pref.getForegroundPackage();
        if (fg == null || fg.isEmpty()) return false;
        long now = System.currentTimeMillis();
        if (homePackage.isEmpty() || now - homePackageCheckedAt > 10000) {
            homePackageCheckedAt = now;
            homePackage = "";
            try {
                Intent home = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME);
                ResolveInfo ri = getPackageManager().resolveActivity(
                        home, PackageManager.MATCH_DEFAULT_ONLY);
                if (ri != null && ri.activityInfo != null) {
                    homePackage = ri.activityInfo.packageName;
                }
            } catch (Exception ignore) {
            }
        }
        return !homePackage.isEmpty() && homePackage.equals(fg);
    }

    private void triggerLock() {
        // 家长模式不参与锁屏：计时到期也不锁（防止切模式后被残留计时锁住）
        if (!pref.isChildMode()) {
            Log.i(TAG, "Parent mode, skip locking");
            pref.stopTimer();
            stopLockAlert();
            cancelLockUiRetries();
            releaseWakeLock();
            KeepAlive.cancelTimerExpiry(this);
            KeepAlive.cancelWatchdog(this);
            stopForeground(true);
            stopSelf();
            return;
        }
        Log.i(TAG, "Triggering lock screen!");
        pref.setLocked(true);
        pref.setHomeAliasEnabled(this, true);
        pref.stopTimer();
        releaseWakeLock();
        KeepAlive.cancelTimerExpiry(this);
        KeepAlive.armWatchdog(this);

        // 尝试直接拉起锁屏界面；在 Android 10+ 上可能被系统阻止，
        // 因此同时启动悬浮窗/通知兜底，并在 2 分钟内持续重试。
        beginLockUi();

        // 转为锁屏守护模式
        startWatchdog();
    }

    // ==================== 锁屏守护模式 ====================

    private void startWatchdog() {
        if (tickRunnable != null) {
            handler.removeCallbacks(tickRunnable);
            tickRunnable = null;
        }
        if (watchdogRunnable != null) {
            handler.removeCallbacks(watchdogRunnable);
        }
        touchHeartbeat(true);
        KeepAlive.cancelTimerExpiry(this);
        KeepAlive.armWatchdog(this);

        watchdogRunnable = new Runnable() {
            @Override
            public void run() {
                if (!pref.isLocked()) {
                    // 已解锁，守护任务结束
                    Log.i(TAG, "Unlocked, watchdog stopping");
                    hideOverlay();
                    stopLockAlert();
                    cancelLockUiRetries();
                    releaseWakeLock();
                    KeepAlive.cancelWatchdog(LockService.this);
                    stopForeground(true);
                    stopSelf();
                    return;
                }

                touchHeartbeat(false);

                // 用自身记录的前台状态判断，替代已废弃且不可靠的 getRunningTasks()
                if (overlayAttached
                        && (overlayView == null || overlayView.getWindowToken() == null)) {
                    // 覆盖层被系统移除：不要继续标记为已锁屏。
                    overlayAttached = false;
                    pref.setLastLockShown(false);
                    pref.setLastLockSurface("");
                }
                if (!lockScreenVisible && !lockStartAttemptPending) {
                    if (overlayAttached) {
                        // 覆盖层已经真实挂载，锁屏已经生效；不重复叠加 Activity。
                        pref.setLastLockSurface("overlay");
                        pref.setLastLockShown(true);
                    } else if (overlayView == null) {
                        // 覆盖层没挂上（创维会拒绝 TYPE_PHONE），先重新尝试，
                        // 失败后由 verifyOverlay 走无障碍拉起 Activity。
                        showOverlayIfPermitted();
                        if (!canDrawOverlays()) {
                            fallbackToAccessibility();
                        }
                    }
                    // D-17：只有静默尝试超过等待时间后，才升级到通知兜底
                    if (System.currentTimeMillis() >= lockEscalateAt) {
                        showLockAlertIfNeeded();
                    }
                }

                showOverlayIfPermitted();

                handler.postDelayed(this, WATCHDOG_TICK_MS);
            }
        };
        handler.post(watchdogRunnable);
    }

    // ==================== 锁屏界面呈现（含重试） ====================

    /**
     * 记录本次锁屏的呈现方式，并开始尝试显示锁屏界面。
     * Android 10+ 无悬浮窗/无障碍/设备所有者时，后台 startActivity 会被系统拦截，
     * 所以这里在几分钟内持续重试，并同时用常驻通知兜底。
     */
    private void beginLockUi() {
        cancelLockUiRetries();
        lockStartAttemptPending = false;
        overlayAttached = false;
        overlayRetryAt = 0;
        accessibilityFallbackAt = 0;
        accessibilityFallbackAttempts = 0;
        accessibilityFirstAttempted = false;
        lastFreeWindowAt = 0;
        handler.removeCallbacks(accessibilityFirstTimeoutRunnable);
        pref.setLastLockAt(System.currentTimeMillis());
        lockEscalateAt = System.currentTimeMillis() + LOCK_ESCALATE_MS;
        pref.setLastLockSurface("");
        pref.setLastLockShown(false);
        pref.setLastLockError("");
        attemptLockUi();
    }

    private void attemptLockUi() {
        if (!pref.isLocked() || !pref.isChildMode()) return;
        if (lockScreenVisible || lockStartAttemptPending) return;

        // T1 等设备：无障碍启动 Activity 通常比后台 Service 直接启动更稳。
        // 只在每轮锁屏第一次尝试，失败/超时后交给悬浮层+通知兜底，避免反复拉起。
        if (isAccessibilityEnabled() && !accessibilityFirstAttempted) {
            accessibilityFirstAttempted = true;
            if (fallbackToAccessibility()) {
                Log.i(TAG, "accessibility first, waiting for activity");
                handler.removeCallbacks(accessibilityFirstTimeoutRunnable);
                handler.postDelayed(accessibilityFirstTimeoutRunnable, ACCESSIBILITY_FIRST_TIMEOUT_MS);
                return;
            }
            Log.i(TAG, "accessibility first unavailable, fallback to overlay/activity");
        }

        showOverlayOrActivity();
    }

    private void showOverlayOrActivity() {
        if (canDrawOverlays()) {
            // 有悬浮窗：覆盖层会在 400ms 后自动拉起答题界面，不需要反复 startActivity
            showOverlayIfPermitted();
            if (overlayView != null || overlayAttached) return;
            // 覆盖层立刻就没建起来（例如 addView 抛异常）：不要再 return，
            // 直接走下面的 Activity + 通知兜底，否则会出现「已锁定但没有任何界面」。
            Log.w(TAG, "overlay not created, fallback to activity + alert");
        }

        // 无悬浮窗：无障碍/设备所有者可后台启动 Activity；否则会被系统拦截，
        // 同时发一条常驻通知兜底，提示点开答题界面。
        startLockScreenActivity();
        scheduleEscalation();

        if (lockUiAttempts < MAX_LOCK_UI_ATTEMPTS) {
            lockUiAttempts++;
            long delay = lockUiAttempts <= 6 ? 5_000L : 15_000L;
            handler.postDelayed(lockUiRetryRunnable, delay);
        } else {
            // 重试窗口用尽仍未显示：标记失败，设置页会提示需要悬浮窗/无障碍
            pref.setLastLockShown(false);
        }
    }

    private final Runnable accessibilityFirstTimeoutRunnable = new Runnable() {
        @Override
        public void run() {
            if (!pref.isLocked() || lockScreenVisible) return;
            Log.i(TAG, "accessibility first timeout, fallback to overlay/activity");
            lockStartAttemptPending = false;
            handler.removeCallbacks(lockStartVerifyRunnable);
            showOverlayOrActivity();
        }
    };

    private void cancelLockUiRetries() {
        lockUiAttempts = 0;
        accessibilityFirstAttempted = false;
        if (handler != null) {
            handler.removeCallbacks(lockUiRetryRunnable);
            handler.removeCallbacks(accessibilityFirstTimeoutRunnable);
        }
    }

    private final Runnable lockUiRetryRunnable = new Runnable() {
        @Override
        public void run() {
            attemptLockUi();
        }
    };

    /** 设备所有者（Device Owner）可以绕过 Android 10+ 的后台启动限制。 */
    private boolean isDeviceOwner() {
        try {
            android.app.admin.DevicePolicyManager dpm =
                    (android.app.admin.DevicePolicyManager) getSystemService(Context.DEVICE_POLICY_SERVICE);
            return dpm != null && dpm.isDeviceOwnerApp(getPackageName());
        } catch (Exception e) {
            return false;
        }
    }

    // ==================== 悬浮窗覆盖层 ====================

    private boolean canDrawOverlays() {
        return OverlayState.isAllowed(this);
    }

    /**
     * 显示全屏悬浮窗覆盖层。锁屏状态下只要权限已开就一直显示，
     * 拦截孩子的所有触摸/按键操作，引导回到锁屏界面。
     */
    /**
     * 提示页最终没拉起来时，让锁屏覆盖层立刻恢复，
     * 避免「覆盖层被收起、锁屏页又没出现」的空窗（D-17 第二阶段 A 档）。
     */
    public static void restoreLockUiIfLocked(Context context) {
        try {
            LockService svc = sInstance;
            if (svc == null || svc.handler == null) {
                if (context != null) KeepAlive.startService(context.getApplicationContext(), null);
                return;
            }
            svc.handler.post(() -> {
                if (svc.pref != null && svc.pref.isLocked() && !lockScreenVisible) {
                    svc.showOverlayIfPermitted();
                }
            });
        } catch (Exception ignore) {
        }
    }

    private void showOverlayIfPermitted() {
        if (lockScreenVisible || lockStartAttemptPending) {
            // 答题界面在前台，不要用覆盖层盖住它
            return;
        }
        if (!canDrawOverlays()) {
            Log.d(TAG, "Overlay permission not granted, skip overlay");
            return;
        }
        if (SystemClock.uptimeMillis() < overlayRetryAt) {
            return;
        }
        if (overlayView != null) {
            // 已添加或等待 verifyOverlay，避免重复 addView
            return;
        }

        try {
            final View view = new LockOverlayView(this);
            overlayView = view;
            WindowManager.LayoutParams params = new WindowManager.LayoutParams(
                    WindowManager.LayoutParams.MATCH_PARENT,
                    WindowManager.LayoutParams.MATCH_PARENT,
                    Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                            ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                            : WindowManager.LayoutParams.TYPE_PHONE,
                    // 悬浮窗可聚焦，拦截 TV 遥控器焦点
                    WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
                            | WindowManager.LayoutParams.FLAG_DIM_BEHIND
                            | WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
                    PixelFormat.TRANSLUCENT
            );
            params.gravity = Gravity.TOP | Gravity.START;
            params.dimAmount = 0.7f;
            windowManager.addView(view, params);
            // addView 成功返回不代表系统真的接受：创维 sky_dialog 会拒绝
            // 后台进程的 TYPE_PHONE，且不抛异常。延迟校验 WindowToken。
            handler.postDelayed(() -> verifyOverlay(view), 250L);
        } catch (Exception e) {
            overlayView = null;
            overlayAttached = false;
            pref.setLastLockError("overlay_exception");
            pref.setLastLockSurface("");
            pref.setLastLockShown(false);
            overlayRetryAt = SystemClock.uptimeMillis() + OVERLAY_RETRY_MS;
            Log.e(TAG, "Failed to show overlay", e);
            fallbackToAccessibility();
        }
    }

    /** 校验覆盖层是否真的被 WindowManager 接受。 */
    private void verifyOverlay(View view) {
        if (overlayView != view || !pref.isLocked()) return;

        boolean attached = view.getWindowToken() != null && view.isAttachedToWindow();
        if (!attached) {
            Log.w(TAG, "Overlay addView was rejected by system");
            pref.setLastLockError("overlay_denied");
            pref.setLastLockSurface("");
            pref.setLastLockShown(false);
            overlayRetryAt = SystemClock.uptimeMillis() + OVERLAY_RETRY_MS;
            hideOverlay();
            // 覆盖层被系统静默拒绝：不能只等无障碍，必须同时尝试 Activity 与通知兜底，
            // 否则「有悬浮窗权限但 addView 不生效」的机型会完全没有锁屏界面（复审 N-01）。
            startLockScreenActivity();
            scheduleEscalation();
            fallbackToAccessibility();
            return;
        }

        overlayAttached = true;
        pref.setLastLockError("");
        pref.setLastLockSurface("overlay");
        pref.setLastLockShown(true);
        Log.i(TAG, "Overlay shown and attached");

        // 覆盖层只作兜底：短暂显示后自动打开答题界面，避免停在"电视已锁定"无法操作
        if (!lockScreenVisible && !lockStartAttemptPending) {
            view.postDelayed(() -> {
                if (overlayView == view && !lockScreenVisible && !lockStartAttemptPending) {
                    startLockScreenActivity();
                }
            }, 400);
        }
    }

    /**
     * 覆盖层被系统拒绝后，用无障碍服务拉起 LockScreenActivity。
     * 同进程静态调用，不依赖普通后台 startActivity 是否被 ROM 放行。
     */
    private boolean fallbackToAccessibility() {
        if (lockScreenVisible || !pref.isLocked()) return false;
        long now = SystemClock.uptimeMillis();
        if (now - accessibilityFallbackAt < ACCESSIBILITY_FALLBACK_COOLDOWN_MS) return false;
        accessibilityFallbackAt = now;

        if (accessibilityFallbackAttempts >= MAX_ACCESSIBILITY_FALLBACKS) {
            pref.setLastLockError("activity_unavailable");
            showLockAlertIfNeeded();
            return false;
        }
        accessibilityFallbackAttempts++;

        boolean requested = GuardAccessibilityService.requestLockScreen();
        Log.i(TAG, "Accessibility lock request: " + requested);
        if (!requested) {
            pref.setLastLockError("accessibility_unavailable");
            showLockAlertIfNeeded();
            return false;
        }

        lockStartAttemptPending = true;
        handler.removeCallbacks(lockStartVerifyRunnable);
        handler.postDelayed(lockStartVerifyRunnable, LOCK_START_VERIFY_MS);
        return true;
    }

    public void hideOverlay() {
        overlayAttached = false;
        if (overlayView != null && windowManager != null) {
            try {
                windowManager.removeView(overlayView);
            } catch (Exception e) {
                Log.e(TAG, "Failed to remove overlay", e);
            }
            overlayView = null;
        }
    }

    /**
     * 从悬浮窗点击/按键等用户交互场景启动锁屏 Activity。
     */
    private void startLockScreenActivity() {
        // 不先移除覆盖层：Activity 成功进入 onResume 时由 setLockScreenVisible 收起；
        // 启动失败时覆盖层保持原样，避免“消失后再次出现”的二次悬浮层。
        lockStartAttemptPending = true;
        Intent lockIntent = new Intent(this, LockScreenActivity.class);
        lockIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        try {
            startActivity(lockIntent);
        } catch (Exception e) {
            Log.e(TAG, "Start LockScreenActivity failed", e);
        }
        handler.removeCallbacks(lockStartVerifyRunnable);
        handler.postDelayed(lockStartVerifyRunnable, LOCK_START_VERIFY_MS);
    }

    private final Runnable lockStartVerifyRunnable = new Runnable() {
        @Override
        public void run() {
            if (!lockStartAttemptPending) return;
            lockStartAttemptPending = false;
            if (lockScreenVisible || !pref.isLocked()) return;

            if (overlayAttached) {
                // 覆盖层已真实挂载，锁屏已经生效，不强制叠加 Activity。
                pref.setLastLockSurface("overlay");
                pref.setLastLockShown(true);
                return;
            }

            // 103 / 创维这类设备后台启动 Activity 会被拒绝：
            // 用无障碍服务再拉一次，仍失败则保留通知兜底。
            fallbackToAccessibility();
        }
    };

    /**
     * 解锁时由 LockScreenActivity 调用，彻底移除悬浮窗和停止服务（家长模式）。
     */
    public static void requestUnlock(Context context) {
        KeepAlive.startService(context, KeepAlive.ACTION_UNLOCK);
    }

    /**
     * 孩子模式通关后调用：隐藏悬浮窗，进入"自由观看"计时（到点再锁），
     * 服务继续保持运行。
     */
    public static void requestFreeWindow(Context context) {
        KeepAlive.startService(context, KeepAlive.ACTION_FREE_WINDOW);
    }

    /** 重置奖励后需要立即锁屏时调用。 */
    public static void requestLockNow(Context context) {
        try {
            Intent intent = new Intent(context, LockService.class);
            intent.setAction(ACTION_LOCK_NOW);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent);
            } else {
                context.startService(intent);
            }
        } catch (Exception ignore) {
        }
    }

    private void unlockAndStop() {
        if (pref.isDailyLimitReached()) {
            pref.resetDailyWatch();
        }
        pref.setLocked(false);
        pref.setHomeAliasEnabled(this, false);
        pref.stopTimer();
        pref.resetPinFailures();
        hideOverlay();
        stopLockAlert();
        cancelLockUiRetries();
        releaseWakeLock();
        KeepAlive.cancelTimerExpiry(this);
        KeepAlive.cancelWatchdog(this);
        stopForeground(true);
        stopSelf();
    }

    // ==================== 通知 ====================

    private void createNotificationChannels() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return;
        NotificationManager nm = getSystemService(NotificationManager.class);
        if (nm == null) return;

        NotificationChannel timer = new NotificationChannel(
                CHANNEL_ID,
                getString(R.string.channel_timer_name),
                NotificationManager.IMPORTANCE_LOW
        );
        timer.setDescription(getString(R.string.channel_timer_desc));
        nm.createNotificationChannel(timer);

        // 无法使用悬浮窗/无障碍时，用高优先级 + 全屏 Intent 兜底弹出答题界面
        NotificationChannel alert = new NotificationChannel(
                CHANNEL_ALERT_ID,
                getString(R.string.channel_alert_name),
                NotificationManager.IMPORTANCE_HIGH
        );
        alert.setDescription(getString(R.string.channel_alert_desc));
        alert.setShowBadge(false);
        nm.createNotificationChannel(alert);
    }

    private Notification buildNotification() {
        String contentText = notificationText();

        Intent openIntent = new Intent(this, LaunchGateActivity.class);
        openIntent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent pendingIntent = PendingIntent.getActivity(
                this, 0, openIntent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
        );

        return new NotificationCompat.Builder(this, CHANNEL_ID)
                .setContentTitle(getString(R.string.notif_running))
                .setContentText(contentText)
                .setSmallIcon(android.R.drawable.ic_lock_idle_lock)
                .setOngoing(true)
                .setContentIntent(pendingIntent)
                .setPriority(NotificationCompat.PRIORITY_LOW)
                .build();
    }

    /** 常驻通知的文案；内容不变时不重复 notify，避免每秒打扰系统。 */
    private String notificationText() {
        if (pref.isLocked()) return getString(R.string.notif_locked);
        if (pref.isTimerPaused()) {
            return getString(PrefManager.PAUSE_REASON_PROMPT.equals(pref.getTimerPauseReason())
                    ? R.string.notif_prompt : R.string.notif_practice);
        }
        if (pref.isTimerActive()) {
            return getString(R.string.notif_free, formatTime(pref.getRemainingMillis()));
        }
        return getString(R.string.notif_idle);
    }

    private void updateNotification() {
        // 倒计时按 5 秒分桶：状态不变时不每秒打扰系统
        String key = pref.isLocked() ? "locked"
                : pref.isTimerPaused() ? ("paused:" + pref.getTimerPauseReason())
                : pref.isTimerActive() ? ("free:" + (pref.getRemainingMillis() / 5000L))
                : "idle";
        if (key.equals(lastNotificationText)) return;
        lastNotificationText = key;
        NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm != null) {
            nm.notify(NOTIFICATION_ID, buildNotification());
        }
    }

    /** 安排一次「静默失败 -> 通知升级」，重复调用不会叠加。 */
    private void scheduleEscalation() {
        handler.removeCallbacks(escalateRunnable);
        handler.postDelayed(escalateRunnable, LOCK_ESCALATE_MS);
    }

    private final Runnable escalateRunnable = new Runnable() {
        @Override
        public void run() {
            if (!pref.isLocked() || lockScreenVisible) return;
            Log.i(TAG, "silent attempts failed, escalating to notification");
            showLockAlertIfNeeded();
        }
    };

    /**
     * 无法后台拉起界面（无悬浮窗、无障碍也未开启）时的兜底：
     * 发一条高优先级全屏 Intent 通知，系统会直接弹出答题界面（部分 ROM 退化为横幅）。
     */
    private void showLockAlertIfNeeded() {
        if (lockScreenVisible) {
            stopLockAlert();
            return;
        }
        if (overlayAttached || lockScreenVisible || isAccessibilityEnabled()) {
            // 覆盖层已真实挂载 / 答题页在前台 / 无障碍可用：不需要额外通知。
            // 注意这里判「是否已挂载」而不是 canDrawOverlays()：
            // 有权限但 addView 被拒绝时必须允许通知兜底（复审 N-01）。
            stopLockAlert();
            return;
        }
        long now = System.currentTimeMillis();
        if (now - lastAlertAt < 20_000L) return; // 最多每 20 秒刷新一次，避免刷屏
        lastAlertAt = now;
        if (Build.VERSION.SDK_INT >= 34) {
            try {
                NotificationManager check = getSystemService(NotificationManager.class);
                if (check != null && !check.canUseFullScreenIntent()) {
                    Log.w(TAG, "full-screen intent not permitted, alert falls back to heads-up");
                }
            } catch (Exception ignore) {
            }
        }
        try {
            Intent openIntent = new Intent(this, LockScreenActivity.class);
            openIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
            PendingIntent fullScreen = PendingIntent.getActivity(
                    this, 10, openIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
            );
            Notification n = new NotificationCompat.Builder(this, CHANNEL_ALERT_ID)
                    .setSmallIcon(android.R.drawable.ic_lock_idle_lock)
                    .setContentTitle(getString(R.string.notif_alert_title))
                    .setContentText(getString(R.string.notif_alert_text))
                    .setPriority(NotificationCompat.PRIORITY_HIGH)
                    .setCategory(NotificationCompat.CATEGORY_ALARM)
                    .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
                    .setOngoing(true)
                    .setAutoCancel(false)
                    .setContentIntent(fullScreen)
                    .setFullScreenIntent(fullScreen, true)
                    .build();
            NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm != null) nm.notify(ALERT_NOTIFICATION_ID, n);
        } catch (Exception e) {
            Log.w(TAG, "showLockAlert failed", e);
        }
    }

    private void stopLockAlert() {
        try {
            NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm != null) nm.cancel(ALERT_NOTIFICATION_ID);
        } catch (Exception ignore) {
        }
    }

    private boolean isAccessibilityEnabled() {
        // 只勾选还不够：实例没连上时无障碍拉不起页面，通知兜底必须保留（复审 R-02）
        if (!GuardAccessibilityService.isRunning()) return false;
        try {
            String enabled = Settings.Secure.getString(getContentResolver(),
                    Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
            if (enabled == null) return false;
            return enabled.contains(getPackageName() + "/." + GuardAccessibilityService.class.getSimpleName())
                    || enabled.contains(getPackageName() + "/" + GuardAccessibilityService.class.getName());
        } catch (Exception e) {
            return false;
        }
    }

    // ==================== 心跳 / 唤醒锁 ====================

    private void touchHeartbeat(boolean force) {
        long now = System.currentTimeMillis();
        if (force || now - lastHeartbeatWrite >= HEARTBEAT_WRITE_INTERVAL_MS) {
            lastHeartbeatWrite = now;
            pref.setServiceHeartbeatAt(now);
        }
    }

    /**
     * 计时期间持有 PARTIAL_WAKE_LOCK：电视常供电，这样待机时 Handler 仍能走表，
     * 配合到期闹钟形成双保险。超时自动释放，避免异常情况下长期占用。
     */
    private void acquireTimerWakeLock() {
        try {
            if (wakeLock == null) {
                PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
                if (pm == null) return;
                wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "kidslock:timer");
                wakeLock.setReferenceCounted(false);
            }
            long timeout = Math.max(60_000L, pref.getRemainingMillis() + 120_000L);
            wakeLock.acquire(timeout);
            Log.i(TAG, "WakeLock acquired, timeout=" + timeout);
        } catch (Exception e) {
            Log.w(TAG, "acquire WakeLock failed", e);
        }
    }

    private void releaseWakeLock() {
        try {
            if (wakeLock != null && wakeLock.isHeld()) {
                wakeLock.release();
                Log.i(TAG, "WakeLock released");
            }
        } catch (Exception ignore) {
        }
    }

    private String formatTime(long millis) {
        long totalSeconds = millis / 1000;
        long minutes = totalSeconds / 60;
        long seconds = totalSeconds % 60;
        return String.format("%02d:%02d", minutes, seconds);
    }

    @Override
    public void onDestroy() {
        if (pref != null) {
            pref.recordServiceLastAlive(pref.getDailyUsedSeconds());
        }
        if (tickRunnable != null) {
            handler.removeCallbacks(tickRunnable);
        }
        if (watchdogRunnable != null) {
            handler.removeCallbacks(watchdogRunnable);
        }
        hideOverlay();
        cancelLockUiRetries();
        releaseWakeLock();
        if (sInstance == this) sInstance = null;
        Log.i(TAG, "LockService destroyed");
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    // ==================== 悬浮窗内部视图 ====================

    /**
     * 全屏悬浮窗视图：大字提示 + 解锁按钮。
     * 点击按钮或按遥控器确定键都会打开 LockScreenActivity。
     */
    public class LockOverlayView extends FrameLayout {

        public LockOverlayView(Context context) {
            super(context);
            LayoutInflater.from(context).inflate(R.layout.overlay_lock, this, true);
            setFocusable(true);
            setFocusableInTouchMode(true);
            requestFocus();

            Button btnUnlock = findViewById(R.id.btnOverlayUnlock);
            if (btnUnlock != null) {
                btnUnlock.setFocusable(true);
                btnUnlock.setFocusableInTouchMode(true);
                btnUnlock.requestFocus();
                btnUnlock.setOnClickListener(v -> startLockScreenActivity());
            }

            // 整个覆盖层点击也打开锁屏（对触屏更友好）
            setOnClickListener(v -> startLockScreenActivity());
        }

        @Override
        public boolean dispatchKeyEvent(KeyEvent event) {
            if (event.getAction() == KeyEvent.ACTION_UP) {
                int keyCode = event.getKeyCode();
                if (keyCode == KeyEvent.KEYCODE_ENTER
                        || keyCode == KeyEvent.KEYCODE_DPAD_CENTER
                        || keyCode == KeyEvent.KEYCODE_SPACE) {
                    startLockScreenActivity();
                    return true;
                }
            }
            return super.dispatchKeyEvent(event);
        }
    }
}
