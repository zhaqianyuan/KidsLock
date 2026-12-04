package com.kidslock.app;

import android.app.PendingIntent;
import android.app.AlarmManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.content.pm.PackageInstaller;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.SystemClock;
import android.util.Log;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.MessageDigest;

/** 远程升级：下载 APK → 校验 → PackageInstaller 静默安装（仅 Device Owner）。 */
public final class UpdateManager {
    private static final String TAG = "UpdateManager";
    static final String ACTION_RESULT = "com.kidslock.app.UPDATE_RESULT";
    private static final String PREF = "update_state";
    private static final String K_TASK = "task_id";
    private static final String K_TARGET_CODE = "target_code";
    private static final String K_TARGET_NAME = "target_name";
    private static final String K_APK = "apk_path";
    private static final String K_STATE = "state";
    private static final String K_AT = "at";
    private static final String K_R_TASK = "result_task";
    private static final String K_R_STATUS = "result_status";
    private static final String K_R_REASON = "result_reason";
    private static final String K_R_VERSION = "result_version";
    private static final String K_R_AT = "result_at";
    private static final String K_LAST_VERSION = "last_version_code";
    private static final String K_LAST_UP_VERSION = "last_upgrade_version";
    private static final String K_LAST_UP_AT = "last_upgrade_at";
    private static final String K_LAST_UP_SOURCE = "last_upgrade_source";
    private static final String K_LOCAL_PENDING = "local_install_pending";
    private static final String K_LAST_UPDATE_TIME = "last_update_time";
    private static final long PENDING_TTL_MS = 30L * 60L * 1000L;

    private static HandlerThread thread;
    private static Handler handler;

    private UpdateManager() {
    }

    private static synchronized Handler handler() {
        if (handler == null) {
            thread = new HandlerThread("kidslock-update");
            thread.start();
            handler = new Handler(thread.getLooper());
        }
        return handler;
    }

    private static SharedPreferences prefs(Context context) {
        return context.getApplicationContext().getSharedPreferences(PREF, Context.MODE_PRIVATE);
    }

    /** 心跳收到 update 命令时调用。 */
    static void onUpdateCommand(final Context context, final String serverBase, final JSONObject update) {
        final Context app = context.getApplicationContext();
        final String taskId = update.optString("task_id", "");
        if (taskId.isEmpty()) return;
        SharedPreferences p = prefs(app);
        String state = p.getString(K_STATE, "");
        int targetCode = p.getInt(K_TARGET_CODE, 0);
        // 上一次安装其实已经成功（进程被杀后没有回调）：补报成功并清理
        if (targetCode > 0 && currentVersionCode(app) >= targetCode
                && taskId.equals(p.getString(K_TASK, ""))) {
            setResult(app, taskId, "success", "", p.getString(K_TARGET_NAME, ""));
            cleanup(app);
            return;
        }
        if (("downloading".equals(state) || "installing".equals(state))
                && taskId.equals(p.getString(K_TASK, ""))) {
            // 卡住超过 5 分钟允许重试，避免永远停在“安装中”
            if (System.currentTimeMillis() - p.getLong(K_AT, 0) < 5L * 60L * 1000L) return;
        }
        handler().post(new Runnable() {
            @Override
            public void run() {
                downloadAndInstall(app, serverBase, update);
            }
        });
    }

    private static void downloadAndInstall(Context context, String serverBase, JSONObject update) {
        String taskId = update.optString("task_id", "");
        String rel = update.optString("url", "");
        String expectSha = update.optString("sha256", "");
        boolean force = update.optBoolean("force", false);
        File dir = new File(context.getFilesDir(), "update");
        if (!dir.isDirectory() && !dir.mkdirs()) return;
        File apk = new File(dir, "download.apk");
        File part = new File(dir, "download.apk.part");
        if (apk.exists() && !apk.delete()) Log.w(TAG, "cannot delete old apk");
        prefs(context).edit().putString(K_TASK, taskId).putString(K_STATE, "downloading")
                .putLong(K_AT, System.currentTimeMillis()).apply();
        try {
            String base = serverBase.endsWith("/") ? serverBase.substring(0, serverBase.length() - 1) : serverBase;
            download(base + rel, part, update.optLong("size", 0));
            if (!expectSha.isEmpty() && !sha256File(part).equalsIgnoreCase(expectSha)) {
                fail(context, "SHA_MISMATCH");
                return;
            }
            if (!part.renameTo(apk)) {
                fail(context, "SAVE_FAILED");
                return;
            }
            verifyAndInstall(context, apk, taskId, force);
        } catch (Throwable e) {
            Log.w(TAG, "update failed: " + e);
            String reason = e instanceof SecurityException ? "NOT_ALLOWED" : "DOWNLOAD_FAILED";
            String msg = String.valueOf(e.getMessage());
            if (!msg.isEmpty()) reason += ":" + (msg.length() > 120 ? msg.substring(0, 120) : msg);
            fail(context, reason);
        }
    }

    private static void download(String url, File out, long expectSize) throws Exception {
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL(url).openConnection();
            conn.setConnectTimeout(10000);
            conn.setReadTimeout(30000);
            conn.setRequestProperty("Connection", "close");
            int code = conn.getResponseCode();
            if (code != 200) throw new IllegalStateException("HTTP " + code);
            long total = 0;
            try (InputStream in = conn.getInputStream();
                 OutputStream os = new FileOutputStream(out)) {
                byte[] buf = new byte[64 * 1024];
                int n;
                while ((n = in.read(buf)) > 0) {
                    total += n;
                    if (total > 20L * 1024L * 1024L) throw new IllegalStateException("too large");
                    os.write(buf, 0, n);
                }
            }
            if (expectSize > 0 && total != expectSize) throw new IllegalStateException("size mismatch");
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    private static void verifyAndInstall(Context context, File apk, String taskId, boolean force) {
        try {
            PackageManager pm = context.getPackageManager();
            String pkg = context.getPackageName();
            PackageInfo current = pm.getPackageInfo(pkg, PackageManager.GET_SIGNATURES);
            PackageInfo archive = pm.getPackageArchiveInfo(apk.getAbsolutePath(), PackageManager.GET_SIGNATURES);
            if (archive == null || archive.signatures == null || archive.signatures.length == 0) {
                fail(context, "BAD_APK");
                return;
            }
            if (!pkg.equals(archive.packageName)) {
                fail(context, "PACKAGE_MISMATCH");
                return;
            }
            if (archive.versionCode <= current.versionCode && !force) {
                fail(context, archive.versionCode == current.versionCode ? "SAME_VERSION" : "DOWNGRADE_BLOCKED");
                return;
            }
            String a = signatureHash(current), b = signatureHash(archive);
            if (a.isEmpty() || !a.equals(b)) {
                fail(context, "SIGNATURE_MISMATCH");
                return;
            }
            prefs(context).edit().putInt(K_TARGET_CODE, archive.versionCode)
                    .putString(K_TARGET_NAME, String.valueOf(archive.versionName))
                    .putString(K_APK, apk.getAbsolutePath())
                    .putString(K_STATE, "installing").apply();
            install(context, apk, pkg, taskId);
        } catch (Throwable e) {
            Log.w(TAG, "verify failed: " + e);
            fail(context, "BAD_APK:" + e.getClass().getSimpleName());
        }
    }

    private static void install(Context context, File apk, String pkg, String taskId) throws Exception {
        PackageInstaller installer = context.getPackageManager().getPackageInstaller();
        PackageInstaller.SessionParams params =
                new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
        params.setAppPackageName(pkg);
        int sessionId = installer.createSession(params);
        PackageInstaller.Session session = installer.openSession(sessionId);
        try (InputStream in = new FileInputStream(apk);
             OutputStream out = session.openWrite("base.apk", 0, apk.length())) {
            byte[] buf = new byte[64 * 1024];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            session.fsync(out);
        }
        Intent intent = new Intent(context, UpdateResultReceiver.class)
                .setAction(ACTION_RESULT)
                .putExtra("task_id", taskId);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= 23) flags |= PendingIntent.FLAG_IMMUTABLE;
        PendingIntent pending = PendingIntent.getBroadcast(context, 0, intent, flags);
        session.commit(pending.getIntentSender());
        Log.i(TAG, "commit session " + sessionId + " task " + taskId);
    }

    /** 安装回调（成功时进程通常已被杀，失败回调会走到这里）。 */
    static void onResult(Context context, Intent intent) {
        int status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, -1);
        String message = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE);
        String taskId = intent.getStringExtra("task_id");
        // API 21 不会自动弹安装确认页，需要 App 自己拉起 EXTRA_INTENT
        if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
            Intent confirm = intent.getParcelableExtra("android.content.pm.extra.INTENT");
            if (confirm != null) {
                confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                try {
                    context.startActivity(confirm);
                } catch (Exception e) {
                    fail(context, "LAUNCH_CONFIRM_FAILED");
                }
            } else {
                fail(context, "NO_CONFIRM_INTENT");
            }
            return;
        }
        if (status == PackageInstaller.STATUS_SUCCESS) {
            String targetName = prefs(context).getString(K_TARGET_NAME, "");
            setResult(context, taskId, "success", "", targetName);
            rememberRemoteUpgrade(context, targetName);
            cleanup(context);
        } else {
            String reason = "INSTALL_FAILED(" + status + ")";
            if (message != null && !message.isEmpty()) reason += ":" + message;
            fail(context, reason);
        }
        DeviceHeartbeat.requestNow(context);
    }

    /** 启动/升级后检查上一次安装结果。 */
    static void checkPending(Context context) {
        Context app = context.getApplicationContext();
        SharedPreferences p = prefs(app);
        String state = p.getString(K_STATE, "");
        if (!"installing".equals(state)) return;
        int target = p.getInt(K_TARGET_CODE, 0);
        String targetName = p.getString(K_TARGET_NAME, "");
        int current = 0;
        try {
            current = app.getPackageManager().getPackageInfo(app.getPackageName(), 0).versionCode;
        } catch (Exception ignore) {
        }
        if (target > 0 && current >= target) {
            setResult(app, p.getString(K_TASK, ""), "success", "", targetName);
            rememberRemoteUpgrade(app, targetName);
            cleanup(app);
        } else if (System.currentTimeMillis() - p.getLong(K_AT, 0) > PENDING_TTL_MS) {
            fail(app, "TIMEOUT");
        }
    }

    private static void fail(Context context, String reason) {
        SharedPreferences p = prefs(context);
        setResult(context, p.getString(K_TASK, ""), "failed", reason, "");
        cleanup(context);
    }

    private static void setResult(Context context, String taskId, String status, String reason, String version) {
        prefs(context).edit().putString(K_R_TASK, taskId == null ? "" : taskId)
                .putString(K_R_STATUS, status).putString(K_R_REASON, reason == null ? "" : reason)
                .putString(K_R_VERSION, version == null ? "" : version)
                .putLong(K_R_AT, System.currentTimeMillis()).apply();
    }

    /** 心跳上报用：有待上报结果时返回 JSON，成功后调用 clearResult。 */
    static JSONObject peekResult(Context context) {
        SharedPreferences p = prefs(context);
        String task = p.getString(K_R_TASK, "");
        String status = p.getString(K_R_STATUS, "");
        if (task.isEmpty() || status.isEmpty()) return null;
        try {
            JSONObject o = new JSONObject();
            o.put("task_id", task);
            o.put("status", status);
            o.put("reason", p.getString(K_R_REASON, ""));
            o.put("version", p.getString(K_R_VERSION, ""));
            o.put("finished_at", p.getLong(K_R_AT, 0));
            o.put("source", "remote");
            return o;
        } catch (Exception e) {
            return null;
        }
    }

    static void clearResult(Context context, String taskId) {
        SharedPreferences p = prefs(context);
        if (taskId == null || taskId.equals(p.getString(K_R_TASK, ""))) {
            p.edit().remove(K_R_TASK).remove(K_R_STATUS).remove(K_R_REASON)
                    .remove(K_R_VERSION).remove(K_R_AT).apply();
        }
    }

    private static void cleanup(Context context) {
        SharedPreferences p = prefs(context);
        String path = p.getString(K_APK, "");
        if (!path.isEmpty()) {
            File f = new File(path);
            if (f.exists() && !f.delete()) Log.w(TAG, "cannot delete apk");
        }
        File dir = new File(context.getFilesDir(), "update");
        File[] files = dir.listFiles();
        if (files != null) {
            for (File f : files) {
                if (!f.delete()) Log.w(TAG, "cannot delete " + f.getName());
            }
        }
        p.edit().remove(K_TASK).remove(K_TARGET_CODE).remove(K_TARGET_NAME)
                .remove(K_APK).remove(K_STATE).remove(K_AT).apply();
    }

    private static int currentVersionCode(Context context) {
        try {
            return context.getPackageManager().getPackageInfo(context.getPackageName(), 0).versionCode;
        } catch (Exception e) {
            return 0;
        }
    }

    /** Web「本机升级」：解析 APK 与当前包信息，供浮窗确认。 */
    public static JSONObject inspectLocal(Context context, File apk) throws Exception {
        PackageManager pm = context.getPackageManager();
        String pkg = context.getPackageName();
        PackageInfo current = pm.getPackageInfo(pkg, PackageManager.GET_SIGNATURES);
        PackageInfo archive = pm.getPackageArchiveInfo(apk.getAbsolutePath(), PackageManager.GET_SIGNATURES);
        if (archive == null || archive.signatures == null || archive.signatures.length == 0) {
            throw new IllegalArgumentException("BAD_APK");
        }
        JSONObject o = new JSONObject();
        o.put("currentVersionName", String.valueOf(current.versionName));
        o.put("currentVersionCode", current.versionCode);
        o.put("versionName", String.valueOf(archive.versionName));
        o.put("versionCode", archive.versionCode);
        o.put("packageName", archive.packageName);
        o.put("packageOk", pkg.equals(archive.packageName));
        o.put("signatureOk", signatureHash(current).equals(signatureHash(archive)));
        return o;
    }

    /** Web「本机升级」：校验通过后直接用 PackageInstaller 安装。 */
    /** Web 本机升级前打标记，重启后据此标记来源为 local。 */
    public static void markLocalInstall(Context context) {
        prefs(context).edit().putBoolean(K_LOCAL_PENDING, true).apply();
    }

    /** 启动时对比版本，记录远程/本机/外部升级来源与时间。 */
    public static void recordStartupVersion(Context context) {
        try {
            Context app = context.getApplicationContext();
            android.content.pm.PackageInfo pi = app.getPackageManager()
                    .getPackageInfo(app.getPackageName(), 0);
            SharedPreferences p = prefs(app);
            int last = p.getInt(K_LAST_VERSION, 0);
            long lastTime = p.getLong(K_LAST_UPDATE_TIME, 0);
            if (last == 0) {
                p.edit().putInt(K_LAST_VERSION, pi.versionCode)
                        .putLong(K_LAST_UPDATE_TIME, pi.lastUpdateTime).apply();
                return;
            }
            // 同版本重装时 versionCode 不变，需要比较 lastUpdateTime
            if (pi.versionCode == last && pi.lastUpdateTime == lastTime) return;
            boolean local = p.getBoolean(K_LOCAL_PENDING, false);
            String source = local ? "local" : "external";
            p.edit().putInt(K_LAST_VERSION, pi.versionCode)
                    .putLong(K_LAST_UPDATE_TIME, pi.lastUpdateTime)
                    .putString(K_LAST_UP_VERSION, String.valueOf(pi.versionName))
                    .putLong(K_LAST_UP_AT, pi.lastUpdateTime > 0 ? pi.lastUpdateTime : System.currentTimeMillis())
                    .putString(K_LAST_UP_SOURCE, source)
                    .putBoolean(K_LOCAL_PENDING, false).apply();
        } catch (Exception ignore) {
        }
    }

    /** 删除残留的本机升级包与过期下载包，不动 update_state。 */
    public static void cleanupStaleFiles(Context context) {
        try {
            File dir = new File(context.getFilesDir(), "update");
            File local = new File(dir, "local.apk");
            if (local.isFile()) local.delete();
            long now = System.currentTimeMillis();
            File[] files = dir.listFiles();
            if (files == null) return;
            for (File f : files) {
                String n = f.getName();
                if (!n.startsWith("download.apk")) continue;
                if (now - f.lastModified() > 24L * 60L * 60L * 1000L && f.delete()) {
                    android.util.Log.i("UpdateManager", "cleanup stale " + n);
                }
            }
        } catch (Exception ignore) {
        }
    }

    /** 心跳上报用的最近升级信息。 */
    public static JSONObject lastUpgradeJson(Context context) {
        SharedPreferences p = prefs(context);
        String version = p.getString(K_LAST_UP_VERSION, "");
        long at = p.getLong(K_LAST_UP_AT, 0);
        if (version.isEmpty() || at <= 0) return null;
        try {
            JSONObject o = new JSONObject();
            o.put("version", version);
            o.put("at", at);
            o.put("source", p.getString(K_LAST_UP_SOURCE, "external"));
            o.put("last_update_time", p.getLong(K_LAST_UPDATE_TIME, 0));
            return o;
        } catch (Exception e) {
            return null;
        }
    }

    /** Web 设置页显示用的「最近升级」文案。 */
    public static String lastUpgradeText(Context context) {
        SharedPreferences p = prefs(context);
        String version = p.getString(K_LAST_UP_VERSION, "");
        long at = p.getLong(K_LAST_UP_AT, 0);
        if (version.isEmpty() || at <= 0) return "";
        String source = p.getString(K_LAST_UP_SOURCE, "external");
        String label = "remote".equals(source) ? "远程升级"
                : ("local".equals(source) ? "本机升级" : "外部安装");
        String time = new java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", java.util.Locale.CHINA)
                .format(new java.util.Date(at));
        return "最近升级：" + version + "（" + time + "，" + label + "）";
    }

    /** 记录一次远程升级成功，并同步版本时间，避免下次启动被误判为外部安装。 */
    private static void rememberRemoteUpgrade(Context context, String version) {
        try {
            android.content.pm.PackageInfo pi = context.getPackageManager()
                    .getPackageInfo(context.getPackageName(), 0);
            prefs(context).edit().putString(K_LAST_UP_VERSION, version == null ? "" : version)
                    .putLong(K_LAST_UP_AT, System.currentTimeMillis())
                    .putString(K_LAST_UP_SOURCE, "remote")
                    .putInt(K_LAST_VERSION, pi.versionCode)
                    .putLong(K_LAST_UPDATE_TIME, pi.lastUpdateTime).apply();
        } catch (Exception ignore) {
        }
    }

    public static JSONObject installLocal(Context context, File apk, boolean force) throws Exception {
        PackageManager pm = context.getPackageManager();
        String pkg = context.getPackageName();
        PackageInfo current = pm.getPackageInfo(pkg, PackageManager.GET_SIGNATURES);
        PackageInfo archive = pm.getPackageArchiveInfo(apk.getAbsolutePath(), PackageManager.GET_SIGNATURES);
        if (archive == null || archive.signatures == null || archive.signatures.length == 0) {
            throw new IllegalArgumentException("BAD_APK");
        }
        if (!pkg.equals(archive.packageName)) throw new IllegalArgumentException("PACKAGE_MISMATCH");
        if (archive.versionCode < current.versionCode) throw new IllegalArgumentException("DOWNGRADE_BLOCKED");
        if (archive.versionCode == current.versionCode && !force) {
            throw new IllegalArgumentException("SAME_VERSION");
        }
        if (!signatureHash(current).equals(signatureHash(archive))) {
            throw new IllegalArgumentException("SIGNATURE_MISMATCH");
        }
        markLocalInstall(context);
        scheduleWebRestart(context);
        install(context, apk, pkg, "local-" + System.currentTimeMillis());
        JSONObject o = new JSONObject();
        o.put("ok", true);
        o.put("silent", Build.VERSION.SDK_INT >= 22);
        o.put("versionCode", archive.versionCode);
        o.put("versionName", String.valueOf(archive.versionName));
        return o;
    }

    /**
     * 本机升级会杀掉进程，MY_PACKAGE_REPLACED 只尝试一次；
     * 这里再安排两次延迟广播，确保 Web 服务在新进程里被拉起。
     */
    private static void scheduleWebRestart(Context context) {
        scheduleWebRestart(context, 0x51, 20_000L);
        scheduleWebRestart(context, 0x52, 60_000L);
    }

    private static void scheduleWebRestart(Context context, int requestCode, long delayMs) {
        try {
            AlarmManager am = (AlarmManager) context.getSystemService(Context.ALARM_SERVICE);
            if (am == null) return;
            Intent intent = new Intent(context, BootReceiver.class)
                    .setAction(BootReceiver.ACTION_POST_UPDATE_RESTART);
            int flags = PendingIntent.FLAG_UPDATE_CURRENT;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                flags |= PendingIntent.FLAG_IMMUTABLE;
            }
            PendingIntent pi = PendingIntent.getBroadcast(context, requestCode, intent, flags);
            am.set(AlarmManager.ELAPSED_REALTIME_WAKEUP,
                    SystemClock.elapsedRealtime() + delayMs, pi);
        } catch (Exception e) {
            Log.w(TAG, "schedule post-update web restart failed", e);
        }
    }

    private static String signatureHash(PackageInfo info) {
        if (info.signatures == null || info.signatures.length == 0) return "";
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] d = md.digest(info.signatures[0].toByteArray());
            StringBuilder sb = new StringBuilder();
            for (byte b : d) sb.append(String.format("%02x", b));
            return sb.toString();
        } catch (Exception e) {
            return "";
        }
    }

    private static String sha256File(File file) throws Exception {
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        try (InputStream in = new FileInputStream(file)) {
            byte[] buf = new byte[64 * 1024];
            int n;
            while ((n = in.read(buf)) > 0) md.update(buf, 0, n);
        }
        StringBuilder sb = new StringBuilder();
        for (byte b : md.digest()) sb.append(String.format("%02x", b));
        return sb.toString();
    }
}
