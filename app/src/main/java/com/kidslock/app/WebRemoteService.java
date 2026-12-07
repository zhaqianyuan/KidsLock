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

    private volatile WebRemoteServer server;
    private int currentPort = -1;
    private static volatile WebRemoteService sInstance;

    public static boolean isHttpRunning() {
        WebRemoteService service = sInstance;
        return service != null && service.server != null;
    }

    /**
     * 让所有 Web 会话立即失效（App 内改 PIN 时调用）。
     * 服务没在跑时也要清掉持久化会话，否则重启服务会回灌旧 token（复审 N-09）。
     */
    public static void invalidateSessions(Context context) {
        WebRemoteService service = sInstance;
        if (service != null && service.server != null) {
            service.server.invalidateAllSessions();
            return;
        }
        if (context == null) return;
        try {
            context.getApplicationContext()
                    .getSharedPreferences("kidslock_web_sessions", Context.MODE_PRIVATE)
                    .edit().clear().apply();
        } catch (Exception e) {
            Log.w(TAG, "clear persisted sessions failed", e);
        }
    }

        /** Web 端口是否真的处于监听状态。 */
    public static boolean isHttpListening() {
        WebRemoteService service = sInstance;
        return service != null && service.server != null && service.server.isRunning();
    }

    @Override
    public void onCreate() {
        super.onCreate();
        sInstance = this;
        // 进程被系统重启后 Web 前台服务先回来：补启心跳与锁屏守护
        restoreChildGuard();
        createNotificationChannel();
        try {
            startForeground(NOTIFICATION_ID, buildNotification());
        } catch (Exception e) {
            // 通知被关闭或 ROM 限制时不要让服务创建直接抛异常
            Log.w(TAG, "startForeground failed", e);
        }
    }

    /**
     * 进程重启恢复：心跳线程随进程消失，LockService 也可能没被系统粘回。
     * 在 Web 前台服务创建时补启一次，并重新武装看门狗；后台 FGS 受限时
     * KeepAlive.startService 会发一条可点击通知兜底。
     */
    private void restoreChildGuard() {
        DeviceHeartbeat.start(this);
        PrefManager pref = new PrefManager(this);
        if (!KeepAlive.needKeepAlive(pref)) return;
        if (KeepAlive.isServiceHeartbeatFresh(pref)) return;
        Log.i(TAG, "web service restart: LockService stale, restarting");
        KeepAlive.startService(this, null);
        KeepAlive.armWatchdog(this);
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        startServer();
        return START_STICKY;
    }

    private synchronized void startServer() {
        PrefManager pref = new PrefManager(this);
        if (pref.isUsingDefaultPin() && pref.isWebRemoteEnabled()) {
            // DECISIONS D-02：默认 PIN 不允许开启 Web 远程，自动关闭开关
            pref.setWebRemoteEnabled(false);
            Log.i(TAG, "web remote disabled: parent PIN is still the default");
        }
        if (!pref.isWebRemoteEnabled()) {
            if (server != null) {
                server.stop();
                server = null;
                currentPort = -1;
            }
            stopForeground(true);
            stopSelf();
            return;
        }

        int port = pref.getWebPort();
        // 开机时 BootReceiver 和 GuardAccessibilityService 可能都会启动本服务。
        // 同一端口已经在监听时直接复用，避免第二次 stop 后立刻 bind 造成端口占用。
        if (server != null && currentPort == port) {
            updateNotification();
            return;
        }

        if (server != null) {
            server.stop();
            server = null;
        }
        currentPort = -1;
        try {
            server = new WebRemoteServer(this, port);
            server.start();
            currentPort = port;
            Log.i(TAG, "web server started on " + port);
        } catch (Exception e) {
            Log.e(TAG, "web server start failed on port " + port, e);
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
            text = getString(R.string.status_off);
        } else if (server != null) {
            text = getString(R.string.svc_addr, NetUtils.webUrl(pref.getWebPort()));
        } else {
            text = getString(R.string.svc_port_busy, pref.getWebPort());
        }

        Intent openIntent = new Intent(this, LaunchGateActivity.class);
        openIntent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent pendingIntent = PendingIntent.getActivity(
                this, 0, openIntent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        return new NotificationCompat.Builder(this, CHANNEL_ID)
                .setContentTitle(getString(R.string.svc_title))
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
                getString(R.string.svc_channel),
                NotificationManager.IMPORTANCE_LOW);
        channel.setDescription(getString(R.string.svc_channel_desc));
        nm.createNotificationChannel(channel);
    }

    @Override
    public void onDestroy() {
        if (sInstance == this) sInstance = null;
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
