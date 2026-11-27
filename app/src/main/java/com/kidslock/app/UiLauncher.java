package com.kidslock.app;

import android.content.Context;
import android.util.Log;

/**
 * 统一的后台界面拉起入口（DECISIONS D-17）。
 *
 * <p>现状是两条链：锁屏类走 {@link LockService}（悬浮窗 → Activity 重试 → 通知 → 无障碍），
 * 消息类走 {@link PromptManager}（宿主内嵌 → Activity → 通知）。这里把「该走哪条链」
 * 的判断收拢到一处，行为保持不变：
 *
 * <ul>
 *   <li>锁屏请求：设置好 {@code pref.isLocked()} 后调 {@link #requestLock}，
 *       由 LockService 统一处理幂等、重试与兜底；</li>
 *   <li>提示请求：调 {@link #requestPrompt}，宿主可用时内嵌显示，绝不重开一轮。</li>
 * </ul>
 */
public final class UiLauncher {
    private static final String TAG = "UiLauncher";

    public static final int TARGET_LOCK = 0;
    public static final int TARGET_PROMPT = 1;

    private UiLauncher() {
    }

    /** 请求显示锁屏答题页；调用前必须已经 {@code pref.setLocked(true)}。 */
    public static void requestLock(Context context, String reason) {
        if (context == null) return;
        Context app = context.getApplicationContext();
        PrefManager pref = new PrefManager(app);
        if (!pref.isLocked()) {
            Log.w(TAG, "requestLock ignored (not locked): " + reason);
            return;
        }
        Log.i(TAG, "requestLock: " + reason);
        // 由 LockService 统一走 悬浮窗 → Activity 重试 → 通知 → 无障碍
        KeepAlive.startService(app, null);
    }

    /** 请求显示提示页（家长消息 / 应用受限 / 内容受限）。 */
    public static void requestPrompt(Context context, String reason) {
        if (context == null) return;
        Context app = context.getApplicationContext();
        Log.i(TAG, "requestPrompt: " + reason);
        PromptManager.relaunch(app);
    }
}
