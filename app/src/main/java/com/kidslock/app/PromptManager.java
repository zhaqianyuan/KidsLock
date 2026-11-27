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
import android.util.Log;

import androidx.core.app.NotificationCompat;

import java.lang.ref.WeakReference;
import java.util.ArrayDeque;

/**
 * 统一提示队列：家长消息、应用限制、标题关键词限制共用 LockScreenActivity。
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

        public Prompt(int type, String title, String text) {
            this(type, title, text, null);
        }

        public Prompt(int type, String title, String text, String sourcePackage) {
            this.type = type;
            this.title = title;
            this.text = text;
            this.sourcePackage = sourcePackage;
        }
    }

    private static final ArrayDeque<Prompt> queue = new ArrayDeque<>();
    private static Prompt current;
    private static WeakReference<LockScreenActivity> hostRef;
    private static final Handler main = new Handler(Looper.getMainLooper());

    /** 无悬浮窗且后台启动被系统拦截时的通知兜底（D-15）。 */
    private static final String CHANNEL_PROMPT_ID = "kids_lock_prompt";
    private static final int PROMPT_NOTIFICATION_ID = 0x4B52;
    /** 拉起重试：5 秒一次，最多 6 次（与锁屏类的重试节奏对齐）。 */
    private static final long LAUNCH_RETRY_MS = 5000L;
    private static final int MAX_LAUNCH_ATTEMPTS = 6;
    /** 第 3 次仍失败才动用无障碍兜底。 */
    private static final int ACCESSIBILITY_ATTEMPT = 2;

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

    private static synchronized void enqueue(Context context, Prompt prompt) {
        if (prompt == null || prompt.text == null || prompt.text.trim().isEmpty()) return;
        queue.addLast(prompt);
        if (current == null) current = queue.pollFirst();
        final Context app = context.getApplicationContext();
        main.post(() -> deliver(app, prompt, 0));
    }

    /**
     * 投递一次提示：宿主可用就内嵌（绝不重开答题），否则拉起页面并重试，
     * 同时发通知兜底，必要时用无障碍服务拉起（与锁屏类对齐，D-17）。
     */
    private static void deliver(Context app, Prompt prompt, int attempt) {
        LockScreenActivity host = hostRef == null ? null : hostRef.get();
        if (host != null && host.isPromptHostUsable()) {
            host.onPromptsChanged();
            cancelNotification(app);
            return;
        }
        if (host != null) unregisterHost(host);
        launch(app);
        if (attempt >= ACCESSIBILITY_ATTEMPT) {
            requestPromptViaAccessibility(app);
        }
        notifyIfNotShown(app, prompt);
        if (attempt + 1 < MAX_LAUNCH_ATTEMPTS) {
            main.postDelayed(() -> deliver(app, prompt, attempt + 1), LAUNCH_RETRY_MS);
        }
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
        cancelNotification(host);
    }

    /**
     * Android 10+ 后台启动 Activity 会被静默丢弃，家长消息原先没有任何兜底。
     * 这里额外发一条通知：即使界面没拉起来，用户点通知也能进来。
     */
    private static void notifyIfNotShown(Context app, Prompt prompt) {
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
                    .setCategory(NotificationCompat.CATEGORY_MESSAGE)
                    .setAutoCancel(true)
                    .setContentIntent(pending);
            nm.notify(PROMPT_NOTIFICATION_ID, builder.build());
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

    static void relaunch(Context context) {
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
        if (current == null) current = queue.pollFirst();
        return current;
    }

    public static synchronized boolean hasNext() {
        return !queue.isEmpty();
    }

    public static synchronized Prompt next() {
        current = queue.pollFirst();
        return current;
    }

    public static synchronized boolean isShowing() {
        return current != null;
    }

    public static synchronized void clear() {
        current = null;
        queue.clear();
    }
}
