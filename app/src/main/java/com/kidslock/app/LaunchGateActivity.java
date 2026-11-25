package com.kidslock.app;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;

/** 通知入口闸门：锁屏时必须先进 LockScreenActivity，不能直接显示设置页。 */
public class LaunchGateActivity extends Activity {
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        PrefManager pref = new PrefManager(this);
        Intent next = new Intent(this, pref.isLocked() ? LockScreenActivity.class : MainActivity.class);
        next.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                | Intent.FLAG_ACTIVITY_CLEAR_TOP
                | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        startActivity(next);
        finish();
        overridePendingTransition(0, 0);
    }
}
