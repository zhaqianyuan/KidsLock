package com.kidslock.app;

import android.content.ComponentName;
import android.content.Context;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Handler;
import android.os.PowerManager;
import android.os.HandlerThread;
import android.provider.Settings;
import android.util.Log;

import androidx.core.app.NotificationManagerCompat;

import org.json.JSONObject;

import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

/** 可选设备心跳：上报 Web 端口和权限状态；失败不影响取题和锁屏。 */
public final class DeviceHeartbeat {
    private static final String TAG = "DeviceHeartbeat";
    private static final long INTERVAL_MS = 60L * 1000L;
    private static DeviceHeartbeat instance;

    private final Context context;
    private final Handler handler;

    private DeviceHeartbeat(Context context) {
        this.context = context.getApplicationContext();
        HandlerThread thread = new HandlerThread("kidslock-heartbeat");
        thread.start();
        handler = new Handler(thread.getLooper());
    }

    public static synchronized void start(Context context) {
        if (instance != null) return;
        instance = new DeviceHeartbeat(context);
        instance.schedule();
    }

    private void schedule() {
        handler.post(this::send);
    }

    private void send() {
        HttpURLConnection conn = null;
        try {
            PrefManager pref = new PrefManager(context);
            String server = pref.getServerUrl();
            if (server == null || server.trim().isEmpty()) return;
            server = server.trim();
            while (server.endsWith("/")) server = server.substring(0, server.length() - 1);

            JSONObject body = new JSONObject();
            body.put("device_id", pref.getDeviceId());
            body.put("child_id", pref.getChildId());
            body.put("android_id", androidId());
            body.put("model", Build.MODEL == null ? "" : Build.MODEL);
            body.put("app_version", appVersion());
            body.put("web_port", pref.getWebPort());
            body.put("web_enabled", pref.isWebRemoteEnabled());
            body.put("accessibility_enabled", AccessibilityUtils.isEnabled(context));
            body.put("notification_access_enabled", notificationAccessEnabled());
            body.put("overlay_allowed", overlayAllowed());
            body.put("notifications_allowed", notificationsAllowed());
            body.put("battery_state", batteryState());
            body.put("service_state", serviceState(pref));
            body.put("service_heartbeat_at", pref.getServiceHeartbeatAt());
            body.put("child_mode", pref.isChildMode());
            body.put("timestamp", System.currentTimeMillis());

            byte[] data = body.toString().getBytes(StandardCharsets.UTF_8);
            conn = (HttpURLConnection) new URL(server + "/api/device/heartbeat").openConnection();
            conn.setConnectTimeout(1500);
            conn.setReadTimeout(2000);
            conn.setRequestMethod("POST");
            conn.setDoOutput(true);
            conn.setFixedLengthStreamingMode(data.length);
            conn.setRequestProperty("Content-Type", "application/json; charset=utf-8");
            conn.setRequestProperty("Connection", "close");
            try (OutputStream out = conn.getOutputStream()) {
                out.write(data);
            }
            int code = conn.getResponseCode();
            if (code >= 400) Log.d(TAG, "heartbeat ignored: HTTP " + code);
        } catch (Exception e) {
            // 旧后台、网络断开、服务器不可达都按可选功能失败处理。
            Log.d(TAG, "heartbeat skipped: " + e.getClass().getSimpleName());
        } finally {
            if (conn != null) conn.disconnect();
            handler.postDelayed(this::send, INTERVAL_MS);
        }
    }

    private String androidId() {
        try {
            String id = Settings.Secure.getString(context.getContentResolver(),
                    Settings.Secure.ANDROID_ID);
            return id == null ? "" : id;
        } catch (Exception e) {
            return "";
        }
    }

    private String appVersion() {
        try {
            PackageManager pm = context.getPackageManager();
            String name = pm.getPackageInfo(context.getPackageName(), 0).versionName;
            return name == null ? "" : name;
        } catch (Exception e) {
            return "";
        }
    }

    private boolean notificationAccessEnabled() {
        try {
            ComponentName cn = new ComponentName(context, NowPlayingService.class);
            String enabled = Settings.Secure.getString(context.getContentResolver(),
                    "enabled_notification_listeners");
            if (enabled == null) return false;
            return enabled.contains(cn.flattenToString())
                    || enabled.contains(cn.flattenToShortString());
        } catch (Exception e) {
            return false;
        }
    }

    private boolean overlayAllowed() {
        return Build.VERSION.SDK_INT < Build.VERSION_CODES.M
                || Settings.canDrawOverlays(context);
    }

    private String batteryState() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return "UNSUPPORTED";
        try {
            PowerManager pm = (PowerManager) context.getSystemService(Context.POWER_SERVICE);
            if (pm == null) return "UNKNOWN";
            return pm.isIgnoringBatteryOptimizations(context.getPackageName())
                    ? "IGNORED" : "NOT_IGNORED";
        } catch (Exception e) {
            return "UNKNOWN";
        }
    }

    private String serviceState(PrefManager pref) {
        switch (KeepAlive.serviceState(pref)) {
            case KeepAlive.SERVICE_RUNNING: return "RUNNING";
            case KeepAlive.SERVICE_IDLE: return "IDLE";
            case KeepAlive.SERVICE_STALE: return "STALE";
            default: return "STOPPED";
        }
    }

    private boolean notificationsAllowed() {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
                    && context.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)
                    != PackageManager.PERMISSION_GRANTED) {
                return false;
            }
            return NotificationManagerCompat.from(context).areNotificationsEnabled();
        } catch (Exception e) {
            return false;
        }
    }
}
