package com.kidslock.app;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.IBinder;
import android.util.Log;

import androidx.core.app.NotificationCompat;

/**
 * Web 远程管理前台服务：应用退到后台/电视桌面时仍保持 HTTP 服务可用。
 */
public class WebRemoteService extends Service {

    private static final String TAG = "WebRemoteService";
    private static final String CHANNEL_ID = "kids_web_remote";
    private static final int NOTIFICATION_ID = 2001;

    private WebRemoteServer server;

    @Override
    public void onCreate() {
        super.onCreate();
        createNotificationChannel();
        startForeground(NOTIFICATION_ID, buildNotification());
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        startServer();
        return START_STICKY;
    }

    private void startServer() {
        if (server != null) {
            server.stop();
            server = null;
        }
        PrefManager pref = new PrefManager(this);
        if (!pref.isWebRemoteEnabled()) {
            stopForeground(true);
            stopSelf();
            return;
        }
        try {
            server = new WebRemoteServer(this, pref.getWebPort());
            server.start();
            Log.i(TAG, "web server started on " + pref.getWebPort());
        } catch (Exception e) {
            Log.e(TAG, "web server start failed on port " + pref.getWebPort(), e);
            server = null;
        }
        updateNotification();
    }

    private void updateNotification() {
        try {
            NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm != null) nm.notify(NOTIFICATION_ID, buildNotification());
        } catch (Exception ignore) {
        }
    }

    private Notification buildNotification() {
        PrefManager pref = new PrefManager(this);
        String text;
        if (!pref.isWebRemoteEnabled()) {
            text = "未开启";
        } else if (server != null) {
            text = "地址：" + NetUtils.webUrl(pref.getWebPort());
        } else {
            text = "端口 " + pref.getWebPort() + " 被占用，服务未启动";
        }

        Intent openIntent = new Intent(this, MainActivity.class);
        openIntent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent pendingIntent = PendingIntent.getActivity(
                this, 0, openIntent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        return new NotificationCompat.Builder(this, CHANNEL_ID)
                .setContentTitle("儿童锁屏 · Web 远程管理")
                .setContentText(text)
                .setSmallIcon(android.R.drawable.ic_dialog_info)
                .setOngoing(true)
                .setContentIntent(pendingIntent)
                .setPriority(NotificationCompat.PRIORITY_LOW)
                .build();
    }

    private void createNotificationChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return;
        NotificationManager nm = getSystemService(NotificationManager.class);
        if (nm == null) return;
        NotificationChannel channel = new NotificationChannel(
                CHANNEL_ID,
                "Web 远程管理",
                NotificationManager.IMPORTANCE_LOW);
        channel.setDescription("局域网 Web 远程设置服务");
        nm.createNotificationChannel(channel);
    }

    @Override
    public void onDestroy() {
        if (server != null) {
            server.stop();
            server = null;
        }
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
