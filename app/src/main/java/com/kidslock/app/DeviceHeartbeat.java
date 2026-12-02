package com.kidslock.app;

import android.content.ComponentName;
import android.content.Context;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Handler;
import android.os.PowerManager;
import android.app.NotificationManager;
import android.app.admin.DevicePolicyManager;
import android.os.HandlerThread;
import android.provider.Settings;
import android.util.Log;

import androidx.core.app.NotificationManagerCompat;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.URL;
import java.nio.charset.StandardCharsets;

/** 可选设备心跳：上报 Web 端口和权限状态；失败不影响取题和锁屏。 */
public final class DeviceHeartbeat {
    private static final String TAG = "DeviceHeartbeat";
    private static final long INTERVAL_MS = 60L * 1000L;
    private static DeviceHeartbeat instance;

    /** ADB 5555 端口探测缓存：最多 10 分钟一次，避免频繁触碰 adbd。 */
    private static final long ADB_PROBE_TTL_MS = 10 * 60 * 1000L;
    private static volatile long adbProbeAt;
    private static volatile boolean adbProbeOpen;
    private Boolean lastAdbPort;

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

    private final Runnable tick = this::send;

    private void schedule() {
        handler.post(tick);
    }

    /** 供 Web 刷新接口调用：取消下一次定时，立即上报一次。 */
    public static void requestNow(Context context) {
        start(context);
        DeviceHeartbeat instance = DeviceHeartbeat.instance;
        if (instance == null) return;
        instance.handler.removeCallbacks(instance.tick);
        instance.handler.post(instance.tick);
    }

    /** 每轮只保留一条定时链：先摘掉待执行的 tick，再由 finally 重新排（复审 R-18）。 */

    private void send() {
        handler.removeCallbacks(tick);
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
            body.put("manufacturer", Build.MANUFACTURER == null ? "" : Build.MANUFACTURER);
            body.put("app_version", appVersion());
            body.put("update_supported", true);
            JSONObject lastUpgrade = UpdateManager.lastUpgradeJson(context);
            if (lastUpgrade != null) body.put("last_upgrade", lastUpgrade);
            try {
                body.put("version_code", context.getPackageManager()
                        .getPackageInfo(context.getPackageName(), 0).versionCode);
            } catch (Exception ignore) {
            }
            body.put("web_port", pref.getWebPort());
            body.put("web_enabled", pref.isWebRemoteEnabled());
            body.put("web_listening", WebRemoteService.isHttpListening());
            // HTTP 也上报令牌：家庭局域网通常没有 HTTPS；仅用于服务端刷新与免 PIN SSO
            body.put("web_refresh_token", pref.getWebRefreshToken());
            body.put("refresh_supported", true);
            body.put("accessibility_enabled", AccessibilityUtils.isEnabled(context));
            body.put("notification_access_enabled", notificationAccessEnabled());
            body.put("overlay_allowed", overlayAllowed());
            body.put("notifications_allowed", notificationsAllowed());
        body.put("full_screen_intent_allowed", fullScreenIntentAllowed());
            body.put("battery_state", batteryState());
            body.put("service_state", serviceState(pref));
            body.put("service_heartbeat_at", pref.getServiceHeartbeatAt());
            body.put("android_version", Build.VERSION.RELEASE == null ? "" : Build.VERSION.RELEASE);
            body.put("android_sdk", Build.VERSION.SDK_INT);
            body.put("adb_state", adbState());
            body.put("adb_port_5555", lastAdbPort == null ? JSONObject.NULL : lastAdbPort);
            body.put("child_mode", pref.isChildMode());
        body.put("mode", pref.getMode());
        body.put("schedule_mode", pref.isScheduleMode());
        body.put("effective_mode", pref.isChildMode() ? "CHILD" : "PARENT");
            body.put("device_owner", isDeviceOwner());
            body.put("profile_owner", isProfileOwner());
            body.put("uninstall_blocked", (isDeviceOwner() || isProfileOwner()) && pref.isUninstallBlocked());
            body.put("home_mode", pref.isHomeModeEnabled());
        body.put("foreground", buildForeground(pref));
        body.put("playing", buildPlaying(pref));
        body.put("status", buildStatus(pref));
        body.put("today", buildToday(pref));
            body.put("timestamp", System.currentTimeMillis());
            JSONObject updateResult = UpdateManager.peekResult(context);
            if (updateResult != null) {
                body.put("update_result", updateResult);
            }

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
            if (code >= 400) {
                Log.d(TAG, "heartbeat ignored: HTTP " + code);
            } else {
                JSONObject resp = null;
                try {
                    String text = readAll(conn.getInputStream());
                    if (!text.isEmpty()) resp = new JSONObject(text);
                } catch (Exception ignore) {
                }
                if (resp != null && resp.optJSONObject("update") != null) {
                    UpdateManager.onUpdateCommand(context, server, resp.getJSONObject("update"));
                }
                if (updateResult != null) {
                    UpdateManager.clearResult(context, updateResult.optString("task_id"));
                }
            }
        } catch (Exception e) {
            // 旧后台、网络断开、服务器不可达都按可选功能失败处理。
            Log.d(TAG, "heartbeat skipped: " + e.getClass().getSimpleName());
        } finally {
            if (conn != null) conn.disconnect();
            handler.postDelayed(tick, INTERVAL_MS);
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

    /**
     * 全屏通知权限：Android 14 起需要单独授权；更低版本安装即授权，视为可用。
     */
    private boolean fullScreenIntentAllowed() {
        if (Build.VERSION.SDK_INT < 34) return true;
        try {
            NotificationManager nm = (NotificationManager)
                    context.getSystemService(Context.NOTIFICATION_SERVICE);
            return nm == null || nm.canUseFullScreenIntent();
        } catch (Exception e) {
            return false;
        }
    }

    private boolean overlayAllowed() {
        return OverlayState.isAllowed(context);
    }

    private boolean isDeviceOwner() {
        try {
            DevicePolicyManager dpm =
                    (DevicePolicyManager) context.getSystemService(Context.DEVICE_POLICY_SERVICE);
            return dpm != null && dpm.isDeviceOwnerApp(context.getPackageName());
        } catch (Exception e) {
            return false;
        }
    }

    private boolean isProfileOwner() {
        try {
            DevicePolicyManager dpm =
                    (DevicePolicyManager) context.getSystemService(Context.DEVICE_POLICY_SERVICE);
            return dpm != null && dpm.isProfileOwnerApp(context.getPackageName());
        } catch (Exception e) {
            return false;
        }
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

    /** ADB 开关 + 本机 5555 端口兜底；设置值明确时尽量不探测。 */
    private String adbState() {
        String raw = null;
        try {
            raw = Settings.Global.getString(context.getContentResolver(),
                    Settings.Global.ADB_ENABLED);
        } catch (Exception ignore) {
        }
        if ("1".equals(raw)) {
            lastAdbPort = null;
            return "ENABLED";
        }
        boolean open = adbPortListening();
        lastAdbPort = open;
        if (raw == null || raw.isEmpty()) {
            return open ? "ENABLED" : "UNKNOWN";
        }
        if ("0".equals(raw)) {
            return open ? "ENABLED" : "DISABLED";
        }
        return open ? "ENABLED" : "UNKNOWN";
    }

    private boolean adbPortListening() {
        long now = System.currentTimeMillis();
        if (now - adbProbeAt < ADB_PROBE_TTL_MS) return adbProbeOpen;
        boolean open = false;
        Socket socket = null;
        try {
            socket = new Socket();
            socket.connect(new InetSocketAddress("127.0.0.1", 5555), 250);
            open = true;
        } catch (Exception ignore) {
        } finally {
            if (socket != null) {
                try {
                    socket.close();
                } catch (Exception ignore) {
                }
            }
        }
        adbProbeAt = now;
        adbProbeOpen = open;
        return open;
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

    private JSONObject buildForeground(PrefManager pref) {
        JSONObject o = new JSONObject();
        try {
            String pkg = pref.getForegroundPackage();
            if (pkg == null) pkg = "";
            o.put("package", pkg);
            o.put("label", pkg.isEmpty() ? "" : appLabel(pkg));
        } catch (Exception ignore) {
        }
        return o;
    }

    private JSONObject buildPlaying(PrefManager pref) {
        JSONObject o = new JSONObject();
        try {
            boolean fresh = pref.isNowPlayingFresh();
            String title = fresh ? pref.getNowPlayingTitle() : "";
            String artist = fresh ? pref.getNowPlayingArtist() : "";
            String pkg = fresh ? pref.getNowPlayingPackage() : "";
            o.put("active", fresh && title != null && !title.isEmpty());
            o.put("title", title == null ? "" : title);
            o.put("artist", artist == null ? "" : artist);
            o.put("package", pkg == null ? "" : pkg);
        } catch (Exception ignore) {
        }
        return o;
    }

    private JSONObject buildStatus(PrefManager pref) {
        JSONObject o = new JSONObject();
        try {
            String code;
            String text;
            long remaining = 0;
            if (pref.isLocked()) {
                if (pref.isRewardActive()) {
                    remaining = pref.getRewardRemainingMillis() / 1000L;
                    code = "locked_reward";
                    text = context.getString(R.string.web_status_locked_reward, formatRemaining(remaining));
                } else if (pref.isDailyLimitReached()) {
                    code = pref.isChallengeEnabled() ? "locked_daily_challenge" : "locked_daily_parent";
                    text = context.getString(pref.isChallengeEnabled()
                            ? R.string.web_status_locked_daily_challenge
                            : R.string.web_status_locked_daily_parent,
                            formatExceededMinutes(pref.getDailyLimitMinutes()));
                } else if (pref.isDailyLimitEnabled()) {
                    remaining = pref.getDailyRemainingSeconds();
                    code = "locked_daily_remaining";
                    text = context.getString(R.string.web_status_locked_daily_remaining, formatRemaining(remaining));
                } else {
                    code = "locked_wait";
                    text = context.getString(R.string.web_status_locked_wait);
                }
            } else if (pref.isTimerPaused()) {
                code = "practice";
                text = context.getString(R.string.web_status_practice);
            } else if (pref.isTimerActive()) {
                remaining = Math.max(0, pref.getRemainingMillis() / 1000L);
                code = "free";
                text = context.getString(R.string.web_status_free_prefix)
                        + formatRemaining(remaining);
            } else {
                code = "idle";
                text = context.getString(R.string.web_status_idle);
            }
            o.put("code", code);
            o.put("text", text);
            o.put("remaining_seconds", remaining);
        } catch (Exception ignore) {
        }
        return o;
    }

    private JSONObject buildToday(PrefManager pref) {
        JSONObject o = new JSONObject();
        try {
            o.put("answered", pref.getDailyAnswered());
            o.put("correct", pref.getDailyCorrectCount());
            o.put("wrong", pref.getDailyWrongCount());
            JSONObject rounds = new JSONObject();
            rounds.put("lock", pref.getDailyLockRounds());
            rounds.put("practice", pref.getDailyPracticeRounds());
            rounds.put("limit", pref.getDailyLimitRounds());
            rounds.put("challenge", pref.getDailyChallengeRounds());
            o.put("rounds", rounds);
            o.put("remaining_seconds", pref.getDailyRemainingSeconds());
            o.put("limit_enabled", pref.isDailyLimitEnabled());
            o.put("total_seconds", pref.getDailyTotalSeconds());
            o.put("reward_seconds", pref.getDailyRewardSeconds());
            int[] counts = pref.getBadgeCounts();
            JSONObject badge = new JSONObject();
            badge.put("period", pref.getBadgePeriod());
            badge.put("rewarded", counts[0]);
            badge.put("success", counts[1]);
            badge.put("visible", pref.isChallengeBadgeVisible());
            o.put("badge", badge);
        } catch (Exception ignore) {
        }
        return o;
    }

    private String appLabel(String pkg) {
        try {
            PackageManager pm = context.getPackageManager();
            return String.valueOf(pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)));
        } catch (Exception e) {
            return pkg;
        }
    }

    private String formatRemaining(long seconds) {
        long minutes = (Math.max(0, seconds) + 59) / 60;
        long hours = minutes / 60;
        long mins = minutes % 60;
        return hours > 0
                ? (hours + context.getString(R.string.web_unit_hours) + mins + context.getString(R.string.web_unit_minutes))
                : (mins + context.getString(R.string.web_unit_minutes));
    }

    private String formatExceededMinutes(int minutes) {
        int safe = Math.max(0, minutes);
        int hours = safe / 60;
        int mins = safe % 60;
        return hours > 0
                ? (hours + context.getString(R.string.web_unit_hours) + mins + context.getString(R.string.web_unit_minutes))
                : (mins + context.getString(R.string.web_unit_minutes));
    }

    private static String readAll(InputStream in) throws Exception {
        if (in == null) return "";
        StringBuilder sb = new StringBuilder();
        BufferedReader reader = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8));
        String line;
        while ((line = reader.readLine()) != null) sb.append(line).append('\n');
        return sb.toString();
    }
}
