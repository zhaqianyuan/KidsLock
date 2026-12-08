package com.kidslock.app;

import android.Manifest;
import android.app.AlertDialog;
import android.app.NotificationManager;
import android.app.admin.DevicePolicyManager;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.net.Uri;
import android.os.PowerManager;
import android.provider.Settings;
import android.content.ComponentName;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.res.Configuration;
import android.os.Build;
import android.os.Bundle;
import android.util.Log;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.BaseAdapter;
import android.widget.GridLayout;
import android.widget.GridView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.app.NotificationManagerCompat;

import java.net.ServerSocket;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * 设置主界面（改造版）。
 * 家长可配置：运行模式、孩子年级/科目、出题间隔、解锁题数、PIN。
 * 并可在"孩子模式/家长模式"之间切换。
 */
public class MainActivity extends AppCompatActivity {

    private PrefManager pref;
    private QuestionBank bank;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private String pendingAdjustToast;
    private final Runnable adjustToastRunnable = new Runnable() {
        @Override
        public void run() {
            if (pendingAdjustToast != null) {
                toast(pendingAdjustToast);
                pendingAdjustToast = null;
            }
        }
    };
    private String lastSubjectScopeSignature;

    private TextView tvStatus, tvRemaining, tvMode, tvGrade, tvSubjects, tvInterval, tvUnlockCount;
    private TextView tvNotificationAccessStatus, tvAppBlockStatus;
    private Button btnQuizOrientation;
    private static final String[] QUIZ_ORIENTATION_VALUES = {
            PrefManager.QUIZ_ORIENTATION_AUTO,
            PrefManager.QUIZ_ORIENTATION_LANDSCAPE,
            PrefManager.QUIZ_ORIENTATION_PORTRAIT
    };
    private String[] quizOrientationLabels() {
        return new String[]{
                getString(R.string.orientation_auto),
                getString(R.string.orientation_landscape),
                getString(R.string.orientation_portrait)};
    }
    private TextView tvSubjectCoverageHint;
    private final Map<String, int[]> onlineAvailability = new HashMap<>();
    private String availabilityKey = "";
    /** 在线题量检查失败后的最早重试时间，避免每 10 秒打一次网络（复审 N-55）。 */
    private long availabilityRetryAt = 0L;
    private static final long AVAILABILITY_RETRY_MS = 60_000L;
    /** 每次发请求 +1，用于丢弃过期回调（P-33）。 */
    private int availabilityGeneration = 0;
    private boolean availabilityChecked = false;
    private TextView tvVersion;
    private TextView tvOnline;
    private LinearLayout layoutSubjectScope;
    /** 出题范围：是否包含待复核题（D-42）。 */
    private CheckBox cbIncludeReviewPending;
    private Button btnModeToggle, btnScheduleMode, btnGradeDown, btnGradeUp;
    private TextView tvScheduleHint, tvScheduleSummary;
    private View scheduleSummaryBox;
    private Button btnEnableChild, btnPracticeQuiz;
    private Button btnAdvanceDelay, btnAdvanceManual, btnDelayMinus, btnDelayPlus;
    private TextView tvDelaySeconds;
    private Button btnConfigOnline, btnToggleOnline;
    private Button btnUninstallBlock;
    private TextView tvUninstallStatus;
    private Button btnAccessibilitySettings, btnOverlaySettings;
    private TextView tvAccessibilityStatus, tvOverlayStatus, tvRestrictedSettingsHelp, tvFullScreenHint;
    private TextView tvBootStatus, tvHeartbeatStatus, tvBatteryStatus, tvNotifyStatus, tvSafetyWarning;
    private TextView tvLockStatus, tvBootHint;
    private Button btnBatteryOptimization, btnNotificationPermission, btnFullScreenIntent, btnAppDetails, btnAutoStartToggle, btnBootTest, btnSetHome;
    private TextView tvHomeStatus;
    private TextView tvDailyLimitStatus, tvDailyHours, tvDailyMinutes, tvDailyStats, tvDailyWatch;
    private Button btnDailyLimitToggle, btnDailyHourMinus, btnDailyHourPlus, btnDailyMinMinus, btnDailyMinPlus;
    private TextView tvRewardDuration, tvRewardHours, tvRewardMinutes, tvChallengeQuestions, tvChallengeWrong;
    private TextView tvChallengeRewardLimit;
    private Button btnChallengeToggle, btnChallengeQMinus, btnChallengeQPlus;
    private Button btnChallengeWrongMinus, btnChallengeWrongPlus;
    private Button btnChallengeRewardLimitToggle, btnChallengeRewardLimitMinus, btnChallengeRewardLimitPlus;
    private Button btnBadgePeriod;
    private Button btnChallengeBadgeVisible;
    private Button btnIntervalLockMode;
    private Button btnIntervalWhitelist;
    private TextView tvIntervalWhitelistHint;
    private Button btnTitleApps;
    private Button btnRewardHourMinus, btnRewardHourPlus, btnRewardMinMinus, btnRewardMinPlus;
    private Button btnResetReward;
    private Button btnReleaseOwner;
    private TextView tvWebStatus;
    private Button btnWebToggle, btnWebPort;
    private TextView tvEditModeStatus;
    private TextView tvDefaultPinWarning;

    // 出题间隔步进按钮
    private Button btnIntervalMinus10, btnIntervalMinus1, btnIntervalPlus1, btnIntervalPlus10;
    // 桌面模式应用筛选
    private LinearLayout layoutAppFilterSection, layoutAppFilter;
    private TextView tvAppFilterStatus;
    private Button btnAppFilterAll, btnAppFilterNone, btnAppFilterChoose;
    private Button btnNotificationAccess, btnAppBlockToggle, btnAppBlockChoose, btnTitleBlockToggle;
    private AlertDialog appBlockDialog;
    private TextView tvTitleBlockStatus;
    private final Map<String, String> appLabelCache = new HashMap<>();
    private final List<View> appFilterTiles = new ArrayList<>();
    private final List<String> appFilterPackages = new ArrayList<>();
    private final List<String> appFilterLabels = new ArrayList<>();
    private boolean appFilterBuilt;
    /** 应用筛选宫格每行数量。 */
    private static final int FILTER_COLUMNS = 10;
    /** 设置模式：家长模式下再次验证 PIN 才能改配置，30 秒无操作自动退出。 */
    private boolean editMode;
    private long editModeDeadline;
    private boolean pendingAccessibilityCheck;
    /** 刚从系统电池优化弹窗返回，等待复检（D-14）。 */
    private boolean pendingBatteryCheck;
    private boolean openingAppPicker;
    /** ADB 帮助页打开期间保留设置模式，倒计时继续。 */
    private boolean openingAdbHelp;
    private static final int REQ_APP_PICKER = 0x51;
    private static final int REQ_DESKTOP_PICKER = 0x52;
    private static final int REQ_TITLE_PICKER = 0x53;
    private static final int REQ_INTERVAL_PICKER = 0x54;

    /** 设置页每秒刷新一次：只更新倒计时等廉价信息，完整刷新每 N 秒一次。 */
    private static final int FULL_REFRESH_TICKS = 10;
    private int tickCount;

    /** Web 远程启动后多久确认端口在监听（DECISIONS D-13）。 */
    private static final long WEB_START_CHECK_MS = 2000L;
    /** 启动宽限期：期间显示「启动中」，避免慢设备被误判为失败。 */
    private static final long WEB_START_GRACE_MS = 12_000L;
    private int webStartFailures;
    private long webStartAt;
    private boolean webStartDialogShown;
    private final Runnable webStartCheck = new Runnable() {
        @Override
        public void run() {
            if (!pref.isWebRemoteEnabled()) {
                webStartFailures = 0;
                return;
            }
            if (WebRemoteService.isHttpListening() || WebRemoteService.isHttpRunning()) {
                webStartFailures = 0;
                return;
            }
            if (System.currentTimeMillis() - webStartAt < WEB_START_GRACE_MS) {
                // 宽限期内继续等：电视盒子首次启动可能超过 4 秒
                webStartFailures = 0;
                updateStatus();
                handler.postDelayed(this, 1000);
                return;
            }
            webStartFailures++;
            if (webStartDialogShown) return;
            webStartDialogShown = true;
            showWebStartFailedDialog();
        }
    };

    private final Runnable updateRunnable = new Runnable() {
        @Override
        public void run() {
            tickCount++;
            updateRuntimeStatus();
            if (tickCount % FULL_REFRESH_TICKS == 0) updateStatus();
            handler.postDelayed(this, 1000);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        pref = new PrefManager(this);
        if (!ensureUnlocked()) return;

        DeviceHeartbeat.start(this);
        UpdateManager.cleanupStaleFiles(this);
        UpdateManager.recordStartupVersion(this);
        UpdateManager.checkPending(this);
        bank = QuestionBank.loadFromAssets(this);

        // 恢复防卸载策略（只有设备所有者 + 设置开启时才生效）
        if (pref.isUninstallBlocked() && isAnyOwner()) {
            applyUninstallBlock(true);
        }

        setContentView(R.layout.activity_main);
        applyResponsiveLayout();
        initViews();
        showVersion();
        setupListeners();
        rebuildSubjectScope();
        updateStatus();
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        if (pref == null || !ensureUnlocked()) return;
    }

    /** 锁屏时统一跳回锁屏页，避免设置页被通知/最近任务/外部 Intent 拉回前台。 */
    private boolean ensureUnlocked() {
        if (pref == null || !pref.isLocked()) return true;
        Intent lockIntent = new Intent(this, LockScreenActivity.class);
        lockIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                | Intent.FLAG_ACTIVITY_CLEAR_TOP
                | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        // 前台启动最可靠，这里保留直接拉起；D-17 统一入口负责后台场景
        try {
            startActivity(lockIntent);
        } catch (Exception e) {
            Log.w("MainActivity", "start lock screen failed", e);
        }
        // 拉起失败也关页：后台启动被系统拦截时 startActivity 不会抛异常，
        // 保留设置页反而降低防护（D-16 已定位为系统杀进程，与本处无关）。
        finishAndRemoveTask();
        return false;
    }

    @Override
    protected void onDestroy() {
        if (pref != null) pref.setSettingsVisible(false);
        handler.removeCallbacksAndMessages(null);
        if (appBlockDialog != null) {
            try {
                appBlockDialog.dismiss();
            } catch (Exception ignore) {
            }
            appBlockDialog = null;
        }
        super.onDestroy();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (pref == null || !ensureUnlocked()) return;
        if (openingAppPicker && editMode) {
            openingAppPicker = false;
            resetEditTimeout();
        }
        if (openingAdbHelp) {
            openingAdbHelp = false;
            if (editMode && System.currentTimeMillis() >= editModeDeadline) {
                editMode = false;
                handler.removeCallbacks(editTimeoutRunnable);
                toast(getString(R.string.settings_toast_19));
            }
        }
        pref.setSettingsVisible(true);
        refreshSubjectScopeIfChanged();
        maybeWarnAccessibility();
        // 兜底：进程被系统/ROM 清理后，重新打开设置页也能把锁屏/计时服务拉起来；
        // 主动答题异常退出残留的暂停状态也在这里恢复，避免计时永久冻结。
        if (pref.isChildMode()) {
            if (pref.isTimerPaused() && !pref.isLocked()) {
                pref.resumeTimer();
            }
            if (pref.isLocked() || pref.isTimerActive()) {
                startLockService();
            }
        }
        // 桌面模式不在这里自动关闭：之前「发现默认桌面不是本应用就自动关闭」的逻辑
        // 会在从设置返回桌面时偶发禁用 HOME 别名，导致系统弹「选择主界面应用」。
        // 现在只提示状态，由用户手动开关。
        if (pref.isWebRemoteEnabled()) {
            startWebService();
        }
        if (pendingBatteryCheck) {
            // 系统弹窗可能不触发 onResume 的时机差异，这里再兜一次
            handler.post(this::checkBatteryOptimizationApplied);
        }
        if (pendingAccessibilityCheck) {
            pendingAccessibilityCheck = false;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !isAccessibilityEnabled()) {
                showRestrictedSettingsHelp();
            }
        }
        // 从系统设置返回时立即刷新权限按钮状态（原来要等 10 秒的完整刷新）
        updateStatus();
        handler.post(updateRunnable);
    }

    @Override
    public void onUserInteraction() {
        super.onUserInteraction();
        if (editMode) resetEditTimeout();
    }

    @Override
    protected void onPause() {
        super.onPause();
        pref.setSettingsVisible(false);
        handler.removeCallbacks(updateRunnable);
        handler.removeCallbacks(adjustToastRunnable);
        // 离开设置页自动退出设置模式；进入应用选择页时保留设置模式
        if (openingAppPicker) {
            handler.removeCallbacks(editTimeoutRunnable);
        } else if (openingAdbHelp) {
            // 帮助页打开期间不退出、不重置，倒计时继续
        } else if (editMode) {
            editMode = false;
            handler.removeCallbacks(editTimeoutRunnable);
        }
    }

    private void initViews() {
        tvStatus = findViewById(R.id.tvStatus);
        tvVersion = findViewById(R.id.tvVersion);
        tvRemaining = findViewById(R.id.tvRemaining);
        tvMode = findViewById(R.id.tvMode);
        tvGrade = findViewById(R.id.tvGrade);
        tvSubjects = findViewById(R.id.tvSubjects);
        tvSubjectCoverageHint = findViewById(R.id.tvSubjectCoverageHint);
        layoutSubjectScope = findViewById(R.id.layoutSubjectScope);
        cbIncludeReviewPending = findViewById(R.id.cbIncludeReviewPending);
        if (cbIncludeReviewPending != null) {
            cbIncludeReviewPending.setChecked(pref.isIncludeReviewPending());
            cbIncludeReviewPending.setOnClickListener(v -> {
                if (!requireEditMode()) {
                    cbIncludeReviewPending.setChecked(pref.isIncludeReviewPending());
                    return;
                }
                pref.setIncludeReviewPending(cbIncludeReviewPending.isChecked());
                updateStatus();
            });
        }
        tvInterval = findViewById(R.id.tvInterval);
        tvUnlockCount = findViewById(R.id.tvUnlockCount);
        btnQuizOrientation = findViewById(R.id.btnQuizOrientation);
        updateQuizOrientationButton();
        btnModeToggle = findViewById(R.id.btnModeToggle);
        btnScheduleMode = findViewById(R.id.btnScheduleMode);
        tvScheduleHint = findViewById(R.id.tvScheduleHint);
        tvScheduleSummary = findViewById(R.id.tvScheduleSummary);
        scheduleSummaryBox = findViewById(R.id.scheduleSummaryBox);
        btnGradeDown = findViewById(R.id.btnGradeDown);
        btnGradeUp = findViewById(R.id.btnGradeUp);
        btnEnableChild = findViewById(R.id.btnEnableChild);
        btnPracticeQuiz = findViewById(R.id.btnPracticeQuiz);
        tvOnline = findViewById(R.id.tvOnline);
        btnConfigOnline = findViewById(R.id.btnConfigOnline);
        btnToggleOnline = findViewById(R.id.btnToggleOnline);
        btnAdvanceDelay = findViewById(R.id.btnAdvanceDelay);
        btnAdvanceManual = findViewById(R.id.btnAdvanceManual);
        btnDelayMinus = findViewById(R.id.btnDelayMinus);
        btnDelayPlus = findViewById(R.id.btnDelayPlus);
        tvDelaySeconds = findViewById(R.id.tvDelaySeconds);
        tvEditModeStatus = findViewById(R.id.tvEditModeStatus);
        tvDefaultPinWarning = findViewById(R.id.tvDefaultPinWarning);
        btnUninstallBlock = findViewById(R.id.btnUninstallBlock);
        tvUninstallStatus = findViewById(R.id.tvUninstallStatus);
        btnReleaseOwner = findViewById(R.id.btnReleaseOwner);
        btnAccessibilitySettings = findViewById(R.id.btnAccessibilitySettings);
        btnOverlaySettings = findViewById(R.id.btnOverlaySettings);
        tvAccessibilityStatus = findViewById(R.id.tvAccessibilityStatus);
        tvRestrictedSettingsHelp = findViewById(R.id.tvRestrictedSettingsHelp);
        tvOverlayStatus = findViewById(R.id.tvOverlayStatus);
        tvFullScreenHint = findViewById(R.id.tvFullScreenHint);

        // 自启动与后台（诊断）
        tvBootStatus = findViewById(R.id.tvBootStatus);
        tvHeartbeatStatus = findViewById(R.id.tvHeartbeatStatus);
        tvBatteryStatus = findViewById(R.id.tvBatteryStatus);
        tvNotifyStatus = findViewById(R.id.tvNotifyStatus);
        tvSafetyWarning = findViewById(R.id.tvSafetyWarning);
        tvLockStatus = findViewById(R.id.tvLockStatus);
        tvBootHint = findViewById(R.id.tvBootHint);
        btnBatteryOptimization = findViewById(R.id.btnBatteryOptimization);
        btnFullScreenIntent = findViewById(R.id.btnFullScreenIntent);
        btnNotificationPermission = findViewById(R.id.btnNotificationPermission);
        btnAppDetails = findViewById(R.id.btnAppDetails);
        btnAutoStartToggle = findViewById(R.id.btnAutoStartToggle);
        btnBootTest = findViewById(R.id.btnBootTest);
        btnSetHome = findViewById(R.id.btnSetHome);
        tvHomeStatus = findViewById(R.id.tvHomeStatus);
        tvDailyLimitStatus = findViewById(R.id.tvDailyLimitStatus);
        tvDailyHours = findViewById(R.id.tvDailyHours);
        tvDailyMinutes = findViewById(R.id.tvDailyMinutes);
        tvDailyStats = findViewById(R.id.tvDailyStats);
        tvDailyWatch = findViewById(R.id.tvDailyWatch);
        btnDailyLimitToggle = findViewById(R.id.btnDailyLimitToggle);
        btnDailyHourMinus = findViewById(R.id.btnDailyHourMinus);
        btnDailyHourPlus = findViewById(R.id.btnDailyHourPlus);
        btnDailyMinMinus = findViewById(R.id.btnDailyMinMinus);
        btnDailyMinPlus = findViewById(R.id.btnDailyMinPlus);
        tvRewardDuration = findViewById(R.id.tvRewardDuration);
        tvRewardHours = findViewById(R.id.tvRewardHours);
        tvRewardMinutes = findViewById(R.id.tvRewardMinutes);
        tvChallengeQuestions = findViewById(R.id.tvChallengeQuestions);
        tvChallengeWrong = findViewById(R.id.tvChallengeWrong);
        btnChallengeToggle = findViewById(R.id.btnChallengeToggle);
        btnChallengeQMinus = findViewById(R.id.btnChallengeQMinus);
        btnChallengeQPlus = findViewById(R.id.btnChallengeQPlus);
        btnChallengeWrongMinus = findViewById(R.id.btnChallengeWrongMinus);
        btnChallengeWrongPlus = findViewById(R.id.btnChallengeWrongPlus);
        tvChallengeRewardLimit = findViewById(R.id.tvChallengeRewardLimit);
        btnChallengeRewardLimitToggle = findViewById(R.id.btnChallengeRewardLimitToggle);
        btnChallengeRewardLimitMinus = findViewById(R.id.btnChallengeRewardLimitMinus);
        btnChallengeRewardLimitPlus = findViewById(R.id.btnChallengeRewardLimitPlus);
        btnBadgePeriod = findViewById(R.id.btnBadgePeriod);
        btnChallengeBadgeVisible = findViewById(R.id.btnChallengeBadgeVisible);
        btnIntervalLockMode = findViewById(R.id.btnIntervalLockMode);
        btnIntervalWhitelist = findViewById(R.id.btnIntervalWhitelist);
        tvIntervalWhitelistHint = findViewById(R.id.tvIntervalWhitelistHint);
        btnTitleApps = findViewById(R.id.btnTitleApps);
        btnRewardHourMinus = findViewById(R.id.btnRewardHourMinus);
        btnRewardHourPlus = findViewById(R.id.btnRewardHourPlus);
        btnRewardMinMinus = findViewById(R.id.btnRewardMinMinus);
        btnRewardMinPlus = findViewById(R.id.btnRewardMinPlus);
        btnResetReward = findViewById(R.id.btnResetReward);
        tvWebStatus = findViewById(R.id.tvWebStatus);
        btnWebToggle = findViewById(R.id.btnWebToggle);
        btnWebPort = findViewById(R.id.btnWebPort);

        btnIntervalMinus10 = findViewById(R.id.btnIntervalMinus10);
        btnIntervalMinus1 = findViewById(R.id.btnIntervalMinus1);
        btnIntervalPlus1 = findViewById(R.id.btnIntervalPlus1);
        btnIntervalPlus10 = findViewById(R.id.btnIntervalPlus10);

        layoutAppFilterSection = findViewById(R.id.layoutAppFilterSection);
        layoutAppFilter = findViewById(R.id.layoutAppFilter);
        tvAppFilterStatus = findViewById(R.id.tvAppFilterStatus);
        btnAppFilterAll = findViewById(R.id.btnAppFilterAll);
        btnAppFilterNone = findViewById(R.id.btnAppFilterNone);
        btnAppFilterChoose = findViewById(R.id.btnAppFilterChoose);
        tvNotificationAccessStatus = findViewById(R.id.tvNotificationAccessStatus);
        tvAppBlockStatus = findViewById(R.id.tvAppBlockStatus);
        btnNotificationAccess = findViewById(R.id.btnNotificationAccess);
        btnAppBlockToggle = findViewById(R.id.btnAppBlockToggle);
        btnAppBlockChoose = findViewById(R.id.btnAppBlockChoose);
        btnTitleBlockToggle = findViewById(R.id.btnTitleBlockToggle);
        tvTitleBlockStatus = findViewById(R.id.tvTitleBlockStatus);
    }

    private void setupListeners() {
        if (btnQuizOrientation != null) {
            btnQuizOrientation.setOnClickListener(v -> {
                if (!requireEditMode()) return;
                showQuizOrientationDialog();
            });
        }
        btnScheduleMode.setOnClickListener(v -> {
            if (pref.isChildMode()) {
                verifyParentPin("切换到日程模式", this::enterScheduleMode);
            } else {
                enterScheduleMode();
            }
        });
        btnModeToggle.setOnClickListener(v -> {
            if (pref.isChildMode()) {
                verifyParentPin(getString(R.string.settings_switch_parent_pin), this::enterParentMode);
            } else {
                // 家长模式 → 孩子模式：不需要 PIN，立即开始自由观看计时
                pref.setMode(PrefManager.MODE_CHILD);
                exitEditMode();
                pref.startTimer(pref.getIntervalMinutes());
                startLockService();
                updateStatus();
                toast(getString(R.string.settings_switch_child, pref.getIntervalMinutes()));
            }
        });

        // 年级调整（1~9）：仅家长模式可改
        btnGradeDown.setOnClickListener(v -> {
            if (!requireEditMode()) return;
            int grade = Math.max(1, pref.getGrade() - 1);
            pref.setGrade(grade);
            normalizeScopeForGrade(grade);
            rebuildSubjectScope();
            updateStatus();
        });
        btnGradeUp.setOnClickListener(v -> {
            if (!requireEditMode()) return;
            int grade = Math.min(9, pref.getGrade() + 1);
            pref.setGrade(grade);
            normalizeScopeForGrade(grade);
            rebuildSubjectScope();
            updateStatus();
        });

        // 出题间隔：1~120 分钟，±1 / ±10 步进调节
        btnIntervalMinus10.setOnClickListener(v -> changeInterval(-10));
        btnIntervalMinus1.setOnClickListener(v -> changeInterval(-1));
        btnIntervalPlus1.setOnClickListener(v -> changeInterval(1));
        btnIntervalPlus10.setOnClickListener(v -> changeInterval(10));

        // 每日自由观看总时长限制：1 分钟 ~ 23 小时 59 分，0:00 等效关闭
        btnDailyLimitToggle.setOnClickListener(v -> {
            if (!requireEditMode()) return;
            if (pref.isDailyLimitEnabled()) {
                pref.setDailyLimitEnabled(false);
                toast(getString(R.string.settings_daily_off));
            } else {
                if (pref.getDailyLimitMinutes() <= 0) {
                    pref.setDailyLimitMinutes(60);
                }
                pref.setDailyLimitEnabled(true);
                toast(getString(R.string.settings_daily_on));
            }
            updateStatus();
        });
        btnDailyHourMinus.setOnClickListener(v -> changeDailyLimitMinutes(-60));
        btnDailyHourPlus.setOnClickListener(v -> changeDailyLimitMinutes(60));
        btnDailyMinMinus.setOnClickListener(v -> changeDailyLimitMinutes(-1));
        btnDailyMinPlus.setOnClickListener(v -> changeDailyLimitMinutes(1));

        btnRewardHourMinus.setOnClickListener(v -> changeRewardMinutes(-60));
        btnRewardHourPlus.setOnClickListener(v -> changeRewardMinutes(60));
        btnRewardMinMinus.setOnClickListener(v -> changeRewardMinutes(-1));
        btnRewardMinPlus.setOnClickListener(v -> changeRewardMinutes(1));
        btnResetReward.setOnClickListener(v -> {
            if (!requireEditMode()) return;
            pref.resetRewardRemaining();
            if (pref.isDailyLimitReached()) {
                LockService.requestLockNow(this);
                toast(getString(R.string.settings_reward_reset_locked));
            } else {
                toast(getString(R.string.settings_reward_reset));
            }
            updateStatus();
        });
        btnChallengeToggle.setOnClickListener(v -> {
            if (!requireEditMode()) return;
            pref.setChallengeEnabled(!pref.isChallengeEnabled());
            updateStatus();
        });
        btnChallengeQMinus.setOnClickListener(v -> changeChallengeQuestions(-5));
        btnChallengeQPlus.setOnClickListener(v -> changeChallengeQuestions(5));
        btnChallengeWrongMinus.setOnClickListener(v -> changeChallengeWrong(-1));
        btnChallengeWrongPlus.setOnClickListener(v -> changeChallengeWrong(1));
        btnChallengeRewardLimitToggle.setOnClickListener(v -> {
            if (!requireEditMode()) return;
            pref.setChallengeRewardLimitEnabled(!pref.isChallengeRewardLimitEnabled());
            updateStatus();
        });
        btnChallengeRewardLimitMinus.setOnClickListener(v -> changeChallengeRewardLimit(-1));
        btnChallengeRewardLimitPlus.setOnClickListener(v -> changeChallengeRewardLimit(1));
        btnBadgePeriod.setOnClickListener(v -> cycleBadgePeriod());
        btnChallengeBadgeVisible.setOnClickListener(v -> {
            if (!requireEditMode()) return;
            pref.setChallengeBadgeVisible(!pref.isChallengeBadgeVisible());
            updateStatus();
        });
        btnIntervalLockMode.setOnClickListener(v -> cycleIntervalLockMode());
        btnIntervalWhitelist.setOnClickListener(v -> openIntervalWhitelistPicker());
        btnTitleApps.setOnClickListener(v -> openTitleAppsPicker());

        // 桌面应用筛选：全选 / 全不选
        if (btnNotificationAccess != null) {
            btnNotificationAccess.setOnClickListener(v -> {
                if (!requireEditMode()) return;
                if (isNotificationAccessEnabled()) {
                    confirmDisable(getString(R.string.settings_notif_disable_title), getString(R.string.settings_notif_disable_message),
                            () -> openNotificationAccessSettings(true));
                } else {
                    openNotificationAccessSettings(false);
                }
            });
        }
        if (btnAppBlockToggle != null) {
            btnAppBlockToggle.setOnClickListener(v -> {
                if (!requireEditMode()) return;
                if (!pref.isAppBlockEnabled() && !isAccessibilityEnabled()) {
                    toast(getString(R.string.settings_need_accessibility_app));
                    return;
                }
                if (!pref.isAppBlockEnabled() && pref.getBlockedApps().isEmpty()) {
                    toast(getString(R.string.settings_select_apps));
                    return;
                }
                boolean enabled = !pref.isAppBlockEnabled();
                pref.setAppBlockEnabled(enabled);
                updateStatus();
                toast(getString(enabled ? R.string.settings_app_block_on : R.string.settings_app_block_off));
            });
        }
        if (btnTitleBlockToggle != null) {
            btnTitleBlockToggle.setOnClickListener(v -> {
                if (!requireEditMode()) return;
                if (!pref.isTitleBlockEnabled() && !isAccessibilityEnabled()) {
                    toast(getString(R.string.settings_need_accessibility_title));
                    return;
                }
                if (!pref.isTitleBlockEnabled() && !isNotificationAccessEnabled()) {
                    toast(getString(R.string.settings_need_notification));
                    return;
                }
                boolean enabled = !pref.isTitleBlockEnabled();
                pref.setTitleBlockEnabled(enabled);
                updateStatus();
                toast(getString(enabled ? R.string.settings_title_block_on : R.string.settings_title_block_off));
            });
        }
        if (btnAppBlockChoose != null) {
            btnAppBlockChoose.setOnClickListener(v -> {
                if (!requireEditMode()) return;
                openAppBlockPicker();
            });
        }

        if (btnAppFilterChoose != null) {
            btnAppFilterChoose.setOnClickListener(v -> {
                if (!requireEditMode()) return;
                openDesktopAppPicker();
            });
        }
        btnAppFilterAll.setOnClickListener(v -> {
            if (!requireEditMode()) return;
            pref.setAppFilter(new HashSet<>(appFilterPackages));
            refreshAppFilterTiles();
            updateStatus();
            toast(getString(R.string.settings_toast_1));
        });
        btnAppFilterNone.setOnClickListener(v -> {
            if (!requireEditMode()) return;
            pref.setAppFilter(new HashSet<String>());
            refreshAppFilterTiles();
            updateStatus();
            toast(getString(R.string.settings_toast_2));
        });

        // 解锁题数
        int[] countButtons = {R.id.btnUnlock3, R.id.btnUnlock5, R.id.btnUnlock10};
        int[] countValues = {3, 5, 10};
        for (int i = 0; i < countButtons.length; i++) {
            final int count = countValues[i];
            findViewById(countButtons[i]).setOnClickListener(v -> {
                if (!requireEditMode()) return;
                pref.setUnlockCount(count);
                updateStatus();
                toast(getString(R.string.settings_unlock_count, count));
            });
        }

        // 答错后跳转方式：延时自动 / 任意操作，秒数用 ± 按钮调整
        btnAdvanceDelay.setOnClickListener(v -> {
            if (!requireEditMode()) return;
            pref.setWrongAdvanceMode(PrefManager.WRONG_ADVANCE_DELAY);
            updateStatus();
        });
        btnAdvanceManual.setOnClickListener(v -> {
            if (!requireEditMode()) return;
            pref.setWrongAdvanceMode(PrefManager.WRONG_ADVANCE_MANUAL);
            updateStatus();
        });
        btnDelayMinus.setOnClickListener(v -> {
            if (!requireEditMode()) return;
            if (!pref.isWrongAdvanceDelay()) {
                toast(getString(R.string.settings_toast_3));
                return;
            }
            pref.setWrongDelaySeconds(pref.getWrongDelaySeconds() - 1);
            updateStatus();
            queueAdjustToast(getString(R.string.settings_wrong_delay, pref.getWrongDelaySeconds()));
        });
        btnDelayPlus.setOnClickListener(v -> {
            if (!requireEditMode()) return;
            if (!pref.isWrongAdvanceDelay()) {
                toast(getString(R.string.settings_toast_3));
                return;
            }
            pref.setWrongDelaySeconds(pref.getWrongDelaySeconds() + 1);
            updateStatus();
            queueAdjustToast(getString(R.string.settings_wrong_delay, pref.getWrongDelaySeconds()));
        });

        // 在线题库（NAS 后台）：仅家长模式可改
        btnConfigOnline.setOnClickListener(v -> {
            if (!requireEditMode()) return;
            showServerDialog();
        });
        btnToggleOnline.setOnClickListener(v -> {
            if (!requireEditMode()) return;
            if (pref.isOnline()) {
                pref.setOnline(false);
                toast(getString(R.string.settings_toast_5));
            } else {
                if (pref.getServerUrl().isEmpty() || pref.getChildId().isEmpty()) {
                    toast(getString(R.string.settings_toast_6));
                    showServerDialog();
                    return;
                }
                pref.setOnline(true);
                toast(getString(R.string.settings_toast_7));
            }
            updateStatus();
        });

        // PIN（家长模式即可修改）：先验证原 PIN，再设置新 PIN（不需要进入设置模式）
        findViewById(R.id.btnSetPin).setOnClickListener(v -> {
            if (!pref.isParentMode()) {
                toast(getString(R.string.settings_toast_8));
                return;
            }
            verifyParentPin(getString(R.string.pin_verify_change_title), this::showPinDialog);
        });

        // 防卸载（需设备所有者；仅在设置模式可操作）
        btnUninstallBlock.setOnClickListener(v -> {
            if (!requireEditMode()) return;
            if (!isAnyOwner()) {
                showDeviceOwnerHelp();
                return;
            }
            boolean next = !pref.isUninstallBlocked();
            if (!applyUninstallBlock(next)) {
                toast(getString(R.string.settings_toast_9));
                return;
            }
            pref.setUninstallBlocked(next);
            toast(getString(next ? R.string.settings_uninstall_on : R.string.settings_uninstall_off));
            updateStatus();
        });

        // 解除设备所有者：恢复普通安装（便于启用桌面模式/卸载）
        btnReleaseOwner.setOnClickListener(v -> {
            if (!requireEditMode()) return;
            if (!isAnyOwner()) {
                toast(getString(R.string.settings_toast_10));
                return;
            }
            new AlertDialog.Builder(this)
                    .setTitle(R.string.device_owner_release_title)
                    .setMessage(R.string.device_owner_release_message)
                    .setPositiveButton(R.string.device_owner_release_confirm, (d, w) -> releaseOwner())
                    .setNegativeButton(R.string.action_cancel, null)
                    .show();
        });

        // 防绕过权限：锁屏守护（无障碍）与悬浮窗
        btnAccessibilitySettings.setOnClickListener(v -> {
            if (!requireEditMode()) return;
            if (isAccessibilityEnabled()) {
                confirmDisable(getString(R.string.confirm_disable_accessibility_title),
                        getString(R.string.confirm_disable_accessibility_message),
                        () -> openAccessibilitySettings(true));
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                showRestrictedSettingsPrompt();
            } else {
                openAccessibilitySettings(false);
            }
        });
        if (tvRestrictedSettingsHelp != null) {
            tvRestrictedSettingsHelp.setOnClickListener(v -> showRestrictedSettingsHelp());
        }
        btnOverlaySettings.setOnClickListener(v -> {
            if (!requireEditMode()) return;
            if (isOverlayGranted()) {
                confirmDisable(getString(R.string.confirm_disable_overlay_title),
                        getString(R.string.confirm_disable_overlay_message),
                        () -> openOverlaySettings(true));
            } else {
                openOverlaySettings(false);
            }
        });

        // 自启动与后台：电池优化白名单 / 通知权限 / 应用信息 / 开机自动锁屏开关
        btnBatteryOptimization.setOnClickListener(v -> {
            if (!requireEditMode()) return;
            if (isIgnoringBatteryOptimizations()) {
                confirmDisable(getString(R.string.confirm_disable_battery_title),
                        getString(R.string.confirm_disable_battery_message),
                        () -> openBatteryOptimizationSettings(true));
            } else {
                openBatteryOptimizationSettings(false);
            }
        });
        btnNotificationPermission.setOnClickListener(v -> onNotificationPermissionClicked());
        btnFullScreenIntent.setOnClickListener(v -> {
            if (!requireEditMode()) return;
            openFullScreenIntentSettings();
        });
        btnAppDetails.setOnClickListener(v -> {
            if (!requireEditMode()) return;
            openAppDetails();
        });
        btnAutoStartToggle.setOnClickListener(v -> {
            if (!requireEditMode()) return;
            pref.setAutoStart(!pref.isAutoStart());
            toast(getString(R.string.settings_autostart, getString(pref.isAutoStart() ? R.string.status_on : R.string.settings_off)));
            updateStatus();
        });

        // 开机自启测试：标记后重启，回来即可确认这次开机广播有没有收到
        btnBootTest.setOnClickListener(v -> {
            if (!requireEditMode()) return;
            pref.setBootTestOkAt(0);
            pref.setBootTestPendingAt(System.currentTimeMillis());
            toast(getString(R.string.settings_toast_11));
            updateStatus();
        });

        // Web 远程管理：默认关闭，开启前检查端口占用
        btnWebToggle.setOnClickListener(v -> {
            if (!requireEditMode()) return;
            boolean enable = !pref.isWebRemoteEnabled();
            if (enable) {
                if (pref.isUsingDefaultPin()) {
                    // DECISIONS D-02：默认 PIN 不允许开启 Web 远程
                    toast(getString(R.string.need_change_pin));
                    return;
                }
                // 不再做端口预检：预检 socket 没开 SO_REUSEADDR，服务刚停/刚启时会误报占用；
                // 直接启动，由 webStartCheck 在宽限期后判断并给「修改端口 / 重试 / 取消」对话框。
                pref.setWebRemoteEnabled(true);
                startWebService();
                toast(getString(R.string.settings_toast_12));
            } else {
                pref.setWebRemoteEnabled(false);
                try {
                    stopService(new Intent(this, WebRemoteService.class));
                } catch (Exception ignore) {
                }
                toast(getString(R.string.settings_toast_13));
            }
            updateStatus();
        });
        btnWebPort.setOnClickListener(v -> {
            if (!requireEditMode()) return;
            showWebPortDialog();
        });

        // 可选兜底：桌面模式（把本应用注册成默认桌面候选，开机由系统直接启动）
        btnSetHome.setOnClickListener(v -> {
            if (!requireEditMode()) return;
            boolean enable = !pref.isHomeModeEnabled();
            if (enable) {
                pref.setHomeModeEnabled(true);
                applyDeviceOwnerHome(true);
                appFilterBuilt = false;
                updateStatus();
                // 等组件启用生效后校验本机是否真的把本应用列为 HOME 候选
                handler.postDelayed(this::verifyHomeModeEnabled, 1000);
            } else {
                pref.setHomeModeEnabled(false);
                applyDeviceOwnerHome(false);
                appFilterBuilt = false;
                toast(getString(R.string.settings_toast_14));
                updateStatus();
            }
        });

        // 主动答题：进入答题界面，答题期间暂停锁屏计时，退出后继续
        btnPracticeQuiz.setOnClickListener(v -> {
            Intent practiceIntent = new Intent(this, LockScreenActivity.class);
            practiceIntent.putExtra(LockScreenActivity.EXTRA_PRACTICE, true);
            startActivity(practiceIntent);
        });

        // 立即锁屏（D-41）：固定模式切孩子模式；日程模式只锁不切模式，家长时段拒绝
        btnEnableChild.setOnClickListener(v -> {
            if (!UiLauncher.requestLockNow(this, "settings_lock_now")) {
                toast(getString(R.string.lock_now_parent_period));
                return;
            }
            Intent lockIntent = new Intent(this, LockScreenActivity.class);
            lockIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
            startActivity(lockIntent);
        });

    }

    /** 设置模式校验：验证过 PIN 且在 1 分钟有效期内（孩子/家长模式都可以）。 */
    private void openAppPicker(String mode, int requestCode) {
        openingAppPicker = true;
        handler.removeCallbacks(editTimeoutRunnable);
        Intent intent = new Intent(this, AppPickerActivity.class);
        intent.putExtra(AppPickerActivity.EXTRA_FROM_SETTINGS, true);
        if (mode != null) intent.putExtra(AppPickerActivity.EXTRA_MODE, mode);
        try {
            startActivityForResult(intent, requestCode);
        } catch (Exception e) {
            openingAppPicker = false;
            resetEditTimeout();
            toast(getString(R.string.settings_toast_15));
        }
    }

    private void openAppBlockPicker() {
        openAppPicker(null, REQ_APP_PICKER);
    }

    private void openDesktopAppPicker() {
        openAppPicker(AppPickerActivity.MODE_DESKTOP, REQ_DESKTOP_PICKER);
    }

    private void openTitleAppsPicker() {
        if (!requireEditMode()) return;
        openAppPicker(AppPickerActivity.MODE_TITLE, REQ_TITLE_PICKER);
    }

    private void openIntervalWhitelistPicker() {
        if (!requireEditMode()) return;
        openAppPicker(AppPickerActivity.MODE_INTERVAL, REQ_INTERVAL_PICKER);
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_APP_PICKER || requestCode == REQ_DESKTOP_PICKER
                || requestCode == REQ_TITLE_PICKER || requestCode == REQ_INTERVAL_PICKER) {
            openingAppPicker = false;
            if (data != null && data.getBooleanExtra(AppPickerActivity.EXTRA_IDLE_TIMEOUT, false)) {
                editMode = false;
                handler.removeCallbacks(editTimeoutRunnable);
                toast(getString(R.string.settings_toast_17));
            } else {
                editMode = true;
                resetEditTimeout();
            }
            updateStatus();
        }
    }

    private boolean requireEditMode() {
        if (editMode) {
            resetEditTimeout();
            return true;
        }
        verifyParentPin(getString(R.string.pin_verify_edit_title), this::enterEditMode);
        return false;
    }

    // ==================== 设置模式（家长模式 + 再次验证 PIN，30 秒无操作自动退出） ====================

    private void enterEditMode() {
        editMode = true;
        resetEditTimeout();
        toast(getString(R.string.settings_toast_18));
        updateStatus();
    }

    private void exitEditMode() {
        if (!editMode) return;
        editMode = false;
        handler.removeCallbacks(editTimeoutRunnable);
        updateStatus();
    }

    /** 每次操作后重新计时 30 秒。 */
    private void resetEditTimeout() {
        editModeDeadline = System.currentTimeMillis() + EDIT_MODE_TIMEOUT_MS;
        handler.removeCallbacks(editTimeoutRunnable);
        handler.postDelayed(editTimeoutRunnable, EDIT_MODE_TIMEOUT_MS);
    }

    private static final long EDIT_MODE_TIMEOUT_MS = 30_000L;

    private final Runnable editTimeoutRunnable = new Runnable() {
        @Override
        public void run() {
            if (!editMode) return;
            editMode = false;
            toast(getString(R.string.settings_toast_19));
            updateStatus();
        }
    };

    /** 设置模式状态与按钮文案。 */
    private void updateEditModeUi(boolean child) {
        if (editMode) {
            long remaining = Math.max(0, (editModeDeadline - System.currentTimeMillis() + 999) / 1000);
            tvEditModeStatus.setText(getString(R.string.settings_edit_remaining, remaining));
            tvEditModeStatus.setTextColor(getResources().getColor(R.color.correct_green));
        } else {
            tvEditModeStatus.setText(child
                    ? R.string.settings_readonly_child
                    : R.string.settings_readonly_parent);
            tvEditModeStatus.setTextColor(getResources().getColor(R.color.text_secondary));
        }
    }

    // ==================== 防卸载（设备所有者） ====================

    /** 是否为 Device Owner。 */
    private boolean isDeviceOwner() {
        try {
            DevicePolicyManager dpm = (DevicePolicyManager) getSystemService(Context.DEVICE_POLICY_SERVICE);
            return dpm != null && dpm.isDeviceOwnerApp(getPackageName());
        } catch (Exception e) {
            return false;
        }
    }

    /** 是否为 Profile Owner；Profile Owner 也可以 setUninstallBlocked。 */
    private boolean isProfileOwner() {
        try {
            DevicePolicyManager dpm = (DevicePolicyManager) getSystemService(Context.DEVICE_POLICY_SERVICE);
            return dpm != null && dpm.isProfileOwnerApp(getPackageName());
        } catch (Exception e) {
            return false;
        }
    }

    private boolean isAnyOwner() {
        return isDeviceOwner() || isProfileOwner();
    }

    /** 释放设备所有者或 Profile Owner：先清卸载拦截，再清除 owner。 */
    private void releaseOwner() {
        DevicePolicyManager dpm = (DevicePolicyManager) getSystemService(Context.DEVICE_POLICY_SERVICE);
        if (dpm == null || !isAnyOwner()) {
            toast(getString(R.string.settings_toast_10));
            return;
        }
        ComponentName admin = new ComponentName(this, KidsDeviceAdminReceiver.class);
        try {
            // 必须在仍是 owner 时调用；清除 owner 后就再也清不掉这个标记了。
            dpm.setUninstallBlocked(admin, getPackageName(), false);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N
                    && dpm.isUninstallBlocked(admin, getPackageName())) {
                toast(getString(R.string.device_owner_release_failed,
                        getString(R.string.device_owner_release_block_failed)));
                return;
            }
        } catch (Exception e) {
            toast(getString(R.string.device_owner_release_failed, e.getMessage()));
            return;
        }
        boolean wasDeviceOwner = isDeviceOwner();
        boolean wasProfileOwner = isProfileOwner();
        java.util.List<String> errors = new java.util.ArrayList<>();
        if (wasDeviceOwner) {
            try {
                dpm.clearDeviceOwnerApp(getPackageName());
            } catch (Exception e) {
                errors.add("设备所有者=" + e.getMessage());
            }
        }
        if (wasProfileOwner) {
            try {
                dpm.clearProfileOwner(admin);
            } catch (Exception e) {
                errors.add("配置文件所有者=" + e.getMessage());
            }
        }
        try {
            dpm.removeActiveAdmin(admin);
        } catch (Exception ignore) {
        }
        pref.setUninstallBlocked(false);
        if (errors.isEmpty()) {
            toast(getString(R.string.settings_toast_21));
        } else {
            toast(getString(R.string.device_owner_release_failed,
                    android.text.TextUtils.join("；", errors)));
        }
        updateStatus();
    }

    /** 调用 DPM 设置/取消卸载拦截；非 owner 返回 false。 */
    private boolean applyUninstallBlock(boolean blocked) {
        try {
            DevicePolicyManager dpm = (DevicePolicyManager) getSystemService(Context.DEVICE_POLICY_SERVICE);
            if (dpm == null || !isAnyOwner()) return false;
            ComponentName admin = new ComponentName(this, KidsDeviceAdminReceiver.class);
            dpm.setUninstallBlocked(admin, getPackageName(), blocked);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    /** 防卸载 UI：设置模式可操作；未授权 owner 时点击给出操作指引。 */
    private void updateUninstallBlockUi(boolean editable) {
        boolean owner = isAnyOwner();
        boolean deviceOwner = isDeviceOwner();
        boolean on = pref.isUninstallBlocked() && owner;
        btnUninstallBlock.setText(getString(R.string.uninstall_toggle,
                getString(on ? R.string.switch_on : R.string.switch_off)));
        btnUninstallBlock.setEnabled(true);
        btnUninstallBlock.setAlpha(editable ? 1f : 0.4f);
        if (deviceOwner) {
            tvUninstallStatus.setText(R.string.device_owner_set);
            tvUninstallStatus.setTextColor(getResources().getColor(R.color.correct_green));
        } else if (owner) {
            tvUninstallStatus.setText(R.string.profile_owner_set);
            tvUninstallStatus.setTextColor(getResources().getColor(R.color.correct_green));
        } else {
            tvUninstallStatus.setText(R.string.device_owner_unset);
            tvUninstallStatus.setTextColor(getResources().getColor(R.color.text_secondary));
        }
        if (btnReleaseOwner != null) {
            btnReleaseOwner.setVisibility(owner ? View.VISIBLE : View.GONE);
            btnReleaseOwner.setEnabled(owner);
            btnReleaseOwner.setAlpha(editable && owner ? 1f : 0.4f);
        }
    }

    /** 说明如何把本应用设为设备所有者，以及如何卸载。 */
    private void showDeviceOwnerHelp() {
        showAdbHelp(R.string.device_owner_help_title, AdbCommands.ownerHelp(this));
    }

    // ==================== 防绕过权限（锁屏守护 / 悬浮窗） ====================

    /** 无障碍「锁屏守护」是否已开启。 */
    private boolean isAccessibilityEnabled() {
        return AccessibilityUtils.isEnabled(this);
    }

    private boolean isOverlayGranted() {
        return OverlayState.isAllowed(this);
    }

    /** 无障碍关闭时在启动/回到设置页给出醒目提示（6 小时冷却）。 */
    private void maybeWarnAccessibility() {
        if (pref == null || !pref.isChildMode() || isAccessibilityEnabled()) return;
        boolean need = pref.isLocked() || pref.isAppBlockEnabled() || pref.isTitleBlockEnabled();
        if (!need) return;
        long now = System.currentTimeMillis();
        if (now - pref.getA11yPromptAt() < 6 * 3600_000L) return;
        pref.setA11yPromptAt(now);
        new AlertDialog.Builder(this)
                .setTitle(R.string.a11y_missing_title)
                .setMessage(R.string.a11y_missing_message)
                .setPositiveButton(R.string.a11y_missing_action,
                        (d, w) -> openAccessibilitySettings(false))
                .setNegativeButton(R.string.action_later, null)
                .show();
    }

    /** Web 启动超时：给「修改端口 / 重试 / 取消」三个可操作选项。 */
    private void showWebStartFailedDialog() {
        new AlertDialog.Builder(this)
                .setTitle(R.string.remote_start_failed_dialog_title)
                .setMessage(getString(R.string.remote_start_failed_dialog_message, pref.getWebPort()))
                .setPositiveButton(R.string.remote_action_change_port,
                        (d, w) -> showWebPortDialog())
                .setNeutralButton(R.string.remote_action_retry, (d, w) -> {
                    startWebService();
                    updateStatus();
                })
                .setNegativeButton(R.string.action_cancel, (d, w) -> {
                    pref.setWebRemoteEnabled(false);
                    try {
                        stopService(new Intent(this, WebRemoteService.class));
                    } catch (Exception ignore) {
                    }
                    WebRemoteService.invalidateSessions(this);
                    updateStatus();
                })
                .show();
    }

    /** 防绕过权限的状态与开启按钮。 */
    private void updatePermissionUi(boolean editable) {
        boolean acc = isAccessibilityEnabled();
        boolean overlay = isOverlayGranted();

        tvAccessibilityStatus.setText(getString(R.string.accessibility_state,
                getString(acc ? R.string.status_on : R.string.status_off)));
        tvAccessibilityStatus.setTextColor(getResources().getColor(
                acc ? R.color.correct_green : R.color.warning_orange));
        btnAccessibilitySettings.setText(acc ? R.string.accessibility_btn_on : R.string.accessibility_btn_off);
        btnAccessibilitySettings.setEnabled(true);
        btnAccessibilitySettings.setAlpha(editable ? 1f : 0.4f);
        if (tvRestrictedSettingsHelp != null) {
            tvRestrictedSettingsHelp.setVisibility(
                    Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU ? View.VISIBLE : View.GONE);
        }

        // 悬浮窗：状态直接写在按钮上（绿=开，橙=关）；关闭时补一行灰色说明
        btnOverlaySettings.setText(overlay ? R.string.overlay_btn_on : R.string.overlay_btn_off);
        btnOverlaySettings.setTextColor(getResources().getColor(
                overlay ? R.color.correct_green : R.color.warning_orange));
        btnOverlaySettings.setEnabled(true);
        btnOverlaySettings.setAlpha(editable ? 1f : 0.4f);
        tvOverlayStatus.setVisibility(overlay ? View.GONE : View.VISIBLE);
    }

    /** 电视设置没有无障碍入口时，用 adb 开启。 */
    private void showAccessibilityAdbHelp(boolean disable) {
        String message = disable
                ? AdbCommands.hint(this, "accessibility", false, R.string.adb_help_unavailable)
                : AdbCommands.hint(this, "accessibility", true, R.string.adb_help_unavailable);
        showAdbHelp(disable ? R.string.adb_accessibility_off_title : R.string.accessibility_enable, message);
    }

    /** ADB 提示统一走全屏帮助页，长命令可换行且只纵向滚动。 */
    private void showAdbHelp(int titleRes, String message) {
        if (editMode) openingAdbHelp = true;
        try {
            AdbHelpActivity.start(this, getString(titleRes), message);
        } catch (Exception e) {
            openingAdbHelp = false;
            toast(getString(R.string.settings_toast_15));
        }
    }

    /** Android 13/14 侧载应用可能受「受限制的设置」限制。 */
    private void showRestrictedSettingsPrompt() {
        new AlertDialog.Builder(this)
                .setTitle(R.string.restricted_settings_title)
                .setMessage(R.string.restricted_settings_prompt)
                .setPositiveButton(R.string.restricted_settings_continue, (d, w) -> openAccessibilitySettings(false))
                .setNeutralButton(R.string.restricted_settings_help, (d, w) -> showRestrictedSettingsHelp())
                .setNegativeButton(R.string.action_cancel, null)
                .show();
    }

    private void showRestrictedSettingsHelp() {
        new AlertDialog.Builder(this)
                .setTitle(R.string.restricted_settings_title)
                .setMessage(R.string.restricted_settings_help_message)
                .setPositiveButton(R.string.action_got_it, null)
                .show();
    }

    /** 电视设置没有悬浮窗入口时，用 adb 开启。 */
    private void showOverlayAdbHelp(boolean disable) {
        String message = disable
                ? AdbCommands.hint(this, "overlay", false, R.string.adb_help_unavailable)
                : AdbCommands.hint(this, "overlay", true, R.string.adb_help_unavailable);
        showAdbHelp(disable ? R.string.confirm_disable_overlay_title : R.string.overlay_permission_enable, message);
    }

    // ==================== 自启动与后台（诊断） ====================

    /** 开机自启、心跳、电池优化、通知权限、防绕过提示。 */
    private void updateSelfCheckUi(boolean editable) {
        // 上次开机广播 / 开机自动锁屏开关
        long bootAt = pref.getLastBootAt();
        int bootCount = pref.getBootCount();
        int lockedBootCount = pref.getLockedBootCount();
        boolean autoStart = pref.isAutoStart();
        long testPending = pref.getBootTestPendingAt();
        long testOk = pref.getBootTestOkAt();

        StringBuilder bootText = new StringBuilder();
        if (bootCount > 0) {
            bootText.append(getString(R.string.boot_received, bootCount, formatTime(bootAt)));
            tvBootStatus.setTextColor(getResources().getColor(R.color.text_primary));
        } else {
            bootText.append(getString(R.string.boot_not_received));
            tvBootStatus.setTextColor(getResources().getColor(R.color.warning_orange));
        }
        if (lockedBootCount > 0) {
            bootText.append(getString(R.string.boot_direct, lockedBootCount));
        }
        if (testPending > 0) {
            bootText.append(getString(R.string.boot_test_pending, formatTime(testPending)));
        } else if (testOk > 0) {
            bootText.append(getString(R.string.boot_test_ok, formatTime(testOk)));
        }
        tvBootStatus.setText(bootText.toString());

        // 上次锁屏：真实结果（成功显示的呈现方式 / 失败）
        long lockAt = pref.getLastLockAt();
        if (lockAt > 0) {
            boolean shown = pref.isLastLockShown();
            String label = shown
                    ? lockSurfaceLabel(pref.getLastLockSurface())
                    : getString(R.string.lock_surface_hidden);
            tvLockStatus.setText(getString(R.string.last_lock, formatTime(lockAt), label));
        } else {
            tvLockStatus.setText(R.string.last_lock_none);
        }
        tvLockStatus.setTextColor(getResources().getColor(
                lockAt > 0 && !pref.isLastLockShown() ? R.color.warning_orange : R.color.text_secondary));

        // 一直收不到开机广播时给出排查步骤
        tvBootHint.setVisibility(bootCount == 0 ? View.VISIBLE : View.GONE);

        // 后台服务：只有孩子模式且锁屏/计时中才需要常驻
        long heartbeat = pref.getServiceHeartbeatAt();
        int serviceState = KeepAlive.serviceState(pref);
        String serviceText;
        switch (serviceState) {
            case KeepAlive.SERVICE_RUNNING:
                serviceText = getString(R.string.service_status_running, formatTime(heartbeat));
                tvHeartbeatStatus.setTextColor(getResources().getColor(R.color.correct_green));
                break;
            case KeepAlive.SERVICE_STALE:
                serviceText = getString(R.string.service_status_stale, formatTime(heartbeat));
                tvHeartbeatStatus.setTextColor(getResources().getColor(R.color.wrong_red));
                break;
            case KeepAlive.SERVICE_STOPPED:
                serviceText = getString(R.string.service_status_stopped);
                tvHeartbeatStatus.setTextColor(getResources().getColor(R.color.wrong_red));
                break;
            default:
                serviceText = getString(R.string.service_status_idle);
                tvHeartbeatStatus.setTextColor(getResources().getColor(R.color.text_secondary));
                break;
        }
        tvHeartbeatStatus.setText(getString(R.string.service_status, serviceText));

        // 电池优化白名单
        boolean ignoringBattery = isIgnoringBatteryOptimizations();
        tvBatteryStatus.setText(getString(R.string.battery_state, getString(ignoringBattery
                ? R.string.battery_ignored : R.string.battery_not_ignored)));
        tvBatteryStatus.setTextColor(getResources().getColor(
                ignoringBattery ? R.color.correct_green : R.color.warning_orange));
        btnBatteryOptimization.setText(ignoringBattery
                ? R.string.battery_btn_ignored : R.string.battery_whitelist_add);
        // 保持可点击：非设置模式点击时由 requireEditMode() 弹出 PIN。
        btnBatteryOptimization.setEnabled(true);
        btnBatteryOptimization.setAlpha(editable ? 1f : 0.4f);

        // 全屏通知（Android 14+ 才有独立授权入口）：缓存未授权时红色提示
        if (btnFullScreenIntent != null) {
            if (Build.VERSION.SDK_INT >= 34) {
                boolean fullScreen = canUseFullScreenIntent();
                btnFullScreenIntent.setVisibility(View.VISIBLE);
                btnFullScreenIntent.setText(fullScreen
                        ? R.string.full_screen_intent_ok : R.string.full_screen_intent_add);
                btnFullScreenIntent.setTextColor(getResources().getColor(
                        fullScreen ? R.color.correct_green : R.color.warning_orange));
                btnFullScreenIntent.setEnabled(true);
                btnFullScreenIntent.setAlpha(editable ? 1f : 0.4f);
                if (tvFullScreenHint != null) {
                    tvFullScreenHint.setVisibility(fullScreen ? View.GONE : View.VISIBLE);
                }
            } else {
                btnFullScreenIntent.setVisibility(View.GONE);
                if (tvFullScreenHint != null) tvFullScreenHint.setVisibility(View.GONE);
            }
        }

        // 允许通知栏：Android 5~12 也有系统通知开关，统一展示
        boolean notify = areNotificationsAllowed();
        btnNotificationPermission.setVisibility(View.VISIBLE);
        btnNotificationPermission.setText(notify ? R.string.notify_btn_on : R.string.notify_btn_off);
        btnNotificationPermission.setTextColor(getResources().getColor(
                notify ? R.color.correct_green : R.color.warning_orange));
        btnNotificationPermission.setEnabled(true);
        btnNotificationPermission.setAlpha(editable ? 1f : 0.4f);
        tvNotifyStatus.setVisibility(notify ? View.GONE : View.VISIBLE);

        // 防绕过能力提示：两项都没开时红色警告
        boolean accessibility = isAccessibilityEnabled();
        boolean overlay = isOverlayGranted();
        if (!accessibility && !overlay) {
            tvSafetyWarning.setVisibility(View.VISIBLE);
        } else {
            tvSafetyWarning.setVisibility(View.GONE);
        }

        // 应用信息页（厂商自启动管理的入口）+ 开机自动锁屏开关
        // 保持可聚焦/可点击：点击后先验证 PIN，不会直接执行操作。
        btnAppDetails.setEnabled(true);
        btnAppDetails.setAlpha(editable ? 1f : 0.4f);
        btnAutoStartToggle.setText(getString(R.string.settings_autostart,
                getString(autoStart ? R.string.switch_on : R.string.switch_off)));
        btnAutoStartToggle.setEnabled(true);
        btnAutoStartToggle.setAlpha(editable ? 1f : 0.4f);
        btnBootTest.setEnabled(true);
        btnBootTest.setAlpha(editable ? 1f : 0.4f);
        btnSetHome.setEnabled(true);
        btnSetHome.setAlpha(editable ? 1f : 0.4f);

        // 桌面模式：显示当前默认桌面是否本应用
        boolean homeMode = pref.isHomeModeEnabled();
        boolean homeDefault = isOurHomeDefault();
        boolean homeCandidate = isOurHomeCandidate();
        if (homeMode) {
            btnSetHome.setText(homeDefault
                    ? R.string.home_mode_on
                    : R.string.home_mode_on_nodefault);
        } else {
            btnSetHome.setText(R.string.home_mode_off);
        }
        if (tvHomeStatus != null) {
            String text = getString(R.string.home_candidate, getString(
                    homeCandidate ? R.string.home_candidate_this : R.string.home_candidate_system));
            if (homeMode && !homeCandidate) {
                text += getString(R.string.home_unsupported);
            }
            tvHomeStatus.setText(text);
            tvHomeStatus.setTextColor(getResources().getColor(
                    homeCandidate ? R.color.correct_green : R.color.text_secondary));
        }
    }

    /** 本应用是否出现在系统 HOME 候选列表中（不要求已是默认桌面）。 */
    private boolean isOurHomeCandidate() {
        try {
            Intent home = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME);
            List<ResolveInfo> list = getPackageManager().queryIntentActivities(
                    home, PackageManager.MATCH_DEFAULT_ONLY);
            for (ResolveInfo info : list) {
                if (info.activityInfo != null
                        && getPackageName().equals(info.activityInfo.packageName)) {
                    return true;
                }
            }
        } catch (Exception ignore) {
        }
        return false;
    }

    /** 开启桌面模式后的校验：本机不支持第三方桌面时自动回滚。 */
    private void verifyHomeModeEnabled() {
        if (!pref.isHomeModeEnabled()) return;
        if (isOurHomeCandidate()) {
            updateStatus();
            if (isDeviceOwner() && isOurHomeDefault()) {
                toast(getString(R.string.settings_toast_22));
            } else {
                toast(getString(R.string.settings_toast_23));
                openHomeSettings();
            }
            return;
        }
        // 例如斐讯 T1：ROM 过滤第三方 HOME，组件启用了也不会进入候选列表
        pref.setHomeModeEnabled(false);
        applyDeviceOwnerHome(false);
        appFilterBuilt = false;
        updateStatus();
        toast(getString(R.string.settings_toast_24));
    }

    /** 当前默认桌面是否为本应用（KidsHomeAlias）。 */
    private boolean isOurHomeDefault() {
        try {
            Intent home = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME);
            ResolveInfo info = getPackageManager().resolveActivity(home, PackageManager.MATCH_DEFAULT_ONLY);
            return info != null && info.activityInfo != null
                    && getPackageName().equals(info.activityInfo.packageName);
        } catch (Exception e) {
            return false;
        }
    }

    private String lockSurfaceLabel(String surface) {
        if ("overlay".equals(surface)) return getString(R.string.lock_surface_overlay);
        if ("activity".equals(surface)) return getString(R.string.lock_surface_activity);
        if ("notification".equals(surface)) return getString(R.string.surface_notification);
        return getString(R.string.lock_surface_shown);
    }

    /** 打开系统「默认桌面」设置；电视没有入口时给出 adb 命令。 */
    private void openHomeSettings() {
        if (tryStart(new Intent(Settings.ACTION_HOME_SETTINGS))) return;
        showHomeAdbHelp();
    }

    /**
     * 设备所有者：把本应用设为持久的默认桌面（HOME），系统不会再弹「选择主界面应用」，
     * 覆盖安装/重启也不会丢。普通安装没有对应 API，只能引导用户手动选择。
     */
    private void applyDeviceOwnerHome(boolean enable) {
        if (!isDeviceOwner()) return;
        try {
            DevicePolicyManager dpm = (DevicePolicyManager) getSystemService(Context.DEVICE_POLICY_SERVICE);
            if (dpm == null) return;
            ComponentName admin = new ComponentName(this, KidsDeviceAdminReceiver.class);
            if (enable) {
                IntentFilter filter = new IntentFilter(Intent.ACTION_MAIN);
                filter.addCategory(Intent.CATEGORY_HOME);
                filter.addCategory(Intent.CATEGORY_DEFAULT);
                dpm.addPersistentPreferredActivity(admin, filter,
                        new ComponentName(this, "com.kidslock.app.KidsHomeAlias"));
            } else {
                dpm.clearPackagePersistentPreferredActivities(admin, getPackageName());
            }
        } catch (Exception ignore) {
            // 非设备所有者 / 系统不支持时忽略
        }
    }

    private void showHomeAdbHelp() {
        new AlertDialog.Builder(this)
                .setTitle(R.string.desktop_mode_help_title)
                .setMessage(R.string.desktop_mode_help_message)
                .setPositiveButton(R.string.action_got_it, null)
                .show();
    }

    private boolean isIgnoringBatteryOptimizations() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return true;
        try {
            PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
            return pm != null && pm.isIgnoringBatteryOptimizations(getPackageName());
        } catch (Exception e) {
            return false;
        }
    }

    private void openAccessibilitySettings(boolean disable) {
        if (tryStart(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))) {
            if (!disable) pendingAccessibilityCheck = true;
            return;
        }
        showAccessibilityAdbHelp(disable);
    }

    private void openOverlaySettings(boolean disable) {
        Intent intent = new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:" + getPackageName()));
        if (tryStart(intent)) return;
        showOverlayAdbHelp(disable);
    }

    private void confirmDisable(String title, String message, Runnable action) {
        new AlertDialog.Builder(this)
                .setTitle(title)
                .setMessage(message)
                .setPositiveButton(R.string.action_go_disable, (dialog, which) -> action.run())
                .setNegativeButton(R.string.action_cancel, null)
                .show();
    }

    private void openBatteryOptimizationSettings(boolean disable) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return;
        if (disable) {
            if (tryStart(new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))) return;
            showBatteryAdbHelp(true);
            return;
        }
        Intent direct = new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                Uri.parse("package:" + getPackageName()));
        if (tryStart(direct)) {
            // D-14：部分系统（Flyme/MIUI）弹窗能同意却不写白名单，回来要复检并引导
            pendingBatteryCheck = true;
            handler.postDelayed(this::checkBatteryOptimizationApplied, 2500L);
            return;
        }
        if (tryStart(new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))) return;
        showBatteryAdbHelp(false);
    }

    /** 从系统弹窗返回后复检白名单；没生效就引导用户去系统列表手动关闭。 */
    private void checkBatteryOptimizationApplied() {
        if (!pendingBatteryCheck) return;
        pendingBatteryCheck = false;
        updateStatus();
        if (isIgnoringBatteryOptimizations()) return;
        new AlertDialog.Builder(this)
                .setTitle(R.string.battery_not_applied_title)
                .setMessage(R.string.battery_not_applied_message)
                .setPositiveButton(R.string.battery_open_list, (dialog, which) -> {
                    if (!tryStart(new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))) {
                        showBatteryAdbHelp(false);
                    }
                })
                .setNegativeButton(R.string.action_cancel, null)
                .show();
    }

    /** Android 14 起全屏通知需要单独授权；低于该版本恒为可用。 */
    private boolean canUseFullScreenIntent() {
        if (Build.VERSION.SDK_INT < 34) return true;
        try {
            NotificationManager nm = getSystemService(NotificationManager.class);
            return nm == null || nm.canUseFullScreenIntent();
        } catch (Exception e) {
            return false;
        }
    }

    private void openFullScreenIntentSettings() {
        if (Build.VERSION.SDK_INT < 34) return;
        Intent intent = new Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT,
                Uri.parse("package:" + getPackageName()));
        if (tryStart(intent)) return;
        if (tryStart(new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                .putExtra(Settings.EXTRA_APP_PACKAGE, getPackageName()))) return;
        showFullScreenAdbHelp();
    }

    /** 系统没有全屏通知入口时的兜底说明（与无障碍/电池一致）。 */
    private void showFullScreenAdbHelp() {
        new AlertDialog.Builder(this)
                .setTitle(R.string.adb_full_screen_title)
                .setMessage(R.string.adb_full_screen_message)
                .setPositiveButton(R.string.action_got_it, null)
                .show();
    }

    /**
     * 直接尝试打开系统页面：Android 11+ 的包可见性限制会让 resolveActivity 返回 null，
     * 所以用「调用失败再降级」的方式判断有没有入口。
     */
    private boolean tryStart(Intent intent) {
        try {
            startActivity(intent);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    private void showBatteryAdbHelp(boolean disable) {
        String message = AdbCommands.hint(this, "battery", !disable, 0);
        if (message.isEmpty()) {
            message = getString(R.string.adb_help_unavailable);
        }
        showAdbHelp(disable ? R.string.confirm_disable_battery_title : R.string.battery_whitelist_add, message);
    }

    private boolean hasNotificationPermission() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return true;
        try {
            return checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                    == PackageManager.PERMISSION_GRANTED;
        } catch (Exception e) {
            return false;
        }
    }

    private boolean areNotificationsAllowed() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !hasNotificationPermission()) {
            return false;
        }
        try {
            return NotificationManagerCompat.from(this).areNotificationsEnabled();
        } catch (Exception e) {
            return hasNotificationPermission();
        }
    }

    private void onNotificationPermissionClicked() {
        if (!requireEditMode()) return;
        if (areNotificationsAllowed()) {
            confirmDisable(getString(R.string.confirm_disable_notifications_title),
                    getString(R.string.confirm_disable_notifications_message),
                    () -> openNotificationSettings(true));
            return;
        }
        requestNotificationPermission();
    }

    private void requestNotificationPermission() {
        if (areNotificationsAllowed()) {
            toast(getString(R.string.notify_enabled));
            return;
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
                && !hasNotificationPermission()) {
            try {
                requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 100);
            } catch (Exception e) {
                showNotificationAdbHelp(false);
            }
            return;
        }
        // 已授权但系统通知/渠道被关闭时，进入系统通知设置
        openNotificationSettings(false);
    }

    /** @param disable true 表示本次是「关闭通知」路径，兜底文案要给关闭命令 */
    private void openNotificationSettings(boolean disable) {
        if (tryStart(notificationSettingsIntent())) return;
        if (tryStart(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.parse("package:" + getPackageName())))) {
            toast(getString(R.string.settings_toast_26));
            return;
        }
        showNotificationAdbHelp(disable);
    }

    private Intent notificationSettingsIntent() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            return new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                    .putExtra(Settings.EXTRA_APP_PACKAGE, getPackageName());
        }
        Intent legacy = new Intent("android.settings.APP_NOTIFICATION_SETTINGS");
        legacy.putExtra("app_package", getPackageName());
        legacy.putExtra("app_uid", getApplicationInfo().uid);
        return legacy;
    }

    private void showNotificationAdbHelp(boolean disable) {
        showAdbHelp(disable ? R.string.confirm_disable_notifications_title : R.string.adb_notification_title,
                AdbCommands.hint(this, "notifications", !disable, R.string.adb_help_unavailable));
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == 100) {
            boolean granted = grantResults.length > 0
                    && grantResults[0] == PackageManager.PERMISSION_GRANTED;
            if (granted) {
                toast(getString(R.string.notify_enabled));
            } else if (!shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS)) {
                // 系统没有权限弹窗，或用户选了「不再询问」：给出 adb 授权方式
                showNotificationAdbHelp(false);
            } else {
                toast(getString(R.string.settings_toast_28));
            }
            updateStatus();
        }
    }

    /** 应用信息页：多数电视的「自启动 / 后台运行」开关都在这里。 */
    private void openAppDetails() {
        Intent details = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.parse("package:" + getPackageName()));
        if (tryStart(details)) return;
        showAppDetailsAdbHelp();
    }

    private void showAppDetailsAdbHelp() {
        new AlertDialog.Builder(this)
                .setTitle(R.string.app_info_entry)
                .setMessage(R.string.adb_app_info_message)
                .setPositiveButton(R.string.action_got_it, null)
                .show();
    }

    private String formatTime(long millis) {
        if (millis <= 0) return getString(R.string.value_none);
        try {
            return new SimpleDateFormat("MM-dd HH:mm", Locale.CHINA).format(new Date(millis));
        } catch (Exception e) {
            return getString(R.string.value_unknown);
        }
    }

    /**
     * 弹出 PIN 校验框（遥控器数字键盘，与锁屏页一致），校验通过后执行 onSuccess。
     * 复用 PrefManager 的失败计数与锁定逻辑，防止暴力猜测。
     */
    private void verifyParentPin(String title, Runnable onSuccess) {
        if (pref.isPinLocked()) {
            long sec = Math.max(1, pref.getPinLockRemainingMillis() / 1000);
            toast(getString(R.string.lock_pin_locked, sec));
            return;
        }

        PinKeypadDialog dialog = new PinKeypadDialog(this, title, pin -> {
            if (pref.isPinLocked()) {
                long sec = Math.max(1, pref.getPinLockRemainingMillis() / 1000);
                toast(getString(R.string.lock_pin_locked, sec));
                return true; // 关闭键盘
            }
            if (pin.equals(pref.getParentPin())) {
                pref.resetPinFailures();
                onSuccess.run();
                return true;
            }
            pref.recordPinFailure();
            toast(getString(R.string.pin_wrong));
            return false;
        });
        dialog.show();
    }

    /** 进入家长模式：解除锁屏、停止计时与守护服务。 */
    private void enterScheduleMode() {
        pref.setMode(PrefManager.MODE_SCHEDULE);
        exitEditMode();
        pref.setLocked(false);
        pref.stopTimer();
        startLockService();
        updateStatus();
        toast(getString(R.string.settings_schedule_active));
    }

    private void enterParentMode() {
        pref.setMode(PrefManager.MODE_PARENT);
        exitEditMode(); // 进入家长模式后默认只读，需要再验证 PIN 才能改配置
        pref.setLocked(false);
        pref.setHomeAliasEnabled(this, false);
        pref.stopTimer();
        stopService(new Intent(this, LockService.class));
        toast(getString(R.string.settings_toast_30));
        updateStatus();
    }

    private void updateDefaultPinWarning() {
        if (tvDefaultPinWarning == null) return;
        tvDefaultPinWarning.setVisibility(pref.isUsingDefaultPin()
                ? View.VISIBLE : View.GONE);
    }

    private void showPinDialog() {
        AlertDialog.Builder builder = new AlertDialog.Builder(this);
        builder.setTitle(R.string.pin_set_title);

        final EditText input = new EditText(this);
        input.setInputType(InputType.TYPE_CLASS_NUMBER);
        input.setRawInputType(android.text.InputType.TYPE_CLASS_NUMBER);
        input.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(4)});
        builder.setView(input);

        builder.setPositiveButton(R.string.action_ok, (dialog, which) -> {
            if (!pref.isParentMode()) {
                toast(getString(R.string.settings_toast_8));
                return;
            }
            String pin = input.getText().toString().trim();
            if (PrefManager.isDefaultPinValue(pin)) {
                toast(getString(R.string.pin_default_not_allowed));
                return;
            }
            if (pin.length() == 4) {
                pref.setParentPin(pin);
            // 改 PIN 后已登录的 Web 会话必须立刻失效（复审 N-09）
            WebRemoteService.invalidateSessions(this);
                updateStatus();
                toast(getString(R.string.settings_toast_32));
            } else {
                toast(getString(R.string.settings_toast_33));
            }
        });
        builder.setNegativeButton(R.string.action_cancel, null);
        builder.show();
    }

    private void showServerDialog() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(24), dp(8), dp(24), 0);

        final EditText etUrl = new EditText(this);
        etUrl.setHint(R.string.server_url_hint);
        etUrl.setText(pref.getServerUrl());
        etUrl.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);

        final EditText etChild = new EditText(this);
        etChild.setHint(R.string.child_id_hint);
        etChild.setText(pref.getChildId());
        etChild.setInputType(InputType.TYPE_CLASS_TEXT);

        box.addView(etUrl);
        box.addView(etChild);

        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle(R.string.server_config_title)
                .setView(box)
                .setPositiveButton(R.string.server_config_save_test, (d, w) -> {
                    if (!requireEditMode()) return;
                    String url = etUrl.getText().toString().trim();
                    String child = etChild.getText().toString().trim();
                    if (url.isEmpty() || child.isEmpty()) {
                        toast(getString(R.string.settings_toast_34));
                        return;
                    }
                    pref.setServerUrl(url);
                    pref.setChildId(child);
                    pref.setOnline(true);
                    updateStatus();
                    testServer(url, child);
                })
                .setNegativeButton(R.string.action_cancel, null)
                .create();

        // 填写期间暂停设置模式倒计时，避免还没填完就超时退出
        handler.removeCallbacks(editTimeoutRunnable);
        dialog.setOnDismissListener(d -> {
            if (editMode) resetEditTimeout();
        });
        dialog.show();
    }

    private void testServer(final String url, final String child) {
        final int grade = pref.getGrade();
        final String edition = ""; // 连接测试不限定版本
        toast(getString(R.string.settings_toast_35));
        new Thread(() -> {
            List<QuestionBank.Question> r = QuestionBank.fetchRoundFromServer(url, child, grade, edition, 1);
            runOnUiThread(() -> {
                // 连接测试最长 3.5 秒，期间 Activity 可能已销毁（复审 N-54）
                if (isFinishing() || isDestroyed()) return;
                if (r == null) {
                    // 请求本身失败：地址不通 / 后台没起 / 返回非 200
                    toast(getString(R.string.server_test_failed));
                } else if (r.isEmpty()) {
                    // 服务端可达，但当前年级没有题目（NAS 题库只有初一）
                    toast(getString(R.string.server_test_no_questions, gradeLabel(grade)));
                } else {
                    toast(getString(R.string.server_test_ok));
                }
            });
        }).start();
    }

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density);
    }

    private void startLockService() {
        KeepAlive.startService(this, null);
    }

    // ==================== Web 远程管理 ====================

    private void startWebService() {
        if (pref.isUsingDefaultPin()) {
            // DECISIONS D-02：默认 PIN 下不启动 Web 远程，开关保持关闭
            pref.setWebRemoteEnabled(false);
            return;
        }
        try {
            Intent intent = new Intent(this, WebRemoteService.class);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                startForegroundService(intent);
            } else {
                startService(intent);
            }
        } catch (Exception e) {
            toast(getString(R.string.settings_toast_36));
        }
        // DECISIONS D-13：启动后给宽限期，期间状态显示「启动中」；超时才提示失败
        webStartAt = System.currentTimeMillis();
        webStartDialogShown = false;
        updateStatus();
        handler.removeCallbacks(webStartCheck);
        handler.postDelayed(webStartCheck, WEB_START_CHECK_MS);
    }

    /** 端口是否可用（能被本机绑定）。 */
    private boolean isPortAvailable(int port) {
        ServerSocket socket = null;
        try {
            socket = new ServerSocket();
            socket.setReuseAddress(true);
            socket.bind(new java.net.InetSocketAddress(port));
            return true;
        } catch (Exception e) {
            return false;
        } finally {
            try {
                if (socket != null) socket.close();
            } catch (Exception ignore) {
            }
        }
    }

    private void showWebPortDialog() {
        final EditText input = new EditText(this);
        input.setInputType(InputType.TYPE_CLASS_NUMBER);
        input.setText(String.valueOf(pref.getWebPort()));
        new AlertDialog.Builder(this)
                .setTitle(R.string.port_title)
                .setView(input)
                .setPositiveButton(R.string.action_save, (d, w) -> {
                    int port;
                    try {
                        port = Integer.parseInt(input.getText().toString().trim());
                    } catch (Exception e) {
                        toast(getString(R.string.settings_toast_37));
                        return;
                    }
                    if (port < 1024 || port > 65535) {
                        toast(getString(R.string.settings_toast_38));
                        return;
                    }
                    if (port != pref.getWebPort() && !isPortAvailable(port)
                            && !WebRemoteService.isHttpListening()) {
                        toast(getString(R.string.port_busy, port));
                        return;
                    }
                    pref.setWebPort(port);
                    if (pref.isWebRemoteEnabled()) {
                        startWebService();
                    }
                    updateStatus();
                    toast(getString(R.string.port_set, port));
                })
                .setNegativeButton(R.string.action_cancel, null)
                .show();
    }

    private void updateWebUi(boolean editable) {
        if (tvWebStatus == null) return;
        boolean on = pref.isWebRemoteEnabled();
        btnWebToggle.setText(getString(R.string.remote_toggle,
                getString(on ? R.string.switch_on : R.string.switch_off)));
        btnWebToggle.setEnabled(true);
        btnWebToggle.setAlpha(editable ? 1f : 0.4f);
        btnWebPort.setText(getString(R.string.port_value, pref.getWebPort()));
        btnWebPort.setEnabled(true);
        btnWebPort.setAlpha(editable ? 1f : 0.4f);

        boolean webRunning = on
                && (WebRemoteService.isHttpRunning() || WebRemoteService.isHttpListening());
        boolean webStarting = on && !webRunning
                && System.currentTimeMillis() - webStartAt < WEB_START_GRACE_MS;
        if (webRunning) {
            tvWebStatus.setText(getString(R.string.status_url, NetUtils.webUrl(pref.getWebPort())));
            tvWebStatus.setTextColor(getResources().getColor(R.color.correct_green));
        } else if (webStarting) {
            tvWebStatus.setText(R.string.remote_starting);
            tvWebStatus.setTextColor(getResources().getColor(R.color.warning_orange));
        } else if (on) {
            tvWebStatus.setText(getString(R.string.status_not_listening, pref.getWebPort()));
            tvWebStatus.setTextColor(getResources().getColor(R.color.warning_orange));
        } else if (pref.isUsingDefaultPin()) {
            // DECISIONS D-02：默认 PIN 下 Web 远程被强制关闭，明确告诉家长原因
            tvWebStatus.setText(R.string.status_need_pin);
            tvWebStatus.setTextColor(getResources().getColor(R.color.warning_orange));
        } else {
            tvWebStatus.setText(R.string.remote_off);
            tvWebStatus.setTextColor(getResources().getColor(R.color.text_secondary));
        }
    }

    /** 每日总时长：按分钟增减（0~1439，0=关闭）。 */
    private void changeDailyLimitMinutes(int delta) {
        if (!requireEditMode()) return;
        int total = Math.max(0, Math.min(1439, pref.getDailyLimitMinutes() + delta));
        pref.setDailyLimitMinutes(total);
        if (total == 0) {
            pref.setDailyLimitEnabled(false);
            queueAdjustToast(getString(R.string.daily_limit_zero));
        } else {
            queueAdjustToast(getString(R.string.daily_limit_set, total / 60, total % 60));
        }
        updateStatus();
    }

    private void changeRewardMinutes(int delta) {
        if (!requireEditMode()) return;
        int total = Math.max(1, Math.min(1439, pref.getRewardMinutes() + delta));
        pref.setRewardMinutes(total);
        updateStatus();
    }

    private void changeChallengeQuestions(int delta) {
        if (!requireEditMode()) return;
        int value = Math.max(1, Math.min(100, pref.getChallengeQuestions() + delta));
        pref.setChallengeQuestions(value);
        updateStatus();
    }

    private void cycleIntervalLockMode() {
        if (!requireEditMode()) return;
        String current = pref.getIntervalLockMode();
        String next;
        if (PrefManager.INTERVAL_MODE_ALL.equals(current)) {
            next = PrefManager.INTERVAL_MODE_OFF;
        } else if (PrefManager.INTERVAL_MODE_OFF.equals(current)) {
            next = PrefManager.INTERVAL_MODE_WHITELIST;
        } else {
            next = PrefManager.INTERVAL_MODE_ALL;
        }
        pref.setIntervalLockMode(next);
        if (PrefManager.INTERVAL_MODE_WHITELIST.equals(next) && !isAccessibilityEnabled()) {
            toast(getString(R.string.interval_whitelist_a11y_off));
        }
        updateStatus();
    }

    private String intervalLockModeLabel(String mode) {
        if (PrefManager.INTERVAL_MODE_OFF.equals(mode)) return getString(R.string.interval_lock_mode_off);
        if (PrefManager.INTERVAL_MODE_WHITELIST.equals(mode)) return getString(R.string.interval_lock_mode_whitelist);
        return getString(R.string.interval_lock_mode_all);
    }

    private void cycleBadgePeriod() {
        if (!requireEditMode()) return;
        String current = pref.getBadgePeriod();
        String next;
        if (PrefManager.BADGE_PERIOD_DAY.equals(current)) {
            next = PrefManager.BADGE_PERIOD_WEEK;
        } else if (PrefManager.BADGE_PERIOD_WEEK.equals(current)) {
            next = PrefManager.BADGE_PERIOD_MONTH;
        } else {
            next = PrefManager.BADGE_PERIOD_DAY;
        }
        pref.setBadgePeriod(next);
        updateStatus();
    }

    private String badgePeriodLabel(String period) {
        if (PrefManager.BADGE_PERIOD_WEEK.equals(period)) return getString(R.string.badge_period_week);
        if (PrefManager.BADGE_PERIOD_MONTH.equals(period)) return getString(R.string.badge_period_month);
        return getString(R.string.badge_period_day);
    }

    private void changeChallengeRewardLimit(int delta) {
        if (!requireEditMode()) return;
        if (!pref.isChallengeRewardLimitEnabled()) {
            toast(getString(R.string.challenge_reward_limit_need_enable));
            return;
        }
        int value = Math.max(1, Math.min(20, pref.getChallengeRewardLimit() + delta));
        pref.setChallengeRewardLimit(value);
        updateStatus();
    }

    private void changeChallengeWrong(int delta) {
        if (!requireEditMode()) return;
        int max = Math.max(0, pref.getChallengeQuestions() - 1);
        int value = pref.getChallengeMaxWrong() + delta;
        if (delta > 0 && value > max) {
            toast(getString(R.string.challenge_wrong_must_be_less));
            return;
        }
        pref.setChallengeMaxWrong(Math.max(0, Math.min(max, value)));
        updateStatus();
    }

    private void updateChallengeUi(boolean editable) {
        if (tvRewardDuration == null) return;
        int reward = pref.getRewardMinutes();
        tvRewardDuration.setText(R.string.settings_section_reward);
        tvRewardHours.setText(getString(R.string.unit_hours_value, reward / 60));
        tvRewardMinutes.setText(getString(R.string.unit_minutes_padded, reward % 60));
        btnChallengeToggle.setText(getString(R.string.challenge_btn,
                getString(pref.isChallengeEnabled() ? R.string.switch_on : R.string.switch_off)));
        btnChallengeToggle.setEnabled(true);
        btnChallengeToggle.setAlpha(editable ? 1f : 0.4f);
        tvChallengeQuestions.setText(getString(R.string.challenge_questions, pref.getChallengeQuestions()));
        tvChallengeWrong.setText(getString(R.string.challenge_wrong, pref.getChallengeMaxWrong()));
        boolean limitOn = pref.isChallengeRewardLimitEnabled();
        btnChallengeRewardLimitToggle.setText(getString(R.string.challenge_reward_limit_btn,
                getString(limitOn ? R.string.switch_on : R.string.switch_off)));
        btnChallengeRewardLimitToggle.setEnabled(true);
        btnChallengeRewardLimitToggle.setAlpha(editable ? 1f : 0.4f);
        tvChallengeRewardLimit.setText(getString(R.string.challenge_reward_limit_value,
                pref.getChallengeRewardLimit()));
        if (btnBadgePeriod != null) {
            btnBadgePeriod.setText(getString(R.string.challenge_badge_period_btn,
                    badgePeriodLabel(pref.getBadgePeriod())));
            btnBadgePeriod.setEnabled(true);
            btnBadgePeriod.setAlpha(editable ? 1f : 0.4f);
        }
        if (btnChallengeBadgeVisible != null) {
            btnChallengeBadgeVisible.setText(getString(R.string.challenge_badge_visible_btn,
                    getString(pref.isChallengeBadgeVisible()
                            ? R.string.challenge_badge_visible_on
                            : R.string.challenge_badge_visible_off)));
            btnChallengeBadgeVisible.setEnabled(true);
            btnChallengeBadgeVisible.setAlpha(editable ? 1f : 0.4f);
        }
        // 始终可聚焦/可点击：只读时点击会先要求 PIN，进入设置模式后再改
        btnChallengeRewardLimitMinus.setEnabled(true);
        btnChallengeRewardLimitPlus.setEnabled(true);
        float stepAlpha = (limitOn && editable) ? 1f : 0.4f;
        btnChallengeRewardLimitMinus.setAlpha(stepAlpha);
        btnChallengeRewardLimitPlus.setAlpha(stepAlpha);
        if (btnResetReward != null) {
            btnResetReward.setEnabled(true);
            btnResetReward.setAlpha(editable ? 1f : 0.4f);
        }
        int[] ids = {R.id.btnChallengeQMinus, R.id.btnChallengeQPlus,
                R.id.btnChallengeWrongMinus, R.id.btnChallengeWrongPlus,
                R.id.btnRewardHourMinus, R.id.btnRewardHourPlus,
                R.id.btnRewardMinMinus, R.id.btnRewardMinPlus};
        for (int id : ids) {
            View v = findViewById(id);
            if (v != null) {
                v.setEnabled(true);
                v.setAlpha(editable ? 1f : 0.4f);
            }
        }
    }

    private void updateDailyLimitUi(boolean editable) {
        if (tvDailyLimitStatus == null) return;
        int total = pref.getDailyLimitMinutes();
        int hours = total / 60;
        int minutes = total % 60;
        boolean on = pref.isDailyLimitEnabled();

        tvDailyHours.setText(getString(R.string.unit_hours_value, hours));
        tvDailyMinutes.setText(getString(R.string.unit_minutes_padded, minutes));
        btnDailyLimitToggle.setText(getString(R.string.daily_toggle,
                getString(on ? R.string.switch_on : R.string.switch_off)));
        btnDailyLimitToggle.setEnabled(true);
        btnDailyLimitToggle.setAlpha(editable ? 1f : 0.4f);
        int[] ids = {R.id.btnDailyHourMinus, R.id.btnDailyHourPlus,
                R.id.btnDailyMinMinus, R.id.btnDailyMinPlus};
        for (int id : ids) {
            View v = findViewById(id);
            if (v != null) {
                v.setEnabled(true);
                v.setAlpha(editable ? 1f : 0.4f);
            }
        }

        if (on) {
            if (pref.isDailyLimitReached()) {
                tvDailyLimitStatus.setText(getString(R.string.daily_limit_reached, hours, minutes));
                tvDailyLimitStatus.setTextColor(getResources().getColor(R.color.wrong_red));
            } else {
                tvDailyLimitStatus.setText(getString(R.string.daily_limit_remaining,
                        formatRemainingDuration(pref.getDailyRemainingSeconds()), hours, minutes));
                tvDailyLimitStatus.setTextColor(getResources().getColor(R.color.correct_green));
            }
        } else {
            tvDailyLimitStatus.setText(R.string.daily_limit_off);
            tvDailyLimitStatus.setTextColor(getResources().getColor(R.color.text_secondary));
        }

        if (tvDailyStats != null) {
            int lockRounds = pref.getDailyLockRounds();
            int practiceRounds = pref.getDailyPracticeRounds();
            tvDailyStats.setText(getString(R.string.daily_stats,
                    pref.getDailyAnswered(), pref.getDailyCorrectCount(), pref.getDailyWrongCount(),
                    lockRounds, practiceRounds, pref.getDailyLimitRounds(),
                    pref.getDailyChallengeRounds(),
                    formatDuration(pref.getDailyRewardSeconds()),
                    pref.isRewardActive()
                            ? formatRemainingDuration(pref.getRewardRemainingMillis() / 1000L)
                            : getString(R.string.value_none)));
        }
        if (tvDailyWatch != null) {
            tvDailyWatch.setText(getString(R.string.today_total, formatDuration(pref.getDailyTotalSeconds())));
        }
    }

    private String statusText(int valueRes) {
        return getString(R.string.status_label) + getString(valueRes);
    }

    private String formatDuration(long seconds) {
        long total = Math.max(0, seconds);
        long hours = total / 3600;
        long minutes = (total % 3600) / 60;
        return hours > 0
                ? getString(R.string.duration_hours_minutes, hours, minutes)
                : getString(R.string.duration_minutes, minutes);
    }

    /** 剩余时长向上取整到分钟，避免剩余 59 秒显示成 0 分。 */
    private String formatRemainingDuration(long seconds) {
        long minutes = (Math.max(0, seconds) + 59) / 60;
        long hours = minutes / 60;
        long mins = minutes % 60;
        return hours > 0
                ? getString(R.string.duration_hours_minutes, hours, mins)
                : getString(R.string.duration_minutes, mins);
    }

    /** 调整出题间隔（1~120 分钟）；孩子模式计时中则按新间隔重新开始计时。 */
    private void changeInterval(int delta) {        if (!requireEditMode()) return;
        int oldValue = pref.getIntervalMinutes();
        int newValue = Math.min(120, Math.max(1, oldValue + delta));
        if (newValue == oldValue) {
            queueAdjustToast(getString(R.string.interval_already, newValue));
            return;
        }
        pref.setIntervalMinutes(newValue);
        boolean restarted = false;
        if (pref.isChildMode() && !pref.isLocked()
                && (pref.isTimerActive() || pref.isTimerPaused())) {
            pref.startTimer(newValue);
            startLockService();
            restarted = true;
        }
        updateStatus();
        queueAdjustToast(restarted
                ? getString(R.string.interval_restarted, newValue)
                : getString(R.string.interval_set, newValue));
    }

    // ==================== 桌面模式：应用列表筛选 ====================

    /** 按当前已安装应用构建筛选宫格（每行 10 个，撑满屏幕宽度）。 */
    private void ensureAppFilterBuilt() {
        if (appFilterBuilt || layoutAppFilter == null) return;
        appFilterBuilt = true;
        appFilterTiles.clear();
        appFilterPackages.clear();
        appFilterLabels.clear();
        layoutAppFilter.removeAllViews();

        final PackageManager pm = getPackageManager();
        Map<String, ResolveInfo> unique = new LinkedHashMap<>();
        addLauncherApps(unique, Intent.CATEGORY_LEANBACK_LAUNCHER);
        addLauncherApps(unique, Intent.CATEGORY_LAUNCHER);
        List<ResolveInfo> list = new ArrayList<>(unique.values());
        sortFilterList(list, pm);

        LayoutInflater inflater = LayoutInflater.from(this);
        LinearLayout row = null;
        int column = 0;
        for (ResolveInfo info : list) {
            if (info.activityInfo == null) continue;
            final String pkg = info.activityInfo.packageName;
            if (pkg.equals(getPackageName())) continue;
            String label = String.valueOf(info.loadLabel(pm));
            if (label.isEmpty()) label = pkg;

            if (column == 0) {
                row = new LinearLayout(this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.CENTER);
                LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT);
                rowLp.bottomMargin = dp(4);
                layoutAppFilter.addView(row, rowLp);
            }

            View tile = inflater.inflate(R.layout.item_app_filter, row, false);
            ImageView icon = tile.findViewById(R.id.imgFilterIcon);
            TextView name = tile.findViewById(R.id.tvFilterName);
            icon.setImageDrawable(info.loadIcon(pm));
            name.setText(label);
            tile.setTag(pkg);
            tile.setOnClickListener(v -> {
                if (!requireEditMode()) return;
                toggleAppFilter(pkg);
            });

            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
            int margin = dp(3);
            lp.setMargins(margin, margin, margin, margin);
            row.addView(tile, lp);

            appFilterTiles.add(tile);
            appFilterPackages.add(pkg);
            appFilterLabels.add(label);

            column++;
            if (column == FILTER_COLUMNS) column = 0;
        }

        // 最后一行不足 10 个时补占位，保持列宽一致
        if (row != null && column != 0) {
            for (int k = column; k < FILTER_COLUMNS; k++) {
                View spacer = new View(this);
                row.addView(spacer, new LinearLayout.LayoutParams(0, 1, 1f));
            }
        }
        refreshAppFilterTiles();
    }

    private void addLauncherApps(Map<String, ResolveInfo> target, String category) {
        try {
            Intent intent = new Intent(Intent.ACTION_MAIN).addCategory(category);
            for (ResolveInfo info : getPackageManager().queryIntentActivities(intent, 0)) {
                if (info.activityInfo == null) continue;
                String pkg = info.activityInfo.packageName;
                if (!target.containsKey(pkg)) target.put(pkg, info);
            }
        } catch (Exception ignore) {
        }
    }

    private Set<String> currentAppSelection() {
        return pref.isAppFilterConfigured()
                ? pref.getAppFilter()
                : new HashSet<>(appFilterPackages);
    }

    private void toggleAppFilter(String pkg) {
        Set<String> selected = currentAppSelection();
        if (selected.contains(pkg)) {
            selected.remove(pkg);
        } else {
            selected.add(pkg);
        }
        pref.setAppFilter(selected);
        refreshAppFilterTiles();
        updateStatus();
    }

    private void refreshAppFilterTiles() {
        Set<String> selected = currentAppSelection();
        for (int i = 0; i < appFilterTiles.size(); i++) {
            boolean on = selected.contains(appFilterPackages.get(i));
            TextView check = appFilterTiles.get(i).findViewById(R.id.tvFilterCheck);
            if (check != null) check.setVisibility(on ? View.VISIBLE : View.INVISIBLE);
        }
    }

    /** 应用筛选列表排序：优先按用户自定义顺序，其余按名称。 */
    private void sortFilterList(List<ResolveInfo> list, final PackageManager pm) {
        final Map<String, Integer> index = new HashMap<>();
        List<String> order = pref.getAppOrder();
        for (int i = 0; i < order.size(); i++) index.put(order.get(i), i);
        Collections.sort(list, new Comparator<ResolveInfo>() {
            @Override
            public int compare(ResolveInfo a, ResolveInfo b) {
                String pa = a.activityInfo.packageName;
                String pb = b.activityInfo.packageName;
                Integer ia = index.get(pa);
                Integer ib = index.get(pb);
                if (ia != null && ib != null) return ia - ib;
                if (ia != null) return -1;
                if (ib != null) return 1;
                return String.valueOf(a.loadLabel(pm)).compareToIgnoreCase(String.valueOf(b.loadLabel(pm)));
            }
        });
    }

    /** 桌面模式应用筛选区的显示与可编辑状态。 */
    private void updateAppMonitorUi(boolean editable) {
        boolean access = isNotificationAccessEnabled();
        boolean accessibilityEnabled = isAccessibilityEnabled();

        tvNotificationAccessStatus.setText(access
                ? R.string.notif_access_on
                : R.string.notif_access_off);
        tvNotificationAccessStatus.setTextColor(getResources().getColor(
                access ? R.color.correct_green : R.color.warning_orange));
        if (btnNotificationAccess != null) {
            btnNotificationAccess.setText(access ? R.string.notif_access_btn_on : R.string.notification_access_enable);
            btnNotificationAccess.setEnabled(true);
            btnNotificationAccess.setAlpha(editable ? 1f : 0.4f);
        }

        boolean block = pref.isAppBlockEnabled();
        int count = pref.getBlockedApps().size();
        String appSuffix = block && !accessibilityEnabled
                ? getString(R.string.app_block_suffix_missing)
                : getString(R.string.app_block_suffix_count, count);
        tvAppBlockStatus.setText(getString(R.string.app_block_state,
                getString(block ? R.string.switch_on : R.string.switch_off), appSuffix));
        if (btnAppBlockToggle != null) {
            btnAppBlockToggle.setText(block ? R.string.app_block_btn_on : R.string.app_block_btn_off);
            btnAppBlockToggle.setEnabled(true);
            btnAppBlockToggle.setAlpha(editable ? 1f : 0.4f);
        }
        if (btnAppBlockChoose != null) {
            btnAppBlockChoose.setText(getString(R.string.app_block_choose, count));
            btnAppBlockChoose.setEnabled(true);
            btnAppBlockChoose.setAlpha(editable ? 1f : 0.4f);
        }

        boolean titleBlock = pref.isTitleBlockEnabled();
        String keywords = pref.getTitleBlockKeywords();
        String titleSuffix;
        if (titleBlock && (!access || !accessibilityEnabled)) {
            titleSuffix = getString(R.string.title_block_suffix_missing);
        } else if (keywords == null || keywords.trim().isEmpty()) {
            titleSuffix = getString(R.string.title_block_suffix_no_keywords);
        } else if (pref.getTitleBlockApps().isEmpty()) {
            titleSuffix = getString(R.string.title_block_suffix_no_apps);
        } else {
            titleSuffix = getString(R.string.title_block_suffix_set);
        }
        if (tvTitleBlockStatus != null) {
            tvTitleBlockStatus.setText(getString(R.string.title_block_state,
                getString(titleBlock ? R.string.switch_on : R.string.switch_off), titleSuffix));
        }
        if (btnTitleBlockToggle != null) {
            btnTitleBlockToggle.setText(titleBlock ? R.string.title_block_btn_on : R.string.title_block_btn_off);
            btnTitleBlockToggle.setEnabled(true);
            btnTitleBlockToggle.setAlpha(editable ? 1f : 0.4f);
        }
    }
    private String appLabel(String pkg) {
        if (pkg == null || pkg.isEmpty()) return getString(R.string.app_unknown);
        String cached = appLabelCache.get(pkg);
        if (cached != null) return cached;
        String label = pkg;
        try {
            PackageManager pm = getPackageManager();
            label = pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString();
        } catch (Exception ignore) {
        }
        appLabelCache.put(pkg, label);
        return label;
    }

    private boolean isNotificationAccessEnabled() {
        try {
            ComponentName cn = new ComponentName(this, NowPlayingService.class);
            String enabled = Settings.Secure.getString(getContentResolver(),
                    "enabled_notification_listeners");
            if (enabled == null) return false;
            return enabled.contains(cn.flattenToString())
                    || enabled.contains(cn.flattenToShortString())
                    || enabled.contains(getPackageName() + "/" + NowPlayingService.class.getName());
        } catch (Exception e) {
            return false;
        }
    }

    private void openNotificationAccessSettings(boolean disable) {
        Intent intent = new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS);
        if (tryStart(intent)) return;
        showNotificationAccessAdbHelp(disable);
    }

    private void showNotificationAccessAdbHelp(boolean disable) {
        String message = disable
                ? AdbCommands.hint(this, "notification_access", false, R.string.adb_help_unavailable)
                : AdbCommands.hint(this, "notification_access", true, R.string.adb_help_unavailable);
        showAdbHelp(disable ? R.string.settings_notif_disable_title
                : R.string.notification_access_enable, message);
    }

    private void showAppBlockPicker() {
        ensureAppFilterBuilt();
        final List<String> packages = new ArrayList<>();
        final List<String> labels = new ArrayList<>();
        for (int i = 0; i < appFilterPackages.size(); i++) {
            String pkg = appFilterPackages.get(i);
            if (getPackageName().equals(pkg) || isDefaultHomePackage(pkg)) continue;
            packages.add(pkg);
            labels.add(appFilterLabels.get(i));
        }
        if (packages.isEmpty()) {
            toast(getString(R.string.settings_toast_39));
            return;
        }

        final Set<String> selected = new HashSet<>(pref.getBlockedApps());
        final List<View> tiles = new ArrayList<>();
        final LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(12);
        content.setPadding(pad, pad, pad, pad);

        LinearLayout actions = new LinearLayout(this);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        actions.setGravity(Gravity.CENTER);
        Button all = new Button(this);
        all.setText(R.string.action_select_all);
        all.setTextSize(14);
        Button none = new Button(this);
        none.setText(R.string.action_select_none);
        none.setTextSize(14);
        actions.addView(all);
        actions.addView(none);
        content.addView(actions);

        boolean portrait = getResources().getConfiguration().orientation
                == Configuration.ORIENTATION_PORTRAIT;
        int availableWidth = getResources().getDisplayMetrics().widthPixels - dp(32);
        int columns = Math.max(4, availableWidth / dp(64));
        columns = Math.min(columns, portrait ? 8 : 30);
        int maxHeight = (int) (getResources().getDisplayMetrics().heightPixels * 0.62f);
        GridView grid = new GridView(this);
        grid.setNumColumns(columns);
        grid.setStretchMode(GridView.STRETCH_COLUMN_WIDTH);
        grid.setHorizontalSpacing(dp(2));
        grid.setVerticalSpacing(dp(2));
        grid.setPadding(0, 0, 0, dp(40));
        grid.setClipToPadding(false);
        grid.setOverScrollMode(View.OVER_SCROLL_NEVER);
        grid.setVerticalScrollBarEnabled(true);
        grid.setLayoutParams(new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, maxHeight));
        content.addView(grid);

        final LayoutInflater inflater = LayoutInflater.from(this);
        final BaseAdapter adapter = new BaseAdapter() {
            @Override
            public int getCount() {
                return packages.size();
            }

            @Override
            public Object getItem(int position) {
                return packages.get(position);
            }

            @Override
            public long getItemId(int position) {
                return position;
            }

            @Override
            public View getView(int position, View convertView, ViewGroup parent) {
                View tile = convertView;
                if (tile == null) {
                    tile = inflater.inflate(R.layout.item_app_filter, parent, false);
                }
                final String pkg = packages.get(position);
                ImageView icon = tile.findViewById(R.id.imgFilterIcon);
                TextView name = tile.findViewById(R.id.tvFilterName);
                TextView check = tile.findViewById(R.id.tvFilterCheck);
                try {
                    icon.setImageDrawable(getPackageManager().getApplicationIcon(pkg));
                } catch (Exception ignore) {
                }
                name.setText(labels.get(position));
                if (check != null) {
                    check.setVisibility(selected.contains(pkg) ? View.VISIBLE : View.INVISIBLE);
                }
                tile.setOnClickListener(v -> {
                    if (selected.contains(pkg)) selected.remove(pkg);
                    else selected.add(pkg);
                    pref.setBlockedApps(selected);
                    notifyDataSetChanged();
                });
                return tile;
            }
        };
        grid.setAdapter(adapter);
        all.setOnClickListener(v -> {
            selected.clear();
            selected.addAll(packages);
            pref.setBlockedApps(selected);
            adapter.notifyDataSetChanged();
        });
        none.setOnClickListener(v -> {
            selected.clear();
            pref.setBlockedApps(selected);
            adapter.notifyDataSetChanged();
        });

        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle(R.string.picker_title_blocked)
                .setView(content)
                .setNegativeButton(R.string.action_done, (d, w) -> updateStatus())
                .create();
        appBlockDialog = dialog;
        dialog.setOnDismissListener(d -> {
            if (appBlockDialog == d) appBlockDialog = null;
            updateStatus();
        });
        dialog.show();
        try {
            Window window = dialog.getWindow();
            if (window != null) {
                window.setLayout(android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                        android.view.ViewGroup.LayoutParams.WRAP_CONTENT);
            }
        } catch (Exception ignore) {
        }
    }

    private void updateBlockPickerChecks(List<View> tiles, List<String> packages, Set<String> selected) {
        for (int i = 0; i < tiles.size(); i++) {
            TextView check = tiles.get(i).findViewById(R.id.tvFilterCheck);
            if (check != null) {
                check.setVisibility(selected.contains(packages.get(i)) ? View.VISIBLE : View.INVISIBLE);
            }
        }
    }

    private boolean isDefaultHomePackage(String pkg) {
        try {
            Intent home = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME);
            ResolveInfo info = getPackageManager().resolveActivity(home, PackageManager.MATCH_DEFAULT_ONLY);
            return info != null && info.activityInfo != null && pkg.equals(info.activityInfo.packageName);
        } catch (Exception e) {
            return false;
        }
    }

    private void updateAppFilterUi(boolean editable) {
        if (layoutAppFilterSection == null) return;
        boolean homeMode = pref.isHomeModeEnabled();
        layoutAppFilterSection.setVisibility(homeMode ? View.VISIBLE : View.GONE);
        if (!homeMode) return;

        ensureAppFilterBuilt();
        Set<String> selected = currentAppSelection();
        for (int i = 0; i < appFilterTiles.size(); i++) {
            View tile = appFilterTiles.get(i);
            tile.setEnabled(true);
            boolean on = i < appFilterPackages.size() && selected.contains(appFilterPackages.get(i));
            tile.setAlpha(editable ? (on ? 1f : 0.45f) : 0.4f);
            TextView check = tile.findViewById(R.id.tvFilterCheck);
            if (check != null) check.setVisibility(on ? View.VISIBLE : View.INVISIBLE);
        }
        if (btnAppFilterAll != null) {
            btnAppFilterAll.setEnabled(true);
            btnAppFilterAll.setAlpha(editable ? 1f : 0.4f);
        }
        if (btnAppFilterNone != null) {
            btnAppFilterNone.setEnabled(true);
            btnAppFilterNone.setAlpha(editable ? 1f : 0.4f);
        }
        if (btnAppFilterChoose != null) {
            btnAppFilterChoose.setText(getString(R.string.app_filter_choose, selected.size()));
            btnAppFilterChoose.setEnabled(true);
            btnAppFilterChoose.setAlpha(editable ? 1f : 0.4f);
        }

        int total = appFilterPackages.size();
        int count = selected.size();
        tvAppFilterStatus.setText(getString(R.string.app_filter_state, count, total)
                + (pref.isAppFilterConfigured() ? "" : getString(R.string.app_filter_default)));
    }

    /** 显示应用版本号（versionName + versionCode）。 */
    private void showVersion() {
        if (tvVersion == null) return;
        try {
            PackageInfo info = getPackageManager().getPackageInfo(getPackageName(), 0);
            String name = info.versionName == null ? "" : info.versionName;
            if (!name.startsWith("v") && !name.startsWith("V")) name = "v" + name;
            tvVersion.setText(getString(R.string.version_value, name));
        } catch (Exception e) {
            tvVersion.setText(getString(R.string.version_value, getString(R.string.value_unknown)));
        }
    }

    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        applyResponsiveLayout();
        if (appBlockDialog != null && appBlockDialog.isShowing()) {
            appBlockDialog.dismiss();
            appBlockDialog = null;
            handler.post(this::showAppBlockPicker);
        }
    }

    /** 手机竖屏时把拥挤的按钮行改为纵向；横屏恢复原布局。 */
    private void applyResponsiveLayout() {
        boolean portrait = getResources().getConfiguration().orientation
                == Configuration.ORIENTATION_PORTRAIT;
        applyResponsiveRow(R.id.rowPermission, portrait);
        applyResponsiveRow(R.id.rowAutoStart, portrait);
        applyResponsiveRow(R.id.rowWeb, portrait);
        applyResponsiveRow(R.id.rowOnline, portrait);

        LinearLayout daily = findViewById(R.id.rowDailyContainer);
        if (daily != null) {
            daily.setOrientation(portrait ? LinearLayout.VERTICAL : LinearLayout.HORIZONTAL);
            daily.setGravity(portrait ? Gravity.CENTER_HORIZONTAL : Gravity.NO_GRAVITY);
            ViewGroup.LayoutParams dlp = daily.getLayoutParams();
            dlp.width = portrait ? ViewGroup.LayoutParams.MATCH_PARENT
                    : ViewGroup.LayoutParams.WRAP_CONTENT;
            daily.setLayoutParams(dlp);
        }
        applyDailyGroup(R.id.rowDailyHours, portrait);
        applyDailyGroup(R.id.rowDailyMinutes, portrait);
        applyResponsiveRow(R.id.rowRewardContainer, portrait);
        applyDailyGroup(R.id.rowRewardHours, portrait);
        applyDailyGroup(R.id.rowRewardMinutes, portrait);
        applyIntervalGrid(portrait);
    }

    private void applyResponsiveRow(int id, boolean portrait) {
        LinearLayout row = findViewById(id);
        if (row == null) return;
        row.setOrientation(portrait ? LinearLayout.VERTICAL : LinearLayout.HORIZONTAL);
        row.setGravity(portrait ? Gravity.CENTER_HORIZONTAL : Gravity.NO_GRAVITY);
        ViewGroup.LayoutParams lp = row.getLayoutParams();
        lp.width = portrait ? ViewGroup.LayoutParams.MATCH_PARENT
                : ViewGroup.LayoutParams.WRAP_CONTENT;
        row.setLayoutParams(lp);
    }

    private void applyDailyGroup(int id, boolean portrait) {
        LinearLayout row = findViewById(id);
        if (row == null) return;
        row.setGravity(portrait
                ? (Gravity.CENTER_HORIZONTAL | Gravity.CENTER_VERTICAL)
                : Gravity.CENTER_VERTICAL);
        ViewGroup.LayoutParams lp = row.getLayoutParams();
        lp.width = portrait ? ViewGroup.LayoutParams.MATCH_PARENT
                : ViewGroup.LayoutParams.WRAP_CONTENT;
        row.setLayoutParams(lp);
    }

    private void applyIntervalGrid(boolean portrait) {
        GridLayout grid = findViewById(R.id.gridInterval);
        if (grid == null) return;
        ViewGroup.LayoutParams glp = grid.getLayoutParams();
        glp.width = ViewGroup.LayoutParams.WRAP_CONTENT;
        grid.setLayoutParams(glp);

        int[] ids = {R.id.btnIntervalMinus10, R.id.btnIntervalMinus1,
                R.id.btnIntervalPlus1, R.id.btnIntervalPlus10};
        // 竖屏：-1/+1 第一排，-10/+10 第二排；横屏恢复 -10/-1/+1/+10。
        int[][] landscape = {{0, 0}, {0, 1}, {0, 2}, {0, 3}};
        int[][] portraitPos = {{1, 0}, {0, 0}, {0, 1}, {1, 1}};
        int[][] pos = portrait ? portraitPos : landscape;
        for (int i = 0; i < ids.length; i++) {
            View b = findViewById(ids[i]);
            if (b == null) continue;
            GridLayout.LayoutParams lp = (GridLayout.LayoutParams) b.getLayoutParams();
            lp.rowSpec = GridLayout.spec(pos[i][0]);
            lp.columnSpec = GridLayout.spec(pos[i][1]);
            lp.width = ViewGroup.LayoutParams.WRAP_CONTENT;
            b.setLayoutParams(lp);
        }
    }

    private int orientationIndex(String value) {
        for (int i = 0; i < QUIZ_ORIENTATION_VALUES.length; i++) {
            if (QUIZ_ORIENTATION_VALUES[i].equals(value)) return i;
        }
        return 1;
    }

    private void updateQuizOrientationButton() {
        if (btnQuizOrientation == null) return;
        int index = orientationIndex(pref.getQuizOrientation());
        btnQuizOrientation.setText(getString(R.string.orientation_value, quizOrientationLabels()[index]));
        if (isTelevision()) btnQuizOrientation.setVisibility(View.GONE);
    }

    private void showQuizOrientationDialog() {
        int checked = orientationIndex(pref.getQuizOrientation());
        new AlertDialog.Builder(this)
                .setTitle(R.string.quiz_orientation_title)
                .setSingleChoiceItems(quizOrientationLabels(), checked, (dialog, which) -> {
                    String value = QUIZ_ORIENTATION_VALUES[which];
                    pref.setQuizOrientation(value);
                    updateQuizOrientationButton();
                    toast(getString(R.string.quiz_orientation_set, quizOrientationLabels()[which]));
                    updateStatus();
                    dialog.dismiss();
                })
                .setNegativeButton(R.string.action_cancel, null)
                .show();
    }

    private boolean isTelevision() {
        int uiMode = getResources().getConfiguration().uiMode
                & Configuration.UI_MODE_TYPE_MASK;
        return getPackageManager().hasSystemFeature("android.software.leanback")
                || uiMode == Configuration.UI_MODE_TYPE_TELEVISION;
    }

    /** 日程模式下的 TV 设置页提示与今日摘要（与 Web 运行模式卡片同源）；非日程模式也提示今日独立覆盖（D-41）。 */
    private void updateSchedulePanel(boolean schedule) {
        if (tvScheduleHint == null || tvScheduleSummary == null || scheduleSummaryBox == null) return;
        boolean dailyOverride = pref.hasDailyLimitOverrideToday();
        boolean challengeOverride = pref.hasChallengeOverrideToday();
        if (!schedule && !dailyOverride && !challengeOverride) {
            tvScheduleHint.setVisibility(View.GONE);
            scheduleSummaryBox.setVisibility(View.GONE);
            return;
        }
        ScheduleTodayInfo info = ScheduleTodayInfo.from(pref);
        if (!schedule) {
            // 日程模式未启用但今天有独立覆盖：只提示覆盖，不显示时段
            tvScheduleHint.setText(R.string.schedule_override_today);
            tvScheduleHint.setVisibility(View.VISIBLE);
            tvScheduleSummary.setText(scheduleOverridesText(info, true));
            scheduleSummaryBox.setVisibility(View.VISIBLE);
            return;
        }
        if (!pref.isWebRemoteEnabled()) {
            tvScheduleHint.setText(R.string.schedule_web_needed);
        } else if (!info.hasSlots()) {
            tvScheduleHint.setText(R.string.schedule_need_config);
        } else {
            tvScheduleHint.setText(R.string.schedule_configured);
        }
        tvScheduleHint.setVisibility(View.VISIBLE);

        StringBuilder text = new StringBuilder();
        text.append(getString(R.string.schedule_today, scheduleWeekday(info.dayKey)));
        if (info.current != null) {
            text.append('\n').append(getString(R.string.schedule_current,
                    schedulePeriod("child".equals(info.current.mode)),
                    info.current.start, info.current.end));
        } else {
            text.append('\n').append(getString(R.string.schedule_current_empty,
                    getString(pref.isChildMode()
                            ? R.string.schedule_default_child : R.string.schedule_default_parent)));
        }
        if (info.next != null) {
            text.append('\n').append(getString(R.string.schedule_next,
                    schedulePeriod("child".equals(info.next.mode)),
                    info.next.start, info.next.end));
        }
        if (info.slots.isEmpty()) {
            text.append('\n').append(getString(R.string.schedule_no_slots));
        } else {
            StringBuilder slots = new StringBuilder();
            for (int i = 0; i < info.slots.size(); i++) {
                ScheduleTodayInfo.Slot slot = info.slots.get(i);
                if (i > 0) slots.append(" · ");
                slots.append(slot.start).append('-').append(slot.end).append(' ')
                        .append(schedulePeriod("child".equals(slot.mode)));
            }
            text.append('\n').append(getString(R.string.schedule_slots, slots));
        }

        String overrides = scheduleOverridesText(info, false);
        if (!overrides.isEmpty()) text.append('\n').append(overrides);

        tvScheduleSummary.setText(text.toString());
        scheduleSummaryBox.setVisibility(View.VISIBLE);
    }

    /** 每日限时 + 答题挑战摘要；onlyIndependent=true 时只输出今天有独立覆盖的项。 */
    private String scheduleOverridesText(ScheduleTodayInfo info, boolean onlyIndependent) {
        StringBuilder text = new StringBuilder();
        if (!onlyIndependent || info.dailyIndependent) {
            String dailySource = getString(info.dailyIndependent
                    ? R.string.schedule_source_independent : R.string.schedule_source_global);
            String dailyDetail = info.dailyEnabled
                    ? getString(R.string.schedule_daily_on,
                            formatDuration(info.dailyMinutes * 60L),
                            formatDuration(info.dailyUsedSeconds),
                            formatRemainingDuration(info.dailyRemainingSeconds))
                    : getString(R.string.status_off);
            text.append(getString(R.string.schedule_daily, dailySource, dailyDetail));
        }
        if (!onlyIndependent || info.challengeIndependent) {
            if (text.length() > 0) text.append('\n');
            String challengeSource = getString(info.challengeIndependent
                    ? R.string.schedule_source_independent : R.string.schedule_source_global);
            String rewardLimit = info.rewardLimitEnabled
                    ? info.rewardsUsed + "/" + info.rewardLimit
                    : getString(R.string.schedule_reward_unlimited);
            String challengeDetail = info.challengeEnabled
                    ? getString(R.string.schedule_challenge_on,
                            info.challengeQuestions, info.challengeMaxWrong,
                            formatDuration(info.rewardMinutes * 60L), rewardLimit)
                    : getString(R.string.status_off);
            text.append(getString(R.string.schedule_challenge, challengeSource, challengeDetail));
        }
        return text.toString();
    }

    private String scheduleWeekday(String dayKey) {
        String[] keys = {"mon", "tue", "wed", "thu", "fri", "sat", "sun"};
        String[] labels = getResources().getStringArray(R.array.schedule_weekdays);
        for (int i = 0; i < keys.length && i < labels.length; i++) {
            if (keys[i].equals(dayKey)) return labels[i];
        }
        return dayKey == null ? "" : dayKey;
    }

    private String schedulePeriod(boolean child) {
        return getString(child ? R.string.schedule_period_child : R.string.schedule_period_parent);
    }

    private void updateStatus() {
        updateDefaultPinWarning();
        refreshSubjectScopeIfChanged();
        // 模式
        boolean child = pref.isChildMode();
        boolean schedule = pref.isScheduleMode();
        String modeText = schedule
                ? getString(child ? R.string.mode_schedule_child : R.string.mode_schedule_parent)
                : getString(child ? R.string.mode_child : R.string.mode_parent);
        tvMode.setText(getString(R.string.mode_value, modeText));
        btnModeToggle.setText(child ? R.string.mode_toggle_parent : R.string.mode_toggle_child);
        btnScheduleMode.setText(schedule ? R.string.settings_schedule_active : R.string.settings_schedule);
        updateSchedulePanel(schedule);
        // 答题挑战今日开启时，主动入口改名为「答题挑战（暂停计时）」（D-40）
        btnPracticeQuiz.setText(pref.isChallengeEnabledToday()
                ? R.string.settings_text_2_challenge : R.string.settings_text_2);

        // 配置项只在「设置模式」（验证 PIN 且未超时）可改，孩子/家长模式都可以进
        boolean editable = editMode;
        int[] configIds = {
                R.id.btnGradeDown, R.id.btnGradeUp,
                R.id.btnIntervalMinus10, R.id.btnIntervalMinus1,
                R.id.btnIntervalPlus1, R.id.btnIntervalPlus10,
                R.id.btnUnlock3, R.id.btnUnlock5, R.id.btnUnlock10,
                R.id.btnConfigOnline, R.id.btnToggleOnline, R.id.btnQuizOrientation, R.id.btnAppBlockToggle, R.id.btnAppBlockChoose, R.id.btnTitleBlockToggle, R.id.btnAppFilterChoose
        };
        for (int id : configIds) {
            View v = findViewById(id);
            if (v == null) continue;
            v.setEnabled(true);
            v.setAlpha(editable ? 1f : 0.4f);
        }
        updateQuizOrientationButton();
        // 家长 PIN：家长模式下即可修改（不需要进入设置模式）
        View btnPin = findViewById(R.id.btnSetPin);
        btnPin.setEnabled(!child);
        btnPin.setAlpha(child ? 0.4f : 1f);

        // 年级 / 出题范围
        int grade = pref.getGrade();
        tvGrade.setText(getString(R.string.grade_value, gradeLabel(grade)));
        List<String> subs = bank.gradeSubjects(grade);
        List<String> selected = pref.getSelectedSubjects(subs);
        tvSubjects.setText(getString(R.string.subjects_value, describeScope(selected)));
        if (tvSubjectCoverageHint != null) {
            StringBuilder hint = new StringBuilder();
            int unlock = pref.getUnlockCount();
            if (!selected.isEmpty() && selected.size() > unlock) {
                hint.append(getString(R.string.scope_quota_hint, selected.size(), unlock));
            }
            if (!selected.isEmpty()) {
                int scopeGrade = pref.getGrade();
                Map<String, String> editions = pref.getEditionScope(selected);
                requestAvailabilityIfNeeded(scopeGrade, selected, editions);
                int total = 0;
                StringBuilder local = new StringBuilder(getString(R.string.bank_count_label));
                for (int i = 0; i < selected.size(); i++) {
                    String subject = selected.get(i);
                    Map<String, String> one = new HashMap<>();
                    one.put(subject, editions.get(subject) == null ? "" : editions.get(subject));
                    int localStrict = bank.countForScope(scopeGrade,
                            java.util.Collections.singletonList(subject), one);
                    Map<String, String> any = new HashMap<>();
                    any.put(subject, "");
                    int localAny = bank.countForScope(scopeGrade,
                            java.util.Collections.singletonList(subject), any);
                    int[] av = onlineAvailability.get(subject);
                    int count;
                    boolean fallback = false;
                    boolean anyEdition = false;
                    boolean offlineLocal = false;
                    if (av != null) {
                        if (av[0] > 0) count = av[0];
                        else if (av[1] > 0) { count = av[1]; anyEdition = true; }
                        else if (localStrict > 0) { count = localStrict; fallback = true; }
                        else if (localAny > 0) {
                            count = localAny; fallback = true; anyEdition = true;
                        } else count = 0;
                    } else {
                        count = localStrict > 0 ? localStrict : localAny;
                        if (localStrict == 0 && localAny > 0) anyEdition = true;
                        offlineLocal = true;
                    }
                    total += count;
                    if (i > 0) local.append(getString(R.string.join_separator_middle));
                    local.append(getString(R.string.subject_question_count, subject, count));
                    if (fallback) {
                        local.append(getString(anyEdition
                                ? R.string.fallback_builtin_any
                                : R.string.fallback_builtin));
                    } else if (anyEdition) {
                        local.append(getString(offlineLocal
                                ? R.string.builtin_any
                                : R.string.any_edition_same_subject));
                    }
                }
                if (hint.length() > 0) hint.append("\n");
                hint.append(local);
                if (pref.isOnline() && !availabilityChecked) {
                    hint.append(getString(R.string.bank_loading_hint));
                }
                String last = pref.getLastFetchResult();
                String lastText = "";
                if ("online_ok".equals(last)) lastText = getString(R.string.last_fetch_ok);
                else if ("online_partial_local".equals(last)) lastText = getString(R.string.last_fetch_partial);
                else if ("online_empty_local".equals(last)) lastText = getString(R.string.last_fetch_empty);
                else if ("online_error_local".equals(last)) lastText = getString(R.string.last_fetch_failed);
                else if ("local_empty".equals(last)) lastText = getString(R.string.last_fetch_builtin_empty);
                else if ("local_ok".equals(last)) lastText = getString(R.string.last_fetch_builtin);
                if (!lastText.isEmpty()) hint.append("\n").append(lastText);
                if (total == 0 && !"online_ok".equals(pref.getLastFetchResult())) {
                    hint.append(getString(R.string.bank_empty_hint));
                }
            }
            if (hint.length() > 0) {
                tvSubjectCoverageHint.setVisibility(View.VISIBLE);
                tvSubjectCoverageHint.setText(hint.toString());
            } else {
                tvSubjectCoverageHint.setVisibility(View.GONE);
            }
        }
        setScopeEnabled(editable);

        // 间隔 / 题数
        tvInterval.setText(getString(R.string.interval_value, pref.getIntervalMinutes()));
        String intervalMode = pref.getIntervalLockMode();
        if (btnIntervalLockMode != null) {
            btnIntervalLockMode.setText(getString(R.string.interval_lock_mode_btn,
                    intervalLockModeLabel(intervalMode)));
            btnIntervalLockMode.setEnabled(true);
            btnIntervalLockMode.setAlpha(editable ? 1f : 0.4f);
        }
        if (btnIntervalWhitelist != null) {
            boolean whitelistMode = PrefManager.INTERVAL_MODE_WHITELIST.equals(intervalMode);
            btnIntervalWhitelist.setVisibility(whitelistMode ? View.VISIBLE : View.GONE);
            btnIntervalWhitelist.setText(getString(R.string.interval_lock_whitelist_btn,
                    pref.getIntervalLockWhitelist().size()));
            btnIntervalWhitelist.setEnabled(true);
            btnIntervalWhitelist.setAlpha(editable ? 1f : 0.4f);
            if (tvIntervalWhitelistHint != null) {
                tvIntervalWhitelistHint.setVisibility(whitelistMode ? View.VISIBLE : View.GONE);
                tvIntervalWhitelistHint.setText(isAccessibilityEnabled()
                        ? R.string.interval_whitelist_a11y_on
                        : R.string.interval_whitelist_a11y_off);
            }
        }
        if (btnTitleApps != null) {
            btnTitleApps.setText(getString(R.string.title_apps_picker_btn,
                    pref.getTitleBlockApps().size()));
            btnTitleApps.setEnabled(true);
            btnTitleApps.setAlpha(editable ? 1f : 0.4f);
        }
        tvUnlockCount.setText(getString(R.string.unlock_count_value, pref.getUnlockCount()));
        updateWrongAdvanceUi(editable);
        updateEditModeUi(child);
        updateUninstallBlockUi(editable);
        updatePermissionUi(editable);
        updateSelfCheckUi(editable);
        updateWebUi(editable);
        updateDailyLimitUi(editable);
        updateChallengeUi(editable);
        updateAppFilterUi(editable);
        updateAppMonitorUi(editable);

        // 状态
        updateRuntimeStatus();

        // 在线题库状态
        if (tvOnline != null) {
            if (pref.isOnline() && !pref.getServerUrl().isEmpty()) {
                tvOnline.setText(getString(R.string.online_on, pref.getServerUrl(), pref.getChildId()));
            } else {
                tvOnline.setText(R.string.online_off);
            }
        }
    }

    /** 只更新「锁屏状态 + 倒计时」，每秒调用；不读系统设置、不扫题库。 */
    private void updateRuntimeStatus() {
        if (tvStatus == null) return;
        if (pref.isLocked()) {
            tvStatus.setText(statusText(R.string.status_locked));
            tvStatus.setTextColor(getResources().getColor(R.color.wrong_red));
            tvRemaining.setText(R.string.status_unlock_hint);
        } else if (pref.isTimerActive()) {
            long remaining = pref.getRemainingMillis();
            if (remaining <= 0) {
                tvStatus.setText(statusText(R.string.status_time_up));
                tvStatus.setTextColor(getResources().getColor(R.color.wrong_red));
            } else {
                long totalSec = remaining / 1000;
                tvStatus.setText(statusText(R.string.status_free));
                tvStatus.setTextColor(getResources().getColor(R.color.correct_green));
                tvRemaining.setText(getString(R.string.status_countdown,
                    String.format("%02d:%02d", totalSec / 60, totalSec % 60)));
            }
        } else {
            tvStatus.setText(statusText(R.string.status_idle));
            tvStatus.setTextColor(getResources().getColor(R.color.text_secondary));
            tvRemaining.setText("");
        }
    }

    /** 答错后跳转方式 UI：进入设置模式后可改；手动跳转时秒数不可调。 */
    private void updateWrongAdvanceUi(boolean editable) {
        boolean delay = pref.isWrongAdvanceDelay();
        btnAdvanceDelay.setText(delay ? R.string.advance_delay_on : R.string.advance_delay_off);
        btnAdvanceManual.setText(delay ? R.string.advance_manual_off : R.string.advance_manual_on);
        btnAdvanceDelay.setAlpha(editable ? (delay ? 1f : 0.45f) : 0.4f);
        btnAdvanceManual.setAlpha(editable ? (delay ? 0.45f : 1f) : 0.4f);
        btnAdvanceDelay.setEnabled(true);
        btnAdvanceManual.setEnabled(true);
        tvDelaySeconds.setText(getString(R.string.settings_wrong_delay, pref.getWrongDelaySeconds()));
        tvDelaySeconds.setAlpha(editable ? (delay ? 1f : 0.4f) : 0.4f);
        // 保持可聚焦/可点击：非设置模式点击时由 requireEditMode() 触发 PIN 验证。
        btnDelayMinus.setEnabled(true);
        btnDelayPlus.setEnabled(true);
        btnDelayMinus.setAlpha(editable && delay ? 1f : 0.4f);
        btnDelayPlus.setAlpha(editable && delay ? 1f : 0.4f);
    }

    // ==================== 出题范围（学科多选 + 每学科版本） ====================

    /** 异步检查在线各科题量，供设置页覆盖提示使用。 */
    private void requestAvailabilityIfNeeded(int grade, List<String> subjects,
                                              Map<String, String> editions) {
        if (!pref.isOnline() || pref.getServerUrl().isEmpty() || pref.getChildId().isEmpty()) {
            return;
        }
        if (System.currentTimeMillis() < availabilityRetryAt) return;
        String key = grade + "|" + subjects + "|" + editions;
        if (key.equals(availabilityKey)) return;
        availabilityKey = key;
        availabilityChecked = false;
        final int generation = ++availabilityGeneration;
        final String server = pref.getServerUrl();
        final String editionParam = editionParameter(subjects, editions);
        new Thread(() -> {
            Map<String, int[]> av = QuestionBank.fetchAvailability(
                    server, grade, subjects, editionParam);
            runOnUiThread(() -> {
                // 生命周期：Activity 已销毁就丢弃
                if (isFinishing() || isDestroyed()) return;
                // 代际：已有更新的请求，丢弃这次结果
                if (generation != availabilityGeneration) return;
                if (av == null) {
                    // 失败不占用 key，但退避 60 秒再试（复审 N-55）
                    availabilityKey = "";
                    availabilityChecked = false;
                    availabilityRetryAt = System.currentTimeMillis() + AVAILABILITY_RETRY_MS;
                    return;
                }
                onlineAvailability.clear();
                onlineAvailability.putAll(av);
                availabilityChecked = true;
                updateStatus();
            });
        }).start();
    }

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
            if (edition.isEmpty()) hasEmpty = true;
            else if (first == null) first = edition;
            else if (!first.equals(edition)) allSame = false;
        }
        if (first == null) return "";
        if (!hasEmpty && allSame) return first;
        return aligned.toString();
    }

    /** 年级切换：清理不在新年级的学科/版本，空选择默认全选。 */
    private void normalizeScopeForGrade(int grade) {        List<String> all = bank.gradeSubjects(grade);
        Map<String, List<String>> validEditions = new HashMap<>();
        for (String subject : all) {
            validEditions.put(subject, bank.editionsForSubject(grade, subject));
        }
        pref.normalizeScopeForGrade(all, validEditions);
    }

    /** 按当前年级重建学科范围：每行 = 学科开关（✓/○） + 版本选择。 */
    private String subjectScopeSignature(List<String> all) {
        return pref.getSelectedSubjects(all).toString();
    }

    /** Web 端修改学科后，设置页按钮需要重新绑定，避免仍显示旧的 ✓/○。 */
    private void refreshSubjectScopeIfChanged() {
        if (layoutSubjectScope == null) return;
        List<String> all = bank.gradeSubjects(pref.getGrade());
        String sig = subjectScopeSignature(all);
        if (!sig.equals(lastSubjectScopeSignature)) rebuildSubjectScope();
    }

    private void rebuildSubjectScope() {        if (layoutSubjectScope == null) return;
        layoutSubjectScope.removeAllViews();
        final List<String> all = bank.gradeSubjects(pref.getGrade());
        for (final String subject : all) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);

            final Button btnSubject = makeScopeButton(150);
            bindSubjectButton(btnSubject, subject);
            btnSubject.setOnClickListener(v -> {
                if (!requireEditMode()) return;
                List<String> selected = pref.getSelectedSubjects(all);
                if (selected.contains(subject) && selected.size() <= 1) {
                    toast(getString(R.string.settings_toast_40));
                    return;
                }
                pref.setSubjectSelected(subject, !selected.contains(subject), all);
                bindSubjectButton(btnSubject, subject);
                lastSubjectScopeSignature = subjectScopeSignature(all);
                updateStatus();
            });

            final Button btnEdition = makeScopeButton(230);
            bindEditionButton(btnEdition, subject);
            btnEdition.setOnClickListener(v -> {
                if (!requireEditMode()) return;
                showEditionDialog(subject, btnEdition);
            });

            row.addView(btnSubject);
            row.addView(btnEdition);
            layoutSubjectScope.addView(row);
        }
        lastSubjectScopeSignature = subjectScopeSignature(all);
        setScopeEnabled(editMode);
    }

    private Button makeScopeButton(int minWidthDp) {
        Button b = new Button(this);
        b.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 18);
        b.setTextColor(getResources().getColor(R.color.btn_text));
        b.setBackgroundResource(R.drawable.btn_settings_bg);
        b.setMinHeight(dp(56));
        b.setMinWidth(dp(minWidthDp));
        b.setFocusable(true);
        b.setClickable(true);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.leftMargin = dp(4);
        lp.rightMargin = dp(4);
        lp.topMargin = dp(4);
        b.setLayoutParams(lp);
        return b;
    }

    private void bindSubjectButton(Button b, String subject) {
        boolean on = pref.isSubjectSelected(subject);
        b.setText((on ? getString(R.string.mark_selected) : getString(R.string.mark_unselected))
                + subject);
        b.setAlpha(on ? 1f : 0.45f);
    }

    private void bindEditionButton(Button b, String subject) {
        String edition = pref.getEditionForSubject(subject);
        if (!edition.isEmpty() && !bank.editionsForSubject(pref.getGrade(), subject).contains(edition)) {
            edition = "";
        }
        b.setText(getString(R.string.version_value, edition.isEmpty()
                ? getString(R.string.value_any) : edition));
    }

    /** 版本选择弹窗：任意版本 + 该学科题库中出现过的版本。 */
    private void showEditionDialog(String subject, Button btnEdition) {
        List<String> editions = bank.editionsForSubject(pref.getGrade(), subject);
        final String[] items = new String[editions.size() + 1];
        items[0] = getString(R.string.any_edition);
        for (int i = 0; i < editions.size(); i++) items[i + 1] = editions.get(i);

        String current = pref.getEditionForSubject(subject);
        int checked = 0;
        for (int i = 0; i < editions.size(); i++) {
            if (editions.get(i).equals(current)) {
                checked = i + 1;
                break;
            }
        }

        new AlertDialog.Builder(this)
                .setTitle(getString(R.string.edition_title, subject))
                .setSingleChoiceItems(items, checked, (dialog, which) -> {
                    if (!requireEditMode()) return;
                    pref.setSubjectEdition(subject, which == 0 ? "" : items[which]);
                    bindEditionButton(btnEdition, subject);
                    updateStatus();
                    dialog.dismiss();
                })
                .setNegativeButton(R.string.action_cancel, null)
                .show();
    }

    /** 出题范围可编辑状态：未进入设置模式时整块置灰。 */
    private void setScopeEnabled(boolean enabled) {
        if (cbIncludeReviewPending != null) {
            cbIncludeReviewPending.setChecked(pref.isIncludeReviewPending());
            cbIncludeReviewPending.setAlpha(enabled ? 1f : 0.4f);
        }
        if (layoutSubjectScope == null) return;
        List<String> all = bank.gradeSubjects(pref.getGrade());
        for (int i = 0; i < layoutSubjectScope.getChildCount(); i++) {
            View row = layoutSubjectScope.getChildAt(i);
            if (!(row instanceof LinearLayout)) continue;
            LinearLayout ll = (LinearLayout) row;
            String subject = i < all.size() ? all.get(i) : null;
            for (int j = 0; j < ll.getChildCount(); j++) {
                View child = ll.getChildAt(j);
                // 保持可点击/可聚焦：未进入设置模式时点击应弹出 PIN，而不是完全禁用
                child.setEnabled(true);
                if (!enabled) {
                    child.setAlpha(0.4f);
                } else if (j == 0 && subject != null) {
                    // 学科开关：选中亮、未选中暗
                    child.setAlpha(pref.isSubjectSelected(subject) ? 1f : 0.45f);
                } else {
                    child.setAlpha(1f);
                }
            }
        }
    }

    /** 出题范围摘要：语文（任意版本）、英语（人教版PEP） */
    private String describeScope(List<String> selected) {
        if (selected == null || selected.isEmpty()) return getString(R.string.scope_unselected);
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < selected.size(); i++) {
            if (i > 0) sb.append(getString(R.string.join_separator_list));
            String subject = selected.get(i);
            sb.append(subject);
            String edition = pref.getEditionForSubject(subject);
            sb.append(getString(R.string.edition_paren, edition.isEmpty()
                    ? getString(R.string.any_edition) : edition));
        }
        return sb.toString();
    }

    private String gradeLabel(int grade) {
        if (grade <= 6) return getString(R.string.grade_primary, grade);
        switch (grade) {
            case 7: return getString(R.string.grade_j1);
            case 8: return getString(R.string.grade_j2);
            case 9: return getString(R.string.grade_j3);
            default: return getString(R.string.grade_number, grade);
        }
    }

    /** 手动拼接（String.join 需 API 26，Android 6.0/API 23 不可用）。 */
    private static String join(List<String> list, String sep) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < list.size(); i++) {
            if (i > 0) sb.append(sep);
            sb.append(list.get(i));
        }
        return sb.toString();
    }

    private void queueAdjustToast(String msg) {
        pendingAdjustToast = msg;
        handler.removeCallbacks(adjustToastRunnable);
        handler.postDelayed(adjustToastRunnable, 400L);
    }

    private void toast(String msg) {
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show();
    }
}
