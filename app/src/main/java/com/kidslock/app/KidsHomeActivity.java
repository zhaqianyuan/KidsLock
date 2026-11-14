package com.kidslock.app;

import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.drawable.Drawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.GridView;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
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
 */
public class KidsHomeActivity extends AppCompatActivity {

    private PrefManager pref;
    private GridView gridApps;
    private TextView tvStatus;
    private TextView tvEmpty;
    private HomeAppAdapter adapter;
    private final Handler handler = new Handler(Looper.getMainLooper());

    private final Runnable refreshRunnable = new Runnable() {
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
        setContentView(R.layout.activity_kids_home);

        gridApps = findViewById(R.id.gridHomeApps);
        tvStatus = findViewById(R.id.tvHomeStatus);
        tvEmpty = findViewById(R.id.tvHomeEmpty);
        // 焦点由 GridView 自己持有：方向键移动选中项、自动滚动，确认键打开应用
        gridApps.setOnItemClickListener((parent, view, position, id) -> {
            if (adapter != null && position >= 0 && position < adapter.getCount()) {
                openApp(adapter.getItem(position).packageName);
            }
        });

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

        findViewById(R.id.btnHomeSettings).setOnClickListener(v -> openSettings());
        findViewById(R.id.btnHomeRefresh).setOnClickListener(v -> buildAppList());
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (pref.isLocked()) {
            openLockScreen();
            return;
        }
        if (adapter == null) {
            buildAppList();
        } else {
            updateEmptyState();
        }
        handler.post(refreshRunnable);
    }

    @Override
    protected void onPause() {
        super.onPause();
        handler.removeCallbacks(refreshRunnable);
    }

    private void openLockScreen() {
        try {
            Intent intent = new Intent(this, LockScreenActivity.class);
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
            startActivity(intent);
        } catch (Exception ignore) {
        }
    }

    private void openSettings() {
        try {
            startActivity(new Intent(this, MainActivity.class));
        } catch (Exception ignore) {
        }
    }

    private void updateStatus() {
        if (tvStatus == null) return;
        String text;
        if (pref.isLocked()) {
            text = "已锁屏";
        } else if (pref.isTimerActive()) {
            long remaining = pref.getRemainingMillis();
            long sec = remaining / 1000;
            text = "自由观看中：剩余 " + (sec / 60) + " 分 " + (sec % 60) + " 秒";
        } else if (pref.isParentMode()) {
            text = "家长模式（不弹题）";
        } else {
            text = "孩子模式（待命）";
        }
        tvStatus.setText(text);
    }

    // ==================== 应用宫格 ====================

    private void buildAppList() {
        if (gridApps == null) return;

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
            CharSequence label = info.loadLabel(pm);
            Drawable icon = info.loadIcon(pm);
            items.add(new HomeApp(pkg, label == null ? pkg : label.toString(), icon));
        }
        Collections.sort(items, new Comparator<HomeApp>() {
            @Override
            public int compare(HomeApp a, HomeApp b) {
                return a.label.compareToIgnoreCase(b.label);
            }
        });

        adapter = new HomeAppAdapter(this, items);
        gridApps.setAdapter(adapter);
        updateEmptyState();
        if (!items.isEmpty()) {
            gridApps.post(new Runnable() {
                @Override
                public void run() {
                    gridApps.requestFocus();
                }
            });
        }
    }

    private void addAll(Map<String, ResolveInfo> target, List<ResolveInfo> list) {
        for (ResolveInfo info : list) {
            if (info.activityInfo == null) continue;
            String pkg = info.activityInfo.packageName;
            if (!target.containsKey(pkg)) target.put(pkg, info);
        }
    }

    private void updateEmptyState() {
        if (tvEmpty == null) return;
        boolean empty = adapter == null || adapter.getCount() == 0;
        tvEmpty.setVisibility(empty ? View.VISIBLE : View.GONE);
        gridApps.setVisibility(empty ? View.GONE : View.VISIBLE);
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

    /** 图标 + 名称宫格适配器（遥控器方向键移动焦点，确认键打开应用）。 */
    private class HomeAppAdapter extends BaseAdapter {

        private final LayoutInflater inflater;
        private final List<HomeApp> items;

        HomeAppAdapter(Context context, List<HomeApp> items) {
            this.inflater = LayoutInflater.from(context);
            this.items = items;
        }

        @Override
        public int getCount() {
            return items.size();
        }

        @Override
        public HomeApp getItem(int position) {
            return items.get(position);
        }

        @Override
        public long getItemId(int position) {
            return position;
        }

        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            View view = convertView;
            if (view == null) {
                view = inflater.inflate(R.layout.item_home_app, parent, false);
            }
            HomeApp app = items.get(position);
            ImageView icon = view.findViewById(R.id.imgAppIcon);
            TextView name = view.findViewById(R.id.tvAppName);
            if (app.icon != null) {
                icon.setImageDrawable(app.icon);
            } else {
                icon.setImageDrawable(getPackageManager().getDefaultActivityIcon());
            }
            name.setText(app.label);
            return view;
        }
    }
}
