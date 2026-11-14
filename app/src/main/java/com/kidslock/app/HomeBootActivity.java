package com.kidslock.app;

import android.app.Activity;
import android.content.Intent;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.UserManager;

/**
 * 默认桌面的「直接启动」入口（directBootAware）。
 *
 * 开机时用户还没解锁（FBE），此时读不到 credential 加密存储，
 * 普通桌面 Activity 会被系统判定为「启动失败」并弹「选择主界面应用」。
 * 这里只负责显示「正在启动…」，等用户解锁后再进入真正的桌面 KidsHomeActivity。
 */
public class HomeBootActivity extends Activity {

    private final Handler handler = new Handler(Looper.getMainLooper());
    private boolean launched;

    private final Runnable pollRunnable = new Runnable() {
        @Override
        public void run() {
            if (isUserLocked()) {
                handler.postDelayed(this, 300);
            } else {
                launchHome();
            }
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_home_boot);
        if (isUserLocked()) {
            handler.postDelayed(pollRunnable, 200);
        } else {
            launchHome();
        }
    }

    private boolean isUserLocked() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N) return false;
        try {
            UserManager um = (UserManager) getSystemService(USER_SERVICE);
            return um != null && !um.isUserUnlocked();
        } catch (Exception e) {
            return false;
        }
    }

    private void launchHome() {
        if (launched) return;
        launched = true;
        try {
            Intent intent = new Intent(this, KidsHomeActivity.class);
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
            startActivity(intent);
        } catch (Exception ignore) {
        }
        finish();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        handler.removeCallbacks(pollRunnable);
    }
}
