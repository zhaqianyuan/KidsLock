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
import android.widget.Button;
import android.widget.EditText;
import android.widget.GridLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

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
 * 璁剧疆涓荤晫闈紙鏀归€犵増锛夈€? * 瀹堕暱鍙厤缃細杩愯妯″紡銆佸瀛愬勾绾?绉戠洰銆佸嚭棰橀棿闅斻€佽В閿侀鏁般€丳IN銆? * 骞跺彲鍦?瀛╁瓙妯″紡/瀹堕暱妯″紡"涔嬮棿鍒囨崲銆? */
public class MainActivity extends AppCompatActivity {

    private PrefManager pref;
    private QuestionBank bank;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private String lastSubjectScopeSignature;

    private TextView tvStatus, tvRemaining, tvMode, tvGrade, tvSubjects, tvInterval, tvUnlockCount;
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
    private Button btnReleaseOwner;
    private TextView tvWebStatus;
    private Button btnWebToggle, btnWebPort;
    private Button btnEditMode;
    private TextView tvEditModeStatus;

    // 鍑洪闂撮殧姝ヨ繘鎸夐挳
    private Button btnIntervalMinus10, btnIntervalMinus1, btnIntervalPlus1, btnIntervalPlus10;
    // 妗岄潰妯″紡搴旂敤绛涢€?    private LinearLayout layoutAppFilterSection, layoutAppFilter;
    private TextView tvAppFilterStatus;
    private Button btnAppFilterAll, btnAppFilterNone;
    private final List<View> appFilterTiles = new ArrayList<>();
    private final List<String> appFilterPackages = new ArrayList<>();
    private final List<String> appFilterLabels = new ArrayList<>();
    private boolean appFilterBuilt;
    /** 搴旂敤绛涢€夊鏍兼瘡琛屾暟閲忋€?*/
    private static final int FILTER_COLUMNS = 10;
    /** 璁剧疆妯″紡锛氬闀挎ā寮忎笅鍐嶆楠岃瘉 PIN 鎵嶈兘鏀归厤缃紝30 绉掓棤淇敼鑷姩閫€鍑恒€?*/
    private boolean editMode;
    private long editModeDeadline;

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
        bank = QuestionBank.loadFromAssets(this);

        // 鎭㈠闃插嵏杞界瓥鐣ワ紙鍙湁璁惧鎵€鏈夎€?+ 璁剧疆寮€鍚椂鎵嶇敓鏁堬級
        if (pref.isUninstallBlocked() && isDeviceOwner()) {
            applyUninstallBlock(true);
        }

        // 閿佸睆鐘舵€佷笅绂佹杩涘叆璁剧疆锛堥槻缁曡繃锛?        if (pref.isLocked()) {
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
        pref.setSettingsVisible(true);
        refreshSubjectScopeIfChanged();
        // 鍏滃簳锛氳繘绋嬭绯荤粺/ROM 娓呯悊鍚庯紝閲嶆柊鎵撳紑璁剧疆椤典篃鑳芥妸閿佸睆/璁℃椂鏈嶅姟鎷夎捣鏉ワ紱
        // 涓诲姩绛旈寮傚父閫€鍑烘畫鐣欑殑鏆傚仠鐘舵€佷篃鍦ㄨ繖閲屾仮澶嶏紝閬垮厤璁℃椂姘镐箙鍐荤粨銆?        if (pref.isChildMode()) {
            if (pref.isTimerPaused() && !pref.isLocked()) {
                pref.resumeTimer();
            }
            if (pref.isLocked() || pref.isTimerActive()) {
                startLockService();
            }
        }
        // 妗岄潰妯″紡涓嶅湪杩欓噷鑷姩鍏抽棴锛氫箣鍓嶃€屽彂鐜伴粯璁ゆ闈笉鏄湰搴旂敤灏辫嚜鍔ㄥ叧闂€嶇殑閫昏緫
        // 浼氬湪浠庤缃繑鍥炴闈㈡椂鍋跺彂绂佺敤 HOME 鍒悕锛屽鑷寸郴缁熷脊銆岄€夋嫨涓荤晫闈㈠簲鐢ㄣ€嶃€?        // 鐜板湪鍙彁绀虹姸鎬侊紝鐢辩敤鎴锋墜鍔ㄥ紑鍏炽€?        if (pref.isWebRemoteEnabled()) {
            startWebService();
        }
        handler.post(updateRunnable);
    }

    @Override
    protected void onPause() {
        super.onPause();
        pref.setSettingsVisible(false);
        handler.removeCallbacks(updateRunnable);
        // 绂诲紑璁剧疆椤佃嚜鍔ㄩ€€鍑鸿缃ā寮?        if (editMode) {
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
        btnUninstallBlock = findViewById(R.id.btnUninstallBlock);
        tvUninstallStatus = findViewById(R.id.tvUninstallStatus);
        btnReleaseOwner = findViewById(R.id.btnReleaseOwner);
        btnAccessibilitySettings = findViewById(R.id.btnAccessibilitySettings);
        btnOverlaySettings = findViewById(R.id.btnOverlaySettings);
        tvAccessibilityStatus = findViewById(R.id.tvAccessibilityStatus);
        tvOverlayStatus = findViewById(R.id.tvOverlayStatus);

        // 鑷惎鍔ㄤ笌鍚庡彴锛堣瘖鏂級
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
    }

    private void setupListeners() {
        // 妯″紡鍒囨崲锛氬瀛?鈫?瀹堕暱 蹇呴』楠岃瘉 PIN锛涘闀?鈫?瀛╁瓙 涓嶉渶瑕?PIN
        btnModeToggle.setOnClickListener(v -> {
            if (pref.isChildMode()) {
                verifyParentPin("鍒囨崲鍒板闀挎ā寮忥紙闇€楠岃瘉PIN锛?, this::enterParentMode);
            } else {
                // 瀹堕暱妯″紡 鈫?瀛╁瓙妯″紡锛氫笉闇€瑕?PIN锛岀珛鍗冲紑濮嬭嚜鐢辫鐪嬭鏃?                pref.setMode(PrefManager.MODE_CHILD);
                exitEditMode();
                pref.startTimer(pref.getIntervalMinutes());
                startLockService();
                updateStatus();
                toast("宸插垏鎹㈠埌瀛╁瓙妯″紡锛? + pref.getIntervalMinutes() + " 鍒嗛挓鍚庣瓟棰橀攣灞?);
            }
        });

        // 璁剧疆妯″紡锛氬瀛?瀹堕暱妯″紡閮藉彲浠ラ獙璇?PIN 鍚庤繘鍏ワ紝璁℃椂涓嶄腑鏂?        btnEditMode.setOnClickListener(v -> {
            if (editMode) {
                exitEditMode();
                toast("宸查€€鍑鸿缃ā寮?);
                return;
            }
            verifyParentPin("杩涘叆璁剧疆妯″紡锛氳楠岃瘉PIN", this::enterEditMode);
        });

        // 骞寸骇璋冩暣锛?~9锛夛細浠呭闀挎ā寮忓彲鏀?        btnGradeDown.setOnClickListener(v -> {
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

        // 鍑洪闂撮殧锛?~120 鍒嗛挓锛屄? / 卤10 姝ヨ繘璋冭妭
        btnIntervalMinus10.setOnClickListener(v -> changeInterval(-10));
        btnIntervalMinus1.setOnClickListener(v -> changeInterval(-1));
        btnIntervalPlus1.setOnClickListener(v -> changeInterval(1));
        btnIntervalPlus10.setOnClickListener(v -> changeInterval(10));

        // 姣忔棩鑷敱瑙傜湅鎬绘椂闀块檺鍒讹細1 鍒嗛挓 ~ 23 灏忔椂 59 鍒嗭紝0:00 绛夋晥鍏抽棴
        btnDailyLimitToggle.setOnClickListener(v -> {
            if (!requireEditMode()) return;
            if (pref.isDailyLimitEnabled()) {
                pref.setDailyLimitEnabled(false);
                toast("姣忔棩鎬绘椂闀块檺鍒跺凡鍏抽棴");
            } else {
                if (pref.getDailyLimitMinutes() <= 0) {
                    pref.setDailyLimitMinutes(60);
                }
                pref.setDailyLimitEnabled(true);
                toast("姣忔棩鎬绘椂闀块檺鍒跺凡寮€鍚?);
            }
            updateStatus();
        });
        btnDailyHourMinus.setOnClickListener(v -> changeDailyLimitMinutes(-60));
        btnDailyHourPlus.setOnClickListener(v -> changeDailyLimitMinutes(60));
        btnDailyMinMinus.setOnClickListener(v -> changeDailyLimitMinutes(-1));
        btnDailyMinPlus.setOnClickListener(v -> changeDailyLimitMinutes(1));

        // 妗岄潰搴旂敤绛涢€夛細鍏ㄩ€?/ 鍏ㄤ笉閫?        btnAppFilterAll.setOnClickListener(v -> {
            if (!requireEditMode()) return;
            pref.setAppFilter(new HashSet<>(appFilterPackages));
            refreshAppFilterTiles();
            updateStatus();
            toast("宸插叏閫夊簲鐢?);
        });
        btnAppFilterNone.setOnClickListener(v -> {
            if (!requireEditMode()) return;
            pref.setAppFilter(new HashSet<String>());
            refreshAppFilterTiles();
            updateStatus();
            toast("宸插彇娑堝叏閮ㄥ簲鐢紙妗岄潰灏嗕笉鏄剧ず搴旂敤锛?);
        });

        // 瑙ｉ攣棰樻暟
        int[] countButtons = {R.id.btnUnlock3, R.id.btnUnlock5, R.id.btnUnlock10};
        int[] countValues = {3, 5, 10};
        for (int i = 0; i < countButtons.length; i++) {
            final int count = countValues[i];
            findViewById(countButtons[i]).setOnClickListener(v -> {
                if (!requireEditMode()) return;
                pref.setUnlockCount(count);
                updateStatus();
                toast("瑙ｉ攣棰樻暟璁句负 " + count + " 棰?);
            });
        }

        // 绛旈敊鍚庤烦杞柟寮忥細寤舵椂鑷姩 / 浠绘剰鎿嶄綔锛岀鏁扮敤 卤 鎸夐挳璋冩暣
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
            pref.setWrongDelaySeconds(pref.getWrongDelaySeconds() - 1);
            updateStatus();
        });
        btnDelayPlus.setOnClickListener(v -> {
            if (!requireEditMode()) return;
            pref.setWrongDelaySeconds(pref.getWrongDelaySeconds() + 1);
            updateStatus();
        });

        // 鍦ㄧ嚎棰樺簱锛圢AS 鍚庡彴锛夛細浠呭闀挎ā寮忓彲鏀?        btnConfigOnline.setOnClickListener(v -> {
            if (!requireEditMode()) return;
            showServerDialog();
        });
        btnToggleOnline.setOnClickListener(v -> {
            if (!requireEditMode()) return;
            if (pref.isOnline()) {
                pref.setOnline(false);
                toast("宸插叧闂仈缃戞媺棰橈紝鏀圭敤鍐呯疆棰樺簱");
            } else {
                if (pref.getServerUrl().isEmpty() || pref.getChildId().isEmpty()) {
                    toast("璇峰厛閰嶇疆鏈嶅姟鍣ㄥ湴鍧€涓庡瀛怚D");
                    showServerDialog();
                    return;
                }
                pref.setOnline(true);
                toast("宸插紑鍚仈缃戞媺棰?);
            }
            updateStatus();
        });

        // PIN锛堝闀挎ā寮忓嵆鍙慨鏀癸級锛氬厛楠岃瘉鍘?PIN锛屽啀璁剧疆鏂?PIN锛堜笉闇€瑕佽繘鍏ヨ缃ā寮忥級
        findViewById(R.id.btnSetPin).setOnClickListener(v -> {
            if (!pref.isParentMode()) {
                toast("璇峰厛鍒囨崲鍒板闀挎ā寮?);
                return;
            }
            verifyParentPin("淇敼瀹堕暱PIN锛氳鍏堥獙璇佸師PIN", this::showPinDialog);
        });

        // 闃插嵏杞斤紙闇€璁惧鎵€鏈夎€咃紱浠呭湪璁剧疆妯″紡鍙搷浣滐級
        btnUninstallBlock.setOnClickListener(v -> {
            if (!requireEditMode()) return;
            if (!isDeviceOwner()) {
                showDeviceOwnerHelp();
                return;
            }
            boolean next = !pref.isUninstallBlocked();
            if (!applyUninstallBlock(next)) {
                toast("璁剧疆澶辫触锛岃纭璁惧鎵€鏈夎€呯姸鎬?);
                return;
            }
            pref.setUninstallBlocked(next);
            toast(next ? "宸插紑鍚槻鍗歌浇锛氱數瑙嗕笂鏃犳硶鍗歌浇" : "宸插叧闂嵏杞芥嫤鎴紙璁惧鎵€鏈夎€呬粛鍦ㄦ椂浠嶉渶 adb 绉婚櫎锛?);
            updateStatus();
        });

        // 瑙ｉ櫎璁惧鎵€鏈夎€咃細鎭㈠鏅€氬畨瑁咃紙渚夸簬鍚敤妗岄潰妯″紡/鍗歌浇锛?        btnReleaseOwner.setOnClickListener(v -> {
            if (!requireEditMode()) return;
            if (!isDeviceOwner()) {
                toast("褰撳墠涓嶆槸璁惧鎵€鏈夎€?);
                return;
            }
            new AlertDialog.Builder(this)
                    .setTitle("瑙ｉ櫎璁惧鎵€鏈夎€咃紵")
                    .setMessage("瑙ｉ櫎鍚庯細\n"
                            + "鈥?闃插嵏杞藉け鏁堬紝鐢佃涓婂彲姝ｅ父鍗歌浇\n"
                            + "鈥?妗岄潰妯″紡鍙噸鏂板惎鐢╘n"
                            + "鈥?鍐嶆璁剧疆璁惧鎵€鏈夎€呴渶瑕佺數鑴?adb锛屼笖鍙兘瑕佹眰鐢佃鏃犺处鍙锋垨鎭㈠鍑哄巶\n\n"
                            + "纭畾瑙ｉ櫎锛?)
                    .setPositiveButton("瑙ｉ櫎", (d, w) -> releaseDeviceOwner())
                    .setNegativeButton("鍙栨秷", null)
                    .show();
        });

        // 闃茬粫杩囨潈闄愶細閿佸睆瀹堟姢锛堟棤闅滅锛変笌鎮诞绐?        btnAccessibilitySettings.setOnClickListener(v -> {
            if (!requireEditMode()) return;
            if (isAccessibilityEnabled()) {
                toast("閿佸睆瀹堟姢宸插紑鍚?);
                return;
            }
            Intent intent = new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS);
            if (intent.resolveActivity(getPackageManager()) != null) {
                startActivity(intent);
            } else {
                showAccessibilityAdbHelp();
            }
        });
        btnOverlaySettings.setOnClickListener(v -> {
            if (!requireEditMode()) return;
            if (isOverlayGranted()) {
                toast("鎮诞绐楁潈闄愬凡寮€鍚?);
                return;
            }
            Intent intent = new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:" + getPackageName()));
            if (intent.resolveActivity(getPackageManager()) != null) {
                startActivity(intent);
            } else {
                showOverlayAdbHelp();
            }
        });

        // 鑷惎鍔ㄤ笌鍚庡彴锛氱數姹犱紭鍖栫櫧鍚嶅崟 / 閫氱煡鏉冮檺 / 搴旂敤淇℃伅 / 寮€鏈鸿嚜鍔ㄩ攣灞忓紑鍏?        btnBatteryOptimization.setOnClickListener(v -> openBatteryOptimizationSettings());
        btnNotificationPermission.setOnClickListener(v -> requestNotificationPermission());
        btnAppDetails.setOnClickListener(v -> openAppDetails());
        btnAutoStartToggle.setOnClickListener(v -> {
            if (!requireEditMode()) return;
            pref.setAutoStart(!pref.isAutoStart());
            toast("寮€鏈鸿嚜鍔ㄩ攣灞忥細" + (pref.isAutoStart() ? "宸插紑鍚? : "宸插叧闂?));
            updateStatus();
        });

        // 寮€鏈鸿嚜鍚祴璇曪細鏍囪鍚庨噸鍚紝鍥炴潵鍗冲彲纭杩欐寮€鏈哄箍鎾湁娌℃湁鏀跺埌
        btnBootTest.setOnClickListener(v -> {
            if (!requireEditMode()) return;
            pref.setBootTestOkAt(0);
            pref.setBootTestPendingAt(System.currentTimeMillis());
            toast("宸叉爣璁般€傝鐢ㄩ仴鎺у櫒銆岄噸鍚€嶆垨鎷旂數婧愰噸鍚紝寮€鏈哄悗鍥炲埌鏈〉鏌ョ湅缁撴灉");
            updateStatus();
        });

        // Web 杩滅▼绠＄悊锛氶粯璁ゅ叧闂紝寮€鍚墠妫€鏌ョ鍙ｅ崰鐢?        btnWebToggle.setOnClickListener(v -> {
            if (!requireEditMode()) return;
            boolean enable = !pref.isWebRemoteEnabled();
            if (enable) {
                int port = pref.getWebPort();
                if (!isPortAvailable(port)) {
                    toast("绔彛 " + port + " 宸茶鍗犵敤锛岃鍏堜慨鏀圭鍙?);
                    return;
                }
                pref.setWebRemoteEnabled(true);
                startWebService();
                toast("Web 杩滅▼绠＄悊宸插紑鍚?);
            } else {
                pref.setWebRemoteEnabled(false);
                try {
                    stopService(new Intent(this, WebRemoteService.class));
                } catch (Exception ignore) {
                }
                toast("Web 杩滅▼绠＄悊宸插叧闂?);
            }
            updateStatus();
        });
        btnWebPort.setOnClickListener(v -> {
            if (!requireEditMode()) return;
            showWebPortDialog();
        });

        // 鍙€夊厹搴曪細妗岄潰妯″紡锛堟妸鏈簲鐢ㄦ敞鍐屾垚榛樿妗岄潰鍊欓€夛紝寮€鏈虹敱绯荤粺鐩存帴鍚姩锛?        btnSetHome.setOnClickListener(v -> {
            if (!requireEditMode()) return;
            boolean enable = !pref.isHomeModeEnabled();
            if (enable) {
                pref.setHomeModeEnabled(true);
                applyDeviceOwnerHome(true);
                appFilterBuilt = false;
                updateStatus();
                // 绛夌粍浠跺惎鐢ㄧ敓鏁堝悗鏍￠獙鏈満鏄惁鐪熺殑鎶婃湰搴旂敤鍒椾负 HOME 鍊欓€?                handler.postDelayed(this::verifyHomeModeEnabled, 1000);
            } else {
                pref.setHomeModeEnabled(false);
                applyDeviceOwnerHome(false);
                appFilterBuilt = false;
                toast("宸插叧闂闈㈡ā寮忥細璇锋妸榛樿妗岄潰鏀瑰洖鍘熸闈?);
                updateStatus();
            }
        });

        // 涓诲姩绛旈锛氳繘鍏ョ瓟棰樼晫闈紝绛旈鏈熼棿鏆傚仠閿佸睆璁℃椂锛岄€€鍑哄悗缁х画
        btnPracticeQuiz.setOnClickListener(v -> {
            Intent practiceIntent = new Intent(this, LockScreenActivity.class);
            practiceIntent.putExtra(LockScreenActivity.EXTRA_PRACTICE, true);
            startActivity(practiceIntent);
        });

        // 寮€鍚瀛愭ā寮忥紙绔嬪嵆閿佸睆锛?        btnEnableChild.setOnClickListener(v -> {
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

    /** 璁剧疆妯″紡鏍￠獙锛氶獙璇佽繃 PIN 涓斿湪 30 绉掓湁鏁堟湡鍐咃紙瀛╁瓙/瀹堕暱妯″紡閮藉彲浠ワ級銆?*/
    private boolean requireEditMode() {
        if (!editMode) {
            toast("閰嶇疆鍙锛氳鍏堢偣銆岃繘鍏ヨ缃ā寮忋€嶅苟楠岃瘉 PIN");
            return false;
        }
        resetEditTimeout();
        return true;
    }

    // ==================== 璁剧疆妯″紡锛堝闀挎ā寮?+ 鍐嶆楠岃瘉 PIN锛?0 绉掓棤淇敼鑷姩閫€鍑猴級 ====================

    private void enterEditMode() {
        editMode = true;
        resetEditTimeout();
        toast("宸茶繘鍏ヨ缃ā寮忥紙30 绉掓棤淇敼鑷姩閫€鍑猴紝閿佸睆璁℃椂缁х画锛?);
        updateStatus();
    }

    private void exitEditMode() {
        if (!editMode) return;
        editMode = false;
        handler.removeCallbacks(editTimeoutRunnable);
        updateStatus();
    }

    /** 姣忔淇敼閰嶇疆鍚庨噸鏂拌鏃?30 绉掋€?*/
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
            toast("璁剧疆妯″紡宸茶秴鏃堕€€鍑猴紙30 绉掓棤淇敼锛?);
            updateStatus();
        }
    };

    /** 璁剧疆妯″紡鐘舵€佷笌鎸夐挳鏂囨銆?*/
    private void updateEditModeUi(boolean child) {
        btnEditMode.setEnabled(true);
        btnEditMode.setAlpha(1f);
        if (editMode) {
            long remaining = Math.max(0, (editModeDeadline - System.currentTimeMillis() + 999) / 1000);
            btnEditMode.setText("閫€鍑鸿缃ā寮?);
            tvEditModeStatus.setText("璁剧疆妯″紡锛氬墿浣?" + remaining + " 绉掞紙淇敼绔嬪嵆鐢熸晥锛岄攣灞忚鏃剁户缁級");
            tvEditModeStatus.setTextColor(getResources().getColor(R.color.correct_green));
        } else {
            btnEditMode.setText("杩涘叆璁剧疆妯″紡锛堥渶PIN锛?);
            tvEditModeStatus.setText(child
                    ? "瀛╁瓙妯″紡锛氶厤缃彧璇?路 楠岃瘉 PIN 鍚庡彲淇敼锛堣鏃剁户缁級"
                    : "瀹堕暱妯″紡锛氶厤缃彧璇?路 楠岃瘉 PIN 鍚庡彲淇敼");
            tvEditModeStatus.setTextColor(getResources().getColor(R.color.text_secondary));
        }
    }

    // ==================== 闃插嵏杞斤紙璁惧鎵€鏈夎€咃級 ====================

    /** 鏄惁涓?Device Owner锛堝彧鏈?Device Owner 鎵嶈兘璋冪敤 setUninstallBlocked锛夈€?*/
    private boolean isDeviceOwner() {
        try {
            DevicePolicyManager dpm = (DevicePolicyManager) getSystemService(Context.DEVICE_POLICY_SERVICE);
            return dpm != null && dpm.isDeviceOwnerApp(getPackageName());
        } catch (Exception e) {
            return false;
        }
    }

    /** 瑙ｉ櫎璁惧鎵€鏈夎€咃細鎭㈠鏅€氬畨瑁咃紙闃插嵏杞藉け鏁堬紝妗岄潰妯″紡鍙噸鏂板惎鐢級銆?*/
    private void releaseDeviceOwner() {
        try {
            DevicePolicyManager dpm = (DevicePolicyManager) getSystemService(Context.DEVICE_POLICY_SERVICE);
            if (dpm == null || !dpm.isDeviceOwnerApp(getPackageName())) {
                toast("褰撳墠涓嶆槸璁惧鎵€鏈夎€?);
                return;
            }
            dpm.clearDeviceOwnerApp(getPackageName());
            try {
                dpm.removeActiveAdmin(new ComponentName(this, KidsDeviceAdminReceiver.class));
            } catch (Exception ignore) {
            }
            pref.setUninstallBlocked(false);
            toast("宸茶В闄よ澶囨墍鏈夎€咃紝鍙噸鏂板惎鐢ㄦ闈㈡ā寮忔垨鐢ㄦ櫘閫氭柟寮忓嵏杞?);
        } catch (Exception e) {
            toast("瑙ｉ櫎澶辫触锛? + e.getMessage());
        }
        updateStatus();
    }

    /** 璋冪敤 DPM 璁剧疆/鍙栨秷鍗歌浇鎷︽埅锛涢潪璁惧鎵€鏈夎€呰繑鍥?false銆?*/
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

    /** 闃插嵏杞?UI锛氳缃ā寮忓彲鎿嶄綔锛涙湭鎺堟潈璁惧鎵€鏈夎€呮椂鐐瑰嚮缁欏嚭鎿嶄綔鎸囧紩銆?*/
    private void updateUninstallBlockUi(boolean editable) {
        boolean owner = isDeviceOwner();
        boolean on = pref.isUninstallBlocked() && owner;
        btnUninstallBlock.setText("绂佹鍗歌浇锛? + (on ? "寮€" : "鍏?));
        btnUninstallBlock.setEnabled(editable);
        btnUninstallBlock.setAlpha(editable ? 1f : 0.4f);
        if (owner) {
            tvUninstallStatus.setText("璁惧鎵€鏈夎€咃細宸茶缃?路 鐢佃涓婃棤娉曞嵏杞斤紙adb 鍗歌浇闇€鍏堢Щ闄よ澶囨墍鏈夎€咃級");
            tvUninstallStatus.setTextColor(getResources().getColor(R.color.correct_green));
        } else {
            tvUninstallStatus.setText("璁惧鎵€鏈夎€咃細鏈缃?路 闇€鐢佃剳鎵ц涓€娆?adb 鍛戒护鍚庢墠鑳藉惎鐢?);
            tvUninstallStatus.setTextColor(getResources().getColor(R.color.text_secondary));
        }
        if (btnReleaseOwner != null) {
            btnReleaseOwner.setVisibility(owner ? View.VISIBLE : View.GONE);
            btnReleaseOwner.setEnabled(editable && owner);
            btnReleaseOwner.setAlpha(editable && owner ? 1f : 0.4f);
        }
    }

    /** 璇存槑濡備綍鎶婃湰搴旂敤璁句负璁惧鎵€鏈夎€咃紝浠ュ強濡備綍鍗歌浇銆?*/
    private void showDeviceOwnerHelp() {
        new AlertDialog.Builder(this)
                .setTitle("鍚敤闃插嵏杞介渶瑕併€岃澶囨墍鏈夎€呫€?)
                .setMessage("鏅€氬畨瑁呯殑搴旂敤鏃犳硶闃绘绯荤粺鍗歌浇銆傝鍦ㄧ數鑴戜笂鎵ц涓€娆?
                        + "锛堢數瑙嗛渶鏈櫥褰曚换浣曡处鍙凤紝宸茬櫥褰曢渶鎭㈠鍑哄巶璁剧疆鍚庡啀鎵ц锛夛細\n\n"
                        + "adb shell dpm set-device-owner com.kidslock.app/.KidsDeviceAdminReceiver\n\n"
                        + "璁剧疆鎴愬姛鍚庡洖鍒版湰椤靛嵆鍙紑鍚€岀姝㈠嵏杞姐€嶃€俓n\n"
                        + "浠ュ悗瑕佸嵏杞斤紝鍏堟墽琛岋細\n"
                        + "adb shell dpm remove-active-admin com.kidslock.app/.KidsDeviceAdminReceiver\n"
                        + "鍐嶆墽琛?adb uninstall com.kidslock.app")
                .setPositiveButton("鐭ラ亾浜?, null)
                .show();
    }

    // ==================== 闃茬粫杩囨潈闄愶紙閿佸睆瀹堟姢 / 鎮诞绐楋級 ====================

    /** 鏃犻殰纰嶃€岄攣灞忓畧鎶ゃ€嶆槸鍚﹀凡寮€鍚€?*/
    private boolean isAccessibilityEnabled() {
        try {
            String enabled = Settings.Secure.getString(getContentResolver(),
                    Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
            if (enabled == null) return false;
            ComponentName cn = new ComponentName(this, GuardAccessibilityService.class);
            String full = cn.flattenToString();
            String shortForm = getPackageName() + "/." + GuardAccessibilityService.class.getSimpleName();
            return enabled.contains(full) || enabled.contains(shortForm);
        } catch (Exception e) {
            return false;
        }
    }

    private boolean isOverlayGranted() {
        return Build.VERSION.SDK_INT < Build.VERSION_CODES.M || Settings.canDrawOverlays(this);
    }

    /** 闃茬粫杩囨潈闄愮殑鐘舵€佷笌寮€鍚寜閽€?*/
    private void updatePermissionUi(boolean editable) {
        boolean acc = isAccessibilityEnabled();
        boolean overlay = isOverlayGranted();

        tvAccessibilityStatus.setText("閿佸睆瀹堟姢锛堟棤闅滅锛夛細" + (acc ? "宸插紑鍚? : "鏈紑鍚?));
        tvAccessibilityStatus.setTextColor(getResources().getColor(
                acc ? R.color.correct_green : R.color.text_secondary));
        btnAccessibilitySettings.setText(acc ? "閿佸睆瀹堟姢宸插紑鍚? : "寮€鍚攣灞忓畧鎶わ紙鏃犻殰纰嶏級");
        btnAccessibilitySettings.setEnabled(editable && !acc);
        btnAccessibilitySettings.setAlpha(!editable ? 0.4f : (acc ? 0.6f : 1f));

        tvOverlayStatus.setText("鎮诞绐楁潈闄愶細" + (overlay ? "宸插紑鍚? : "鏈紑鍚?));
        tvOverlayStatus.setTextColor(getResources().getColor(
                overlay ? R.color.correct_green : R.color.text_secondary));
        btnOverlaySettings.setText(overlay ? "鎮诞绐楁潈闄愬凡寮€鍚? : "寮€鍚偓娴獥鏉冮檺");
        btnOverlaySettings.setEnabled(editable && !overlay);
        btnOverlaySettings.setAlpha(!editable ? 0.4f : (overlay ? 0.6f : 1f));
    }

    /** 鐢佃璁剧疆娌℃湁鏃犻殰纰嶅叆鍙ｆ椂锛岀敤 adb 寮€鍚€?*/
    private void showAccessibilityAdbHelp() {
        new AlertDialog.Builder(this)
                .setTitle("寮€鍚攣灞忓畧鎶わ紙鏃犻殰纰嶏級")
                .setMessage("鐢佃璁剧疆閲屾病鏈夋壘鍒版棤闅滅鍏ュ彛锛岃鍦ㄧ數鑴戜笂鎵ц锛歕n\n"
                        + "adb shell settings put secure enabled_accessibility_services com.kidslock.app/.GuardAccessibilityService\n\n"
                        + "adb shell settings put secure accessibility_enabled 1\n\n"
                        + "鎵ц鍚庡洖鍒版湰椤碉紝鐘舵€佷細鏄剧ず銆屽凡寮€鍚€嶃€?)
                .setPositiveButton("鐭ラ亾浜?, null)
                .show();
    }

    /** 鐢佃璁剧疆娌℃湁鎮诞绐楀叆鍙ｆ椂锛岀敤 adb 寮€鍚€?*/
    private void showOverlayAdbHelp() {
        new AlertDialog.Builder(this)
                .setTitle("寮€鍚偓娴獥鏉冮檺")
                .setMessage("鐢佃璁剧疆閲屾病鏈夋壘鍒版偓娴獥鏉冮檺鍏ュ彛锛岃鍦ㄧ數鑴戜笂鎵ц锛歕n\n"
                        + "adb shell appops set com.kidslock.app SYSTEM_ALERT_WINDOW allow\n\n"
                        + "鎵ц鍚庡洖鍒版湰椤碉紝鐘舵€佷細鏄剧ず銆屽凡寮€鍚€嶃€?)
                .setPositiveButton("鐭ラ亾浜?, null)
                .show();
    }

    // ==================== 鑷惎鍔ㄤ笌鍚庡彴锛堣瘖鏂級 ====================

    /** 寮€鏈鸿嚜鍚€佸績璺炽€佺數姹犱紭鍖栥€侀€氱煡鏉冮檺銆侀槻缁曡繃鎻愮ず銆?*/
    private void updateSelfCheckUi(boolean editable) {
        // 涓婃寮€鏈哄箍鎾?/ 寮€鏈鸿嚜鍔ㄩ攣灞忓紑鍏?        long bootAt = pref.getLastBootAt();
        int bootCount = pref.getBootCount();
        int lockedBootCount = pref.getLockedBootCount();
        boolean autoStart = pref.isAutoStart();
        long testPending = pref.getBootTestPendingAt();
        long testOk = pref.getBootTestOkAt();

        StringBuilder bootText = new StringBuilder();
        if (bootCount > 0) {
            bootText.append("寮€鏈哄箍鎾細宸叉敹鍒?").append(bootCount).append(" 娆?路 鏈€杩?")
                    .append(formatTime(bootAt));
            tvBootStatus.setTextColor(getResources().getColor(R.color.text_primary));
        } else {
            bootText.append("寮€鏈哄箍鎾細灏氭湭鏀跺埌");
            tvBootStatus.setTextColor(getResources().getColor(R.color.warning_orange));
        }
        if (lockedBootCount > 0) {
            bootText.append(" 路 鐩存帴鍚姩 ").append(lockedBootCount).append(" 娆?);
        }
        if (testPending > 0) {
            bootText.append("\n寮€鏈鸿嚜鍚祴璇曪細绛夊緟閲嶅惎楠岃瘉锛?).append(formatTime(testPending)).append(" 鏍囪锛?);
        } else if (testOk > 0) {
            bootText.append("\n寮€鏈鸿嚜鍚祴璇曪細閫氳繃锛?).append(formatTime(testOk)).append("锛?);
        }
        tvBootStatus.setText(bootText.toString());

        // 涓婃閿佸睆锛氱湡瀹炵粨鏋滐紙鎴愬姛鏄剧ず鐨勫憟鐜版柟寮?/ 澶辫触锛?        long lockAt = pref.getLastLockAt();
        if (lockAt > 0) {
            boolean shown = pref.isLastLockShown();
            String label = shown
                    ? lockSurfaceLabel(pref.getLastLockSurface())
                    : "鏈樉绀猴紙缂烘偓娴獥 / 鏃犻殰纰嶏紝鎴栫郴缁熸嫤鎴簡鍚庡彴鍚姩锛?;
            tvLockStatus.setText("涓婃閿佸睆锛? + formatTime(lockAt) + " 路 " + label);
        } else {
            tvLockStatus.setText("涓婃閿佸睆锛氭棤");
        }
        tvLockStatus.setTextColor(getResources().getColor(
                lockAt > 0 && !pref.isLastLockShown() ? R.color.warning_orange : R.color.text_secondary));

        // 涓€鐩存敹涓嶅埌寮€鏈哄箍鎾椂缁欏嚭鎺掓煡姝ラ
        tvBootHint.setVisibility(bootCount == 0 ? View.VISIBLE : View.GONE);

        // 鏈嶅姟蹇冭烦锛氬彧鏈夊瀛愭ā寮忎笖閿佸睆/璁℃椂涓墠闇€瑕佸父椹?        long heartbeat = pref.getLastHeartbeat();
        boolean need = pref.isChildMode() && (pref.isLocked() || pref.isTimerActive());
        boolean alive = heartbeat > 0 && System.currentTimeMillis() - heartbeat < 3 * 60 * 1000L;
        if (!need) {
            tvHeartbeatStatus.setText("鍚庡彴鏈嶅姟锛氬綋鍓嶆棤闇€甯搁┗锛堟湭閿佸睆銆佹湭璁℃椂锛?);
            tvHeartbeatStatus.setTextColor(getResources().getColor(R.color.text_secondary));
        } else if (alive) {
            tvHeartbeatStatus.setText("鍚庡彴鏈嶅姟锛氳繍琛屼腑锛? + formatTime(heartbeat) + " 鏈夊績璺筹級");
            tvHeartbeatStatus.setTextColor(getResources().getColor(R.color.correct_green));
        } else {
            tvHeartbeatStatus.setText("鍚庡彴鏈嶅姟锛氬彲鑳藉凡琚郴缁熸竻鐞?
                    + (heartbeat > 0 ? "锛堟渶杩戝績璺?" + formatTime(heartbeat) + "锛? : ""));
            tvHeartbeatStatus.setTextColor(getResources().getColor(R.color.wrong_red));
        }

        // 鐢垫睜浼樺寲鐧藉悕鍗?        boolean ignoringBattery = isIgnoringBatteryOptimizations();
        tvBatteryStatus.setText(ignoringBattery
                ? "鐢垫睜浼樺寲锛氬凡蹇界暐锛堝悗鍙版洿绋筹級"
                : "鐢垫睜浼樺寲锛氭湭蹇界暐锛堝彲鑳借绯荤粺娓呯悊锛?);
        tvBatteryStatus.setTextColor(getResources().getColor(
                ignoringBattery ? R.color.correct_green : R.color.warning_orange));
        btnBatteryOptimization.setText(ignoringBattery ? "鐢垫睜浼樺寲锛氬凡蹇界暐" : "鍔犲叆鐢垫睜浼樺寲鐧藉悕鍗?);
        btnBatteryOptimization.setEnabled(editable && !ignoringBattery);
        btnBatteryOptimization.setAlpha(!editable ? 0.4f : (ignoringBattery ? 0.6f : 1f));

        // 閫氱煡鏉冮檺锛圓ndroid 13+锛?        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            boolean notify = hasNotificationPermission();
            tvNotifyStatus.setVisibility(View.VISIBLE);
            btnNotificationPermission.setVisibility(View.VISIBLE);
            tvNotifyStatus.setText(notify
                    ? "閫氱煡鏉冮檺锛氬凡寮€鍚?
                    : "閫氱煡鏉冮檺锛氭湭寮€鍚紙鍓嶅彴鏈嶅姟閫氱煡涓嶅彲瑙侊級");
            tvNotifyStatus.setTextColor(getResources().getColor(
                    notify ? R.color.correct_green : R.color.warning_orange));
            btnNotificationPermission.setText(notify ? "閫氱煡鏉冮檺宸插紑鍚? : "鍏佽閫氱煡");
            btnNotificationPermission.setEnabled(editable && !notify);
            btnNotificationPermission.setAlpha(!editable ? 0.4f : (notify ? 0.6f : 1f));
        } else {
            tvNotifyStatus.setVisibility(View.GONE);
            btnNotificationPermission.setVisibility(View.GONE);
        }

        // 闃茬粫杩囪兘鍔涙彁绀猴細涓ら」閮芥病寮€鏃剁孩鑹茶鍛?        boolean accessibility = isAccessibilityEnabled();
        boolean overlay = isOverlayGranted();
        if (!accessibility && !overlay) {
            tvSafetyWarning.setVisibility(View.VISIBLE);
        } else {
            tvSafetyWarning.setVisibility(View.GONE);
        }

        // 搴旂敤淇℃伅椤碉紙鍘傚晢鑷惎鍔ㄧ鐞嗙殑鍏ュ彛锛? 寮€鏈鸿嚜鍔ㄩ攣灞忓紑鍏?        btnAppDetails.setEnabled(editable);
        btnAppDetails.setAlpha(editable ? 1f : 0.4f);
        btnAutoStartToggle.setText("寮€鏈鸿嚜鍔ㄩ攣灞忥細" + (autoStart ? "寮€" : "鍏?));
        btnAutoStartToggle.setEnabled(editable);
        btnAutoStartToggle.setAlpha(editable ? 1f : 0.4f);
        btnBootTest.setEnabled(editable);
        btnBootTest.setAlpha(editable ? 1f : 0.4f);
        btnSetHome.setEnabled(editable);
        btnSetHome.setAlpha(editable ? 1f : 0.4f);

        // 妗岄潰妯″紡锛氭樉绀哄綋鍓嶉粯璁ゆ闈㈡槸鍚︽湰搴旂敤
        boolean homeMode = pref.isHomeModeEnabled();
        boolean homeDefault = isOurHomeDefault();
        boolean homeCandidate = isOurHomeCandidate();
        if (homeMode) {
            btnSetHome.setText(homeDefault
                    ? "妗岄潰妯″紡锛氬紑锛堥粯璁ゆ闈細鏈簲鐢級"
                    : "妗岄潰妯″紡锛氬紑锛堟湭璁句负榛樿锛岃鍏堣缃級");
        } else {
            btnSetHome.setText("妗岄潰妯″紡锛氬叧锛堣涓洪粯璁ょ數瑙嗘闈級");
        }
        if (tvHomeStatus != null) {
            String text = "HOME 鍊欓€夛細" + (homeCandidate ? "鏈簲鐢? : "浠呯郴缁熸闈?);
            if (homeMode && !homeCandidate) {
                text += "锛堟湰鏈轰笉鏀寔绗笁鏂规闈級";
            }
            tvHomeStatus.setText(text);
            tvHomeStatus.setTextColor(getResources().getColor(
                    homeCandidate ? R.color.correct_green : R.color.text_secondary));
        }
    }

    /** 鏈簲鐢ㄦ槸鍚﹀嚭鐜板湪绯荤粺 HOME 鍊欓€夊垪琛ㄤ腑锛堜笉瑕佹眰宸叉槸榛樿妗岄潰锛夈€?*/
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

    /** 寮€鍚闈㈡ā寮忓悗鐨勬牎楠岋細鏈満涓嶆敮鎸佺涓夋柟妗岄潰鏃惰嚜鍔ㄥ洖婊氥€?*/
    private void verifyHomeModeEnabled() {
        if (!pref.isHomeModeEnabled()) return;
        if (isOurHomeCandidate()) {
            updateStatus();
            if (isDeviceOwner() && isOurHomeDefault()) {
                toast("妗岄潰妯″紡宸插紑鍚紙榛樿妗岄潰锛氭湰搴旂敤锛?);
            } else {
                toast("宸插紑鍚闈㈡ā寮忥細璇峰湪鎺ヤ笅鏉ョ殑鐣岄潰閫夋嫨銆屽効绔ラ攣灞忋€嶄綔涓烘闈?);
                openHomeSettings();
            }
            return;
        }
        // 渚嬪鏂愯 T1锛歊OM 杩囨护绗笁鏂?HOME锛岀粍浠跺惎鐢ㄤ簡涔熶笉浼氳繘鍏ュ€欓€夊垪琛?        pref.setHomeModeEnabled(false);
        applyDeviceOwnerHome(false);
        appFilterBuilt = false;
        updateStatus();
        toast("鏈満绯荤粺涓嶆敮鎸佺涓夋柟妗岄潰锛屽凡鑷姩鍏抽棴妗岄潰妯″紡");
    }

    /** 褰撳墠榛樿妗岄潰鏄惁涓烘湰搴旂敤锛圞idsHomeAlias锛夈€?*/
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
        if ("overlay".equals(surface)) return "鎮诞绐楄鐩?;
        if ("activity".equals(surface)) return "鐩存帴鎷夎捣绛旈椤?;
        if ("notification".equals(surface)) return "浠呴€氱煡锛堥渶鎵嬪姩鐐瑰紑锛屽缓璁紑鍚偓娴獥锛?;
        return "宸叉樉绀?;
    }

    /** 鎵撳紑绯荤粺銆岄粯璁ゆ闈€嶈缃紱鐢佃娌℃湁鍏ュ彛鏃剁粰鍑?adb 鍛戒护銆?*/
    private void openHomeSettings() {
        if (tryStart(new Intent(Settings.ACTION_HOME_SETTINGS))) return;
        showHomeAdbHelp();
    }

    /**
     * 璁惧鎵€鏈夎€咃細鎶婃湰搴旂敤璁句负鎸佷箙鐨勯粯璁ゆ闈紙HOME锛夛紝绯荤粺涓嶄細鍐嶅脊銆岄€夋嫨涓荤晫闈㈠簲鐢ㄣ€嶏紝
     * 瑕嗙洊瀹夎/閲嶅惎涔熶笉浼氫涪銆傛櫘閫氬畨瑁呮病鏈夊搴?API锛屽彧鑳藉紩瀵肩敤鎴锋墜鍔ㄩ€夋嫨銆?     */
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
            // 闈炶澶囨墍鏈夎€?/ 绯荤粺涓嶆敮鎸佹椂蹇界暐
        }
    }

    private void showHomeAdbHelp() {
        new AlertDialog.Builder(this)
                .setTitle("妗岄潰妯″紡锛氳涓洪粯璁ょ數瑙嗘闈?)
                .setMessage("妗岄潰妯″紡寮€鍚悗锛堟寜閽樉绀恒€屾闈㈡ā寮忥細寮€銆嶏級锛屽彲浠ュ湪鐢佃剳涓婃墽琛岋細\n\n"
                        + "adb shell cmd package set-home-activity com.kidslock.app/.KidsHomeAlias\n\n"
                        + "鍏抽棴妗岄潰妯″紡鍚庯紝鏈簲鐢ㄤ細閲嶆柊鍑虹幇鍦ㄧ數瑙嗙殑搴旂敤鍒楄〃閲屻€俓n\n"
                        + "鎭㈠鍘熸闈細鐢佃銆岃缃?鈫?搴旂敤 鈫?榛樿搴旂敤 鈫?妗岄潰銆嶉噷鏀瑰洖锛屾垨\n"
                        + "adb shell cmd package set-home-activity <鍘熸闈㈠寘鍚?/.<妗岄潰Activity>\n\n"
                        + "璇存槑锛氭闈㈡ā寮忎笉鏄繀椤荤殑锛涘彧鏈夋敹涓嶅埌寮€鏈哄箍鎾€佸張涓嶆兂寮€鎮诞绐楁椂鎵嶉渶瑕併€?)
                .setPositiveButton("鐭ラ亾浜?, null)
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

    private void openBatteryOptimizationSettings() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return;
        Intent direct = new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                Uri.parse("package:" + getPackageName()));
        if (tryStart(direct)) return;
        if (tryStart(new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))) return;
        showBatteryAdbHelp();
    }

    /**
     * 鐩存帴灏濊瘯鎵撳紑绯荤粺椤甸潰锛欰ndroid 11+ 鐨勫寘鍙鎬ч檺鍒朵細璁?resolveActivity 杩斿洖 null锛?     * 鎵€浠ョ敤銆岃皟鐢ㄥけ璐ュ啀闄嶇骇銆嶇殑鏂瑰紡鍒ゆ柇鏈夋病鏈夊叆鍙ｃ€?     */
    private boolean tryStart(Intent intent) {
        try {
            startActivity(intent);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    private void showBatteryAdbHelp() {
        new AlertDialog.Builder(this)
                .setTitle("鍔犲叆鐢垫睜浼樺寲鐧藉悕鍗?)
                .setMessage("鐢佃绯荤粺閲屾病鏈夋壘鍒扮數姹犱紭鍖栬缃叆鍙ｏ紝鍙互鍦ㄧ數鑴戜笂鎵ц锛歕n\n"
                        + "adb shell dumpsys deviceidle whitelist +com.kidslock.app\n\n"
                        + "鎵ц鍚庡洖鍒版湰椤碉紝鐘舵€佷細鍙樻垚銆屽凡蹇界暐锛堝悗鍙版洿绋筹級銆嶃€俓n\n"
                        + "鎾ら攢锛歛db shell dumpsys deviceidle whitelist -com.kidslock.app\n"
                        + "鏌ョ湅锛歛db shell dumpsys deviceidle whitelist | findstr kidslock")
                .setPositiveButton("鐭ラ亾浜?, null)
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

    private void requestNotificationPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (hasNotificationPermission()) {
                toast("閫氱煡鏉冮檺宸插紑鍚?);
                return;
            }
            try {
                requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 100);
            } catch (Exception e) {
                showNotificationAdbHelp();
            }
            return;
        }
        // Android 8.0~12 娌℃湁杩愯鏃舵潈闄愶紝鍙兘灏濊瘯鎵撳紑绯荤粺閫氱煡璁剧疆
        if (tryStart(notificationSettingsIntent())) return;
        if (tryStart(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.parse("package:" + getPackageName())))) {
            toast("璇峰湪搴旂敤淇℃伅椤典腑鍏佽閫氱煡");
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
                .setTitle("寮€鍚€氱煡鏉冮檺")
                .setMessage("鐢佃绯荤粺閲屾病鏈夋壘鍒伴€氱煡鏉冮檺/閫氱煡璁剧疆鍏ュ彛锛屽彲浠ュ湪鐢佃剳涓婃墽琛岋細\n\n"
                        + "Android 13+ 鐩存帴鎺堟潈锛歕n"
                        + "adb shell pm grant com.kidslock.app android.permission.POST_NOTIFICATIONS\n\n"
                        + "浠嶇劧涓嶈鏃剁敤 appops 鏀捐锛歕n"
                        + "adb shell cmd appops set com.kidslock.app POST_NOTIFICATION allow\n\n"
                        + "鎵撳紑绯荤粺閫氱煡璁剧疆椤碉紙閮ㄥ垎鐢佃鏀寔锛夛細\n"
                        + "adb shell am start -a android.settings.APP_NOTIFICATION_SETTINGS --es app_package com.kidslock.app")
                .setPositiveButton("鐭ラ亾浜?, null)
                .show();
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == 100) {
            boolean granted = grantResults.length > 0
                    && grantResults[0] == PackageManager.PERMISSION_GRANTED;
            if (granted) {
                toast("閫氱煡鏉冮檺宸插紑鍚?);
            } else if (!shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS)) {
                // 绯荤粺娌℃湁鏉冮檺寮圭獥锛屾垨鐢ㄦ埛閫変簡銆屼笉鍐嶈闂€嶏細缁欏嚭 adb 鎺堟潈鏂瑰紡
                showNotificationAdbHelp();
            } else {
                toast("鏈巿浜堥€氱煡鏉冮檺锛屽墠鍙版湇鍔￠€氱煡灏嗕笉鍙");
            }
            updateStatus();
        }
    }

    /** 搴旂敤淇℃伅椤碉細澶氭暟鐢佃鐨勩€岃嚜鍚姩 / 鍚庡彴杩愯銆嶅紑鍏抽兘鍦ㄨ繖閲屻€?*/
    private void openAppDetails() {
        Intent details = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.parse("package:" + getPackageName()));
        if (tryStart(details)) return;
        showAppDetailsAdbHelp();
    }

    private void showAppDetailsAdbHelp() {
        new AlertDialog.Builder(this)
                .setTitle("搴旂敤淇℃伅 / 鑷惎鍔ㄧ鐞?)
                .setMessage("鐢佃绯荤粺閲屾病鏈夋壘鍒般€屽簲鐢ㄤ俊鎭?/ 鑷惎鍔ㄧ鐞嗐€嶅叆鍙ｏ紝鍙互鍦ㄧ數鑴戜笂鎵ц锛歕n\n"
                        + "# 鎵撳紑搴旂敤璇︽儏椤碉紙閮ㄥ垎绯荤粺鏀寔锛塡n"
                        + "adb shell am start -a android.settings.APPLICATION_DETAILS_SETTINGS -d package:com.kidslock.app\n\n"
                        + "# 纭搴旂敤鏄惁澶勪簬 stopped锛坰topped 鐘舵€佹敹涓嶅埌寮€鏈哄箍鎾級\n"
                        + "adb shell dumpsys package com.kidslock.app | findstr /i stopped\n\n"
                        + "# 瑙傚療寮€鏈哄箍鎾槸鍚﹀埌杈惧簲鐢紙搴旂湅鍒?received: ...锛塡n"
                        + "adb logcat -s BootReceiver:*\n\n"
                        + "鑷惎鍔ㄥ紑鍏抽€氬父鍦ㄧ數瑙嗙殑銆屽畨鍏ㄤ腑蹇?/ 鐢佃绠″ / 搴旂敤绠＄悊銆嶉噷锛岄渶瑕佹墜鍔ㄦ壘鍒板苟鍏佽鏈簲鐢ㄨ嚜鍚姩銆?)
                .setPositiveButton("鐭ラ亾浜?, null)
                .show();
    }

    private String formatTime(long millis) {
        if (millis <= 0) return "鏃?;
        try {
            return new SimpleDateFormat("MM-dd HH:mm", Locale.CHINA).format(new Date(millis));
        } catch (Exception e) {
            return "鏈煡";
        }
    }

    /**
     * 寮瑰嚭 PIN 鏍￠獙妗嗭紙閬ユ帶鍣ㄦ暟瀛楅敭鐩橈紝涓庨攣灞忛〉涓€鑷达級锛屾牎楠岄€氳繃鍚庢墽琛?onSuccess銆?     * 澶嶇敤 PrefManager 鐨勫け璐ヨ鏁颁笌閿佸畾閫昏緫锛岄槻姝㈡毚鍔涚寽娴嬨€?     */
    private void verifyParentPin(String title, Runnable onSuccess) {
        if (pref.isPinLocked()) {
            long sec = Math.max(1, pref.getPinLockRemainingMillis() / 1000);
            toast("灏濊瘯娆℃暟杩囧锛岃 " + sec + " 绉掑悗鍐嶈瘯");
            return;
        }

        PinKeypadDialog dialog = new PinKeypadDialog(this, title, pin -> {
            if (pref.isPinLocked()) {
                long sec = Math.max(1, pref.getPinLockRemainingMillis() / 1000);
                toast("灏濊瘯娆℃暟杩囧锛岃 " + sec + " 绉掑悗鍐嶈瘯");
                return true; // 鍏抽棴閿洏
            }
            if (pin.equals(pref.getParentPin())) {
                pref.resetPinFailures();
                onSuccess.run();
                return true;
            }
            pref.recordPinFailure();
            toast("PIN鐮侀敊璇?);
            return false;
        });
        dialog.show();
    }

    /** 杩涘叆瀹堕暱妯″紡锛氳В闄ら攣灞忋€佸仠姝㈣鏃朵笌瀹堟姢鏈嶅姟銆?*/
    private void enterParentMode() {
        pref.setMode(PrefManager.MODE_PARENT);
        exitEditMode(); // 杩涘叆瀹堕暱妯″紡鍚庨粯璁ゅ彧璇伙紝闇€瑕佸啀楠岃瘉 PIN 鎵嶈兘鏀归厤缃?        pref.setLocked(false);
        pref.setHomeAliasEnabled(this, false);
        pref.stopTimer();
        stopService(new Intent(this, LockService.class));
        toast("宸插垏鎹㈠埌瀹堕暱妯″紡锛屼笉鍐嶅脊棰?);
        updateStatus();
    }

    private void showPinDialog() {
        AlertDialog.Builder builder = new AlertDialog.Builder(this);
        builder.setTitle("璁剧疆瀹堕暱PIN鐮侊紙4浣嶆暟瀛楋級");

        final EditText input = new EditText(this);
        input.setInputType(InputType.TYPE_CLASS_NUMBER);
        input.setRawInputType(android.text.InputType.TYPE_CLASS_NUMBER);
        input.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(4)});
        builder.setView(input);

        builder.setPositiveButton("纭畾", (dialog, which) -> {
            if (!pref.isParentMode()) {
                toast("璇峰厛鍒囨崲鍒板闀挎ā寮?);
                return;
            }
            String pin = input.getText().toString().trim();
            if (pin.length() == 4) {
                pref.setParentPin(pin);
                toast("PIN鐮佸凡璁剧疆");
            } else {
                toast("PIN鐮佸繀椤绘槸4浣嶆暟瀛?);
            }
        });
        builder.setNegativeButton("鍙栨秷", null);
        builder.show();
    }

    private void showServerDialog() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(24), dp(8), dp(24), 0);

        final EditText etUrl = new EditText(this);
        etUrl.setHint("鏈嶅姟鍣ㄥ湴鍧€锛屽 http://192.168.1.10:8000");
        etUrl.setText(pref.getServerUrl());
        etUrl.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);

        final EditText etChild = new EditText(this);
        etChild.setHint("瀛╁瓙ID锛堣嚜瀹氫箟锛屽 ming锛?);
        etChild.setText(pref.getChildId());
        etChild.setInputType(InputType.TYPE_CLASS_TEXT);

        box.addView(etUrl);
        box.addView(etChild);

        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("閰嶇疆鍦ㄧ嚎棰樺簱锛圢AS 鍚庡彴锛?)
                .setView(box)
                .setPositiveButton("淇濆瓨骞舵祴璇?, (d, w) -> {
                    if (!requireEditMode()) return;
                    String url = etUrl.getText().toString().trim();
                    String child = etChild.getText().toString().trim();
                    if (url.isEmpty() || child.isEmpty()) {
                        toast("鍦板潃涓庡瀛怚D閮戒笉鑳戒负绌?);
                        return;
                    }
                    pref.setServerUrl(url);
                    pref.setChildId(child);
                    pref.setOnline(true);
                    updateStatus();
                    testServer(url, child);
                })
                .setNegativeButton("鍙栨秷", null)
                .create();

        // 濉啓鏈熼棿鏆傚仠璁剧疆妯″紡鍊掕鏃讹紝閬垮厤杩樻病濉畬灏辫秴鏃堕€€鍑?        handler.removeCallbacks(editTimeoutRunnable);
        dialog.setOnDismissListener(d -> {
            if (editMode) resetEditTimeout();
        });
        dialog.show();
    }

    private void testServer(final String url, final String child) {
        final int grade = pref.getGrade();
        final String edition = ""; // 杩炴帴娴嬭瘯涓嶉檺瀹氱増鏈?        toast("娴嬭瘯杩炴帴涓€?);
        new Thread(() -> {
            List<QuestionBank.Question> r = QuestionBank.fetchRoundFromServer(url, child, grade, edition, 1);
            runOnUiThread(() -> toast(r != null && !r.isEmpty() ? "杩炴帴鎴愬姛锛屽凡鑳芥媺鍙栭鐩? : "杩炴帴澶辫触锛岃妫€鏌ュ湴鍧€/鍚庡彴鏄惁鍚姩"));
        }).start();
    }

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density);
    }

    private void startLockService() {
        KeepAlive.startService(this, null);
    }

    // ==================== Web 杩滅▼绠＄悊 ====================

    private void startWebService() {
        try {
            Intent intent = new Intent(this, WebRemoteService.class);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                startForegroundService(intent);
            } else {
                startService(intent);
            }
        } catch (Exception e) {
            toast("鍚姩 Web 杩滅▼绠＄悊鏈嶅姟澶辫触");
        }
    }

    /** 绔彛鏄惁鍙敤锛堣兘琚湰鏈虹粦瀹氾級銆?*/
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
                .setTitle("Web 杩滅▼绠＄悊绔彛锛?024鈥?5535锛?)
                .setView(input)
                .setPositiveButton("淇濆瓨", (d, w) -> {
                    int port;
                    try {
                        port = Integer.parseInt(input.getText().toString().trim());
                    } catch (Exception e) {
                        toast("绔彛鏍煎紡涓嶆纭?);
                        return;
                    }
                    if (port < 1024 || port > 65535) {
                        toast("绔彛鑼冨洿 1024鈥?5535");
                        return;
                    }
                    if (port != pref.getWebPort() && !isPortAvailable(port)) {
                        toast("绔彛 " + port + " 宸茶鍗犵敤");
                        return;
                    }
                    pref.setWebPort(port);
                    if (pref.isWebRemoteEnabled()) {
                        startWebService();
                    }
                    updateStatus();
                    toast("绔彛宸茶涓?" + port);
                })
                .setNegativeButton("鍙栨秷", null)
                .show();
    }

    private void updateWebUi(boolean editable) {
        if (tvWebStatus == null) return;
        boolean on = pref.isWebRemoteEnabled();
        btnWebToggle.setText("Web 杩滅▼绠＄悊锛? + (on ? "寮€" : "鍏?));
        btnWebToggle.setEnabled(editable);
        btnWebToggle.setAlpha(editable ? 1f : 0.4f);
        btnWebPort.setText("绔彛锛? + pref.getWebPort());
        btnWebPort.setEnabled(editable);
        btnWebPort.setAlpha(editable ? 1f : 0.4f);

        if (on) {
            tvWebStatus.setText("璁块棶鍦板潃锛? + NetUtils.webUrl(pref.getWebPort())
                    + "\n鐢佃剳/鎵嬫満娴忚鍣ㄦ墦寮€涓婇潰鐨勫湴鍧€锛岃緭鍏ュ闀?PIN 鐧诲綍锛堜粎闄愬彲淇″眬鍩熺綉锛?);
            tvWebStatus.setTextColor(getResources().getColor(R.color.correct_green));
        } else {
            tvWebStatus.setText("Web 杩滅▼绠＄悊鏈紑鍚紙榛樿鍏抽棴锛?);
            tvWebStatus.setTextColor(getResources().getColor(R.color.text_secondary));
        }
    }

    /** 姣忔棩鎬绘椂闀匡細鎸夊垎閽熷鍑忥紙0~1439锛?=鍏抽棴锛夈€?*/
    private void changeDailyLimitMinutes(int delta) {
        if (!requireEditMode()) return;
        int total = Math.max(0, Math.min(1439, pref.getDailyLimitMinutes() + delta));
        pref.setDailyLimitMinutes(total);
        if (total == 0) {
            pref.setDailyLimitEnabled(false);
            toast("鏃堕暱璁句负 0 灏忔椂 0 鍒嗭紝绛夋晥鍏抽棴姣忔棩闄愬埗");
        }
        updateStatus();
    }

    private void updateDailyLimitUi(boolean editable) {
        if (tvDailyLimitStatus == null) return;
        int total = pref.getDailyLimitMinutes();
        int hours = total / 60;
        int minutes = total % 60;
        boolean on = pref.isDailyLimitEnabled();

        tvDailyHours.setText(hours + " 灏忔椂");
        tvDailyMinutes.setText(String.format(Locale.CHINA, "%02d 鍒?, minutes));
        btnDailyLimitToggle.setText("姣忔棩鎬绘椂闀块檺鍒讹細" + (on ? "寮€" : "鍏?));
        btnDailyLimitToggle.setEnabled(editable);
        btnDailyLimitToggle.setAlpha(editable ? 1f : 0.4f);
        int[] ids = {R.id.btnDailyHourMinus, R.id.btnDailyHourPlus,
                R.id.btnDailyMinMinus, R.id.btnDailyMinPlus};
        for (int id : ids) {
            View v = findViewById(id);
            if (v != null) {
                v.setEnabled(editable);
                v.setAlpha(editable ? 1f : 0.4f);
            }
        }

        if (on) {
            if (pref.isDailyLimitReached()) {
                tvDailyLimitStatus.setText("浠婃棩宸茶揪涓婇檺锛? + hours + "灏忔椂" + minutes + "鍒嗭級锛岄攣灞忕瓟棰樹腑");
                tvDailyLimitStatus.setTextColor(getResources().getColor(R.color.wrong_red));
            } else {
                tvDailyLimitStatus.setText("浠婃棩鍙鐪嬪墿浣?" + formatRemainingDuration(pref.getDailyRemainingSeconds())
                        + " / 涓婇檺 " + hours + "灏忔椂" + minutes + "鍒?);
                tvDailyLimitStatus.setTextColor(getResources().getColor(R.color.correct_green));
            }
        } else {
            tvDailyLimitStatus.setText("鏈惎鐢紙0 灏忔椂 0 鍒?= 鍏抽棴锛?);
            tvDailyLimitStatus.setTextColor(getResources().getColor(R.color.text_secondary));
        }

        if (tvDailyStats != null) {
            int lockRounds = pref.getDailyLockRounds();
            int practiceRounds = pref.getDailyPracticeRounds();
            tvDailyStats.setText("浠婃棩绛旈锛氬叡 " + pref.getDailyAnswered() + " 棰?路 瀵?"
                    + pref.getDailyCorrectCount() + " 路 閿?" + pref.getDailyWrongCount()
                    + "\n浠婃棩绛旈娆℃暟锛氶攣灞?" + lockRounds + " 杞?路 涓诲姩 " + practiceRounds
                    + " 杞紙鍏?" + (lockRounds + practiceRounds) + " 杞級");
        }
        if (tvDailyWatch != null) {
            tvDailyWatch.setText("浠婃棩宸茶鐪嬫€绘椂闀匡細" + formatDuration(pref.getDailyTotalSeconds()));
        }
    }

    private String formatDuration(long seconds) {
        long total = Math.max(0, seconds);
        long hours = total / 3600;
        long minutes = (total % 3600) / 60;
        return hours + "灏忔椂" + minutes + "鍒?;
    }

    /** 鍓╀綑鏃堕暱鍚戜笂鍙栨暣鍒板垎閽燂紝閬垮厤鍓╀綑 59 绉掓樉绀烘垚 0 鍒嗐€?*/
    private String formatRemainingDuration(long seconds) {
        long minutes = (Math.max(0, seconds) + 59) / 60;
        return (minutes / 60) + "灏忔椂" + (minutes % 60) + "鍒?;
    }

    /** 璋冩暣鍑洪闂撮殧锛?~120 鍒嗛挓锛夛紱瀛╁瓙妯″紡璁℃椂涓垯鎸夋柊闂撮殧閲嶆柊寮€濮嬭鏃躲€?*/
    private void changeInterval(int delta) {        if (!requireEditMode()) return;
        int oldValue = pref.getIntervalMinutes();
        int newValue = Math.min(120, Math.max(1, oldValue + delta));
        if (newValue == oldValue) {
            toast("鍑洪闂撮殧宸叉槸 " + newValue + " 鍒嗛挓锛堣寖鍥?1~120锛?);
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
        toast("鍑洪闂撮殧 " + newValue + " 鍒嗛挓" + (restarted ? "锛岃鏃跺凡閲嶆柊寮€濮? : ""));
    }

    // ==================== 妗岄潰妯″紡锛氬簲鐢ㄥ垪琛ㄧ瓫閫?====================

    /** 鎸夊綋鍓嶅凡瀹夎搴旂敤鏋勫缓绛涢€夊鏍硷紙姣忚 10 涓紝鎾戞弧灞忓箷瀹藉害锛夈€?*/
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

        // 鏈€鍚庝竴琛屼笉瓒?10 涓椂琛ュ崰浣嶏紝淇濇寔鍒楀涓€鑷?        if (row != null && column != 0) {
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

    /** 搴旂敤绛涢€夊垪琛ㄦ帓搴忥細浼樺厛鎸夌敤鎴疯嚜瀹氫箟椤哄簭锛屽叾浣欐寜鍚嶇О銆?*/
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

    /** 妗岄潰妯″紡搴旂敤绛涢€夊尯鐨勬樉绀轰笌鍙紪杈戠姸鎬併€?*/
    private void updateAppFilterUi(boolean editable) {
        if (layoutAppFilterSection == null) return;
        boolean homeMode = pref.isHomeModeEnabled();
        layoutAppFilterSection.setVisibility(homeMode ? View.VISIBLE : View.GONE);
        if (!homeMode) return;

        ensureAppFilterBuilt();
        Set<String> selected = currentAppSelection();
        for (int i = 0; i < appFilterTiles.size(); i++) {
            View tile = appFilterTiles.get(i);
            tile.setEnabled(editable);
            boolean on = i < appFilterPackages.size() && selected.contains(appFilterPackages.get(i));
            tile.setAlpha(editable ? (on ? 1f : 0.45f) : 0.4f);
            TextView check = tile.findViewById(R.id.tvFilterCheck);
            if (check != null) check.setVisibility(on ? View.VISIBLE : View.INVISIBLE);
        }
        btnAppFilterAll.setEnabled(editable);
        btnAppFilterAll.setAlpha(editable ? 1f : 0.4f);
        btnAppFilterNone.setEnabled(editable);
        btnAppFilterNone.setAlpha(editable ? 1f : 0.4f);

        int total = appFilterPackages.size();
        int count = selected.size();
        tvAppFilterStatus.setText("搴旂敤鍒楄〃绛涢€夛細宸查€?" + count + "/" + total
                + (pref.isAppFilterConfigured() ? "" : "锛堥粯璁ゅ叏閮ㄦ樉绀猴級"));
    }

    /** 鏄剧ず搴旂敤鐗堟湰鍙凤紙versionName + versionCode锛夈€?*/
    private void showVersion() {
        if (tvVersion == null) return;
        try {
            PackageInfo info = getPackageManager().getPackageInfo(getPackageName(), 0);
            String name = info.versionName == null ? "" : info.versionName;
            if (!name.startsWith("v") && !name.startsWith("V")) name = "v" + name;
            tvVersion.setText("鐗堟湰锛? + name);
        } catch (Exception e) {
            tvVersion.setText("鐗堟湰锛氭湭鐭?);
        }
    }

    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        applyResponsiveLayout();
    }

    /** 鎵嬫満绔栧睆鏃舵妸鎷ユ尋鐨勬寜閽鏀逛负绾靛悜锛涙í灞忔仮澶嶅師甯冨眬銆?*/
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
        grid.setColumnCount(portrait ? 2 : 4);
        grid.setRowCount(portrait ? 2 : 1);
        ViewGroup.LayoutParams glp = grid.getLayoutParams();
        glp.width = ViewGroup.LayoutParams.WRAP_CONTENT;
        grid.setLayoutParams(glp);

        int[] ids = {R.id.btnIntervalMinus10, R.id.btnIntervalMinus1,
                R.id.btnIntervalPlus1, R.id.btnIntervalPlus10};
        // 绔栧睆锛?1/+1 绗竴鎺掞紝-10/+10 绗簩鎺掞紱妯睆鎭㈠ -10/-1/+1/+10銆?        int[][] landscape = {{0, 0}, {0, 1}, {0, 2}, {0, 3}};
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

    private void updateStatus() {
        refreshSubjectScopeIfChanged();
        // 妯″紡
        boolean child = pref.isChildMode();
        tvMode.setText("褰撳墠妯″紡锛? + (child
                ? "瀛╁瓙妯″紡锛堢瓟棰樿В閿侊級"
                : (editMode ? "瀹堕暱妯″紡锛堜笉寮归锛壜?璁剧疆妯″紡" : "瀹堕暱妯″紡锛堜笉寮归锛壜?閰嶇疆鍙")));
        btnModeToggle.setText(child ? "鍒囨崲鍒板闀挎ā寮忥紙闇€PIN锛? : "鍒囨崲鍒板瀛愭ā寮?);

        // 閰嶇疆椤瑰彧鍦ㄣ€岃缃ā寮忋€嶏紙楠岃瘉 PIN 涓旀湭瓒呮椂锛夊彲鏀癸紝瀛╁瓙/瀹堕暱妯″紡閮藉彲浠ヨ繘
        boolean editable = editMode;
        int[] configIds = {
                R.id.btnGradeDown, R.id.btnGradeUp,
                R.id.btnIntervalMinus10, R.id.btnIntervalMinus1,
                R.id.btnIntervalPlus1, R.id.btnIntervalPlus10,
                R.id.btnUnlock3, R.id.btnUnlock5, R.id.btnUnlock10,
                R.id.btnConfigOnline, R.id.btnToggleOnline
        };
        for (int id : configIds) {
            View v = findViewById(id);
            if (v == null) continue;
            v.setEnabled(editable);
            v.setAlpha(editable ? 1f : 0.4f);
        }
        // 瀹堕暱 PIN锛氬闀挎ā寮忎笅鍗冲彲淇敼锛堜笉闇€瑕佽繘鍏ヨ缃ā寮忥級
        View btnPin = findViewById(R.id.btnSetPin);
        btnPin.setEnabled(!child);
        btnPin.setAlpha(child ? 0.4f : 1f);

        // 骞寸骇 / 鍑洪鑼冨洿
        int grade = pref.getGrade();
        tvGrade.setText("褰撳墠骞寸骇锛? + gradeLabel(grade));
        List<String> subs = bank.gradeSubjects(grade);
        List<String> selected = pref.getSelectedSubjects(subs);
        tvSubjects.setText("鍑洪瀛︾锛? + describeScope(selected));
        if (tvSubjectCoverageHint != null) {
            StringBuilder hint = new StringBuilder();
            int unlock = pref.getUnlockCount();
            if (!selected.isEmpty() && selected.size() > unlock) {
                hint.append("娉ㄦ剰锛氬凡閫?").append(selected.size()).append(" 绉戯紝浣嗘瘡杞?")
                        .append(unlock).append(" 棰橈紝鍗曡疆鏃犳硶瑕嗙洊鎵€鏈夊绉戯紱鍦ㄧ嚎鍙栭浼氳嚜鍔ㄨ疆鎹紝涔熷彲璋冨ぇ瑙ｉ攣棰樻暟");
            }
            if (!selected.isEmpty()) {
                int scopeGrade = pref.getGrade();
                Map<String, String> editions = pref.getEditionScope(selected);
                requestAvailabilityIfNeeded(scopeGrade, selected, editions);
                int total = 0;
                StringBuilder local = new StringBuilder("棰樺簱鏁帮細");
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
                    if (i > 0) local.append(" 路 ");
                    local.append(subject).append(" ").append(count).append(" 棰?);
                    if (fallback) {
                        local.append(anyEdition
                                ? "(鍥為€€鍐呯疆棰樺簱路鍚岀浠绘剰鐗堟湰)"
                                : "(鍥為€€鍐呯疆棰樺簱)");
                    } else if (anyEdition) {
                        local.append(offlineLocal ? "(鍐呯疆鍚岀浠绘剰鐗堟湰)" : "(鍚岀浠绘剰鐗堟湰)");
                    }
                }
                if (hint.length() > 0) hint.append("\n");
                hint.append(local);
                if (pref.isOnline() && !availabilityChecked) {
                    hint.append("\n鍦ㄧ嚎棰橀噺妫€鏌ヤ腑锛堝け璐ュ垯浠呮樉绀哄唴缃閲忥級");
                }
                String last = pref.getLastFetchResult();
                String lastText = "";
                if ("online_ok".equals(last)) lastText = "涓婃鍦ㄧ嚎鍙栭锛氭垚鍔?;
                else if ("online_partial_local".equals(last)) lastText = "涓婃鍙栭锛氶儴鍒嗗绉戝洖閫€鍐呯疆棰樺簱";
                else if ("online_empty_local".equals(last)) lastText = "涓婃鍦ㄧ嚎鍙栭锛氳鑼冨洿鏃犻锛屽凡鍥為€€鍐呯疆棰樺簱";
                else if ("online_error_local".equals(last)) lastText = "涓婃鍦ㄧ嚎鍙栭锛氳繛鎺ュけ璐ワ紝宸插洖閫€鍐呯疆棰樺簱";
                else if ("local_empty".equals(last)) lastText = "涓婃鍙栭锛氬唴缃搴撹鑼冨洿鏃犻";
                else if ("local_ok".equals(last)) lastText = "涓婃鍙栭锛氫娇鐢ㄥ唴缃搴?;
                if (!lastText.isEmpty()) hint.append("\n").append(lastText);
                if (total == 0 && !"online_ok".equals(pref.getLastFetchResult())) {
                    hint.append("\n棰樺簱璇ヨ寖鍥存棤棰橈紝闇€瀹堕暱 PIN 瑙ｉ攣鎴栬ˉ鍏呴搴?);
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

        // 闂撮殧 / 棰樻暟
        tvInterval.setText("鍑洪闂撮殧锛堣嚜鐢辫鐪嬶級锛? + pref.getIntervalMinutes()
                + " 鍒嗛挓锛堣寖鍥?1~120锛?);
        tvUnlockCount.setText("瑙ｉ攣棰樻暟锛? + pref.getUnlockCount() + " 閬撹繛缁瓟瀵?);
        updateWrongAdvanceUi(editable);
        updateEditModeUi(child);
        updateUninstallBlockUi(editable);
        updatePermissionUi(editable);
        updateSelfCheckUi(editable);
        updateWebUi(editable);
        updateDailyLimitUi(editable);
        updateAppFilterUi(editable);

        // 鐘舵€?        if (pref.isLocked()) {
            tvStatus.setText("褰撳墠鐘舵€侊細宸查攣灞?);
            tvStatus.setTextColor(getResources().getColor(R.color.wrong_red));
            tvRemaining.setText("璇风瓟棰樿В閿?);
        } else if (pref.isTimerActive()) {
            long remaining = pref.getRemainingMillis();
            if (remaining <= 0) {
                tvStatus.setText("褰撳墠鐘舵€侊細鏃堕棿鍒?);
                tvStatus.setTextColor(getResources().getColor(R.color.wrong_red));
            } else {
                long totalSec = remaining / 1000;
                tvStatus.setText("褰撳墠鐘舵€侊細鑷敱瑙傜湅涓?);
                tvStatus.setTextColor(getResources().getColor(R.color.correct_green));
                tvRemaining.setText("璺濅笅娆＄瓟棰橈細" + String.format("%02d:%02d", totalSec / 60, totalSec % 60));
            }
        } else {
            tvStatus.setText("褰撳墠鐘舵€侊細寰呭懡");
            tvStatus.setTextColor(getResources().getColor(R.color.text_secondary));
            tvRemaining.setText("");
        }

        // 鍦ㄧ嚎棰樺簱鐘舵€?        if (tvOnline != null) {
            if (pref.isOnline() && !pref.getServerUrl().isEmpty()) {
                tvOnline.setText("鍦ㄧ嚎棰樺簱锛氬紑鍚?路 " + pref.getServerUrl() + " 路 瀛╁瓙ID=" + pref.getChildId());
            } else {
                tvOnline.setText("鍦ㄧ嚎棰樺簱锛氬叧闂紙浣跨敤鍐呯疆棰樺簱锛?);
            }
        }
    }

    /** 绛旈敊鍚庤烦杞柟寮?UI锛氳繘鍏ヨ缃ā寮忓悗鍙敼锛涙墜鍔ㄨ烦杞椂绉掓暟涓嶅彲璋冦€?*/
    private void updateWrongAdvanceUi(boolean editable) {
        boolean delay = pref.isWrongAdvanceDelay();
        btnAdvanceDelay.setText((delay ? "鉁?" : "鈼?") + "寤舵椂");
        btnAdvanceManual.setText((!delay ? "鉁?" : "鈼?") + "浠绘剰閿?);
        btnAdvanceDelay.setAlpha(editable ? (delay ? 1f : 0.45f) : 0.4f);
        btnAdvanceManual.setAlpha(editable ? (delay ? 0.45f : 1f) : 0.4f);
        btnAdvanceDelay.setEnabled(editable);
        btnAdvanceManual.setEnabled(editable);
        tvDelaySeconds.setText("寤舵椂 " + pref.getWrongDelaySeconds() + " 绉?);
        tvDelaySeconds.setAlpha(editable ? (delay ? 1f : 0.4f) : 0.4f);
        boolean delayEditable = editable && delay;
        btnDelayMinus.setEnabled(delayEditable);
        btnDelayPlus.setEnabled(delayEditable);
        btnDelayMinus.setAlpha(delayEditable ? 1f : 0.4f);
        btnDelayPlus.setAlpha(delayEditable ? 1f : 0.4f);
    }

    // ==================== 鍑洪鑼冨洿锛堝绉戝閫?+ 姣忓绉戠増鏈級 ====================

    /** 寮傛妫€鏌ュ湪绾垮悇绉戦閲忥紝渚涜缃〉瑕嗙洊鎻愮ず浣跨敤銆?*/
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

    /** 骞寸骇鍒囨崲锛氭竻鐞嗕笉鍦ㄦ柊骞寸骇鐨勫绉?鐗堟湰锛岀┖閫夋嫨榛樿鍏ㄩ€夈€?*/
    private void normalizeScopeForGrade(int grade) {        List<String> all = bank.gradeSubjects(grade);
        Map<String, List<String>> validEditions = new HashMap<>();
        for (String subject : all) {
            validEditions.put(subject, bank.editionsForSubject(grade, subject));
        }
        pref.normalizeScopeForGrade(all, validEditions);
    }

    /** 鎸夊綋鍓嶅勾绾ч噸寤哄绉戣寖鍥达細姣忚 = 瀛︾寮€鍏筹紙鉁?鈼嬶級 + 鐗堟湰閫夋嫨銆?*/
    private String subjectScopeSignature(List<String> all) {
        return pref.getSelectedSubjects(all).toString();
    }

    /** Web 绔慨鏀瑰绉戝悗锛岃缃〉鎸夐挳闇€瑕侀噸鏂扮粦瀹氾紝閬垮厤浠嶆樉绀烘棫鐨?鉁?鈼嬨€?*/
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
                    toast("鑷冲皯淇濈暀涓€涓绉?);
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
        b.setText((on ? "鉁?" : "鈼?") + subject);
        b.setAlpha(on ? 1f : 0.45f);
    }

    private void bindEditionButton(Button b, String subject) {
        String edition = pref.getEditionForSubject(subject);
        if (!edition.isEmpty() && !bank.editionsForSubject(pref.getGrade(), subject).contains(edition)) {
            edition = "";
        }
        b.setText("鐗堟湰锛? + (edition.isEmpty() ? "浠绘剰" : edition));
    }

    /** 鐗堟湰閫夋嫨寮圭獥锛氫换鎰忕増鏈?+ 璇ュ绉戦搴撲腑鍑虹幇杩囩殑鐗堟湰銆?*/
    private void showEditionDialog(String subject, Button btnEdition) {
        List<String> editions = bank.editionsForSubject(pref.getGrade(), subject);
        final String[] items = new String[editions.size() + 1];
        items[0] = "浠绘剰鐗堟湰";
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
                .setTitle("銆? + subject + "銆嶅嚭棰樼増鏈?)
                .setSingleChoiceItems(items, checked, (dialog, which) -> {
                    if (!requireEditMode()) return;
                    pref.setSubjectEdition(subject, which == 0 ? "" : items[which]);
                    bindEditionButton(btnEdition, subject);
                    updateStatus();
                    dialog.dismiss();
                })
                .setNegativeButton("鍙栨秷", null)
                .show();
    }

    /** 鍑洪鑼冨洿鍙紪杈戠姸鎬侊細鏈繘鍏ヨ缃ā寮忔椂鏁村潡缃伆銆?*/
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
                child.setEnabled(enabled);
                if (!enabled) {
                    child.setAlpha(0.4f);
                } else if (j == 0 && subject != null) {
                    // 瀛︾寮€鍏筹細閫変腑浜€佹湭閫変腑鏆?                    child.setAlpha(pref.isSubjectSelected(subject) ? 1f : 0.45f);
                } else {
                    child.setAlpha(1f);
                }
            }
        }
    }

    /** 鍑洪鑼冨洿鎽樿锛氳鏂囷紙浠绘剰鐗堟湰锛夈€佽嫳璇紙浜烘暀鐗圥EP锛?*/
    private String describeScope(List<String> selected) {
        if (selected == null || selected.isEmpty()) return "鏈€夋嫨锛堣鑷冲皯鍕鹃€変竴绉戯級";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < selected.size(); i++) {
            if (i > 0) sb.append("銆?);
            String edition = pref.getEditionForSubject(selected.get(i));
            sb.append(selected.get(i))
                    .append("锛?).append(edition.isEmpty() ? "浠绘剰鐗堟湰" : edition).append("锛?);
        }
        return sb.toString();
    }

    private static String gradeLabel(int grade) {
        if (grade <= 6) return "灏忓" + grade + "骞寸骇";
        switch (grade) {
            case 7: return "鍒濅竴";
            case 8: return "鍒濅簩";
            case 9: return "鍒濅笁";
            default: return grade + "骞寸骇";
        }
    }

    /** 鎵嬪姩鎷兼帴锛圫tring.join 闇€ API 26锛孉ndroid 6.0/API 23 涓嶅彲鐢級銆?*/
    private static String join(List<String> list, String sep) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < list.size(); i++) {
            if (i > 0) sb.append(sep);
            sb.append(list.get(i));
        }
        return sb.toString();
    }

    private void toast(String msg) {
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show();
    }
}
