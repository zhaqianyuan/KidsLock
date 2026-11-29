package com.kidslock.app;

import android.app.AlertDialog;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.content.res.Configuration;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.GridView;
import android.widget.ImageView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 独立的应用选择页：设置页进入后选择受限应用。
 * 页面内只维护工作副本，点“完成”才写入；返回则询问是否放弃。
 */
public class AppPickerActivity extends AppCompatActivity {
    public static final String EXTRA_FROM_SETTINGS = "from_settings";
    public static final String EXTRA_MODE = "mode";
    public static final String MODE_BLOCKED = "blocked";
    public static final String MODE_DESKTOP = "desktop";
    public static final String MODE_TITLE = "title";
    public static final String MODE_INTERVAL = "interval";
    public static final String EXTRA_IDLE_TIMEOUT = "idle_timeout";
    private static final long IDLE_TIMEOUT_MS = 30_000L;

    private PrefManager pref;
    private GridView grid;
    private final List<AppEntry> apps = new ArrayList<>();
    private Set<String> selected = new HashSet<>();
    private Set<String> initialSelected = new HashSet<>();
    private String mode = MODE_BLOCKED;
    private AppGridAdapter adapter;
    private View lastSelectedView;
    private final Handler idleHandler = new Handler(Looper.getMainLooper());
    private final Runnable idleTimeout = new Runnable() {
        @Override
        public void run() {
            Intent result = new Intent();
            result.putExtra(EXTRA_IDLE_TIMEOUT, true);
            setResult(RESULT_CANCELED, result);
            finish();
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (!getIntent().getBooleanExtra(EXTRA_FROM_SETTINGS, false)) {
            finish();
            return;
        }
        pref = new PrefManager(this);
        mode = getIntent().getStringExtra(EXTRA_MODE);
        if (!MODE_DESKTOP.equals(mode) && !MODE_TITLE.equals(mode)
                && !MODE_INTERVAL.equals(mode)) {
            mode = MODE_BLOCKED;
        }
        setContentView(R.layout.activity_app_picker);
        TextView pickerTitle = findViewById(R.id.tvPickerTitle);
        if (pickerTitle != null) {
            if (MODE_DESKTOP.equals(mode)) {
                pickerTitle.setText(R.string.picker_title_desktop);
            } else if (MODE_TITLE.equals(mode)) {
                pickerTitle.setText(R.string.picker_title_title);
            } else if (MODE_INTERVAL.equals(mode)) {
                pickerTitle.setText(R.string.picker_title_interval);
            } else {
                pickerTitle.setText(R.string.picker_title_blocked);
            }
        }
        grid = findViewById(R.id.gridApps);
        // 应用列表在主线程查两次 queryIntentActivities + 取图标会卡首帧：放后台加载（复审 R-19）
        loadAppsAsync();
    }

    private void loadAppsAsync() {
        new Thread(() -> {
            final List<AppEntry> loaded = queryApps();
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                initGrid(loaded);
            });
        }, "app-picker-load").start();
    }

    private void initGrid(List<AppEntry> loaded) {
        apps.clear();
        apps.addAll(loaded);
        if (MODE_DESKTOP.equals(mode)) {
            if (pref.isAppFilterConfigured()) selected = new HashSet<>(pref.getAppFilter());
            else for (AppEntry entry : apps) selected.add(entry.pkg);
        } else if (MODE_TITLE.equals(mode)) {
            selected = new HashSet<>(pref.getTitleBlockApps());
        } else if (MODE_INTERVAL.equals(mode)) {
            selected = new HashSet<>(pref.getIntervalLockWhitelist());
        } else {
            selected = new HashSet<>(pref.getBlockedApps());
        }
        initialSelected = new HashSet<>(selected);
        applyColumns();
        adapter = new AppGridAdapter();
        grid.setAdapter(adapter);
        grid.setClipToPadding(false);
        grid.setOverScrollMode(View.OVER_SCROLL_NEVER);
        grid.setOnItemClickListener((parent, view, position, id) -> {
            AppEntry entry = apps.get(position);
            if (selected.contains(entry.pkg)) selected.remove(entry.pkg);
            else selected.add(entry.pkg);
            adapter.notifyDataSetChanged();
        });
        grid.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                if (lastSelectedView != null) {
                    lastSelectedView.setActivated(false);
                    lastSelectedView.setScaleX(1f);
                    lastSelectedView.setScaleY(1f);
                }
                lastSelectedView = view;
                if (view != null) {
                    view.setActivated(true);
                    view.setScaleX(1.04f);
                    view.setScaleY(1.04f);
                }
            }

            @Override
            public void onNothingSelected(AdapterView<?> parent) {
                if (lastSelectedView != null) {
                    lastSelectedView.setActivated(false);
                    lastSelectedView.setScaleX(1f);
                    lastSelectedView.setScaleY(1f);
                }
                lastSelectedView = null;
            }
        });

        Button all = findViewById(R.id.btnPickAll);
        Button none = findViewById(R.id.btnPickNone);
        Button done = findViewById(R.id.btnPickDone);
        Button donePortrait = findViewById(R.id.btnPickDonePortrait);
        applyActionLayout(done, donePortrait);
        all.setOnClickListener(v -> {
            selected.clear();
            for (AppEntry entry : apps) selected.add(entry.pkg);
            adapter.notifyDataSetChanged();
        });
        none.setOnClickListener(v -> {
            selected.clear();
            adapter.notifyDataSetChanged();
        });
        View.OnClickListener save = v -> {
            if (MODE_DESKTOP.equals(mode)) {
                pref.setAppFilter(new HashSet<>(selected));
            } else if (MODE_TITLE.equals(mode)) {
                pref.setTitleBlockApps(new HashSet<>(selected));
            } else if (MODE_INTERVAL.equals(mode)) {
                pref.setIntervalLockWhitelist(new HashSet<>(selected));
            } else {
                pref.setBlockedApps(new HashSet<>(selected));
            }
            setResult(RESULT_OK);
            finish();
        };
        done.setOnClickListener(save);
        donePortrait.setOnClickListener(save);
        all.requestFocus();
        resetIdleTimer();
    }

    private void applyActionLayout(Button doneLandscape, Button donePortrait) {
        if (doneLandscape == null || donePortrait == null) return;
        boolean portrait = getResources().getConfiguration().orientation
                == Configuration.ORIENTATION_PORTRAIT;
        doneLandscape.setVisibility(portrait ? View.GONE : View.VISIBLE);
        donePortrait.setVisibility(portrait ? View.VISIBLE : View.GONE);
    }

    @Override
    public void onUserInteraction() {
        super.onUserInteraction();
        resetIdleTimer();
    }

    private void resetIdleTimer() {
        idleHandler.removeCallbacks(idleTimeout);
        idleHandler.postDelayed(idleTimeout, IDLE_TIMEOUT_MS);
    }

    @Override
    protected void onDestroy() {
        idleHandler.removeCallbacks(idleTimeout);
        super.onDestroy();
    }

    private List<AppEntry> queryApps() {
        List<AppEntry> result = new ArrayList<>();
        Map<String, ResolveInfo> unique = new LinkedHashMap<>();
        String[] categories = new String[]{
                Intent.CATEGORY_LEANBACK_LAUNCHER,
                Intent.CATEGORY_LAUNCHER
        };
        PackageManager pm = getPackageManager();
        for (String category : categories) {
            try {
                Intent intent = new Intent(Intent.ACTION_MAIN).addCategory(category);
                for (ResolveInfo info : pm.queryIntentActivities(intent, 0)) {
                    if (info.activityInfo == null) continue;
                    String pkg = info.activityInfo.packageName;
                    if (getPackageName().equals(pkg) || isDefaultHomePackage(pkg)) continue;
                    if (!unique.containsKey(pkg)) unique.put(pkg, info);
                }
            } catch (Exception ignore) {
            }
        }
        for (ResolveInfo info : unique.values()) {
            String pkg = info.activityInfo.packageName;
            String label;
            try {
                label = pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString();
            } catch (Exception e) {
                label = pkg;
            }
            result.add(new AppEntry(pkg, label));
        }
        Collections.sort(result, new Comparator<AppEntry>() {
            @Override
            public int compare(AppEntry a, AppEntry b) {
                return a.label.compareToIgnoreCase(b.label);
            }
        });
        return result;
    }

    private void applyColumns() {
        if (grid == null) return;
        int available = getResources().getDisplayMetrics().widthPixels - dp(32);
        int columns = Math.max(4, available / dp(100));
        boolean portrait = getResources().getConfiguration().orientation
                == Configuration.ORIENTATION_PORTRAIT;
        columns = Math.min(columns, portrait ? 8 : 12);
        grid.setNumColumns(columns);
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

    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        applyColumns();
        applyActionLayout(findViewById(R.id.btnPickDone),
                findViewById(R.id.btnPickDonePortrait));
    }

    @Override
    public void onBackPressed() {
        if (selected.equals(initialSelected)) {
            finish();
            return;
        }
        new AlertDialog.Builder(this)
                .setTitle(R.string.picker_discard_title)
                .setMessage(R.string.picker_discard_message)
                .setPositiveButton(R.string.picker_discard_confirm, (dialog, which) -> finish())
                .setNegativeButton(R.string.picker_discard_keep, null)
                .show();
    }

    private int dp(int value) {
        return (int) (value * getResources().getDisplayMetrics().density + 0.5f);
    }

    private void toast(String text) {
        Toast.makeText(this, text, Toast.LENGTH_SHORT).show();
    }

    private static final class AppEntry {
        final String pkg;
        final String label;

        AppEntry(String pkg, String label) {
            this.pkg = pkg;
            this.label = label;
        }
    }

    private final class AppGridAdapter extends BaseAdapter {
        private final LayoutInflater inflater = LayoutInflater.from(AppPickerActivity.this);

        @Override
        public int getCount() {
            return apps.size();
        }

        @Override
        public Object getItem(int position) {
            return apps.get(position);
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
            AppEntry entry = apps.get(position);
            ImageView icon = tile.findViewById(R.id.imgFilterIcon);
            TextView name = tile.findViewById(R.id.tvFilterName);
            TextView check = tile.findViewById(R.id.tvFilterCheck);
            try {
                icon.setImageDrawable(getPackageManager().getApplicationIcon(entry.pkg));
            } catch (Exception ignore) {
            }
            name.setText(entry.label);
            if (check != null) check.setVisibility(View.GONE);
            boolean isSelected = selected.contains(entry.pkg);
            tile.setBackgroundResource(isSelected
                    ? R.drawable.app_picker_selected_bg
                    : R.drawable.app_picker_item_bg);
            tile.setSelected(isSelected);
            tile.setFocusable(false);
            tile.setClickable(false);
            return tile;
        }
    }
}
