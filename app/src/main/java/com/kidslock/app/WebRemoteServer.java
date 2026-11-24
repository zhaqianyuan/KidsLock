package com.kidslock.app;

import android.Manifest;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.os.Build;
import android.os.PowerManager;
import android.provider.Settings;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.drawable.Drawable;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.util.Log;

import androidx.core.app.NotificationManagerCompat;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.UnsupportedEncodingException;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * 内嵌的极简 HTTP 服务：局域网内用电脑/手机浏览器远程设置儿童锁屏。
 *
 * 安全：所有页面都需要家长 PIN 登录（会话 30 分钟），只适合可信家庭局域网。
 */
public class WebRemoteServer {

    private static final String TAG = "WebRemote";
    private static final Map<String, String> DEFAULT_SUBJECT_PREFIX = new HashMap<>();
    static {
        DEFAULT_SUBJECT_PREFIX.put("语文", "chinese");
        DEFAULT_SUBJECT_PREFIX.put("数学", "math");
        DEFAULT_SUBJECT_PREFIX.put("英语", "english");
        DEFAULT_SUBJECT_PREFIX.put("荷兰语", "dutch");
        DEFAULT_SUBJECT_PREFIX.put("物理", "physics");
        DEFAULT_SUBJECT_PREFIX.put("化学", "chemistry");
        DEFAULT_SUBJECT_PREFIX.put("生物", "biology");
        DEFAULT_SUBJECT_PREFIX.put("历史", "history");
        DEFAULT_SUBJECT_PREFIX.put("地理", "geography");
        DEFAULT_SUBJECT_PREFIX.put("道德与法治", "moral");
        DEFAULT_SUBJECT_PREFIX.put("科学", "science");
        DEFAULT_SUBJECT_PREFIX.put("政治", "politics");
    }
    private static final long SESSION_MS = 30 * 60 * 1000L;
    private static final int WEB_MAX_PIN_FAILS = 5;
    private static final long WEB_PIN_FAIL_WINDOW_MS = 5 * 60 * 1000L;
    private static final long WEB_PIN_BASE_LOCK_MS = 60 * 1000L;
    private static final long WEB_PIN_MAX_LOCK_MS = 30 * 60 * 1000L;
    private static final int WEB_MAX_TRACKED_IPS = 500;

    private static final class WebLoginAttempt {
        int failures;
        long windowStart;
        long lockedUntil;
        int lockLevel;
    }

    private final Context context;
    private final int port;
    private final PrefManager pref;
    private QuestionBank bank;

    static final class ApiException extends Exception {
        final int status;
        final String code;
        final String field;

        ApiException(int status, String code, String field) {
            this(status, code, field, AdminMessages.get("errors", code));
        }

        ApiException(int status, String code, String field, String message) {
            super(message);
            this.status = status;
            this.code = code;
            this.field = field;
        }
    }
    private final Map<String, Long> sessions = new HashMap<>();
    private final Map<String, WebLoginAttempt> webLoginAttempts = new HashMap<>();
    private final SharedPreferences sessionPrefs;
    /** 一次性提示消息（session token -> msg），刷新页面后不再重复显示。 */
    private final Map<String, String> flashMessages = new HashMap<>();
    private final Map<String, byte[]> appIconMemory = new HashMap<>();
    private File appIconDir;

    private ServerSocket serverSocket;
    private Thread acceptThread;
    private volatile boolean running;

    public WebRemoteServer(Context context, int port) {
        this.context = context.getApplicationContext();
        this.port = port;
        this.pref = new PrefManager(this.context);
        this.sessionPrefs = this.context.getSharedPreferences("kidslock_web_sessions", Context.MODE_PRIVATE);
        loadSessions();
        this.bank = QuestionBank.loadFromAssets(this.context);
        AdminMessages.init(this.context);
        DashboardMessages.init(this.context);
    }

    public int getPort() {
        return port;
    }

    public void start() throws IOException {
        ServerSocket socket = new ServerSocket();
        socket.setReuseAddress(true);
        socket.bind(new InetSocketAddress(port));
        serverSocket = socket;
        running = true;
        acceptThread = new Thread(new Runnable() {
            @Override
            public void run() {
                acceptLoop();
            }
        }, "kidslock-web");
        acceptThread.start();
    }

    public void stop() {
        running = false;
        try {
            if (serverSocket != null) serverSocket.close();
        } catch (Exception ignore) {
        }
        serverSocket = null;
    }

    private void acceptLoop() {
        while (running) {
            try {
                Socket socket = serverSocket.accept();
                socket.setSoTimeout(10000);
                final Socket client = socket;
                new Thread(new Runnable() {
                    @Override
                    public void run() {
                        handle(client);
                    }
                }, "kidslock-web-conn").start();
            } catch (Exception e) {
                if (running) {
                    try {
                        Thread.sleep(200);
                    } catch (InterruptedException ignore) {
                    }
                }
            }
        }
    }

    // ==================== HTTP ====================

    private void handle(Socket socket) {
        try (Socket s = socket) {
            String clientIp = "unknown";
            try {
                if (s.getInetAddress() != null) {
                    clientIp = s.getInetAddress().getHostAddress();
                }
            } catch (Exception ignore) {
            }
            InputStream in = s.getInputStream();
            OutputStream out = s.getOutputStream();

            String requestLine = readLine(in);
            if (requestLine == null) return;
            String[] parts = requestLine.split(" ");
            if (parts.length < 2) return;
            String method = parts[0].toUpperCase(Locale.US);
            String target = parts[1];

            Map<String, String> headers = readHeaders(in);
            Map<String, String> params = new HashMap<>();

            String path = target;
            int queryIndex = target.indexOf('?');
            if (queryIndex >= 0) {
                path = target.substring(0, queryIndex);
                params.putAll(parseForm(target.substring(queryIndex + 1)));
            }

            int contentLength = 0;
            try {
                contentLength = Integer.parseInt(value(headers, "content-length"));
            } catch (Exception ignore) {
            }
            byte[] body = new byte[0];
            if (contentLength > 0 && contentLength < 500000) {
                body = new byte[contentLength];
                int filled = 0;
                while (filled < contentLength) {
                    int read = in.read(body, filled, contentLength - filled);
                    if (read < 0) break;
                    filled += read;
                }
                if ("POST".equals(method) && !path.startsWith("/api/questions") && !path.startsWith("/api/subjects") && !path.startsWith("/api/import")) {
                    params.putAll(parseForm(new String(body, 0, filled, StandardCharsets.UTF_8)));
                }
            }

            String session = sessionToken(headers);

            if ("/".equals(path) && "GET".equals(method)) {
                if (session != null) redirect(out, "/dashboard");
                else writeHtml(out, 200, "OK", loginPage(""));
                return;
            }
            if ("/login".equals(path) && "POST".equals(method)) {
                handleLogin(out, params, clientIp);
                return;
            }
            if ("/logout".equals(path)) {
                if (session != null) {
                    synchronized (sessions) {
                        sessions.remove(session);
                    }
                    removePersistedSession(session);
                    synchronized (flashMessages) {
                        flashMessages.remove(session);
                    }
                }
                redirect(out, "/");
                return;
            }
            if ("/message".equals(path) && "POST".equals(method)) {
                if (session == null) {
                    redirect(out, "/");
                    return;
                }
                String text = value(params, "message").trim();
                if (text.isEmpty()) {
                    setFlash(session, DashboardMessages.get("MESSAGE_EMPTY"));
                } else {
                    if (text.length() > 500) text = text.substring(0, 500);
                    Log.d(TAG, "message received len=" + text.length()
                            + ", locked=" + pref.isLocked());
                    PromptManager.showMessage(context, text);
                    setFlash(session, pref.isLocked()
                            ? DashboardMessages.get("MESSAGE_QUEUED")
                            : DashboardMessages.get("MESSAGE_SENT"));
                }
                redirect(out, "/dashboard");
                return;
            }
            if ("/child-lock".equals(path) && "POST".equals(method)) {
                if (session == null) {
                    redirect(out, "/");
                    return;
                }
                remoteChildLock();
                setFlash(session, DashboardMessages.get("CHILD_MODE_ON"));
                redirect(out, "/dashboard");
                return;
            }
            if ("/toggle-mode".equals(path) && "POST".equals(method)) {
                if (session == null) {
                    redirect(out, "/");
                    return;
                }
                boolean toParent = pref.isChildMode();
                applyMode(toParent, pref.isLocked() && pref.isDailyLimitReached());
                setFlash(session, context.getString(toParent
                        ? R.string.web_flash_mode_parent : R.string.web_flash_mode_child));
                redirect(out, "/dashboard");
                return;
            }
            if ("/unlock".equals(path) && "POST".equals(method)) {
                if (session == null) {
                    redirect(out, "/");
                    return;
                }
                if (pref.isLocked()) {
                    remoteUnlock();
                    setFlash(session, DashboardMessages.get("REMOTE_UNLOCKED"));
                    redirect(out, "/dashboard");
                } else {
                    setFlash(session, DashboardMessages.get("NOT_LOCKED"));
                    redirect(out, "/dashboard");
                }
                return;
            }
            if (("/admin.css".equals(path) || "/builtin-admin.css".equals(path)) && "GET".equals(method)) {
                writeAsset(out, "admin.css", "text/css; charset=utf-8");
                return;
            }
            if ("/common.css".equals(path) && "GET".equals(method)) {
                writeAsset(out, "common.css", "text/css; charset=utf-8");
                return;
            }
            if ("/common.js".equals(path) && "GET".equals(method)) {
                writeAsset(out, "common.js", "application/javascript; charset=utf-8");
                return;
            }
            if ("/admin-common.js".equals(path) && "GET".equals(method)) {
                writeAsset(out, "admin-common.js", "application/javascript; charset=utf-8");
                return;
            }
            if ("/admin-core.js".equals(path) && "GET".equals(method)) {
                writeAsset(out, "admin-core.js", "application/javascript; charset=utf-8");
                return;
            }
            if ("/admin-page.js".equals(path) && "GET".equals(method)) {
                writeAsset(out, "admin-page.js", "application/javascript; charset=utf-8");
                return;
            }
            if ("/admin-boot.js".equals(path) && "GET".equals(method)) {
                writeAsset(out, "admin-boot.js", "application/javascript; charset=utf-8");
                return;
            }
            if ("/admin-mastery.js".equals(path) && "GET".equals(method)) {
                writeAsset(out, "admin-mastery.js", "application/javascript; charset=utf-8");
                return;
            }
            if ("/admin-api.js".equals(path) && "GET".equals(method)) {
                writeAsset(out, "admin-api.js", "application/javascript; charset=utf-8");
                return;
            }
            if ("/admin-question-form.js".equals(path) && "GET".equals(method)) {
                writeAsset(out, "admin-question-form.js", "application/javascript; charset=utf-8");
                return;
            }
            if ("/admin-subject-panel.js".equals(path) && "GET".equals(method)) {
                writeAsset(out, "admin-subject-panel.js", "application/javascript; charset=utf-8");
                return;
            }
            if ("/admin-import-panel.js".equals(path) && "GET".equals(method)) {
                writeAsset(out, "admin-import-panel.js", "application/javascript; charset=utf-8");
                return;
            }
            if ("/admin-shell.js".equals(path) && "GET".equals(method)) {
                writeAsset(out, "admin-shell.js", "application/javascript; charset=utf-8");
                return;
            }
            if ("/builtin-admin".equals(path) && "GET".equals(method)) {
                if (session == null) {
                    redirect(out, "/");
                    return;
                }
                handleBuiltinPage(out);
                return;
            }
            if (path.startsWith("/api/questions") || path.startsWith("/api/subjects") || path.startsWith("/api/import") || path.startsWith("/api/export") || path.startsWith("/api/admin/") || "/api/restore".equals(path) || "/api/reset".equals(path) || "/api/mastery".equals(path) || "/api/mastery/reset".equals(path)) {
                if (session == null) {
                    writeJson(out, 401, "{\"ok\":false,\"error\":" + JSONObject.quote(AdminMessages.get("errors", "UNAUTHORIZED")) + "}");
                    return;
                }
                handleBuiltinApi(out, path, method, params, body);
                return;
            }
            if ("/dashboard".equals(path) && "GET".equals(method)) {
                if (session == null) {
                    redirect(out, "/");
                    return;
                }
                writeHtml(out, 200, "OK", dashboardPage(takeFlash(session)));
                return;
            }
            if ("/settings".equals(path) && "GET".equals(method)) {
                if (session == null) {
                    redirect(out, "/");
                    return;
                }
                int grade = clamp(parseInt(value(params, "grade"), pref.getGrade()), 1, 9);
                writeHtml(out, 200, "OK", settingsPage(grade, takeFlash(session)));
                return;
            }
            if ("/reset-reward".equals(path) && "POST".equals(method)) {
                if (session == null) {
                    redirect(out, "/");
                    return;
                }
                pref.resetRewardRemaining();
                boolean locked = pref.isDailyLimitReached();
                if (locked) {
                    LockService.requestLockNow(context);
                }
                setFlash(session, locked ? context.getString(R.string.web_flash_reward_reset_locked) : context.getString(R.string.web_flash_reward_reset));
                redirect(out, "/dashboard");
                return;
            }
            if ("/logs".equals(path) && "GET".equals(method)) {
                if (session == null) {
                    redirect(out, "/");
                    return;
                }
                writeHtml(out, 200, "OK", logsPage(params, session));
                return;
            }
            if ("/logs/settings".equals(path) && "POST".equals(method)) {
                if (session == null) {
                    redirect(out, "/");
                    return;
                }
                int days = clamp(parseInt(value(params, "retention_days"), pref.getLogRetentionDays()), 1, 365);
                boolean logEnabled = params.containsKey("log_enabled");
                pref.setLogRetentionDays(days);
                pref.setLogEnabled(logEnabled);
                if (!logEnabled) {
                    LogStore.get(context).closeAllOpenSessions(System.currentTimeMillis());
                }
                Set<String> logApps = new HashSet<>();
                for (String key : params.keySet()) {
                    if (key != null && key.startsWith("logapp_")) {
                        String pkg = key.substring("logapp_".length()).trim();
                        if (!pkg.isEmpty()) logApps.add(pkg);
                    }
                }
                pref.setLoggedApps(logApps);
                LogStore.get(context).cleanup(days);
                setFlash(session, context.getString(R.string.web_flash_logs_saved));
                redirect(out, "/logs");
                return;
            }
            if ("/logs/clear".equals(path) && "POST".equals(method)) {
                if (session == null) {
                    redirect(out, "/");
                    return;
                }
                LogStore.get(context).cleanup(1);
                setFlash(session, context.getString(R.string.web_flash_logs_cleared));
                redirect(out, "/logs");
                return;
            }
            if ("/save".equals(path) && "POST".equals(method)) {
                if (session == null) {
                    redirect(out, "/");
                    return;
                }
                int saveGrade = clamp(parseInt(value(params, "grade"), pref.getGrade()), 1, 9);
                List<String> saveSubjects = bank.gradeSubjects(saveGrade);
                boolean hasSubject = false;
                for (int i = 0; i < saveSubjects.size(); i++) {
                    if (params.containsKey("sub" + i)) { hasSubject = true; break; }
                }
                if (!hasSubject) {
                    setFlash(session, DashboardMessages.get("SUBJECT_REQUIRED"));
                    redirect(out, "/settings");
                    return;
                }
                String warning = applySettings(params);
                setFlash(session, warning == null ? DashboardMessages.get("SAVED") : warning);
                redirect(out, "/settings");
                return;
            }
            if ("/app-icon".equals(path) && "GET".equals(method)) {
                if (session == null) {
                    writeHtml(out, 404, "Not Found", "");
                    return;
                }
                byte[] icon = appIcon(value(params, "pkg"));
                if (icon == null) {
                    writeHtml(out, 404, "Not Found", "");
                } else {
                    writePng(out, icon);
                }
                return;
            }
            if ("/favicon.ico".equals(path)) {
                writeHtml(out, 404, "Not Found", "");
                return;
            }
            writeHtml(out, 404, "Not Found", "<html><body>404</body></html>");
        } catch (Exception e) {
            Log.w(TAG, "handle failed", e);
        }
    }

    private void handleLogin(OutputStream out, Map<String, String> params, String clientIp) throws IOException {
        String ip = clientIp == null || clientIp.isEmpty() ? "unknown" : clientIp;
        long lockRemaining = webLockRemaining(ip);
        if (lockRemaining > 0) {
            long sec = Math.max(1, lockRemaining / 1000);
            writeHtml(out, 200, "OK", loginPage(DashboardMessages.get("PIN_RETRY", "seconds", String.valueOf(sec))));
            return;
        }
        String pin = value(params, "pin").trim();
        if (pin.equals(pref.getParentPin())) {
            resetWebFailures(ip);
            String token = UUID.randomUUID().toString().replace("-", "");
            long expireAt = System.currentTimeMillis() + SESSION_MS;
            synchronized (sessions) {
                sessions.put(token, expireAt);
            }
            persistSession(token, expireAt);
            String cookie = "Set-Cookie: KIDSWEB=" + token + "; Path=/; HttpOnly; Max-Age=86400\r\n";
            writeHtml(out, 302, "Found", "", cookie + "Location: /dashboard\r\n");
        } else {
            recordWebFailure(ip);
            writeHtml(out, 200, "OK", loginPage(DashboardMessages.get("PIN_WRONG")));
        }
    }

    /** Web 登录按来源 IP 独立限速；锁定期内不累加、不续期。 */
    private long webLockRemaining(String ip) {
        synchronized (webLoginAttempts) {
            WebLoginAttempt a = webLoginAttempts.get(ip);
            if (a == null) return 0;
            long now = System.currentTimeMillis();
            long remain = a.lockedUntil - now;
            if (remain <= 0 && now - a.windowStart > WEB_PIN_FAIL_WINDOW_MS) {
                webLoginAttempts.remove(ip);
                return 0;
            }
            return Math.max(0, remain);
        }
    }

    private void recordWebFailure(String ip) {
        long now = System.currentTimeMillis();
        synchronized (webLoginAttempts) {
            WebLoginAttempt a = webLoginAttempts.get(ip);
            if (a == null) {
                a = new WebLoginAttempt();
                a.windowStart = now;
                webLoginAttempts.put(ip, a);
            }
            if (now - a.windowStart > WEB_PIN_FAIL_WINDOW_MS && a.lockedUntil <= now) {
                a.failures = 0;
                a.windowStart = now;
            }
            a.failures++;
            if (a.failures >= WEB_MAX_PIN_FAILS) {
                a.lockLevel = Math.min(5, a.lockLevel + 1);
                long lockMs = WEB_PIN_BASE_LOCK_MS * (1L << (a.lockLevel - 1));
                a.lockedUntil = now + Math.min(lockMs, WEB_PIN_MAX_LOCK_MS);
                a.failures = 0;
                a.windowStart = now;
            }
            if (webLoginAttempts.size() > WEB_MAX_TRACKED_IPS) {
                for (String key : new ArrayList<>(webLoginAttempts.keySet())) {
                    WebLoginAttempt old = webLoginAttempts.get(key);
                    if (old != null && old.lockedUntil <= now
                            && now - old.windowStart > WEB_PIN_FAIL_WINDOW_MS) {
                        webLoginAttempts.remove(key);
                    }
                }
            }
        }
    }

    private void resetWebFailures(String ip) {
        synchronized (webLoginAttempts) {
            webLoginAttempts.remove(ip);
        }
    }

    /** 设置一次性提示，仅下一次页面渲染显示。 */
    private void setFlash(String token, String message) {
        if (token == null) return;
        synchronized (flashMessages) {
            flashMessages.put(token, message);
        }
    }

    /** 取出并清除一次性提示。 */
    private String takeFlash(String token) {
        if (token == null) return "";
        synchronized (flashMessages) {
            String msg = flashMessages.remove(token);
            return msg == null ? "" : msg;
        }
    }

    private void loadSessions() {
        long now = System.currentTimeMillis();
        Map<String, ?> all = sessionPrefs.getAll();
        synchronized (sessions) {
            for (Map.Entry<String, ?> entry : all.entrySet()) {
                if (!(entry.getValue() instanceof Long)) continue;
                long expire = (Long) entry.getValue();
                if (expire > now) {
                    sessions.put(entry.getKey(), expire);
                } else {
                    sessionPrefs.edit().remove(entry.getKey()).apply();
                }
            }
        }
    }

    private void persistSession(String token, long expireAt) {
        sessionPrefs.edit().putLong(token, expireAt).apply();
    }

    private void removePersistedSession(String token) {
        sessionPrefs.edit().remove(token).apply();
    }

    private String sessionToken(Map<String, String> headers) {
        String cookie = value(headers, "cookie");
        if (cookie.isEmpty()) return null;
        String token = null;
        for (String part : cookie.split(";")) {
            String item = part.trim();
            if (item.startsWith("KIDSWEB=")) {
                token = item.substring("KIDSWEB=".length());
                break;
            }
        }
        if (token == null) return null;
        synchronized (sessions) {
            Long expire = sessions.get(token);
            if (expire != null && expire > System.currentTimeMillis()) {
                long renewed = System.currentTimeMillis() + SESSION_MS;
                sessions.put(token, renewed);
                persistSession(token, renewed);
                return token;
            }
            sessions.remove(token);
            removePersistedSession(token);
        }
        return null;
    }

    // ==================== 设置保存 ====================

    /** 远程家长解锁：与锁屏页家长 PIN 解锁一致，进入自由观看并关闭锁屏页。 */
    private void remoteUnlock() {
        if (pref.isDailyLimitReached()) {
            pref.startReward(pref.getRewardMinutes());
        }
        pref.setLocked(false);
        pref.setHomeAliasEnabled(context, false);
        pref.startTimer(pref.getIntervalMinutes());
        try {
            LockService.requestFreeWindow(context);
        } catch (Exception ignore) {
        }
        try {
            Intent intent = new Intent(LockScreenActivity.ACTION_REMOTE_UNLOCK);
            intent.setPackage(context.getPackageName());
            context.sendBroadcast(intent);
        } catch (Exception ignore) {
        }

    }

    /** Web 远程立即进入孩子模式并锁屏。 */
    private void remoteChildLock() {
        pref.setMode(PrefManager.MODE_CHILD);
        pref.setLocked(true);
        pref.setHomeAliasEnabled(context, true);
        pref.stopTimer();
        try {
            KeepAlive.startService(context, null);
        } catch (Exception ignore) {
        }
        try {
            Intent intent = new Intent(context, LockScreenActivity.class);
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
            context.startActivity(intent);
        } catch (Exception ignore) {
        }
    }

    private static String scopeEditionParameter(List<String> subjects,
                                                Map<String, String> editions) {
        if (subjects == null || subjects.isEmpty() || editions == null) return "";
        boolean hasEmpty = false, allSame = true;
        String first = null;
        StringBuilder aligned = new StringBuilder();
        for (int i = 0; i < subjects.size(); i++) {
            String edition = editions.get(subjects.get(i));
            if (edition == null) edition = "";
            if (i > 0) aligned.append(',');
            aligned.append(edition);
            if (edition.isEmpty()) hasEmpty = true;
            else if (first == null) first = edition;
            else if (!first.equals(edition)) allSame = false;
        }
        if (first == null) return "";
        if (!hasEmpty && allSame) return first;
        return aligned.toString();
    }

    /** 年级切换后清空不在新年级列表中的学科/版本。 */
    private void normalizeScopeForGrade(int grade) {        List<String> all = bank.gradeSubjects(grade);
        Map<String, List<String>> validEditions = new HashMap<>();
        for (String subject : all) {
            validEditions.put(subject, bank.editionsForSubject(grade, subject));
        }
        pref.normalizeScopeForGrade(all, validEditions);
    }

    private String applySettings(Map<String, String> p) {
        int grade = clamp(parseInt(value(p, "grade"), pref.getGrade()), 1, 9);
        int interval = clamp(parseInt(value(p, "interval"), pref.getIntervalMinutes()), 1, 120);
        int unlock = clamp(parseInt(value(p, "unlock"), pref.getUnlockCount()), 1, 20);
        int wrongSec = clamp(parseInt(value(p, "wrong_sec"), pref.getWrongDelaySeconds()), 1, 60);
        boolean online = p.containsKey("online");
        boolean parent = "parent".equals(value(p, "mode"));
        boolean manual = "manual".equals(value(p, "wrong"));
        boolean dailyOn = p.containsKey("daily_on");
        int dailyHour = clamp(parseInt(value(p, "daily_hour"), 0), 0, 23);
        int dailyMin = clamp(parseInt(value(p, "daily_min"), 0), 0, 59);
        int dailyTotal = dailyHour * 60 + dailyMin;
        int rewardHour = clamp(parseInt(value(p, "reward_hour"), pref.getRewardMinutes() / 60), 0, 23);
        int rewardMin = clamp(parseInt(value(p, "reward_min"), pref.getRewardMinutes() % 60), 0, 59);
        int rewardTotal = Math.max(1, Math.min(1439, rewardHour * 60 + rewardMin));
        boolean challengeOn = p.containsKey("challenge_on");
        int challengeQuestions = clamp(parseInt(value(p, "challenge_questions"), pref.getChallengeQuestions()), 1, 100);
        int challengeMaxWrong = clamp(parseInt(value(p, "challenge_max_wrong"), pref.getChallengeMaxWrong()), 0, 50);
        boolean wasDailyLocked = pref.isLocked() && pref.isDailyLimitReached();

        pref.setDailyLimitMinutes(dailyTotal);
        pref.setDailyLimitEnabled(dailyOn && dailyTotal > 0);
        pref.setRewardMinutes(rewardTotal);
        pref.setChallengeEnabled(challengeOn);
        pref.setChallengeQuestions(challengeQuestions);
        pref.setChallengeMaxWrong(challengeMaxWrong);

        pref.setGrade(grade);
        normalizeScopeForGrade(grade);
        pref.setIntervalMinutes(interval);
        pref.setUnlockCount(unlock);
        pref.setWrongAdvanceMode(manual ? PrefManager.WRONG_ADVANCE_MANUAL : PrefManager.WRONG_ADVANCE_DELAY);
        pref.setWrongDelaySeconds(wrongSec);
        pref.setOnline(online);
        pref.setServerUrl(value(p, "server_url").trim());
        pref.setChildId(value(p, "child_id").trim());

        List<String> subjects = bank.gradeSubjects(grade);
        List<String> chosen = new ArrayList<>();
        for (int i = 0; i < subjects.size(); i++) {
            if (p.containsKey("sub" + i)) chosen.add(subjects.get(i));
        }
        if (chosen.isEmpty() && !subjects.isEmpty()) chosen.add(subjects.get(0));
        pref.setSelectedSubjects(chosen, subjects);
        for (int i = 0; i < subjects.size(); i++) {
            pref.setSubjectEdition(subjects.get(i), value(p, "ed" + i));
        }

        String customHome = value(p, "custom_home_pkg").trim();
        pref.setCustomHomePackage(customHome);
        String warning = "";
        boolean appBlock = p.containsKey("app_block");
        if (appBlock && !isAccessibilityEnabled()) {
            warning = context.getString(R.string.web_warn_app_block_saved);
        }
        pref.setAppBlockEnabled(appBlock);
        Set<String> blocked = new HashSet<>();
        for (String key : p.keySet()) {
            if (key != null && key.startsWith("blocked_")) {
                String pkg = key.substring("blocked_".length());
                if (!pkg.isEmpty()) blocked.add(pkg);
            }
        }
        if (!customHome.isEmpty()) blocked.remove(customHome);
        pref.setBlockedApps(blocked);
        boolean titleBlock = p.containsKey("title_block");
        if (titleBlock && (!isAccessibilityEnabled() || !isNotificationAccessEnabled())) {
            String missing = context.getString(R.string.web_warn_title_block_saved);
            warning = warning.isEmpty() ? missing : warning + "；" + missing;
        }
        pref.setTitleBlockEnabled(titleBlock);
        pref.setTitleBlockKeywords(value(p, "title_keywords"));
        Set<String> titleApps = new HashSet<>();
        for (String key : p.keySet()) {
            if (key != null && key.startsWith("titleapp_")) {
                String pkg = key.substring("titleapp_".length());
                if (!pkg.isEmpty()) titleApps.add(pkg);
            }
        }
        if (!customHome.isEmpty()) titleApps.remove(customHome);
        pref.setTitleBlockApps(titleApps);
        if (p.containsKey("desktop_apps_present")) {
            Set<String> desktopApps = new HashSet<>();
            for (String key : p.keySet()) {
                if (key != null && key.startsWith("deskapp_")) {
                    String pkg = key.substring("deskapp_".length());
                    if (!pkg.isEmpty()) desktopApps.add(pkg);
                }
            }
            pref.setAppFilter(desktopApps);
        }
        applyMode(parent, wasDailyLocked);
        return warning.isEmpty() ? null : warning;
    }


    /** 应用运行模式切换：设置页保存与「切换模式」按钮共用。 */
    private void applyMode(boolean parent, boolean wasDailyLocked) {
        pref.setMode(parent ? PrefManager.MODE_PARENT : PrefManager.MODE_CHILD);
        if (!parent) {
            if (wasDailyLocked) {
                if (!pref.isDailyLimitReached()) remoteUnlock();
            } else {
                pref.setLocked(false);
                pref.setHomeAliasEnabled(context, false);
                pref.startTimer(pref.getIntervalMinutes());
                KeepAlive.startService(context, null);
            }
        } else {
            pref.setLocked(false);
            pref.setHomeAliasEnabled(context, false);
            pref.stopTimer();
            try {
                context.stopService(new Intent(context, LockService.class));
            } catch (Exception ignore) {
            }
            try {
                Intent intent = new Intent(LockScreenActivity.ACTION_REMOTE_UNLOCK);
                intent.setPackage(context.getPackageName());
                intent.putExtra(LockScreenActivity.EXTRA_REMOTE_FORCE_FINISH, true);
                context.sendBroadcast(intent);
            } catch (Exception ignore) {
            }
        }
    }

    private boolean isAccessibilityEnabled() {
        return AccessibilityUtils.isEnabled(context);
    }

    private boolean isNotificationAccessEnabled() {
        try {
            ComponentName cn = new ComponentName(context, NowPlayingService.class);
            String enabled = Settings.Secure.getString(context.getContentResolver(),
                    "enabled_notification_listeners");
            return enabled != null && (enabled.contains(cn.flattenToString())
                    || enabled.contains(cn.flattenToShortString()));
        } catch (Exception e) {
            return false;
        }
    }

    private boolean canDrawOverlays() {
        return Build.VERSION.SDK_INT < Build.VERSION_CODES.M || Settings.canDrawOverlays(context);
    }

    private boolean areNotificationsAllowed() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
                && context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) {
            return false;
        }
        try {
            return NotificationManagerCompat.from(context).areNotificationsEnabled();
        } catch (Exception e) {
            return false;
        }
    }

    private String statusLine(String label, boolean ok, String okText, String badText) {
        return "<div>" + esc(label) + "：<span style=\"color:"
                + (ok ? "#2a9d5c" : "#e63946") + "\">"
                + esc(ok ? okText : badText) + "</span></div>";
    }

    // ==================== 日志页面 ====================

    private String logsPage(Map<String, String> params, String session) {
        LogStore store = LogStore.get(context);
        long now = System.currentTimeMillis();
        boolean appKind = "app".equals(value(params, "kind"));
        long from = parseLogDate(value(params, "from"), now - 7L * 24 * 60 * 60 * 1000L, false);
        long to = parseLogDate(value(params, "to"), now, true);
        if (from > to) {
            long tmp = from;
            from = to;
            to = tmp;
        }
        int page = Math.max(0, parseInt(value(params, "page"), 0));
        String sizeParam = value(params, "size").trim();
        int limit = "30".equals(sizeParam) ? 30
                : "50".equals(sizeParam) ? 50
                : "100".equals(sizeParam) ? 100 : 20;
        String type = value(params, "type").trim();
        String pkg = value(params, "pkg").trim();
        String fromText = logDate(from);
        String toText = logDate(to);

        StringBuilder sb = new StringBuilder(pageHead(context.getString(R.string.web_logs_title)));
        sb.append("<h1>").append(esc(context.getString(R.string.web_logs_title))).append("</h1>");
        String flash = takeFlash(session);
        if (!flash.isEmpty()) sb.append("<div class=msg>").append(esc(flash)).append("</div>");

        sb.append("<div style=\"display:flex;gap:8px;flex-wrap:wrap;align-items:center;margin:12px 0\">");
        sb.append("<a href=/logs?kind=answer class=btn-refresh style=text-decoration:none;margin:0;padding:8px 18px>").append(esc(context.getString(R.string.web_answer_logs))).append("</a>");
        sb.append("<a href=/logs?kind=app class=btn-refresh style=text-decoration:none;margin:0;padding:8px 18px>").append(esc(context.getString(R.string.web_app_logs))).append("</a>");
        sb.append("<a href=/dashboard class=btn-refresh style=\"display:inline-block;")
                .append("text-decoration:none;margin:0;padding:8px 18px\">").append(esc(context.getString(R.string.web_back_dashboard))).append("</a>");
        sb.append("</div>");

        sb.append("<form method=get action=/logs class=card>");
        sb.append("<input type=hidden name=kind value=\"").append(appKind ? "app" : "answer").append("\">");
        sb.append("<div class=row><label>").append(esc(context.getString(R.string.web_start_label))).append("<input type=date name=from value=\"").append(fromText).append("\"></label>");
        sb.append("<label>").append(esc(context.getString(R.string.web_end_label))).append("<input type=date name=to value=\"").append(toText).append("\"></label>");
        if (appKind) {
            sb.append("<select name=pkg style=\"width:auto;flex:1 1 220px;min-width:0\"><option value=\"\">").append(esc(context.getString(R.string.web_all_apps))).append("</option>");
            for (ResolveInfo info : webLauncherApps()) {
                if (info.activityInfo == null) continue;
                String p = info.activityInfo.packageName;
                sb.append("<option value=\"").append(esc(p)).append("\"")
                        .append(p.equals(pkg) ? " selected" : "").append(">")
                        .append(esc(appLabel(p))).append("</option>");
            }
            sb.append("</select>");
        } else {
            sb.append("<select name=type style=\"width:auto;flex:1 1 220px;min-width:0\"><option value=\"\">").append(esc(context.getString(R.string.web_all_types))).append("</option>");
            String[] typeCodes = {"active", "interval", "timeout", "challenge"};
            int[] typeLabels = {R.string.log_type_active, R.string.log_type_interval,
                    R.string.log_type_timeout, R.string.log_type_challenge};
            for (int ti = 0; ti < typeCodes.length; ti++) {
                String code = typeCodes[ti];
                String label = context.getString(typeLabels[ti]);
                sb.append("<option value=\"").append(esc(code)).append("\"")
                        .append(code.equals(type) ? " selected" : "").append(">")
                        .append(esc(label)).append("</option>");
            }
            sb.append("</select>");
        }
        sb.append("<button type=submit style=\"width:auto;margin:0;height:42px;padding:0 24px;")
                .append("font-size:16px;box-sizing:border-box;flex:0 0 auto;white-space:nowrap\">").append(esc(context.getString(R.string.web_query))).append("</button>");
        sb.append("</div></form>");

        if (appKind) {
            appLogsTable(sb, store, from, to, pkg, page, limit);
        } else {
            answerLogsTable(sb, store, from, to, type, page, limit);
        }

        sb.append("<div class=card><b>").append(esc(context.getString(R.string.web_log_settings))).append("</b>");
        if (!pref.isLogEnabled()) {
            sb.append("<div class=err>").append(esc(context.getString(R.string.web_logs_disabled))).append("</div>");
        }
        sb.append("<form method=post action=/logs/settings>");
        sb.append("<label><input type=checkbox name=log_enabled value=1")
                .append(pref.isLogEnabled() ? " checked" : "")
                .append("> ").append(esc(context.getString(R.string.web_enable_logs))).append("</label>");
        sb.append("<label>").append(esc(context.getString(R.string.web_retention_days))).append("<input type=number name=retention_days min=1 max=365 value=")
                .append(pref.getLogRetentionDays()).append("></label>");
        sb.append("<p class=hint>").append(esc(context.getString(R.string.web_log_apps_filter_hint))).append("</p>");
        Set<String> logged = pref.getLoggedApps();
        sb.append("<input type=text placeholder=\"" + esc(context.getString(R.string.web_app_block_search)) + "\" ")
                .append("oninput=\"filterAppList('logApps',this.value)\" ")
                .append("style=\"width:100%;box-sizing:border-box;padding:8px;margin:8px 0;")
                .append("border:1px solid #415a77;border-radius:8px\">");
        sb.append("<div id=logApps style=\"max-height:300px;overflow:auto;border:1px solid #415a77;border-radius:8px;padding:8px\">");
        for (ResolveInfo info : webLauncherApps()) {
            if (info.activityInfo == null) continue;
            String p = info.activityInfo.packageName;
            String label = appLabel(p);
            String searchText = (label + " " + p).toLowerCase(Locale.ROOT);
            sb.append("<label data-name=\"").append(esc(searchText))
                    .append("\" style=\"display:block;padding:4px 0\"><input type=checkbox name=logapp_")
                    .append(esc(p)).append(" value=1").append(logged.contains(p) ? " checked" : "")
                    .append("> <img src=\"/app-icon?pkg=").append(esc(p))
                    .append("&v=").append(appIconVersion(p))
                    .append("\" loading=lazy style=\"width:24px;height:24px;vertical-align:middle;")
                    .append("border-radius:4px;margin-right:6px\"> ")
                    .append(esc(label)).append(" <span class=hint>")
                    .append(esc(p)).append("</span></label>");
        }
        sb.append("</div>");
        sb.append("<button type=submit>").append(esc(context.getString(R.string.web_save_log_settings))).append("</button></form>");
        sb.append("<form method=post action=/logs/clear style=\"margin-top:8px\">")
                .append("<button type=submit class=btn-refresh>").append(esc(context.getString(R.string.web_clean_old_logs))).append("</button></form>");
        sb.append("</div>");
        sb.append("<p class=hint>").append(esc(context.getString(R.string.web_retention_current, pref.getLogRetentionDays()))).append("</p>");
        sb.append("<script>function filterAppList(id,q){q=(q||'').toLowerCase();")
                .append("var box=document.getElementById(id);if(!box)return;")
                .append("var labels=box.getElementsByTagName('label');for(var i=0;i<labels.length;i++){")
                .append("var name=labels[i].getAttribute('data-name')||'';")
                .append("labels[i].style.display=name.indexOf(q)>=0?'block':'none';}}</script>");
        if ("1".equals(value(params, "scroll"))) {
            sb.append("<script>window.addEventListener('load',function(){")
                    .append("var e=document.getElementById('logList');")
                    .append("if(e)e.scrollIntoView();});</script>");
        }
        sb.append("</body></html>");
        return sb.toString();
    }

    private String answerResultLabel(String result) {
        if ("complete".equals(result) || "完成".equals(result)) return context.getString(R.string.log_result_complete);
        if ("exit".equals(result) || "退出".equals(result)) return context.getString(R.string.log_result_exit);
        if ("success".equals(result) || "成功".equals(result)) return context.getString(R.string.log_result_success);
        if ("fail".equals(result) || "失败".equals(result)) return context.getString(R.string.log_result_fail);
        if ("abort".equals(result) || "中止".equals(result)) return context.getString(R.string.log_result_abort);
        if ("parent".equals(result) || "家长解锁".equals(result)) return context.getString(R.string.log_result_parent);
        if ("incomplete".equals(result) || "未完成".equals(result)) return context.getString(R.string.log_result_incomplete);
        return result == null ? "" : result;
    }

    private String answerTypeLabel(String type) {
        if (type == null || type.trim().isEmpty()) return "";
        if ("active".equals(type)) return context.getString(R.string.log_type_active);
        if ("interval".equals(type)) return context.getString(R.string.log_type_interval);
        if ("timeout".equals(type)) return context.getString(R.string.log_type_timeout);
        if ("challenge".equals(type)) return context.getString(R.string.log_type_challenge);
        return context.getString(R.string.log_type_unknown);
    }

    private void answerLogsTable(StringBuilder sb, LogStore store, long from, long to,
                                 String type, int page, int limit) {
        List<LogStore.AnswerLog> rows = store.queryAnswers(from, to, type, limit, page * limit);
        int total = store.countAnswers(from, to);
        sb.append("<div class=card id=logList><b>").append(esc(context.getString(R.string.web_answer_logs))).append("</b>");
        sb.append("<div style=\"overflow:auto\"><table style=\"width:100%;border-collapse:collapse;font-size:13px\">");
        sb.append("<tr><th>").append(esc(context.getString(R.string.web_log_start))).append("</th><th>").append(esc(context.getString(R.string.web_log_end))).append("</th><th>").append(esc(context.getString(R.string.web_log_type))).append("</th><th>").append(esc(context.getString(R.string.web_log_total))).append("</th><th>").append(esc(context.getString(R.string.web_log_subjects))).append("</th><th>").append(esc(context.getString(R.string.web_log_correct))).append("</th><th>").append(esc(context.getString(R.string.web_log_wrong))).append("</th><th>").append(esc(context.getString(R.string.web_log_duration))).append("</th><th>").append(esc(context.getString(R.string.web_log_result))).append("</th></tr>");
        for (LogStore.AnswerLog r : rows) {
            sb.append("<tr><td>").append(esc(formatLogTime(r.startedAt))).append("</td><td>")
                    .append(esc(formatLogTime(r.endedAt))).append("</td><td>")
                    .append(esc(answerTypeLabel(r.type))).append("</td><td>").append(r.total).append("</td><td>")
                    .append(esc(formatSubjects(r.subjects))).append("</td><td>").append(r.correct)
                    .append("</td><td>").append(r.wrong).append("</td><td>")
                    .append(esc(formatLogDuration(r.durationSeconds))).append("</td><td>")
                    .append(esc(answerResultLabel(r.result))).append("</td></tr>");
        }
        if (rows.isEmpty()) {
            sb.append("<tr><td colspan=9>").append(esc(context.getString(R.string.web_log_empty))).append("</td></tr>");
        }
        sb.append("</table></div>");
        appendLogPager(sb, "answer", from, to, type, "", page, total, limit);
        sb.append("</div>");
    }

    private void appLogsTable(StringBuilder sb, LogStore store, long from, long to,
                              String pkg, int page, int limit) {
        List<LogStore.AppLog> rows = store.queryApps(from, to, pkg, limit, page * limit);
        int total = store.countApps(from, to);
        sb.append("<div class=card id=logList><b>").append(esc(context.getString(R.string.web_app_logs)))
                .append("</b><div class=hint>").append(esc(context.getString(R.string.web_log_apps_hint))).append("</div>");
        sb.append("<div style=\"overflow:auto\"><table style=\"width:100%;border-collapse:collapse;font-size:13px\">");
        sb.append("<tr><th>").append(esc(context.getString(R.string.web_log_opened))).append("</th><th>").append(esc(context.getString(R.string.web_log_closed))).append("</th><th>").append(esc(context.getString(R.string.web_log_app))).append("</th><th>").append(esc(context.getString(R.string.web_log_title))).append("</th><th>").append(esc(context.getString(R.string.web_log_duration))).append("</th></tr>");
        for (LogStore.AppLog r : rows) {
            sb.append("<tr><td>").append(esc(formatLogTime(r.openedAt))).append("</td><td>")
                    .append(r.closedAt == null ? context.getString(R.string.web_log_in_progress) : esc(formatLogTime(r.closedAt)))
                    .append("</td><td>").append(esc(r.label == null || r.label.isEmpty() ? r.pkg : r.label))
                    .append("</td><td>").append(esc(r.title == null ? "" : r.title))
                    .append("</td><td>").append(esc(formatLogDuration(r.durationSeconds))).append("</td></tr>");
        }
        if (rows.isEmpty()) {
            sb.append("<tr><td colspan=5>").append(esc(context.getString(R.string.web_log_empty))).append("</td></tr>");
        }
        sb.append("</table></div>");
        appendLogPager(sb, "app", from, to, "", pkg, page, total, limit);
        sb.append("</div>");
    }

    private void appendLogPager(StringBuilder sb, String kind, long from, long to,
                                String type, String pkg, int page, int total, int limit) {
        int totalPages = Math.max(1, (total + limit - 1) / limit);
        int startNo = total <= 0 ? 0 : Math.min(total, page * limit + 1);
        int endNo = total <= 0 ? 0 : Math.min(total, (page + 1) * limit);
        String range = total <= 0 ? context.getString(R.string.web_log_range_empty)
                : context.getString(R.string.web_log_range, startNo, endNo);
        sb.append("<div style=\"display:flex;gap:10px;margin-top:10px;align-items:center;")
                .append("flex-wrap:nowrap;overflow-x:auto\">");
        sb.append("<form method=get action=/logs style=\"display:flex;gap:10px;")
                .append("align-items:center;margin:0;flex-wrap:nowrap\">");
        sb.append("<input type=hidden name=kind value=\"").append(esc(kind)).append("\">");
        sb.append("<input type=hidden name=from value=\"").append(logDate(from)).append("\">");
        sb.append("<input type=hidden name=to value=\"").append(logDate(to)).append("\">");
        sb.append("<input type=hidden name=type value=\"").append(esc(type)).append("\">");
        sb.append("<input type=hidden name=pkg value=\"").append(esc(pkg)).append("\">");
        sb.append("<input type=hidden name=scroll value=1>");
        sb.append("<span class=hint style=\"white-space:nowrap\">")
                .append(esc(context.getString(R.string.web_log_entries, total))).append(" · ")
                .append(esc(range)).append(" · ")
                .append(esc(context.getString(R.string.web_log_page_info, page + 1, totalPages))).append("</span>");
        sb.append("<select name=size onchange=\"this.form.submit()\" ")
                .append("style=\"width:auto;padding:6px\">");
        for (int size : new int[]{20, 30, 50, 100}) {
            sb.append("<option value=").append(size)
                    .append(size == limit ? " selected" : "").append(">")
                    .append(esc(context.getString(R.string.web_log_entries, size))).append("</option>");
        }
        sb.append("</select>");
        if (page > 0) {
            sb.append("<a class=btn-refresh style=text-decoration:none;padding:8px 18px href=\"")
                    .append(logsUrl(kind, from, to, type, pkg, page - 1, limit)).append("\">").append(esc(context.getString(R.string.web_log_prev))).append("</a>");
        }
        if ((page + 1) * limit < total) {
            sb.append("<a class=btn-refresh style=text-decoration:none;padding:8px 18px href=\"")
                    .append(logsUrl(kind, from, to, type, pkg, page + 1, limit)).append("\">").append(esc(context.getString(R.string.web_log_next))).append("</a>");
        }
        sb.append("</form></div>");
    }

    private String logsUrl(String kind, long from, long to, String type, String pkg,
                           int page, int limit) {
        return "/logs?kind=" + (kind == null ? "" : kind)
                + "&from=" + logDate(from) + "&to=" + logDate(to)
                + "&type=" + urlEncode(type)
                + "&pkg=" + urlEncode(pkg)
                + "&size=" + limit
                + "&page=" + Math.max(0, page);
    }

    private String urlEncode(String value) {
        try {
            return URLEncoder.encode(value == null ? "" : value, "UTF-8");
        } catch (Exception e) {
            return "";
        }
    }

    private String formatSubjects(String json) {
        try {
            JSONObject obj = new JSONObject(json == null ? "{}" : json);
            StringBuilder sb = new StringBuilder();
            Iterator<String> it = obj.keys();
            while (it.hasNext()) {
                String key = it.next();
                if (sb.length() > 0) sb.append(" ");
                sb.append(key).append(" ").append(obj.optInt(key, 0));
            }
            return sb.toString();
        } catch (Exception e) {
            return json == null ? "" : json;
        }
    }

    private long parseLogDate(String text, long fallback, boolean endOfDay) {
        if (text == null || text.trim().isEmpty()) return fallback;
        try {
            SimpleDateFormat fmt = new SimpleDateFormat("yyyy-MM-dd", Locale.CHINA);
            fmt.setLenient(false);
            Date date = fmt.parse(text.trim());
            if (date == null) return fallback;
            long value = date.getTime();
            return endOfDay ? value + 24L * 60 * 60 * 1000L - 1 : value;
        } catch (Exception e) {
            return fallback;
        }
    }

    private String formatLogDuration(int seconds) {
        int safe = Math.max(0, seconds);
        return safe < 60 ? (safe + context.getString(R.string.web_unit_seconds)) : formatDuration(safe);
    }

    private String formatLogTime(long time) {
        try {
            return new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.CHINA).format(new Date(time));
        } catch (Exception e) {
            return "";
        }
    }

    private String logDate(long time) {
        try {
            return new SimpleDateFormat("yyyy-MM-dd", Locale.CHINA).format(new Date(time));
        } catch (Exception e) {
            return "";
        }
    }

    // ==================== 页面 ====================

    private String pageHead(String title) {
        return "<!doctype html><html lang=\"zh-CN\"><head><meta charset=\"utf-8\">"
                + "<meta name=\"viewport\" content=\"width=device-width,initial-scale=1\">"
                + "<title>" + esc(title) + "</title><style>"
                + "body{font-family:-apple-system,'Segoe UI',Roboto,sans-serif;background:#0d1b2a;color:#e0e1dd;margin:0;padding:16px;max-width:720px;margin:0 auto}"
                + "h1{font-size:20px}h2{font-size:16px;color:#778da9;margin:22px 0 8px}"
                + "label{display:block;margin:10px 0}"
                + "input[type=number],input[type=text],input[type=password],select{width:100%;padding:10px;border-radius:8px;border:1px solid #415a77;background:#1b263b;color:#e0e1dd;font-size:16px;box-sizing:border-box}"
                + ".row{display:flex;gap:12px;flex-wrap:wrap}.row label{margin:0}"
                + ".subject{display:flex;gap:8px;align-items:center;margin:8px 0}.subject select{flex:1}"
                + "button{margin-top:20px;width:100%;padding:14px;font-size:17px;border-radius:10px;border:0;background:#415a77;color:#fff}"
                + ".msg{background:#2a9d5c;padding:10px;border-radius:8px;margin:12px 0}"
                + ".err{background:#e63946;padding:10px;border-radius:8px;margin:12px 0}"
                + ".hint{color:#778da9;font-size:14px;line-height:1.6}"
                + ".card{background:#1b263b;padding:12px;border-radius:10px;margin:12px 0;line-height:1.8}"
                + ".btn-refresh{width:auto;padding:8px 18px;font-size:15px;margin:4px 0 0;background:#415a77;color:#fff;border:0;border-radius:8px}"
                + ".btn-unlock{width:auto;padding:10px 20px;font-size:16px;margin:6px 0;background:#2a9d5c;color:#fff;border:0;border-radius:8px}"
                + "</style></head><body>";
    }

    private String loginPage(String error) {
        StringBuilder sb = new StringBuilder(pageHead(context.getString(R.string.web_title)));
        sb.append("<h1>").append(esc(context.getString(R.string.web_title))).append("</h1>");
        sb.append("<p class=hint>").append(esc(context.getString(R.string.web_login_hint))).append("</p>");
        if (error != null && !error.isEmpty()) {
            sb.append("<div class=err>").append(esc(error)).append("</div>");
        }
        sb.append("<form method=post action=/login>");
        sb.append("<label>").append(esc(context.getString(R.string.web_pin_label))).append("<input type=password name=pin inputmode=numeric maxlength=4 autofocus></label>");
        sb.append("<button type=submit>").append(esc(context.getString(R.string.web_login))).append("</button></form>");
        sb.append("</body></html>");
        return sb.toString();
    }

    private String dashboardPage(String msg) {
        StringBuilder sb = new StringBuilder(pageHead(context.getString(R.string.web_title)));
        sb.append("<h1>").append(esc(context.getString(R.string.web_title))).append("</h1>");
        if (pref.isUsingDefaultPin()) {
            sb.append("<div style=\"background:#e0a800;color:#1b263b;padding:10px;")
                    .append("border-radius:8px;margin:12px 0;font-weight:bold\">")
                    .append(esc(context.getString(R.string.default_pin_warning))).append("</div>");
        }
        if (msg != null && !msg.isEmpty()) {
            sb.append("<div class=msg>").append(esc(msg)).append("</div>");
        }
        // 状态卡片：版本 / 当前模式 / 当前状态与倒计时
        sb.append("<div class=card>");
        sb.append("<div>").append(esc(context.getString(R.string.web_version_label))).append(esc(versionText())).append("</div>");
        sb.append("<div>").append(esc(context.getString(R.string.web_mode_label))).append(esc(context.getString(pref.isChildMode() ? R.string.web_mode_child : R.string.web_mode_parent))).append("</div>");
        String foregroundPkg = pref.getForegroundPackage();
        if (foregroundPkg != null && !foregroundPkg.isEmpty()) {
            sb.append("<div>").append(esc(context.getString(R.string.web_foreground_label))).append(esc(appLabel(foregroundPkg)))
                    .append(" · ").append(esc(foregroundPkg)).append("</div>");
        } else {
            sb.append("<div>").append(esc(context.getString(R.string.web_foreground_unknown))).append("</div>");
        }
        String playingTitle = pref.getNowPlayingTitle();
        String artist = pref.getNowPlayingArtist();
        String playingPkg = pref.getNowPlayingPackage();
        boolean uiFallback = false;
        if ((playingTitle == null || playingTitle.trim().isEmpty())
                && pref.getUiTitle() != null && !pref.getUiTitle().trim().isEmpty()
                && pref.getUiTitlePackage().equals(pref.getForegroundPackage())
                && !pref.getUiTitlePackage().equals(defaultHomePackage())
                && System.currentTimeMillis() - pref.getUiTitleAt() <= 60_000L) {
            playingTitle = pref.getUiTitle();
            playingPkg = pref.getUiTitlePackage();
            artist = "";
            uiFallback = true;
        }
        if (playingTitle != null && !playingTitle.trim().isEmpty()) {
            sb.append("<div>").append(esc(context.getString(R.string.web_playing_label))).append(esc(playingTitle));
            if (artist != null && !artist.trim().isEmpty()) {
                sb.append(" · ").append(esc(artist));
            }
            if (playingPkg != null && !playingPkg.isEmpty()) {
                sb.append(" · ").append(esc(appLabel(playingPkg)));
            }
            if (uiFallback) sb.append(" · " + context.getString(R.string.web_ui_fallback_tag));
            sb.append("</div>");
        } else {
            sb.append("<div>").append(esc(context.getString(R.string.web_playing_unknown))).append("</div>");
        }
        if (pref.isLocked()) {
            if (pref.isRewardActive()) {
                sb.append("<div>").append(esc(context.getString(R.string.web_status_locked_reward,
                        formatRemaining(pref.getRewardRemainingMillis() / 1000L)))).append("</div>");
            } else if (pref.isDailyLimitReached()) {
                String exceeded = formatExceededMinutes(pref.getDailyLimitMinutes());
                if (pref.isChallengeEnabled()) {
                    sb.append("<div>").append(esc(context.getString(R.string.web_status_locked_daily_challenge, exceeded))).append("</div>");
                } else {
                    sb.append("<div>").append(esc(context.getString(R.string.web_status_locked_daily_parent, exceeded))).append("</div>");
                }
            } else if (pref.isDailyLimitEnabled()) {
                sb.append("<div>").append(esc(context.getString(R.string.web_status_locked_daily_remaining,
                        formatRemaining(pref.getDailyRemainingSeconds())))).append("</div>");
            } else {
                sb.append("<div>").append(esc(context.getString(R.string.web_status_locked_wait))).append("</div>");
            }
        } else if (pref.isTimerPaused()) {
            sb.append("<div>").append(esc(context.getString(R.string.web_status_practice))).append("</div>");
        } else if (pref.isTimerActive()) {
            long remain = Math.max(0, pref.getRemainingMillis() / 1000);
            String text = String.format(Locale.CHINA, "%02d:%02d", remain / 60, remain % 60);
            sb.append("<div>").append(esc(context.getString(R.string.web_status_free_prefix))).append("<span id=countdown data-remain=")
                    .append(remain).append(">").append(text).append("</span></div>");
        } else {
            sb.append("<div>").append(esc(context.getString(R.string.web_status_idle))).append("</div>");
        }
        sb.append("</div>");
        sb.append("<div style=\"display:flex;gap:8px;flex-wrap:wrap;align-items:center;margin:10px 0\">");
        sb.append("<button type=button class=btn-refresh onclick=\"location.reload()\">").append(esc(context.getString(R.string.web_refresh))).append("</button>");
        sb.append("<form method=get action=/builtin-admin style=\"margin:0\">"
                + "<button type=submit class=btn-refresh>").append(esc(context.getString(R.string.web_builtin_admin))).append("</button></form>");
        sb.append("<a href=/settings class=btn-refresh style=\"display:inline-block;text-decoration:none;padding:8px 18px\">").append(esc(context.getString(R.string.web_settings))).append("</a>");
        sb.append("<a href=/logs class=btn-refresh style=\"display:inline-block;text-decoration:none;padding:8px 18px\">").append(esc(context.getString(R.string.web_logs))).append("</a>");
        sb.append("</div>");
        if (pref.isLocked()) {
            sb.append("<form method=post action=/unlock style=\"margin:10px 0\">"
                    + "<button type=submit class=btn-unlock>").append(esc(context.getString(R.string.web_remote_unlock))).append("</button></form>");
        }

        // 给孩子发消息与立即锁屏
        sb.append("<div class=card><b>").append(esc(context.getString(R.string.web_message_title))).append("</b>")
                .append("<form method=post action=/message>")
                .append("<textarea name=message maxlength=500 placeholder=\"" + esc(context.getString(R.string.web_message_placeholder)) + "\" ")
                .append("style=\"width:100%;min-height:70px;margin:8px 0;padding:8px;box-sizing:border-box\"></textarea>")
                .append("<button type=submit>").append(esc(context.getString(R.string.web_send_message))).append("</button></form>")
                .append("<div style=\"font-size:12px;color:#6b8a9e\">")
                .append(esc(context.getString(R.string.web_message_hint))).append("</div></div>");
        sb.append("<div style=\"display:flex;gap:8px;flex-wrap:wrap;align-items:center;margin:10px 0\">");
        sb.append("<form method=post action=/toggle-mode style=\"margin:0;flex:1 1 160px\">"
                + "<button type=submit class=btn-unlock style=\"width:100%\">")
                .append(esc(context.getString(pref.isChildMode()
                        ? R.string.web_mode_toggle_parent : R.string.mode_toggle_child)))
                .append("</button></form>");
        sb.append("<form method=post action=/child-lock style=\"margin:0;flex:1 1 160px\">"
                + "<button type=submit class=btn-unlock style=\"width:100%\">")
                .append(esc(context.getString(R.string.child_mode_now))).append("</button></form>");
        sb.append("</div>");

        // 今日统计
        sb.append("<div class=card><b>").append(esc(context.getString(R.string.web_today_title))).append("</b>");
        sb.append("<div>").append(esc(context.getString(R.string.web_today_answered,
                pref.getDailyAnswered(), pref.getDailyCorrectCount(), pref.getDailyWrongCount()))).append("</div>");
        sb.append("<div>").append(esc(context.getString(R.string.web_today_rounds,
                pref.getDailyLockRounds(), pref.getDailyPracticeRounds(),
                pref.getDailyLimitRounds(), pref.getDailyChallengeRounds()))).append("</div>");
        if (pref.isDailyLimitEnabled()) {
            sb.append("<div>").append(esc(context.getString(R.string.web_today_remaining_on,
                    formatRemaining(pref.getDailyRemainingSeconds())))).append("</div>");
        } else {
            sb.append("<div>").append(esc(context.getString(R.string.web_today_remaining_off))).append("</div>");
        }
        sb.append("<div>").append(esc(context.getString(R.string.web_today_total,
                formatDuration(pref.getDailyTotalSeconds())))).append("</div>");
        sb.append("<div>").append(esc(context.getString(R.string.web_today_reward,
                formatDuration(pref.getDailyRewardSeconds())))).append("</div>");
        sb.append("<div>").append(esc(context.getString(R.string.web_reward_remaining,
                pref.isRewardActive()
                        ? formatRemaining(pref.getRewardRemainingMillis() / 1000L)
                        : context.getString(R.string.value_none)))).append("</div>");
        sb.append("</div>");

        sb.append("<form method=post action=/reset-reward style=\"margin:10px 0\">")
                .append("<button type=submit class=btn-unlock>").append(esc(context.getString(R.string.reset_reward))).append("</button></form>");
        sb.append("<script>(function(){var el=document.getElementById('countdown');if(!el)return;"
                + "var remain=parseInt(el.getAttribute('data-remain')||'0',10);if(!remain)return;"
                + "var t=setInterval(function(){remain--;if(remain<=0){el.textContent='时间到';clearInterval(t);return;}"
                + "var m=Math.floor(remain/60),s=remain%60;el.textContent=(m<10?'0':'')+m+':'+(s<10?'0':'')+s;},1000);})();</script>");
        sb.append("</body></html>");
        return sb.toString();
    }

    private String settingsPage(int grade, String msg) {
        StringBuilder sb = new StringBuilder(pageHead(context.getString(R.string.web_settings_title)));
        sb.append("<h1>").append(esc(context.getString(R.string.web_settings_title))).append("</h1>");
        if (pref.isUsingDefaultPin()) {
            sb.append("<div style=\"background:#e0a800;color:#1b263b;padding:10px;")
                    .append("border-radius:8px;margin:12px 0;font-weight:bold\">")
                    .append(esc(context.getString(R.string.default_pin_warning))).append("</div>");
        }
        if (msg != null && !msg.isEmpty()) {
            sb.append("<div class=msg>").append(esc(msg)).append("</div>");
        }
        sb.append("<a href=/dashboard class=btn-refresh style=\"display:inline-block;text-decoration:none;padding:8px 18px;margin:10px 0\">").append(esc(context.getString(R.string.web_back_dashboard))).append("</a>");
        sb.append("<form method=post action=/save>");

        sb.append("<h2>").append(esc(context.getString(R.string.section_mode))).append("</h2><div class=row>");
        sb.append(radio("mode", "child", context.getString(R.string.mode_child), pref.isChildMode()));
        sb.append(radio("mode", "parent", context.getString(R.string.mode_parent), pref.isParentMode()));
        sb.append("</div>");

        sb.append("<h2>").append(esc(context.getString(R.string.web_grade_title))).append("</h2>");
        sb.append("<select name=grade onchange=\"location='/settings?grade='+this.value\">");
        for (int g = 1; g <= 9; g++) {
            sb.append("<option value=").append(g).append(g == grade ? " selected" : "").append(">")
                    .append(gradeLabel(g)).append("</option>");
        }
        sb.append("</select>");

        List<String> subjects = bank.gradeSubjects(grade);
        List<String> selected = pref.getSelectedSubjects(subjects);
        sb.append("<h2>").append(esc(context.getString(R.string.web_subject_title))).append("</h2>");
        if (subjects.isEmpty()) {
            sb.append("<p class=hint>").append(esc(context.getString(R.string.web_no_subjects))).append("</p>");
        }
        for (int i = 0; i < subjects.size(); i++) {
            String subject = subjects.get(i);
            boolean on = selected.contains(subject);
            String edition = pref.getEditionForSubject(subject);
            List<String> editionList = bank.editionsForSubject(grade, subject);
            if (!edition.isEmpty() && !editionList.contains(edition)) {
                edition = "";
            }
            sb.append("<div class=subject><label><input type=checkbox name=sub").append(i)
                    .append(" value=1").append(on ? " checked" : "").append("> ")
                    .append(esc(subject)).append("</label>");
            sb.append("<select name=ed").append(i).append("><option value=\"\">").append(esc(context.getString(R.string.web_any_edition))).append("</option>");
            for (String ed : editionList) {
                sb.append("<option value=\"").append(esc(ed)).append("\"")
                        .append(ed.equals(edition) ? " selected" : "").append(">")
                        .append(esc(ed)).append("</option>");
            }
            sb.append("</select></div>");
        }

        if (!selected.isEmpty() && selected.size() > pref.getUnlockCount()) {
            sb.append("<p class=hint>已选 ").append(subjects.size())
                    .append(" 科，每轮 ").append(pref.getUnlockCount())
                    .append(" 题：单轮无法覆盖所有学科，在线取题会自动轮换；可调大解锁题数。</p>");
        }
        if (!subjects.isEmpty()) {
            Map<String, String> editionScope = pref.getEditionScope(subjects);
            Map<String, int[]> onlineAv = null;
            if (pref.isOnline() && !pref.getServerUrl().isEmpty()) {
                onlineAv = QuestionBank.fetchAvailability(pref.getServerUrl(), grade,
                        subjects, scopeEditionParameter(subjects, editionScope));
            }
            StringBuilder local = new StringBuilder(context.getString(R.string.web_bank_count_label));
            int localTotal = 0;
            boolean firstSubject = true;
            for (String subject : selected) {
                Map<String, String> one = new HashMap<>();
                one.put(subject, editionScope.get(subject) == null ? "" : editionScope.get(subject));
                int localStrict = bank.countForScope(grade,
                        java.util.Collections.singletonList(subject), one);
                Map<String, String> any = new HashMap<>();
                any.put(subject, "");
                int localAny = bank.countForScope(grade,
                        java.util.Collections.singletonList(subject), any);
                int[] av = onlineAv == null ? null : onlineAv.get(subject);
                int count;
                boolean fallback = false;
                boolean anyEdition = false;
                boolean offlineLocal = false;
                if (av != null) {
                    if (av[0] > 0) count = av[0];
                    else if (av[1] > 0) { count = av[1]; anyEdition = true; }
                    else if (localStrict > 0) { count = localStrict; fallback = true; }
                    else if (localAny > 0) {
                        count = localAny; fallback = true; anyEdition = true;
                    }
                    else count = 0;
                } else {
                    count = localStrict > 0 ? localStrict : localAny;
                    if (localStrict == 0 && localAny > 0) anyEdition = true;
                    offlineLocal = true;
                }
                localTotal += count;
                if (!firstSubject) local.append(" · ");
                firstSubject = false;
                local.append(esc(subject)).append(" ").append(count).append(" " + context.getString(R.string.web_unit_questions));
                if (fallback) {
                    local.append(anyEdition
                            ? context.getString(R.string.web_fallback_builtin_any)
                            : context.getString(R.string.web_fallback_builtin));
                } else if (anyEdition) {
                    local.append(offlineLocal ? context.getString(R.string.web_builtin_any) : context.getString(R.string.web_any_edition_same_subject));
                }
            }
            sb.append("<p class=hint>").append(local).append("</p>");
            String last = pref.getLastFetchResult();
            String lastText = "";
            if ("online_ok".equals(last)) lastText = context.getString(R.string.web_last_fetch_ok);
            else if ("online_partial_local".equals(last)) lastText = context.getString(R.string.web_last_fetch_partial);
            else if ("online_empty_local".equals(last)) lastText = context.getString(R.string.web_last_fetch_empty);
            else if ("online_error_local".equals(last)) lastText = context.getString(R.string.web_last_fetch_failed);
            else if ("local_empty".equals(last)) lastText = context.getString(R.string.web_last_fetch_builtin_empty);
            else if ("local_ok".equals(last)) lastText = context.getString(R.string.web_last_fetch_builtin);
            if (!lastText.isEmpty()) sb.append("<p class=hint>").append(esc(lastText)).append("</p>");
            if (localTotal == 0 && !"online_ok".equals(last)) {
                sb.append("<p class=hint>题库该范围无题，需家长 PIN 解锁或补充题库。</p>");
            }
        }

        sb.append("<h2>").append(esc(context.getString(R.string.web_section_interval))).append("</h2>");
        sb.append("<label>").append(esc(context.getString(R.string.web_interval_label))).append("<input type=number name=interval min=1 max=120 value=")
                .append(pref.getIntervalMinutes()).append("></label>");
        sb.append("<label>").append(esc(context.getString(R.string.web_unlock_label))).append("<input type=number name=unlock min=1 max=20 value=")
                .append(pref.getUnlockCount()).append("></label>");

        sb.append("<h2>").append(esc(context.getString(R.string.settings_section_daily))).append("</h2>");
        sb.append("<label><input type=checkbox name=daily_on value=1")
                .append(pref.isDailyLimitEnabled() ? " checked" : "")
                .append("> ").append(esc(context.getString(R.string.web_daily_enable))).append("</label>");
        sb.append("<div class=row><label>").append(esc(context.getString(R.string.web_daily_hour))).append("<input type=number name=daily_hour min=0 max=23 value=")
                .append(pref.getDailyLimitMinutes() / 60).append("></label>");
        sb.append("<label>").append(esc(context.getString(R.string.web_daily_min))).append("<input type=number name=daily_min min=0 max=59 value=")
                .append(pref.getDailyLimitMinutes() % 60).append("></label></div>");
        sb.append("<p class=hint>");
        if (pref.isDailyLimitEnabled()) {
            sb.append(esc(context.getString(R.string.web_daily_remaining_prefix))).append(esc(formatRemaining(pref.getDailyRemainingSeconds())))
                    .append(pref.isDailyLimitReached() ? context.getString(R.string.web_limit_reached) : "");
        } else {
            sb.append(esc(context.getString(R.string.web_today_remaining_off)));
        }
        sb.append("<br>").append(esc(context.getString(R.string.web_daily_total_prefix)))
                .append(esc(formatDuration(pref.getDailyTotalSeconds()))).append("</p>");

        sb.append("<h2>").append(esc(context.getString(R.string.settings_section_challenge))).append("</h2>");
        sb.append("<div class=row><label>").append(esc(context.getString(R.string.web_reward_hour))).append("<input type=number name=reward_hour min=0 max=23 value=")
                .append(pref.getRewardMinutes() / 60).append("></label>");
        sb.append("<label>").append(esc(context.getString(R.string.web_reward_min))).append("<input type=number name=reward_min min=0 max=59 value=")
                .append(pref.getRewardMinutes() % 60).append("></label></div>");
        sb.append("<label><input type=checkbox name=challenge_on value=1")
                .append(pref.isChallengeEnabled() ? " checked" : "")
                .append("> ").append(esc(context.getString(R.string.web_challenge_enable))).append("</label>");
        sb.append("<label>").append(esc(context.getString(R.string.web_challenge_questions))).append("<input type=number name=challenge_questions min=1 max=100 value=")
                .append(pref.getChallengeQuestions()).append("></label>");
        sb.append("<label>").append(esc(context.getString(R.string.web_challenge_max_wrong))).append("<input type=number name=challenge_max_wrong min=0 max=50 value=")
                .append(pref.getChallengeMaxWrong()).append("></label>");
        sb.append("<p class=hint>").append(esc(context.getString(R.string.web_challenge_hint))).append("</p>");

        sb.append("<h2>").append(esc(context.getString(R.string.settings_section_wrong))).append("</h2><div class=row>");
        sb.append(radio("wrong", "delay", context.getString(R.string.web_wrong_delay), pref.isWrongAdvanceDelay()));
        sb.append(radio("wrong", "manual", context.getString(R.string.web_wrong_manual), !pref.isWrongAdvanceDelay()));
        sb.append("</div>");
        sb.append("<label>").append(esc(context.getString(R.string.web_wrong_seconds))).append("<input type=number name=wrong_sec min=1 max=60 value=")
                .append(pref.getWrongDelaySeconds()).append("></label>");

        sb.append("<h2>").append(esc(context.getString(R.string.web_section_online))).append("</h2>");
        sb.append("<label><input type=checkbox name=online value=1")
                .append(pref.isOnline() ? " checked" : "").append("> ").append(esc(context.getString(R.string.web_online_enable))).append("</label>");
        sb.append("<label>").append(esc(context.getString(R.string.web_server_url))).append("<input type=text name=server_url value=\"")
                .append(esc(pref.getServerUrl())).append("\" placeholder=\"http://192.168.1.10:8000\"></label>");
        sb.append("<label>").append(esc(context.getString(R.string.web_child_id))).append("<input type=text name=child_id value=\"")
                .append(esc(pref.getChildId())).append("\"></label>");

        String homePkg = defaultHomePackage();
        String customHome = pref.getCustomHomePackage();
        Set<String> blockedApps = pref.getBlockedApps();
        List<ResolveInfo> blockedList = sortedAppsForSettings(blockedApps, homePkg, customHome, true);
        int blockedCount = countSelected(blockedList, blockedApps);
        sb.append("<h2>").append(esc(context.getString(R.string.web_section_app_block))).append("</h2>");
        sb.append("<label><input type=checkbox name=app_block value=1")
                .append(pref.isAppBlockEnabled() ? " checked" : "")
                .append("> ").append(esc(context.getString(R.string.web_app_block_enable))).append(" <span class=hint>")
                .append(esc(context.getString(R.string.web_app_block_count, blockedCount))).append("</span></label>");
        if (pref.isAppBlockEnabled() && !isAccessibilityEnabled()) {
            sb.append("<p class=hint style=\"color:#e63946\">").append(esc(context.getString(R.string.web_app_block_no_a11y))).append("</p>");
        }
        sb.append("<input type=text placeholder=\"搜索应用名称或包名\" ")
                .append("oninput=\"filterAppList('blockedApps',this.value)\" ")
                .append("style=\"width:100%;box-sizing:border-box;padding:8px;margin:8px 0;")
                .append("border:1px solid #d6e4ee;border-radius:8px\">");
        sb.append("<div id=blockedApps style=\"max-height:260px;overflow:auto;border:1px solid #d6e4ee;")
                .append("border-radius:8px;padding:8px;margin:8px 0\">");
        for (ResolveInfo info : blockedList) {
            String pkg = info.activityInfo.packageName;
            String label = appLabel(pkg);
            String searchText = (label + " " + pkg).toLowerCase(Locale.ROOT);
            sb.append("<label data-name=\"").append(esc(searchText))
                    .append("\" style=\"display:block;padding:4px 0\"><input type=checkbox name=blocked_")
                    .append(esc(pkg)).append(" value=1")
                    .append(blockedApps.contains(pkg) ? " checked" : "")
                    .append("> <img src=\"/app-icon?pkg=").append(esc(pkg))
                    .append("&v=").append(appIconVersion(pkg))
                    .append("\" loading=lazy style=\"width:24px;height:24px;vertical-align:middle;")
                    .append("border-radius:4px;margin-right:6px\"> ")
                    .append(esc(label)).append("</label>");
        }
        sb.append("</div>");

        if (pref.isHomeModeEnabled()) {
            Set<String> desktopSelected = pref.getAppFilter();
            if (!pref.isAppFilterConfigured()) {
                desktopSelected = new HashSet<>();
                for (ResolveInfo info : webLauncherApps()) {
                    if (info.activityInfo != null) desktopSelected.add(info.activityInfo.packageName);
                }
            }
            List<ResolveInfo> desktopList = sortedAppsForSettings(
                    desktopSelected, homePkg, customHome, true);
            int desktopCount = countSelected(desktopList, desktopSelected);
            sb.append("<h2>桌面应用显示 <span class=hint>已选：")
                    .append(desktopCount).append(" 个</span></h2>");
            sb.append("<p class=hint>仅桌面模式开启时生效；未配置时默认显示全部应用。</p>");
            sb.append("<input type=hidden name=desktop_apps_present value=1>");
            sb.append("<input type=text placeholder=\"搜索桌面应用名称或包名\" ")
                    .append("oninput=\"filterAppList('desktopApps',this.value)\" ")
                    .append("style=\"width:100%;box-sizing:border-box;padding:8px;margin:8px 0;")
                    .append("border:1px solid #d6e4ee;border-radius:8px\">");
            sb.append("<div id=desktopApps style=\"max-height:240px;overflow:auto;border:1px solid #d6e4ee;")
                    .append("border-radius:8px;padding:8px;margin:8px 0\">");
            for (ResolveInfo info : desktopList) {
                String pkg = info.activityInfo.packageName;
                String label = appLabel(pkg);
                String searchText = (label + " " + pkg).toLowerCase(Locale.ROOT);
                sb.append("<label data-name=\"").append(esc(searchText))
                        .append("\" style=\"display:block;padding:4px 0\"><input type=checkbox name=deskapp_")
                        .append(esc(pkg)).append(" value=1")
                        .append(desktopSelected.contains(pkg) ? " checked" : "")
                        .append("> <img src=\"/app-icon?pkg=").append(esc(pkg))
                        .append("&v=").append(appIconVersion(pkg))
                        .append("\" loading=lazy style=\"width:24px;height:24px;vertical-align:middle;")
                        .append("border-radius:4px;margin-right:6px\"> ")
                        .append(esc(label)).append("</label>");
            }
            sb.append("</div>");
        }

        sb.append("<h2>自定义桌面</h2>");
        sb.append("<label>作为桌面返回的应用<select name=custom_home_pkg>");
        sb.append("<option value=\"\">使用系统默认桌面</option>");
        boolean customFound = false;
        for (ResolveInfo info : webLauncherApps()) {
            if (info.activityInfo == null) continue;
            String pkg = info.activityInfo.packageName;
            if (pkg.equals(context.getPackageName())) continue;
            if (pkg.equals(customHome)) customFound = true;
            sb.append("<option value=\"").append(esc(pkg)).append("\"")
                    .append(pkg.equals(customHome) ? " selected" : "").append(">")
                    .append(esc(appLabel(pkg))).append(" (").append(esc(pkg)).append(")</option>");
        }
        if (!customHome.isEmpty() && !customFound) {
            sb.append("<option value=\"").append(esc(customHome)).append("\" selected>")
                    .append(esc(appLabel(customHome))).append(" (").append(esc(customHome)).append(")</option>");
        }
        sb.append("</select></label>");
        sb.append("<p class=hint>该应用会被视为桌面：不参与应用限制和标题关键词限制；拦截后优先返回它，启动失败时回退系统桌面。</p>");

        sb.append("<h2>标题关键词限制</h2>");
        sb.append("<label><input type=checkbox name=title_block value=1")
                .append(pref.isTitleBlockEnabled() ? " checked" : "")
                .append("> 启用标题关键词限制（仅对选中的应用生效）</label>");
        if (pref.isTitleBlockEnabled() && (!isAccessibilityEnabled() || !isNotificationAccessEnabled())) {
            sb.append("<p class=hint style=\"color:#e63946\">标题关键词限制已开启，但缺少无障碍或通知使用权，当前不生效；权限恢复后自动生效。</p>");
        }
        sb.append("<label>限制关键词（多个用空格分隔）<input type=text name=title_keywords value=\"")
                .append(esc(pref.getTitleBlockKeywords()))
                .append("\" placeholder=\"例如：动画 游戏\"></label>");
        Set<String> titleApps = pref.getTitleBlockApps();
        List<ResolveInfo> titleList = sortedAppsForSettings(titleApps, homePkg, customHome, true);
        int titleCount = countSelected(titleList, titleApps);
        sb.append("<h3>标题关键词限制应用 <span class=hint>已选：")
                .append(titleCount).append(" 个</span></h3>");
        sb.append("<p class=hint>仅选中的应用参与标题关键词限制；未选择时该限制不生效。</p>");
        sb.append("<input type=text placeholder=\"搜索标题关键词应用名称或包名\" ")
                .append("oninput=\"filterAppList('titleApps',this.value)\" ")
                .append("style=\"width:100%;box-sizing:border-box;padding:8px;margin:8px 0;")
                .append("border:1px solid #d6e4ee;border-radius:8px\">");
        sb.append("<div id=titleApps style=\"max-height:240px;overflow:auto;border:1px solid #d6e4ee;")
                .append("border-radius:8px;padding:8px;margin:8px 0\">");
        for (ResolveInfo info : titleList) {
            String pkg = info.activityInfo.packageName;
            String label = appLabel(pkg);
            String searchText = (label + " " + pkg).toLowerCase(Locale.ROOT);
            sb.append("<label data-name=\"").append(esc(searchText))
                    .append("\" style=\"display:block;padding:4px 0\"><input type=checkbox name=titleapp_")
                    .append(esc(pkg)).append(" value=1")
                    .append(titleApps.contains(pkg) ? " checked" : "")
                    .append("> <img src=\"/app-icon?pkg=").append(esc(pkg))
                    .append("&v=").append(appIconVersion(pkg))
                    .append("\" loading=lazy style=\"width:20px;height:20px;vertical-align:middle;")
                    .append("border-radius:4px;margin-right:6px\"> ")
                    .append(esc(label)).append("</label>");
        }
        sb.append("</div>");

        // 权限状态 / 自启动与后台诊断：放在所有设置项之后、保存按钮之前
        sb.append("<div class=card><b>").append(esc(context.getString(R.string.web_permissions_card_title))).append("</b>");
        sb.append(statusLine(context.getString(R.string.web_perm_accessibility), isAccessibilityEnabled(), context.getString(R.string.status_on), context.getString(R.string.status_off)));
        sb.append(statusLine(context.getString(R.string.web_perm_overlay), canDrawOverlays(), context.getString(R.string.status_on), context.getString(R.string.status_off)));
        sb.append(statusLine(context.getString(R.string.permission_notifications), areNotificationsAllowed(), context.getString(R.string.status_on), context.getString(R.string.status_off)));
        sb.append(statusLine(context.getString(R.string.web_perm_notification_access), isNotificationAccessEnabled(), context.getString(R.string.status_on), context.getString(R.string.status_off)));
        sb.append("</div>");

        sb.append("<div class=card><b>").append(esc(context.getString(R.string.settings_section_boot))).append("</b>");
        long heartbeat = pref.getLastHeartbeat();
        boolean serviceAlive = heartbeat > 0
                && System.currentTimeMillis() - heartbeat < 3 * 60 * 1000L;
        String serviceText = serviceAlive
                ? context.getString(R.string.web_watchdog_running, formatTime(heartbeat))
                : (heartbeat > 0
                ? context.getString(R.string.web_watchdog_stale, formatTime(heartbeat))
                : context.getString(R.string.web_watchdog_stopped));
        sb.append(statusLine(context.getString(R.string.web_watchdog_label), serviceAlive, serviceText, serviceText));
        String batteryText;
        boolean batteryIgnored;
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) {
            batteryIgnored = true;
            batteryText = context.getString(R.string.web_battery_unsupported);
        } else {
            try {
                PowerManager pm = (PowerManager) context.getSystemService(Context.POWER_SERVICE);
                batteryIgnored = pm != null && pm.isIgnoringBatteryOptimizations(context.getPackageName());
                batteryText = batteryIgnored ? context.getString(R.string.web_battery_ignored) : context.getString(R.string.web_battery_not_ignored);
            } catch (Exception e) {
                batteryIgnored = false;
                batteryText = context.getString(R.string.web_battery_unknown);
            }
        }
        sb.append(statusLine(context.getString(R.string.web_battery_label), batteryIgnored, batteryText, batteryText));
        long lockAt = pref.getLastLockAt();
        if (lockAt <= 0) {
            sb.append("<div>").append(esc(context.getString(R.string.web_last_lock_none))).append("</div>");
        } else {
            sb.append("<div>").append(esc(context.getString(R.string.web_last_lock,
                    formatTime(lockAt), lockSurfaceLabel()))).append("</div>");
        }
        sb.append("</div>");

        sb.append("<button type=submit>").append(esc(context.getString(R.string.web_save_settings))).append("</button>");
        sb.append("</form>");
        sb.append("<form method=get action=/logout style=\"margin:12px 0\">")
                .append("<button type=submit class=btn-refresh>").append(esc(context.getString(R.string.web_logout))).append("</button></form>");
        sb.append("<script>function filterAppList(id,q){q=(q||'').toLowerCase();")
                .append("var box=document.getElementById(id);if(!box)return;")
                .append("var labels=box.getElementsByTagName('label');for(var i=0;i<labels.length;i++){")
                .append("var name=labels[i].getAttribute('data-name')||'';")
                .append("labels[i].style.display=name.indexOf(q)>=0?'block':'none';}}</script>");
        sb.append("</body></html>");
        return sb.toString();
    }

    private String radio(String name, String value, String label, boolean checked) {
        return "<label><input type=radio name=" + name + " value=" + value
                + (checked ? " checked" : "") + "> " + esc(label) + "</label>";
    }

    private String appLabel(String pkg) {
        if (pkg == null || pkg.isEmpty()) return context.getString(R.string.web_app_unknown);
        try {
            return context.getPackageManager()
                    .getApplicationLabel(context.getPackageManager().getApplicationInfo(pkg, 0))
                    .toString();
        } catch (Exception e) {
            return pkg;
        }
    }

    private List<ResolveInfo> sortedAppsForSettings(Set<String> selected, String homePkg,
                                                     String customHome, boolean excludeHome) {
        List<ResolveInfo> list = new ArrayList<>();
        for (ResolveInfo info : webLauncherApps()) {
            if (info.activityInfo == null) continue;
            String pkg = info.activityInfo.packageName;
            if (pkg.equals(context.getPackageName())) continue;
            if (excludeHome && (pkg.equals(homePkg) || pkg.equals(customHome))) continue;
            list.add(info);
        }
        Collections.sort(list, (a, b) -> {
            String pa = a.activityInfo == null ? "" : a.activityInfo.packageName;
            String pb = b.activityInfo == null ? "" : b.activityInfo.packageName;
            boolean sa = selected != null && selected.contains(pa);
            boolean sb = selected != null && selected.contains(pb);
            if (sa != sb) return sa ? -1 : 1;
            String la = appLabel(pa);
            String lb = appLabel(pb);
            return la.compareToIgnoreCase(lb);
        });
        return list;
    }

    private int countSelected(List<ResolveInfo> apps, Set<String> selected) {
        int n = 0;
        for (ResolveInfo info : apps) {
            if (info.activityInfo != null && selected != null
                    && selected.contains(info.activityInfo.packageName)) n++;
        }
        return n;
    }

    private List<ResolveInfo> webLauncherApps() {
        Map<String, ResolveInfo> unique = new LinkedHashMap<>();
        String[] categories = new String[]{Intent.CATEGORY_LEANBACK_LAUNCHER, Intent.CATEGORY_LAUNCHER};
        for (String category : categories) {
            try {
                Intent intent = new Intent(Intent.ACTION_MAIN).addCategory(category);
                for (ResolveInfo info : context.getPackageManager().queryIntentActivities(intent, 0)) {
                    if (info.activityInfo != null && !unique.containsKey(info.activityInfo.packageName)) {
                        unique.put(info.activityInfo.packageName, info);
                    }
                }
            } catch (Exception ignore) {
            }
        }
        List<ResolveInfo> list = new ArrayList<>(unique.values());
        Collections.sort(list, (a, b) -> {
            String la = a.activityInfo == null ? "" : String.valueOf(a.loadLabel(context.getPackageManager()));
            String lb = b.activityInfo == null ? "" : String.valueOf(b.loadLabel(context.getPackageManager()));
            return la.compareToIgnoreCase(lb);
        });
        return list;
    }

    private String defaultHomePackage() {
        try {
            Intent home = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME);
            ResolveInfo info = context.getPackageManager()
                    .resolveActivity(home, PackageManager.MATCH_DEFAULT_ONLY);
            return info == null || info.activityInfo == null ? "" : info.activityInfo.packageName;
        } catch (Exception e) {
            return "";
        }
    }

    private long appIconVersion(String pkg) {
        try {
            return context.getPackageManager().getPackageInfo(pkg, 0).lastUpdateTime;
        } catch (Exception e) {
            return 0L;
        }
    }

    private synchronized byte[] appIcon(String pkg) {
        if (pkg == null || pkg.isEmpty()) return null;
        try {
            PackageInfo info = context.getPackageManager().getPackageInfo(pkg, 0);
            long version = info.lastUpdateTime;
            int size = Math.max(32, (int) (40 * context.getResources().getDisplayMetrics().density));
            String key = pkg + "_" + version + "_" + size;
            byte[] cached = appIconMemory.get(key);
            if (cached != null) return cached;

            File dir = appIconDir;
            if (dir == null) {
                dir = new File(context.getFilesDir(), "app_icons");
                if (!dir.exists()) dir.mkdirs();
                appIconDir = dir;
            }
            String safe = pkg.replaceAll("[^a-zA-Z0-9._-]", "_");
            File file = new File(dir, safe + "_" + version + "_" + size + ".png");
            if (file.isFile()) {
                byte[] disk = readFile(file);
                if (disk != null) {
                    appIconMemory.put(key, disk);
                    return disk;
                }
            }

            Drawable drawable = context.getPackageManager().getApplicationIcon(pkg);
            Bitmap bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
            Canvas canvas = new Canvas(bitmap);
            drawable.setBounds(0, 0, size, size);
            drawable.draw(canvas);
            ByteArrayOutputStream output = new ByteArrayOutputStream();
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, output);
            bitmap.recycle();
            byte[] png = output.toByteArray();
            try {
                File tmp = new File(dir, file.getName() + ".tmp");
                FileOutputStream fos = new FileOutputStream(tmp);
                fos.write(png);
                fos.close();
                if (!tmp.renameTo(file)) {
                    file.delete();
                    tmp.renameTo(file);
                }
            } catch (Exception ignore) {
            }
            if (appIconMemory.size() > 300) appIconMemory.clear();
            appIconMemory.put(key, png);
            return png;
        } catch (Exception e) {
            return null;
        }
    }

    private static byte[] readFile(File file) {
        try {
            FileInputStream in = new FileInputStream(file);
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[4096];
            int n;
            while ((n = in.read(buffer)) > 0) out.write(buffer, 0, n);
            in.close();
            return out.toByteArray();
        } catch (Exception e) {
            return null;
        }
    }

    private void writePng(OutputStream out, byte[] body) throws IOException {
        String head = "HTTP/1.1 200 OK\r\n"
                + "Content-Type: image/png\r\n"
                + "Content-Length: " + body.length + "\r\n"
                + "Cache-Control: private, max-age=86400\r\n"
                + "Connection: close\r\n\r\n";
        out.write(head.getBytes(StandardCharsets.UTF_8));
        out.write(body);
        out.flush();
    }

    private String versionText() {
        try {
            PackageInfo info = context.getPackageManager().getPackageInfo(context.getPackageName(), 0);
            String name = info.versionName == null ? "" : info.versionName;
            if (!name.startsWith("v")) name = "v" + name;
            return name;
        } catch (Exception e) {
            return context.getString(R.string.value_unknown);
        }
    }

    private String formatDuration(long seconds) {
        long total = Math.max(0, seconds);
        long hours = total / 3600;
        long minutes = (total % 3600) / 60;
        return hours > 0 ? (hours + context.getString(R.string.web_unit_hours) + minutes + context.getString(R.string.web_unit_minutes)) : (minutes + context.getString(R.string.web_unit_minutes));
    }

    /** 剩余时长向上取整到分钟。 */
    private String formatExceededMinutes(int minutes) {
        int safe = Math.max(0, minutes);
        int hours = safe / 60;
        int mins = safe % 60;
        return hours > 0 ? (hours + context.getString(R.string.web_unit_hours) + mins + context.getString(R.string.web_unit_minutes)) : (mins + context.getString(R.string.web_unit_minutes));
    }

    private String formatRemaining(long seconds) {
        long minutes = (Math.max(0, seconds) + 59) / 60;
        long hours = minutes / 60;
        long mins = minutes % 60;
        return hours > 0 ? (hours + context.getString(R.string.web_unit_hours) + mins + context.getString(R.string.web_unit_minutes)) : (mins + context.getString(R.string.web_unit_minutes));
    }

    private String formatTime(long time) {        if (time <= 0) return context.getString(R.string.value_none);
        try {
            return new SimpleDateFormat("MM-dd HH:mm", Locale.CHINA).format(new Date(time));
        } catch (Exception e) {
            return context.getString(R.string.value_unknown);
        }
    }

    /** 与 App 设置页「上次锁屏」一致的结果描述。 */
    private String lockSurfaceLabel() {
        if (!pref.isLastLockShown()) return context.getString(R.string.web_lock_not_shown);
        String surface = pref.getLastLockSurface();
        if ("overlay".equals(surface)) return context.getString(R.string.web_lock_surface_overlay);
        if ("activity".equals(surface)) return context.getString(R.string.web_lock_surface_activity);
        return context.getString(R.string.web_lock_surface_shown);
    }

    private String gradeLabel(int grade) {
        if (grade <= 6) return context.getString(R.string.web_grade_primary) + grade + context.getString(R.string.web_grade_suffix);
        switch (grade) {
            case 7: return context.getString(R.string.web_grade_j1);
            case 8: return context.getString(R.string.web_grade_j2);
            case 9: return context.getString(R.string.web_grade_j3);
            default: return grade + context.getString(R.string.web_grade_suffix);
        }
    }

    // ==================== 工具 ====================

    // ==================== 内置题库编辑器 ====================

    private void handleBuiltinPage(OutputStream out) throws IOException {
        try {
            JSONObject root = BuiltinBank.loadRoot(context);
            writeHtml(out, 200, "OK", BuiltinAdminPage.html(readAssetText("admin-page.html"), "", context.getString(R.string.web_builtin_editor_title)));
        } catch (Exception e) {
            writeHtml(out, 500, "Error", "<html><body>" + esc(AdminMessages.get("errors", "BUILTIN_PAGE_LOAD_FAILED", "detail", e.getMessage() == null ? "" : e.getMessage())) + "</body></html>");
        }
    }

    private JSONObject buildStaticMeta() throws Exception {
        JSONObject meta = new JSONObject();
        JSONObject subjects = new JSONObject();
        JSONObject editions = new JSONObject();
        for (int grade = 1; grade <= 9; grade++) {
            JSONArray list = new JSONArray();
            for (String subject : bank.gradeSubjects(grade)) {
                list.put(subject);
                JSONArray eds = new JSONArray();
                for (String ed : bank.editionsForSubject(grade, subject)) eds.put(ed);
                editions.put(grade + "|" + subject, eds);
            }
            subjects.put(String.valueOf(grade), list);
        }
        meta.put("subjects", subjects);
        meta.put("editions", editions);
        return meta;
    }

    private synchronized void handleBuiltinApi(OutputStream out, String path, String method,
                                  Map<String, String> params, byte[] body) throws IOException {
        try {
            JSONObject root = BuiltinBank.loadRoot(context);
            String text = new String(body == null ? new byte[0] : body, StandardCharsets.UTF_8);
            if ("/api/export.xlsx".equals(path) || "/api/mastery".equals(path) || "/api/mastery/reset".equals(path)) {
                writeJson(out, 501, "{\"ok\":false,\"code\":\"FEATURE_UNAVAILABLE\",\"error\":" + JSONObject.quote(AdminMessages.get("errors", "BUILTIN_UNSUPPORTED")) + "}");
                return;
            }
            if ("/api/questions".equals(path) && "GET".equals(method)) {
                JSONObject wrapper = new JSONObject();
                wrapper.put("ok", true);
                wrapper.put("path", BuiltinBank.file(context).getAbsolutePath());
                wrapper.put("data", root);
                writeJson(out, 200, wrapper.toString());
                return;
            }
            if ("/api/subjects".equals(path) && "GET".equals(method)) {
                JSONArray counts = new JSONArray();
                JSONArray rawSubjects = root.optJSONArray("subjects");
                JSONArray questions = root.optJSONArray("questions");
                if (rawSubjects != null) {
                    for (int i = 0; i < rawSubjects.length(); i++) {
                        JSONObject subject = new JSONObject(rawSubjects.getJSONObject(i).toString());
                        int count = 0;
                        if (questions != null) {
                            for (int j = 0; j < questions.length(); j++) {
                                if (subject.optString("name").equals(questions.getJSONObject(j).optString("subject"))) count++;
                            }
                        }
                        subject.put("count", count);
                        counts.put(subject);
                    }
                }
                JSONObject wrapper = new JSONObject();
                wrapper.put("ok", true);
                wrapper.put("subjects", counts);
                writeJson(out, 200, wrapper.toString());
                return;
            }
            if ("/api/admin/bootstrap".equals(path) && "GET".equals(method)) {
                JSONObject meta = buildStaticMeta();
                JSONObject features = new JSONObject();
                features.put("mastery", false);
                features.put("excel", false);
                features.put("restore", true);
                features.put("reset", true);
                features.put("appEligible", true);
                features.put("backToWeb", true);
                features.put("autoId", false);
                features.put("importMenu", false);
                JSONObject outJson = new JSONObject();
                outJson.put("ok", true);
                outJson.put("mode", "builtin");
                outJson.put("title", context.getString(R.string.web_builtin_editor_title));
                outJson.put("version", versionText());
                outJson.put("headerIcon", "fa-book");
                outJson.put("subtitle", context.getString(R.string.web_builtin_loading));
                outJson.put("subtitleIcon", "");
                outJson.put("footerNote", context.getString(R.string.web_builtin_no_excel));
                outJson.put("path", BuiltinBank.file(context).getAbsolutePath());
                outJson.put("bank", root);
                outJson.put("meta", meta);
                outJson.put("features", features);
                writeJson(out, 200, outJson.toString());
                return;
            }
            if ("/api/export.json".equals(path) && "GET".equals(method)) {
                writeBytes(out, 200, "OK", "application/json; charset=utf-8",
                        "Content-Disposition: attachment; filename=questions.json\r\n",
                        root.toString(2).getBytes(StandardCharsets.UTF_8));
                return;
            }
            if ("/api/restore".equals(path) && "POST".equals(method)) {
                BuiltinBank.restore(context);
                reloadBank();
                writeJson(out, 200, "{\"ok\":true}");
                return;
            }
            if ("/api/reset".equals(path) && "POST".equals(method)) {
                BuiltinBank.reset(context);
                reloadBank();
                writeJson(out, 200, "{\"ok\":true}");
                return;
            }
            if ("/api/questions/save".equals(path) && "POST".equals(method)) {
                JSONObject payload = new JSONObject(text);
                JSONObject q = payload.optJSONObject("question");
                if (q == null) throw new ApiException(400, "QUESTION_REQUIRED", "");
                if (payload.has("old_id") && !payload.optString("old_id").isEmpty()) {
                    q.put("_old_id", payload.optString("old_id"));
                }
                String subject = q.optString("subject").trim();
                String stem = q.optString("stem").trim();
                int grade = q.optInt("grade", 0);
                if (subject.isEmpty()) throw new ApiException(400, "ANSWER_INVALID", "subject", AdminMessages.get("errors", "SUBJECT_REQUIRED"));
                if (stem.isEmpty()) throw new ApiException(400, "ANSWER_INVALID", "stem", AdminMessages.get("errors", "STEM_REQUIRED"));
                if (grade < 1 || grade > 9) throw new ApiException(400, "ANSWER_INVALID", "grade", AdminMessages.get("errors", "GRADE_INVALID"));
                ensureSubject(root, subject);

                String id = q.optString("id").trim();
                String oldId = q.optString("_old_id").trim();
                JSONArray questions = root.getJSONArray("questions");
                int existing = -1;
                if (!oldId.isEmpty()) {
                    for (int i = 0; i < questions.length(); i++) {
                        if (oldId.equals(questions.getJSONObject(i).optString("id"))) {
                            existing = i;
                            break;
                        }
                    }
                    if (existing < 0) throw new ApiException(404, "ID_NOT_FOUND", "id");
                }
                if (id.isEmpty()) id = oldId.isEmpty() ? generateId(root, subject, grade) : oldId;
                if (!id.matches("[a-z][a-z0-9_]*")) {
                    throw new ApiException(400, "ANSWER_INVALID", "id", AdminMessages.get("errors", "ID_INVALID"));
                }
                for (int i = 0; i < questions.length(); i++) {
                    if (i != existing && id.equals(questions.getJSONObject(i).optString("id"))) {
                        throw new ApiException(409, "ID_EXISTS", "id");
                    }
                }

                String type = q.optString("type", "choice").trim();
                if (type.isEmpty()) type = "choice";
                String answer = q.optString("answer", "").trim();
                JSONArray options = q.optJSONArray("options");
                if ("bool".equals(type)) {
                    if (!"正确".equals(answer) && !"错误".equals(answer)) {
                        throw new ApiException(400, "ANSWER_INVALID", "answer", AdminMessages.get("errors", "BOOL_ANSWER_INVALID"));
                    }
                } else if ("choice".equals(type)) {
                    int count = 0;
                    boolean answerFound = false;
                    if (options != null) {
                        for (int i = 0; i < options.length(); i++) {
                            String opt = options.optString(i).trim();
                            if (opt.isEmpty()) continue;
                            count++;
                            if (opt.equals(answer)) answerFound = true;
                        }
                    }
                    if (count < 2) throw new ApiException(400, "ANSWER_INVALID", "options", AdminMessages.get("errors", "CHOICE_OPTIONS_MIN"));
                    if (answer.isEmpty()) throw new ApiException(400, "ANSWER_INVALID", "answer", AdminMessages.get("errors", "ANSWER_REQUIRED"));
                    if (!answerFound) throw new ApiException(400, "ANSWER_INVALID", "answer", AdminMessages.get("errors", "ANSWER_NOT_IN_OPTIONS", "answer", answer));
                }

                q.remove("_old_id");
                q.put("id", id);
                String contentKey = questionContentKey(q);
                for (int i = 0; i < questions.length(); i++) {
                    if (i != existing && contentKey.equals(questionContentKey(questions.getJSONObject(i)))) {
                        throw new ApiException(409, "DUPLICATE_QUESTION", "stem",
                                AdminMessages.get("errors", "DUPLICATE_QUESTION", "id", questions.getJSONObject(i).optString("id")));
                    }
                }
                if (existing >= 0) questions.put(existing, q);
                else questions.put(q);
                try {
                    BuiltinBank.save(context, root);
                } catch (Exception e) {
                    throw new ApiException(500, "SAVE_FAILED", "", AdminMessages.get("errors", "SAVE_FAILED", "detail", e.getMessage() == null ? "" : e.getMessage()));
                }
                reloadBank();
                writeJson(out, 200, "{\"ok\":true,\"question\":" + q.toString() + "}");
                return;
            }
            if ("/api/questions/delete".equals(path) && "POST".equals(method)) {
                JSONObject req = new JSONObject(text);
                Set<String> removeIds = new HashSet<>();
                JSONArray ids = req.optJSONArray("ids");
                if (ids != null) {
                    for (int i = 0; i < ids.length(); i++) removeIds.add(ids.optString(i));
                } else {
                    removeIds.add(req.optString("id"));
                }
                JSONArray questions = root.getJSONArray("questions");
                JSONArray kept = new JSONArray();
                for (int i = 0; i < questions.length(); i++) {
                    JSONObject q = questions.getJSONObject(i);
                    if (!removeIds.contains(q.optString("id"))) kept.put(q);
                }
                int deleted = questions.length() - kept.length();
                if (deleted > 0) {
                    root.put("questions", kept);
                    try {
                        BuiltinBank.save(context, root);
                    } catch (Exception e) {
                        throw new ApiException(500, "SAVE_FAILED", "", AdminMessages.get("errors", "SAVE_FAILED", "detail", e.getMessage() == null ? "" : e.getMessage()));
                    }
                    reloadBank();
                }
                writeJson(out, 200, "{\"ok\":true,\"deleted\":" + deleted + "}");
                return;
            }
            if ("/api/subjects".equals(path) && "POST".equals(method)) {
                JSONObject req = new JSONObject(text);
                String action = req.optString("action");
                if ("delete".equals(action)) {
                    String name = req.optString("name").trim();
                    JSONArray questions = root.getJSONArray("questions");
                    int count = 0;
                    for (int i = 0; i < questions.length(); i++) {
                        if (name.equals(questions.getJSONObject(i).optString("subject"))) count++;
                    }
                    if (count > 0) throw new ApiException(400, "SUBJECT_IN_USE", "name");
                    JSONArray subs = root.optJSONArray("subjects");
                    JSONArray kept = new JSONArray();
                    if (subs != null) {
                        for (int i = 0; i < subs.length(); i++) {
                            JSONObject s = subs.getJSONObject(i);
                            if (!name.equals(s.optString("name"))) kept.put(s);
                        }
                    }
                    root.put("subjects", kept);
                    BuiltinBank.save(context, root);
                    reloadBank();
                    JSONObject result = new JSONObject();
                    result.put("name", name);
                    result.put("deleted", true);
                    writeJson(out, 200, "{\"ok\":true,\"result\":" + result.toString() + "}");
                    return;
                }
                JSONObject data = req.optJSONObject("subject");
                if (data == null) throw new ApiException(400, "SUBJECT_DATA_REQUIRED", "");
                String name = data.optString("name").trim();
                String prefix = data.optString("prefix").trim().toLowerCase(Locale.US);
                if (name.isEmpty()) throw new ApiException(400, "SUBJECT_NAME_REQUIRED", "name");
                if (prefix.isEmpty()) throw new ApiException(400, "SUBJECT_PREFIX_REQUIRED", "prefix");
                if (!prefix.matches("[a-z][a-z0-9_]*")) {
                    throw new ApiException(400, "SUBJECT_PREFIX_INVALID", "prefix");
                }
                JSONArray subs = root.optJSONArray("subjects");
                if (subs == null) {
                    subs = new JSONArray();
                    root.put("subjects", subs);
                }
                boolean nameChanged = false, prefixChanged = false;
                int idUpdated = 0;
                JSONObject result = new JSONObject();
                result.put("name", name);
                result.put("prefix", prefix);
                if ("add".equals(action)) {
                    for (int i = 0; i < subs.length(); i++) {
                        JSONObject s = subs.getJSONObject(i);
                        if (name.equals(s.optString("name"))) throw new ApiException(400, "SUBJECT_EXISTS", "name");
                        if (prefix.equals(s.optString("prefix"))) throw new ApiException(400, "SUBJECT_PREFIX_IN_USE", "prefix");
                    }
                    subs.put(new JSONObject().put("name", name).put("prefix", prefix));
                } else {
                    String oldName = req.optString("old_name").trim();
                    if (oldName.isEmpty()) throw new ApiException(400, "ORIGINAL_SUBJECT_REQUIRED", "old_name");
                    nameChanged = !name.equals(oldName);
                    int idx = -1;
                    String oldPrefix = "";
                    for (int i = 0; i < subs.length(); i++) {
                        JSONObject s = subs.getJSONObject(i);
                        if (oldName.equals(s.optString("name"))) {
                            idx = i;
                            oldPrefix = s.optString("prefix");
                            break;
                        }
                    }
                    if (idx < 0) throw new ApiException(400, "SUBJECT_NOT_FOUND", "name");
                    prefixChanged = !prefix.equals(oldPrefix);
                    for (int i = 0; i < subs.length(); i++) {
                        if (i == idx) continue;
                        JSONObject s = subs.getJSONObject(i);
                        if (!name.equals(oldName) && name.equals(s.optString("name")))
                            throw new ApiException(400, "SUBJECT_EXISTS", "name");
                        if (!prefix.equals(oldPrefix) && prefix.equals(s.optString("prefix")))
                            throw new ApiException(400, "SUBJECT_PREFIX_IN_USE", "prefix");
                    }
                    JSONArray questions = root.getJSONArray("questions");
                    if (!name.equals(oldName)) {
                        for (int i = 0; i < questions.length(); i++) {
                            JSONObject q = questions.getJSONObject(i);
                            if (oldName.equals(q.optString("subject"))) q.put("subject", name);
                        }
                    }
                    if (prefixChanged && !oldPrefix.isEmpty()) {
                        Set<String> ids = new HashSet<>();
                        for (int i = 0; i < questions.length(); i++) {
                            ids.add(questions.getJSONObject(i).optString("id"));
                        }
                        for (int i = 0; i < questions.length(); i++) {
                            JSONObject q = questions.getJSONObject(i);
                            if (!name.equals(q.optString("subject"))) continue;
                            String id = q.optString("id");
                            if (!id.startsWith(oldPrefix + "_")) continue;
                            String nid = prefix + id.substring(oldPrefix.length());
                            if (ids.contains(nid)) throw new ApiException(409, "ID_CONFLICT", "id");
                            ids.remove(id);
                            ids.add(nid);
                            q.put("id", nid);
                            idUpdated++;
                        }
                    }
                    subs.put(idx, new JSONObject().put("name", name).put("prefix", prefix));
                    result.put("renamed", nameChanged);
                    result.put("prefix_changed", prefixChanged);
                    result.put("id_updated", idUpdated);
                }
                BuiltinBank.save(context, root);
                reloadBank();
                writeJson(out, 200, "{\"ok\":true,\"result\":" + result.toString() + "}");
                return;
            }
            if ("/api/import".equals(path) && "POST".equals(method)) {
                String importType = params.containsKey("type") ? params.get("type") : "json";
                if (!"json".equals(importType)) {
                    writeJson(out, 501, "{\"ok\":false,\"code\":\"FEATURE_UNAVAILABLE\",\"error\":" + JSONObject.quote(AdminMessages.get("errors", "BUILTIN_XLSX_UNSUPPORTED")) + "}");
                    return;
                }
                JSONArray imported;
                try {
                    JSONObject in = new JSONObject(text);
                    if (!in.has("questions")) throw new ApiException(400, "IMPORT_JSON_MISSING", "");
                    imported = in.optJSONArray("questions");
                    if (imported == null) throw new ApiException(400, "IMPORT_JSON_ARRAY", "");
                } catch (ApiException e) {
                    throw e;
                } catch (Exception e) {
                    try {
                        imported = new JSONArray(text);
                    } catch (Exception e2) {
                        throw new ApiException(400, "IMPORT_JSON_PARSE_FAILED", "",
                                AdminMessages.get("errors", "IMPORT_JSON_PARSE_FAILED", "detail", e2.getMessage() == null ? "" : e2.getMessage()));
                    }
                }
                if (imported == null) throw new ApiException(400, "IMPORT_JSON_MISSING", "");
                if (imported.length() == 0) throw new ApiException(400, "IMPORT_JSON_EMPTY", "");
                boolean updateExisting = "1".equals(params.get("update"));
                int added = 0, updated = 0, skippedDup = 0, skippedBlankRows = 0;
                JSONArray questions = root.getJSONArray("questions");
                Map<String, Integer> index = new HashMap<>();
                Set<String> contentKeys = new HashSet<>();
                for (int i = 0; i < questions.length(); i++) {
                    JSONObject q = questions.getJSONObject(i);
                    index.put(q.optString("id"), i);
                    contentKeys.add(questionContentKey(q));
                }
                for (int i = 0; i < imported.length(); i++) {
                    if (!(imported.get(i) instanceof JSONObject)) { skippedBlankRows++; continue; }
                    JSONObject q = imported.getJSONObject(i);
                    String subject = q.optString("subject").trim();
                    String stem = q.optString("stem").trim();
                    if (subject.isEmpty() || stem.isEmpty()) { skippedBlankRows++; continue; }
                    int grade = q.optInt("grade", 0);
                    if (grade < 1 || grade > 9) { skippedBlankRows++; continue; }
                    ensureSubject(root, subject);
                    String qid = q.optString("id").trim();
                    String key = questionContentKey(q);
                    if (updateExisting && !qid.isEmpty() && index.containsKey(qid)) {
                        JSONObject oldQ = questions.getJSONObject(index.get(qid));
                        String oldKey = questionContentKey(oldQ);
                        if (!key.equals(oldKey) && contentKeys.contains(key)) {
                            skippedDup++;
                            continue;
                        }
                        q.put("id", qid);
                        questions.put(index.get(qid), q);
                        contentKeys.remove(oldKey);
                        contentKeys.add(key);
                        updated++;
                        continue;
                    }
                    if (contentKeys.contains(key)) {
                        skippedDup++;
                        continue;
                    }
                    q.put("id", generateId(root, subject, grade));
                    questions.put(q);
                    contentKeys.add(key);
                    added++;
                }
                if (added > 0 || updated > 0) {
                    try {
                        BuiltinBank.save(context, root);
                    } catch (Exception e) {
                        throw new ApiException(500, "IMPORT_WRITE_FAILED", "",
                                AdminMessages.get("errors", "IMPORT_WRITE_FAILED", "detail", e.getMessage() == null ? "" : e.getMessage()));
                    }
                    reloadBank();
                }
                writeJson(out, 200, "{\"ok\":true,\"added\":" + added
                        + ",\"updated\":" + updated + ",\"skipped_dup\":" + skippedDup
                        + ",\"count\":" + root.getJSONArray("questions").length()
                        + ",\"skipped_blank_rows\":" + skippedBlankRows + "}");
                return;
            }
            writeJson(out, 404, "{\"ok\":false,\"error\":" + JSONObject.quote(AdminMessages.get("errors", "NOT_FOUND")) + "}");
        } catch (ApiException e) {
            writeJson(out, e.status, "{\"ok\":false,\"code\":" + JSONObject.quote(e.code)
                    + ",\"field\":" + JSONObject.quote(e.field == null ? "" : e.field)
                    + ",\"error\":" + JSONObject.quote(e.getMessage() == null ? AdminMessages.get("errors", "API_ERROR", "detail", "") : e.getMessage()) + "}");
        } catch (Exception e) {
            String detail = e.getMessage() == null ? "" : e.getMessage();
            String code = detail.contains("写") || detail.contains("save") ? "SAVE_FAILED" : "API_ERROR";
            int status = "SAVE_FAILED".equals(code) ? 500 : 400;
            String err = AdminMessages.get("errors", code, "detail", detail);
            writeJson(out, status, "{\"ok\":false,\"code\":" + JSONObject.quote(code)
                    + ",\"field\":\"\",\"error\":" + JSONObject.quote(err) + "}");
        }
    }

    private void reloadBank() {
        bank = QuestionBank.loadFromAssets(context);
    }

    private static String questionContentKey(JSONObject q) {
        String subject = normalizeKeyText(q.optString("subject"));
        String stem = normalizeKeyText(q.optString("stem"));
        String type = q.optString("type", "choice").trim();
        if (type.isEmpty()) type = "choice";
        int grade = q.optInt("grade", 0);
        if ("bool".equals(type)) return grade + "||" + subject + "||" + stem + "||<BOOL>";
        List<String> opts = new ArrayList<>();
        JSONArray arr = q.optJSONArray("options");
        if (arr != null) {
            for (int i = 0; i < arr.length(); i++) {
                String o = normalizeKeyText(arr.optString(i));
                if (!o.isEmpty()) opts.add(o);
            }
        }
        Collections.sort(opts);
        StringBuilder sb = new StringBuilder().append(grade).append("||").append(subject).append("||").append(stem).append("||");
        for (int i = 0; i < opts.size(); i++) {
            if (i > 0) sb.append("|");
            sb.append(opts.get(i));
        }
        return sb.toString();
    }

    private static String normalizeKeyText(String s) {
        return s == null ? "" : s.replaceAll("\\s+", " ").trim();
    }

    private static void ensureSubject(JSONObject root, String name) throws Exception {
        JSONArray subs = root.optJSONArray("subjects");
        if (subs == null) {
            subs = new JSONArray();
            root.put("subjects", subs);
        }
        for (int i = 0; i < subs.length(); i++) {
            JSONObject s = subs.getJSONObject(i);
            if (name.equals(s.optString("name"))) {
                if (s.optString("prefix", "").isEmpty()) {
                    s.put("prefix", nextPrefix(name, subs));
                }
                return;
            }
        }
        subs.put(new JSONObject().put("name", name).put("prefix", nextPrefix(name, subs)));
    }

    private static String nextPrefix(String name, JSONArray subs) {
        String base = DEFAULT_SUBJECT_PREFIX.get(name);
        if (base == null || base.isEmpty()) {
            base = name == null ? "subj" : name.toLowerCase(Locale.US)
                    .replaceAll("[^a-z0-9]", "");
        }
        if (base.isEmpty() || !Character.isLetter(base.charAt(0))) base = "subj" + base;
        Set<String> used = new HashSet<>();
        for (int i = 0; i < subs.length(); i++) {
            used.add(subs.optJSONObject(i).optString("prefix"));
        }
        String p = base;
        int n = 2;
        while (used.contains(p)) p = base + n++;
        return p;
    }

    private static String prefixFor(JSONObject root, String subject) {
        JSONArray subs = root.optJSONArray("subjects");
        if (subs != null) {
            for (int i = 0; i < subs.length(); i++) {
                JSONObject s = subs.optJSONObject(i);
                if (s != null && subject.equals(s.optString("name"))) {
                    String p = s.optString("prefix", "");
                    if (p.isEmpty()) {
                        p = nextPrefix(subject, subs);
                        try {
                            s.put("prefix", p);
                        } catch (Exception ignore) {
                        }
                    }
                    return p;
                }
            }
        }
        return "subj";
    }

    private static String generateId(JSONObject root, String subject, int grade) {
        String prefix = prefixFor(root, subject);
        String head = prefix + "_g" + grade + "_q";
        int max = 0;
        Set<String> used = new HashSet<>();
        JSONArray questions = root.optJSONArray("questions");
        if (questions != null) {
            for (int i = 0; i < questions.length(); i++) {
                String id = questions.optJSONObject(i).optString("id");
                used.add(id);
                if (id != null && id.startsWith(head)) {
                    try {
                        max = Math.max(max, Integer.parseInt(id.substring(head.length())));
                    } catch (Exception ignore) {
                    }
                }
            }
        }
        int n = max + 1;
        String id = head + n;
        while (used.contains(id)) id = head + (++n);
        return id;
    }

    private String readAssetText(String name) throws IOException {
        try (InputStream is = context.getAssets().open(name)) {
            ByteArrayOutputStream buffer = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = is.read(buf)) > 0) buffer.write(buf, 0, n);
            return new String(buffer.toByteArray(), StandardCharsets.UTF_8);
        }
    }

    private void writeAsset(OutputStream out, String name, String contentType) throws IOException {
        try (InputStream is = context.getAssets().open(name)) {
            ByteArrayOutputStream buffer = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = is.read(buf)) > 0) buffer.write(buf, 0, n);
            writeBytes(out, 200, "OK", contentType, "", buffer.toByteArray());
        } catch (Exception e) {
            writeHtml(out, 404, "Not Found", "");
        }
    }

    private void writeJson(OutputStream out, int code, String json) throws IOException {
        try {
            JSONObject obj = new JSONObject(json);
            boolean isError = code >= 400 || obj.optBoolean("ok", true) == false;
            if (isError) {
                obj.put("ok", false);
                String errCode = obj.optString("code", "");
                if (errCode.isEmpty()) {
                    if (code == 401) errCode = "UNAUTHORIZED";
                    else if (code == 404) errCode = "NOT_FOUND";
                    else if (code == 501) errCode = "FEATURE_UNAVAILABLE";
                    else if (code == 409) errCode = "CONFLICT";
                    else errCode = "API_ERROR";
                    obj.put("code", errCode);
                }
                obj.put("field", obj.optString("field", ""));
                String err = obj.optString("error", "");
                if (err.isEmpty()) err = AdminMessages.get("errors", errCode);
                obj.put("error", err);
                json = obj.toString();
            }
        } catch (Exception ignore) {
            // Keep the original JSON if it cannot be normalized.
        }
        writeBytes(out, code, "OK", "application/json; charset=utf-8", "",
                json.getBytes(StandardCharsets.UTF_8));
    }

    private void writeBytes(OutputStream out, int code, String reason, String contentType,
                            String extraHeaders, byte[] body) throws IOException {
        String head = "HTTP/1.1 " + code + " " + reason + "\r\n"
                + "Content-Type: " + contentType + "\r\n"
                + "Content-Length: " + body.length + "\r\n"
                + "Connection: close\r\n"
                + "Cache-Control: no-store\r\n"
                + extraHeaders
                + "\r\n";
        out.write(head.getBytes(StandardCharsets.UTF_8));
        out.write(body);
        out.flush();
    }

    private void writeHtml(OutputStream out, int code, String reason, String html) throws IOException {
        writeHtml(out, code, reason, html, "");
    }

    private void writeHtml(OutputStream out, int code, String reason, String html, String extraHeaders) throws IOException {
        byte[] body = html.getBytes(StandardCharsets.UTF_8);
        String head = "HTTP/1.1 " + code + " " + reason + "\r\n"
                + "Content-Type: text/html; charset=utf-8\r\n"
                + "Content-Length: " + body.length + "\r\n"
                + "Connection: close\r\n"
                + "Cache-Control: no-store\r\n"
                + extraHeaders
                + "\r\n";
        out.write(head.getBytes(StandardCharsets.UTF_8));
        out.write(body);
        out.flush();
    }

    private void redirect(OutputStream out, String location) throws IOException {
        writeHtml(out, 302, "Found", "", "Location: " + location + "\r\n");
    }

    private static String readLine(InputStream in) throws IOException {
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        int b;
        while ((b = in.read()) != -1) {
            if (b == '\n') break;
            if (b != '\r') buffer.write(b);
            if (buffer.size() > 8192) break;
        }
        if (b == -1 && buffer.size() == 0) return null;
        return new String(buffer.toByteArray(), StandardCharsets.UTF_8);
    }

    private static Map<String, String> readHeaders(InputStream in) throws IOException {
        Map<String, String> headers = new HashMap<>();
        String line;
        while ((line = readLine(in)) != null && !line.isEmpty()) {
            int colon = line.indexOf(':');
            if (colon > 0) {
                headers.put(line.substring(0, colon).trim().toLowerCase(Locale.US),
                        line.substring(colon + 1).trim());
            }
        }
        return headers;
    }

    private static Map<String, String> parseForm(String raw) {
        Map<String, String> map = new HashMap<>();
        if (raw == null || raw.isEmpty()) return map;
        for (String pair : raw.split("&")) {
            if (pair.isEmpty()) continue;
            int eq = pair.indexOf('=');
            String key = eq >= 0 ? pair.substring(0, eq) : pair;
            String value = eq >= 0 ? pair.substring(eq + 1) : "";
            try {
                map.put(URLDecoder.decode(key, "UTF-8"), URLDecoder.decode(value, "UTF-8"));
            } catch (UnsupportedEncodingException ignore) {
            }
        }
        return map;
    }

    private static String value(Map<String, String> map, String key) {
        String v = map.get(key);
        return v == null ? "" : v;
    }

    private static int parseInt(String text, int fallback) {
        try {
            return Integer.parseInt(text.trim());
        } catch (Exception e) {
            return fallback;
        }
    }

    private static int clamp(int value, int min, int max) {
        return Math.min(max, Math.max(min, value));
    }

    private static String esc(String text) {
        if (text == null) return "";
        return text.replace("&", "&amp;").replace("<", "&lt;")
                .replace(">", "&gt;").replace("\"", "&quot;");
    }
}
