package com.kidslock.app;

import android.accessibilityservice.AccessibilityService;
import android.content.Intent;
import android.view.accessibility.AccessibilityEvent;

/**
 * 锁屏守护（无障碍）：锁屏状态下，一旦检测到前台切到其他应用（桌面、设置等），
 * 立即把答题界面拉回前台，作为悬浮窗之外的又一道防绕过措施。
 *
 * 需在系统里开启无障碍服务；电视设置没有入口时可用 adb：
 *   adb shell settings put secure enabled_accessibility_services com.kidslock.app/.GuardAccessibilityService
 *   adb shell settings put secure accessibility_enabled 1
 */
public class GuardAccessibilityService extends AccessibilityService {

    private PrefManager pref;

    @Override
    protected void onServiceConnected() {
        super.onServiceConnected();
        pref = new PrefManager(this);
        // 无障碍服务被系统绑定：应用获得后台启动 Activity 的豁免。
        // 如果此刻处于锁屏状态（例如开机后刚连上），立刻把答题界面拉起来。
        if (pref.isLocked()) {
            pullLockScreen();
        }
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        if (event == null) return;
        if (event.getEventType() != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return;
        if (pref == null) pref = new PrefManager(this);
        if (!pref.isLocked()) return;

        CharSequence pkg = event.getPackageName();
        if (pkg == null || getPackageName().contentEquals(pkg)) return;

        // 锁屏中切到了别的应用：把答题界面拉回前台
        pullLockScreen();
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

    @Override
    public void onInterrupt() {
    }
}
