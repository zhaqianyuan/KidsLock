package com.kidslock.app;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.ComponentCallbacks;
import android.content.Intent;
import android.content.res.Configuration;
import android.graphics.PixelFormat;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.util.DisplayMetrics;
import android.util.Log;
import android.view.ContextThemeWrapper;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.LayoutInflater;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.TextView;

/** Web 家长消息：优先全屏悬浮窗（可拦截 HOME、返回键可退出），无权限时退回 Activity/通知。 */
public final class MessageOverlay {
    private static final String TAG = "KidsLockMessage";
    private static final String CHANNEL_ID = "kidslock_message";
    private static View overlayView;
    private static boolean pausedByMessage;
    private static boolean blocking;
    private static boolean activityVisible;
    private static WindowManager windowManager;
    private static ComponentCallbacks configCallbacks;

    private MessageOverlay() {
    }

    public static void showPending(Context context) {
        Context app = context.getApplicationContext();
        PrefManager pref = new PrefManager(app);
        if (pref.isLocked()) {
            Log.d(TAG, "showPending skipped: locked");
            return;
        }
        if (activityVisible) {
            Log.d(TAG, "showPending skipped: message activity visible");
            return;
        }
        if (overlayView != null && !overlayView.isAttachedToWindow()) {
            Log.w(TAG, "showPending clearing stale overlay");
            try {
                if (windowManager != null) windowManager.removeView(overlayView);
            } catch (Exception ignore) {
            }
            overlayView = null;
            windowManager = null;
            blocking = false;
        }
        if (overlayView == null) blocking = false;
        if (blocking) {
            Log.d(TAG, "showPending skipped: blocking overlay visible");
            return;
        }
        String text = pref.getPendingMessage();
        if (text == null || text.trim().isEmpty()) {
            Log.d(TAG, "showPending skipped: empty pending");
            return;
        }
        Log.d(TAG, "showPending posting message, len=" + text.length()
                + ", overlay=" + (overlayView != null));
        new Handler(Looper.getMainLooper()).post(() -> show(app, text));
    }

    public static void show(Context context, String text) {
        show(context, text, false);
    }

    /** 应用限制提示：不写入家长留言、不暂停计时，关闭/返回时回桌面。 */
    public static void showBlocked(Context context, String text) {
        show(context, text, true);
    }

    private static void show(Context context, String text, final boolean block) {
        Context app = context.getApplicationContext();
        PrefManager pref = new PrefManager(app);
        Log.d(TAG, "show start block=" + block + ", locked=" + pref.isLocked()
                + ", overlay=" + (overlayView != null) + ", sdk=" + Build.VERSION.SDK_INT);
        if (pref.isLocked()) return;
        if (activityVisible) {
            Log.d(TAG, "show skipped: message activity visible");
            return;
        }
        // Android 10+ 使用 Activity，避免手机悬浮窗 attach 竞态；
        // Android 9 及以下保留悬浮窗路径，Activity 兜底。
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            showActivityOrNotification(app, text, block);
            return;
        }
        if (overlayView != null) {
            TextView title = overlayView.findViewById(R.id.tvMessageTitle);
            TextView tv = overlayView.findViewById(R.id.tvMessageText);
            if (title != null && block) title.setText("应用受限");
            if (tv != null) tv.setText(text);
            return;
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.canDrawOverlays(app)) {
            showActivityOrNotification(app, text, block);
            return;
        }
        try {
            windowManager = (WindowManager) app.getSystemService(Context.WINDOW_SERVICE);
            if (windowManager == null) {
                showActivityOrNotification(app, text, block);
                return;
            }
            Context themed = new ContextThemeWrapper(app, R.style.Theme_KidsLock);
            View root = LayoutInflater.from(themed).inflate(R.layout.activity_message, null);
            TextView title = root.findViewById(R.id.tvMessageTitle);
            TextView message = root.findViewById(R.id.tvMessageText);
            Button exit = root.findViewById(R.id.btnMessageExit);
            if (title != null && block) title.setText("应用受限");
            if (message != null) message.setText(text);
            if (exit != null) {
                if (block) exit.setText("返回桌面");
                exit.setOnClickListener(v -> {
                    hide(app);
                    if (block) goHome(app);
                });
            }

            root.setFocusable(true);
            root.setFocusableInTouchMode(true);
            root.setClickable(true);
            root.getViewTreeObserver().addOnWindowFocusChangeListener(hasFocus -> {
                if (!hasFocus) {
                    // Home/锁屏等导致窗口失焦时，Home 由系统处理，这里只清理提示。
                    hide(app);
                }
            });
            root.setOnClickListener(v -> {
                hide(app);
                if (block) goHome(app);
            });
            root.setOnKeyListener((v, keyCode, event) -> {
                boolean confirm = keyCode == KeyEvent.KEYCODE_DPAD_CENTER
                        || keyCode == KeyEvent.KEYCODE_ENTER
                        || keyCode == KeyEvent.KEYCODE_NUMPAD_ENTER;
                if (keyCode == KeyEvent.KEYCODE_HOME
                        && event.getAction() == KeyEvent.ACTION_UP) {
                    // Home 不拦截，只清理提示，让系统自己回桌面。
                    hide(app);
                    return false;
                }
                if ((keyCode == KeyEvent.KEYCODE_BACK || confirm)
                        && event.getAction() == KeyEvent.ACTION_UP) {
                    hide(app);
                    if (block) goHome(app);
                    return true;
                }
                return false;
            });
            if (exit != null) {
                exit.setOnKeyListener((v, keyCode, event) -> {
                    if (keyCode == KeyEvent.KEYCODE_BACK
                            && event.getAction() == KeyEvent.ACTION_UP) {
                        hide(app);
                        if (block) goHome(app);
                        return true;
                    }
                    return false;
                });
            }

            WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                    WindowManager.LayoutParams.MATCH_PARENT,
                    WindowManager.LayoutParams.MATCH_PARENT,
                    Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                            ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                            : WindowManager.LayoutParams.TYPE_SYSTEM_ALERT,
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                            | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
                            | WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
                    PixelFormat.TRANSLUCENT);
            lp.gravity = Gravity.TOP | Gravity.START;
            if (shouldRotateForQuizOrientation(app, pref)) {
                lp.gravity = Gravity.CENTER;
            }
            applyOverlayOrientation(root, app);
            windowManager.addView(root, lp);
            Log.d(TAG, "show addView returned");
            overlayView = root;
            new Handler(Looper.getMainLooper()).postDelayed(() -> {
                Log.d(TAG, "show attach check=" + root.isAttachedToWindow());
                if (!root.isAttachedToWindow()) {
                    Log.w(TAG, "overlay not attached; fallback to activity");
                    try {
                        if (windowManager != null) windowManager.removeView(root);
                    } catch (Exception ignore) {
                    }
                    if (overlayView == root) {
                        overlayView = null;
                        windowManager = null;
                    }
                    blocking = block;
                    showActivityOrNotification(app, text, block);
                }
            }, 900);
            blocking = block;
            final Context overlayContext = app;
            if (configCallbacks == null) {
                configCallbacks = new ComponentCallbacks() {
                    @Override
                    public void onConfigurationChanged(Configuration newConfig) {
                        applyOverlayOrientation(overlayView, overlayContext);
                    }

                    @Override
                    public void onLowMemory() {
                    }
                };
                app.registerComponentCallbacks(configCallbacks);
            }
            if (exit != null) {
                exit.setFocusable(true);
                exit.requestFocus();
            } else {
                root.requestFocus();
            }
            if (!block) {
                pref.setMessageVisible(true);
                if (pref.isTimerActive() && !pref.isTimerPaused()) {
                    pref.pauseTimer();
                    pausedByMessage = true;
                }
            }
        } catch (Exception e) {
            Log.e(TAG, "show overlay failed", e);
            overlayView = null;
            windowManager = null;
            blocking = false;
            showActivityOrNotification(app, text, block);
        }
    }

    public static void hide(Context context) {
        Context app = context.getApplicationContext();
        try {
            if (overlayView != null && windowManager != null) {
                windowManager.removeView(overlayView);
            }
        } catch (Exception ignore) {
        }
        overlayView = null;
        windowManager = null;
        activityVisible = false;
        if (configCallbacks != null) {
            try {
                app.unregisterComponentCallbacks(configCallbacks);
            } catch (Exception ignore) {
            }
            configCallbacks = null;
        }
        PrefManager pref = new PrefManager(app);
        boolean wasBlocking = blocking;
        blocking = false;
        if (pausedByMessage) {
            pref.resumeTimer();
            pausedByMessage = false;
        }
        if (!wasBlocking) {
            pref.setMessageVisible(false);
            pref.clearPendingMessage();
        } else {
            String pending = pref.getPendingMessage();
            if (pending != null && !pending.trim().isEmpty()) {
                new Handler(Looper.getMainLooper()).postDelayed(() -> showPending(app), 250);
            }
        }
    }

    private static void applyOverlayOrientation(View root, Context app) {
        if (root == null) return;
        PrefManager pref = new PrefManager(app);
        if (shouldRotateForQuizOrientation(app, pref)) {
            DisplayMetrics dm = app.getResources().getDisplayMetrics();
            float scale = (float) Math.min(dm.widthPixels, dm.heightPixels)
                    / Math.max(dm.widthPixels, dm.heightPixels);
            root.setRotation(90f);
            root.setScaleX(scale);
            root.setScaleY(scale);
        } else {
            root.setRotation(0f);
            root.setScaleX(1f);
            root.setScaleY(1f);
        }
    }

    private static boolean shouldRotateForQuizOrientation(Context app, PrefManager pref) {
        String orientation = pref.getQuizOrientation();
        int physical = app.getResources().getConfiguration().orientation;
        if (PrefManager.QUIZ_ORIENTATION_PORTRAIT.equals(orientation)) {
            return physical == android.content.res.Configuration.ORIENTATION_LANDSCAPE;
        }
        if (PrefManager.QUIZ_ORIENTATION_LANDSCAPE.equals(orientation)) {
            return physical == android.content.res.Configuration.ORIENTATION_PORTRAIT;
        }
        return false;
    }

    private static void goHome(Context app) {
        HomeUtils.returnHome(app);
    }

    public static boolean isShowing() {
        return overlayView != null;
    }

    /** 按 Home 键时清理悬浮提示；Home 已由系统处理，不再主动执行 HOME。 */
    public static void dismissForHome(Context context) {
        Context app = context.getApplicationContext();
        PrefManager pref = new PrefManager(app);
        pref.clearPendingMessage();
        if (overlayView != null) hide(app);
    }

    public static boolean isBlocking() {
        return blocking;
    }

    private static void showActivityOrNotification(Context app, String text, boolean block) {
        if (activityVisible) {
            Log.d(TAG, "showActivity skipped: already visible");
            return;
        }
        activityVisible = true;
        blocking = block;
        Log.d(TAG, "showActivityOrNotification block=" + block);
        try {
            Intent intent = new Intent(app, MessageActivity.class);
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
            intent.putExtra("message_text", text);
            intent.putExtra("blocked", block);
            app.startActivity(intent);
        } catch (Exception e) {
            Log.e(TAG, "showActivity failed", e);
            activityVisible = false;
            blocking = false;
            showNotification(app, text);
        }
    }

    private static void showNotification(Context app, String text) {
        Log.d(TAG, "showNotification len=" + text.length());
        try {
            NotificationManager nm = (NotificationManager) app.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm == null) return;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                NotificationChannel channel = new NotificationChannel(
                        CHANNEL_ID, "家长消息", NotificationManager.IMPORTANCE_HIGH);
                nm.createNotificationChannel(channel);
            }
            Intent intent = new Intent(app, MessageActivity.class);
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
            PendingIntent pi = PendingIntent.getActivity(app, 0, intent,
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
            Notification.Builder builder = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                    ? new Notification.Builder(app, CHANNEL_ID)
                    : new Notification.Builder(app);
            builder.setSmallIcon(R.mipmap.ic_launcher)
                    .setContentTitle("家长留言")
                    .setContentText(text)
                    .setStyle(new Notification.BigTextStyle().bigText(text))
                    .setAutoCancel(true)
                    .setContentIntent(pi)
                    .setPriority(Notification.PRIORITY_HIGH);
            nm.notify(1001, builder.build());
        } catch (Exception ignore) {
        }
    }
}
