package com.kidslock.app;

import android.accessibilityservice.AccessibilityService;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.os.UserManager;
import android.provider.Settings;
import android.util.Log;
import android.view.KeyEvent;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;

import java.util.List;

/**
 * 锁屏守护（无障碍）：锁屏状态下，一旦检测到前台切到其他应用（桌面、设置等），
 * 立即把答题界面拉回前台，作为悬浮窗之外的另一道防绕过措施。
 *
 * 同时作为“开机自启”的兜底入口：T1 等收不到 BOOT_COMPLETED 的设备，
 * 系统绑定无障碍服务时在 onServiceConnected 里补启 Web/锁屏服务，
 * 并在开启「开机自动锁屏」时复刻 BootReceiver 的锁定逻辑。
 *
 * 需在系统里开启无障碍服务；电视设置没有入口时可用 adb：
 *   adb shell settings put secure enabled_accessibility_services com.kidslock.app/.GuardAccessibilityService
 *   adb shell settings put secure accessibility_enabled 1
 */
public class GuardAccessibilityService extends AccessibilityService {

    private static final String TAG = "GuardAccessibility";
    private static final long BOOT_WINDOW_MS = 10 * 60 * 1000L;

    private PrefManager pref;
    private static GuardAccessibilityService instance;
    private static volatile String suppressedPackage;
    private static volatile long suppressUntil;
    private String lastTitleBlockPkg;
    private String lastTitleBlockTitle;
    private long lastTitleBlockAt;
    private boolean titleBackPending;
    private String matchedTitle;
    private static final long TITLE_BLOCK_COOLDOWN_MS = 10_000L;
    private long lastUiTitleScanAt;
    private long activeAppLogId;
    private long activeTitleSegmentId;
    private String activeAppLogPkg;
    private String activeAppLogTitle = "";
    private final BroadcastReceiver screenReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (intent != null && Intent.ACTION_SCREEN_OFF.equals(intent.getAction())) {
                closeActiveAppLog(System.currentTimeMillis());
            }
        }
    };
    private final Handler guardHandler = new Handler(Looper.getMainLooper());
    private static final long FALLBACK_MS = 30_000L;
    /** 锁屏态下连续几次发现覆盖丢失才恢复，避免切换动画误判。 */
    private static final int LOCK_COVER_MISS_LIMIT = 2;
    private int lockCoverMisses = 0;
    private final Runnable fallbackTick = new Runnable() {
        @Override
        public void run() {
            if (!shouldTick()) return;
            // 锁屏态：周期复核覆盖层是否还在最前，防止事件丢失后孩子继续观看
            if (pref != null && pref.isLocked()) {
                verifyLockedCover();
            } else {
                checkCurrentForeground();
            }
            guardHandler.postDelayed(this, FALLBACK_MS);
        }
    };
    private final SharedPreferences.OnSharedPreferenceChangeListener preferenceListener =
            new SharedPreferences.OnSharedPreferenceChangeListener() {
                @Override
                public void onSharedPreferenceChanged(SharedPreferences sharedPreferences, String key) {
                    if (PrefManager.isRestrictionRelatedKey(key)) {
                        guardHandler.post(() -> {
                            checkCurrentForeground();
                            updateFallback();
                        });
                    }
                }
            };

    private final Runnable deferredInitRunnable = new Runnable() {
        @Override
        public void run() {
            initializeService();
        }
    };

    @Override
    public void onCreate() {
        super.onCreate();
        try {
            LogStore.get(this).closeAllOpenSessions(System.currentTimeMillis());
        } catch (Exception ignore) {
        }
        try {
            IntentFilter filter = new IntentFilter(Intent.ACTION_SCREEN_OFF);
            registerReceiver(screenReceiver, filter);
        } catch (Exception ignore) {
        }
    }

    @Override
    protected void onServiceConnected() {
        super.onServiceConnected();
        instance = this;
        initializeService();
    }

    /** 兼容 FBE：用户未解锁时延迟初始化，解锁后自动补启动 Web/LockService。 */
    private void initializeService() {
        if (pref != null) return;
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                UserManager um = (UserManager) getSystemService(USER_SERVICE);
                if (um != null && !um.isUserUnlocked()) {
                    Log.i(TAG, "User not unlocked yet, retry init later");
                    guardHandler.removeCallbacks(deferredInitRunnable);
                    guardHandler.postDelayed(deferredInitRunnable, 1000L);
                    return;
                }
            }
            pref = new PrefManager(this);
            pref.registerPreferenceChangeListener(preferenceListener);
            DeviceHeartbeat.start(this);
            LogStore.get(this);
            updateFallback();

            // 重启后 elapsedRealtime 归零，先按 wall clock 重建计时基准
            if (pref.isChildMode()) {
                pref.rebaseTimerElapsed();
                maybeAutoLockOnBoot();
            }

            startBackgroundServices();

            // 家长模式/家长时段不恢复锁屏（D-44），即使重启前是锁定状态
            if (pref.isLocked() && pref.isChildMode()) {
                pullLockScreen();
            }
        } catch (Exception e) {
            Log.w(TAG, "service init failed, retry later", e);
            guardHandler.removeCallbacks(deferredInitRunnable);
            guardHandler.postDelayed(deferredInitRunnable, 3000L);
        }
    }

    /**
     * 复刻 BootReceiver 的「开机自动锁屏」：
     * 孩子模式 + 开机自动锁屏开启 + 当前未锁屏、未计时。
     * 用 BOOT_COUNT 保证每次开机只执行一次，避免无障碍服务重绑时反复锁屏。
     */
    private void maybeAutoLockOnBoot() {
        if (!pref.isChildMode() || !pref.isAutoStart() || pref.isLocked()) {
            return;
        }

        int bootCount = currentBootCount();
        if (bootCount > 0) {
            if (bootCount == pref.getLastAutostartBootCount()) return;
            pref.setLastAutostartBootCount(bootCount);
        } else {
            // 无 BOOT_COUNT（API < 24）时，只在开机后 10 分钟内兜底执行
            if (SystemClock.elapsedRealtime() > BOOT_WINDOW_MS) return;
        }

        Log.i(TAG, "Accessibility boot auto start: locking");
        pref.setLocked(true);
        pref.setHomeAliasEnabled(this, true);
        pref.stopTimer();
        KeepAlive.startService(this, null);
    }

    /** 补启 Web 远程服务与锁屏守护；两个服务内部会按开关/状态自行决定是否常驻。 */
    private void startBackgroundServices() {
        if (pref.isWebRemoteEnabled() && !WebRemoteService.isHttpRunning()) {
            try {
                Intent intent = new Intent(this, WebRemoteService.class);
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    startForegroundService(intent);
                } else {
                    startService(intent);
                }
            } catch (Exception e) {
                Log.w(TAG, "start WebRemoteService failed", e);
            }
        }
        try {
            KeepAlive.startService(this, null);
        } catch (Exception e) {
            Log.w(TAG, "start LockService failed", e);
        }
    }

    private int currentBootCount() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            try {
                return Settings.Global.getInt(getContentResolver(),
                        Settings.Global.BOOT_COUNT, -1);
            } catch (Exception ignore) {
            }
        }
        return -1;
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        if (event == null) return;
        int type = event.getEventType();
        if (type != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
                && type != AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED) return;
        if (pref == null) {
            initializeService();
            if (pref == null) return;
        }

        // 记录前台应用，供 LockService 排除桌面/设置页时间
        CharSequence fgPkg = event.getPackageName();
        CharSequence fgCls = event.getClassName();
        pref.setForegroundApp(fgPkg == null ? null : fgPkg.toString(),
                fgCls == null ? null : fgCls.toString());
        if (fgPkg != null) trackAppUsage(fgPkg.toString());

        if (!pref.isLocked()) {
            CharSequence pkg = event.getPackageName();
            if (pkg != null && type == AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED) {
                maybeCaptureUiTitle(pkg.toString());
            }
            if (pkg != null && shouldBlockApp(pkg.toString())) {
                blockApp(pkg.toString(), false);
                return;
            }
            if (pkg != null && shouldBlockTitle(pkg.toString())) {
                blockApp(pkg.toString(), true);
                return;
            }
            return;
        }

        if (type != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return;
        CharSequence pkg = event.getPackageName();
        if (pkg == null || getPackageName().contentEquals(pkg)) return;

        // 锁屏中切到了别的应用：把答题界面拉回前台
        pullLockScreen();
    }

    private void maybeCaptureUiTitle(String pkg) {
        if (pkg == null || pkg.isEmpty()) return;
        if (isExcludedTitlePackage(pkg)) return;
        long now = System.currentTimeMillis();
        if (now - lastUiTitleScanAt < 1000L) return;
        lastUiTitleScanAt = now;
        try {
            AccessibilityNodeInfo root = getRootInActiveWindow();
            if (root == null) return;
            String[] ids = new String[]{
                    pkg + ":id/video_name",
                    pkg + ":id/video_title",
                    pkg + ":id/title",
                    pkg + ":id/program_name",
                    pkg + ":id/channel_name"
            };
            for (String id : ids) {
                List<AccessibilityNodeInfo> nodes = root.findAccessibilityNodeInfosByViewId(id);
                if (nodes == null) continue;
                for (AccessibilityNodeInfo node : nodes) {
                    String text = nodeText(node);
                    if (node.isVisibleToUser() && isLikelyTitle(text, pkg)) {
                        pref.setUiTitle(pkg, text);
                        return;
                    }
                }
            }
            String fallback = findBestVisibleText(root, 0, pkg);
            if (fallback != null && fallback.length() >= 2) {
                pref.setUiTitle(pkg, fallback);
            }
        } catch (Exception ignore) {
        }
    }

    private String findBestVisibleText(AccessibilityNodeInfo node, int depth, String pkg) {
        if (node == null || depth > 12) return null;
        if (node.isVisibleToUser()) {
            String text = nodeText(node);
            if (isLikelyTitle(text, pkg)) return text;
        }
        for (int i = 0; i < node.getChildCount(); i++) {
            String found = findBestVisibleText(node.getChild(i), depth + 1, pkg);
            if (found != null) return found;
        }
        return null;
    }

    private boolean isLikelyTitle(String text, String pkg) {
        if (text == null) return false;
        String value = text.trim();
        if (value.length() < 2 || value.length() > 120) return false;
        String compact = value.replaceAll("\\s+", "");
        if (compact.matches("^\\d{1,2}:\\d{2}$")) return false;
        if (compact.matches(".*(上午|下午|AM|PM).*\\d{1,2}:\\d{2}.*")) return false;
        if (compact.matches(".*\\d{1,2}:\\d{2}.*")) return false;
        if (compact.matches(".*\\d{4}[-/年].*")) return false;
        if (compact.matches(".*\\d{1,2}月\\d{1,2}日.*")) return false;
        if (value.matches(".*(高清|超清|蓝光|HDR|4K).*")) return false;
        if (value.equals(pkg)) return false;
        try {
            String label = getPackageManager()
                    .getApplicationLabel(getPackageManager().getApplicationInfo(pkg, 0)).toString();
            if (value.equals(label)) return false;
        } catch (Exception ignore) {
        }
        return true;
    }

    private void trackAppUsage(String pkg) {
        if (pkg == null || pkg.isEmpty() || pref == null) return;
        if (!pref.isLogEnabled()) {
            closeActiveAppLog(System.currentTimeMillis());
            return;
        }
        long now = System.currentTimeMillis();
        if (!pkg.equals(activeAppLogPkg) || (activeAppLogId == 0 && pref.isLoggedApp(pkg))) {
            closeActiveAppLog(now);
            if (pref.isLoggedApp(pkg) && !getPackageName().equals(pkg)) {
                String label;
                try {
                    PackageManager pm = getPackageManager();
                    label = pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString();
                } catch (Exception e) {
                    label = pkg;
                }
                String title = currentAppTitle(pkg);
                LogStore store = LogStore.get(this);
                activeAppLogId = store.startAppSession(pkg, label, title, now);
                activeAppLogPkg = pkg;
                activeAppLogTitle = title == null ? "" : title;
                activeTitleSegmentId = activeAppLogId > 0 && !activeAppLogTitle.isEmpty()
                        ? store.startTitleSegment(activeAppLogId, activeAppLogTitle, now) : 0;
            }
            return;
        }
        if (activeAppLogId > 0 && !pref.isLoggedApp(pkg)) {
            closeActiveAppLog(now);
            return;
        }
        if (activeAppLogId > 0) {
            String title = currentAppTitle(pkg);
            if (!title.equals(activeAppLogTitle)) {
                LogStore store = LogStore.get(this);
                if (activeTitleSegmentId > 0) {
                    store.closeTitleSegment(activeTitleSegmentId, now);
                    activeTitleSegmentId = 0;
                }
                store.updateAppTitle(activeAppLogId, title, now);
                if (!title.isEmpty()) {
                    activeTitleSegmentId = store.startTitleSegment(activeAppLogId, title, now);
                }
                activeAppLogTitle = title;
            }
        }
    }

    /** 只有未过期的 NowPlaying 标题才参与日志/拦截。 */
    private String freshNowPlayingTitle(String pkg) {
        if (pkg == null || !pkg.equals(pref.getNowPlayingPackage())) return "";
        if (!pref.isNowPlayingFresh()) return "";
        String title = pref.getNowPlayingTitle();
        return title == null ? "" : title;
    }

    private String currentAppTitle(String pkg) {
        try {
            String title = freshNowPlayingTitle(pkg);
            if ((title == null || title.trim().isEmpty())
                    && pkg.equals(pref.getUiTitlePackage())
                    && System.currentTimeMillis() - pref.getUiTitleAt() <= 15_000L
                    && NowPlayingService.isValidTitle(pref.getUiTitle())) {
                title = pref.getUiTitle();
            }
            return title == null ? "" : title.trim();
        } catch (Exception e) {
            return "";
        }
    }

    private void closeActiveAppLog(long at) {
        if (activeAppLogId > 0) {
            LogStore store = LogStore.get(this);
            if (activeTitleSegmentId > 0) {
                store.closeTitleSegment(activeTitleSegmentId, at);
            }
            store.closeAppSession(activeAppLogId, activeAppLogTitle, at);
        }
        activeAppLogId = 0;
        activeTitleSegmentId = 0;
        activeAppLogPkg = null;
        activeAppLogTitle = "";
    }

    private boolean isExcludedTitlePackage(String pkg) {
        if (pkg == null || pkg.isEmpty()) return true;
        if (getPackageName().equals(pkg)) return true;
        if (isHomeLikePackage(pkg)) return true;
        return pkg.equals("com.android.systemui")
                || pkg.equals("com.android.settings")
                || pkg.equals("com.android.tv.settings")
                || pkg.equals("com.google.android.tvlauncher")
                || pkg.equals("com.android.launcher3");
    }

    private boolean isDefaultHomePackage(String pkg) {
        try {
            Intent home = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME);
            ResolveInfo info = getPackageManager().resolveActivity(home, PackageManager.MATCH_DEFAULT_ONLY);
            return info != null && info.activityInfo != null && pkg.equals(info.activityInfo.packageName);
        } catch (Exception ignore) {
            return false;
        }
    }

    private boolean isHomeLikePackage(String pkg) {
        if (pkg == null || pkg.isEmpty()) return true;
        if (isDefaultHomePackage(pkg)) return true;
        String custom = pref == null ? "" : pref.getCustomHomePackage();
        return !custom.isEmpty() && custom.equals(pkg);
    }

    private String nodeText(AccessibilityNodeInfo node) {
        if (node == null) return "";
        CharSequence text = node.getText();
        if (text != null && text.length() > 0) return text.toString().trim();
        CharSequence desc = node.getContentDescription();
        return desc == null ? "" : desc.toString().trim();
    }

    /** 周期任务是否该跑：受限（未锁屏）或已锁屏都需要复核。 */
    private boolean shouldTick() {
        if (pref == null || !pref.isChildMode()) return false;
        return pref.isLocked() || pref.isAppBlockEnabled() || pref.isTitleBlockEnabled();
    }

    /** 锁屏态复核：顶层不是本应用就恢复锁屏覆盖层。 */
    private void verifyLockedCover() {
        if (PromptManager.isShowing()) {
            lockCoverMisses = 0;
            return;
        }
        String top = topWindowPackage();
        if (top == null || top.isEmpty() || getPackageName().equals(top)) {
            lockCoverMisses = 0;
            return;
        }
        if (++lockCoverMisses < LOCK_COVER_MISS_LIMIT) return;
        lockCoverMisses = 0;
        Log.w(TAG, "lock cover lost, restoring, top=" + top);
        try {
            LockService.restoreLockUiIfLocked(this);
        } catch (Exception e) {
            Log.w(TAG, "restore lock ui failed", e);
        }
    }

    /** 顶层窗口包名；拿不到时退回最近一次事件记录的包名。 */
    private String topWindowPackage() {
        try {
            android.view.accessibility.AccessibilityNodeInfo root = getRootInActiveWindow();
            if (root != null) {
                CharSequence pkg = root.getPackageName();
                if (pkg != null && pkg.length() > 0) return pkg.toString();
            }
        } catch (Exception ignore) {
        }
        return pref == null ? "" : pref.getForegroundPackage();
    }

    private void updateFallback() {
        guardHandler.removeCallbacks(fallbackTick);
        if (shouldTick()) {
            guardHandler.postDelayed(fallbackTick, FALLBACK_MS);
        }
    }

    private void checkCurrentForeground() {
        try {
            if (pref == null || pref.isLocked() || PromptManager.isShowing()) return;
            String pkg = pref.getForegroundPackage();
            if (pkg == null || pkg.isEmpty()) return;
            if (shouldBlockApp(pkg)) {
                blockApp(pkg, false);
            } else if (shouldBlockTitle(pkg)) {
                blockApp(pkg, true);
            }
        } catch (Exception ignore) {
        }
    }

    private boolean shouldBlockApp(String pkg) {
        if (pkg == null || pkg.isEmpty()) return false;
        if (!pref.isChildMode() || !pref.isAppBlockEnabled() || pref.isLocked()) return false;
        if (getPackageName().equals(pkg)) return false;
        if (PromptManager.isShowing()) return false;
        if (isSuppressed(pkg)) return false;
        if (!pref.isAppBlocked(pkg)) return false;
        // 默认桌面和 Web 自定义桌面都不拦截。
        if (isHomeLikePackage(pkg)) return false;
        return true;
    }

    private boolean shouldBlockTitle(String pkg) {
        if (pkg == null || pkg.isEmpty()) return false;
        if (!pref.isChildMode() || !pref.isTitleBlockEnabled() || pref.isLocked()) return false;
        if (isExcludedTitlePackage(pkg)) return false;
        if (PromptManager.isShowing()) return false;
        if (isSuppressed(pkg)) return false;
        if (!pref.isTitleBlockApp(pkg)) return false;

        String title = freshNowPlayingTitle(pkg);
        if (title == null || title.trim().isEmpty()) {
            if (pkg.equals(pref.getUiTitlePackage())
                    && System.currentTimeMillis() - pref.getUiTitleAt() <= 15_000L
                    && NowPlayingService.isValidTitle(pref.getUiTitle())) {
                title = pref.getUiTitle();
            }
        }
        if (title == null || title.trim().isEmpty()) return false;
        String lowerTitle = title.toLowerCase(java.util.Locale.ROOT);
        String keywords = pref.getTitleBlockKeywords();
        if (keywords == null || keywords.trim().isEmpty()) return false;
        long now = System.currentTimeMillis();
        if (titleBackPending) return false;
        if (pkg.equals(lastTitleBlockPkg)
                && title.equalsIgnoreCase(lastTitleBlockTitle)
                && now - lastTitleBlockAt < TITLE_BLOCK_COOLDOWN_MS) {
            return false;
        }
        for (String raw : keywords.trim().split("[\\s\\u3000]+")) {
            String keyword = raw.trim().toLowerCase(java.util.Locale.ROOT);
            if (!keyword.isEmpty() && lowerTitle.contains(keyword)) {
                matchedTitle = title;
                return true;
            }
        }
        return false;
    }

    private void blockApp(String pkg, boolean titleBlock) {
        String label;
        try {
            PackageManager pm = getPackageManager();
            label = pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString();
        } catch (Exception e) {
            label = pkg;
        }
        String message = titleBlock
                ? getString(R.string.guard_title_blocked)
                : getString(R.string.guard_app_blocked, label);

        if (titleBlock) {
            // 命中即记“未弹出”（2），真正渲染后会升级为 1
            markBlockedLogged(titleBlock, 2);
            // 关键词命中时，先让原 App 返回上一页，再显示提示。
            // 如果先显示 LockScreenActivity，Back 会作用在提示页上。
            lastTitleBlockPkg = pkg;
            lastTitleBlockTitle = matchedTitle;
            lastTitleBlockAt = System.currentTimeMillis();
            titleBackPending = true;
            try {
                performGlobalAction(GLOBAL_ACTION_BACK);
            } catch (Exception ignore) {
            }
            final String finalMessage = message;
            guardHandler.postDelayed(() -> {
                titleBackPending = false;
                PromptManager.showBlocked(this,
                        getString(R.string.lock_prompt_title_block),
                        finalMessage,
                        PromptManager.TYPE_TITLE_BLOCK,
                        pkg, activeAppLogId, activeTitleSegmentId);
            }, 250);
            return;
        }

        markBlockedLogged(false, 2);
        PromptManager.showBlocked(this,
                getString(R.string.lock_prompt_app_block),
                message,
                PromptManager.TYPE_APP_BLOCK,
                pkg, activeAppLogId, 0);
    }

    /** 记录命中（state=2）；真正弹出后会由 LockScreenActivity 升级为 1。 */
    private void markBlockedLogged(boolean titleBlock, int state) {
        try {
            LogStore store = LogStore.get(this);
            if (titleBlock) {
                store.markTitleBlocked(activeTitleSegmentId, state);
            } else {
                store.markAppBlocked(activeAppLogId, state);
            }
        } catch (Exception ignore) {
        }
    }

    private void pullLockScreen() {
        Intent intent = new Intent(this, LockScreenActivity.class);
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                | Intent.FLAG_ACTIVITY_CLEAR_TOP
                | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        try {
            startActivity(intent);
        } catch (Exception ignore) {
        }
    }

    /**
     * 供 PromptManager 调用：用无障碍服务进程拉起提示页（D-17 统一兜底）。
     * locked=true 时带完整锁屏布局，false 时只显示提示。
     */
    /** 无障碍服务实例是否真的存活（设置里勾选但实例未连上时为 false）。 */
    public static boolean isRunning() {
        return instance != null;
    }

    public static boolean requestPrompt(boolean locked) {
        GuardAccessibilityService svc = instance;
        if (svc == null) return false;
        try {
            Intent intent = new Intent(svc, LockScreenActivity.class);
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                    | Intent.FLAG_ACTIVITY_CLEAR_TOP
                    | Intent.FLAG_ACTIVITY_SINGLE_TOP);
            intent.putExtra(PromptManager.EXTRA_PROMPT, true);
            intent.putExtra(PromptManager.EXTRA_PROMPT_ONLY, !locked);
            svc.startActivity(intent);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    /**
     * 供 LockService 调用：用无障碍服务进程拉起锁屏 Activity。
     * 普通后台 Service 的 startActivity 可能被 ROM 拦截；无障碍服务通常更稳。
     */
    public static boolean requestLockScreen() {
        GuardAccessibilityService service = instance;
        if (service == null) return false;
        service.pullLockScreen();
        return true;
    }

    public static void suppressPackage(String pkg) {
        if (pkg == null || pkg.isEmpty()) return;
        suppressedPackage = pkg;
        suppressUntil = System.currentTimeMillis() + 800L;
    }

    private static boolean isSuppressed(String pkg) {
        return pkg != null && pkg.equals(suppressedPackage)
                && System.currentTimeMillis() < suppressUntil;
    }

    public static boolean goHomeGlobal() {
        GuardAccessibilityService svc = instance;
        if (svc == null) return false;
        try {
            return svc.performGlobalAction(GLOBAL_ACTION_HOME);
        } catch (Exception e) {
            return false;
        }
    }

    @Override
    public void onDestroy() {
        if (instance == this) instance = null;
        closeActiveAppLog(System.currentTimeMillis());
        try {
            unregisterReceiver(screenReceiver);
        } catch (Exception ignore) {
        }
        guardHandler.removeCallbacks(fallbackTick);
        guardHandler.removeCallbacks(deferredInitRunnable);
        if (pref != null) pref.unregisterPreferenceChangeListener(preferenceListener);
        super.onDestroy();
    }

    @Override
    public boolean onKeyEvent(KeyEvent event) {
        if (event != null
                && pref != null && pref.isLocked()
                && event.getKeyCode() == KeyEvent.KEYCODE_HOME
                && LockService.isLockUiActive()) {
            Log.i(TAG, "consume HOME while lock UI active");
            return true;
        }
        return super.onKeyEvent(event);
    }

    @Override
    public void onInterrupt() {
        // P-11：被系统中断后必须彻底回到未初始化状态，
        // 否则静态 instance 仍指向死服务、pref 仍是旧对象，再连回来会半初始化。
        Log.w(TAG, "accessibility interrupted, reset service state");
        if (instance == this) instance = null;
        closeActiveAppLog(System.currentTimeMillis());
        try {
            unregisterReceiver(screenReceiver);
        } catch (Exception ignore) {
        }
        guardHandler.removeCallbacks(fallbackTick);
        guardHandler.removeCallbacks(deferredInitRunnable);
        if (pref != null) {
            try {
                pref.unregisterPreferenceChangeListener(preferenceListener);
            } catch (Exception ignore) {
            }
            pref = null;
        }
        suppressedPackage = null;
        suppressUntil = 0;
        lastTitleBlockPkg = null;
        lastTitleBlockTitle = null;
        titleBackPending = false;
        matchedTitle = null;
    }
}
