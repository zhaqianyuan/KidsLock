package com.kidslock.app;

import android.Manifest;
import android.content.ComponentName;
import android.app.NotificationManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.os.Build;
import android.provider.Settings;
import android.os.PowerManager;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.drawable.Drawable;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.util.Base64;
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
import java.security.MessageDigest;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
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
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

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
    /** 会话绝对上限：即使一直在用，也必须重新登录。 */
    private static final long SESSION_MAX_MS = 12 * 60 * 60 * 1000L;
    private static final int WEB_MAX_PIN_FAILS = 5;
    private static final long WEB_PIN_FAIL_WINDOW_MS = 5 * 60 * 1000L;
    private static final long WEB_PIN_BASE_LOCK_MS = 60 * 1000L;
    private static final long WEB_PIN_MAX_LOCK_MS = 30 * 60 * 1000L;
    private static final int WEB_MAX_TRACKED_IPS = 500;
    /** 全局失败阈值：任意 IP 累计错这么多次也会上锁（DECISIONS D-12）。 */
    private static final int WEB_PIN_GLOBAL_FAILS = 20;

    // 请求体与字段上限（与 NAS 服务端保持一致，DECISIONS D-10）
    private static final int MAX_BODY_IMPORT = 32 * 1024 * 1024;
    private static final int MAX_BODY_QUESTION = 256 * 1024;
    private static final int MAX_BODY_SUBJECT = 64 * 1024;
    private static final int MAX_BODY_DEFAULT = 256 * 1024;
    private static final int MAX_BODY_UPDATE = 20 * 1024 * 1024;
    private static final int MAX_LEN_ID = 64;
    private static final int MAX_LEN_SUBJECT = 32;
    private static final int MAX_LEN_EDITION = 32;
    private static final int MAX_LEN_UNIT = 64;
    private static final int MAX_LEN_KNOWLEDGE = 64;
    private static final int MAX_LEN_STEM = 2000;
    private static final int MAX_LEN_OPTION = 200;
    private static final int MAX_OPTIONS = 12;
    private static final int MAX_LEN_EXPLANATION = 4000;
    private static final int MAX_LEN_URL = 300;
    private static final int MAX_LEN_PKG = 200;
    private static final int MAX_LEN_KEYWORDS = 500;

    private static final class WebLoginAttempt {
        int failures;
        long windowStart;
        long lockedUntil;
        int lockLevel;
    }

    private final Context context;
    private final int port;
    private final PrefManager pref;
    private volatile Map<String, String> requestHeaders;
    private volatile QuestionBank bank;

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
    private final Map<String, Session> sessions = new HashMap<>();
    /** 会话清理节流：避免每个请求都全表扫描（复审 R-20）。 */
    private static final long SESSION_SWEEP_MS = 60_000L;
    /** 会话写盘节流：lastSeen 只影响过期判断，没必要每个请求都落盘（复审 R-21）。 */
    private static final long SESSION_PERSIST_MS = 5 * 60_000L;
    private long lastSessionSweepAt;

    /** Web 会话：lastSeen 用于滑动过期，createdAt 用于绝对上限。 */
    private static final class Session {
        final long createdAt;
        long lastSeen;
        /** 上次持久化到 SharedPreferences 的时间：每个请求都写会拖慢管理页（复审 R-21）。 */
        long lastPersistedAt;

        Session(long createdAt, long lastSeen) {
            this.createdAt = createdAt;
            this.lastSeen = lastSeen;
            this.lastPersistedAt = lastSeen;
        }

        boolean isExpired(long now) {
            return now - lastSeen > SESSION_MS || now - createdAt > SESSION_MAX_MS;
        }
    }
    private final Map<String, WebLoginAttempt> webLoginAttempts = new HashMap<>();
    /** 全局失败计数（跨 IP 累计，DECISIONS D-12）。 */
    private WebLoginAttempt webLoginGlobal = new WebLoginAttempt();
    private final SharedPreferences sessionPrefs;
    private final SharedPreferences loginPrefs;
    private static final String LOGIN_STATE_KEY = "state";
    /** 一次性提示消息（session token -> msg），刷新页面后不再重复显示。 */
    private final Map<String, String> flashMessages = new HashMap<>();
    /** Web 会话的 CSRF token。 */
    private final Map<String, String> csrfTokens = new HashMap<>();
    /** Web SSO 票据 nonce，防止重放。 */
    private final Map<String, Long> ssoNonces = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, byte[]> appIconMemory = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, Object> appIconLocks = new ConcurrentHashMap<>();
    private volatile File appIconDir;

    /** 连接上限：8 个处理线程 + 32 个排队，超出的直接 503（复审 N-22）。 */
    private static final int POOL_SIZE = 8;
    private static final int QUEUE_SIZE = 32;
    private static final int MAX_CONNECTIONS = POOL_SIZE + QUEUE_SIZE;
    /** 生命周期锁：start/stop 互斥，但不与请求处理共享（复审 N-23）。 */
    private final Object lifecycleLock = new Object();
    /** 内置题库写接口互斥锁：不占用请求生命周期锁（复审 N-23）。 */
    private final Object apiLock = new Object();

    private ServerSocket serverSocket;
    private Thread acceptThread;
    private volatile boolean running;
    private volatile ExecutorService clientPool;
    private final Set<Socket> clients =
            Collections.newSetFromMap(new ConcurrentHashMap<Socket, Boolean>());

    public WebRemoteServer(Context context, int port) {
        this.context = context.getApplicationContext();
        this.port = port;
        this.pref = new PrefManager(this.context);
        this.sessionPrefs = this.context.getSharedPreferences("kidslock_web_sessions", Context.MODE_PRIVATE);
        this.loginPrefs = this.context.getSharedPreferences("kidslock_web_login", Context.MODE_PRIVATE);
        loadSessions();
        loadLoginState();
        loadRebootPinState();
        this.bank = QuestionBank.loadFromAssets(this.context);
        AdminMessages.init(this.context);
    }

    public int getPort() {
        return port;
    }

    public boolean isRunning() {
        return running && serverSocket != null && !serverSocket.isClosed();
    }

    public void start() throws IOException {
        synchronized (lifecycleLock) {
            startLocked();
        }
    }

    private void startLocked() throws IOException {
        if (running) return;
        if (pref.isUsingDefaultPin()) {
            // 防御性检查：默认 PIN 不允许启用 Web 远程（DECISIONS D-02）
            pref.setWebRemoteEnabled(false);
            throw new IOException("parent PIN is still the default");
        }
        ServerSocket socket = new ServerSocket();
        socket.setReuseAddress(true);
        try {
            socket.bind(new InetSocketAddress(port));
        } catch (IOException e) {
            try {
                socket.close();
            } catch (Exception ignore) {
            }
            throw e;
        }
        serverSocket = socket;
        // 有界队列 + 拒绝即 503：避免空闲连接堆满后 OOM / EMFILE（复审 N-22）
        clientPool = new ThreadPoolExecutor(
                POOL_SIZE, POOL_SIZE, 60L, TimeUnit.SECONDS,
                new ArrayBlockingQueue<>(QUEUE_SIZE),
                r -> {
                    Thread thread = new Thread(r, "kidslock-web-conn");
                    thread.setDaemon(true);
                    return thread;
                },
                (r, executor) -> {
                    throw new RejectedExecutionException("kidslock web pool saturated");
                });
        running = true;
        acceptThread = new Thread(this::acceptLoop, "kidslock-web");
        acceptThread.start();
    }

    /**
     * 停止服务：只做同步的必要动作（关 socket），线程收敛放到后台，
     * 避免主线程等待 4 秒（复审 N-23）。
     */
    public void stop() {
        final ExecutorService pool;
        final Thread accept;
        synchronized (lifecycleLock) {
            running = false;
            try {
                if (serverSocket != null) serverSocket.close();
            } catch (Exception ignore) {
            }
            serverSocket = null;

            for (Socket client : clients) {
                try {
                    client.close();
                } catch (Exception ignore) {
                }
            }
            clients.clear();

            pool = clientPool;
            clientPool = null;
            accept = acceptThread;
            acceptThread = null;
        }
        if (pool != null) pool.shutdownNow();
        if ((pool != null || accept != null) && accept != Thread.currentThread()) {
            Thread reaper = new Thread(() -> {
                if (accept != null) {
                    try {
                        accept.join(2000);
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                    }
                }
                if (pool != null) {
                    try {
                        pool.awaitTermination(2, TimeUnit.SECONDS);
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                    }
                }
            }, "kidslock-web-stop");
            reaper.setDaemon(true);
            reaper.start();
        }
    }

    /** 连接已满：回一个最小 503 再关闭，别让浏览器一直等（复审 N-22）。 */
    private void sendBusy(Socket client) {
        try {
            byte[] body = "{\"ok\":false,\"code\":\"SERVER_BUSY\","
                    .concat("\"error\":\"服务器忙，请稍后重试\"}")
                    .getBytes(StandardCharsets.UTF_8);
            String head = "HTTP/1.1 503 Service Unavailable\r\n"
                    + "Content-Type: application/json; charset=utf-8\r\n"
                    + "Content-Length: " + body.length + "\r\n"
                    + "Connection: close\r\n\r\n";
            OutputStream out = client.getOutputStream();
            out.write(head.getBytes(StandardCharsets.UTF_8));
            out.write(body);
            out.flush();
        } catch (Exception ignore) {
        } finally {
            closeQuietly(client);
        }
    }

    private void acceptLoop() {
        while (running) {
            try {
                ServerSocket socket = serverSocket;
                if (socket == null) break;
                Socket client = socket.accept();
                client.setSoTimeout(10000);
                if (!running) {
                    closeQuietly(client);
                    break;
                }
                if (clients.size() >= MAX_CONNECTIONS) {
                    sendBusy(client);
                    continue;
                }
                clients.add(client);
                ExecutorService pool = clientPool;
                if (pool == null) {
                    clients.remove(client);
                    closeQuietly(client);
                    break;
                }
                try {
                    pool.execute(() -> {
                        try {
                            handle(client);
                        } finally {
                            clients.remove(client);
                        }
                    });
                } catch (RejectedExecutionException e) {
                    clients.remove(client);
                    sendBusy(client);
                }
            } catch (Exception e) {
                if (running) {
                    try {
                        Thread.sleep(200);
                    } catch (InterruptedException ignore) {
                        Thread.currentThread().interrupt();
                        break;
                    }
                }
            }
        }
    }

    private static void closeQuietly(Socket socket) {
        try {
            socket.close();
        } catch (Exception ignore) {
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
        requestHeaders = headers;
            Map<String, String> params = new HashMap<>();

            String path = target;
            int queryIndex = target.indexOf('?');
            if (queryIndex >= 0) {
                path = target.substring(0, queryIndex);
                params.putAll(parseForm(target.substring(queryIndex + 1)));
            }

            byte[] body = new byte[0];
            String rawLength = value(headers, "content-length");
            if (rawLength.isEmpty()) {
                if ("POST".equals(method)) {
                    writeJson(out, 411, errorJson("LENGTH_REQUIRED", "",
                            AdminMessages.get("errors", "LENGTH_REQUIRED")));
                    return;
                }
            } else {
                int contentLength;
                try {
                    contentLength = Integer.parseInt(rawLength.trim());
                } catch (Exception e) {
                    writeJson(out, 400, errorJson("BAD_CONTENT_LENGTH", "",
                            AdminMessages.get("errors", "BAD_CONTENT_LENGTH")));
                    return;
                }
                if (contentLength < 0) {
                    writeJson(out, 400, errorJson("BAD_CONTENT_LENGTH", "",
                            AdminMessages.get("errors", "BAD_CONTENT_LENGTH")));
                    return;
                }
                int limit = bodyLimitFor(path);
                if (contentLength > limit) {
                    // 先把声明的一部分 body 读掉，否则直接关连接会让客户端收到 RST、拿不到 413
                    drainQuietly(in, Math.min(contentLength, limit + 1024 * 1024));
                    writeJson(out, 413, errorJson("PAYLOAD_TOO_LARGE", "",
                            AdminMessages.get("errors", "PAYLOAD_TOO_LARGE", "limit", humanBytes(limit))));
                    return;
                }
                if (contentLength > 0) {
                    body = new byte[contentLength];
                    int filled = 0;
                    while (filled < contentLength) {
                        int read = in.read(body, filled, contentLength - filled);
                        if (read < 0) break;
                        filled += read;
                    }
                    if (filled != contentLength) {
                        writeJson(out, 400, errorJson("BAD_CONTENT_LENGTH", "",
                                AdminMessages.get("errors", "BAD_CONTENT_LENGTH")));
                        return;
                    }
                    if ("POST".equals(method) && !path.startsWith("/api/questions")
                            && !path.startsWith("/api/subjects") && !path.startsWith("/api/import")
                            && !path.startsWith("/api/update/")) {
                        params.putAll(parseForm(new String(body, 0, filled, StandardCharsets.UTF_8)));
                    }
                }
            }

            if ("/api/web-sso".equals(path) && "POST".equals(method)) {
            handleWebSso(out, params);
            return;
        }

        String session = sessionToken(headers);

            // 会话过期不要静默失败：/api/* 回 401，表单 POST 跳登录页并标记（复审 R-13）
            if (session == null && "POST".equals(method) && csrfRequired(path)) {
                if (path.startsWith("/api/")) {
                    writeJson(out, 401, errorJson("UNAUTHORIZED", "",
                            AdminMessages.get("errors", "UNAUTHORIZED")));
                } else {
                    redirect(out, "/?expired=1");
                }
                return;
            }

            // 所有会改状态的 POST 都要带 CSRF（登录与设备令牌接口除外，复审 N-08）
            if ("POST".equals(method) && session != null && csrfRequired(path)
                    && !csrfOffered(path, params, headers).equals(csrfFor(session))) {
                writeJson(out, 403, errorJson("CSRF_INVALID", "",
                        AdminMessages.get("errors", "CSRF_INVALID")));
                return;
            }

            if ("/".equals(path) && "GET".equals(method)) {
                if (session != null) {
                    redirect(out, "/dashboard");
                } else {
                    String notice = "";
                    if ("1".equals(value(params, "expired"))) {
                        notice = context.getString(R.string.web_flash_session_expired);
                    } else if ("1".equals(value(params, "pin_changed"))) {
                        notice = context.getString(R.string.web_flash_pin_changed);
                    }
                    writeHtml(out, 200, "OK", loginPage("", notice));
                }
                return;
            }
            if ("/login".equals(path) && "POST".equals(method)) {
                handleLogin(out, params, clientIp);
                return;
            }
            if ("/logout".equals(path) && "POST".equals(method)) {
                if (session != null) {
                    synchronized (sessions) {
                        sessions.remove(session);
                    }
                    removePersistedSession(session);
                    synchronized (flashMessages) {
                        flashMessages.remove(session);
                    }
                    synchronized (csrfTokens) {
                        csrfTokens.remove(session);
                    }
                }
                redirect(out, "/");
                return;
            }
            if ("/logout".equals(path)) {
                // GET 不再能登出：避免被图片/预取等请求踢下线（复审 N-57）
                redirect(out, "/");
                return;
            }
            if ("/api/device/refresh".equals(path) && "POST".equals(method)) {
                String token = value(headers, "x-kidslock-device-token");
                String prev = pref.getPreviousWebRefreshToken();
                if (token.isEmpty()
                        || (!token.equals(pref.getWebRefreshToken())
                        && (prev.isEmpty() || !token.equals(prev)))) {
                    writeJson(out, 403, "{\"ok\":false,\"code\":\"UNAUTHORIZED\","
                            + "\"error\":" + JSONObject.quote(
                            AdminMessages.get("errors", "UNAUTHORIZED")) + "}");
                    return;
                }
                DeviceHeartbeat.requestNow(context);
                writeJson(out, 202, "{\"ok\":true}");
                return;
            }
            if ("/message".equals(path) && "POST".equals(method)) {
                if (session == null) {
                    redirect(out, "/");
                    return;
                }
                String text = value(params, "message").trim();
                if (text.isEmpty()) {
                    setFlash(session, context.getString(R.string.web_flash_message_empty));
                } else {
                    if (text.length() > 500) text = text.substring(0, 500);
                    Log.d(TAG, "message received len=" + text.length()
                            + ", locked=" + pref.isLocked());
                    PromptManager.showMessage(context, text);
                    setFlash(session, pref.isLocked()
                            ? context.getString(R.string.web_flash_message_queued)
                            : context.getString(R.string.web_flash_message_sent));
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
                setFlash(session, context.getString(R.string.web_flash_child_mode_on));
                redirect(out, "/dashboard");
                return;
            }
            if ("/mode/schedule".equals(path) && "POST".equals(method)) {
            if (session == null) {
                redirect(out, "/");
                return;
            }
            applyScheduleMode();
            setFlash(session, "已切换到日程模式");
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
                    setFlash(session, context.getString(R.string.web_flash_remote_unlocked));
                    redirect(out, "/dashboard");
                } else {
                    setFlash(session, context.getString(R.string.web_flash_not_locked));
                    redirect(out, "/dashboard");
                }
                return;
            }
            if (("/admin.css".equals(path) || "/builtin-admin.css".equals(path)) && "GET".equals(method)) {
                writeAsset(out, "admin.css", "text/css; charset=utf-8");
                return;
            }
            if ("/fa.css".equals(path) && "GET".equals(method)) {
                writeAsset(out, "fa.css", "text/css; charset=utf-8");
                return;
            }
            if ("/fa-solid-900.woff2".equals(path) && "GET".equals(method)) {
                writeAsset(out, "fa-solid-900.woff2", "font/woff2");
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
            if ("/web.css".equals(path) && "GET".equals(method)) {
                writeAsset(out, "web-remote/web.css", "text/css; charset=utf-8");
                return;
            }
            if ("/app-picker.js".equals(path) && "GET".equals(method)) {
            writeAsset(out, "web-remote/app-picker.js", "application/javascript; charset=utf-8");
            return;
        }
        if ("/web.js".equals(path) && "GET".equals(method)) {
                writeAsset(out, "web-remote/web.js", "application/javascript; charset=utf-8");
                return;
            }
            if ("/schedule.js".equals(path) && "GET".equals(method)) {
                writeAsset(out, "web-remote/schedule.js", "application/javascript; charset=utf-8");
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
                handleBuiltinPage(out, session);
                return;
            }
            if ("/api/web-health".equals(path) && "GET".equals(method)) {
            writeJson(out, 200, "{\"ok\":true}");
            return;
        }
        if ("/api/debug/adb/status".equals(path) && "GET".equals(method)) {
            if (session == null) {
                writeJson(out, 401, "{\"ok\":false,\"error\":\"UNAUTHORIZED\"}");
                return;
            }
            boolean owner = isDeviceOwner();
            int enabled = adbEnabledValue();
            Boolean listening = owner ? isAdbPortListening() : null;
            writeJson(out, 200, "{\"ok\":true,\"owner\":" + owner
                    + ",\"enabled\":" + enabled + ",\"listening\":" + listening + "}");
            return;
        }
        if ("/api/debug/adb".equals(path) && "POST".equals(method)) {
            if (session == null) {
                writeJson(out, 401, "{\"ok\":false,\"error\":\"UNAUTHORIZED\"}");
                return;
            }
            handleAdbAction(out, body, clientIp);
            return;
        }
        if ("/api/foreground-app".equals(path) && "GET".equals(method)) {
            if (session == null) {
                writeJson(out, 401, "{\"ok\":false,\"error\":\"UNAUTHORIZED\"}");
                return;
            }
            handleForegroundApp(out);
            return;
        }
        if ("/api/settings/interval-whitelist".equals(path) && "POST".equals(method)) {
            if (session == null) {
                writeJson(out, 401, "{\"ok\":false,\"error\":\"UNAUTHORIZED\"}");
                return;
            }
            handleIntervalWhitelist(out, body);
            return;
        }
        if ("/api/update/inspect".equals(path) && "POST".equals(method)) {
            if (session == null) {
                writeJson(out, 401, "{\"ok\":false,\"error\":\"UNAUTHORIZED\"}");
                return;
            }
            handleUpdateInspect(out, body);
            return;
        }
        if ("/api/update/install".equals(path) && "POST".equals(method)) {
            if (session == null) {
                writeJson(out, 401, "{\"ok\":false,\"error\":\"UNAUTHORIZED\"}");
                return;
            }
            handleUpdateInstall(out, body);
            return;
        }
        if ("/api/settings/apps".equals(path) && "POST".equals(method)) {
            if (session == null) {
                writeJson(out, 401, "{\"ok\":false,\"error\":\"UNAUTHORIZED\"}");
                return;
            }
            handleAppListSave(out, body);
            return;
        }
        if (path.startsWith("/api/questions") || path.startsWith("/api/subjects") || path.startsWith("/api/import") || path.startsWith("/api/export") || path.startsWith("/api/admin/") || "/api/restore".equals(path) || "/api/reset".equals(path) || "/api/mastery".equals(path) || "/api/mastery/reset".equals(path)) {
                if (session == null) {
                    writeJson(out, 401, "{\"ok\":false,\"error\":" + JSONObject.quote(AdminMessages.get("errors", "UNAUTHORIZED")) + "}");
                    return;
                }
                synchronized (apiLock) {
                    handleBuiltinApi(out, path, method, params, body);
                }
                return;
            }
            if ("/dashboard".equals(path) && "GET".equals(method)) {
                if (session == null) {
                    redirect(out, "/");
                    return;
                }
                writeHtml(out, 200, "OK", dashboardPage(session, takeFlash(session)));
                return;
            }
            // 分区字段片段：浮窗打开/改年级时按分区生成，页面本身不再保留隐藏卡片。
            if (path.startsWith("/settings/section/") && "GET".equals(method)) {
                if (session == null) {
                    writeHtml(out, 401, "Unauthorized", "");
                    return;
                }
                String sectionName = path.substring("/settings/section/".length());
                String fields = sectionFields(sectionName,
                        clamp(parseInt(value(params, "grade"), pref.getGrade()), 1, 9));
                if (fields == null) {
                    writeHtml(out, 404, "Not Found", "");
                    return;
                }
                writeHtml(out, 200, "OK", fields);
                return;
            }
            if ("/settings".equals(path) && "GET".equals(method)) {
                if (session == null) {
                    redirect(out, "/");
                    return;
                }
                writeHtml(out, 200, "OK", settingsPage(takeFlash(session), session));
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
            if ("/reboot".equals(path) && "POST".equals(method)) {
                if (session == null) {
                    redirect(out, "/");
                    return;
                }
                if (!csrfFor(session).equals(value(params, "csrf"))) {
                    setFlash(session, context.getString(R.string.web_flash_pin_csrf));
                    redirect(out, "/settings");
                    return;
                }
                if (!"1".equals(value(params, "confirm"))) {
                    setFlash(session, context.getString(R.string.web_flash_reboot_confirm));
                    redirect(out, "/settings");
                    return;
                }
                String rebootIp = clientIp == null || clientIp.isEmpty() ? "unknown" : clientIp;
                if (rebootPinLocked(rebootIp)) {
                    setFlash(session, context.getString(R.string.web_flash_reboot_pin_locked));
                    redirect(out, "/settings");
                    return;
                }
                if (!value(params, "pin").trim().equals(pref.getParentPin())) {
                    recordRebootPinFailure(rebootIp);
                    setFlash(session, context.getString(R.string.web_flash_reboot_pin_wrong));
                    redirect(out, "/settings");
                    return;
                }
                resetRebootPinFailures(rebootIp);
                if (!canRestartDevice()) {
                    setFlash(session, context.getString(R.string.web_flash_reboot_unsupported));
                    redirect(out, "/settings");
                    return;
                }
                android.app.admin.DevicePolicyManager dpm =
                        (android.app.admin.DevicePolicyManager) context.getSystemService(Context.DEVICE_POLICY_SERVICE);
                if (dpm == null) {
                    setFlash(session, context.getString(R.string.web_flash_reboot_unsupported));
                    redirect(out, "/settings");
                    return;
                }
                writeHtml(out, 200, "OK", rebootPage());
                out.flush();
                pref.setLastRebootRequestAt(System.currentTimeMillis());
                pref.setLastRebootSource(clientIp == null ? "" : clientIp);
                pref.setLastRebootResult("requested");
                pref.setLastRebootError("");
                Log.i(TAG, "Device reboot requested by web, source=" + clientIp);
                // 先让浏览器收到“正在重启”，再执行设备所有者重启。
                new android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(() -> {
                    try {
                        // reboot(ComponentName) 需要设备管理员组件；传 null 会在系统内部 NPE。
                        dpm.reboot(new ComponentName(context, KidsDeviceAdminReceiver.class));
                    } catch (Exception e) {
                        pref.setLastRebootResult("failed");
                        pref.setLastRebootError(e.getMessage() == null ? e.toString() : e.getMessage());
                        Log.e(TAG, "Device reboot failed", e);
                    }
                }, 500L);
                return;
            }
            if ("/settings/pin".equals(path) && "POST".equals(method)) {
                if (session == null) {
                    redirect(out, "/");
                    return;
                }
                handlePinChange(out, params, session, clientIp);
                return;
            }
            if ("/settings/schedule".equals(path) && "POST".equals(method)) {
                if (session == null) {
                    writeJson(out, 401, "{\"ok\":false,\"code\":\"UNAUTHORIZED\"}");
                    return;
                }
                String error = saveSchedule(params);
                if (error == null) {
                    writeJson(out, 200, "{\"ok\":true}");
                } else {
                    writeJson(out, 400, "{\"ok\":false," + error + "}");
                }
                return;
            }
        // 分区保存：既支持 /settings/section（带 section 字段），也支持 /settings/section/<分区>。
        if ((path.equals("/settings/section") || path.startsWith("/settings/section/"))
                && "POST".equals(method)) {
            if (session == null) {
                writeJson(out, 401, "{\"ok\":false,\"error\":\"UNAUTHORIZED\"}");
                return;
            }
            String section = path.startsWith("/settings/section/")
                    ? path.substring("/settings/section/".length())
                    : value(params, "section");
            String error = applySection(section, params);
            if (error == null) {
                writeJson(out, 200, "{\"ok\":true}");
            } else {
                writeJson(out, 400, "{\"ok\":false,\"code\":" + JSONObject.quote(error) + "}");
            }
            return;
        }
        if ("/settings/mode".equals(path) && "POST".equals(method)) {
            if (session == null) {
                writeJson(out, 401, "{\"ok\":false,\"error\":\"UNAUTHORIZED\"}");
                return;
            }
            String mode = value(params, "mode");
            boolean wasDailyLocked = pref.isLocked() && pref.isDailyLimitReached();
            if ("schedule".equals(mode)) {
                applyScheduleMode();
            } else if ("parent".equals(mode)) {
                applyMode(true, wasDailyLocked);
            } else if ("child".equals(mode)) {
                applyMode(false, wasDailyLocked);
            } else {
                writeJson(out, 400, "{\"ok\":false,\"code\":\"MODE_INVALID\"}");
                return;
            }
            writeJson(out, 200, "{\"ok\":true}");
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
                    setFlash(session, context.getString(R.string.web_flash_subject_required));
                    redirect(out, "/settings");
                    return;
                }
                String warning = applySettings(params);
                setFlash(session, warning == null ? context.getString(R.string.web_flash_saved) : warning);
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

    private void handleWebSso(OutputStream out, Map<String, String> params) throws IOException {
        String ticket = value(params, "ticket").trim();
        if (!validSsoTicket(ticket)) {
            writeJson(out, 403, errorJson("SSO_INVALID", "",
                    AdminMessages.get("errors", "UNAUTHORIZED")));
            return;
        }
        String token = UUID.randomUUID().toString().replace("-", "");
        long now = System.currentTimeMillis();
        Session fresh = new Session(now, now);
        synchronized (sessions) {
            sessions.put(token, fresh);
        }
        persistSession(token, fresh);
        String cookie = "Set-Cookie: KIDSWEB=" + token
                + "; Path=/; HttpOnly; SameSite=Strict; Max-Age="
                + (SESSION_MAX_MS / 1000) + "\r\n";
        writeHtml(out, 302, "Found", "", cookie + "Location: /dashboard\r\n");
    }

    private boolean validSsoTicket(String ticket) {
        if (ticket == null || ticket.isEmpty()) return false;
        String[] parts = ticket.split("\\.");
        if (parts.length != 2) return false;
        try {
            byte[] payloadBytes = Base64.decode(parts[0],
                    Base64.URL_SAFE | Base64.NO_WRAP | Base64.NO_PADDING);
            String payload = new String(payloadBytes, StandardCharsets.UTF_8);
            String[] fields = payload.split("\\|");
            if (fields.length != 3) return false;
            if (!fields[0].equals(pref.getDeviceId())) return false;
            long expiresAt = Long.parseLong(fields[1]);
            long now = System.currentTimeMillis();
            if (expiresAt < now || expiresAt > now + 5 * 60 * 1000L) return false;
            String nonce = fields[2];
            Long seen = ssoNonces.get(nonce);
            if (seen != null && seen > now) return false;
            String data = parts[0];
            if (!verifySsoSig(data, parts[1], pref.getWebRefreshToken())) {
                String prev = pref.getPreviousWebRefreshToken();
                if (prev.isEmpty() || !verifySsoSig(data, parts[1], prev)) return false;
            }
            ssoNonces.put(nonce, expiresAt);
            if (ssoNonces.size() > 200) {
                for (Map.Entry<String, Long> e : ssoNonces.entrySet()) {
                    if (e.getValue() <= now) ssoNonces.remove(e.getKey());
                }
            }
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    private boolean verifySsoSig(String data, String sig, String token) {
        if (token == null || token.isEmpty()) return false;
        try {
            String key = hmacHex(token, "kidslock-web-sso");
            String expected = base64Url(hmac(key, data));
            return MessageDigest.isEqual(expected.getBytes(StandardCharsets.UTF_8),
                    sig.getBytes(StandardCharsets.UTF_8));
        } catch (Exception e) {
            return false;
        }
    }

    private String hmacHex(String key, String data) throws Exception {
        byte[] raw = hmac(key, data);
        StringBuilder sb = new StringBuilder();
        for (byte b : raw) sb.append(String.format("%02x", b));
        return sb.toString();
    }

    private byte[] hmac(String key, String data) throws Exception {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(key.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        return mac.doFinal(data.getBytes(StandardCharsets.UTF_8));
    }

    private String base64Url(byte[] data) {
        return Base64.encodeToString(data,
                Base64.URL_SAFE | Base64.NO_WRAP | Base64.NO_PADDING);
    }

    private void handleLogin(OutputStream out, Map<String, String> params, String clientIp) throws IOException {
        String ip = clientIp == null || clientIp.isEmpty() ? "unknown" : clientIp;
        long lockRemaining = webLockRemaining(ip);
        if (lockRemaining > 0) {
            long sec = Math.max(1, lockRemaining / 1000);
            writeHtml(out, 200, "OK", loginPage(context.getString(R.string.web_flash_pin_retry, sec)));
            return;
        }
        String pin = value(params, "pin").trim();
        if (pin.equals(pref.getParentPin())) {
            resetWebFailures(ip);
            String token = UUID.randomUUID().toString().replace("-", "");
            long now = System.currentTimeMillis();
            Session fresh = new Session(now, now);
            synchronized (sessions) {
                sessions.put(token, fresh);
            }
            persistSession(token, fresh);
            // Cookie 的存活时间对齐「绝对上限」：空闲过期由服务端 30 分钟滑动控制。
            // 若这里写 30 分钟，用户连续操作也会在第 30 分钟被踢回登录页（复审 N-26）。
            String cookie = "Set-Cookie: KIDSWEB=" + token
                    + "; Path=/; HttpOnly; SameSite=Strict; Max-Age="
                    + (SESSION_MAX_MS / 1000) + "\r\n";
            writeHtml(out, 302, "Found", "", cookie + "Location: /dashboard\r\n");
        } else {
            recordWebFailure(ip);
            writeHtml(out, 200, "OK", loginPage(context.getString(R.string.web_flash_pin_wrong)));
        }
    }

    /** Web 登录按来源 IP + 全局累计限速，且计数持久化（DECISIONS D-12）。 */
    private long webLockRemaining(String ip) {
        long now = System.currentTimeMillis();
        synchronized (webLoginAttempts) {
            long mine = remainingOf(webLoginAttempts.get(ip), now);
            long global = remainingOf(webLoginGlobal, now);
            return Math.max(mine, global);
        }
    }

    private static long remainingOf(WebLoginAttempt a, long now) {
        if (a == null) return 0;
        long remain = a.lockedUntil - now;
        return remain > 0 ? remain : 0;
    }

    private void recordWebFailure(String ip) {
        long now = System.currentTimeMillis();
        synchronized (webLoginAttempts) {
            WebLoginAttempt a = webLoginAttempts.get(ip);
            if (a == null) {
                a = new WebLoginAttempt();
                webLoginAttempts.put(ip, a);
            }
            bump(a, now, WEB_MAX_PIN_FAILS);
            bump(webLoginGlobal, now, WEB_PIN_GLOBAL_FAILS);
            if (webLoginAttempts.size() > WEB_MAX_TRACKED_IPS) {
                for (String key : new ArrayList<>(webLoginAttempts.keySet())) {
                    WebLoginAttempt old = webLoginAttempts.get(key);
                    if (old != null && old.lockedUntil <= now
                            && now - old.windowStart > WEB_PIN_FAIL_WINDOW_MS) {
                        webLoginAttempts.remove(key);
                    }
                }
            }
            persistLoginState();
        }
    }

    /** 累加一次失败；达到阈值按指数退避上锁。 */
    private static void bump(WebLoginAttempt a, long now, int threshold) {
        if (a.windowStart == 0) a.windowStart = now;
        if (now - a.windowStart > WEB_PIN_FAIL_WINDOW_MS && a.lockedUntil <= now) {
            a.failures = 0;
            a.windowStart = now;
        }
        a.failures++;
        if (a.failures >= threshold) {
            a.lockLevel = Math.min(5, a.lockLevel + 1);
            long lockMs = WEB_PIN_BASE_LOCK_MS * (1L << (a.lockLevel - 1));
            a.lockedUntil = now + Math.min(lockMs, WEB_PIN_MAX_LOCK_MS);
            a.failures = 0;
            a.windowStart = now;
        }
    }

    private void resetWebFailures(String ip) {
        synchronized (webLoginAttempts) {
            webLoginAttempts.remove(ip);
            webLoginGlobal = new WebLoginAttempt();
            persistLoginState();
        }
    }

    // ==================== 重启二次验证 PIN 限速（独立于 Web 登录） ====================

    /** 重启 PIN 失败计数：5 分钟内错 5 次锁 1 分钟，独立 key，不影响 Web 登录。 */
    private final Map<String, WebLoginAttempt> rebootPinAttempts = new HashMap<>();

    private boolean rebootPinLocked(String ip) {
        long now = System.currentTimeMillis();
        synchronized (rebootPinAttempts) {
            WebLoginAttempt a = rebootPinAttempts.get(ip);
            if (a == null) return false;
            if (a.lockedUntil > now) return true;
            if (now - a.windowStart > WEB_PIN_FAIL_WINDOW_MS) {
                rebootPinAttempts.remove(ip);
            }
            return false;
        }
    }

    private void recordRebootPinFailure(String ip) {
        long now = System.currentTimeMillis();
        synchronized (rebootPinAttempts) {
            WebLoginAttempt a = rebootPinAttempts.get(ip);
            if (a == null || now - a.windowStart > WEB_PIN_FAIL_WINDOW_MS) {
                a = new WebLoginAttempt();
                a.windowStart = now;
                rebootPinAttempts.put(ip, a);
            }
            a.failures++;
            if (a.failures >= WEB_MAX_PIN_FAILS) {
                a.lockedUntil = now + 60 * 1000L; // 固定锁 1 分钟
                a.failures = 0;
                a.windowStart = now;
            }
            persistRebootPinState();
        }
    }

    private void resetRebootPinFailures(String ip) {
        synchronized (rebootPinAttempts) {
            rebootPinAttempts.remove(ip);
            persistRebootPinState();
        }
    }

    private void persistRebootPinState() {
        try {
            JSONObject root = new JSONObject();
            for (Map.Entry<String, WebLoginAttempt> e : rebootPinAttempts.entrySet()) {
                root.put(e.getKey(), attemptJson(e.getValue()));
            }
            loginPrefs.edit().putString("reboot_state", root.toString()).apply();
        } catch (Exception ignore) {
        }
    }

    private void loadRebootPinState() {
        try {
            String raw = loginPrefs.getString("reboot_state", "");
            if (raw == null || raw.isEmpty()) return;
            JSONObject root = new JSONObject(raw);
            long now = System.currentTimeMillis();
            for (Iterator<String> it = root.keys(); it.hasNext(); ) {
                String key = it.next();
                WebLoginAttempt a = attemptFrom(root.optJSONObject(key));
                if (a == null) continue;
                if (a.lockedUntil > now || now - a.windowStart <= WEB_PIN_FAIL_WINDOW_MS) {
                    rebootPinAttempts.put(key, a);
                }
            }
        } catch (Exception ignore) {
        }
    }

    private void persistLoginState() {
        try {
            JSONObject root = new JSONObject();
            JSONObject ips = new JSONObject();
            for (Map.Entry<String, WebLoginAttempt> e : webLoginAttempts.entrySet()) {
                ips.put(e.getKey(), attemptJson(e.getValue()));
            }
            root.put("ips", ips);
            root.put("global", attemptJson(webLoginGlobal));
            loginPrefs.edit().putString(LOGIN_STATE_KEY, root.toString()).apply();
        } catch (Exception ignore) {
        }
    }

    private static JSONObject attemptJson(WebLoginAttempt a) throws org.json.JSONException {
        JSONObject o = new JSONObject();
        o.put("f", a.failures);
        o.put("w", a.windowStart);
        o.put("u", a.lockedUntil);
        o.put("l", a.lockLevel);
        return o;
    }

    private static WebLoginAttempt attemptFrom(JSONObject o) {
        if (o == null) return null;
        WebLoginAttempt a = new WebLoginAttempt();
        a.failures = o.optInt("f", 0);
        a.windowStart = o.optLong("w", 0L);
        a.lockedUntil = o.optLong("u", 0L);
        a.lockLevel = o.optInt("l", 0);
        return a;
    }

    /** 启动时恢复失败计数，并丢弃已过期条目。 */
    private void loadLoginState() {
        try {
            String raw = loginPrefs.getString(LOGIN_STATE_KEY, "");
            if (raw == null || raw.isEmpty()) return;
            JSONObject root = new JSONObject(raw);
            long now = System.currentTimeMillis();
            JSONObject ips = root.optJSONObject("ips");
            if (ips != null) {
                for (Iterator<String> it = ips.keys(); it.hasNext(); ) {
                    String key = it.next();
                    WebLoginAttempt a = attemptFrom(ips.optJSONObject(key));
                    if (a == null) continue;
                    if (a.lockedUntil > now || now - a.windowStart <= WEB_PIN_FAIL_WINDOW_MS) {
                        webLoginAttempts.put(key, a);
                    }
                }
            }
            WebLoginAttempt global = attemptFrom(root.optJSONObject("global"));
            if (global != null) webLoginGlobal = global;
        } catch (Exception ignore) {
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
                Session restored = parsePersistedSession(entry.getValue());
                if (restored != null && !restored.isExpired(now)) {
                    sessions.put(entry.getKey(), restored);
                } else {
                    sessionPrefs.edit().remove(entry.getKey()).apply();
                }
            }
        }
    }

    /** 新格式 "createdAt,lastSeen"；旧版本存的是过期时间戳（Long 或数字字符串）。 */
    private Session parsePersistedSession(Object raw) {
        try {
            if (raw instanceof Long) {
                long expire = (Long) raw;
                return new Session(expire - SESSION_MS, expire - SESSION_MS);
            }
            if (raw instanceof String) {
                String text = ((String) raw).trim();
                int comma = text.indexOf(',');
                if (comma > 0) {
                    long created = Long.parseLong(text.substring(0, comma).trim());
                    long seen = Long.parseLong(text.substring(comma + 1).trim());
                    return new Session(created, seen);
                }
                long expire = Long.parseLong(text);
                return new Session(expire - SESSION_MS, expire - SESSION_MS);
            }
        } catch (Exception ignore) {
        }
        return null;
    }

    private void persistSession(String token, Session session) {
        sessionPrefs.edit()
                .putString(token, session.createdAt + "," + session.lastSeen)
                .apply();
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
            long now = System.currentTimeMillis();
            sweepSessionsLocked(now);
            Session current = sessions.get(token);
            if (current != null && !current.isExpired(now)) {
                current.lastSeen = now;
                if (now - current.lastPersistedAt > SESSION_PERSIST_MS) {
                    current.lastPersistedAt = now;
                    persistSession(token, current);
                }
                return token;
            }
            sessions.remove(token);
            removePersistedSession(token);
            synchronized (csrfTokens) {
                csrfTokens.remove(token);
            }
        }
        return null;
    }

    /** 周期性清掉过期会话及其 CSRF/flash/持久化记录（复审 R-20）。调用方需持有 sessions 锁。 */
    private void sweepSessionsLocked(long now) {
        if (now - lastSessionSweepAt < SESSION_SWEEP_MS) return;
        lastSessionSweepAt = now;
        java.util.List<String> expired = new java.util.ArrayList<>();
        for (java.util.Map.Entry<String, Session> e : sessions.entrySet()) {
            if (e.getValue().isExpired(now)) expired.add(e.getKey());
        }
        for (String token : expired) {
            sessions.remove(token);
            removePersistedSession(token);
            synchronized (csrfTokens) {
                csrfTokens.remove(token);
            }
            synchronized (flashMessages) {
                flashMessages.remove(token);
            }
        }
    }

    /** 为会话生成/复用 CSRF token。 */
    /** 哪些 POST 需要 CSRF：登录、设备令牌刷新不需要，其余都要。 */
    private boolean csrfRequired(String path) {
        return !"/login".equals(path) && !"/api/device/refresh".equals(path);
    }

    /** 表单走 csrf 字段，内置题库 JSON API 走 X-CSRF-Token 头。 */
    private String csrfOffered(String path, Map<String, String> params, Map<String, String> headers) {
        if (path.startsWith("/api/")) return value(headers, "x-csrf-token");
        return value(params, "csrf");
    }

    private String csrfFor(String session) {
        if (session == null) return "";
        synchronized (csrfTokens) {
            String token = csrfTokens.get(session);
            if (token == null) {
                token = UUID.randomUUID().toString().replace("-", "");
                csrfTokens.put(session, token);
            }
            return token;
        }
    }

    /** 供外部（App 内改 PIN）立即让所有 Web 会话失效（复审 N-09）。 */
    public void invalidateAllSessions() {
        clearAllWebSessions();
    }

        private void clearAllWebSessions() {
        synchronized (sessions) {
            sessions.clear();
        }
        synchronized (csrfTokens) {
            csrfTokens.clear();
        }
        synchronized (flashMessages) {
            flashMessages.clear();
        }
        synchronized (webLoginAttempts) {
            webLoginAttempts.clear();
            webLoginGlobal = new WebLoginAttempt();
            persistLoginState();
        }
        sessionPrefs.edit().clear().apply();
    }

    private void handlePinChange(OutputStream out, Map<String, String> params,
                                 String session, String clientIp) throws IOException {
        String ip = clientIp == null || clientIp.isEmpty() ? "unknown" : clientIp;
        long lockRemaining = webLockRemaining(ip);
        if (lockRemaining > 0) {
            long sec = Math.max(1, lockRemaining / 1000);
            setFlash(session, context.getString(R.string.web_flash_pin_retry, sec));
            redirect(out, "/settings");
            return;
        }
        String csrf = value(params, "csrf");
        if (!csrfFor(session).equals(csrf)) {
            setFlash(session, context.getString(R.string.web_flash_pin_csrf));
            redirect(out, "/settings");
            return;
        }
        String current = value(params, "current_pin").trim();
        String newPin = value(params, "new_pin").trim();
        String confirm = value(params, "confirm_pin").trim();
        if (!current.equals(pref.getParentPin())) {
            recordWebFailure(ip);
            setFlash(session, context.getString(R.string.web_flash_pin_wrong));
            redirect(out, "/settings");
            return;
        }
        if (!newPin.matches("\\d{4}")) {
            setFlash(session, context.getString(R.string.web_flash_pin_invalid));
            redirect(out, "/settings");
            return;
        }
        if (!newPin.equals(confirm)) {
            setFlash(session, context.getString(R.string.web_flash_pin_mismatch));
            redirect(out, "/settings");
            return;
        }
        if (newPin.equals(pref.getParentPin())) {
            setFlash(session, context.getString(R.string.web_flash_pin_same));
            redirect(out, "/settings");
            return;
        }
        if (PrefManager.isDefaultPinValue(newPin)) {
            setFlash(session, context.getString(R.string.pin_default_not_allowed));
            redirect(out, "/settings");
            return;
        }
        resetWebFailures(ip);
        pref.setParentPin(newPin);
        clearAllWebSessions();
        String cookie = "Set-Cookie: KIDSWEB=; Path=/; HttpOnly; SameSite=Strict; Max-Age=0\r\n";
        writeHtml(out, 302, "Found", "", cookie + "Location: /?pin_changed=1\r\n");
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
        // D-17：不再自己 startActivity，统一交给 LockService 的锁屏链路
        UiLauncher.requestLock(context, "web_child_lock");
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

    /** 分区浮窗独立保存：只写当前分区的字段。 */
    private String applySection(String section, Map<String, String> p) {
        if ("range".equals(section)) {
            int grade = clamp(parseInt(value(p, "grade"), pref.getGrade()), 1, 9);
            List<String> subjects = bank.gradeSubjects(grade);
            List<String> chosen = new ArrayList<>();
            for (int i = 0; i < subjects.size(); i++) {
                if (p.containsKey("sub" + i)) chosen.add(subjects.get(i));
            }
            if (chosen.isEmpty() && !subjects.isEmpty()) chosen.add(subjects.get(0));
            pref.setGrade(grade);
            pref.setSelectedSubjects(chosen, subjects);
            for (int i = 0; i < subjects.size(); i++) {
                pref.setSubjectEdition(subjects.get(i), value(p, "ed" + i));
            }
            normalizeScopeForGrade(grade);
            return null;
        }
        if ("interval".equals(section)) {
            pref.setIntervalMinutes(clamp(parseInt(value(p, "interval"),
                    pref.getIntervalMinutes()), 1, 120));
            pref.setIntervalLockMode(value(p, "interval_lock_mode"));
            pref.setWrongAdvanceMode("manual".equals(value(p, "wrong"))
                    ? PrefManager.WRONG_ADVANCE_MANUAL : PrefManager.WRONG_ADVANCE_DELAY);
            pref.setWrongDelaySeconds(clamp(parseInt(value(p, "wrong_sec"),
                    pref.getWrongDelaySeconds()), 1, 60));
            // 解锁题数属于出题设置，但输入框在出题间隔卡里（分区保存必须一起写）。
            pref.setUnlockCount(clamp(parseInt(value(p, "unlock"),
                    pref.getUnlockCount()), 1, 20));
            if (p.containsKey("interval_whitelist_present")) {
                Set<String> apps = new HashSet<>();
                for (String key : p.keySet()) {
                    if (key != null && key.startsWith("intervalapp_")) {
                        String pkg = key.substring("intervalapp_".length());
                        if (!pkg.isEmpty()) apps.add(pkg);
                    }
                }
                pref.setIntervalLockWhitelist(apps);
            }
            return null;
        }
        if ("daily".equals(section)) {
            int hour = clamp(parseInt(value(p, "daily_hour"), 0), 0, 23);
            int minute = clamp(parseInt(value(p, "daily_min"), 0), 0, 59);
            int total = hour * 60 + minute;
            pref.setDailyLimitMinutes(total);
            pref.setDailyLimitEnabled(p.containsKey("daily_on") && total > 0);
            return null;
        }
        if ("challenge".equals(section)) {
            int rewardHour = clamp(parseInt(value(p, "reward_hour"), 0), 0, 23);
            int rewardMin = clamp(parseInt(value(p, "reward_min"), 0), 0, 59);
            int questions = clamp(parseInt(value(p, "challenge_questions"),
                    pref.getChallengeQuestions()), 1, 100);
            pref.setRewardMinutes(Math.max(1, Math.min(1439, rewardHour * 60 + rewardMin)));
            pref.setChallengeEnabled(p.containsKey("challenge_on"));
            pref.setChallengeQuestions(questions);
            pref.setChallengeMaxWrong(clamp(parseInt(value(p, "challenge_max_wrong"),
                    pref.getChallengeMaxWrong()), 0, Math.max(0, questions - 1)));
            pref.setChallengeRewardLimitEnabled(p.containsKey("challenge_reward_limit_enabled"));
            pref.setChallengeRewardLimit(clamp(parseInt(value(p, "challenge_reward_limit"),
                    pref.getChallengeRewardLimit()), 1, 20));
            pref.setBadgePeriod(value(p, "badge_period"));
            pref.setChallengeBadgeVisible(p.containsKey("challenge_badge_visible"));
            return null;
        }
        if ("online".equals(section)) {
            pref.setOnline(p.containsKey("online"));
            String serverUrl = value(p, "server_url").trim();
            if (serverUrl.length() > MAX_LEN_URL) serverUrl = serverUrl.substring(0, MAX_LEN_URL);
            if (!serverUrl.isEmpty() && !serverUrl.startsWith("http://")
                    && !serverUrl.startsWith("https://")) serverUrl = "";
            pref.setServerUrl(serverUrl);
            String childId = value(p, "child_id").trim();
            pref.setChildId(childId.length() > MAX_LEN_ID
                    ? childId.substring(0, MAX_LEN_ID) : childId);
            return null;
        }
        if ("content".equals(section)) {
            boolean appBlock = p.containsKey("app_block");
            pref.setAppBlockEnabled(appBlock);
            Set<String> blocked = new HashSet<>();
            for (String key : p.keySet()) {
                if (key != null && key.startsWith("blocked_")) {
                    String pkg = key.substring("blocked_".length());
                    if (!pkg.isEmpty()) blocked.add(pkg);
                }
            }
            String customHome = value(p, "custom_home_pkg").trim();
            if (customHome.length() > MAX_LEN_PKG) customHome = customHome.substring(0, MAX_LEN_PKG);
            if (!customHome.isEmpty() && !isLauncherPackage(customHome)) customHome = "";
            if (!customHome.isEmpty()) blocked.remove(customHome);
            pref.setCustomHomePackage(customHome);
            pref.setBlockedApps(blocked);
            boolean titleBlock = p.containsKey("title_block");
            pref.setTitleBlockEnabled(titleBlock);
            String keywords = value(p, "title_keywords");
            if (keywords.length() > MAX_LEN_KEYWORDS) keywords = keywords.substring(0, MAX_LEN_KEYWORDS);
            pref.setTitleBlockKeywords(keywords);
            Set<String> titleApps = new HashSet<>();
            for (String key : p.keySet()) {
                if (key != null && key.startsWith("titleapp_")) {
                    String pkg = key.substring("titleapp_".length());
                    if (!pkg.isEmpty()) titleApps.add(pkg);
                }
            }
            if (!customHome.isEmpty()) titleApps.remove(customHome);
            pref.setTitleBlockApps(titleApps);
            return null;
        }
        return "UNKNOWN_SECTION";
    }

    private String applySettings(Map<String, String> p) {
        int grade = clamp(parseInt(value(p, "grade"), pref.getGrade()), 1, 9);
        int interval = clamp(parseInt(value(p, "interval"), pref.getIntervalMinutes()), 1, 120);
        int unlock = clamp(parseInt(value(p, "unlock"), pref.getUnlockCount()), 1, 20);
        int wrongSec = clamp(parseInt(value(p, "wrong_sec"), pref.getWrongDelaySeconds()), 1, 60);
        boolean online = p.containsKey("online");
        boolean parent = "parent".equals(value(p, "mode"));
        boolean schedule = "schedule".equals(value(p, "mode"));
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
        int challengeMaxWrong = clamp(parseInt(value(p, "challenge_max_wrong"), pref.getChallengeMaxWrong()),
                0, Math.max(0, challengeQuestions - 1));
        boolean challengeRewardLimitOn = p.containsKey("challenge_reward_limit_enabled");
        int challengeRewardLimit = clamp(parseInt(value(p, "challenge_reward_limit"),
                pref.getChallengeRewardLimit()), 1, 20);
        String badgePeriod = value(p, "badge_period");
        String intervalLockMode = value(p, "interval_lock_mode");
        boolean wasDailyLocked = pref.isLocked() && pref.isDailyLimitReached();

        pref.setDailyLimitMinutes(dailyTotal);
        pref.setDailyLimitEnabled(dailyOn && dailyTotal > 0);
        pref.setRewardMinutes(rewardTotal);
        pref.setChallengeEnabled(challengeOn);
        pref.setChallengeQuestions(challengeQuestions);
        pref.setChallengeMaxWrong(challengeMaxWrong);
        pref.setChallengeRewardLimitEnabled(challengeRewardLimitOn);
        pref.setChallengeRewardLimit(challengeRewardLimit);
        pref.setBadgePeriod(badgePeriod);
        pref.setChallengeBadgeVisible(p.containsKey("challenge_badge_visible"));

        pref.setGrade(grade);
        pref.setIntervalMinutes(interval);
        pref.setUnlockCount(unlock);
        pref.setWrongAdvanceMode(manual ? PrefManager.WRONG_ADVANCE_MANUAL : PrefManager.WRONG_ADVANCE_DELAY);
        pref.setWrongDelaySeconds(wrongSec);
        pref.setOnline(online);
        String serverUrl = value(p, "server_url").trim();
        if (serverUrl.length() > MAX_LEN_URL) {
            serverUrl = serverUrl.substring(0, MAX_LEN_URL);
        }
        if (!serverUrl.isEmpty() && !serverUrl.startsWith("http://")
                && !serverUrl.startsWith("https://")) {
            // 只接受 http(s)，避免把 file:// 之类写进心跳目标（复审 N-51）
            serverUrl = "";
        }
        pref.setServerUrl(serverUrl);
        String childId = value(p, "child_id").trim();
        pref.setChildId(childId.length() > MAX_LEN_ID ? childId.substring(0, MAX_LEN_ID) : childId);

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
        // 写入之后再规范化：顺序反了会让非法版本绕过校验（复审 N-52）
        normalizeScopeForGrade(grade);

        String customHome = value(p, "custom_home_pkg").trim();
        if (customHome.length() > MAX_LEN_PKG) {
            customHome = customHome.substring(0, MAX_LEN_PKG);
        }
        if (!customHome.isEmpty() && !isLauncherPackage(customHome)) {
            // 不在可用桌面列表里就别存，否则桌面模式找不到 HOME 入口（复审 N-51）
            customHome = "";
        }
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
        String keywords = value(p, "title_keywords");
        if (keywords.length() > MAX_LEN_KEYWORDS) {
            keywords = keywords.substring(0, MAX_LEN_KEYWORDS);
        }
        pref.setTitleBlockKeywords(keywords);
        Set<String> titleApps = new HashSet<>();
        for (String key : p.keySet()) {
            if (key != null && key.startsWith("titleapp_")) {
                String pkg = key.substring("titleapp_".length());
                if (!pkg.isEmpty()) titleApps.add(pkg);
            }
        }
        if (!customHome.isEmpty()) titleApps.remove(customHome);
        pref.setTitleBlockApps(titleApps);
        pref.setIntervalLockMode(intervalLockMode);
        if (p.containsKey("interval_whitelist_present")) {
            Set<String> intervalApps = new HashSet<>();
            for (String key : p.keySet()) {
                if (key != null && key.startsWith("intervalapp_")) {
                    String pkg = key.substring("intervalapp_".length());
                    if (!pkg.isEmpty()) intervalApps.add(pkg);
                }
            }
            if (!customHome.isEmpty()) intervalApps.remove(customHome);
            pref.setIntervalLockWhitelist(intervalApps);
        }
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
        if (schedule) {
            applyScheduleMode();
        } else {
            applyMode(parent, wasDailyLocked);
        }
        return warning.isEmpty() ? null : warning;
    }


    /** 切到日程模式：服务保持运行，由日程 tick 计算当前时段。 */
    private void applyScheduleMode() {
        pref.setMode(PrefManager.MODE_SCHEDULE);
        pref.setLocked(false);
        pref.setHomeAliasEnabled(context, false);
        pref.stopTimer();
        KeepAlive.startService(context, null);
        if (pref.isParentMode()) LockScreenActivity.finishForScheduleParent();
    }

    /** 保存日程浮窗；返回错误文案，null 表示成功。 */
    /** 日程校验：返回 null 表示成功，否则返回 JSON 片段（code + 可选参数）。 */
    private String saveSchedule(Map<String, String> p) {
        String raw = value(p, "schedule_json");
        if (raw.length() > 128 * 1024) return scheduleError("SCHEDULE_TOO_LARGE");
        JSONObject root;
        try {
            root = new JSONObject(raw);
        } catch (Exception e) {
            return scheduleError("SCHEDULE_INVALID_JSON");
        }
        String defaultMode = root.optString("default", value(p, "schedule_default"));
        if (!"CHILD".equals(defaultMode)) defaultMode = "PARENT";
        JSONObject days = root.optJSONObject("days");
        if (days == null) days = new JSONObject();
        String[] keys = {"mon", "tue", "wed", "thu", "fri", "sat", "sun"};
        JSONObject normalizedDays = new JSONObject();
        for (String key : keys) {
            JSONArray input = days.optJSONArray(key);
            if (input == null) continue;
            if (input.length() > 24) return scheduleError("SCHEDULE_TOO_MANY_SLOTS", "day", key);
            List<int[]> slots = new ArrayList<>();
            List<String> modes = new ArrayList<>();
            List<String> starts = new ArrayList<>();
            List<String> ends = new ArrayList<>();
            for (int i = 0; i < input.length(); i++) {
                JSONObject item = input.optJSONObject(i);
                if (item == null) return scheduleError("SCHEDULE_SLOT_INVALID", "day", key);
                String startText = item.optString("start", "");
                String endText = item.optString("end", "");
                int start = scheduleMinute(startText);
                int end = scheduleMinute(endText);
                if (start < 0 || end < 0) {
                    return scheduleError("SCHEDULE_TIME_INVALID", "day", key);
                }
                if (end <= start) {
                    return scheduleError("SCHEDULE_TIME_ORDER", "day", key,
                            "start", startText, "end", endText);
                }
                String mode = item.optString("mode", "CHILD");
                if (!"CHILD".equals(mode) && !"PARENT".equals(mode)) {
                    return scheduleError("SCHEDULE_MODE_INVALID", "day", key);
                }
                slots.add(new int[]{start, end});
                modes.add(mode);
                starts.add(startText);
                ends.add(endText);
            }
            List<Integer> order = new ArrayList<>();
            for (int i = 0; i < slots.size(); i++) order.add(i);
            Collections.sort(order, (a, b) -> Integer.compare(slots.get(a)[0], slots.get(b)[0]));
            int lastEnd = -1;
            int lastIndex = -1;
            JSONArray out = new JSONArray();
            for (int idx : order) {
                int[] slot = slots.get(idx);
                if (slot[0] < lastEnd) {
                    return scheduleError("SCHEDULE_OVERLAP", "day", key,
                            "start", starts.get(idx), "end", ends.get(idx),
                            "prevStart", starts.get(lastIndex), "prevEnd", ends.get(lastIndex));
                }
                lastEnd = slot[1];
                lastIndex = idx;
                JSONObject item = new JSONObject();
                try {
                    item.put("start", scheduleTime(slot[0]));
                    item.put("end", scheduleTime(slot[1]));
                    item.put("mode", modes.get(idx));
                } catch (Exception ignore) {
                }
                out.put(item);
            }
            try {
                normalizedDays.put(key, out);
            } catch (Exception ignore) {
            }
        }
        JSONObject normalized = new JSONObject();
        try {
            normalized.put("default", defaultMode);
            normalized.put("days", normalizedDays);
        } catch (Exception ignore) {
        }
        pref.setScheduleDefaultMode(defaultMode);
        pref.setScheduleJson(normalized.toString());
        if (pref.isScheduleMode()) {
            KeepAlive.startService(context, null);
            if (pref.isParentMode()) LockScreenActivity.finishForScheduleParent();
        }
        return null;
    }

    /** 构造日程错误 JSON 片段：{"code":"...","day":"mon",...} 的内容（不含外层花括号）。 */
    private static String scheduleError(String code, String... kv) {
        StringBuilder sb = new StringBuilder("\"code\":").append(JSONObject.quote(code));
        for (int i = 0; i + 1 < kv.length; i += 2) {
            sb.append(",").append(JSONObject.quote(kv[i])).append(":").append(JSONObject.quote(kv[i + 1]));
        }
        return sb.toString();
    }

    private static int scheduleMinute(String text) {
        try {
            String[] parts = text.trim().split(":");
            if (parts.length != 2) return -1;
            int h = Integer.parseInt(parts[0]);
            int m = Integer.parseInt(parts[1]);
            if (h < 0 || h > 23 || m < 0 || m > 59) return -1;
            return h * 60 + m;
        } catch (Exception e) {
            return -1;
        }
    }

    private static String scheduleTime(int minutes) {
        return String.format(java.util.Locale.US, "%02d:%02d", minutes / 60, minutes % 60);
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
        return OverlayState.isAllowed(context);
    }

    /** Android 14+ 的全屏通知权限；低版本没有独立开关，视为可用。 */
    private boolean canUseFullScreenIntent() {
        if (android.os.Build.VERSION.SDK_INT < 34) return true;
        try {
            NotificationManager nm = (NotificationManager)
                    context.getSystemService(Context.NOTIFICATION_SERVICE);
            return nm == null || nm.canUseFullScreenIntent();
        } catch (Exception e) {
            return false;
        }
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

        Map<String, String> tokens = new HashMap<>();
        tokens.put("csrf", esc(csrfFor(session)));
        token(tokens, "title", R.string.web_logs_title);
        tokens.put("warning", defaultPinWarning());
        String flash = takeFlash(session);
        tokens.put("flash", flash.isEmpty() ? "" : "<div class=msg>" + esc(flash) + "</div>");
        token(tokens, "answer_logs", R.string.web_answer_logs);
        token(tokens, "app_logs", R.string.web_app_logs);
        token(tokens, "manage", R.string.web_manage);
        token(tokens, "settings", R.string.web_settings);
        tokens.put("device_ops_card", deviceOpsCard());
        token(tokens, "start_label", R.string.web_start_label);
        token(tokens, "end_label", R.string.web_end_label);
        token(tokens, "query", R.string.web_query);
        token(tokens, "log_settings", R.string.web_log_settings);
        token(tokens, "enable_logs", R.string.web_enable_logs);
        token(tokens, "retention_days", R.string.web_retention_days);
        token(tokens, "filter_hint", R.string.web_log_apps_filter_hint);
        token(tokens, "app_search", R.string.web_app_block_search);
        token(tokens, "save_log_settings", R.string.web_save_log_settings);
        token(tokens, "clean_old_logs", R.string.web_clean_old_logs);
        tokens.put("retention_current",
                esc(context.getString(R.string.web_retention_current, pref.getLogRetentionDays())));
        tokens.put("kind", appKind ? "app" : "answer");
        tokens.put("from", logDate(from));
        tokens.put("to", logDate(to));
        tokens.put("retention_value", String.valueOf(pref.getLogRetentionDays()));
        tokens.put("log_checked", pref.isLogEnabled() ? " checked" : "");
        tokens.put("disabled_warning", pref.isLogEnabled() ? ""
                : "<div class=err>" + esc(context.getString(R.string.web_logs_disabled)) + "</div>");

        StringBuilder filterSelect = new StringBuilder();
        if (appKind) {
            filterSelect.append("<select name=pkg style=\"width:auto;flex:1 1 220px;min-width:0\">")
                    .append("<option value=\"\">")
                    .append(esc(context.getString(R.string.web_all_apps))).append("</option>");
            for (ResolveInfo info : webLauncherApps()) {
                if (info.activityInfo == null) continue;
                String p = info.activityInfo.packageName;
                filterSelect.append("<option value=\"").append(esc(p)).append("\"")
                        .append(p.equals(pkg) ? " selected" : "").append(">")
                        .append(esc(appLabel(p))).append("</option>");
            }
            filterSelect.append("</select>");
        } else {
            filterSelect.append("<select name=type style=\"width:auto;flex:1 1 220px;min-width:0\">")
                    .append("<option value=\"\">")
                    .append(esc(context.getString(R.string.web_all_types))).append("</option>");
            String[] typeCodes = {"active", "interval", "timeout", "challenge"};
            int[] typeLabels = {R.string.log_type_active, R.string.log_type_interval,
                    R.string.log_type_timeout, R.string.log_type_challenge};
            for (int ti = 0; ti < typeCodes.length; ti++) {
                String code = typeCodes[ti];
                filterSelect.append("<option value=\"").append(esc(code)).append("\"")
                        .append(code.equals(type) ? " selected" : "").append(">")
                        .append(esc(context.getString(typeLabels[ti]))).append("</option>");
            }
            filterSelect.append("</select>");
        }
        tokens.put("filter_select", filterSelect.toString());

        StringBuilder table = new StringBuilder();
        if (appKind) {
            appLogsTable(table, store, from, to, pkg, page, limit);
        } else {
            answerLogsTable(table, store, from, to, type, page, limit);
        }
        tokens.put("table", table.toString());

        Set<String> logged = pref.getLoggedApps();
        StringBuilder logApps = new StringBuilder();
        for (ResolveInfo info : webLauncherApps()) {
            if (info.activityInfo == null) continue;
            String p = info.activityInfo.packageName;
            String label = appLabel(p);
            String searchText = (label + " " + p).toLowerCase(Locale.ROOT);
            logApps.append("<label data-name=\"").append(esc(searchText))
                    .append("\" style=\"display:block;padding:4px 0\"><input type=checkbox name=logapp_")
                    .append(esc(p)).append(" value=1").append(logged.contains(p) ? " checked" : "")
                    .append("> <img src=\"/app-icon?pkg=").append(esc(p))
                    .append("&v=").append(appIconVersion(p))
                    .append("\" loading=lazy style=\"width:24px;height:24px;vertical-align:middle;")
                    .append("border-radius:4px;margin-right:6px\"> ")
                    .append(esc(label)).append(" <span class=hint>")
                    .append(esc(p)).append("</span></label>");
        }
        tokens.put("log_apps", logApps.toString());

        tokens.put("logout", logoutForm(session));
        return renderTemplate("web-remote/logs.html", tokens);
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
        int total = store.countAnswers(from, to, type);
        sb.append("<div class=card id=logList><b>").append(esc(context.getString(R.string.web_answer_logs))).append("</b>");
        sb.append("<div style=\"overflow:auto\"><table style=\"width:100%;border-collapse:collapse;font-size:13px;table-layout:fixed\">");
        sb.append("<colgroup><col style=\"width:14%\"><col style=\"width:14%\">"
                + "<col style=\"width:9%\"><col style=\"width:7%\"><col style=\"width:25%\">"
                + "<col style=\"width:6%\"><col style=\"width:6%\">"
                + "<col style=\"width:8%\"><col style=\"width:11%\"></colgroup>");
        sb.append("<tr><th>").append(esc(context.getString(R.string.web_log_start))).append("</th><th>").append(esc(context.getString(R.string.web_log_end))).append("</th><th>").append(esc(context.getString(R.string.web_log_type))).append("</th><th>").append(esc(context.getString(R.string.web_log_total))).append("</th><th>").append(esc(context.getString(R.string.web_log_subjects))).append("</th><th>").append(esc(context.getString(R.string.web_log_correct))).append("</th><th>").append(esc(context.getString(R.string.web_log_wrong))).append("</th><th>").append(esc(context.getString(R.string.web_log_duration))).append("</th><th>").append(esc(context.getString(R.string.web_log_result))).append("</th></tr>");
        for (LogStore.AnswerLog r : rows) {
            sb.append("<tr><td>").append(esc(formatLogTimeShort(r.startedAt))).append("</td><td>")
                    .append(esc(formatLogTimeShort(r.endedAt))).append("</td><td>")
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
        int total = store.countApps(from, to, pkg);
        sb.append("<div class=card id=logList><b>").append(esc(context.getString(R.string.web_app_logs)))
                .append("</b><div class=hint>").append(esc(context.getString(R.string.web_log_apps_hint))).append("</div>");
        sb.append("<div style=\"overflow:auto\"><table style=\"width:100%;border-collapse:collapse;font-size:13px;table-layout:fixed\">");
        sb.append("<colgroup><col style=\"width:15%\"><col style=\"width:15%\">"
                + "<col style=\"width:18%\"><col><col style=\"width:8%\"></colgroup>");
        sb.append("<tr><th>").append(esc(context.getString(R.string.web_log_opened))).append("</th><th>").append(esc(context.getString(R.string.web_log_closed))).append("</th><th>").append(esc(context.getString(R.string.web_log_app))).append("</th><th>").append(esc(context.getString(R.string.web_log_title))).append("</th><th>").append(esc(context.getString(R.string.web_log_duration))).append("</th></tr>");
        for (LogStore.AppLog r : rows) {
            sb.append("<tr><td>").append(esc(formatLogTimeShort(r.openedAt))).append("</td><td>")
                    .append(r.closedAt == null ? context.getString(R.string.web_log_in_progress)
                            : esc(formatLogTimeShort(r.closedAt)))
                    .append("</td><td>")
                    .append(esc(r.label == null || r.label.isEmpty() ? r.pkg : r.label))
                    .append(blockedTag(r.blocked))
                    .append("</td><td>").append(appTitleCell(r))
                    .append("</td><td>").append(esc(formatLogDuration(r.durationSeconds))).append("</td></tr>");
        }
        if (rows.isEmpty()) {
            sb.append("<tr><td colspan=5>").append(esc(context.getString(R.string.web_log_empty))).append("</td></tr>");
        }
        sb.append("</table></div>");
        sb.append("<div class=hint>").append(esc(context.getString(R.string.web_log_title_hint))).append("</div>");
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

    /** 标题单元格：单标题直接显示，多标题折叠展示分段。 */
    /** 题型别名：只支持选择题与判断题，无法识别返回空串。 */
    private static String normalizeQuestionType(String value) {
        String t = value == null ? "" : value.trim().toLowerCase(java.util.Locale.ROOT);
        if (t.equals("choice") || t.equals("选择题") || t.equals("选择")
                || t.equals("单选") || t.equals("单选题")) {
            return "choice";
        }
        if (t.equals("bool") || t.equals("judge") || t.equals("判断题")
                || t.equals("判断") || t.equals("对错")) {
            return "bool";
        }
        return "";
    }

    /** 1=拦截已弹出（红色标签）；2=命中但未弹出（灰色标签）；0=无。 */
    private String blockedTag(int blocked) {
        if (blocked == 1) {
            return "<span class=\"tag-blocked\">"
                    + esc(context.getString(R.string.web_log_blocked)) + "</span>";
        }
        if (blocked == 2) {
            return "<span class=\"tag-blocked tag-blocked-pending\">"
                    + esc(context.getString(R.string.web_log_blocked_pending)) + "</span>";
        }
        return "";
    }

    /** 折叠标题的汇总标签：有已拦截优先显示「含受限」，否则「含命中未弹出」。 */
    private String blockedSummaryTag(int blockedCount, int pendingCount) {
        if (blockedCount > 0) {
            return "<span class=\"tag-blocked\">"
                    + esc(context.getString(R.string.web_log_blocked_sum)) + "</span>";
        }
        if (pendingCount > 0) {
            return "<span class=\"tag-blocked tag-blocked-pending\">"
                    + esc(context.getString(R.string.web_log_blocked_pending_sum)) + "</span>";
        }
        return "";
    }

    private String appTitleCell(LogStore.AppLog r) {
        if (r.titles == null || r.titles.isEmpty()) {
            return esc(r.title == null ? "" : r.title);
        }
        if (r.titles.size() == 1) {
            LogStore.AppTitle only = r.titles.get(0);
            return esc(only.title == null ? "" : only.title) + blockedTag(only.blocked);
        }
        int blockedCount = 0;
        int pendingCount = 0;
        for (LogStore.AppTitle t : r.titles) {
            if (t.blocked == 1) blockedCount++;
            else if (t.blocked == 2) pendingCount++;
        }
        StringBuilder sb = new StringBuilder();
        sb.append("<details><summary>")
                .append(esc(context.getString(R.string.web_log_title_count, r.titles.size())))
                .append(blockedSummaryTag(blockedCount, pendingCount))
                .append("</summary><div style=\"font-size:12px;line-height:1.7;white-space:normal;word-break:break-word\">");
        for (LogStore.AppTitle t : r.titles) {
            String start = formatLogClock(t.startedAt);
            String end = t.endedAt == null
                    ? context.getString(R.string.web_log_in_progress)
                    : formatLogClock(t.endedAt);
            sb.append("<div>")
                    .append(esc(context.getString(R.string.web_log_title_segment,
                            start, end, t.title == null ? "" : t.title,
                            formatLogDuration(t.durationSeconds))))
                    .append(blockedTag(t.blocked))
                    .append("</div>");
        }
        sb.append("</div></details>");
        return sb.toString();
    }

    private String formatLogTimeShort(long time) {
        try {
            return new SimpleDateFormat("MM-dd HH:mm:ss", Locale.CHINA).format(new Date(time));
        } catch (Exception e) {
            return "";
        }
    }

    private String formatLogClock(long time) {
        try {
            return new SimpleDateFormat("HH:mm:ss", Locale.CHINA).format(new Date(time));
        } catch (Exception e) {
            return "";
        }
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

    private String loginPage(String error) {
        return loginPage(error, "");
    }

    private String loginPage(String error, String notice) {
        Map<String, String> tokens = new HashMap<>();
        tokens.put("title", esc(context.getString(R.string.web_title)));
        tokens.put("login_hint", esc(context.getString(R.string.web_login_hint)));
        tokens.put("pin_label", esc(context.getString(R.string.web_pin_label)));
        tokens.put("login", esc(context.getString(R.string.web_login)));
        tokens.put("notice", notice == null || notice.isEmpty()
                ? ""
                : "<div class=msg>" + esc(notice) + "</div>");
        tokens.put("error", error == null || error.isEmpty()
                ? ""
                : "<div class=err>" + esc(error) + "</div>");
        return renderTemplate("web-remote/login.html", tokens);
    }

    /** 读取 assets 模板并替换 {{token}}；调用方负责对文本 token 做转义。 */
    private String renderTemplate(String asset, Map<String, String> tokens) {
        String html;
        try {
            html = readAssetText(asset);
        } catch (IOException e) {
            return "<html><body>" + esc(AdminMessages.get("errors", "READ_ASSET_FAILED",
                    "detail", e.getMessage() == null ? "" : e.getMessage())) + "</body></html>";
        }
        for (Map.Entry<String, String> token : tokens.entrySet()) {
            String value = token.getValue();
            html = html.replace("{{" + token.getKey() + "}}", value == null ? "" : value);
        }
        return html;
    }

    /** 默认 PIN 未修改时的统一提示。 */
    private String defaultPinWarning() {
        return pref.isUsingDefaultPin()
                ? "<div style=\"background:#e0a800;color:#1b263b;padding:10px;border-radius:8px;"
                + "margin:12px 0;font-weight:bold\">"
                + esc(context.getString(R.string.default_pin_warning)) + "</div>"
                : "";
    }

    private String dashboardPage(String session, String msg) {
        Map<String, String> tokens = new HashMap<>();
        tokens.put("csrf", esc(csrfFor(session)));
        token(tokens, "title", R.string.web_title);
        tokens.put("warning", defaultPinWarning());
        tokens.put("flash", msg == null || msg.isEmpty() ? "" : "<div class=msg>" + esc(msg) + "</div>");
        tokens.put("version_line", esc(context.getString(R.string.web_version_label) + versionText()));
        String modeText;
        if (pref.isScheduleMode()) {
            modeText = "当前模式：日程模式（"
                    + (pref.isChildMode() ? "孩子时段" : "家长时段") + "）";
        } else {
            modeText = context.getString(R.string.web_mode_label)
                    + context.getString(pref.isChildMode() ? R.string.web_mode_child : R.string.web_mode_parent);
        }
        tokens.put("mode_line", esc(modeText));
        String foregroundPkg = pref.getForegroundPackage();
        tokens.put("foreground_line", esc(context.getString(R.string.web_foreground_label)
                + (foregroundPkg != null && !foregroundPkg.isEmpty()
                ? appLabel(foregroundPkg) + " · " + foregroundPkg
                : context.getString(R.string.value_unknown))));
        tokens.put("playing_line", playingLine());
        tokens.put("status_html", dashboardStatusHtml());
        token(tokens, "refresh", R.string.web_refresh);
        token(tokens, "builtin_admin", R.string.web_builtin_admin);
        token(tokens, "settings", R.string.web_settings);
        token(tokens, "logs", R.string.web_logs);
        String csrfField = "<input type=hidden name=csrf value=\"" + esc(csrfFor(session)) + "\">";
        tokens.put("unlock_form", pref.isLocked()
                ? "<form method=post action=/unlock style=\"margin:10px 0\">" + csrfField
                + "<button type=submit class=btn-unlock>"
                + esc(context.getString(R.string.web_remote_unlock)) + "</button></form>"
                : "");
        token(tokens, "message_title", R.string.web_message_title);
        token(tokens, "message_placeholder", R.string.web_message_placeholder);
        token(tokens, "send_message", R.string.web_send_message);
        token(tokens, "message_hint", R.string.web_message_hint);
        tokens.put("mode_schedule_form",
                "<form method=post action=/mode/schedule style=\"margin:0;flex:1 1 160px\">"
                + "<input type=hidden name=csrf value=\"" + esc(csrfFor(session)) + "\">"
                + "<button type=submit class=btn-unlock style=\"width:100%\""
                + (pref.isScheduleMode() ? " disabled" : "") + ">"
                + (pref.isScheduleMode() ? "日程模式已启用" : "切换到日程模式")
                + "</button></form>");
        tokens.put("mode_toggle_form",
                "<form method=post action=/toggle-mode style=\"margin:0;flex:1 1 160px\">"
                        + "<input type=hidden name=csrf value=\"" + esc(csrfFor(session)) + "\">"
                        + "<button type=submit class=btn-unlock style=\"width:100%\">"
                        + esc(context.getString(pref.isChildMode()
                        ? R.string.web_mode_toggle_parent : R.string.mode_toggle_child))
                        + "</button></form>");
        token(tokens, "child_mode_now", R.string.child_mode_now);
        token(tokens, "today_title", R.string.web_today_title);
        tokens.put("today_answered", esc(context.getString(R.string.web_today_answered,
                pref.getDailyAnswered(), pref.getDailyCorrectCount(), pref.getDailyWrongCount())));
        tokens.put("today_rounds", esc(context.getString(R.string.web_today_rounds,
                pref.getDailyLockRounds(), pref.getDailyPracticeRounds(),
                pref.getDailyLimitRounds(), pref.getDailyChallengeRounds())));
        tokens.put("today_remaining", esc(pref.isDailyLimitEnabled()
                ? context.getString(R.string.web_today_remaining_on, formatRemaining(pref.getDailyRemainingSeconds()))
                : context.getString(R.string.web_today_remaining_off)));
        tokens.put("today_total", esc(context.getString(R.string.web_today_total,
                formatDuration(pref.getDailyTotalSeconds()))));
        int[] badgeCounts = pref.getBadgeCounts();
        String badgePeriod = pref.getBadgePeriod();
        String badgePeriodLabel = context.getString(
                PrefManager.BADGE_PERIOD_WEEK.equals(badgePeriod) ? R.string.web_badge_period_week
                        : (PrefManager.BADGE_PERIOD_MONTH.equals(badgePeriod)
                        ? R.string.web_badge_period_month : R.string.web_badge_period_day));
        tokens.put("today_badge", esc(context.getString(R.string.web_today_badge,
                badgePeriodLabel, badgeCounts[0], badgeCounts[1])));
        tokens.put("today_reward", esc(context.getString(R.string.web_today_reward,
                formatDuration(pref.getDailyRewardSeconds()))));
        tokens.put("today_run", esc(runSnapshotText(pref)));
        tokens.put("reward_remaining", esc(context.getString(R.string.web_reward_remaining,
                pref.isRewardActive()
                        ? formatRemaining(pref.getRewardRemainingMillis() / 1000L)
                        : context.getString(R.string.value_none))));
        token(tokens, "reset_reward", R.string.reset_reward);
        tokens.put("logout", logoutForm(session));
        return renderTemplate("web-remote/dashboard.html", tokens);
    }

    private String playingLine() {
        boolean nowPlayingFresh = pref.isNowPlayingFresh();
        String title = nowPlayingFresh ? pref.getNowPlayingTitle() : "";
        String artist = nowPlayingFresh ? pref.getNowPlayingArtist() : "";
        String pkg = nowPlayingFresh ? pref.getNowPlayingPackage() : "";
        boolean uiFallback = false;
        if ((title == null || title.trim().isEmpty())
                && NowPlayingService.isValidTitle(pref.getUiTitle())
                && pref.getUiTitlePackage().equals(pref.getForegroundPackage())
                && !pref.getUiTitlePackage().equals(defaultHomePackage())
                && System.currentTimeMillis() - pref.getUiTitleAt() <= 60_000L) {
            title = pref.getUiTitle();
            pkg = pref.getUiTitlePackage();
            artist = "";
            uiFallback = true;
        }
        if (title == null || title.trim().isEmpty()) {
            return esc(context.getString(R.string.web_playing_label)
                    + esc(context.getString(R.string.web_playing_none)));
        }
        StringBuilder sb = new StringBuilder(context.getString(R.string.web_playing_label)).append(title);
        if (artist != null && !artist.trim().isEmpty()) sb.append(" · ").append(artist);
        if (pkg != null && !pkg.isEmpty()) sb.append(" · ").append(appLabel(pkg));
        if (uiFallback) sb.append(" · ").append(context.getString(R.string.web_ui_fallback_tag));
        return esc(sb.toString());
    }

    private String dashboardStatusHtml() {
        String label = esc(context.getString(R.string.status_label));
        if (pref.isLocked()) {
            if (pref.isRewardActive()) {
                return "<div>" + label + esc(context.getString(R.string.web_status_locked_reward,
                        formatRemaining(pref.getRewardRemainingMillis() / 1000L))) + "</div>";
            }
            if (pref.isDailyLimitReached()) {
                String exceeded = formatExceededMinutes(pref.getDailyLimitMinutes());
                return "<div>" + label + esc(context.getString(pref.isChallengeEnabled()
                        ? R.string.web_status_locked_daily_challenge
                        : R.string.web_status_locked_daily_parent, exceeded)) + "</div>";
            }
            if (pref.isDailyLimitEnabled()) {
                return "<div>" + label + esc(context.getString(R.string.web_status_locked_daily_remaining,
                        formatRemaining(pref.getDailyRemainingSeconds()))) + "</div>";
            }
            return "<div>" + label + esc(context.getString(R.string.web_status_locked_wait)) + "</div>";
        }
        if (pref.isTimerPaused()) {
            return "<div>" + label + esc(context.getString(R.string.web_status_practice)) + "</div>";
        }
        if (pref.isTimerActive()) {
            long remain = Math.max(0, pref.getRemainingMillis() / 1000);
            String text = String.format(Locale.CHINA, "%02d:%02d", remain / 60, remain % 60);
            return "<div>" + label + esc(context.getString(R.string.web_status_free_prefix))
                    + "<span id=countdown data-remain=" + remain
                    + " data-done=\"" + esc(context.getString(R.string.web_countdown_done)) + "\">"
                    + text + "</span></div>";
        }
        return "<div>" + label + esc(context.getString(R.string.web_status_idle)) + "</div>";
    }

    private String sectionCards() {
        List<String> subjects = pref.getSelectedSubjects(bank.gradeSubjects(pref.getGrade()));
        String subjectText = subjects.isEmpty() ? "未选择" : joinText(subjects, " / ");
        int remainingMin = (int) (pref.getDailyRemainingSeconds() / 60L);
        String dailyLimitText = "限制 " + pref.getDailyLimitMinutes() + " 分钟";
        String dailyWatchedText = "已看 " + formatDuration(pref.getDailyTotalSeconds());
        String dailyText = pref.isDailyLimitEnabled()
                ? (pref.isDailyLimitReached()
                ? dailyLimitText + " · " + dailyWatchedText + " · 今日已用完"
                : dailyLimitText + " · " + dailyWatchedText + " · 剩余 " + remainingMin + " 分钟")
                : "未启用 · " + dailyLimitText + " · " + dailyWatchedText;
        String intervalText = pref.getIntervalMinutes() + " 分钟";
        String wrongText = "manual".equals(pref.getWrongAdvanceMode()) ? "任意键" : "延时 "
                + pref.getWrongDelaySeconds() + " 秒";
        String challengeText = pref.isChallengeEnabled()
                ? pref.getChallengeQuestions() + " 题 · 奖励 " + pref.getRewardMinutes() + " 分钟"
                : "未启用";
        String onlineText = pref.isOnline()
                ? (pref.getServerUrl().isEmpty() ? "已开启 · 未配置地址" : pref.getServerUrl())
                : "未启用";
        String contentText = "应用限制 " + (pref.isAppBlockEnabled() ? "开" : "关")
                + " · " + pref.getBlockedApps().size() + " 个应用 · 标题限制 "
                + (pref.isTitleBlockEnabled() ? "开" : "关")
                + " · 关键词 " + (pref.getTitleBlockKeywords().isEmpty() ? "无" : "已设置");
        StringBuilder sb = new StringBuilder();
        sb.append("<div class=section-grid>");
        sb.append(sectionCard("出题范围", pref.getGrade() + " 年级 · " + esc(subjectText), "range"));
        sb.append(sectionCard("出题间隔", intervalText + " · 答错后：" + wrongText, "interval"));
        sb.append(sectionCard("每日限时", dailyText, "daily"));
        sb.append(sectionCard("答题挑战", challengeText, "challenge"));
        sb.append(sectionCard("在线题库", esc(onlineText), "online"));
        sb.append(sectionCard("内容限制", contentText, "content"));
        sb.append("</div>");
        return sb.toString();
    }

    private String sectionCard(String title, String summary, String key) {
        return "<div class=card><b>" + esc(title) + "</b><div class=hint>" + summary
                + "</div><button type=button class=btn-refresh data-section=\"" + key
                + "\">设置</button></div>";
    }

    private static String joinText(List<String> values, String sep) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < values.size(); i++) {
            if (i > 0) sb.append(sep);
            sb.append(values.get(i));
        }
        return sb.toString();
    }

    private String gradeSelectHtml(int grade) {
        StringBuilder gradeOptions = new StringBuilder();
        for (int g = 1; g <= 9; g++) {
            gradeOptions.append("<option value=").append(g)
                    .append(g == grade ? " selected" : "").append(">")
                    .append(gradeLabel(g)).append("</option>");
        }
        return "<select name=grade data-grade-select>" + gradeOptions + "</select>";
    }

    private String subjectRowsHtml(int grade, List<String> subjects, List<String> selected) {
        StringBuilder subjectRows = new StringBuilder();
        if (subjects.isEmpty()) {
            subjectRows.append("<p class=hint>").append(esc(context.getString(R.string.web_no_subjects))).append("</p>");
        }
        for (int i = 0; i < subjects.size(); i++) {
            String subject = subjects.get(i);
            boolean on = selected.contains(subject);
            String edition = pref.getEditionForSubject(subject);
            List<String> editionList = bank.editionsForSubject(grade, subject);
            if (!edition.isEmpty() && !editionList.contains(edition)) edition = "";
            subjectRows.append("<div class=subject><label><input type=checkbox name=sub").append(i)
                    .append(" value=1").append(on ? " checked" : "").append("> ")
                    .append(esc(subject)).append("</label>");
            subjectRows.append("<select name=ed").append(i).append("><option value=\"\">")
                    .append(esc(context.getString(R.string.web_any_edition))).append("</option>");
            for (String ed : editionList) {
                subjectRows.append("<option value=\"").append(esc(ed)).append("\"")
                        .append(ed.equals(edition) ? " selected" : "").append(">")
                        .append(esc(ed)).append("</option>");
            }
            subjectRows.append("</select></div>");
        }
        return subjectRows.toString();
    }

    /** 分区字段模板入口：返回 null 表示该分区还没有模板化。 */
    private String sectionFields(String name, int grade) {
        if ("range".equals(name)) return rangeFields(grade);
        if ("interval".equals(name)) return intervalFields();
        if ("daily".equals(name)) return dailyFields();
        if ("challenge".equals(name)) return challengeFields();
        if ("online".equals(name)) return onlineFields();
        if ("content".equals(name)) return contentFields();
        return null;
    }

    /** 出题范围字段模板：HTML 在 assets，Java 只组装 token。 */
    private String rangeFields(int grade) {
        List<String> subjects = bank.gradeSubjects(grade);
        List<String> selected = pref.getSelectedSubjects(subjects);
        Map<String, String> tokens = new HashMap<>();
        token(tokens, "grade_title", R.string.web_grade_title);
        tokens.put("grade_select", gradeSelectHtml(grade));
        token(tokens, "subject_title", R.string.web_subject_title);
        tokens.put("subject_rows", subjectRowsHtml(grade, subjects, selected));
        tokens.put("coverage", coverageBlock(grade, subjects, selected));
        return renderTemplate("web-remote/section-range.html", tokens);
    }

    /** 出题间隔字段模板：HTML 在 assets，Java 只组装 token。 */
    private String intervalFields() {
        String intervalMode = pref.getIntervalLockMode();
        StringBuilder modeOptions = new StringBuilder();
        for (String[] option : new String[][]{
                {PrefManager.INTERVAL_MODE_ALL, context.getString(R.string.interval_lock_mode_all)},
                {PrefManager.INTERVAL_MODE_OFF, context.getString(R.string.interval_lock_mode_off)},
                {PrefManager.INTERVAL_MODE_WHITELIST, context.getString(R.string.interval_lock_mode_whitelist)}}) {
            modeOptions.append("<option value=\"").append(option[0]).append("\"")
                    .append(option[0].equals(intervalMode) ? " selected" : "")
                    .append(">").append(esc(option[1])).append("</option>");
        }
        String homePkg = defaultHomePackage();
        String customHome = pref.getCustomHomePackage();
        Set<String> intervalApps = pref.getIntervalLockWhitelist();
        List<ResolveInfo> intervalList = sortedAppsForSettings(intervalApps, homePkg, customHome, true);
        // 手动加入的白名单包（没有 launcher 入口，如 com.tianci.tv）也要渲染成勾选项，
        // 否则下一次分区保存会把它丢掉。
        Set<String> shown = new HashSet<>();
        for (ResolveInfo info : intervalList) {
            if (info.activityInfo != null) shown.add(info.activityInfo.packageName);
        }
        for (String extra : intervalApps) {
            if (extra == null || extra.isEmpty() || shown.contains(extra)) continue;
            if (extra.equals(context.getPackageName())) continue;
            if (extra.equals(homePkg) || extra.equals(customHome)) continue;
            ResolveInfo ri = new ResolveInfo();
            android.content.pm.ActivityInfo ai = new android.content.pm.ActivityInfo();
            ai.packageName = extra;
            ri.activityInfo = ai;
            intervalList.add(ri);
            shown.add(extra);
        }
        int intervalCount = countSelected(intervalList, intervalApps);
        boolean whitelist = PrefManager.INTERVAL_MODE_WHITELIST.equals(intervalMode);
        boolean showA11yWarning = whitelist && !isAccessibilityEnabled();
        Map<String, String> tokens = new HashMap<>();
        token(tokens, "interval_title", R.string.web_section_interval);
        token(tokens, "interval_label", R.string.web_interval_label);
        tokens.put("interval_value", String.valueOf(pref.getIntervalMinutes()));
        token(tokens, "interval_mode_label", R.string.web_interval_mode_label);
        tokens.put("interval_mode_options", modeOptions.toString());
        token(tokens, "interval_mode_hint", R.string.web_interval_mode_hint);
        tokens.put("interval_whitelist_hidden", whitelist ? "" : "hidden");
        tokens.put("interval_a11y", isAccessibilityEnabled() ? "1" : "0");
        tokens.put("a11y_warning_hidden", showA11yWarning ? "" : "hidden");
        token(tokens, "whitelist_a11y_warning", R.string.web_interval_whitelist_a11y_warning);
        token(tokens, "interval_whitelist_title", R.string.web_interval_whitelist_title);
        token(tokens, "interval_whitelist_search", R.string.web_app_block_search);
        token(tokens, "interval_whitelist_pick_label", R.string.web_interval_whitelist_pick_label);
        tokens.put("interval_whitelist_pick_count",
                esc(context.getString(R.string.web_app_pick_count, intervalCount)));
        token(tokens, "interval_add_foreground", R.string.web_interval_whitelist_add_foreground);
        tokens.put("interval_whitelist_apps",
                appRows(intervalList, intervalApps, "intervalapp_", 24));
        token(tokens, "interval_whitelist_hint", R.string.web_interval_whitelist_hint);
        token(tokens, "unlock_label", R.string.web_unlock_label);
        tokens.put("unlock_value", String.valueOf(pref.getUnlockCount()));
        token(tokens, "wrong_title", R.string.settings_section_wrong);
        tokens.put("wrong_radios", radio("wrong", "delay", context.getString(R.string.web_wrong_delay),
                pref.isWrongAdvanceDelay())
                + radio("wrong", "manual", context.getString(R.string.web_wrong_manual),
                !pref.isWrongAdvanceDelay()));
        token(tokens, "wrong_seconds", R.string.web_wrong_seconds);
        tokens.put("wrong_seconds_value", String.valueOf(pref.getWrongDelaySeconds()));
        return renderTemplate("web-remote/section-interval.html", tokens);
    }

    /** 每日限时字段模板：HTML 在 assets，Java 只组装 token。 */
    private String dailyFields() {
        Map<String, String> tokens = new HashMap<>();
        token(tokens, "daily_title", R.string.settings_section_daily);
        token(tokens, "daily_enable", R.string.web_daily_enable);
        tokens.put("daily_checked", pref.isDailyLimitEnabled() ? " checked" : "");
        token(tokens, "daily_hour", R.string.web_daily_hour);
        token(tokens, "daily_min", R.string.web_daily_min);
        tokens.put("daily_hour_value", String.valueOf(pref.getDailyLimitMinutes() / 60));
        tokens.put("daily_min_value", String.valueOf(pref.getDailyLimitMinutes() % 60));
        String dailyStatus = pref.isDailyLimitEnabled()
                ? context.getString(R.string.web_daily_remaining_prefix) + formatRemaining(pref.getDailyRemainingSeconds())
                + (pref.isDailyLimitReached() ? context.getString(R.string.web_limit_reached) : "")
                : context.getString(R.string.web_today_remaining_off);
        tokens.put("daily_status", esc(dailyStatus));
        tokens.put("daily_total", esc(context.getString(R.string.web_daily_total_prefix)
                + formatDuration(pref.getDailyTotalSeconds())));
        return renderTemplate("web-remote/section-daily.html", tokens);
    }

    /** 答题挑战字段模板：HTML 在 assets，Java 只组装 token。 */
    private String challengeFields() {
        Map<String, String> tokens = new HashMap<>();
        token(tokens, "challenge_title", R.string.settings_section_challenge);
        token(tokens, "reward_hour", R.string.web_reward_hour);
        token(tokens, "reward_min", R.string.web_reward_min);
        tokens.put("reward_hour_value", String.valueOf(pref.getRewardMinutes() / 60));
        tokens.put("reward_min_value", String.valueOf(pref.getRewardMinutes() % 60));
        token(tokens, "challenge_enable", R.string.web_challenge_enable);
        tokens.put("challenge_checked", pref.isChallengeEnabled() ? " checked" : "");
        token(tokens, "challenge_questions", R.string.web_challenge_questions);
        tokens.put("challenge_questions_value", String.valueOf(pref.getChallengeQuestions()));
        token(tokens, "challenge_wrong", R.string.web_challenge_max_wrong);
        tokens.put("challenge_wrong_value", String.valueOf(pref.getChallengeMaxWrong()));
        token(tokens, "challenge_hint", R.string.web_challenge_hint);
        token(tokens, "challenge_reward_limit_toggle", R.string.web_challenge_reward_limit_toggle);
        token(tokens, "challenge_reward_limit_label", R.string.web_challenge_reward_limit);
        token(tokens, "challenge_reward_limit_hint", R.string.web_challenge_reward_limit_hint);
        token(tokens, "challenge_apply_hint", R.string.web_challenge_apply_hint);
        tokens.put("challenge_reward_limit_checked",
                pref.isChallengeRewardLimitEnabled() ? " checked" : "");
        tokens.put("challenge_reward_limit_value",
                String.valueOf(pref.getChallengeRewardLimit()));
        token(tokens, "badge_period_label", R.string.web_badge_period);
        token(tokens, "badge_period_hint", R.string.web_badge_period_hint);
        token(tokens, "challenge_badge_visible_label", R.string.web_challenge_badge_visible);
        token(tokens, "challenge_badge_visible_hint", R.string.web_challenge_badge_visible_hint);
        tokens.put("challenge_badge_visible_checked",
                pref.isChallengeBadgeVisible() ? "checked" : "");
        String currentPeriod = pref.getBadgePeriod();
        StringBuilder periodOptions = new StringBuilder();
        for (String[] option : new String[][]{
                {PrefManager.BADGE_PERIOD_DAY, context.getString(R.string.badge_period_day)},
                {PrefManager.BADGE_PERIOD_WEEK, context.getString(R.string.badge_period_week)},
                {PrefManager.BADGE_PERIOD_MONTH, context.getString(R.string.badge_period_month)}}) {
            periodOptions.append("<option value=\"").append(option[0]).append("\"")
                    .append(option[0].equals(currentPeriod) ? " selected" : "")
                    .append(">").append(esc(option[1])).append("</option>");
        }
        tokens.put("badge_period_options", periodOptions.toString());
        return renderTemplate("web-remote/section-challenge.html", tokens);
    }

    /** 在线题库字段模板：HTML 在 assets，Java 只组装 token。 */
    private String onlineFields() {
        Map<String, String> tokens = new HashMap<>();
        token(tokens, "online_title", R.string.web_section_online);
        token(tokens, "online_enable", R.string.web_online_enable);
        tokens.put("online_checked", pref.isOnline() ? " checked" : "");
        token(tokens, "server_url", R.string.web_server_url);
        tokens.put("server_url_value", esc(pref.getServerUrl()));
        token(tokens, "child_id", R.string.web_child_id);
        tokens.put("child_id_value", esc(pref.getChildId()));
        return renderTemplate("web-remote/section-online.html", tokens);
    }

    /** 内容限制字段模板：应用拦截 + 桌面应用 + 标题关键词，HTML 在 assets。 */
    private String contentFields() {
        String homePkg = defaultHomePackage();
        String customHome = pref.getCustomHomePackage();
        Set<String> blockedApps = pref.getBlockedApps();
        List<ResolveInfo> blockedList = sortedAppsForSettings(blockedApps, homePkg, customHome, true);
        int blockedCount = countSelected(blockedList, blockedApps);
        Set<String> titleApps = pref.getTitleBlockApps();
        List<ResolveInfo> titleList = sortedAppsForSettings(titleApps, homePkg, customHome, true);
        int titleCount = countSelected(titleList, titleApps);
        Map<String, String> tokens = new HashMap<>();
        token(tokens, "app_block_title", R.string.web_section_app_block);
        token(tokens, "app_block_enable", R.string.web_app_block_enable);
        tokens.put("app_block_checked", pref.isAppBlockEnabled() ? " checked" : "");
        tokens.put("app_block_count", esc(context.getString(R.string.web_app_block_count, blockedCount)));
        tokens.put("app_block_warning", pref.isAppBlockEnabled() && !isAccessibilityEnabled()
                ? "<p class=hint style=\"color:#e63946\">"
                + esc(context.getString(R.string.web_app_block_no_a11y)) + "</p>"
                : "");
        token(tokens, "app_block_search", R.string.web_app_block_search);
        tokens.put("app_block_apps", appRows(blockedList, blockedApps, "blocked_", 24));
        token(tokens, "app_block_pick_label", R.string.web_app_block_pick_label);
        tokens.put("app_block_pick_count",
                esc(context.getString(R.string.web_app_pick_count, blockedCount)));
        token(tokens, "custom_home_title", R.string.web_custom_home_title);
        token(tokens, "custom_home_label", R.string.web_custom_home_label);
        tokens.put("custom_home_options", customHomeOptions(customHome));
        token(tokens, "custom_home_hint", R.string.web_custom_home_hint);
        token(tokens, "title_block_title", R.string.web_title_block_title);
        token(tokens, "title_block_enable", R.string.web_title_block_enable);
        tokens.put("title_block_checked", pref.isTitleBlockEnabled() ? " checked" : "");
        tokens.put("title_block_warning",
                pref.isTitleBlockEnabled() && (!isAccessibilityEnabled() || !isNotificationAccessEnabled())
                        ? "<p class=hint style=\"color:#e63946\">"
                        + esc(context.getString(R.string.web_title_block_warning)) + "</p>"
                        : "");
        token(tokens, "title_keywords_label", R.string.web_title_keywords_label);
        token(tokens, "title_keywords_placeholder", R.string.web_title_keywords_placeholder);
        tokens.put("title_keywords_value", esc(pref.getTitleBlockKeywords()));
        token(tokens, "title_apps_title", R.string.web_title_apps_title);
        token(tokens, "title_apps_hint", R.string.web_title_apps_hint);
        token(tokens, "title_apps_search", R.string.web_title_apps_search);
        tokens.put("title_apps_list", appRows(titleList, titleApps, "titleapp_", 20));
        token(tokens, "title_apps_pick_label", R.string.web_title_apps_pick_label);
        tokens.put("title_apps_pick_count",
                esc(context.getString(R.string.web_app_pick_count, titleCount)));
        return renderTemplate("web-remote/section-content.html", tokens);
    }

    private String settingsPage(String msg, String session) {
        Map<String, String> tokens = new HashMap<>();
        token(tokens, "title", R.string.web_settings_title);
        tokens.put("warning", defaultPinWarning());
        tokens.put("flash", msg == null || msg.isEmpty() ? "" : "<div class=msg>" + esc(msg) + "</div>");
        token(tokens, "refresh", R.string.web_refresh);
        token(tokens, "builtin_admin", R.string.web_builtin_admin);
        token(tokens, "manage", R.string.web_manage);
        token(tokens, "logs", R.string.web_logs);

        token(tokens, "pin_title", R.string.web_pin_title);
        token(tokens, "pin_open", R.string.web_pin_open);
        token(tokens, "pin_modal_hint", R.string.web_pin_modal_hint);
        token(tokens, "modal_cancel", R.string.action_cancel);
        token(tokens, "reboot_pin_title", R.string.web_reboot_pin_title);
        token(tokens, "reboot_pin_hint", R.string.web_reboot_pin_hint);
        token(tokens, "reboot_pin_ok", R.string.web_reboot_pin_ok);
        token(tokens, "pin_current", R.string.web_pin_current);
        token(tokens, "pin_new", R.string.web_pin_new);
        token(tokens, "pin_confirm", R.string.web_pin_confirm);
        token(tokens, "pin_save", R.string.web_pin_save);
        tokens.put("csrf", csrfFor(session));

        token(tokens, "mode_title", R.string.section_mode);
        tokens.put("section_cards", sectionCards());
        tokens.put("mode_radios", radio("mode", "child", context.getString(R.string.mode_child),
                PrefManager.MODE_CHILD.equals(pref.getMode()))
                + radio("mode", "parent", context.getString(R.string.mode_parent),
                PrefManager.MODE_PARENT.equals(pref.getMode()))
                + radio("mode", "schedule", "日程模式", pref.isScheduleMode()));
        tokens.put("schedule_json", JSONObject.quote(pref.getScheduleJson()));

        String homePkg = defaultHomePackage();
        String customHome = pref.getCustomHomePackage();
        tokens.put("app_mode_card", appModeCard(homePkg, customHome));

        tokens.put("permissions_card", permissionsCard());
        tokens.put("diagnostics_card", diagnosticsCard());
        tokens.put("device_card", deviceCard(session));
        token(tokens, "update_title", R.string.web_update_title);
        token(tokens, "update_hint", R.string.web_update_hint);
        String lastUpgrade = UpdateManager.lastUpgradeText(context);
        tokens.put("last_upgrade_html", lastUpgrade.isEmpty() ? ""
                : "<p class=modal-hint>" + esc(lastUpgrade) + "</p>");
        token(tokens, "update_check", R.string.web_update_check);
        token(tokens, "update_install", R.string.web_update_install);
        token(tokens, "update_force", R.string.web_update_force);
        token(tokens, "update_waiting", R.string.web_update_waiting);
        token(tokens, "update_confirm_tv", R.string.web_update_confirm_tv);
        String updateVersionName = "";
        int updateVersionCode = 0;
        try {
            android.content.pm.PackageInfo pi = context.getPackageManager()
                    .getPackageInfo(context.getPackageName(), 0);
            updateVersionName = String.valueOf(pi.versionName);
            updateVersionCode = pi.versionCode;
        } catch (Exception ignore) {
        }
        tokens.put("update_current_version",
                esc(context.getString(R.string.web_update_current, updateVersionName, updateVersionCode)));
        token(tokens, "adb_open", R.string.web_adb_open);
        token(tokens, "adb_modal_title", R.string.web_adb_title);
        token(tokens, "adb_status_checking", R.string.web_adb_status_checking);
        token(tokens, "adb_confirm_label", R.string.web_adb_confirm_label);
        token(tokens, "adb_try_on", R.string.web_adb_try_on);
        token(tokens, "adb_try_off", R.string.web_adb_try_off);
        token(tokens, "reboot_confirm_label", R.string.web_reboot_confirm);
        token(tokens, "save", R.string.web_save_settings);
        tokens.put("logout_form", logoutForm(session));
        return renderTemplate("web-remote/settings.html", tokens);
    }

    private void token(Map<String, String> tokens, String name, int resId) {
        tokens.put(name, esc(context.getString(resId)));
    }

    private String coverageBlock(int grade, List<String> subjects, List<String> selected) {
        StringBuilder sb = new StringBuilder();
        if (!selected.isEmpty() && selected.size() > pref.getUnlockCount()) {
            sb.append("<p class=hint>").append(esc(context.getString(R.string.web_scope_quota,
                    subjects.size(), pref.getUnlockCount()))).append("</p>");
        }
        if (subjects.isEmpty()) return sb.toString();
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
                else if (localAny > 0) { count = localAny; fallback = true; anyEdition = true; }
                else count = 0;
            } else {
                count = localStrict > 0 ? localStrict : localAny;
                if (localStrict == 0 && localAny > 0) anyEdition = true;
                offlineLocal = true;
            }
            localTotal += count;
            if (!firstSubject) local.append(" · ");
            firstSubject = false;
            local.append(esc(subject)).append(" ").append(count).append(" ")
                    .append(context.getString(R.string.web_unit_questions));
            if (fallback) {
                local.append(anyEdition
                        ? context.getString(R.string.web_fallback_builtin_any)
                        : context.getString(R.string.web_fallback_builtin));
            } else if (anyEdition) {
                local.append(offlineLocal
                        ? context.getString(R.string.web_builtin_any)
                        : context.getString(R.string.web_any_edition_same_subject));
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
            sb.append("<p class=hint>").append(esc(context.getString(R.string.web_bank_empty))).append("</p>");
        }
        return sb.toString();
    }

    private String appRows(List<ResolveInfo> apps, Set<String> selected, String prefix, int iconSize) {
        StringBuilder sb = new StringBuilder();
        for (ResolveInfo info : apps) {
            String pkg = info.activityInfo.packageName;
            String label = appLabel(pkg);
            String searchText = (label + " " + pkg).toLowerCase(Locale.ROOT);
            sb.append("<label data-name=\"").append(esc(searchText))
                    .append("\" style=\"display:block;padding:4px 0\"><input type=checkbox name=")
                    .append(prefix).append(esc(pkg)).append(" value=1")
                    .append(selected.contains(pkg) ? " checked" : "")
                    .append("> <img src=\"/app-icon?pkg=").append(esc(pkg))
                    .append("&v=").append(appIconVersion(pkg))
                    .append("\" loading=lazy style=\"width:").append(iconSize)
                    .append("px;height:").append(iconSize)
                    .append("px;vertical-align:middle;border-radius:4px;margin-right:6px\"> ")
                    .append(esc(label)).append("</label>");
        }
        return sb.toString();
    }

    private String appModeCard(String homePkg, String customHome) {
        boolean desktop = pref.isHomeModeEnabled();
        StringBuilder sb = new StringBuilder();
        sb.append("<div class=card><b>").append(esc(context.getString(R.string.web_app_mode_title)))
                .append("</b>");
        sb.append("<div>").append(esc(context.getString(R.string.web_app_mode_current)))
                .append("：<span style=\"color:").append(desktop ? "#2a9d5c" : "#607d8b")
                .append("\">")
                .append(esc(context.getString(desktop
                        ? R.string.web_app_mode_desktop : R.string.web_app_mode_normal)))
                .append("</span></div>");
        if (!desktop) {
            sb.append("</div>");
            return sb.toString();
        }
        Set<String> desktopSelected = pref.getAppFilter();
        if (!pref.isAppFilterConfigured()) {
            desktopSelected = new HashSet<>();
            for (ResolveInfo info : webLauncherApps()) {
                if (info.activityInfo != null) desktopSelected.add(info.activityInfo.packageName);
            }
        }
        List<ResolveInfo> desktopList = sortedAppsForSettings(desktopSelected, homePkg, customHome, true);
        int desktopCount = countSelected(desktopList, desktopSelected);
        sb.append("<p class=hint>").append(esc(context.getString(R.string.web_desktop_hint))).append("</p>");
        sb.append("<input type=hidden name=desktop_apps_present value=1>");
        sb.append("<button type=button class=app-picker-btn data-kind=desktop data-defer=1 data-source=desktopApps data-title=\"")
                .append(esc(context.getString(R.string.web_app_mode_title))).append("\" data-search=\"")
                .append(esc(context.getString(R.string.web_desktop_search))).append("\">")
                .append("<span class=ap-label>").append(esc(context.getString(R.string.web_desktop_pick_label)))
                .append("</span> <span class=ap-count>")
                .append(esc(context.getString(R.string.web_app_pick_count, desktopCount))).append("</span></button>");
        sb.append("<div id=desktopApps class=app-picker-source hidden>");
        sb.append(appRows(desktopList, desktopSelected, "deskapp_", 24));
        sb.append("</div>");
        sb.append("<div class=row style=\"margin-top:8px;align-items:center\">")
          .append("<button type=button class=btn-refresh id=saveDesktopApps>保存桌面应用</button>")
          .append("<span id=desktopAppsMsg class=hint></span></div></div>");
        return sb.toString();
    }

    private String customHomeOptions(String customHome) {
        StringBuilder sb = new StringBuilder();
        sb.append("<option value=\"\">").append(esc(context.getString(R.string.web_custom_home_default)))
                .append("</option>");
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
        return sb.toString();
    }

    private boolean isDeviceOwner() {
        try {
            android.app.admin.DevicePolicyManager dpm =
                    (android.app.admin.DevicePolicyManager) context.getSystemService(Context.DEVICE_POLICY_SERVICE);
            return dpm != null && dpm.isDeviceOwnerApp(context.getPackageName());
        } catch (Exception e) {
            return false;
        }
    }

    private boolean isProfileOwner() {
        try {
            android.app.admin.DevicePolicyManager dpm =
                    (android.app.admin.DevicePolicyManager) context.getSystemService(Context.DEVICE_POLICY_SERVICE);
            return dpm != null && dpm.isProfileOwnerApp(context.getPackageName());
        } catch (Exception e) {
            return false;
        }
    }

    private String permissionsCard() {
        StringBuilder sb = new StringBuilder();
        sb.append("<div class=card><b>").append(esc(context.getString(R.string.web_permissions_card_title)))
                .append("</b>");
        sb.append(statusLine(context.getString(R.string.web_perm_accessibility), isAccessibilityEnabled(),
                context.getString(R.string.status_on), context.getString(R.string.status_off)));
        sb.append(statusLine(context.getString(R.string.web_perm_overlay), canDrawOverlays(),
                context.getString(R.string.status_on), context.getString(R.string.status_off)));
        // 全屏通知权限从 Android 14 起才有独立开关，低版本不显示
        if (android.os.Build.VERSION.SDK_INT >= 34) {
            sb.append(statusLine(context.getString(R.string.web_perm_full_screen), canUseFullScreenIntent(),
                    context.getString(R.string.status_on), context.getString(R.string.status_off)));
        }
        sb.append(statusLine(context.getString(R.string.permission_notifications), areNotificationsAllowed(),
                context.getString(R.string.status_on), context.getString(R.string.status_off)));
        sb.append("<div>").append(esc(context.getString(R.string.web_last_prompt))).append("：")
                .append(esc(promptSurfaceLabel())).append("</div>");
        sb.append(statusLine(context.getString(R.string.web_perm_notification_access), isNotificationAccessEnabled(),
                context.getString(R.string.status_on), context.getString(R.string.status_off)));
        boolean deviceOwner = isDeviceOwner();
        boolean profileOwner = isProfileOwner();
        boolean owner = deviceOwner || profileOwner;
        sb.append(statusLine(context.getString(R.string.web_perm_device_owner), deviceOwner,
                context.getString(R.string.status_on), context.getString(R.string.status_off)));
        sb.append(statusLine(context.getString(R.string.web_perm_profile_owner), profileOwner,
                context.getString(R.string.status_on), context.getString(R.string.status_off)));
        sb.append(statusLine(context.getString(R.string.web_perm_uninstall_block),
                owner && pref.isUninstallBlocked(),
                context.getString(R.string.status_on), context.getString(R.string.status_off)));
        sb.append("</div>");
        return sb.toString();
    }

    /** 最近一次提示用什么方式弹出来的（与「上次锁屏」是两个独立指标）。 */
    private String promptSurfaceLabel() {
        String surface = pref.getLastPromptSurface();
        if (surface == null || surface.isEmpty()) {
            return context.getString(R.string.web_last_prompt_none);
        }
        String error = pref.getLastPromptError();
        if (error != null && !error.isEmpty()) {
            return context.getString(R.string.web_prompt_surface_failed);
        }
        if ("inline".equals(surface)) return context.getString(R.string.web_prompt_surface_inline);
        if ("activity".equals(surface)) return context.getString(R.string.web_prompt_surface_activity);
        if ("notification".equals(surface)) return context.getString(R.string.web_prompt_surface_notification);
        return surface;
    }

    private String diagnosticsCard() {
        StringBuilder sb = new StringBuilder();
        sb.append("<div class=card><b>").append(esc(context.getString(R.string.settings_section_boot)))
                .append("</b>");
        long heartbeat = pref.getServiceHeartbeatAt();
        int serviceState = KeepAlive.serviceState(pref);
        String serviceText;
        String serviceColor;
        switch (serviceState) {
            case KeepAlive.SERVICE_RUNNING:
                serviceText = context.getString(R.string.service_status_running, formatTime(heartbeat));
                serviceColor = "#2a9d5c";
                break;
            case KeepAlive.SERVICE_STALE:
                serviceText = context.getString(R.string.service_status_stale, formatTime(heartbeat));
                serviceColor = "#e63946";
                break;
            case KeepAlive.SERVICE_STOPPED:
                serviceText = context.getString(R.string.service_status_stopped);
                serviceColor = "#e63946";
                break;
            default:
                serviceText = context.getString(R.string.service_status_idle);
                serviceColor = "#607d8b";
                break;
        }
        sb.append("<div>").append(esc(context.getString(R.string.service_label)))
                .append("：<span style=\"color:").append(serviceColor).append("\">")
                .append(esc(serviceText)).append("</span></div>");
        String batteryText;
        boolean batteryIgnored;
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) {
            batteryIgnored = true;
            batteryText = context.getString(R.string.web_battery_unsupported);
        } else {
            try {
                PowerManager pm = (PowerManager) context.getSystemService(Context.POWER_SERVICE);
                batteryIgnored = pm != null && pm.isIgnoringBatteryOptimizations(context.getPackageName());
                batteryText = batteryIgnored
                        ? context.getString(R.string.web_battery_ignored)
                        : context.getString(R.string.web_battery_not_ignored);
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
        String lockError = pref.getLastLockError();
        if (!lockError.isEmpty()) {
            sb.append("<div style=\"color:#e63946\">")
                    .append(esc(context.getString(R.string.web_last_lock_error, lockErrorLabel(lockError))))
                    .append("</div>");
        }
        sb.append("</div>");
        return sb.toString();
    }

    /** 当前 ADB 调试开关；-1 表示读不到。 */
    private int adbEnabledValue() {
        try {
            return Settings.Global.getInt(context.getContentResolver(),
                    Settings.Global.ADB_ENABLED, -1);
        } catch (Exception e) {
            return -1;
        }
    }

    /** 5555 是否真的在监听（本机回环探测）。 */
    /**
     * 5555 是否在监听：true=监听，false=未监听，null=系统限制无法判断。
     * Android 10+ 应用通常读不到 /proc/net/tcp，且 adbd 可能只绑 wlan0，
     * 因此依次尝试内核表 → 回环 → 本机各网卡地址，全部失败时返回 null。
     */
    private Boolean isAdbPortListening() {
        boolean procReadable = false;
        for (String table : new String[]{"/proc/net/tcp", "/proc/net/tcp6"}) {
            try {
                java.io.BufferedReader reader = new java.io.BufferedReader(
                        new java.io.FileReader(table));
                procReadable = true;
                String line;
                while ((line = reader.readLine()) != null) {
                    String[] parts = line.trim().split("\\s+");
                    if (parts.length > 3 && parts[1].endsWith(":15B3") && "0A".equals(parts[3])) {
                        reader.close();
                        return true;
                    }
                }
                reader.close();
            } catch (Exception ignore) {
            }
        }
        if (procReadable) return false;
        if (canConnect("127.0.0.1")) return true;
        try {
            java.util.Enumeration<java.net.NetworkInterface> nis =
                    java.net.NetworkInterface.getNetworkInterfaces();
            while (nis != null && nis.hasMoreElements()) {
                java.net.NetworkInterface ni = nis.nextElement();
                if (!ni.isUp() || ni.isLoopback()) continue;
                java.util.Enumeration<java.net.InetAddress> addrs = ni.getInetAddresses();
                while (addrs.hasMoreElements()) {
                    java.net.InetAddress addr = addrs.nextElement();
                    if (addr instanceof java.net.Inet4Address && canConnect(addr.getHostAddress())) {
                        return true;
                    }
                }
            }
        } catch (Exception ignore) {
        }
        return null;
    }

    private boolean canConnect(String host) {
        Socket socket = new Socket();
        try {
            socket.connect(new InetSocketAddress(host, 5555), 250);
            return true;
        } catch (Exception e) {
            return false;
        } finally {
            try {
                socket.close();
            } catch (Exception ignore) {
            }
        }
    }

    /**
     * 通过设备所有者写 Settings.Global.ADB_ENABLED。
     *
     * @return null 表示没有设备所有者权限；false 表示写入抛异常
     */
    private Boolean setAdbEnabled(boolean on) {
        if (!isDeviceOwner()) return null;
        try {
            android.app.admin.DevicePolicyManager dpm =
                    (android.app.admin.DevicePolicyManager) context.getSystemService(Context.DEVICE_POLICY_SERVICE);
            if (dpm == null) return Boolean.FALSE;
            dpm.setGlobalSetting(new ComponentName(context, KidsDeviceAdminReceiver.class),
                    Settings.Global.ADB_ENABLED, on ? "1" : "0");
            return Boolean.TRUE;
        } catch (Exception e) {
            Log.w(TAG, "set adb_enabled failed", e);
            return Boolean.FALSE;
        }
    }

    private String deviceCard(String session) {
        boolean owner = isDeviceOwner();
        boolean rebootSupported = canRestartDevice();
        StringBuilder sb = new StringBuilder();
        sb.append("<div class=card><b>").append(esc(context.getString(R.string.web_reboot_title)))
                .append("</b>");
        sb.append("<div>").append(esc(context.getString(R.string.web_reboot_android)))
                .append("：").append(esc(Build.VERSION.RELEASE)).append("</div>");
        appendMaintenanceRow(sb, R.string.web_reboot_supported, rebootSupported,
                Build.VERSION.SDK_INT < Build.VERSION_CODES.N
                        ? context.getString(R.string.web_reboot_unsupported_version)
                        : context.getString(R.string.web_reboot_requires_owner));
        sb.append(lastRebootHtml());
        appendMaintenanceRow(sb, R.string.web_adb_open, owner,
                context.getString(R.string.web_adb_requires_owner));
        appendMaintenanceRow(sb, R.string.web_update_open, owner,
                context.getString(R.string.web_reboot_requires_owner));
        if (rebootSupported) {
            sb.append("<button type=button onclick=\"openRebootModal()\">")
                    .append(esc(context.getString(R.string.web_reboot_button)))
                    .append("</button>");
            sb.append("<p class=hint>").append(esc(context.getString(R.string.web_reboot_hint)))
                    .append("</p>");
        }
        if (owner) {
            sb.append("<hr style=\"border:0;border-top:1px solid #2a3f55;margin:14px 0\">");
            sb.append("<button type=button onclick=\"openAdbModal()\">")
                    .append(esc(context.getString(R.string.web_adb_open))).append("</button>");
            sb.append("<hr style=\"border:0;border-top:1px solid #2a3f55;margin:14px 0\">");
            sb.append("<button type=button onclick=\"openUpdateModal()\">")
                    .append(esc(context.getString(R.string.web_update_open))).append("</button>");
        }
        sb.append("</div>");
        return sb.toString();
    }

    /** 设备维护卡片的一行「能力：支持/不支持」。 */
    private void appendMaintenanceRow(StringBuilder sb, int labelRes, boolean supported, String reason) {
        sb.append("<div>").append(esc(context.getString(labelRes))).append("：");
        if (supported) {
            sb.append("<span style=\"color:#2a9d5c\">")
                    .append(esc(context.getString(R.string.web_reboot_yes))).append("</span>");
        } else {
            sb.append("<span style=\"color:#e63946\">")
                    .append(esc(context.getString(R.string.web_reboot_no))).append("</span>（")
                    .append(esc(reason)).append("）");
        }
        sb.append("</div>");
    }

    /** 本机升级：上传 APK 并解析版本/签名，供浮窗展示。 */
    private void handleUpdateInspect(OutputStream out, byte[] body) throws IOException {
        if (!isDeviceOwner()) {
            writeJson(out, 403, jsonError(context.getString(R.string.web_update_requires_owner)));
            return;
        }
        if (body.length == 0) {
            writeJson(out, 400, jsonError("BAD_APK"));
            return;
        }
        File dir = new File(context.getFilesDir(), "update");
        if (!dir.isDirectory() && !dir.mkdirs()) {
            writeJson(out, 500, jsonError("SAVE_FAILED"));
            return;
        }
        File apk = new File(dir, "local.apk");
        try (FileOutputStream fos = new FileOutputStream(apk)) {
            fos.write(body);
        }
        try {
            JSONObject info = UpdateManager.inspectLocal(context, apk);
            info.put("ok", true);
            info.put("silent", Build.VERSION.SDK_INT >= 22);
            writeJson(out, 200, info.toString());
        } catch (Exception e) {
            writeJson(out, 400, jsonError(String.valueOf(e.getMessage())));
        }
    }

    /** 本机升级：确认后安装。 */
    private void handleUpdateInstall(OutputStream out, byte[] body) throws IOException {
        if (!isDeviceOwner()) {
            writeJson(out, 403, jsonError(context.getString(R.string.web_update_requires_owner)));
            return;
        }
        boolean force = false;
        try {
            JSONObject json = new JSONObject(new String(body, StandardCharsets.UTF_8));
            force = json.optBoolean("force", false);
        } catch (Exception ignore) {
        }
        File apk = new File(new File(context.getFilesDir(), "update"), "local.apk");
        if (!apk.isFile()) {
            writeJson(out, 400, jsonError("BAD_APK"));
            return;
        }
        try {
            writeJson(out, 200, UpdateManager.installLocal(context, apk, force).toString());
        } catch (Exception e) {
            writeJson(out, 400, jsonError(String.valueOf(e.getMessage())));
        }
    }

    private String lastRebootHtml() {
        long at = pref.getLastRebootRequestAt();
        if (at <= 0) {
            return "<div>" + esc(context.getString(R.string.web_reboot_last_none)) + "</div>";
        }
        String result = pref.getLastRebootResult();
        String resultLabel;
        if ("requested".equals(result)) {
            resultLabel = context.getString(R.string.web_reboot_result_requested);
        } else if ("failed".equals(result)) {
            resultLabel = context.getString(R.string.web_reboot_result_failed);
        } else {
            resultLabel = result;
        }
        StringBuilder text = new StringBuilder(formatTime(at));
        String source = pref.getLastRebootSource();
        if (!source.isEmpty()) text.append(" · ").append(source);
        if (!resultLabel.isEmpty()) text.append(" · ").append(resultLabel);
        StringBuilder html = new StringBuilder("<div>")
                .append(esc(context.getString(R.string.web_reboot_last, text.toString())))
                .append("</div>");
        String error = pref.getLastRebootError();
        if (!error.isEmpty()) {
            html.append("<div class=hint>")
                    .append(esc(context.getString(R.string.web_reboot_error, error)))
                    .append("</div>");
        }
        return html.toString();
    }

    private String deviceOpsCard() {
        return "<div class=card id=deviceOps><b>"
                + esc(context.getString(R.string.web_device_ops_title)) + "</b>"
                + lastRebootHtml() + "</div>";
    }

    private boolean canRestartDevice() {
        return Build.VERSION.SDK_INT >= Build.VERSION_CODES.N && isDeviceOwner();
    }

    private String rebootPage() {
        return "<!doctype html><html lang=zh-CN><head><meta charset=utf-8>"
                + "<meta name=viewport content=\"width=device-width,initial-scale=1\">"
                + "<title>" + esc(context.getString(R.string.web_reboot_title)) + "</title>"
                + "<link rel=stylesheet href=\"/web.css?v=9\"></head><body>"
                + "<h1>" + esc(context.getString(R.string.web_reboot_title)) + "</h1>"
                + "<div class=card>" + esc(context.getString(R.string.web_reboot_started))
                + "<p class=hint id=rebootStatus>"
                + esc(context.getString(R.string.web_reboot_wait_refresh)) + "</p>"
                + "<button type=button onclick=\"checkWebHealth()\">"
                + esc(context.getString(R.string.web_reboot_refresh_btn)) + "</button>"
                + "</div>"
                + "<script>function checkWebHealth(){"
                + "var s=document.getElementById('rebootStatus');"
                + "s.textContent=" + JSONObject.quote(context.getString(R.string.web_reboot_checking)) + ";"
                + "fetch('/api/web-health',{cache:'no-store'}).then(function(r){"
                + "if(!r.ok) throw new Error('not ready');return r.json();})"
                + ".then(function(){location.href='/settings';})"
                + ".catch(function(){s.textContent="
                + JSONObject.quote(context.getString(R.string.web_reboot_not_ready)) + ";});"
                + "}</script></body></html>";
    }

    private String logoutForm(String session) {
        return "<form method=post action=/logout style=\"margin:12px 0\">"
                + "<input type=hidden name=csrf value=\"" + esc(csrfFor(session)) + "\">"
                + "<button type=submit class=btn-refresh>"
                + esc(context.getString(R.string.web_logout)) + "</button></form>";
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

    /** 判断包名是否在可用桌面列表里（复审 N-51）。 */
    private boolean isLauncherPackage(String pkg) {
        if (pkg == null || pkg.isEmpty()) return false;
        for (ResolveInfo info : webLauncherApps()) {
            if (info.activityInfo != null && pkg.equals(info.activityInfo.packageName)) return true;
        }
        return false;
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

    /**
     * 取应用图标（P-14 / DECISIONS D-11）：
     * 不再整段持有实例锁——缓存命中零锁返回，未命中只锁当前包名。
     */
    private byte[] appIcon(String pkg) {
        if (pkg == null || pkg.isEmpty()) return null;
        long version;
        int size;
        try {
            PackageInfo info = context.getPackageManager().getPackageInfo(pkg, 0);
            version = info.lastUpdateTime;
            size = Math.max(32, (int) (40 * context.getResources().getDisplayMetrics().density));
        } catch (Exception e) {
            return null;
        }
        String key = pkg + "_" + version + "_" + size;
        byte[] cached = appIconMemory.get(key);
        if (cached != null) return cached;

        Object lock = appIconLocks.get(key);
        if (lock == null) {
            Object fresh = new Object();
            Object existing = appIconLocks.putIfAbsent(key, fresh);
            lock = existing != null ? existing : fresh;
        }
        synchronized (lock) {
            // 抢到锁之后再查一次，避免并发重复生成
            byte[] again = appIconMemory.get(key);
            if (again != null) return again;
            byte[] generated = buildAppIcon(pkg, version, size, key);
            return generated;
        }
    }

    /** 真正生成图标并落盘；调用方已持有该包的锁。 */
    private byte[] buildAppIcon(String pkg, long version, int size, String key) {
        try {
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
            File tmp = new File(dir, file.getName() + ".tmp");
            try (FileOutputStream fos = new FileOutputStream(tmp)) {
                fos.write(png);
                fos.getFD().sync();
            } catch (Exception e) {
                Log.w(TAG, "write icon failed", e);
                //noinspection ResultOfMethodCallIgnored
                tmp.delete();
                tmp = null;
            }
            if (tmp != null && tmp.exists()) {
                if (!tmp.renameTo(file)) {
                    //noinspection ResultOfMethodCallIgnored
                    file.delete();
                    if (!tmp.renameTo(file)) {
                        //noinspection ResultOfMethodCallIgnored
                        tmp.delete();
                    }
                }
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

    /** 运行记录：启动时与最后活动时的今日已用时长，用来核对关机前后是否连贯。 */
    private String runSnapshotText(PrefManager pref) {
        long startAt = pref.getServiceStartAt();
        long aliveAt = pref.getServiceLastAliveAt();
        if (startAt <= 0 && aliveAt <= 0) {
            return context.getString(R.string.web_today_run_none);
        }
        String startText = startAt <= 0 ? "-" : formatClock(startAt);
        String aliveText = aliveAt <= 0 ? "-" : formatClock(aliveAt);
        long startUsed = pref.getServiceStartUsedSeconds();
        long aliveUsed = pref.getServiceLastAliveUsedSeconds();
        return context.getString(R.string.web_today_run, startText, formatUsedForRun(startUsed),
                aliveText, formatUsedForRun(aliveUsed));
    }

    private String formatUsedForRun(long usedSeconds) {
        if (usedSeconds <= 0) return formatDuration(0);
        long limit = pref.getDailyLimitMinutes() * 60L;
        long remaining = Math.max(0L, limit - usedSeconds);
        return formatDuration(usedSeconds) + " / 剩 " + formatDuration(remaining);
    }

    private String formatClock(long millis) {
        return new java.text.SimpleDateFormat("MM-dd HH:mm", java.util.Locale.getDefault())
                .format(new java.util.Date(millis));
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
        String error = pref.getLastLockError();
        if ("overlay_denied".equals(error)) return context.getString(R.string.web_lock_surface_denied);
        if ("accessibility_unavailable".equals(error)
                || "activity_unavailable".equals(error)) {
            return context.getString(R.string.web_lock_surface_activity_unavailable);
        }
        if (!pref.isLastLockShown()) return context.getString(R.string.web_lock_not_shown);
        String surface = pref.getLastLockSurface();
        if ("overlay".equals(surface)) return context.getString(R.string.web_lock_surface_overlay);
        if ("activity".equals(surface)) return context.getString(R.string.web_lock_surface_activity);
        return context.getString(R.string.web_lock_surface_shown);
    }

    private String lockErrorLabel(String error) {
        if ("overlay_denied".equals(error)) return context.getString(R.string.web_lock_error_overlay_denied);
        if ("accessibility_unavailable".equals(error)) return context.getString(R.string.web_lock_error_accessibility_unavailable);
        if ("activity_unavailable".equals(error)) return context.getString(R.string.web_lock_error_activity_unavailable);
        if ("overlay_exception".equals(error)) return context.getString(R.string.web_lock_error_overlay_exception);
        return error;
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

    /** ADB 开关异步操作：PIN + 勾选确认 + CSRF，返回 JSON 供浮窗就地更新。 */
    private void handleAdbAction(OutputStream out, byte[] body, String clientIp) throws IOException {
        JSONObject json;
        try {
            json = new JSONObject(new String(body, StandardCharsets.UTF_8));
        } catch (Exception e) {
            writeJson(out, 400, "{\"ok\":false,\"error\":\"BAD_JSON\"}");
            return;
        }
        String ip = clientIp == null || clientIp.isEmpty() ? "unknown" : clientIp;
        if (!json.optBoolean("confirm", false)) {
            writeJson(out, 400, jsonError(context.getString(R.string.web_adb_error_confirm)));
            return;
        }
        if (rebootPinLocked(ip)) {
            writeJson(out, 400, jsonError(context.getString(R.string.web_adb_pin_locked)));
            return;
        }
        if (!json.optString("pin", "").trim().equals(pref.getParentPin())) {
            recordRebootPinFailure(ip);
            writeJson(out, 400, jsonError(context.getString(R.string.web_adb_pin_wrong)));
            return;
        }
        resetRebootPinFailures(ip);
        if (!isDeviceOwner()) {
            writeJson(out, 400, jsonError(context.getString(R.string.web_flash_adb_not_owner)));
            return;
        }
        boolean wantOn = "on".equals(json.optString("action", ""));
        Boolean listeningBefore = isAdbPortListening();
        Boolean result = setAdbEnabled(wantOn);
        if (result == null) {
            writeJson(out, 400, jsonError(context.getString(R.string.web_flash_adb_not_owner)));
            return;
        }
        if (!result) {
            writeJson(out, 400, jsonError(context.getString(R.string.web_flash_adb_failed)));
            return;
        }
        int enabled = adbEnabledValue();
        Boolean listening = isAdbPortListening();
        boolean restored = false;
        String warning = null;
        // 固件不受控：开关已写成关但端口仍在监听，自动恢复为开，避免重启后 ADB 被锁死
        if (!wantOn && Boolean.TRUE.equals(listeningBefore)
                && Boolean.TRUE.equals(listening) && enabled == 0) {
            Boolean back = setAdbEnabled(true);
            if (back == null || !back) {
                writeJson(out, 400, jsonError(context.getString(R.string.web_adb_restore_failed)));
                return;
            }
            restored = true;
            enabled = adbEnabledValue();
            warning = context.getString(R.string.web_adb_restore_unsupported);
        }
        StringBuilder adbJson = new StringBuilder();
        adbJson.append("{\"ok\":true,\"enabled\":").append(enabled)
                .append(",\"listening\":").append(listening);
        if (restored) {
            adbJson.append(",\"restored\":true,\"warning\":").append(JSONObject.quote(warning));
        }
        adbJson.append("}");
        writeJson(out, 200, adbJson.toString());
    }

    private String jsonError(String text) {
        return "{\"ok\":false,\"error\":" + JSONObject.quote(text) + "}";
    }

    /** 应用选择浮窗「完成」时只保存目标列表，避免整表提交覆盖其它设置。 */
    /** Web 白名单「加入当前前台应用」：读取无障碍服务记录的前台包名。 */
    private void handleForegroundApp(OutputStream out) throws IOException {
        String pkg = pref.getForegroundPackage();
        if (pkg == null) pkg = "";
        boolean whitelisted = !pkg.isEmpty() && pref.getIntervalLockWhitelist().contains(pkg);
        boolean enumerable = isLauncherPackage(pkg);
        String label = pkg.isEmpty() ? "" : appLabel(pkg);
        writeJson(out, 200, "{\"ok\":true,\"pkg\":" + JSONObject.quote(pkg)
                + ",\"label\":" + JSONObject.quote(label)
                + ",\"whitelisted\":" + whitelisted
                + ",\"enumerable\":" + enumerable
                + ",\"a11y\":" + (isAccessibilityEnabled() ? 1 : 0) + "}");
    }

    /** 只增删间隔锁屏白名单，避免整页保存覆盖其它设置。 */
    private void handleIntervalWhitelist(OutputStream out, byte[] body) throws IOException {
        String action;
        String pkg;
        try {
            JSONObject json = new JSONObject(new String(body, StandardCharsets.UTF_8));
            action = json.optString("action", "");
            pkg = json.optString("pkg", "").trim();
        } catch (Exception e) {
            writeJson(out, 400, "{\"ok\":false,\"error\":\"BAD_JSON\"}");
            return;
        }
        if (pkg.isEmpty() || pkg.length() > 200 || !pkg.matches("[A-Za-z0-9_.]+")) {
            writeJson(out, 400, jsonError(context.getString(R.string.web_interval_whitelist_bad_pkg)));
            return;
        }
        if (pkg.equals(context.getPackageName())) {
            writeJson(out, 400, jsonError(context.getString(R.string.web_interval_whitelist_self)));
            return;
        }
        Set<String> set = new HashSet<>(pref.getIntervalLockWhitelist());
        if ("add".equals(action)) {
            if (!isInstalledPackage(pkg)) {
                writeJson(out, 400, jsonError(context.getString(R.string.web_interval_whitelist_missing)));
                return;
            }
            set.add(pkg);
        } else if ("remove".equals(action)) {
            set.remove(pkg);
        } else {
            writeJson(out, 400, "{\"ok\":false,\"error\":\"BAD_ACTION\"}");
            return;
        }
        pref.setIntervalLockWhitelist(set);
        StringBuilder list = new StringBuilder();
        list.append("{\"ok\":true,\"count\":").append(set.size()).append(",\"list\":[");
        boolean first = true;
        for (String p : set) {
            if (!first) list.append(',');
            list.append(JSONObject.quote(p));
            first = false;
        }
        list.append("]}");
        writeJson(out, 200, list.toString());
    }

    private boolean isInstalledPackage(String pkg) {
        try {
            context.getPackageManager().getPackageInfo(pkg, 0);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    private void handleAppListSave(OutputStream out, byte[] body) throws IOException {
        String kind;
        java.util.Set<String> packages = new java.util.HashSet<>();
        try {
            JSONObject json = new JSONObject(new String(body, StandardCharsets.UTF_8));
            kind = json.optString("kind", "");
            JSONArray arr = json.optJSONArray("packages");
            if (arr != null) {
                for (int i = 0; i < arr.length() && packages.size() < 300; i++) {
                    String pkg = arr.optString(i, "");
                    if (pkg.length() > 0 && pkg.length() <= 200
                            && pkg.matches("[A-Za-z0-9_.]+")) {
                        packages.add(pkg);
                    }
                }
            }
        } catch (Exception e) {
            writeJson(out, 400, "{\"ok\":false,\"error\":\"BAD_JSON\"}");
            return;
        }
        if ("blocked".equals(kind)) {
            pref.setBlockedApps(packages);
        } else if ("title".equals(kind)) {
            pref.setTitleBlockApps(packages);
        } else if ("desktop".equals(kind)) {
            pref.setAppFilter(packages);
        } else if ("interval".equals(kind)) {
            pref.setIntervalLockWhitelist(packages);
        } else {
            writeJson(out, 400, "{\"ok\":false,\"error\":\"BAD_KIND\"}");
            return;
        }
        writeJson(out, 200, "{\"ok\":true,\"count\":" + packages.size() + "}");
    }

    private void handleBuiltinPage(OutputStream out, String session) throws IOException {
        try {
            JSONObject root = BuiltinBank.loadRoot(context);
            writeHtml(out, 200, "OK", BuiltinAdminPage.html(readAssetText("admin-page.html"),
                    "", context.getString(R.string.web_builtin_editor_title),
                    session == null ? "" : csrfFor(session)));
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

    private void handleBuiltinApi(OutputStream out, String path, String method,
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
                wrapper.put("path", BuiltinBank.file(context).getName());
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
                outJson.put("path", BuiltinBank.file(context).getName());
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
                if (subject.isEmpty()) throw new ApiException(400, "SUBJECT_REQUIRED", "subject", AdminMessages.get("errors", "SUBJECT_REQUIRED"));
                if (stem.isEmpty()) throw new ApiException(400, "STEM_REQUIRED", "stem", AdminMessages.get("errors", "STEM_REQUIRED"));
                if (grade < 1 || grade > 9) throw new ApiException(400, "GRADE_INVALID", "grade", AdminMessages.get("errors", "GRADE_INVALID"));
                // 字段长度上限（与 NAS 服务端一致，DECISIONS D-10）
                checkLength("subject", "学科", subject, MAX_LEN_SUBJECT);
                checkLength("stem", "题目", stem, MAX_LEN_STEM);
                checkLength("edition", "版本", q.optString("edition"), MAX_LEN_EDITION);
                checkLength("unit", "单元", q.optString("unit"), MAX_LEN_UNIT);
                checkLength("knowledge", "知识点", q.optString("knowledge"), MAX_LEN_KNOWLEDGE);
                checkLength("explanation", "解析", q.optString("explanation"), MAX_LEN_EXPLANATION);
                checkLength("id", "ID", q.optString("id"), MAX_LEN_ID);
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
                    throw new ApiException(400, "ID_INVALID", "id", AdminMessages.get("errors", "ID_INVALID"));
                }
                for (int i = 0; i < questions.length(); i++) {
                    if (i != existing && id.equals(questions.getJSONObject(i).optString("id"))) {
                        throw new ApiException(409, "ID_EXISTS", "id");
                    }
                }

                String type = normalizeQuestionType(q.optString("type", ""));
                if (type.isEmpty()) {
                    throw new ApiException(400, "TYPE_UNSUPPORTED", "type",
                            AdminMessages.get("errors", "TYPE_UNSUPPORTED",
                                    "type", q.optString("type", "")));
                }
                q.put("type", type);
                String answer = q.optString("answer", "").trim();
                JSONArray options = q.optJSONArray("options");
                if ("bool".equals(type)) {
                    if (!"正确".equals(answer) && !"错误".equals(answer)) {
                        throw new ApiException(400, "BOOL_ANSWER_INVALID", "answer", AdminMessages.get("errors", "BOOL_ANSWER_INVALID"));
                    }
                } else if ("choice".equals(type)) {
                    int count = 0;
                    boolean answerFound = false;
                    if (options != null) {
                        for (int i = 0; i < options.length(); i++) {
                            String opt = options.optString(i).trim();
                            if (opt.isEmpty()) continue;
                            count++;
                            if (opt.length() > MAX_LEN_OPTION) {
                                throw new ApiException(400, "FIELD_TOO_LONG", "options",
                                        AdminMessages.get("errors", "FIELD_TOO_LONG", "field", "选项",
                                                "limit", String.valueOf(MAX_LEN_OPTION)));
                            }
                            if (opt.equals(answer)) answerFound = true;
                        }
                    }
                    if (count < 2) throw new ApiException(400, "CHOICE_OPTIONS_MIN", "options", AdminMessages.get("errors", "CHOICE_OPTIONS_MIN"));
                    if (count > MAX_OPTIONS) throw new ApiException(400, "FIELD_TOO_LONG", "options",
                            AdminMessages.get("errors", "FIELD_TOO_LONG", "field", "选项", "limit", String.valueOf(MAX_OPTIONS)));
                    if (answer.isEmpty()) throw new ApiException(400, "ANSWER_REQUIRED", "answer", AdminMessages.get("errors", "ANSWER_REQUIRED"));
                    if (!answerFound) throw new ApiException(400, "ANSWER_NOT_IN_OPTIONS", "answer", AdminMessages.get("errors", "ANSWER_NOT_IN_OPTIONS", "answer", answer));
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
                    Log.w(TAG, "builtin bank save failed", e);
            throw new ApiException(500, "SAVE_FAILED", "", AdminMessages.get("errors", "SAVE_FAILED", "detail", ""));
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
                    if (count > 0) throw new ApiException(400, "SUBJECT_IN_USE", "name",
                            AdminMessages.get("errors", "SUBJECT_IN_USE", "name", name, "count", String.valueOf(count)));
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
                        if (name.equals(s.optString("name"))) throw new ApiException(400, "SUBJECT_EXISTS", "name",
                                AdminMessages.get("errors", "SUBJECT_EXISTS", "name", name));
                        if (prefix.equals(s.optString("prefix"))) throw new ApiException(400, "SUBJECT_PREFIX_IN_USE", "prefix",
                                AdminMessages.get("errors", "SUBJECT_PREFIX_IN_USE", "prefix", prefix));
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
                    if (idx < 0) throw new ApiException(400, "SUBJECT_NOT_FOUND", "name",
                            AdminMessages.get("errors", "SUBJECT_NOT_FOUND", "name", oldName));
                    prefixChanged = !prefix.equals(oldPrefix);
                    for (int i = 0; i < subs.length(); i++) {
                        if (i == idx) continue;
                        JSONObject s = subs.getJSONObject(i);
                        if (!name.equals(oldName) && name.equals(s.optString("name")))
                            throw new ApiException(400, "SUBJECT_EXISTS", "name",
                                    AdminMessages.get("errors", "SUBJECT_EXISTS", "name", name));
                        if (!prefix.equals(oldPrefix) && prefix.equals(s.optString("prefix")))
                            throw new ApiException(400, "SUBJECT_PREFIX_IN_USE", "prefix",
                                    AdminMessages.get("errors", "SUBJECT_PREFIX_IN_USE", "prefix", prefix));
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
                            if (ids.contains(nid)) throw new ApiException(409, "ID_CONFLICT", "id",
                                    AdminMessages.get("errors", "ID_CONFLICT", "ids", nid));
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
                int added = 0, updated = 0, skippedDup = 0, skippedBlankRows = 0, skippedType = 0;
        int skippedOptionsHigh = 0, skippedOptionsLow = 0;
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
                    String qType = normalizeQuestionType(q.optString("type", ""));
                    if (qType.isEmpty()) { skippedType++; continue; }
                    q.put("type", qType);
                    if ("bool".equals(qType) && (q.optJSONArray("options") == null
                            || q.optJSONArray("options").length() == 0)) {
                        JSONArray boolOptions = new JSONArray();
                        boolOptions.put("正确");
                        boolOptions.put("错误");
                        q.put("options", boolOptions);
                    }
                    if (!"bool".equals(qType)) {
                        JSONArray importOptions = q.optJSONArray("options");
                        int validOptions = 0;
                        if (importOptions != null) {
                            for (int oi = 0; oi < importOptions.length(); oi++) {
                                String opt = importOptions.optString(oi, "").trim();
                                if (!opt.isEmpty()) validOptions++;
                            }
                        }
                        if (validOptions < 2) {
                            skippedOptionsLow++;
                            continue;
                        }
                        if (validOptions > MAX_OPTIONS) {
                            skippedOptionsHigh++;
                            continue;
                        }
                    }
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
                        + ",\"skipped_blank_rows\":" + skippedBlankRows + ",\"skipped_type\":" + skippedType
                        + ",\"skipped_options_high\":" + skippedOptionsHigh
                        + ",\"skipped_options_low\":" + skippedOptionsLow + "}");
                return;
            }
            writeJson(out, 404, "{\"ok\":false,\"error\":" + JSONObject.quote(AdminMessages.get("errors", "NOT_FOUND")) + "}");
        } catch (ApiException e) {
            writeJson(out, e.status, "{\"ok\":false,\"code\":" + JSONObject.quote(e.code)
                    + ",\"field\":" + JSONObject.quote(e.field == null ? "" : e.field)
                    + ",\"error\":" + JSONObject.quote(e.getMessage() == null ? AdminMessages.get("errors", "API_ERROR", "detail", "") : e.getMessage()) + "}");
        } catch (Exception e) {
            // 未预期的异常一律 500 + 通用文案，内部细节只进日志（复审 N-24）
            Log.w(TAG, "unhandled error on " + path, e);
            writeJson(out, 500, "{\"ok\":false,\"code\":\"INTERNAL_ERROR\",\"field\":\"\""
                    + ",\"error\":" + JSONObject.quote(
                    AdminMessages.get("errors", "GENERIC_ERROR")) + "}");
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

    /** 按路由返回请求体上限，与 NAS 服务端保持同一套数值（DECISIONS D-10）。 */
    private static int bodyLimitFor(String path) {
        if (path.startsWith("/api/import")) return MAX_BODY_IMPORT;
        if (path.startsWith("/api/update/")) return MAX_BODY_UPDATE;
        if (path.startsWith("/api/questions")) return MAX_BODY_QUESTION;
        if (path.startsWith("/api/subjects")) return MAX_BODY_SUBJECT;
        return MAX_BODY_DEFAULT;
    }

    /** 人类可读的大小，用于 413 提示。 */
    private static String humanBytes(int bytes) {
        if (bytes >= 1024 * 1024) return (bytes / (1024 * 1024)) + "MB";
        if (bytes >= 1024) return (bytes / 1024) + "KB";
        return bytes + "B";
    }

    /** 组装错误 JSON，供请求解析阶段的早期返回使用。 */
    private static String errorJson(String code, String field, String message) {
        return "{\"ok\":false,\"code\":" + JSONObject.quote(code)
                + ",\"field\":" + JSONObject.quote(field == null ? "" : field)
                + ",\"error\":" + JSONObject.quote(message == null ? "" : message) + "}";
    }

    /** 有上限地读掉请求体，避免提前关连接导致响应被 RST 掉。 */
    private static void drainQuietly(InputStream in, long maxBytes) {
        try {
            byte[] buf = new byte[8192];
            long remaining = Math.max(0L, maxBytes);
            while (remaining > 0) {
                int n = in.read(buf, 0, (int) Math.min(buf.length, remaining));
                if (n < 0) break;
                remaining -= n;
            }
        } catch (Exception ignore) {
        }
    }

    /** 字段长度校验；超限抛 ApiException(FIELD_TOO_LONG)。 */
    private static void checkLength(String field, String label, String value, int limit)
            throws ApiException {
        if (value != null && value.length() > limit) {
            throw new ApiException(400, "FIELD_TOO_LONG", field,
                    AdminMessages.get("errors", "FIELD_TOO_LONG",
                            "field", label, "limit", String.valueOf(limit)));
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

    /** 所有响应统一加的防御头（复审 N-58）。 */
    private static final String SECURITY_HEADERS =
            "X-Frame-Options: DENY\r\n"
                    + "X-Content-Type-Options: nosniff\r\n"
                    + "Referrer-Policy: no-referrer\r\n"
                    + "Content-Security-Policy: default-src 'self'; "
                    + "img-src 'self' data:; style-src 'self' 'unsafe-inline'; "
                    + "script-src 'self' 'unsafe-inline'\r\n";

    private void writeBytes(OutputStream out, int code, String reason, String contentType,
                            String extraHeaders, byte[] body) throws IOException {
        String head = "HTTP/1.1 " + code + " " + reason + "\r\n"
                + "Content-Type: " + contentType + "\r\n"
                + "Content-Length: " + body.length + "\r\n"
                + "Connection: close\r\n"
                + "Cache-Control: no-store\r\n"
                + SECURITY_HEADERS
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
                + SECURITY_HEADERS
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
