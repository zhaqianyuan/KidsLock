package com.kidslock.app;

import android.app.Dialog;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.ColorDrawable;
import android.content.IntentFilter;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.KeyEvent;
import android.view.LayoutInflater;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.view.Window;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.core.content.ContextCompat;

import androidx.appcompat.app.AppCompatActivity;

import android.text.Spannable;
import android.text.SpannableStringBuilder;
import android.text.style.ImageSpan;
import android.text.style.RelativeSizeSpan;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * 答题界面：四种形态共用一套布局，差异集中在 {@link SessionPolicy}，页面内不再逐处判断。
 * 1. 间隔锁（INTERVAL，默认）：本轮全对 → 解锁并进入自由观看；「家长解锁」输入 PIN 临时放行。
 * 2. 超时（TIMEOUT）：每日限时用完，全对也不解锁，只重开一轮；「家长解锁」发奖励时长。
 * 3. 答题挑战（TIMEOUT + challenge）：限时用完且今日开启挑战，按挑战规则结算。
 * 4. 主动答题（VOLUNTARY，EXTRA_PRACTICE=true，设置页/桌面进入）：
 *    不计入锁屏解锁；答题期间暂停自由观看计时，底部按钮变为「退出答题」（无需 PIN），
 *    退出/去后台后计时继续。
 * 5. 主动答题 + 挑战（VOLUNTARY + challenge，挑战今日开启时同一入口进入）：
 *    规则同挑战（题数 / 错题上限 / 徽章），界面同主动答题（标题「答题挑战」、按钮「退出答题」）；
 *    成功发奖励时长后退出，不解锁（D-40）。
 * - 按 HOME/BACK 无法绕过；断电重启仍锁（由 PrefManager + BootReceiver 保证）。
 */
public class LockScreenActivity extends AppCompatActivity {

    /** 答题会话的触发来源：主动进入 / 间隔锁 / 每日限时用完。 */
    private enum Origin { VOLUNTARY, INTERVAL, TIMEOUT }

    /** 本轮结束后的走向。 */
    private enum OnComplete { CHALLENGE, EXIT, UNLOCK_OR_NEXT }

    /**
     * 一套答题会话的展示与结算策略。
     * 四种形态只是这张表里的四种取值：页面里所有「主动 / 挑战 / 超时 / 间隔」判断都问它，
     * 避免同一条件在十处各写一遍。
     */
    private static final class SessionPolicy {
        final Origin origin;
        /** 是否套用挑战规则（挑战题数 / 错题上限 / 徽章 / 错误计数进度）。 */
        final boolean challenge;

        SessionPolicy(Origin origin, boolean challenge) {
            this.origin = origin;
            this.challenge = challenge;
        }

        /** 主动进入：可退出、暂停计时、不参与锁屏解锁。 */
        boolean voluntary() {
            return origin == Origin.VOLUNTARY;
        }

        /** 答题期间是否暂停自由观看计时。 */
        boolean pauseTimer() {
            return voluntary();
        }

        /** 是否显示左上角挑战徽章。 */
        boolean badges() {
            return challenge;
        }

        /** 本轮答完后的走向。 */
        OnComplete onComplete() {
            if (challenge) return OnComplete.CHALLENGE;
            if (voluntary()) return OnComplete.EXIT;
            return OnComplete.UNLOCK_OR_NEXT;
        }

        /** 答题日志类型（challenge / active / timeout / interval）。 */
        String logType(boolean limitReached) {
            if (challenge) return "challenge";
            if (voluntary()) return "active";
            return limitReached ? "timeout" : "interval";
        }

        /** 记一轮轮次统计：挑战 / 主动 / 限时用完 / 间隔锁。 */
        void recordRound(PrefManager pref, boolean limitReached) {
            if (challenge) {
                pref.recordChallengeRound();
            } else if (voluntary()) {
                pref.recordRound(true);
            } else if (limitReached) {
                pref.recordLimitRound();
            } else {
                pref.recordRound(false);
            }
        }
    }

    private static final SessionPolicy POLICY_VOLUNTARY =
            new SessionPolicy(Origin.VOLUNTARY, false);
    private static final SessionPolicy POLICY_VOLUNTARY_CHALLENGE =
            new SessionPolicy(Origin.VOLUNTARY, true);
    private static final SessionPolicy POLICY_INTERVAL =
            new SessionPolicy(Origin.INTERVAL, false);
    private static final SessionPolicy POLICY_TIMEOUT =
            new SessionPolicy(Origin.TIMEOUT, false);
    private static final SessionPolicy POLICY_CHALLENGE =
            new SessionPolicy(Origin.TIMEOUT, true);

    /** 主动答题模式标记：从设置页进入时带上，true 表示不参与锁屏解锁。 */
    public static final String EXTRA_PRACTICE = "com.kidslock.app.EXTRA_PRACTICE";
    public static final String EXTRA_PROMPT_ONLY = PromptManager.EXTRA_PROMPT_ONLY;

    /** Web 远程管理解锁后广播，用于关闭锁屏页。 */
    public static final String ACTION_REMOTE_UNLOCK = "com.kidslock.app.action.REMOTE_UNLOCK";
    /** 远程解锁时若还有未读家长消息：原地转成「未锁屏提示页」，不要销毁（复审 R2）。 */
    private static final String EXTRA_AFTER_UNLOCK = "com.kidslock.app.extra.AFTER_UNLOCK";

    /** Web 端切换家长模式时，强制关闭当前锁屏或主动答题页。 */
    public static final String EXTRA_REMOTE_FORCE_FINISH = "com.kidslock.app.extra.REMOTE_FORCE_FINISH";

    private final BroadcastReceiver remoteUnlockReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (policy().voluntary()
                    && !intent.getBooleanExtra(EXTRA_REMOTE_FORCE_FINISH, false)) return;
            // 还有没读完的家长消息：不要销毁页面，原地转成「未锁屏提示页」继续显示（复审 R2）
            if (PromptManager.isShowing()) {
                if (promptOnlyMode) {
                    onPromptsChanged();
                    return;
                }
                getIntent().putExtra(EXTRA_AFTER_UNLOCK, true);
                getIntent().putExtra(PromptManager.EXTRA_PROMPT_ONLY, true);
                recreate();
                return;
            }
            finishAffinity();
        }
    };

    /** 本次答题的触发来源；与 challengeMode 一起决定 {@link SessionPolicy}。 */
    private Origin origin = Origin.INTERVAL;
    private boolean promptOnlyMode;
    private View promptLayer;
    private TextView tvChallengeBadges;
    /** 答错后等待"任意操作"进入下一题（手动模式）。 */
    private boolean waitingAdvance;
    /** 今日时限用完且答题挑战开启时的挑战模式。 */
    private boolean challengeMode;
    /** 当前挑战轮次累计答错数。 */
    private int challengeWrong;
    private boolean challengeResetPending;
    private long answerLogStartedAt;
    private int answerLogCorrect;
    private int answerLogWrong;
    private int answerLogTotal;
    private final Map<String, Integer> answerLogSubjects = new LinkedHashMap<>();

    private PrefManager pref;
    private static LockScreenActivity currentInstance;
    private QuestionBank bank;

    // 本轮状态
    private List<QuestionBank.Question> round;
    private int roundIndex = 0;
    /** 取题代际（P-32）：只有最新一次 loadRound 的结果能落地，避免晚到结果覆盖新题。 */
    private int roundGeneration;
    private int requiredCount;
    private QuestionBank.Question current;
    private List<String> currentOptions;

    // 答题结果（用于回传 NAS 后台更新掌握度）
    private final JSONArray resultsJson = new JSONArray();

    // Views
    private View layoutMain;
    private TextView tvLockTitle;
    private TextView tvSubject;
    private TextView tvStem;
    private TextView tvProgress;
    /** 进度行容器（进度 + 错题反馈勾选框）；加载题目时整行隐藏。 */
    private View layoutProgressRow;
    /** 错题反馈勾选框（D-42 方案 B）。 */
    private CheckBox cbQuestionFlag;
    /** 反馈请求进行中：禁用勾选框，避免连点产生乱序写回。 */
    private boolean flagRequestInFlight;
    private TextView tvFeedback;
    private Button btnParentUnlock;
    private List<Button> optionButtons = new ArrayList<>();
    private LinearLayout layoutOptions;

    // PIN
    private View layoutPin;
    private TextView tvPinDisplay;
    private StringBuilder pinInput = new StringBuilder();

    private final Handler handler = new Handler(Looper.getMainLooper());

    /** 当前答题会话的策略；本轮是否挑战由 challengeMode 单独记录。 */
    private SessionPolicy policy() {
        if (challengeMode) {
            return origin == Origin.VOLUNTARY ? POLICY_VOLUNTARY_CHALLENGE : POLICY_CHALLENGE;
        }
        if (origin == Origin.VOLUNTARY) return POLICY_VOLUNTARY;
        if (origin == Origin.TIMEOUT) return POLICY_TIMEOUT;
        return POLICY_INTERVAL;
    }

    /** 按 Intent 判定触发来源：主动进入 / 每日限时用完 / 间隔锁。 */
    private Origin sessionOrigin(Intent intent) {
        if (intent.getBooleanExtra(EXTRA_PRACTICE, false)) return Origin.VOLUNTARY;
        return pref.isDailyLimitReached() ? Origin.TIMEOUT : Origin.INTERVAL;
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        currentInstance = this;
        pref = new PrefManager(this);
        PromptManager.registerHost(this);
        applyQuizOrientation();
        promptOnlyMode = getIntent().getBooleanExtra(EXTRA_PROMPT_ONLY, false)
                || (getIntent().getBooleanExtra(EXTRA_AFTER_UNLOCK, false) && !pref.isLocked());
        if (promptOnlyMode) {
            setContentView(R.layout.activity_message);
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            hideSystemUI();
            setupPromptOnly();
            return;
        }
        setContentView(R.layout.activity_lock_screen);

        bank = QuestionBank.loadFromAssets(this);
        origin = sessionOrigin(getIntent());
        challengeMode = origin != Origin.INTERVAL && pref.isChallengeEnabledToday();
        requiredCount = policy().challenge
                ? pref.getChallengeQuestionsToday() : pref.getUnlockCount();

        // 家长模式不参与锁屏：防止模式切换竞态下残留的锁屏界面
        if (!policy().voluntary() && pref.isParentMode()) {
            pref.setLocked(false);
            finish();
            return;
        }

        getWindow().addFlags(
                WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
                        | WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED
                        | WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
                        | WindowManager.LayoutParams.FLAG_DISMISS_KEYGUARD
        );
        hideSystemUI();

        IntentFilter unlockFilter = new IntentFilter(ACTION_REMOTE_UNLOCK);
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(remoteUnlockReceiver, unlockFilter, Context.RECEIVER_NOT_EXPORTED);
        } else {
            registerReceiver(remoteUnlockReceiver, unlockFilter);
        }

        initViews();
        applyPracticeUi();
        loadRound();
        if (getIntent().getBooleanExtra(PromptManager.EXTRA_PROMPT, false)
                || PromptManager.isShowing()) {
            handler.post(this::onPromptsChanged);
        }
    }

    /** 在加载布局前应用答题方向；TV 始终横屏。 */
    private void setupPromptOnly() {
        onPromptsChanged();
    }

    /** onResume/onPause 维护：后台的宿主不能当作“正在显示”（复审 N-28）。 */
    private boolean promptHostResumed;
    /** prompt-only 页面是否由本页暂停过计时，关闭时只恢复自己暂停的那次。 */
    private boolean promptPausedTimer;

    /** 能否在本 Activity 自己的窗口里渲染：只看是否正在销毁。 */
    private boolean isPromptHostAttached() {
        return !isFinishing() && !isDestroyed();
    }

    /**
     * 能否把提示内嵌进已有窗口：还要求在前台。
     *
     * <p>注意区分：{@link #onPromptsChanged()} 画的是本 Activity 自己的页面
     * （prompt-only 页在 onCreate 里就要渲染），而 PromptManager 判断“宿主要不要把
     * 提示塞进别人的窗口”时必须要求 resumed，否则后台窗口会静默吞掉提示（N-28）。
     */
    boolean isPromptHostUsable() {
        return isPromptHostAttached() && promptHostResumed;
    }

    @Override
    public void finish() {
        PromptManager.unregisterHost(this);
        super.finish();
    }

    void onPromptsChanged() {
        if (!isPromptHostAttached()) {
            PromptManager.unregisterHost(this);
            PromptManager.relaunch(this);
            return;
        }
        PromptManager.Prompt prompt = PromptManager.current();
        if (prompt == null) {
            if (promptOnlyMode) finish();
            return;
        }
        if (promptOnlyMode) {
            renderPrompt(findViewById(android.R.id.content), prompt);
        } else {
            showPromptLayer(prompt);
        }
    }

    private void showPromptLayer(PromptManager.Prompt prompt) {
        if (promptLayer == null) {
            ViewGroup content = findViewById(android.R.id.content);
            promptLayer = LayoutInflater.from(this).inflate(R.layout.activity_message, content, false);
            content.addView(promptLayer, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        }
        renderPrompt(promptLayer, prompt);
    }

    /** 提示真正渲染出来，才把日志标记为“已拦截”（1）。 */
    private void markPromptShown(PromptManager.Prompt prompt) {
        if (prompt == null) return;
        try {
            LogStore store = LogStore.get(this);
            if (prompt.type == PromptManager.TYPE_APP_BLOCK) {
                store.markAppBlocked(prompt.appLogId, 1);
            } else if (prompt.type == PromptManager.TYPE_TITLE_BLOCK) {
                store.markTitleBlocked(prompt.titleSegmentId, 1);
            }
        } catch (Exception ignore) {
        }
    }

    private void renderPrompt(View root, PromptManager.Prompt prompt) {
        markPromptShown(prompt);
        if (root == null || prompt == null) return;
        TextView title = root.findViewById(R.id.tvMessageTitle);
        TextView text = root.findViewById(R.id.tvMessageText);
        Button exit = root.findViewById(R.id.btnMessageExit);
        if (title != null) {
            title.setText(prompt.type == PromptManager.TYPE_APP_BLOCK
                    ? getString(R.string.lock_prompt_app_block)
                    : prompt.type == PromptManager.TYPE_TITLE_BLOCK ? getString(R.string.lock_prompt_title_block) : prompt.title);
        }
        if (text != null) text.setText(prompt.text);
        if (exit != null) {
            if (PromptManager.hasNext()) {
                exit.setText(R.string.lock_prompt_next);
            } else if (promptOnlyMode) {
                exit.setText(prompt.type == PromptManager.TYPE_MESSAGE ? R.string.lock_prompt_back : R.string.lock_prompt_back_home);
            } else {
                exit.setText(R.string.lock_prompt_back_quiz);
            }
            exit.setOnClickListener(v -> handlePromptAction());
            exit.setFocusable(true);
            exit.setFocusableInTouchMode(true);
            exit.post(exit::requestFocus);
        }
    }

    private void handlePromptAction() {
        PromptManager.Prompt closed = PromptManager.current();
        PromptManager.Prompt next = PromptManager.next();
        if (next != null) {
            renderPrompt(promptOnlyMode ? findViewById(android.R.id.content) : promptLayer, next);
            return;
        }
        PromptManager.clear();
        suppressClosedPrompt(closed);
        if (promptOnlyMode) {
            boolean block = closed != null && closed.type != PromptManager.TYPE_MESSAGE;
            if (block) {
                finishAndRemoveTask();
                final Context app = getApplicationContext();
                handler.postDelayed(() -> HomeUtils.returnHome(app), 150);
            } else {
                finish();
            }
            return;
        }
        if (promptLayer != null) {
            ViewGroup parent = (ViewGroup) promptLayer.getParent();
            if (parent != null) parent.removeView(promptLayer);
            promptLayer = null;
        }
        focusFirstOption();
    }

    private void suppressClosedPrompt(PromptManager.Prompt prompt) {
        if (prompt != null && prompt.type != PromptManager.TYPE_MESSAGE
                && prompt.sourcePackage != null && !prompt.sourcePackage.isEmpty()) {
            GuardAccessibilityService.suppressPackage(prompt.sourcePackage);
        }
    }

    private void applyQuizOrientation() {
        if (isTelevision()) {
            setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE);
            return;
        }
        String value = pref.getQuizOrientation();
        int requested;
        if (PrefManager.QUIZ_ORIENTATION_PORTRAIT.equals(value)) {
            requested = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT;
        } else if (PrefManager.QUIZ_ORIENTATION_AUTO.equals(value)) {
            requested = ActivityInfo.SCREEN_ORIENTATION_USER;
        } else {
            requested = ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE;
        }
        setRequestedOrientation(requested);
    }

    private boolean isTelevision() {
        int uiMode = getResources().getConfiguration().uiMode
                & Configuration.UI_MODE_TYPE_MASK;
        return getPackageManager().hasSystemFeature("android.software.leanback")
                || uiMode == Configuration.UI_MODE_TYPE_TELEVISION;
    }

    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);

        // 提示专用 Activity 没有答题数据，旋转时必须恢复提示布局，
        // 不能误切回 activity_lock_screen，否则会出现空白答题页。
        if (promptOnlyMode) {
            setContentView(R.layout.activity_message);
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            hideSystemUI();
            onPromptsChanged();
            return;
        }

        boolean pinVisible = layoutPin != null && layoutPin.getVisibility() == View.VISIBLE;
        boolean promptVisible = promptLayer != null;
        setContentView(R.layout.activity_lock_screen);
        initViews();
        applyPracticeUi();

        // 旋转只重建布局，不重新抽题；恢复当前题目。
        if (current != null) loadCurrent();

        if (pinVisible) {
            layoutMain.setVisibility(View.GONE);
            layoutPin.setVisibility(View.VISIBLE);
            updatePinDisplay();
        } else {
            layoutMain.setVisibility(View.VISIBLE);
            layoutPin.setVisibility(View.GONE);
        }

        // 旧提示层已经随 setContentView 移除，重新挂到新布局上。
        if (promptVisible) {
            promptLayer = null;
            onPromptsChanged();
        }
        // 重建布局后必须重绘徽章：新 View 默认 gone，否则旋转后徽章消失
        updateChallengeBadges();
    }

    private void initViews() {
        layoutMain = findViewById(R.id.layoutMain);
        tvLockTitle = findViewById(R.id.tvLockTitle);
        tvSubject = findViewById(R.id.tvSubject);
        tvStem = findViewById(R.id.tvStem);
        tvProgress = findViewById(R.id.tvProgress);
        layoutProgressRow = findViewById(R.id.layoutProgressRow);
        tvFeedback = findViewById(R.id.tvFeedback);
        tvChallengeBadges = findViewById(R.id.tvChallengeBadges);
        cbQuestionFlag = findViewById(R.id.cbQuestionFlag);
        if (cbQuestionFlag != null) {
            cbQuestionFlag.setEnabled(false);
            cbQuestionFlag.setOnClickListener(v -> toggleQuestionFlag());
        }

        layoutOptions = findViewById(R.id.layoutOptions);

        btnParentUnlock = findViewById(R.id.btnParentUnlock);

        // PIN 界面
        layoutPin = findViewById(R.id.layoutPin);
        tvPinDisplay = findViewById(R.id.tvPinDisplay);

        int[] pinButtonIds = {
                R.id.btnPin0, R.id.btnPin1, R.id.btnPin2, R.id.btnPin3,
                R.id.btnPin4, R.id.btnPin5, R.id.btnPin6, R.id.btnPin7,
                R.id.btnPin8, R.id.btnPin9
        };
        for (int i = 0; i <= 9; i++) {
            final int digit = i;
            findViewById(pinButtonIds[i]).setOnClickListener(v -> onPinDigit(digit));
        }
        findViewById(R.id.btnPinClear).setOnClickListener(v -> {
            pinInput.setLength(0);
            updatePinDisplay();
        });
        findViewById(R.id.btnPinBack).setOnClickListener(v -> {
            layoutPin.setVisibility(View.GONE);
            layoutMain.setVisibility(View.VISIBLE);
            pinInput.setLength(0);
            updatePinDisplay();
        });
    }

    /** 按会话策略刷新界面：主动显示「退出答题」，锁定态显示「家长解锁」。 */
    private void applyPracticeUi() {
        SessionPolicy p = policy();
        if (p.voluntary()) {
            boolean timing = pref.isChildMode() && pref.isTimerActive() && !pref.isTimerPaused();
            if (p.challenge) {
                tvLockTitle.setText(timing
                        ? R.string.lock_challenge_title_timing : R.string.lock_challenge_title);
            } else {
                tvLockTitle.setText(timing
                        ? R.string.lock_practice_title_timing : R.string.lock_practice_title);
            }
            btnParentUnlock.setText(R.string.lock_exit_practice);
            btnParentUnlock.setOnClickListener(v -> exitPractice());
            return;
        }
        if (pref.isRewardActive()) {
            tvLockTitle.setText(getString(R.string.lock_locked_reward, formatRemaining(pref.getRewardRemainingMillis())));
        } else if (pref.isDailyLimitReached() && p.challenge) {
            if (pref.isChallengeRewardLimitEnabledToday() && !pref.canRewardChallenge()) {
                tvLockTitle.setText(getString(R.string.lock_locked_daily_challenge_noreward,
                        pref.getDailyChallengeRewards()));
            } else {
                tvLockTitle.setText(getString(R.string.lock_locked_daily_challenge,
                        formatExceeded(pref.getDailyLimitMinutesToday())));
            }
        } else if (pref.isDailyLimitReached()) {
            tvLockTitle.setText(getString(R.string.lock_locked_daily_parent, formatExceeded(pref.getDailyLimitMinutesToday())));
        } else if (pref.isDailyLimitEnabledToday()) {
            tvLockTitle.setText(getString(R.string.lock_locked_daily_remaining, formatRemaining(pref.getDailyRemainingSeconds() * 1000L)));
        } else {
            tvLockTitle.setText(R.string.screen_locked);
        }
        btnParentUnlock.setText(R.string.parent_unlock);
        btnParentUnlock.setOnClickListener(v -> showPinPad());
    }

    // ==================== 主动答题：计时暂停/恢复 ====================

    /** 答题界面在前台 → 冻结锁屏倒计时。 */
    private void pauseTimerForPractice() {
        if (!policy().pauseTimer()) return;
        pref.pauseTimer();
    }

    /** 离开答题界面（退出 / 返回桌面 / 答完）→ 恢复倒计时。 */
    private void resumeTimerForPractice() {
        if (!policy().pauseTimer()) return;
        pref.resumeTimer();
    }

    /**
     * prompt-only 页面（家长留言/应用受限/内容受限）显示时暂停计时。
     * 只暂停自己真正暂停的那一次；已锁屏/家长模式/本来就暂停时不处理。
     */
    private void pauseTimerForPrompt() {
        if (promptPausedTimer) return;
        if (pref == null || !pref.isChildMode() || pref.isLocked()) return;
        if (!pref.isTimerActive() || pref.isTimerPaused()) return;
        pref.pauseTimer(PrefManager.PAUSE_REASON_PROMPT);
        promptPausedTimer = true;
    }

    /** prompt-only 页面关闭时恢复计时；锁屏/家长模式/已解锁为锁屏状态时不恢复。 */
    private void resumeTimerForPrompt() {
        if (!promptPausedTimer) return;
        promptPausedTimer = false;
        if (pref == null || !pref.isChildMode() || pref.isLocked()) return;
        if (!pref.isTimerActive()) return;
        pref.resumeTimer();
    }

    // ==================== 出题 ====================

    private void loadRound() {
        waitingAdvance = false;
        if (policy().challenge) challengeWrong = 0;
        updateChallengeBadges();
        // 重新抽题前先清干净上一题的题干/学科/解析，避免加载期间残留
        clearQuestionUi();
        recordRoundStart();
        submitPendingRoundResults();
        final int generation = ++roundGeneration;
        // 在线模式：后台线程拉题（Android 6+ 禁止主线程网络）；失败自动回退内置题库
        if (pref.isOnline() && !pref.getServerUrl().isEmpty() && !pref.getChildId().isEmpty()) {
            final String serverUrl = pref.getServerUrl();
            final String childId = pref.getChildId();
            final int grade = pref.getGrade();
            final List<String> subjects = rotateOnlineSubjects(
                    pref.getSelectedSubjects(bank.gradeSubjects(grade)));
            final Map<String, String> editions = currentEditionScope(grade, subjects);
            // 服务端只支持单一 edition：各学科版本一致时下发，否则拉"任意版本"再由客户端筛
            final String editionParam = editionParameter(subjects, editions);
            final int fetchCount = Math.max(requiredCount, requiredCount * 4);
            final boolean excludePending = !pref.isIncludeReviewPending();
            tvStem.setText(R.string.lock_loading);
            tvProgress.setText("");
            for (Button b : optionButtons) b.setVisibility(View.GONE);
            new Thread(() -> {
                // 在线严格版本
                List<QuestionBank.Question> onlineStrict = QuestionBank.fetchRoundFromServer(
                        serverUrl, childId, grade, editionParam, fetchCount, subjects, excludePending);
                // 在线同科任意版本
                List<QuestionBank.Question> onlineAny =
                        (onlineStrict == null || onlineStrict.size() < fetchCount)
                        ? QuestionBank.fetchRoundFromServer(
                        serverUrl, childId, grade, "", fetchCount, subjects, excludePending)
                        : null;

                // 在线题库完全不可用（网络失败，或该年级/学科在线没有题）：
                // 直接走本地选题算法，避免用池头硬拼导致每轮同一题、selection 状态不更新。
                if (onlineStrict == null && onlineAny == null) {
                    runOnUiThread(() -> {
                        if (isFinishing() || isDestroyed()) return;
                        if (generation != roundGeneration) return;
                        pref.setLastFetchResult("online_empty_local");
                        loadLocalRound();
                    });
                    return;
                }

                Map<String, List<QuestionBank.Question>> pools = new LinkedHashMap<>();
                Set<String> localIds = new HashSet<>();
                Set<String> seen = new HashSet<>();
                for (String subject : subjects) {
                    List<QuestionBank.Question> pool = new ArrayList<>();
                    Map<String, String> one = new HashMap<>();
                    one.put(subject, editions.get(subject) == null ? "" : editions.get(subject));
                    if (onlineStrict != null) {
                        addPool(pool, QuestionBank.filterScope(onlineStrict, grade,
                                Collections.singletonList(subject), one), seen, "online");
                    }
                    if (onlineAny != null) {
                        addPool(pool, QuestionBank.filterScope(onlineAny, grade,
                                Collections.singletonList(subject), null), seen, "online");
                    }
                    // 内置严格版本 → 内置同科任意版本
                    List<QuestionBank.Question> localStrict = bank.localCandidates(
                            grade, subject, editions.get(subject), false);
                    addPool(pool, localStrict, seen, "local");
                    for (QuestionBank.Question q : localStrict) {
                        localIds.add(questionKey(q));
                    }
                    List<QuestionBank.Question> localAny = bank.localCandidates(
                            grade, subject, "", true);
                    addPool(pool, localAny, seen, "local");
                    for (QuestionBank.Question q : localAny) {
                        localIds.add(questionKey(q));
                    }
                    pools.put(subject, pool);
                }

                List<QuestionBank.Question> result = new ArrayList<>();
                // 先保证每科尽可能 1 题
                for (String subject : subjects) {
                    if (result.size() >= requiredCount) break;
                    List<QuestionBank.Question> pool = pools.get(subject);
                    if (pool != null && !pool.isEmpty()) result.add(pool.remove(0));
                }
                // 剩余名额按学科轮转补足
                while (result.size() < requiredCount) {
                    boolean added = false;
                    for (String subject : subjects) {
                        if (result.size() >= requiredCount) break;
                        List<QuestionBank.Question> pool = pools.get(subject);
                        if (pool != null && !pool.isEmpty()) {
                            result.add(pool.remove(0));
                            added = true;
                        }
                    }
                    if (!added) break;
                }

                boolean usedLocal = false;
                for (QuestionBank.Question q : result) {
                    if (localIds.contains(questionKey(q))) {
                        usedLocal = true;
                        break;
                    }
                }
                final boolean finalUsedLocal = usedLocal;
                final List<QuestionBank.Question> finalResult = result;
                final boolean onlineFetched = onlineStrict != null || onlineAny != null;
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    boolean pendingFallback = QuestionBank.consumePendingFallback()
                            || takePendingAdjusted();
                    if (generation != roundGeneration) {
                        // 已有更新的取题请求，丢弃这次晚到的结果
                        return;
                    }
                    if (!finalResult.isEmpty() && finalResult.size() < requiredCount) {
                        pref.setLastFetchResult("online_partial_local");
                        loadLocalRound();
                        return;
                    }
                    if (!finalResult.isEmpty()) {
                        if (finalUsedLocal) pref.setLastFetchResult("online_partial_local");
                        else pref.setLastFetchResult("online_ok");
                        round = finalResult.size() > requiredCount
                                ? new ArrayList<>(finalResult.subList(0, requiredCount))
                                : finalResult;
                        round = applyReviewExclusion(round);
                        if (policy().challenge) padChallengeRound(round);
                        roundIndex = 0;
                        startAnswerLog();
                        loadCurrent();
                        if (pendingFallback) {
                            Toast.makeText(this, R.string.lock_review_fallback,
                                    Toast.LENGTH_SHORT).show();
                        }
                    } else {
                        pref.setLastFetchResult(onlineFetched
                                ? "online_empty_local" : "online_error_local");
                        loadLocalRound();
                    }
                });
            }).start();
        } else {
            loadLocalRound();
        }
    }

    private static void appendScope(List<QuestionBank.Question> out, Set<String> ids,
                                    List<QuestionBank.Question> in, int grade,
                                    List<String> subjects, Map<String, String> editions) {
        for (QuestionBank.Question q : QuestionBank.filterScope(in, grade, subjects, editions)) {
            String key = questionKey(q);
            if (ids.add(key)) out.add(q);
        }
    }

    private static void addPool(List<QuestionBank.Question> pool,
                                List<QuestionBank.Question> add, Set<String> seen,
                                String source) {
        if (add == null) return;
        for (QuestionBank.Question q : add) {
            String key = questionKey(q);
            if (seen.add(key)) {
                q.source = source;
                pool.add(q);
            }
        }
    }

    private static String questionKey(QuestionBank.Question q) {
        if (q == null) return "";
        if (q.id != null && !q.id.isEmpty()) return q.id;
        return (q.subject == null ? "" : q.subject) + "|" + (q.stem == null ? "" : q.stem);
    }

    /** 题数少于学科数时轮换请求顺序，让服务端每轮优先覆盖不同学科。 */
    private List<String> rotateOnlineSubjects(List<String> source) {
        if (source == null || source.isEmpty()) return new ArrayList<>();
        int n = source.size();
        if (n <= requiredCount) {
            pref.setSubjectRotationOffset(0);
            return source;
        }
        int offset = pref.getSubjectRotationOffset() % n;
        List<String> rotated = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            rotated.add(source.get((offset + i) % n));
        }
        pref.setSubjectRotationOffset((offset + requiredCount) % n);
        return rotated;
    }

    /** 校验版本是否属于当前年级该学科；无效版本按“任意版本”处理。 */
    private Map<String, String> currentEditionScope(int grade, List<String> subjects) {
        Map<String, String> raw = pref.getEditionScope(subjects);
        Map<String, String> out = new HashMap<>();
        for (String subject : subjects) {
            String edition = raw.get(subject);
            boolean valid = edition != null && !edition.isEmpty()
                    && bank.editionsForSubject(grade, subject).contains(edition);
            out.put(subject, valid ? edition : "");
        }
        return out;
    }

    /** subjects 与 edition 按顺序对应；全部版本相同则只传一个，否则传逗号列表（空项保留）。 */
    private static String editionParameter(List<String> subjects, Map<String, String> editions) {
        if (subjects == null || subjects.isEmpty() || editions == null) return "";
        boolean hasEmpty = false;
        boolean allSame = true;
        String first = null;
        StringBuilder aligned = new StringBuilder();
        for (int i = 0; i < subjects.size(); i++) {
            String edition = editions.get(subjects.get(i));
            if (edition == null) edition = "";
            if (i > 0) aligned.append(',');
            aligned.append(edition);
            if (edition.isEmpty()) {
                hasEmpty = true;
            } else if (first == null) {
                first = edition;
            } else if (!first.equals(edition)) {
                allSame = false;
            }
        }
        if (first == null) return "";
        if (!hasEmpty && allSame) return first;
        return aligned.toString();
    }

    /** 内置题库（离线）出题。 */
    private void loadLocalRound() {
        int grade = pref.getGrade();
        List<String> subjects = pref.getSelectedSubjects(bank.gradeSubjects(grade));
        round = bank.getRound(grade, subjects, currentEditionScope(grade, subjects),
                requiredCount, pref.getMasteryJson(), pref.getSelectionJson());
        round = applyReviewExclusion(round);
        if (takePendingAdjusted()) {
            Toast.makeText(this, R.string.lock_review_fallback, Toast.LENGTH_SHORT).show();
        }
        pref.setSelectionJson(bank.getLastSelectionJson());
        if (policy().challenge) padChallengeRound(round);
        if (!pref.isOnline() || pref.getServerUrl().isEmpty() || pref.getChildId().isEmpty()) {
            pref.setLastFetchResult(round.isEmpty() ? "local_empty" : "local_ok");
        }
        if (round.isEmpty()) {
            // 题库为空（不该发生）：避免把孩子锁死，提示家长
            tvStem.setText(subjects.isEmpty()
                    ? R.string.lock_no_subject
                    : R.string.lock_no_questions);
            tvProgress.setText("");
            for (Button b : optionButtons) b.setVisibility(View.GONE);
            return;
        }
        roundIndex = 0;
        startAnswerLog();
        loadCurrent();
    }

    /** D-42：上一次取题是否因排除待复核题而回退或补题（用于只提示一次）。 */
    private boolean pendingReviewAdjusted;

    private boolean takePendingAdjusted() {
        boolean value = pendingReviewAdjusted;
        pendingReviewAdjusted = false;
        return value;
    }

    /**
     * D-42：默认排除待复核题。排除后不足一轮时，用同一轮里的待复核题补足并记一次提示，
     * 避免轮次变短把「解锁题数」变相减少；整轮都被排除时整轮回退为包含。
     */
    private List<QuestionBank.Question> applyReviewExclusion(List<QuestionBank.Question> src) {
        if (pref.isIncludeReviewPending() || src == null || src.isEmpty()) return src;
        List<QuestionBank.Question> kept = new ArrayList<>();
        List<QuestionBank.Question> pending = new ArrayList<>();
        for (QuestionBank.Question q : src) {
            if (q == null || !q.reviewPending) kept.add(q);
            else pending.add(q);
        }
        if (pending.isEmpty()) return kept;
        int need = Math.max(1, requiredCount);
        if (kept.isEmpty()) {
            pendingReviewAdjusted = true;
            return src;
        }
        if (kept.size() < need) {
            int top = Math.min(pending.size(), need - kept.size());
            kept.addAll(pending.subList(0, top));
            if (top > 0) pendingReviewAdjusted = true;
        }
        return kept;
    }

    /** 挑战题数固定；题库不足时重复已有题目，避免中途补题。 */
    private void padChallengeRound(List<QuestionBank.Question> list) {
        if (!policy().challenge || list == null || list.isEmpty()) return;
        List<QuestionBank.Question> base = new ArrayList<>(list);
        int i = 0;
        while (list.size() < requiredCount) {
            list.add(base.get(i % base.size()));
            i++;
        }
    }

    private void recordRoundStart() {
        policy().recordRound(pref, pref.isDailyLimitReached());
    }

    /** 竖屏一列；横屏最多 4 个/行，按 balanced 行数排列。 */
    private void renderOptions(float textSize, boolean portrait) {
        if (layoutOptions == null) return;
        layoutOptions.removeAllViews();
        optionButtons.clear();
        int n = currentOptions == null ? 0 : currentOptions.size();
        if (n == 0) return;
        if (portrait) {
            for (int i = 0; i < n; i++) {
                Button b = createOptionButton(i, textSize, false);
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT);
                int m = Math.round(getResources().getDisplayMetrics().density * 6f);
                lp.setMargins(m, m, m, m);
                layoutOptions.addView(b, lp);
            }
            return;
        }
        int rows = (n + 3) / 4;
        int base = n / rows;
        int extra = n % rows;
        for (int r = 0; r < rows; r++) {
            int cols = base + (r < extra ? 1 : 0);
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(android.view.Gravity.CENTER);
            int startIndex = 0;
            for (int k = 0; k < r; k++) {
                startIndex += base + (k < extra ? 1 : 0);
            }
            for (int c = 0; c < cols; c++) {
                Button b = createOptionButton(startIndex + c, textSize, rows >= 3);
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                        0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
                int m = Math.round(getResources().getDisplayMetrics().density * 6f);
                lp.setMargins(m, m, m, m);
                row.addView(b, lp);
            }
            LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT);
            layoutOptions.addView(row, rowLp);
        }
    }

    private Button createOptionButton(int index, float textSize, boolean compact) {
        Button b = new Button(this);
        b.setText(currentOptions.get(index));
        b.setTextSize(textSize);
        b.setTextColor(getResources().getColor(R.color.btn_text));
        b.setAllCaps(false);
        b.setBackgroundResource(R.drawable.btn_option_bg);
        b.setFocusable(true);
        b.setClickable(true);
        b.setMinHeight(Math.round(getResources().getDisplayMetrics().density
                * (compact ? 44f : 56f)));
        b.setOnClickListener(v -> onOptionSelected(index));
        optionButtons.add(b);
        return b;
    }

    /** 让遥控器焦点始终优先落在选项上，而不是家长解锁按钮。 */
    private void focusFirstOption() {
        if (optionButtons == null || optionButtons.isEmpty()) return;
        for (Button b : optionButtons) {
            if (b != null && b.getVisibility() == View.VISIBLE && b.getText() != null
                    && b.getText().length() > 0) {
                b.setFocusable(true);
                b.post(b::requestFocus);
                return;
            }
        }
    }

    /** 清空当前题目相关 UI：题干、学科行、解析、进度与选项（避免加载下一题时残留）。 */
    private void clearQuestionUi() {
        try {
            tvStem.setText("");
            tvSubject.setText("");
            tvProgress.setText("");
            tvFeedback.setText("");
            tvFeedback.setVisibility(View.GONE);
            if (layoutOptions != null) layoutOptions.removeAllViews();
            optionButtons.clear();
            if (layoutProgressRow != null) layoutProgressRow.setVisibility(View.GONE);
            if (cbQuestionFlag != null) {
                cbQuestionFlag.setChecked(false);
                cbQuestionFlag.setText(R.string.lock_review_ask);
                cbQuestionFlag.setTextColor(ContextCompat.getColor(this, R.color.text_secondary));
                cbQuestionFlag.setEnabled(false);
            }
        } catch (Exception ignore) {
        }
    }

    private void loadCurrent() {
        clearQuestionUi();
        if (round == null || roundIndex < 0 || roundIndex >= round.size()) {
            tvStem.setText(R.string.lock_loading);
            return;
        }
        current = round.get(roundIndex);
        if (current == null) {
            tvStem.setText(R.string.lock_loading);
            return;
        }
        currentOptions = current.options == null ? new ArrayList<>() : current.options;
        String subject = current.subject == null ? "" : current.subject;
        String unit = current.unit == null ? "" : current.unit;
        tvSubject.setText(subject + " · " + unit);
        boolean portrait = getResources().getConfiguration().orientation
                == Configuration.ORIENTATION_PORTRAIT;
        String stem = current.stem == null ? "" : current.stem;
        tvStem.setText(stem);
        // 题干较长（如英语）时缩小字号，避免溢出
        int stemSize = stem.length() > 16
                ? (portrait ? 22 : 28) : (portrait ? 28 : 40);
        tvStem.setTextSize(stemSize);

        // 选项较长时缩小字号，配合 wrap_content 高度避免文字显示不全
        int maxLen = 0;
        for (String o : currentOptions) maxLen = Math.max(maxLen, o == null ? 0 : o.length());
        float optTextSize;
        if (portrait) {
            optTextSize = maxLen > 18 ? 16f : (maxLen > 12 ? 18f : 20f);
        } else {
            optTextSize = maxLen > 18 ? 17f : (maxLen > 12 ? 19f : 22f);
        }
        renderOptions(optTextSize, portrait);
        updateProgress();
        syncQuestionFlagUi();
        tvFeedback.setVisibility(View.GONE);
        if (btnParentUnlock != null) btnParentUnlock.setFocusable(true);
        focusFirstOption();
    }

    private void onOptionSelected(int index) {
        if (current == null || index >= currentOptions.size()) return;
        for (Button b : optionButtons) b.setEnabled(false);
        if (btnParentUnlock != null) btnParentUnlock.setFocusable(false);

        String selected = currentOptions.get(index);
        boolean correct = selected.equals(current.answer);
        recordResult(current.knowledge, correct);

        if (policy().challenge) {
            // 挑战模式也要更新本地知识点掌握度（复审 R-23）
            pref.recordAnswer(current.knowledge, correct);
            handleChallengeAnswer(correct, index);
            return;
        }

        if (correct) {
            pref.recordAnswer(current.knowledge, true);
            optionButtons.get(index).setBackgroundResource(R.drawable.btn_option_correct);
            tvFeedback.setText(R.string.lock_correct);
            tvFeedback.setTextColor(getResources().getColor(R.color.correct_green));
            tvFeedback.setVisibility(View.VISIBLE);

            roundIndex++;
            if (roundIndex >= round.size()) {
                handler.postDelayed(this::onRoundComplete, 700); // 本轮全对
            } else {
                handler.postDelayed(this::loadCurrent, 900);
            }
        } else {
            pref.recordAnswer(current.knowledge, false);
            finishAnswerLog("incomplete");
            optionButtons.get(index).setBackgroundResource(R.drawable.btn_option_wrong);
            for (int i = 0; i < currentOptions.size() && i < optionButtons.size(); i++) {
                if (currentOptions.get(i).equals(current.answer)) {
                    optionButtons.get(i).setBackgroundResource(R.drawable.btn_option_correct);
                    break;
                }
            }
            // 反馈 + 参考答案/解析
            String fb = getString(R.string.lock_wrong_answer, current.answer);
            if (current.explanation != null && !current.explanation.isEmpty()) {
                fb += " " + current.explanation;
            }
            if (pref.isWrongAdvanceDelay()) {
                int sec = pref.getWrongDelaySeconds();
                fb += getString(R.string.lock_next_delay, sec);
                handler.postDelayed(this::loadRound, sec * 1000L);
            } else {
                fb += getString(R.string.lock_next_manual);
                waitingAdvance = true;
            }
            tvFeedback.setText(fb);
            tvFeedback.setTextColor(getResources().getColor(R.color.wrong_red));
            tvFeedback.setVisibility(View.VISIBLE);
        }
        focusFirstOption();
    }

    /** 手动模式：任意操作进入下一题。 */
    private void advanceWrongAnswer() {
        if (!waitingAdvance) return;
        waitingAdvance = false;
        if (policy().challenge) {
            if (challengeResetPending) {
                challengeResetPending = false;
                startChallengeRound();
            } else {
                advanceChallengeQuestion();
            }
            return;
        }
        loadRound();
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        if (waitingAdvance && event.getAction() == KeyEvent.ACTION_UP) {
            advanceWrongAnswer();
            return true;
        }
        return super.dispatchKeyEvent(event);
    }

    @Override
    public boolean dispatchTouchEvent(MotionEvent event) {
        if (waitingAdvance && event.getAction() == MotionEvent.ACTION_UP) {
            advanceWrongAnswer();
            return true;
        }
        return super.dispatchTouchEvent(event);
    }

    private String formatExceeded(int minutes) {
        int safe = Math.max(0, minutes);
        int hours = safe / 60;
        int mins = safe % 60;
        return hours > 0
                ? getString(R.string.duration_hours_minutes, hours, mins)
                : getString(R.string.duration_minutes, mins);
    }

    private String formatRemaining(long millis) {
        long minutes = (Math.max(0L, millis) + 59_999L) / 60_000L;
        long hours = minutes / 60;
        long mins = minutes % 60;
        return hours > 0
                ? getString(R.string.duration_hours_minutes, hours, mins)
                : getString(R.string.duration_minutes, mins);
    }

    private void updateProgress() {
        SessionPolicy p = policy();
        int total = round != null ? round.size() : requiredCount;
        if (p.challenge) {
            tvProgress.setText(getString(R.string.lock_progress_challenge, roundIndex + 1, total, challengeWrong, pref.getChallengeMaxWrongToday()));
        } else if (pref.isDailyLimitReached()) {
            tvProgress.setText(getString(R.string.lock_progress_round, roundIndex + 1, total, pref.getDailyLimitRounds()));
        } else {
            tvProgress.setText(getString(R.string.lock_progress_normal, roundIndex + 1, total,
                    getString(p.voluntary() ? R.string.lock_all_correct_practice : R.string.lock_all_correct_unlock)));
        }
    }

    // ==================== 错题反馈（D-42 方案 B） ====================

    /** 按当前题刷新勾选状态；没有题目或加载中时整行隐藏，避免只剩一个勾选框。 */
    private void syncQuestionFlagUi() {
        if (cbQuestionFlag == null) return;
        boolean hasQuestion = current != null;
        if (layoutProgressRow != null) {
            layoutProgressRow.setVisibility(hasQuestion ? View.VISIBLE : View.GONE);
        }
        boolean flaggable = hasQuestion && current.id != null && !current.id.isEmpty();
        cbQuestionFlag.setVisibility(flaggable ? View.VISIBLE : View.GONE);
        cbQuestionFlag.setEnabled(flaggable && !flagRequestInFlight);
        applyQuestionFlagUi(flaggable && current.reviewPending);
    }

    private void applyQuestionFlagUi(boolean flagged) {
        if (cbQuestionFlag == null) return;
        cbQuestionFlag.setChecked(flagged);
        cbQuestionFlag.setText(flagged ? R.string.lock_review_flagged : R.string.lock_review_ask);
        cbQuestionFlag.setTextColor(ContextCompat.getColor(this,
                flagged ? R.color.challenge_reward_tint : R.color.text_secondary));
    }

    /** 孩子点「这题有问题？」：按题目来源写回本地题库或 NAS，失败回滚并提示。 */
    private void toggleQuestionFlag() {
        final QuestionBank.Question q = current;
        if (q == null || q.id == null || q.id.isEmpty() || flagRequestInFlight) {
            syncQuestionFlagUi();
            return;
        }
        final boolean target = cbQuestionFlag.isChecked();
        q.reviewPending = target;
        applyQuestionFlagUi(target);
        flagRequestInFlight = true;
        cbQuestionFlag.setEnabled(false);

        if ("online".equals(q.source)) {
            final String serverUrl = pref.getServerUrl();
            final String childId = pref.getChildId();
            if (!pref.isOnline() || serverUrl.isEmpty() || childId.isEmpty()) {
                revertQuestionFlag(q, target, R.string.lock_review_failed);
                return;
            }
            new Thread(() -> {
                final int code = QuestionBank.flagReview(serverUrl, childId, q.id, target);
                runOnUiThread(() -> {
                    if (code == 200) {
                        finishQuestionFlagRequest(q, target);
                    } else {
                        revertQuestionFlag(q, target, code == 404
                                ? R.string.lock_review_unsupported : R.string.lock_review_failed);
                    }
                });
            }).start();
            return;
        }

        new Thread(() -> {
            final boolean ok = saveLocalReviewFlag(q.id, target);
            runOnUiThread(() -> {
                if (ok) finishQuestionFlagRequest(q, target);
                else revertQuestionFlag(q, target, R.string.lock_review_failed);
            });
        }).start();
    }

    private void finishQuestionFlagRequest(QuestionBank.Question q, boolean target) {
        flagRequestInFlight = false;
        q.reviewPending = target;
        if (current == q) syncQuestionFlagUi();
    }

    private void revertQuestionFlag(QuestionBank.Question q, boolean attempted, int messageRes) {
        flagRequestInFlight = false;
        q.reviewPending = !attempted;
        if (current == q) syncQuestionFlagUi();
        Toast.makeText(this, messageRes, Toast.LENGTH_SHORT).show();
    }

    /** 内置题库：把标记写进本地 questions.json（BuiltinBank 负责原子写与备份）。 */
    private boolean saveLocalReviewFlag(String id, boolean pending) {
        try {
            JSONObject root = BuiltinBank.loadRoot(this);
            JSONArray questions = root.getJSONArray("questions");
            for (int i = 0; i < questions.length(); i++) {
                JSONObject q = questions.getJSONObject(i);
                if (id.equals(q.optString("id"))) {
                    q.put("review_pending", pending);
                    // 撤销只清 pending，不写 review_done_at（撤销 != 复核完成）
                    if (pending) q.put("review_flag_at", System.currentTimeMillis());
                    BuiltinBank.save(this, root);
                    return true;
                }
            }
        } catch (Exception e) {
            Log.w("LockScreenActivity", "save review flag failed", e);
        }
        return false;
    }

    /** 记录一次答题结果，用于本轮结束后回传后台。 */
    private void startAnswerLog() {
        if (round == null || round.isEmpty()) return;
        finishAnswerLog("incomplete");
        answerLogStartedAt = System.currentTimeMillis();
        answerLogCorrect = 0;
        answerLogWrong = 0;
        answerLogTotal = round.size();
        answerLogSubjects.clear();
        for (QuestionBank.Question q : round) {
            String subject = q == null || q.subject == null || q.subject.trim().isEmpty()
                    ? getString(R.string.value_unknown) : q.subject.trim();
            Integer count = answerLogSubjects.get(subject);
            answerLogSubjects.put(subject, count == null ? 1 : count + 1);
        }
    }

    private void finishAnswerLog(String result) {
        if (answerLogStartedAt <= 0) return;
        long endedAt = System.currentTimeMillis();
        String type = policy().logType(pref.isDailyLimitReached());
        LogStore.get(this).recordAnswer(
                answerLogStartedAt,
                endedAt,
                type,
                answerLogTotal,
                new LinkedHashMap<>(answerLogSubjects),
                answerLogCorrect,
                answerLogWrong,
                (int) Math.max(0, (endedAt - answerLogStartedAt) / 1000L),
                result);
        answerLogStartedAt = 0;
        answerLogCorrect = 0;
        answerLogWrong = 0;
        answerLogTotal = 0;
        answerLogSubjects.clear();
    }

    private void recordResult(String knowledge, boolean correct) {
        pref.recordAnswer(correct);
        if (correct) answerLogCorrect++;
        else answerLogWrong++;
        try {
            JSONObject r = new JSONObject();
            r.put("knowledge", knowledge == null ? "" : knowledge);
            r.put("correct", correct);
            resultsJson.put(r);
        } catch (Exception ignore) {
        }
    }

    // ==================== 解锁 ====================

    /** 孩子模式：本轮全对后解锁，进入 interval 分钟自由观看，到点再锁。 */
    private void unlockChild() {
        pref.setLocked(false);
        pref.setHomeAliasEnabled(this, false);
        pref.resetPinFailures();
        submitPendingRoundResults();
        pref.startTimer(pref.getIntervalMinutes()); // 启动自由窗口计时
        LockService.requestFreeWindow(this);        // 隐藏悬浮窗，继续守护（到点再锁）
        finishAffinity();
    }

    /** 本轮结束：挑战走挑战结算，主动答题直接退出，锁屏形态按限时判断解锁或继续下一轮。 */
    private void onRoundComplete() {
        switch (policy().onComplete()) {
            case CHALLENGE:
                onChallengeComplete();
                return;
            case EXIT:
                exitPractice();
                return;
            default:
                break;
        }
        finishAnswerLog("complete");
        // 今日自由观看已用完：答完本轮也不解锁，继续下一轮，直到家长解锁或第二天
        if (pref.isDailyLimitReached()) {
            Toast.makeText(this, R.string.lock_daily_used_toast,
                    Toast.LENGTH_LONG).show();
            loadRound();
            return;
        }
        unlockChild();
    }

    /** 主动答题：退出答题（无需 PIN）；onPause 会恢复计时。 */
    private void exitPractice() {
        finishAnswerLog("exit");
        submitPendingRoundResults();
        Toast.makeText(this, R.string.lock_exit_toast, Toast.LENGTH_SHORT).show();
        finish();
    }

    /** 在线模式：把本轮答题结果回传后台更新掌握度（后台线程，静默失败）。 */
    /** 本轮结束：快照并清空本轮结果，在线时后台提交（失败不影响答题）。 */
    private void submitPendingRoundResults() {
        if (resultsJson.length() == 0) return;
        final String payload = resultsJson.toString();
        while (resultsJson.length() > 0) {
            resultsJson.remove(resultsJson.length() - 1);
        }
        if (!pref.isOnline() || pref.getServerUrl().isEmpty() || pref.getChildId().isEmpty()) {
            return;
        }
        final String serverUrl = pref.getServerUrl();
        final String childId = pref.getChildId();
        final String statsPayload = buildDailyStatsJson();
        new Thread(() -> QuestionBank.submitResults(
                serverUrl, childId, payload, statsPayload)).start();
    }

    private String buildDailyStatsJson() {
        try {
            JSONObject stats = new JSONObject();
            stats.put("date", new SimpleDateFormat("yyyy-MM-dd", Locale.US).format(new Date()));
            stats.put("answered", pref.getDailyAnswered());
            stats.put("correct", pref.getDailyCorrectCount());
            stats.put("wrong", pref.getDailyWrongCount());
            stats.put("lock_rounds", pref.getDailyLockRounds());
            stats.put("limit_rounds", pref.getDailyLimitRounds());
            stats.put("challenge_rounds", pref.getDailyChallengeRounds());
            stats.put("practice_rounds", pref.getDailyPracticeRounds());
            stats.put("watch_seconds", pref.getDailyTotalSeconds());
            return stats.toString();
        } catch (Exception e) {
            return "";
        }
    }

    /** 家长 PIN 解锁：临时放行（保持孩子模式，进入自由窗口，到点再锁）。 */
    private void unlockParent() {
        finishAnswerLog("parent");
        if (pref.isDailyLimitReached()) {
            startRewardUnlock();
        } else {
            unlockChild();
        }
    }

    /** 今日时限用完后，家长解锁/挑战成功发放奖励时长，不再清零每日已用时长。 */
    private void startRewardUnlock() {
        pref.startReward(pref.getRewardMinutesToday());
        unlockChild();
    }

    private void onChallengeComplete() {
        SessionPolicy p = policy();
        if (challengeWrong > pref.getChallengeMaxWrongToday()) {
            finishAnswerLog("fail");
            startChallengeRound();
            return;
        }
        finishAnswerLog("success");
        // 成功次数与奖励次数分开记：奖励受「每日奖励上限」约束
        boolean rewarded = pref.canRewardChallenge();
        pref.recordChallengeBadge(rewarded);
        updateChallengeBadges();
        if (p.voluntary()) {
            // 主动挑战：发完奖励时长就退出，不解锁、不重启自由窗口（D-40）
            if (rewarded) {
                int minutes = pref.getRewardMinutesToday();
                pref.startReward(minutes);
                Toast.makeText(this, getString(R.string.lock_challenge_reward,
                        getString(R.string.duration_minutes, minutes)),
                        Toast.LENGTH_LONG).show();
            } else {
                Toast.makeText(this, getString(R.string.lock_challenge_no_reward,
                                pref.getDailyChallengeRewards(), pref.getChallengeRewardLimitToday()),
                        Toast.LENGTH_LONG).show();
            }
            leaveVoluntaryRound();
            return;
        }
        if (rewarded) {
            startRewardUnlock();
            return;
        }
        // 今日奖励已用完：仍记录成功（金星），但不发放时长、不解锁
        Toast.makeText(this, getString(R.string.lock_challenge_no_reward,
                        pref.getDailyChallengeRewards(), pref.getChallengeRewardLimitToday()),
                Toast.LENGTH_LONG).show();
        startChallengeRound();
    }

    /** 主动挑战结束：提交本轮结果后退出答题，不弹通用「退出答题」提示；计时随 onPause 恢复。 */
    private void leaveVoluntaryRound() {
        submitPendingRoundResults();
        finish();
    }

    /** 刷新左上角挑战徽章：皇冠=有奖励，金星=已成功但今日奖励用完。 */
    private void updateChallengeBadges() {
        if (tvChallengeBadges == null) return;
        if (!pref.isChallengeBadgeVisible()) {
            // 家长关闭「显示徽章」：只影响显示，历史与奖励照常记录
            tvChallengeBadges.setVisibility(View.GONE);
            return;
        }
        if (!policy().badges()) {
            tvChallengeBadges.setVisibility(View.GONE);
            return;
        }
        // 集章期内的汇总（每天/每周/每月）；奖励上限仍按天，互不影响
        int[] counts = pref.getBadgeCounts();
        int rewards = counts[0];
        int success = counts[1];
        int done = Math.max(0, success - rewards);
        if (rewards <= 0 && done <= 0) {
            tvChallengeBadges.setVisibility(View.GONE);
            return;
        }
        boolean portrait = getResources().getConfiguration().orientation
                == Configuration.ORIENTATION_PORTRAIT;
        boolean phone = getResources().getConfiguration().smallestScreenWidthDp < 600;
        int maxPerRow = getResources().getInteger(R.integer.challenge_badges_per_row);
        float density = getResources().getDisplayMetrics().density;
        int width = getResources().getDisplayMetrics().widthPixels - Math.round(density * 32f);
        // 手机适当缩小；竖屏目标 10 个/行，手机横屏 12 个/行，电视最多 20 个/行
        int target = portrait ? 10 : (phone ? 12 : maxPerRow);
        int[] candidates = phone
                ? new int[]{28, 24, 22, 20}
                : new int[]{40, 32, 28, 24, 22, 20};
        int size = Math.round(density * candidates[candidates.length - 1]);
        for (int dp : candidates) {
            int px = Math.round(density * dp);
            if (width / Math.max(1, (int) (px * 1.5f)) >= target) {
                size = px;
                break;
            }
        }
        int perRow = Math.max(1, Math.min(maxPerRow, width / Math.max(1, (int) (size * 1.5f))));
        SpannableStringBuilder sb = new SpannableStringBuilder();
        int count = 0;
        for (int i = 0; i < rewards; i++) {
            appendChallengeBadge(sb, R.drawable.ic_challenge_crown,
                    R.color.challenge_reward_tint, size);
            count++;
            if (count % perRow == 0) sb.append('\n');
        }
        for (int i = 0; i < done; i++) {
            appendChallengeBadge(sb, R.drawable.ic_challenge_star,
                    R.color.challenge_done_tint, size);
            count++;
            if (count % perRow == 0) sb.append('\n');
        }
        tvChallengeBadges.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, size);
        tvChallengeBadges.setText(sb);
        tvChallengeBadges.setVisibility(View.VISIBLE);
        // 徽章覆盖在内容上方：允许遮挡文字，不压缩题目尺寸
        tvChallengeBadges.bringToFront();
    }

    private void appendChallengeBadge(SpannableStringBuilder sb, int drawableRes,
                                      int colorRes, int size) {
        Drawable d = ContextCompat.getDrawable(this, drawableRes);
        if (d == null) return;
        d = d.mutate();
        d.setBounds(0, 0, size, size);
        d.setTint(ContextCompat.getColor(this, colorRes));
        int start = sb.length();
        sb.append(' ');
        sb.setSpan(new ImageSpan(d, ImageSpan.ALIGN_BOTTOM), start, sb.length(),
                Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
        // 徽章之间留一点空隙
        int gapStart = sb.length();
        sb.append(' ');
        sb.setSpan(new RelativeSizeSpan(0.45f), gapStart, sb.length(),
                Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
    }

    private void startChallengeRound() {
        finishAnswerLog("fail");
        challengeMode = true;
        challengeWrong = 0;
        challengeResetPending = false;
        requiredCount = pref.getChallengeQuestionsToday();
        loadRound();
    }

    private void advanceChallengeQuestion() {
        waitingAdvance = false;
        roundIndex++;
        if (roundIndex >= round.size()) {
            onChallengeComplete();
        } else {
            loadCurrent();
        }
    }

    private void handleChallengeAnswer(boolean correct, int index) {
        if (correct) {
            optionButtons.get(index).setBackgroundResource(R.drawable.btn_option_correct);
            tvFeedback.setText(R.string.lock_feedback_correct);
            tvFeedback.setTextColor(getResources().getColor(R.color.correct_green));
            tvFeedback.setVisibility(View.VISIBLE);
            roundIndex++;
            if (roundIndex >= round.size()) {
                handler.postDelayed(this::onChallengeComplete, 700);
            } else {
                handler.postDelayed(this::loadCurrent, 900);
            }
            focusFirstOption();
            return;
        }

        challengeWrong++;
        optionButtons.get(index).setBackgroundResource(R.drawable.btn_option_wrong);
        for (int i = 0; i < currentOptions.size() && i < optionButtons.size(); i++) {
            if (currentOptions.get(i).equals(current.answer)) {
                optionButtons.get(i).setBackgroundResource(R.drawable.btn_option_correct);
                break;
            }
        }
        String fb = getString(R.string.lock_wrong_answer, current.answer);
        if (current.explanation != null && !current.explanation.isEmpty()) {
            fb += " " + current.explanation;
        }
        boolean reset = challengeWrong > pref.getChallengeMaxWrongToday();
        if (reset) {
            fb += getString(R.string.lock_challenge_exceeded);
        } else {
            fb += getString(R.string.lock_challenge_progress, challengeWrong, pref.getChallengeMaxWrongToday());
        }
        if (pref.isWrongAdvanceDelay()) {
            int sec = pref.getWrongDelaySeconds();
            fb += getString(R.string.lock_continue_delay, sec);
            handler.postDelayed(reset ? this::startChallengeRound : this::advanceChallengeQuestion,
                    sec * 1000L);
        } else {
            challengeResetPending = reset;
            fb += getString(R.string.lock_continue_manual);
            waitingAdvance = true;
        }
        tvFeedback.setText(fb);
        tvFeedback.setTextColor(getResources().getColor(R.color.wrong_red));
        tvFeedback.setVisibility(View.VISIBLE);
        focusFirstOption();
    }

    // ==================== 家长PIN ====================

    private void showPinPad() {
        layoutMain.setVisibility(View.GONE);
        layoutPin.setVisibility(View.VISIBLE);
        pinInput.setLength(0);
        updatePinDisplay();
    }

    private void onPinDigit(int digit) {
        if (pinInput.length() < 4) {
            pinInput.append(digit);
            updatePinDisplay();
            if (pinInput.length() == 4) {
                handler.postDelayed(this::checkPin, 200);
            }
        }
    }

    private void updatePinDisplay() {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 4; i++) {
            sb.append(i < pinInput.length() ? "●" : "○");
            if (i < 3) sb.append("  ");
        }
        tvPinDisplay.setText(sb.toString());
    }

    private void checkPin() {
        if (pref.isPinLocked()) {
            long remainingSec = pref.getPinLockRemainingMillis() / 1000;
            Toast.makeText(this, getString(R.string.lock_pin_locked, remainingSec), Toast.LENGTH_SHORT).show();
            pinInput.setLength(0);
            updatePinDisplay();
            return;
        }
        if (pinInput.toString().equals(pref.getParentPin())) {
            pref.resetPinFailures();
            // PIN 仅临时放行：保持孩子模式，进入自由窗口，到点再次锁屏。
            // 永久"不弹题"请在设置中切换到家长模式。
            unlockParent();
        } else {
            pref.recordPinFailure();
            Toast.makeText(this, R.string.pin_wrong, Toast.LENGTH_SHORT).show();
            pinInput.setLength(0);
            updatePinDisplay();
        }
    }

    // ==================== 防绕过 ====================

    private static final long RELOCK_DELAY_MS = 800;

    private final Runnable reLockRunnable = new Runnable() {
        @Override
        public void run() {
            if (pref.isLocked()) {
                Intent lockIntent = new Intent(LockScreenActivity.this, LockScreenActivity.class);
                lockIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
                startActivity(lockIntent);
            }
        }
    };

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        if (intent.getBooleanExtra(EXTRA_AFTER_UNLOCK, false)) {
            recreate();
            return;
        }
        boolean nowPromptOnly = intent.getBooleanExtra(EXTRA_PROMPT_ONLY, false);
        if (nowPromptOnly != promptOnlyMode) {
            if (promptOnlyMode && !nowPromptOnly) {
                // 提示页 → 锁屏页：布局不同，只能重建
                recreate();
                return;
            }
            // 锁屏页收到「仅提示」Intent：忽略差异，走内嵌提示，保留当前答题进度（D-17）
        }
        if (promptOnlyMode) {
            onPromptsChanged();
            return;
        }
        boolean nowPractice = intent.getBooleanExtra(EXTRA_PRACTICE, false);
        if (nowPractice != policy().voluntary()) {
            origin = nowPractice ? Origin.VOLUNTARY
                    : (pref.isDailyLimitReached() ? Origin.TIMEOUT : Origin.INTERVAL);
            applyPracticeUi();
            loadRound();
        }
        // 锁屏模式下旧 Activity 被复用（singleTask）时，也要把待显示提示画出来
        if (PromptManager.isShowing()) {
            handler.post(this::onPromptsChanged);
        }
    }

    @Override
    public void onBackPressed() {
        if (promptLayer != null || promptOnlyMode) {
            handlePromptAction();
            return;
        }
        if (policy().voluntary()) {
            // 主动答题：返回键等同于「退出答题」
            exitPractice();
            return;
        }
        if (layoutPin.getVisibility() == View.VISIBLE) {
            layoutPin.setVisibility(View.GONE);
            layoutMain.setVisibility(View.VISIBLE);
            pinInput.setLength(0);
            updatePinDisplay();
            focusFirstOption();
        }
        // 锁屏主界面按返回不退出
    }

    @Override
    protected void onPause() {
        promptHostResumed = false;
        super.onPause();
        // 答题界面离开前台：允许守护服务重新显示覆盖层
        LockService.setLockScreenVisible(false);
        if (promptOnlyMode) {
            resumeTimerForPrompt();
            return;
        }
        if (policy().pauseTimer()) {
            // 离开答题界面（退出/返回桌面/答完）→ 计时继续
            resumeTimerForPractice();
        } else if (pref.isLocked()) {
            handler.postDelayed(reLockRunnable, RELOCK_DELAY_MS);
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        promptHostResumed = true;
        updateChallengeBadges();
        if (promptOnlyMode) {
            pauseTimerForPrompt();
            LockService.setLockScreenVisible(true);
            hideSystemUI();
            return;
        }
        handler.removeCallbacks(reLockRunnable);
        // 答题界面在前台：收起并暂停覆盖层，避免挡在答题界面上面
        LockService.setLockScreenVisible(true);
        // 主动答题期间暂停锁屏倒计时
        pauseTimerForPractice();
        hideSystemUI();
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) hideSystemUI();
    }

    @Override
    public void onUserLeaveHint() {
        super.onUserLeaveHint();
        if (promptOnlyMode) {
            PromptManager.Prompt closed = PromptManager.current();
            PromptManager.clear();
            suppressClosedPrompt(closed);
            finish();
        }
    }

    /** 日程切到家长时段时，由 LockService 关闭残留的锁屏页；主动答题独立于锁屏，不受影响。 */
    public static void finishForScheduleParent() {
        final LockScreenActivity activity = currentInstance;
        if (activity == null) return;
        activity.runOnUiThread(() -> {
            // 主动答题/挑战不参与锁屏解锁，日程切家长时段不能把练习页一起关掉
            if (!activity.isFinishing() && !activity.policy().voluntary()) activity.finish();
        });
    }

    @Override
    protected void onDestroy() {
        resumeTimerForPrompt();
        if (currentInstance == this) currentInstance = null;
        handler.removeCallbacksAndMessages(null);
        roundGeneration++; // 让仍在后台的取题结果失效
        finishAnswerLog("abort");
        if (promptLayer != null) {
            ViewGroup parent = (ViewGroup) promptLayer.getParent();
            if (parent != null) parent.removeView(promptLayer);
            promptLayer = null;
        }
        PromptManager.unregisterHost(this);
        try {
            unregisterReceiver(remoteUnlockReceiver);
        } catch (Exception ignore) {
        }
        super.onDestroy();
    }

    private void hideSystemUI() {
        View decorView = getWindow().getDecorView();
        int uiOptions = View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                | View.SYSTEM_UI_FLAG_FULLSCREEN
                | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY;
        decorView.setSystemUiVisibility(uiOptions);
    }
}
