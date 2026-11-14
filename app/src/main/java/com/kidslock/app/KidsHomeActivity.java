package com.kidslock.app;

import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

/**
 * 可选的「电视桌面」。
 *
 * 把本应用设为默认桌面后，开机时系统会直接启动这个界面 —— 不依赖
 * BOOT_COMPLETED 广播（部分电视盒子会拦截），也不需要悬浮窗权限（桌面本身就是前台界面，
 * 拉起答题界面不会被后台启动限制拦截）。
 *
 * 未锁屏时显示已安装应用列表，孩子可以正常打开电视应用；
 * 孩子模式 + 开机自动锁屏时，进入这里会立即进入答题锁屏。
 */
public class KidsHomeActivity extends AppCompatActivity {

    private PrefManager pref;
    private LinearLayout appList;
    private TextView tvStatus;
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

        appList = findViewById(R.id.layoutHomeApps);
        tvStatus = findViewById(R.id.tvHomeStatus);

        // 桌面随开机启动时，用 wall clock 重建单调时钟基准（没有开机广播也能对齐）
        pref.rebaseTimerElapsed();

        // 作为默认桌面：开机第一次进入这里就完成「开机自启」，
        // 不依赖开机广播，也不需要悬浮窗。
        if (pref.isChildMode() && pref.isAutoStart()
                && !pref.isLocked() && !pref.isTimerActive()) {
            pref.setLocked(true);
            pref.setHomeAliasEnabled(this, true);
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
        buildAppList();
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

    private void buildAppList() {
        if (appList == null) return;
        appList.removeAllViews();

        List<ResolveInfo> apps = queryApps(Intent.CATEGORY_LEANBACK_LAUNCHER);
        if (apps.isEmpty()) {
            apps = queryApps(Intent.CATEGORY_LAUNCHER);
        }

        final PackageManager pm = getPackageManager();
        List<ResolveInfo> sorted = new ArrayList<>(apps);
        Collections.sort(sorted, new Comparator<ResolveInfo>() {
            @Override
            public int compare(ResolveInfo a, ResolveInfo b) {
                return String.valueOf(a.loadLabel(pm)).compareToIgnoreCase(String.valueOf(b.loadLabel(pm)));
            }
        });

        for (ResolveInfo info : sorted) {
            final String pkg = info.activityInfo.packageName;
            if (pkg.equals(getPackageName())) continue;
            Button button = new Button(this);
            button.setText(info.loadLabel(pm));
            button.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 18);
            button.setBackgroundResource(R.drawable.btn_settings_bg);
            button.setTextColor(getResources().getColor(R.color.btn_text));
            button.setFocusable(true);
            button.setClickable(true);
            button.setMinHeight(dp(56));
            button.setOnClickListener(v -> openApp(pkg));

            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT);
            lp.bottomMargin = dp(6);
            appList.addView(button, lp);
        }

        if (appList.getChildCount() == 0) {
            TextView empty = new TextView(this);
            empty.setText("没有找到可启动的电视应用");
            empty.setTextColor(getResources().getColor(R.color.text_secondary));
            empty.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 18);
            appList.addView(empty);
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
        }
    }

    @Override
    public void onBackPressed() {
        // 作为桌面时，返回键不退出，避免孩子误触回到空白
    }

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density);
    }
}
