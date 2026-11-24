package com.kidslock.app;

import android.Manifest;
import android.app.AlertDialog;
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
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.Button;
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
    private static final String[] QUIZ_ORIENTATION_LABELS = {"自动（跟随系统）", "横屏", "竖屏"};
    private TextView tvSubjectCoverageHint;
    private final Map<String, int[]> onlineAvailability = new HashMap<>();
    private String availabilityKey = "";
    private boolean availabilityChecked = false;
    private TextView tvVersion;
    private TextView tvOnline;
    private LinearLayout layoutSubjectScope;
    private Button btnModeToggle, btnGradeDown, btnGradeUp;
    private Button btnEnableChild, btnPracticeQuiz;
    private Button btnAdvanceDelay, btnAdvanceManual, btnDelayMinus, btnDelayPlus;
    private TextView tvDelaySeconds;
    private Button btnConfigOnline, btnToggleOnline;
    private Button btnUninstallBlock;
    private TextView tvUninstallStatus;
    private Button btnAccessibilitySettings, btnOverlaySettings;
    private TextView tvAccessibilityStatus, tvOverlayStatus;
    private TextView tvBootStatus, tvHeartbeatStatus, tvBatteryStatus, tvNotifyStatus, tvSafetyWarning;
    private TextView tvLockStatus, tvBootHint;
    private Button btnBatteryOptimization, btnNotificationPermission, btnAppDetails, btnAutoStartToggle, btnBootTest, btnSetHome;
    private TextView tvHomeStatus;
    private TextView tvDailyLimitStatus, tvDailyHours, tvDailyMinutes, tvDailyStats, tvDailyWatch;
    private Button btnDailyLimitToggle, btnDailyHourMinus, btnDailyHourPlus, btnDailyMinMinus, btnDailyMinPlus;
    private TextView tvRewardDuration, tvRewardHours, tvRewardMinutes, tvChallengeQuestions, tvChallengeWrong;
    private Button btnChallengeToggle, btnChallengeQMinus, btnChallengeQPlus;
    private Button btnChallengeWrongMinus, btnChallengeWrongPlus;
    private Button btnRewardHourMinus, btnRewardHourPlus, btnRewardMinMinus, btnRewardMinPlus;
    private Button btnResetReward;
    private Button btnReleaseOwner;
    private TextView tvWebStatus;
    private Button btnWebToggle, btnWebPort;
    private Button btnEditMode;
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
    private boolean openingAppPicker;
    private static final int REQ_APP_PICKER = 0x51;
    private static final int REQ_DESKTOP_PICKER = 0x52;

    private final Runnable updateRunnable = new Runnable() {
        @Override
        public void run() {
            updateStatus();
            handler.postDelayed(this, 1000);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        pref = new PrefManager(this);
        DeviceHeartbeat.start(this);
        bank = QuestionBank.loadFromAssets(this);

        // 恢复防卸载策略（只有设备所有者 + 设置开启时才生效）
        if (pref.isUninstallBlocked() && isDeviceOwner()) {
            applyUninstallBlock(true);
        }

        // 锁屏状态下禁止进入设置（防绕过）
        if (pref.isLocked()) {
            Intent lockIntent = new Intent(this, LockScreenActivity.class);
            lockIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
            startActivity(lockIntent);
            finish();
            return;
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
    protected void onResume() {
        super.onResume();
        if (openingAppPicker && editMode) {
            openingAppPicker = false;
            resetEditTimeout();
        }
        pref.setSettingsVisible(true);
        refreshSubjectScopeIfChanged();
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
        tvInterval = findViewById(R.id.tvInterval);
        tvUnlockCount = findViewById(R.id.tvUnlockCount);
        btnQuizOrientation = findViewById(R.id.btnQuizOrientation);
        updateQuizOrientationButton();
        btnModeToggle = findViewById(R.id.btnModeToggle);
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
        btnEditMode = findViewById(R.id.btnEditMode);
        tvEditModeStatus = findViewById(R.id.tvEditModeStatus);
        tvDefaultPinWarning = findViewById(R.id.tvDefaultPinWarning);
        btnUninstallBlock = findViewById(R.id.btnUninstallBlock);
        tvUninstallStatus = findViewById(R.id.tvUninstallStatus);
        btnReleaseOwner = findViewById(R.id.btnReleaseOwner);
        btnAccessibilitySettings = findViewById(R.id.btnAccessibilitySettings);
        btnOverlaySettings = findViewById(R.id.btnOverlaySettings);
        tvAccessibilityStatus = findViewById(R.id.tvAccessibilityStatus);
        tvOverlayStatus = findViewById(R.id.tvOverlayStatus);

        // 自启动与后台（诊断）
        tvBootStatus = findViewById(R.id.tvBootStatus);
        tvHeartbeatStatus = findViewById(R.id.tvHeartbeatStatus);
        tvBatteryStatus = findViewById(R.id.tvBatteryStatus);
        tvNotifyStatus = findViewById(R.id.tvNotifyStatus);
        tvSafetyWarning = findViewById(R.id.tvSafetyWarning);
        tvLockStatus = findViewById(R.id.tvLockStatus);
        tvBootHint = findViewById(R.id.tvBootHint);
        btnBatteryOptimization = findViewById(R.id.btnBatteryOptimization);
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

        // 设置模式：孩子/家长模式都可以验证 PIN 后进入，计时不中断
        btnEditMode.setOnClickListener(v -> {
            if (editMode) {
                exitEditMode();
                toast(getString(R.string.settings_exit_edit));
                return;
            }
            verifyParentPin(getString(R.string.settings_enter_edit_pin), this::enterEditMode);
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
                toast(getString(R.string.settings_toast_4));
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
            verifyParentPin("修改家长PIN：请先验证原PIN", this::showPinDialog);
        });

        // 防卸载（需设备所有者；仅在设置模式可操作）
        btnUninstallBlock.setOnClickListener(v -> {
            if (!requireEditMode()) return;
            if (!isDeviceOwner()) {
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
            if (!isDeviceOwner()) {
                toast(getString(R.string.settings_toast_10));
                return;
            }
            new AlertDialog.Builder(this)
                    .setTitle("解除设备所有者？")
                    .setMessage("解除后：\n"
                            + "• 防卸载失效，电视上可正常卸载\n"
                            + "• 桌面模式可重新启用\n"
                            + "• 再次设置设备所有者需要电脑 adb，且可能要求电视无账号或恢复出厂\n\n"
                            + "确定解除？")
                    .setPositiveButton("解除", (d, w) -> releaseDeviceOwner())
                    .setNegativeButton("取消", null)
                    .show();
        });

        // 防绕过权限：锁屏守护（无障碍）与悬浮窗
        btnAccessibilitySettings.setOnClickListener(v -> {
            if (!requireEditMode()) return;
            if (isAccessibilityEnabled()) {
                confirmDisable("关闭锁屏守护", "关闭后将无法阻止孩子切换到其他应用，确定进入关闭页面吗？",
                        () -> openAccessibilitySettings(true));
            } else {
                openAccessibilitySettings(false);
            }
        });
        btnOverlaySettings.setOnClickListener(v -> {
            if (!requireEditMode()) return;
            if (isOverlayGranted()) {
                confirmDisable("关闭悬浮窗权限", "关闭后锁屏覆盖和家长留言可能无法正常显示，确定进入关闭页面吗？",
                        () -> openOverlaySettings(true));
            } else {
                openOverlaySettings(false);
            }
        });

        // 自启动与后台：电池优化白名单 / 通知权限 / 应用信息 / 开机自动锁屏开关
        btnBatteryOptimization.setOnClickListener(v -> {
            if (!requireEditMode()) return;
            if (isIgnoringBatteryOptimizations()) {
                confirmDisable("取消电池优化白名单", "取消后系统可能清理后台，导致锁屏计时不稳定，确定进入关闭页面吗？",
                        () -> openBatteryOptimizationSettings(true));
            } else {
                openBatteryOptimizationSettings(false);
            }
        });
        btnNotificationPermission.setOnClickListener(v -> onNotificationPermissionClicked());
        btnAppDetails.setOnClickListener(v -> {
            if (!requireEditMode()) return;
            openAppDetails();
        });
        btnAutoStartToggle.setOnClickListener(v -> {
            if (!requireEditMode()) return;
            pref.setAutoStart(!pref.isAutoStart());
            toast(getString(R.string.settings_autostart, getString(pref.isAutoStart() ? R.string.settings_on : R.string.settings_off)));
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
                int port = pref.getWebPort();
                if (!isPortAvailable(port)) {
                    toast(getString(R.string.settings_port_busy, port));
                    return;
                }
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

        // 开启孩子模式（立即锁屏）
        btnEnableChild.setOnClickListener(v -> {
            pref.setMode(PrefManager.MODE_CHILD);
            pref.setLocked(true);
            pref.setHomeAliasEnabled(this, true);
            pref.stopTimer();
            startLockService();
            Intent lockIntent = new Intent(this, LockScreenActivity.class);
            lockIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
            startActivity(lockIntent);
        });

    }

    /** 设置模式校验：验证过 PIN 且在 1 分钟有效期内（孩子/家长模式都可以）。 */
    private void openAppBlockPicker() {
        openingAppPicker = true;
        handler.removeCallbacks(editTimeoutRunnable);
        Intent intent = new Intent(this, AppPickerActivity.class);
        intent.putExtra(AppPickerActivity.EXTRA_FROM_SETTINGS, true);
        try {
            startActivityForResult(intent, REQ_APP_PICKER);
        } catch (Exception e) {
            openingAppPicker = false;
            resetEditTimeout();
            toast(getString(R.string.settings_toast_15));
        }
    }

    private void openDesktopAppPicker() {
        openingAppPicker = true;
        handler.removeCallbacks(editTimeoutRunnable);
        Intent intent = new Intent(this, AppPickerActivity.class);
        intent.putExtra(AppPickerActivity.EXTRA_FROM_SETTINGS, true);
        intent.putExtra(AppPickerActivity.EXTRA_MODE, AppPickerActivity.MODE_DESKTOP);
        try {
            startActivityForResult(intent, REQ_DESKTOP_PICKER);
        } catch (Exception e) {
            openingAppPicker = false;
            resetEditTimeout();
            toast(getString(R.string.settings_toast_16));
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_APP_PICKER || requestCode == REQ_DESKTOP_PICKER) {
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
        verifyParentPin("进入设置模式：请验证 PIN", this::enterEditMode);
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
        if (btnEditMode != null) {
            btnEditMode.setVisibility(View.GONE);
            btnEditMode.setEnabled(true);
            btnEditMode.setAlpha(1f);
        }
        if (editMode) {
            long remaining = Math.max(0, (editModeDeadline - System.currentTimeMillis() + 999) / 1000);
            if (btnEditMode != null) btnEditMode.setText("退出设置模式");
            tvEditModeStatus.setText("设置模式：剩余 " + remaining + " 秒（修改立即生效，锁屏计时继续）");
            tvEditModeStatus.setTextColor(getResources().getColor(R.color.correct_green));
        } else {
            if (btnEditMode != null) btnEditMode.setText("进入设置模式（需PIN）");
            tvEditModeStatus.setText(child
                    ? "孩子模式：配置只读 · 点击任意灰色按钮验证 PIN 后可修改（计时继续）"
                    : "家长模式：配置只读 · 点击任意灰色按钮验证 PIN 后可修改");
            tvEditModeStatus.setTextColor(getResources().getColor(R.color.text_secondary));
        }
    }

    // ==================== 防卸载（设备所有者） ====================

    /** 是否为 Device Owner（只有 Device Owner 才能调用 setUninstallBlocked）。 */
    private boolean isDeviceOwner() {
        try {
            DevicePolicyManager dpm = (DevicePolicyManager) getSystemService(Context.DEVICE_POLICY_SERVICE);
            return dpm != null && dpm.isDeviceOwnerApp(getPackageName());
        } catch (Exception e) {
            return false;
        }
    }

    /** 解除设备所有者：恢复普通安装（防卸载失效，桌面模式可重新启用）。 */
    private void releaseDeviceOwner() {
        try {
            DevicePolicyManager dpm = (DevicePolicyManager) getSystemService(Context.DEVICE_POLICY_SERVICE);
            if (dpm == null || !dpm.isDeviceOwnerApp(getPackageName())) {
                toast(getString(R.string.settings_toast_20));
                return;
            }
            dpm.clearDeviceOwnerApp(getPackageName());
            try {
                dpm.removeActiveAdmin(new ComponentName(this, KidsDeviceAdminReceiver.class));
            } catch (Exception ignore) {
            }
            pref.setUninstallBlocked(false);
            toast(getString(R.string.settings_toast_21));
        } catch (Exception e) {
            toast("解除失败：" + e.getMessage());
        }
        updateStatus();
    }

    /** 调用 DPM 设置/取消卸载拦截；非设备所有者返回 false。 */
    private boolean applyUninstallBlock(boolean blocked) {
        try {
            DevicePolicyManager dpm = (DevicePolicyManager) getSystemService(Context.DEVICE_POLICY_SERVICE);
            if (dpm == null || !dpm.isDeviceOwnerApp(getPackageName())) return false;
            ComponentName admin = new ComponentName(this, KidsDeviceAdminReceiver.class);
            dpm.setUninstallBlocked(admin, getPackageName(), blocked);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    /** 防卸载 UI：设置模式可操作；未授权设备所有者时点击给出操作指引。 */
    private void updateUninstallBlockUi(boolean editable) {
        boolean owner = isDeviceOwner();
        boolean on = pref.isUninstallBlocked() && owner;
        btnUninstallBlock.setText("禁止卸载：" + (on ? "开" : "关"));
        btnUninstallBlock.setEnabled(true);
        btnUninstallBlock.setAlpha(editable ? 1f : 0.4f);
        if (owner) {
            tvUninstallStatus.setText("设备所有者：已设置 · 电视上无法卸载（adb 卸载需先移除设备所有者）");
            tvUninstallStatus.setTextColor(getResources().getColor(R.color.correct_green));
        } else {
            tvUninstallStatus.setText("设备所有者：未设置 · 需电脑执行一次 adb 命令后才能启用");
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
        new AlertDialog.Builder(this)
                .setTitle("启用防卸载需要「设备所有者」")
                .setMessage("普通安装的应用无法阻止系统卸载。请在电脑上执行一次"
                        + "（电视需未登录任何账号，已登录需恢复出厂设置后再执行）：\n\n"
                        + "adb shell dpm set-device-owner com.kidslock.app/.KidsDeviceAdminReceiver\n\n"
                        + "设置成功后回到本页即可开启「禁止卸载」。\n\n"
                        + "以后要卸载，先执行：\n"
                        + "adb shell dpm remove-active-admin com.kidslock.app/.KidsDeviceAdminReceiver\n"
                        + "再执行 adb uninstall com.kidslock.app")
                .setPositiveButton("知道了", null)
                .show();
    }

    // ==================== 防绕过权限（锁屏守护 / 悬浮窗） ====================

    /** 无障碍「锁屏守护」是否已开启。 */
    private boolean isAccessibilityEnabled() {
        return AccessibilityUtils.isEnabled(this);
    }

    private boolean isOverlayGranted() {
        return Build.VERSION.SDK_INT < Build.VERSION_CODES.M || Settings.canDrawOverlays(this);
    }

    /** 防绕过权限的状态与开启按钮。 */
    private void updatePermissionUi(boolean editable) {
        boolean acc = isAccessibilityEnabled();
        boolean overlay = isOverlayGranted();

        tvAccessibilityStatus.setText("锁屏守护（无障碍）：" + (acc ? "已开启" : "未开启"));
        tvAccessibilityStatus.setTextColor(getResources().getColor(
                acc ? R.color.correct_green : R.color.warning_orange));
        btnAccessibilitySettings.setText(acc ? "锁屏守护：已开启" : "锁屏守护：未开启");
        btnAccessibilitySettings.setEnabled(true);
        btnAccessibilitySettings.setAlpha(editable ? 1f : 0.4f);

        tvOverlayStatus.setText("悬浮窗权限：" + (overlay ? "已开启" : "未开启"));
        tvOverlayStatus.setTextColor(getResources().getColor(
                overlay ? R.color.correct_green : R.color.warning_orange));
        btnOverlaySettings.setText(overlay ? "悬浮窗权限：已开启" : "悬浮窗权限：未开启");
        btnOverlaySettings.setEnabled(true);
        btnOverlaySettings.setAlpha(editable ? 1f : 0.4f);
    }

    /** 电视设置没有无障碍入口时，用 adb 开启。 */
    private void showAccessibilityAdbHelp(boolean disable) {
        String message = disable
                ? "电视设置里没有找到无障碍入口，可在电脑上关闭本应用的无障碍服务：\n\n"
                + "adb shell settings put secure enabled_accessibility_services \"\"\n\n"
                + "adb shell settings put secure accessibility_enabled 0\n\n"
                + "注意：这会同时关闭所有无障碍服务，优先建议在系统设置中关闭本应用。"
                : "电视设置里没有找到无障碍入口，请在电脑上执行：\n\n"
                + "adb shell settings put secure enabled_accessibility_services com.kidslock.app/.GuardAccessibilityService\n\n"
                + "adb shell settings put secure accessibility_enabled 1\n\n"
                + "执行后回到本页，状态会显示「已开启」。";
        new AlertDialog.Builder(this)
                .setTitle(disable ? "关闭锁屏守护（无障碍）" : "开启锁屏守护（无障碍）")
                .setMessage(message)
                .setPositiveButton("知道了", null)
                .show();
    }

    /** 电视设置没有悬浮窗入口时，用 adb 开启。 */
    private void showOverlayAdbHelp(boolean disable) {
        String message = disable
                ? "电视设置里没有找到悬浮窗权限入口，可在电脑上关闭：\n\n"
                + "adb shell appops set com.kidslock.app SYSTEM_ALERT_WINDOW deny\n\n"
                + "执行后回到本页查看状态。"
                : "电视设置里没有找到悬浮窗权限入口，请在电脑上执行：\n\n"
                + "adb shell appops set com.kidslock.app SYSTEM_ALERT_WINDOW allow\n\n"
                + "执行后回到本页，状态会显示「已开启」。";
        new AlertDialog.Builder(this)
                .setTitle(disable ? "关闭悬浮窗权限" : "开启悬浮窗权限")
                .setMessage(message)
                .setPositiveButton("知道了", null)
                .show();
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
            bootText.append("开机广播：已收到 ").append(bootCount).append(" 次 · 最近 ")
                    .append(formatTime(bootAt));
            tvBootStatus.setTextColor(getResources().getColor(R.color.text_primary));
        } else {
            bootText.append("开机广播：尚未收到");
            tvBootStatus.setTextColor(getResources().getColor(R.color.warning_orange));
        }
        if (lockedBootCount > 0) {
            bootText.append(" · 直接启动 ").append(lockedBootCount).append(" 次");
        }
        if (testPending > 0) {
            bootText.append("\n开机自启测试：等待重启验证（").append(formatTime(testPending)).append(" 标记）");
        } else if (testOk > 0) {
            bootText.append("\n开机自启测试：通过（").append(formatTime(testOk)).append("）");
        }
        tvBootStatus.setText(bootText.toString());

        // 上次锁屏：真实结果（成功显示的呈现方式 / 失败）
        long lockAt = pref.getLastLockAt();
        if (lockAt > 0) {
            boolean shown = pref.isLastLockShown();
            String label = shown
                    ? lockSurfaceLabel(pref.getLastLockSurface())
                    : "未显示（缺悬浮窗 / 无障碍，或系统拦截了后台启动）";
            tvLockStatus.setText("上次锁屏：" + formatTime(lockAt) + " · " + label);
        } else {
            tvLockStatus.setText("上次锁屏：无");
        }
        tvLockStatus.setTextColor(getResources().getColor(
                lockAt > 0 && !pref.isLastLockShown() ? R.color.warning_orange : R.color.text_secondary));

        // 一直收不到开机广播时给出排查步骤
        tvBootHint.setVisibility(bootCount == 0 ? View.VISIBLE : View.GONE);

        // 服务心跳：只有孩子模式且锁屏/计时中才需要常驻
        long heartbeat = pref.getLastHeartbeat();
        boolean need = pref.isChildMode() && (pref.isLocked() || pref.isTimerActive());
        boolean alive = heartbeat > 0 && System.currentTimeMillis() - heartbeat < 3 * 60 * 1000L;
        if (!need) {
            tvHeartbeatStatus.setText("后台服务：当前无需常驻（未锁屏、未计时）");
            tvHeartbeatStatus.setTextColor(getResources().getColor(R.color.text_secondary));
        } else if (alive) {
            tvHeartbeatStatus.setText("后台服务：运行中（" + formatTime(heartbeat) + " 有心跳）");
            tvHeartbeatStatus.setTextColor(getResources().getColor(R.color.correct_green));
        } else {
            tvHeartbeatStatus.setText("后台服务：可能已被系统清理"
                    + (heartbeat > 0 ? "（最近心跳 " + formatTime(heartbeat) + "）" : ""));
            tvHeartbeatStatus.setTextColor(getResources().getColor(R.color.wrong_red));
        }

        // 电池优化白名单
        boolean ignoringBattery = isIgnoringBatteryOptimizations();
        tvBatteryStatus.setText(ignoringBattery
                ? "电池优化：已忽略（后台更稳）"
                : "电池优化：未忽略（可能被系统清理）");
        tvBatteryStatus.setTextColor(getResources().getColor(
                ignoringBattery ? R.color.correct_green : R.color.warning_orange));
        btnBatteryOptimization.setText(ignoringBattery ? "电池优化：已忽略" : "加入电池优化白名单");
        // 保持可点击：非设置模式点击时由 requireEditMode() 弹出 PIN。
        btnBatteryOptimization.setEnabled(true);
        btnBatteryOptimization.setAlpha(editable ? 1f : 0.4f);

        // 允许通知：Android 5~12 也有系统通知开关，统一展示
        boolean notify = areNotificationsAllowed();
        tvNotifyStatus.setVisibility(View.VISIBLE);
        btnNotificationPermission.setVisibility(View.VISIBLE);
        tvNotifyStatus.setText(notify
                ? "允许通知：已开启"
                : "允许通知：未开启（前台服务通知不可见）");
        tvNotifyStatus.setTextColor(getResources().getColor(
                notify ? R.color.correct_green : R.color.warning_orange));
        btnNotificationPermission.setText(notify ? "允许通知：已开启" : "允许通知");
        btnNotificationPermission.setEnabled(true);
        btnNotificationPermission.setAlpha(editable ? 1f : 0.4f);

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
        btnAutoStartToggle.setText("开机自动锁屏：" + (autoStart ? "开" : "关"));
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
                    ? "桌面模式：开（默认桌面：本应用）"
                    : "桌面模式：开（未设为默认，请先设置）");
        } else {
            btnSetHome.setText("桌面模式：关（设为默认电视桌面）");
        }
        if (tvHomeStatus != null) {
            String text = "HOME 候选：" + (homeCandidate ? "本应用" : "仅系统桌面");
            if (homeMode && !homeCandidate) {
                text += "（本机不支持第三方桌面）";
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
        if ("overlay".equals(surface)) return "悬浮窗覆盖";
        if ("activity".equals(surface)) return "直接拉起答题页";
        if ("notification".equals(surface)) return "仅通知（需手动点开，建议开启悬浮窗）";
        return "已显示";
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
                .setTitle("桌面模式：设为默认电视桌面")
                .setMessage("桌面模式开启后（按钮显示「桌面模式：开」），可以在电脑上执行：\n\n"
                        + "adb shell cmd package set-home-activity com.kidslock.app/.KidsHomeAlias\n\n"
                        + "关闭桌面模式后，本应用会重新出现在电视的应用列表里。\n\n"
                        + "恢复原桌面：电视「设置 → 应用 → 默认应用 → 桌面」里改回，或\n"
                        + "adb shell cmd package set-home-activity <原桌面包名>/.<桌面Activity>\n\n"
                        + "说明：桌面模式不是必须的；只有收不到开机广播、又不想开悬浮窗时才需要。")
                .setPositiveButton("知道了", null)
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
        if (tryStart(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))) return;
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
                .setPositiveButton("去关闭", (dialog, which) -> action.run())
                .setNegativeButton("取消", null)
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
        if (tryStart(direct)) return;
        if (tryStart(new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))) return;
        showBatteryAdbHelp(false);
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
        String command = disable
                ? "adb shell dumpsys deviceidle whitelist -com.kidslock.app"
                : "adb shell dumpsys deviceidle whitelist +com.kidslock.app";
        new AlertDialog.Builder(this)
                .setTitle(disable ? "取消电池优化白名单" : "加入电池优化白名单")
                .setMessage("电视系统里没有找到电池优化设置入口，可以在电脑上执行：\n\n"
                        + command + "\n\n"
                        + "执行后回到本页查看状态。\n\n"
                        + "查看：adb shell dumpsys deviceidle whitelist | findstr kidslock")
                .setPositiveButton("知道了", null)
                .show();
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
            confirmDisable("关闭允许通知",
                    "关闭后前台服务通知和通知兜底可能不可见，确定进入系统通知设置吗？",
                    this::openNotificationSettings);
            return;
        }
        requestNotificationPermission();
    }

    private void requestNotificationPermission() {
        if (areNotificationsAllowed()) {
            toast(getString(R.string.settings_toast_25));
            return;
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
                && !hasNotificationPermission()) {
            try {
                requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 100);
            } catch (Exception e) {
                showNotificationAdbHelp();
            }
            return;
        }
        // 已授权但系统通知/渠道被关闭时，进入系统通知设置
        openNotificationSettings();
    }

    private void openNotificationSettings() {
        if (tryStart(notificationSettingsIntent())) return;
        if (tryStart(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.parse("package:" + getPackageName())))) {
            toast(getString(R.string.settings_toast_26));
            return;
        }
        showNotificationAdbHelp();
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

    private void showNotificationAdbHelp() {
        new AlertDialog.Builder(this)
                .setTitle("开启允许通知")
                .setMessage("电视系统里没有找到允许通知/通知设置入口，可以在电脑上执行：\n\n"
                        + "Android 13+ 直接授权：\n"
                        + "adb shell pm grant com.kidslock.app android.permission.POST_NOTIFICATIONS\n\n"
                        + "仍然不行时用 appops 放行：\n"
                        + "adb shell cmd appops set com.kidslock.app POST_NOTIFICATION allow\n\n"
                        + "打开系统通知设置页（部分电视支持）：\n"
                        + "adb shell am start -a android.settings.APP_NOTIFICATION_SETTINGS --es app_package com.kidslock.app")
                .setPositiveButton("知道了", null)
                .show();
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == 100) {
            boolean granted = grantResults.length > 0
                    && grantResults[0] == PackageManager.PERMISSION_GRANTED;
            if (granted) {
                toast(getString(R.string.settings_toast_27));
            } else if (!shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS)) {
                // 系统没有权限弹窗，或用户选了「不再询问」：给出 adb 授权方式
                showNotificationAdbHelp();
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
                .setTitle("应用信息 / 自启动管理")
                .setMessage("电视系统里没有找到「应用信息 / 自启动管理」入口，可以在电脑上执行：\n\n"
                        + "# 打开应用详情页（部分系统支持）\n"
                        + "adb shell am start -a android.settings.APPLICATION_DETAILS_SETTINGS -d package:com.kidslock.app\n\n"
                        + "# 确认应用是否处于 stopped（stopped 状态收不到开机广播）\n"
                        + "adb shell dumpsys package com.kidslock.app | findstr /i stopped\n\n"
                        + "# 观察开机广播是否到达应用（应看到 received: ...）\n"
                        + "adb logcat -s BootReceiver:*\n\n"
                        + "自启动开关通常在电视的「安全中心 / 电视管家 / 应用管理」里，需要手动找到并允许本应用自启动。")
                .setPositiveButton("知道了", null)
                .show();
    }

    private String formatTime(long millis) {
        if (millis <= 0) return "无";
        try {
            return new SimpleDateFormat("MM-dd HH:mm", Locale.CHINA).format(new Date(millis));
        } catch (Exception e) {
            return "未知";
        }
    }

    /**
     * 弹出 PIN 校验框（遥控器数字键盘，与锁屏页一致），校验通过后执行 onSuccess。
     * 复用 PrefManager 的失败计数与锁定逻辑，防止暴力猜测。
     */
    private void verifyParentPin(String title, Runnable onSuccess) {
        if (pref.isPinLocked()) {
            long sec = Math.max(1, pref.getPinLockRemainingMillis() / 1000);
            toast("尝试次数过多，请 " + sec + " 秒后再试");
            return;
        }

        PinKeypadDialog dialog = new PinKeypadDialog(this, title, pin -> {
            if (pref.isPinLocked()) {
                long sec = Math.max(1, pref.getPinLockRemainingMillis() / 1000);
                toast("尝试次数过多，请 " + sec + " 秒后再试");
                return true; // 关闭键盘
            }
            if (pin.equals(pref.getParentPin())) {
                pref.resetPinFailures();
                onSuccess.run();
                return true;
            }
            pref.recordPinFailure();
            toast(getString(R.string.settings_toast_29));
            return false;
        });
        dialog.show();
    }

    /** 进入家长模式：解除锁屏、停止计时与守护服务。 */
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
        builder.setTitle("设置家长PIN码（4位数字）");

        final EditText input = new EditText(this);
        input.setInputType(InputType.TYPE_CLASS_NUMBER);
        input.setRawInputType(android.text.InputType.TYPE_CLASS_NUMBER);
        input.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(4)});
        builder.setView(input);

        builder.setPositiveButton("确定", (dialog, which) -> {
            if (!pref.isParentMode()) {
                toast(getString(R.string.settings_toast_31));
                return;
            }
            String pin = input.getText().toString().trim();
            if (pin.length() == 4) {
                pref.setParentPin(pin);
                updateStatus();
                toast(getString(R.string.settings_toast_32));
            } else {
                toast(getString(R.string.settings_toast_33));
            }
        });
        builder.setNegativeButton("取消", null);
        builder.show();
    }

    private void showServerDialog() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(24), dp(8), dp(24), 0);

        final EditText etUrl = new EditText(this);
        etUrl.setHint("服务器地址，如 http://192.168.1.10:8000");
        etUrl.setText(pref.getServerUrl());
        etUrl.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);

        final EditText etChild = new EditText(this);
        etChild.setHint("孩子ID（自定义，如 ming）");
        etChild.setText(pref.getChildId());
        etChild.setInputType(InputType.TYPE_CLASS_TEXT);

        box.addView(etUrl);
        box.addView(etChild);

        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("配置在线题库（NAS 后台）")
                .setView(box)
                .setPositiveButton("保存并测试", (d, w) -> {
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
                .setNegativeButton("取消", null)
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
            runOnUiThread(() -> toast(r != null && !r.isEmpty() ? "连接成功，已能拉取题目" : "连接失败，请检查地址/后台是否启动"));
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
    }

    /** 端口是否可用（能被本机绑定）。 */
    private boolean isPortAvailable(int port) {
        ServerSocket socket = null;
        try {
            socket = new ServerSocket(port);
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
                .setTitle("Web 远程管理端口（1024–65535）")
                .setView(input)
                .setPositiveButton("保存", (d, w) -> {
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
                    if (port != pref.getWebPort() && !isPortAvailable(port)) {
                        toast("端口 " + port + " 已被占用");
                        return;
                    }
                    pref.setWebPort(port);
                    if (pref.isWebRemoteEnabled()) {
                        startWebService();
                    }
                    updateStatus();
                    toast("端口已设为 " + port);
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private void updateWebUi(boolean editable) {
        if (tvWebStatus == null) return;
        boolean on = pref.isWebRemoteEnabled();
        btnWebToggle.setText("Web 远程管理：" + (on ? "开" : "关"));
        btnWebToggle.setEnabled(true);
        btnWebToggle.setAlpha(editable ? 1f : 0.4f);
        btnWebPort.setText("端口：" + pref.getWebPort());
        btnWebPort.setEnabled(true);
        btnWebPort.setAlpha(editable ? 1f : 0.4f);

        if (on) {
            tvWebStatus.setText("访问地址：" + NetUtils.webUrl(pref.getWebPort())
                    + "\n电脑/手机浏览器打开上面的地址，输入家长 PIN 登录（仅限可信局域网）");
            tvWebStatus.setTextColor(getResources().getColor(R.color.correct_green));
        } else {
            tvWebStatus.setText("Web 远程管理未开启（默认关闭）");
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
            queueAdjustToast("时长设为 0 小时 0 分，等效关闭每日限制");
        } else {
            queueAdjustToast("每日总时长限制：" + (total / 60) + " 小时 " + (total % 60) + " 分");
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

    private void changeChallengeWrong(int delta) {
        if (!requireEditMode()) return;
        int value = Math.max(0, Math.min(50, pref.getChallengeMaxWrong() + delta));
        pref.setChallengeMaxWrong(value);
        updateStatus();
    }

    private void updateChallengeUi(boolean editable) {
        if (tvRewardDuration == null) return;
        int reward = pref.getRewardMinutes();
        tvRewardDuration.setText("奖励时长（挑战成功 / 家长解锁）");
        tvRewardHours.setText((reward / 60) + " 小时");
        tvRewardMinutes.setText(String.format(Locale.CHINA, "%02d 分", reward % 60));
        btnChallengeToggle.setText("答题挑战：" + (pref.isChallengeEnabled() ? "开" : "关"));
        btnChallengeToggle.setEnabled(true);
        btnChallengeToggle.setAlpha(editable ? 1f : 0.4f);
        tvChallengeQuestions.setText("挑战题数：" + pref.getChallengeQuestions() + " 题");
        tvChallengeWrong.setText("允许错题数：" + pref.getChallengeMaxWrong() + " 题");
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

        tvDailyHours.setText(hours + " 小时");
        tvDailyMinutes.setText(String.format(Locale.CHINA, "%02d 分", minutes));
        btnDailyLimitToggle.setText("每日总时长限制：" + (on ? "开" : "关"));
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
                tvDailyLimitStatus.setText("今日已达上限（" + hours + "小时" + minutes + "分），锁屏答题中");
                tvDailyLimitStatus.setTextColor(getResources().getColor(R.color.wrong_red));
            } else {
                tvDailyLimitStatus.setText("今日可观看剩余 " + formatRemainingDuration(pref.getDailyRemainingSeconds())
                        + " / 上限 " + hours + "小时" + minutes + "分");
                tvDailyLimitStatus.setTextColor(getResources().getColor(R.color.correct_green));
            }
        } else {
            tvDailyLimitStatus.setText("未启用（0 小时 0 分 = 关闭）");
            tvDailyLimitStatus.setTextColor(getResources().getColor(R.color.text_secondary));
        }

        if (tvDailyStats != null) {
            int lockRounds = pref.getDailyLockRounds();
            int practiceRounds = pref.getDailyPracticeRounds();
            tvDailyStats.setText("今日答题：共 " + pref.getDailyAnswered() + " 题 · 对 "
                    + pref.getDailyCorrectCount() + " · 错 " + pref.getDailyWrongCount()
                    + "\n今日答题次数：锁屏 " + lockRounds + " 轮 · 主动 " + practiceRounds
                    + " 轮 · 限时用完 " + pref.getDailyLimitRounds()
                    + " 轮 · 答题挑战 " + pref.getDailyChallengeRounds() + " 轮"
                    + "\n今日奖励时长：" + formatDuration(pref.getDailyRewardSeconds())
                    + "\n奖励时长剩余：" + (pref.isRewardActive()
                    ? formatRemainingDuration(pref.getRewardRemainingMillis() / 1000L) : "无"));
        }
        if (tvDailyWatch != null) {
            tvDailyWatch.setText("今日已观看总时长：" + formatDuration(pref.getDailyTotalSeconds()));
        }
    }

    private String formatDuration(long seconds) {
        long total = Math.max(0, seconds);
        long hours = total / 3600;
        long minutes = (total % 3600) / 60;
        return hours > 0 ? (hours + "小时" + minutes + "分钟") : (minutes + "分钟");
    }

    /** 剩余时长向上取整到分钟，避免剩余 59 秒显示成 0 分。 */
    private String formatRemainingDuration(long seconds) {
        long minutes = (Math.max(0, seconds) + 59) / 60;
        long hours = minutes / 60;
        long mins = minutes % 60;
        return hours > 0 ? (hours + "小时" + mins + "分钟") : (mins + "分钟");
    }

    /** 调整出题间隔（1~120 分钟）；孩子模式计时中则按新间隔重新开始计时。 */
    private void changeInterval(int delta) {        if (!requireEditMode()) return;
        int oldValue = pref.getIntervalMinutes();
        int newValue = Math.min(120, Math.max(1, oldValue + delta));
        if (newValue == oldValue) {
            queueAdjustToast("出题间隔已是 " + newValue + " 分钟（范围 1~120）");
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
        queueAdjustToast("出题间隔 " + newValue + " 分钟" + (restarted ? "，计时已重新开始" : ""));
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
                ? "通知使用权：已开启，可读取界面标题"
                : "通知使用权：未开启，标题关键词限制不可用");
        tvNotificationAccessStatus.setTextColor(getResources().getColor(
                access ? R.color.correct_green : R.color.warning_orange));
        if (btnNotificationAccess != null) {
            btnNotificationAccess.setText(access ? "通知使用权：已开启" : "开启通知使用权（读取界面标题）");
            btnNotificationAccess.setEnabled(true);
            btnNotificationAccess.setAlpha(editable ? 1f : 0.4f);
        }

        boolean block = pref.isAppBlockEnabled();
        int count = pref.getBlockedApps().size();
        String appSuffix = block && !accessibilityEnabled
                ? " · 缺少无障碍，当前不生效"
                : " · 已选 " + count + " 个应用";
        tvAppBlockStatus.setText("应用使用限制：" + (block ? "开" : "关") + appSuffix);
        if (btnAppBlockToggle != null) {
            btnAppBlockToggle.setText(block ? "应用使用限制：开" : "应用使用限制：关");
            btnAppBlockToggle.setEnabled(true);
            btnAppBlockToggle.setAlpha(editable ? 1f : 0.4f);
        }
        if (btnAppBlockChoose != null) {
            btnAppBlockChoose.setText("选择受限应用 (" + count + ")");
            btnAppBlockChoose.setEnabled(true);
            btnAppBlockChoose.setAlpha(editable ? 1f : 0.4f);
        }

        boolean titleBlock = pref.isTitleBlockEnabled();
        String keywords = pref.getTitleBlockKeywords();
        String titleSuffix;
        if (titleBlock && (!access || !accessibilityEnabled)) {
            titleSuffix = " · 缺少通知使用权或无障碍，当前不生效";
        } else if (keywords == null || keywords.trim().isEmpty()) {
            titleSuffix = " · 尚未在 Web 设置关键词";
        } else if (pref.getTitleBlockApps().isEmpty()) {
            titleSuffix = " · 尚未在 Web 选择应用";
        } else {
            titleSuffix = " · 已设置关键词";
        }
        if (tvTitleBlockStatus != null) {
            tvTitleBlockStatus.setText("标题关键词限制：" + (titleBlock ? "开" : "关") + titleSuffix);
        }
        if (btnTitleBlockToggle != null) {
            btnTitleBlockToggle.setText(titleBlock ? "标题关键词限制：开" : "标题关键词限制：关");
            btnTitleBlockToggle.setEnabled(true);
            btnTitleBlockToggle.setAlpha(editable ? 1f : 0.4f);
        }
    }
    private String appLabel(String pkg) {
        if (pkg == null || pkg.isEmpty()) return "未知应用";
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
        try {
            Intent intent = new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS);
            if (intent.resolveActivity(getPackageManager()) != null) {
                startActivity(intent);
            } else {
                showNotificationAccessAdbHelp(disable);
            }
        } catch (Exception e) {
            showNotificationAccessAdbHelp(disable);
        }
    }

    private void showNotificationAccessAdbHelp(boolean disable) {
        String message = disable
                ? "电视设置没有入口时，可在电脑上关闭（Android 11+）：\n\n"
                + "adb shell cmd notification disallow_listener "
                + "com.kidslock.app/.NowPlayingService\n\n"
                + "旧系统可在通知使用权设置里关闭本应用。"
                : "电视设置没有入口时，在电脑执行：\n\n"
                + "adb shell settings put secure enabled_notification_listeners "
                + "com.kidslock.app/.NowPlayingService\n\n"
                + "或：\n"
                + "adb shell cmd notification allow_listener "
                + "com.kidslock.app/.NowPlayingService";
        new AlertDialog.Builder(this)
                .setTitle(disable ? "关闭通知使用权" : "开启通知使用权（读取界面标题）")
                .setMessage(message)
                .setPositiveButton("知道了", null)
                .show();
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
        all.setText("全选");
        all.setTextSize(14);
        Button none = new Button(this);
        none.setText("全不选");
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
                .setTitle("选择受限应用")
                .setView(content)
                .setNegativeButton("完成", (d, w) -> updateStatus())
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
            btnAppFilterChoose.setText("选择桌面显示应用 (" + selected.size() + ")");
            btnAppFilterChoose.setEnabled(true);
            btnAppFilterChoose.setAlpha(editable ? 1f : 0.4f);
        }

        int total = appFilterPackages.size();
        int count = selected.size();
        tvAppFilterStatus.setText("应用列表筛选：已选 " + count + "/" + total
                + (pref.isAppFilterConfigured() ? "" : "（默认全部显示）"));
    }

    /** 显示应用版本号（versionName + versionCode）。 */
    private void showVersion() {
        if (tvVersion == null) return;
        try {
            PackageInfo info = getPackageManager().getPackageInfo(getPackageName(), 0);
            String name = info.versionName == null ? "" : info.versionName;
            if (!name.startsWith("v") && !name.startsWith("V")) name = "v" + name;
            tvVersion.setText("版本：" + name);
        } catch (Exception e) {
            tvVersion.setText("版本：未知");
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
        btnQuizOrientation.setText("答题方向：" + QUIZ_ORIENTATION_LABELS[index]);
        if (isTelevision()) btnQuizOrientation.setVisibility(View.GONE);
    }

    private void showQuizOrientationDialog() {
        int checked = orientationIndex(pref.getQuizOrientation());
        new AlertDialog.Builder(this)
                .setTitle("答题界面方向")
                .setSingleChoiceItems(QUIZ_ORIENTATION_LABELS, checked, (dialog, which) -> {
                    String value = QUIZ_ORIENTATION_VALUES[which];
                    pref.setQuizOrientation(value);
                    updateQuizOrientationButton();
                    toast("答题界面方向：" + QUIZ_ORIENTATION_LABELS[which]);
                    updateStatus();
                    dialog.dismiss();
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private boolean isTelevision() {
        int uiMode = getResources().getConfiguration().uiMode
                & Configuration.UI_MODE_TYPE_MASK;
        return getPackageManager().hasSystemFeature("android.software.leanback")
                || uiMode == Configuration.UI_MODE_TYPE_TELEVISION;
    }

    private void updateStatus() {
        updateDefaultPinWarning();
        refreshSubjectScopeIfChanged();
        // 模式
        boolean child = pref.isChildMode();
        tvMode.setText("当前模式：" + (child
                ? "孩子模式（答题解锁）"
                : (editMode ? "家长模式（不弹题）· 设置模式" : "家长模式（不弹题）· 配置只读")));
        btnModeToggle.setText(child ? "切换到家长模式（需PIN）" : "切换到孩子模式");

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
        tvGrade.setText("当前年级：" + gradeLabel(grade));
        List<String> subs = bank.gradeSubjects(grade);
        List<String> selected = pref.getSelectedSubjects(subs);
        tvSubjects.setText("出题学科：" + describeScope(selected));
        if (tvSubjectCoverageHint != null) {
            StringBuilder hint = new StringBuilder();
            int unlock = pref.getUnlockCount();
            if (!selected.isEmpty() && selected.size() > unlock) {
                hint.append("注意：已选 ").append(selected.size()).append(" 科，但每轮 ")
                        .append(unlock).append(" 题，单轮无法覆盖所有学科；在线取题会自动轮换，也可调大解锁题数");
            }
            if (!selected.isEmpty()) {
                int scopeGrade = pref.getGrade();
                Map<String, String> editions = pref.getEditionScope(selected);
                requestAvailabilityIfNeeded(scopeGrade, selected, editions);
                int total = 0;
                StringBuilder local = new StringBuilder("题库数：");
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
                    if (i > 0) local.append(" · ");
                    local.append(subject).append(" ").append(count).append(" 题");
                    if (fallback) {
                        local.append(anyEdition
                                ? "(回退内置题库·同科任意版本)"
                                : "(回退内置题库)");
                    } else if (anyEdition) {
                        local.append(offlineLocal ? "(内置同科任意版本)" : "(同科任意版本)");
                    }
                }
                if (hint.length() > 0) hint.append("\n");
                hint.append(local);
                if (pref.isOnline() && !availabilityChecked) {
                    hint.append("\n在线题量检查中（失败则仅显示内置题量）");
                }
                String last = pref.getLastFetchResult();
                String lastText = "";
                if ("online_ok".equals(last)) lastText = "上次在线取题：成功";
                else if ("online_partial_local".equals(last)) lastText = "上次取题：部分学科回退内置题库";
                else if ("online_empty_local".equals(last)) lastText = "上次在线取题：该范围无题，已回退内置题库";
                else if ("online_error_local".equals(last)) lastText = "上次在线取题：连接失败，已回退内置题库";
                else if ("local_empty".equals(last)) lastText = "上次取题：内置题库该范围无题";
                else if ("local_ok".equals(last)) lastText = "上次取题：使用内置题库";
                if (!lastText.isEmpty()) hint.append("\n").append(lastText);
                if (total == 0 && !"online_ok".equals(pref.getLastFetchResult())) {
                    hint.append("\n题库该范围无题，需家长 PIN 解锁或补充题库");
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
        tvInterval.setText("出题间隔（自由观看）：" + pref.getIntervalMinutes()
                + " 分钟（范围 1~120）");
        tvUnlockCount.setText("解锁题数：" + pref.getUnlockCount() + " 道连续答对");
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
        if (pref.isLocked()) {
            tvStatus.setText("当前状态：已锁屏");
            tvStatus.setTextColor(getResources().getColor(R.color.wrong_red));
            tvRemaining.setText("请答题解锁");
        } else if (pref.isTimerActive()) {
            long remaining = pref.getRemainingMillis();
            if (remaining <= 0) {
                tvStatus.setText("当前状态：时间到");
                tvStatus.setTextColor(getResources().getColor(R.color.wrong_red));
            } else {
                long totalSec = remaining / 1000;
                tvStatus.setText("当前状态：自由观看中");
                tvStatus.setTextColor(getResources().getColor(R.color.correct_green));
                tvRemaining.setText("距下次答题：" + String.format("%02d:%02d", totalSec / 60, totalSec % 60));
            }
        } else {
            tvStatus.setText("当前状态：待命");
            tvStatus.setTextColor(getResources().getColor(R.color.text_secondary));
            tvRemaining.setText("");
        }

        // 在线题库状态
        if (tvOnline != null) {
            if (pref.isOnline() && !pref.getServerUrl().isEmpty()) {
                tvOnline.setText("在线题库：开启 · " + pref.getServerUrl() + " · 孩子ID=" + pref.getChildId());
            } else {
                tvOnline.setText("在线题库：关闭（使用内置题库）");
            }
        }
    }

    /** 答错后跳转方式 UI：进入设置模式后可改；手动跳转时秒数不可调。 */
    private void updateWrongAdvanceUi(boolean editable) {
        boolean delay = pref.isWrongAdvanceDelay();
        btnAdvanceDelay.setText((delay ? "✓ " : "○ ") + "延时");
        btnAdvanceManual.setText((!delay ? "✓ " : "○ ") + "任意键");
        btnAdvanceDelay.setAlpha(editable ? (delay ? 1f : 0.45f) : 0.4f);
        btnAdvanceManual.setAlpha(editable ? (delay ? 0.45f : 1f) : 0.4f);
        btnAdvanceDelay.setEnabled(true);
        btnAdvanceManual.setEnabled(true);
        tvDelaySeconds.setText("延时 " + pref.getWrongDelaySeconds() + " 秒");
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
        String key = grade + "|" + subjects + "|" + editions;
        if (key.equals(availabilityKey)) return;
        availabilityKey = key;
        availabilityChecked = false;
        final String server = pref.getServerUrl();
        final String editionParam = editionParameter(subjects, editions);
        new Thread(() -> {
            Map<String, int[]> av = QuestionBank.fetchAvailability(
                    server, grade, subjects, editionParam);
            runOnUiThread(() -> {
                onlineAvailability.clear();
                if (av != null) onlineAvailability.putAll(av);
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
        b.setText((on ? "✓ " : "○ ") + subject);
        b.setAlpha(on ? 1f : 0.45f);
    }

    private void bindEditionButton(Button b, String subject) {
        String edition = pref.getEditionForSubject(subject);
        if (!edition.isEmpty() && !bank.editionsForSubject(pref.getGrade(), subject).contains(edition)) {
            edition = "";
        }
        b.setText("版本：" + (edition.isEmpty() ? "任意" : edition));
    }

    /** 版本选择弹窗：任意版本 + 该学科题库中出现过的版本。 */
    private void showEditionDialog(String subject, Button btnEdition) {
        List<String> editions = bank.editionsForSubject(pref.getGrade(), subject);
        final String[] items = new String[editions.size() + 1];
        items[0] = "任意版本";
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
                .setTitle("「" + subject + "」出题版本")
                .setSingleChoiceItems(items, checked, (dialog, which) -> {
                    if (!requireEditMode()) return;
                    pref.setSubjectEdition(subject, which == 0 ? "" : items[which]);
                    bindEditionButton(btnEdition, subject);
                    updateStatus();
                    dialog.dismiss();
                })
                .setNegativeButton("取消", null)
                .show();
    }

    /** 出题范围可编辑状态：未进入设置模式时整块置灰。 */
    private void setScopeEnabled(boolean enabled) {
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
        if (selected == null || selected.isEmpty()) return "未选择（请至少勾选一科）";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < selected.size(); i++) {
            if (i > 0) sb.append("、");
            String edition = pref.getEditionForSubject(selected.get(i));
            sb.append(selected.get(i))
                    .append("（").append(edition.isEmpty() ? "任意版本" : edition).append("）");
        }
        return sb.toString();
    }

    private static String gradeLabel(int grade) {
        if (grade <= 6) return "小学" + grade + "年级";
        switch (grade) {
            case 7: return "初一";
            case 8: return "初二";
            case 9: return "初三";
            default: return grade + "年级";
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
