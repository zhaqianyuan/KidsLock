package com.kidslock.app;

import android.Manifest;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;

import androidx.core.app.NotificationCompat;

import java.lang.ref.WeakReference;
import java.util.ArrayDeque;

/**
 * 统一提示队列：家长消息、应用限制、标题关键词限制共用 LockScreenActivity。
 *
 * <p>投递阶梯（DECISIONS D-17）：
 * <ol>
 *   <li>宿主已在显示 → 内嵌图层，绝不重开答题</li>
 *   <li>直接启动 Activity（静默）</li>
 *   <li>无障碍服务拉起（第 3 次重试起）</li>
 *   <li>全屏 Intent 通知（静默尝试失败 1.5 秒后，系统自动弹页）</li>
 *   <li>普通通知（全屏通知未授权时系统自动降级，需要用户点击）</li>
 * </ol>
 */
public final class PromptManager {
    public static final int TYPE_MESSAGE = 0;
    public static final int TYPE_APP_BLOCK = 1;
    public static final int TYPE_TITLE_BLOCK = 2;

    public static final String EXTRA_PROMPT = "com.kidslock.app.extra.PROMPT";
    public static final String EXTRA_PROMPT_ONLY = "com.kidslock.app.extra.PROMPT_ONLY";

    public static final class Prompt {
        public final int type;
        public final String title;
        public final String text;
        public final String sourcePackage;
        /** 应用受限时对应的使用记录 id；标题受限时对应的标题段 id（用于日志标记）。 */
        public final long appLogId;
        public final long titleSegmentId;
        /** 本条提示自己的投递令牌：旧定时器只失效自己，不影响别人。 */
        volatile int deliveryToken;

        public Prompt(int type, String title, String text) {
            this(type, title, text, null, 0, 0);
        }

        public Prompt(int type, String title, String text, String sourcePackage) {
            this(type, title, text, sourcePackage, 0, 0);
        }

        public Prompt(int type, String title, String text, String sourcePackage,
                      long appLogId, long titleSegmentId) {
            this.type = type;
            this.title = title;
            this.text = text;
            this.sourcePackage = sourcePackage;
            this.appLogId = appLogId;
            this.titleSegmentId = titleSegmentId;
        }
    }

    private static final ArrayDeque<Prompt> queue = new ArrayDeque<>();
    private static volatile Prompt current;
    private static WeakReference<LockScreenActivity> hostRef;
    private static final Handler main = new Handler(Looper.getMainLooper());

    // 阶梯参数集中在 UiLauncher（D-17 第二阶段）
    private static final String CHANNEL_PROMPT_ID = UiLauncher.PROMPT_CHANNEL_ID;
    private static final int PROMPT_NOTIFICATION_ID = UiLauncher.PROMPT_NOTIFICATION_ID;
    private static final long LAUNCH_RETRY_MS = UiLauncher.RETRY_MS;
    private static final int MAX_LAUNCH_ATTEMPTS = UiLauncher.MAX_ATTEMPTS;
    /** 第 3 次重试起动用无障碍兜底。 */
    private static final int ACCESSIBILITY_ATTEMPT = 2;
    /** 投递令牌序号：每条提示各拿一个，旧定时器只对不上自己的令牌。 */
    private static volatile int deliveryTokenSeq;
    /** 记下应用上下文，宿主消费后推进队列时还要继续投递下一条。 */
    private static volatile Context appContext;
    /** 当前是否已经发过通知，避免每次重试都重复提醒。 */
    private static volatile boolean notificationPosted;
    /** 重新拉起提示页的最小间隔：防止 onPromptsChanged 误判时无限拉起。 */
    private static final long RELAUNCH_MIN_MS = 1000L;
    private static volatile long lastRelaunchAt;

    private PromptManager() {
    }

    public static void showMessage(Context context, String text) {
        enqueue(context, new Prompt(TYPE_MESSAGE, context.getString(R.string.lock_prompt_message), text));
    }

    public static void showBlocked(Context context, String title, String text, int type) {
        enqueue(context, new Prompt(type, title, text));
    }

    public static void showBlocked(Context context, String title, String text, int type, String sourcePackage) {
        enqueue(context, new Prompt(type, title, text, sourcePackage));
    }

    /** 带日志标记的受限提示：弹出后由 LockScreenActivity 标记日志为“已拦截”。 */
    public static void showBlocked(Context context, String title, String text, int type,
                                   String sourcePackage, long appLogId, long titleSegmentId) {
        enqueue(context, new Prompt(type, title, text, sourcePackage, appLogId, titleSegmentId));
    }

    private static synchronized void enqueue(Context context, Prompt prompt) {
        if (prompt == null || prompt.text == null || prompt.text.trim().isEmpty()) return;
        appContext = context.getApplicationContext();
        prompt.deliveryToken = ++deliveryTokenSeq;
        queue.addLast(prompt);
        if (current == null) {
            current = queue.pollFirst();
            postDelivery(current);
        } else {
            // 已有提示正在显示：只是多了一条排队，但要立刻刷新按钮文案
            // （「返回答题」→「下一条消息」），否则用户会以为没收到（复审 R1）。
            refreshHost();
        }
    }

    /** 让前台宿主重绘一次当前提示（只用于按钮/文案刷新，不重排队列）。 */
    private static void refreshHost() {
        LockScreenActivity host = hostRef == null ? null : hostRef.get();
        if (host == null) return;
        if (!host.isPromptHostUsable()) return;
        main.post(host::onPromptsChanged);
    }

    /** 为「当前这条」安排一次投递；排队中的提示等成为 current 时再安排。 */
    private static void postDelivery(Prompt prompt) {
        if (prompt == null) return;
        final Context app = appContext;
        if (app == null) return;
        notificationPosted = false;
        final int token = prompt.deliveryToken;
        main.post(() -> startDelivery(app, prompt, token));
    }

    /** 静默尝试一次：宿主在就直接内嵌，否则启动页面，并安排升级与重试。 */
    private static void startDelivery(Context app, Prompt prompt, int generation) {
        if (!isActive(prompt, generation)) return;
        if (deliverInline(prompt)) {
            record(app, UiLauncher.SURFACE_INLINE, "");
            return;
        }
        launch(app);
        main.postDelayed(() -> escalate(app, prompt, generation), UiLauncher.ESCALATE_MS);
        main.postDelayed(() -> retryLaunch(app, prompt, generation, 1), LAUNCH_RETRY_MS);
    }

    /** 静默尝试失败后升级到全屏 Intent 通知（未授权时由系统降级为普通通知）。 */
    private static void escalate(Context app, Prompt prompt, int generation) {
        if (!isActive(prompt, generation)) return;
        if (deliverInline(prompt)) {
            record(app, UiLauncher.SURFACE_ACTIVITY, "");
            return;
        }
        postPromptNotification(app, prompt);
        record(app, UiLauncher.SURFACE_NOTIFICATION, "");
    }

    /** 继续尝试启动页面；宿主起来后立刻停手。 */
    private static void retryLaunch(Context app, Prompt prompt, int generation, int attempt) {
        if (!isActive(prompt, generation)) return;
        if (deliverInline(prompt)) {
            record(app, UiLauncher.SURFACE_ACTIVITY, "");
            return;
        }
        launch(app);
        if (attempt >= ACCESSIBILITY_ATTEMPT) requestPromptViaAccessibility(app);
        if (attempt + 1 < MAX_LAUNCH_ATTEMPTS) {
            main.postDelayed(
                    () -> retryLaunch(app, prompt, generation, attempt + 1),
                    LAUNCH_RETRY_MS);
        } else {
            // 全部尝试失败：记录原因，并让锁屏覆盖层立刻恢复（F 档隐患）
            record(app, UiLauncher.SURFACE_NOTIFICATION,
                    UiLauncher.ERROR_ACTIVITY_UNAVAILABLE);
            LockService.restoreLockUiIfLocked(app);
            if (!notificationPosted) {
                // 通知也没发出去：这条提示不可能再被看到，清空避免 isShowing() 永久为真，
                // 否则应用/标题拦截与锁屏覆盖自愈都会一直早退（复审 N-03）。
                Log.w("PromptManager", "prompt dropped: no host and no notification");
                dropCurrent(prompt);
            }
        }
    }

    /** 宿主可用时直接内嵌，并清掉可能已经发出的通知。 */
    private static boolean deliverInline(Prompt prompt) {
        LockScreenActivity host = hostRef == null ? null : hostRef.get();
        if (host == null) return false;
        if (!host.isPromptHostUsable()) {
            unregisterHost(host);
            return false;
        }
        host.onPromptsChanged();
        notificationPosted = false;
        cancelNotification(host);
        return true;
    }

    /** 提示是否仍然是"当前要显示的那条"（防止消费后旧定时器把页面又拉起来）。 */
    private static boolean isActive(Prompt prompt, int token) {
        return prompt != null && prompt == current && token == prompt.deliveryToken;
    }

    private static void requestPromptViaAccessibility(Context app) {
        try {
            boolean locked = new PrefManager(app).isLocked();
            boolean ok = GuardAccessibilityService.requestPrompt(locked);
            if (ok) Log.d("PromptManager", "prompt launch via accessibility");
        } catch (Exception ignore) {
        }
    }

    static void registerHost(LockScreenActivity host) {
        hostRef = new WeakReference<>(host);
        notificationPosted = false;
        cancelNotification(host);
    }

    /**
     * 升级兜底：全屏 Intent 让系统直接弹页（无需用户操作）；
     * 没有全屏通知授权时 Android 14 会把它降级成横幅，此时才需要用户点击。
     */
    private static void postPromptNotification(Context app, Prompt prompt) {
        if (notificationPosted) return;
        try {
            NotificationManager nm = (NotificationManager)
                    app.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm == null) return;
            if (Build.VERSION.SDK_INT >= 33
                    && app.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                    != PackageManager.PERMISSION_GRANTED) {
                return;
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                NotificationChannel channel = new NotificationChannel(
                        CHANNEL_PROMPT_ID,
                        app.getString(R.string.prompt_channel_name),
                        NotificationManager.IMPORTANCE_HIGH);
                channel.setShowBadge(true);
                nm.createNotificationChannel(channel);
            }
            Intent intent = new Intent(app, LockScreenActivity.class);
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                    | Intent.FLAG_ACTIVITY_CLEAR_TOP
                    | Intent.FLAG_ACTIVITY_SINGLE_TOP);
            intent.putExtra(EXTRA_PROMPT, true);
            PendingIntent pending = PendingIntent.getActivity(app, PROMPT_NOTIFICATION_ID, intent,
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
            String title = prompt.title == null || prompt.title.trim().isEmpty()
                    ? app.getString(R.string.prompt_channel_name) : prompt.title;
            NotificationCompat.Builder builder = new NotificationCompat.Builder(app, CHANNEL_PROMPT_ID)
                    .setSmallIcon(android.R.drawable.ic_dialog_info)
                    .setContentTitle(title)
                    .setContentText(prompt.text)
                    .setStyle(new NotificationCompat.BigTextStyle().bigText(prompt.text))
                    .setPriority(NotificationCompat.PRIORITY_HIGH)
                    .setCategory(categoryFor(prompt))
                    .setAutoCancel(true)
                    .setContentIntent(pending)
                    .setFullScreenIntent(pending, true);
            nm.notify(PROMPT_NOTIFICATION_ID, builder.build());
            notificationPosted = true;
        } catch (Exception ignore) {
        }
    }

    private static String categoryFor(Prompt prompt) {
        return prompt.type == TYPE_MESSAGE
                ? NotificationCompat.CATEGORY_MESSAGE
                : NotificationCompat.CATEGORY_REMINDER;
    }

    private static void record(Context app, String surface, String error) {
        try {
            new PrefManager(app).setLastPromptResult(surface, error);
        } catch (Exception ignore) {
        }
    }

    private static void cancelNotification(Context context) {
        try {
            NotificationManager nm = (NotificationManager)
                    context.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm != null) nm.cancel(PROMPT_NOTIFICATION_ID);
        } catch (Exception ignore) {
        }
    }

    /** 重新拉起提示页：节流 + 只在确实有待显示提示时执行，避免状态误判造成拉起风暴。 */
    static void relaunch(Context context) {
        if (current == null) return;
        long now = SystemClock.elapsedRealtime();
        if (now - lastRelaunchAt < RELAUNCH_MIN_MS) return;
        lastRelaunchAt = now;
        launch(context.getApplicationContext());
    }

    static void unregisterHost(LockScreenActivity host) {
        LockScreenActivity currentHost = hostRef == null ? null : hostRef.get();
        if (currentHost == host) hostRef = null;
    }

    private static void launch(Context app) {
        try {
            // 应用受限提示优先于锁屏覆盖层：先收起 LockService 覆盖层，
            // 避免第二次受限提示被残留覆盖层挡住。
            LockService.hideOverlayForPrompt();
            boolean locked = new PrefManager(app).isLocked();
            Intent intent = new Intent(app, LockScreenActivity.class);
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                    | Intent.FLAG_ACTIVITY_CLEAR_TOP
                    | Intent.FLAG_ACTIVITY_SINGLE_TOP);
            intent.putExtra(EXTRA_PROMPT, true);
            intent.putExtra(EXTRA_PROMPT_ONLY, !locked);
            app.startActivity(intent);
        } catch (Exception ignore) {
        }
    }

    public static synchronized Prompt current() {
        if (current == null) {
            current = queue.pollFirst();
            if (current != null) postDelivery(current);
        }
        return current;
    }

    public static synchronized boolean hasNext() {
        return !queue.isEmpty();
    }

    public static synchronized Prompt next() {
        current = queue.pollFirst();
        if (current != null) postDelivery(current);
        return current;
    }

    public static synchronized boolean isShowing() {
        return current != null;
    }

    /**
     * 放弃当前这条提示，但保留队列里的其它提示（复审 R-01）。
     * 旧定时器靠 deliveryToken 失效；这里立刻把下一条接上，避免连发消息被静默吞掉。
     */
    private static synchronized void dropCurrent(Prompt prompt) {
        if (current != prompt) return;
        current = null;
        notificationPosted = false;
        if (!queue.isEmpty()) {
            current = queue.pollFirst();
            postDelivery(current);
            return;
        }
        refreshHost();
    }

    /** 清空队列：同时让所有挂起的重试/通知升级失效（避免按返回后又把页面拉回来）。 */
    public static synchronized void clear() {
        current = null;
        queue.clear();
        notificationPosted = false;
    }
}
