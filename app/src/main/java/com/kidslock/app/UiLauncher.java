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

    // ---- 拉起阶梯的统一参数（锁屏类与消息类共用，D-17 第二阶段） ----
    /** 静默尝试多久仍没显示，才升级到全屏 Intent 通知。 */
    public static final long ESCALATE_MS = 1500L;
    /** 拉起重试节奏与次数。 */
    public static final long RETRY_MS = 5000L;
    public static final int MAX_ATTEMPTS = 6;
    /** 提示类通知的渠道与 id。 */
    public static final String PROMPT_CHANNEL_ID = "kids_lock_prompt";
    public static final int PROMPT_NOTIFICATION_ID = 0x4B52;
    /** 提示的呈现方式记录值。 */
    public static final String SURFACE_INLINE = "inline";
    public static final String SURFACE_ACTIVITY = "activity";
    public static final String SURFACE_NOTIFICATION = "notification";
    public static final String SURFACE_NONE = "none";
    public static final String ERROR_ACTIVITY_UNAVAILABLE = "activity_unavailable";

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

    /**
     * 「立即锁屏」统一入口（D-41）。
     *
     * <ul>
     *   <li>固定模式：切孩子模式后锁屏，与旧行为一致；</li>
     *   <li>日程模式：<b>只锁不切模式</b>，否则 schedule tick 会因「已不是日程模式」永久停表，
     *       到家长时段不再自动解锁；</li>
     *   <li>日程家长时段：直接拒绝（锁屏页会被家长模式守卫结束，tick 也会立刻清锁）。</li>
     * </ul>
     *
     * @return 是否已经发起锁屏；false 表示当前是日程家长时段。
     */
    public static boolean requestLockNow(Context context, String reason) {
        if (context == null) return false;
        Context app = context.getApplicationContext();
        PrefManager pref = new PrefManager(app);
        boolean schedule = pref.isScheduleMode();
        if (schedule && !pref.isChildMode()) {
            Log.i(TAG, "requestLockNow rejected (schedule parent period): " + reason);
            return false;
        }
        if (!schedule) {
            pref.setMode(PrefManager.MODE_CHILD);
        }
        pref.setLocked(true);
        pref.setHomeAliasEnabled(app, true);
        pref.stopTimer();
        requestLock(app, reason);
        return true;
    }
}
