package com.kidslock.app;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.util.Log;

/**
 * 心跳看门狗。
 *
 * 每 5 分钟被 AlarmManager 唤醒一次：如果仍处于「锁屏 / 计时」状态，但服务心跳
 * 已经过期，说明进程被系统或电视 ROM 清理了，这里负责把它重新拉起来。
 * 服务活着时只续约下一次检查，不做多余动作。
 */
public class WatchdogReceiver extends BroadcastReceiver {

    private static final String TAG = "Watchdog";

    @Override
    public void onReceive(Context context, Intent intent) {
        PrefManager pref = new PrefManager(context);
        boolean need = KeepAlive.needKeepAlive(pref);
        boolean alive = KeepAlive.isServiceHeartbeatFresh(pref);
        Log.i(TAG, "watchdog tick, needKeepAlive=" + need + ", alive=" + alive);

        if (!need) {
            // 未锁屏也未计时：不需要常驻，停止看门狗
            KeepAlive.cancelWatchdog(context);
            return;
        }

        if (!alive) {
            Log.i(TAG, "service heartbeat stale, restarting LockService");
            KeepAlive.startService(context, null);
        }
        KeepAlive.armWatchdog(context);
    }
}
