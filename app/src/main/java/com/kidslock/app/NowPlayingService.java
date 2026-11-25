package com.kidslock.app;

import android.content.ComponentName;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.MediaSessionManager;
import android.media.session.PlaybackState;
import android.os.Handler;
import android.os.HandlerThread;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;
import android.util.Log;

import java.util.List;
import java.util.Locale;

/**
 * 读取系统 MediaSession 的当前播放信息，供设置页和 Web 后台显示。
 * 只有用户授予通知使用权后系统才会绑定本服务；没有标题的播放器会退化为只显示包名。
 */
public class NowPlayingService extends NotificationListenerService {
    private static final String TAG = "NowPlayingService";

    private MediaSessionManager sessionManager;
    private MediaController current;
    private PrefManager pref;
    private HandlerThread workerThread;
    private Handler workerHandler;

    private final MediaController.Callback callback = new MediaController.Callback() {
        @Override
        public void onMetadataChanged(MediaMetadata metadata) {
            publish(current);
        }

        @Override
        public void onPlaybackStateChanged(PlaybackState state) {
            publish(current);
        }

        @Override
        public void onSessionDestroyed() {
            detach();
            if (pref != null) pref.clearNowPlaying();
        }
    };

    @Override
    public void onCreate() {
        super.onCreate();
        pref = new PrefManager(this);
        sessionManager = (MediaSessionManager) getSystemService(MEDIA_SESSION_SERVICE);
        // Android 5 部分电视上 getActiveSessions() 会阻塞；不要占用主线程，否则会 ANR。
        workerThread = new HandlerThread("KidsLockNowPlaying");
        workerThread.start();
        workerHandler = new Handler(workerThread.getLooper());
    }

    @Override
    public void onListenerConnected() {
        super.onListenerConnected();
        postRefresh();
    }

    @Override
    public void onListenerDisconnected() {
        if (workerHandler != null) workerHandler.post(() -> {
            detach();
            if (pref != null) pref.clearNowPlaying();
        });
        super.onListenerDisconnected();
    }

    @Override
    public void onNotificationPosted(StatusBarNotification sbn) {
        postRefresh();
    }

    @Override
    public void onNotificationRemoved(StatusBarNotification sbn) {
        postRefresh();
    }

    private void postRefresh() {
        if (workerHandler != null) workerHandler.post(this::refresh);
    }

    private void refresh() {
        if (sessionManager == null) return;
        try {
            select(sessionManager.getActiveSessions(
                    new ComponentName(this, NowPlayingService.class)));
        } catch (Exception e) {
            Log.w(TAG, "getActiveSessions failed", e);
            detach();
            if (pref != null) pref.clearNowPlaying();
        }
    }

    private void select(List<MediaController> controllers) {
        if (controllers == null || controllers.isEmpty()) {
            detach();
            if (pref != null) pref.clearNowPlaying();
            return;
        }
        MediaController playingWithTitle = null;
        MediaController anyWithTitle = null;
        MediaController playingWithoutTitle = null;
        for (MediaController c : controllers) {
            if (c == null) continue;
            PlaybackState state = c.getPlaybackState();
            boolean playing = state != null && state.getState() == PlaybackState.STATE_PLAYING;
            boolean valid = hasValidTitle(c);
            if (valid && anyWithTitle == null) anyWithTitle = c;
            if (playing && valid) {
                playingWithTitle = c;
                break;
            }
            if (playing && playingWithoutTitle == null) playingWithoutTitle = c;
        }
        // 优先：正在播放且有有效标题；其次：任意有有效标题；最后：无标题的播放中会话（等待 metadata 回调）。
        MediaController chosen = playingWithTitle;
        if (chosen == null) chosen = anyWithTitle;
        if (chosen == null) chosen = playingWithoutTitle;
        if (chosen == null) {
            detach();
            if (pref != null) pref.clearNowPlaying();
            return;
        }
        attach(chosen);
    }

    private boolean hasValidTitle(MediaController controller) {
        return isValidTitle(titleOf(controller));
    }

    private String titleOf(MediaController controller) {
        MediaMetadata metadata = controller.getMetadata();
        return metadata == null ? null : metadata.getString(MediaMetadata.METADATA_KEY_TITLE);
    }

    /** 过滤「加载中」等占位标题，避免写进缓存参与拦截。 */
    static boolean isValidTitle(String title) {
        if (title == null) return false;
        String t = title.trim();
        if (t.isEmpty()) return false;
        String lower = t.toLowerCase(Locale.ROOT);
        if (lower.contains("加载中") || lower.contains("正在加载")
                || lower.contains("loading") || lower.contains("缓冲")) {
            return false;
        }
        return !"广告".equals(t);
    }

    private void attach(MediaController controller) {
        if (current == controller) {
            publish(controller);
            return;
        }
        detach();
        current = controller;
        try {
            if (workerHandler != null) {
                controller.registerCallback(callback, workerHandler);
            } else {
                controller.registerCallback(callback);
            }
        } catch (Exception ignore) {
        }
        publish(controller);
    }

    private void detach() {
        if (current != null) {
            try {
                current.unregisterCallback(callback);
            } catch (Exception ignore) {
            }
        }
        current = null;
    }

    private void publish(MediaController controller) {
        if (controller == null || pref == null) return;
        String pkg = controller.getPackageName();
        String title = "";
        String artist = "";
        MediaMetadata metadata = controller.getMetadata();
        if (metadata != null) {
            title = metadata.getString(MediaMetadata.METADATA_KEY_TITLE);
            artist = metadata.getString(MediaMetadata.METADATA_KEY_ARTIST);
        }
        if (!isValidTitle(title)) {
            title = "";
        }
        pref.setNowPlaying(pkg, title == null ? "" : title.trim(), artist == null ? "" : artist);
    }

    @Override
    public void onDestroy() {
        if (pref != null) pref.clearNowPlaying();
        if (workerHandler != null) workerHandler.post(this::detach);
        if (workerThread != null) {
            workerThread.quitSafely();
            workerThread = null;
            workerHandler = null;
        }
        super.onDestroy();
    }
}
