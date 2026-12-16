package com.kidslock.app;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.os.Bundle;
import android.util.Log;
import android.os.Handler;
import android.os.Looper;
import android.os.UserManager;
import android.view.KeyEvent;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 可选的「电视桌面」。
 *
 * 把本应用设为默认桌面后，开机时系统会直接启动这个界面 —— 不依赖
 * BOOT_COMPLETED 广播（部分电视盒子会拦截），也不需要悬浮窗权限（桌面本身就是前台界面，
 * 拉起答题界面不会被后台启动限制拦截）。
 *
 * 未锁屏时以「图标 + 名称」宫格显示已安装的电视应用；
 * 孩子模式 + 开机自动锁屏时，进入这里会立即进入答题锁屏。
 *
 * 宫格用 ScrollView + 手动滚动：每个格子自己持有焦点，焦点移动时把格子滚到可见区域。
 * （不用 GridView：GridView 在子项获焦时不滚动，遥控器体验不可靠。）
 */
public class KidsHomeActivity extends AppCompatActivity {
    private static final String TAG = "KidsHome";

    private static final int COLUMNS = 6;

    private PrefManager pref;
    private boolean initialized;
    private ScrollView scrollApps;
    private LinearLayout rowsContainer;
    private TextView tvStatus;
    private TextView tvEmpty;
    /** 桌面「主动答题 / 答题挑战」入口；文案随今日是否开启挑战切换。 */
    private Button btnHomePractice;
    /** 当前已渲染的格子，用于判断是否为空和首次聚焦。 */
    private final List<View> tiles = new ArrayList<>();
    /** 当前显示的应用（已筛选、已排序），调整顺序时直接重排这份列表。 */
    private List<HomeApp> displayedApps = new ArrayList<>();
    /** 调整顺序模式：菜单键进入，方向键移动，OK/菜单确认。 */
    private boolean adjustMode;
    private String adjustingPkg;
    private String focusedPkg;
    private String pendingFocusPkg;
    /** 长按确认键进入调整模式时，吞掉松手那一次确认键，避免刚进入就退出。 */
    private boolean swallowNextCenterUp;
    private final Handler handler = new Handler(Looper.getMainLooper());
    /** 桌面应用列表变化（Web/设置保存后）立即重建，无需退出再进桌面。 */
    private boolean appsReceiverRegistered;
    private final BroadcastReceiver appsChangedReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (pref == null || isFinishing() || adjustMode) return;
            if (pref.isLocked()) return;
            buildAppList();
        }
    };

    private final Runnable refreshRunnable = new Runnable() {
        @Override
        public void run() {
            updateStatus();
            handler.postDelayed(this, 1000);
        }
    };

    /**
     * 锁屏时延迟一点再拉起答题界面。
     * 开机时 Home 还没稳定就立刻切 Activity，部分电视 ROM 会认为桌面启动失败，
     * 从而弹出「选择主界面应用」；延迟后 Home 已完全显示，切换更稳。
     */
    private final Runnable lockLaunchRunnable = new Runnable() {
        @Override
        public void run() {
            if (pref != null && pref.isLocked() && pref.isChildMode() && !isFinishing()) {
                openLockScreen();
            }
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_kids_home);

        scrollApps = findViewById(R.id.scrollHomeApps);
        rowsContainer = findViewById(R.id.layoutHomeRows);
        tvStatus = findViewById(R.id.tvHomeStatus);
        tvEmpty = findViewById(R.id.tvHomeEmpty);

        if (isUserLocked()) {
            // 设备刚开机、用户还没解锁（FBE）：此时读不到 credential 加密的 SharedPreferences。
            // 先显示「正在启动」，解锁后再初始化；否则 Activity 崩溃会被系统当成桌面不可用，
            // 从而弹「选择主界面应用」。
            tvStatus.setText(R.string.home_boot_loading);
            handler.postDelayed(unlockPollRunnable, 500);
            return;
        }
        initAfterUnlock();
    }

    /** 解锁前每 500ms 检查一次，解锁后初始化桌面。 */
    private final Runnable unlockPollRunnable = new Runnable() {
        @Override
        public void run() {
            if (!isUserLocked()) {
                initAfterUnlock();
            } else {
                handler.postDelayed(this, 500);
            }
        }
    };

    private void initAfterUnlock() {
        if (initialized) return;
        initialized = true;
        pref = new PrefManager(this);
        if (!appsReceiverRegistered) {
            ContextCompat.registerReceiver(this, appsChangedReceiver,
                    new IntentFilter(PrefManager.ACTION_DESKTOP_APPS_CHANGED),
                    ContextCompat.RECEIVER_NOT_EXPORTED);
            appsReceiverRegistered = true;
        }

        // 桌面随开机启动时，用 wall clock 重建单调时钟基准（没有开机广播也能对齐）
        pref.rebaseTimerElapsed();

        // 作为默认桌面：开机第一次进入这里就完成「开机自启」，
        // 不依赖开机广播，也不需要悬浮窗。
        if (pref.isChildMode() && pref.isAutoStart()
                && !pref.isLocked() && !pref.isTimerActive()) {
            pref.setLocked(true);
            pref.stopTimer();
            KeepAlive.startService(this, null);
        }

        // 进程被系统强制停止后，桌面会重新拉起本 Activity：
        // 这里补启 Web 服务与锁屏守护，避免网页打不开、到点不锁屏。
        ensureServices();

        btnHomePractice = findViewById(R.id.btnHomePractice);
        btnHomePractice.setOnClickListener(v -> openPractice());
        findViewById(R.id.btnHomeSettings).setOnClickListener(v -> openSettings());

        if (pref.isLocked() && pref.isChildMode()) {
            handler.removeCallbacks(lockLaunchRunnable);
            handler.postDelayed(lockLaunchRunnable, 2000);
        } else {
            buildAppList();
            handler.post(refreshRunnable);
        }
    }

    /**
     * 兜底恢复：系统强制停止/清理进程后，桌面重新启动时补启 Web 服务与锁屏守护；
     * 如果自由观看时间已到，立即补一次锁屏，避免一直停留在桌面。
     */
    private void ensureServices() {
        if (pref == null) return;
        if (pref.isWebRemoteEnabled()) {
            startWebService();
        }
        if (!pref.isChildMode()) return;
        if (pref.isLocked()) {
            KeepAlive.startService(this, null);
        } else if (pref.isTimerActive()) {
            if (pref.getRemainingMillis() <= 0) {
                pref.setLocked(true);
                pref.setHomeAliasEnabled(this, true);
                pref.stopTimer();
            }
            KeepAlive.startService(this, null);
        }
    }

    private void startWebService() {
        try {
            Intent intent = new Intent(this, WebRemoteService.class);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                startForegroundService(intent);
            } else {
                startService(intent);
            }
        } catch (Exception ignore) {
            Log.w(TAG, "KidsHome action failed", ignore);
        }
    }

    /** 设备是否还没解锁（FBE）。 */
    private boolean isUserLocked() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N) return false;
        try {
            UserManager um = (UserManager) getSystemService(Context.USER_SERVICE);
            return um != null && !um.isUserUnlocked();
        } catch (Exception e) {
            return false;
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (!initialized) return;
        ensureServices();
        if (pref.isLocked() && pref.isChildMode()) {
            // 不要立刻切换 Activity，等桌面稳定后再进答题页（见 lockLaunchRunnable）
            handler.removeCallbacks(lockLaunchRunnable);
            handler.postDelayed(lockLaunchRunnable, 2000);
            return;
        }
        // 每次回到桌面都重建列表：设置里改了「应用列表筛选」后无需手动刷新
        buildAppList();
        handler.post(refreshRunnable);
    }

    @Override
    protected void onPause() {
        super.onPause();
        handler.removeCallbacks(refreshRunnable);
        handler.removeCallbacks(lockLaunchRunnable);
        if (adjustMode) exitAdjust();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        handler.removeCallbacks(unlockPollRunnable);
        if (appsReceiverRegistered) {
            try {
                unregisterReceiver(appsChangedReceiver);
            } catch (Exception ignore) {
            }
            appsReceiverRegistered = false;
        }
    }

    // ==================== 调整应用顺序（菜单键） ====================

    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        int keyCode = event.getKeyCode();
        if (adjustMode) {
            if (keyCode == KeyEvent.KEYCODE_MENU) {
                if (event.getAction() == KeyEvent.ACTION_UP) exitAdjust();
                return true;
            }
            if (keyCode == KeyEvent.KEYCODE_DPAD_CENTER
                    || keyCode == KeyEvent.KEYCODE_ENTER
                    || keyCode == KeyEvent.KEYCODE_NUMPAD_ENTER) {
                if (event.getAction() == KeyEvent.ACTION_UP) {
                    if (swallowNextCenterUp) {
                        swallowNextCenterUp = false;
                    } else {
                        exitAdjust();
                    }
                }
                return true;
            }
            if (keyCode == KeyEvent.KEYCODE_BACK) {
                if (event.getAction() == KeyEvent.ACTION_UP) exitAdjust();
                return true;
            }
            if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT) {
                if (event.getAction() == KeyEvent.ACTION_DOWN) moveAdjusting(-1);
                return true;
            }
            if (keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) {
                if (event.getAction() == KeyEvent.ACTION_DOWN) moveAdjusting(1);
                return true;
            }
            if (keyCode == KeyEvent.KEYCODE_DPAD_UP) {
                if (event.getAction() == KeyEvent.ACTION_DOWN) moveAdjusting(-COLUMNS);
                return true;
            }
            if (keyCode == KeyEvent.KEYCODE_DPAD_DOWN) {
                if (event.getAction() == KeyEvent.ACTION_DOWN) moveAdjusting(COLUMNS);
                return true;
            }
            return super.dispatchKeyEvent(event);
        }

        if (keyCode == KeyEvent.KEYCODE_MENU && event.getAction() == KeyEvent.ACTION_UP) {
            View focus = getCurrentFocus();
            if (focus != null && focus.getTag() instanceof String) {
                startAdjust((String) focus.getTag());
                return true;
            }
        }
        return super.dispatchKeyEvent(event);
    }

    private void startAdjust(String pkg) {
        if (pkg == null || pref == null || pref.isLocked()) return;
        adjustMode = true;
        adjustingPkg = pkg;
        updateStatus();
    }

    private void exitAdjust() {
        if (!adjustMode) return;
        adjustMode = false;
        adjustingPkg = null;
        updateStatus();
    }

    private void moveAdjusting(int delta) {
        if (adjustingPkg == null || displayedApps.isEmpty()) return;
        int from = -1;
        for (int i = 0; i < displayedApps.size(); i++) {
            if (adjustingPkg.equals(displayedApps.get(i).packageName)) {
                from = i;
                break;
            }
        }
        if (from < 0) return;
        int to = Math.max(0, Math.min(displayedApps.size() - 1, from + delta));
        if (to == from) return;

        // 只交换数据并重绑这两个格子，不重建整个宫格：
        // 否则每次移动都会短暂丢失焦点（家长设置按钮闪一下、按键丢失）。
        Collections.swap(displayedApps, from, to);
        bindTile(tiles.get(from), displayedApps.get(from));
        bindTile(tiles.get(to), displayedApps.get(to));

        // 保存顺序：当前显示顺序在前，未显示的应用按原顺序附后
        List<String> newOrder = new ArrayList<>();
        for (HomeApp app : displayedApps) newOrder.add(app.packageName);
        for (String p : pref.getAppOrder()) {
            if (!newOrder.contains(p)) newOrder.add(p);
        }
        pref.setAppOrder(newOrder);

        View target = tiles.get(to);
        target.post(() -> target.requestFocus());
        updateStatus();
    }

    private void openLockScreen() {
        try {
            Intent intent = new Intent(this, LockScreenActivity.class);
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
            startActivity(intent);
        } catch (Exception ignore) {
            Log.w(TAG, "KidsHome action failed", ignore);
        }
    }

    private void openSettings() {
        try {
            startActivity(new Intent(this, MainActivity.class));
        } catch (Exception ignore) {
            Log.w(TAG, "KidsHome action failed", ignore);
        }
    }

    /** 主动答题：进入答题界面练习，答题期间暂停锁屏计时。 */
    private void openPractice() {
        if (pref == null) return;
        if (pref.isLocked()) {
            openLockScreen();
            return;
        }
        try {
            Intent intent = new Intent(this, LockScreenActivity.class);
            intent.putExtra(LockScreenActivity.EXTRA_PRACTICE, true);
            startActivity(intent);
        } catch (Exception ignore) {
            Log.w(TAG, "KidsHome action failed", ignore);
        }
    }

    private void updateStatus() {
        if (tvStatus == null) return;
        // 今日开启答题挑战：入口文案改成「答题挑战」（D-40）
        if (btnHomePractice != null && pref != null) {
            btnHomePractice.setText(pref.isChallengeEnabledToday()
                    ? R.string.home_practice_challenge : R.string.home_practice);
        }
        if (adjustMode && adjustingPkg != null) {
            String label = "";
            for (HomeApp app : displayedApps) {
                if (app.packageName.equals(adjustingPkg)) {
                    label = app.label;
                    break;
                }
            }
            tvStatus.setText(getString(R.string.home_move_hint, label));
            return;
        }
        String text;
        if (pref.isLocked()) {
            text = getString(R.string.status_locked);
        } else if (pref.isTimerActive()) {
            long remaining = pref.getRemainingMillis();
            long sec = remaining / 1000;
            text = getString(R.string.home_status_free, sec / 60, sec % 60);
        } else if (pref.isParentMode()) {
            text = getString(R.string.mode_parent);
        } else {
            text = getString(R.string.home_status_child_idle);
        }
        tvStatus.setText(text);
    }

    // ==================== 应用宫格 ====================

    private void buildAppList() {
        if (rowsContainer == null) return;

        PackageManager pm = getPackageManager();
        // 合并 LEANBACK + LAUNCHER 两类入口，同一应用只保留一个
        Map<String, ResolveInfo> unique = new LinkedHashMap<>();
        addAll(unique, queryApps(Intent.CATEGORY_LEANBACK_LAUNCHER));
        addAll(unique, queryApps(Intent.CATEGORY_LAUNCHER));

        List<HomeApp> items = new ArrayList<>();
        for (ResolveInfo info : unique.values()) {
            if (info.activityInfo == null) continue;
            String pkg = info.activityInfo.packageName;
            if (pkg.equals(getPackageName())) continue;
            // 设置里配置了应用列表筛选时，只显示被选中的应用
            if (!pref.isAppVisible(pkg)) continue;
            CharSequence label = info.loadLabel(pm);
            Drawable icon = info.loadIcon(pm);
            items.add(new HomeApp(pkg, label == null ? pkg : label.toString(), icon));
        }
        // 按设置里保存的自定义顺序排列；未列出的按名称排在后面
        final Map<String, Integer> orderIndex = new HashMap<>();
        List<String> order = pref.getAppOrder();
        for (int i = 0; i < order.size(); i++) orderIndex.put(order.get(i), i);
        Collections.sort(items, new Comparator<HomeApp>() {
            @Override
            public int compare(HomeApp a, HomeApp b) {
                Integer ia = orderIndex.get(a.packageName);
                Integer ib = orderIndex.get(b.packageName);
                if (ia != null && ib != null) return ia - ib;
                if (ia != null) return -1;
                if (ib != null) return 1;
                return a.label.compareToIgnoreCase(b.label);
            }
        });

        displayedApps = items;
        renderGrid(items);
    }

    private void renderGrid(List<HomeApp> items) {
        rowsContainer.removeAllViews();
        tiles.clear();

        LayoutInflater inflater = LayoutInflater.from(this);
        LinearLayout row = null;
        for (int i = 0; i < items.size(); i++) {
            if (i % COLUMNS == 0) {
                row = new LinearLayout(this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(android.view.Gravity.CENTER);
                LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT);
                rowLp.bottomMargin = dp(4);
                rowsContainer.addView(row, rowLp);
            }

            final HomeApp app = items.get(i);
            View tile = inflater.inflate(R.layout.item_home_app, row, false);
            bindTile(tile, app);

            LinearLayout.LayoutParams tileLp = new LinearLayout.LayoutParams(
                    0,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    1f);
            int margin = dp(6);
            tileLp.setMargins(margin, margin, margin, margin);
            row.addView(tile, tileLp);
            tiles.add(tile);
        }

        // 最后一行不足 6 个时补透明占位，保证每列宽度一致（否则会被拉宽）
        if (row != null && !items.isEmpty()) {
            int remainder = items.size() % COLUMNS;
            if (remainder != 0) {
                for (int k = 0; k < COLUMNS - remainder; k++) {
                    View spacer = new View(this);
                    row.addView(spacer, new LinearLayout.LayoutParams(0, 1, 1f));
                }
            }
        }

        updateEmptyState();

        if (!tiles.isEmpty()) {
            final View first = tiles.get(0);
            scrollApps.post(new Runnable() {
                @Override
                public void run() {
                    View target = first;
                    if (pendingFocusPkg != null) {
                        for (View tile : tiles) {
                            if (pendingFocusPkg.equals(tile.getTag())) {
                                target = tile;
                                break;
                            }
                        }
                    }
                    pendingFocusPkg = null;
                    target.requestFocus();
                }
            });
        }
    }

    /** 把应用数据绑定到格子上（首次创建和调整顺序后复用，不重建 View）。 */
    private void bindTile(View tile, final HomeApp app) {
        ImageView icon = tile.findViewById(R.id.imgAppIcon);
        TextView name = tile.findViewById(R.id.tvAppName);
        if (app.icon != null) {
            icon.setImageDrawable(app.icon);
        } else {
            icon.setImageDrawable(getPackageManager().getDefaultActivityIcon());
        }
        name.setText(app.label);
        tile.setTag(app.packageName);
        tile.setOnClickListener(v -> openApp(app.packageName));
        tile.setOnLongClickListener(v -> {
            swallowNextCenterUp = true;
            startAdjust(app.packageName);
            return true;
        });
        tile.setOnFocusChangeListener((v, hasFocus) -> {
            if (hasFocus) {
                focusedPkg = app.packageName;
                scrollTileIntoView(v);
            }
        });
    }

    /** 焦点移动到某个格子时，把它滚动到可视区域中间，避免焦点跑到屏幕外。 */
    private void scrollTileIntoView(final View tile) {
        if (scrollApps == null) return;
        scrollApps.post(new Runnable() {
            @Override
            public void run() {
                int[] tilePos = new int[2];
                int[] scrollPos = new int[2];
                tile.getLocationInWindow(tilePos);
                scrollApps.getLocationInWindow(scrollPos);
                int tileTopInContent = tilePos[1] - scrollPos[1] + scrollApps.getScrollY();
                int target = tileTopInContent - scrollApps.getHeight() / 2 + tile.getHeight() / 2;
                scrollApps.smoothScrollTo(0, Math.max(0, target));
            }
        });
    }

    private void updateEmptyState() {
        if (tvEmpty == null) return;
        boolean empty = tiles.isEmpty();
        tvEmpty.setVisibility(empty ? View.VISIBLE : View.GONE);
        scrollApps.setVisibility(empty ? View.GONE : View.VISIBLE);
    }

    private void addAll(Map<String, ResolveInfo> target, List<ResolveInfo> list) {
        for (ResolveInfo info : list) {
            if (info.activityInfo == null) continue;
            String pkg = info.activityInfo.packageName;
            if (!target.containsKey(pkg)) target.put(pkg, info);
        }
    }

    private List<ResolveInfo> queryApps(String category) {
        Intent intent = new Intent(Intent.ACTION_MAIN).addCategory(category);
        try {
            return getPackageManager().queryIntentActivities(intent, 0);
        } catch (Exception e) {
            return new ArrayList<>();
        }
    }

    private void openApp(String pkg) {
        if (pref.isLocked()) {
            openLockScreen();
            return;
        }
        try {
            Intent launch = getPackageManager().getLaunchIntentForPackage(pkg);
            if (launch != null) {
                launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                startActivity(launch);
            }
        } catch (Exception ignore) {
            Log.w(TAG, "KidsHome action failed", ignore);
        }
    }

    @Override
    public void onBackPressed() {
        // 作为桌面时，返回键不退出，避免孩子误触回到空白
    }

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density);
    }

    /** 一个桌面图标项。 */
    private static class HomeApp {
        final String packageName;
        final String label;
        final Drawable icon;

        HomeApp(String packageName, String label, Drawable icon) {
            this.packageName = packageName;
            this.label = label;
            this.icon = icon;
        }
    }
}
