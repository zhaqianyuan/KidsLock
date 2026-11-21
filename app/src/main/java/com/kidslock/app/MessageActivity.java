package com.kidslock.app;

import android.content.Context;
import android.content.pm.ActivityInfo;
import android.content.res.Configuration;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.widget.Button;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;

/** 无悬浮窗权限时的消息页兜底；不拦截 HOME，返回键/退出按钮可关闭。 */
public class MessageActivity extends AppCompatActivity {
    private PrefManager pref;
    private boolean pausedByMessage;
    private boolean blocked;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        pref = new PrefManager(this);
        applyQuizOrientation();
        blocked = getIntent().getBooleanExtra("blocked", false);
        String text = getIntent().getStringExtra("message_text");
        if (text == null || text.trim().isEmpty()) text = pref.getPendingMessage();
        if (text == null || text.trim().isEmpty()) {
            finish();
            return;
        }
        setContentView(R.layout.activity_message);
        TextView title = findViewById(R.id.tvMessageTitle);
        if (title != null && blocked) title.setText("应用受限");
        TextView tv = findViewById(R.id.tvMessageText);
        tv.setText(text);
        Button exit = findViewById(R.id.btnMessageExit);
        if (blocked) exit.setText("返回桌面");
        exit.setOnClickListener(v -> closePrompt());
        View content = findViewById(android.R.id.content);
        if (content != null) {
            content.setClickable(true);
            content.setOnClickListener(v -> closePrompt());
            content.setOnKeyListener((v, keyCode, event) -> {
                boolean confirm = keyCode == android.view.KeyEvent.KEYCODE_DPAD_CENTER
                        || keyCode == android.view.KeyEvent.KEYCODE_ENTER
                        || keyCode == android.view.KeyEvent.KEYCODE_NUMPAD_ENTER;
                if (confirm && event.getAction() == android.view.KeyEvent.ACTION_UP) {
                    closePrompt();
                    return true;
                }
                return false;
            });
        }
    }

    private void closePrompt() {
        pref.clearPendingMessage();
        MessageOverlay.hide(this);
        if (blocked) {
            final Context app = getApplicationContext();
            finish();
            new Handler(Looper.getMainLooper()).postDelayed(
                    () -> HomeUtils.returnHome(app), 300);
        } else {
            finish();
        }
    }

    @Override
    public void onBackPressed() {
        closePrompt();
    }

    /** Home 键由系统处理，提示只清理，不再主动跳桌面。 */
    @Override
    protected void onUserLeaveHint() {
        super.onUserLeaveHint();
        pref.clearPendingMessage();
        MessageOverlay.hide(this);
        finish();
    }

    private void applyQuizOrientation() {
        String orientation = pref.getQuizOrientation();
        if (PrefManager.QUIZ_ORIENTATION_PORTRAIT.equals(orientation)) {
            setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_PORTRAIT);
        } else if (PrefManager.QUIZ_ORIENTATION_LANDSCAPE.equals(orientation)) {
            setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE);
        } else {
            setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED);
        }
    }

    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        applyQuizOrientation();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (getIntent().getBooleanExtra("blocked", false)) return;
        pref.setMessageVisible(true);
        if (pref.isTimerActive() && !pref.isTimerPaused()) {
            pref.pauseTimer();
            pausedByMessage = true;
        }
    }

    @Override
    protected void onDestroy() {
        MessageOverlay.hide(this);
        super.onDestroy();
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (pausedByMessage) {
            pref.resumeTimer();
            pausedByMessage = false;
        }
        pref.setMessageVisible(false);
        if (!isChangingConfigurations()) {
            pref.clearPendingMessage();
            if (!isFinishing()) finish();
        }
    }
}
