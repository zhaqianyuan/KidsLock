package com.kidslock.app;

import android.os.Bundle;
import android.view.View;
import android.widget.Button;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;

/** 无悬浮窗权限时的消息页兜底；不拦截 HOME，返回键/退出按钮可关闭。 */
public class MessageActivity extends AppCompatActivity {
    private PrefManager pref;
    private boolean pausedByMessage;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        pref = new PrefManager(this);
        String text = pref.getPendingMessage();
        if (text == null || text.trim().isEmpty()) {
            finish();
            return;
        }
        setContentView(R.layout.activity_message);
        TextView tv = findViewById(R.id.tvMessageText);
        tv.setText(text);
        Button exit = findViewById(R.id.btnMessageExit);
        exit.setOnClickListener(v -> finish());
    }

    @Override
    protected void onResume() {
        super.onResume();
        pref.setMessageVisible(true);
        if (pref.isTimerActive() && !pref.isTimerPaused()) {
            pref.pauseTimer();
            pausedByMessage = true;
        }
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
