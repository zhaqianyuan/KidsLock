package com.kidslock.app;

import android.content.Context;
import android.content.Intent;
import android.os.Handler;
import android.os.Looper;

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
        main.post(() -> {
            LockScreenActivity host = hostRef == null ? null : hostRef.get();
            if (host != null && host.isPromptHostUsable()) {
                host.onPromptsChanged();
            } else {
                if (host != null) unregisterHost(host);
                launch(app);
            }
        });
    }

    static void registerHost(LockScreenActivity host) {
        hostRef = new WeakReference<>(host);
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
