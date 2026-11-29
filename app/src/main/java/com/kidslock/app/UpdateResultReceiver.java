package com.kidslock.app;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** 接收 PackageInstaller 的安装结果。 */
public class UpdateResultReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent != null && UpdateManager.ACTION_RESULT.equals(intent.getAction())) {
            UpdateManager.onResult(context, intent);
        }
    }
}
