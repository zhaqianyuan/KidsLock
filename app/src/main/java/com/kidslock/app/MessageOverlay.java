package com.kidslock.app;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Web 家长消息：优先全屏悬浮窗（可拦截 HOME、返回键可退出），无权限时退回 Activity/通知。 */
public final class MessageOverlay {
    private static final String CHANNEL_ID = "kidslock_message";
    private static View overlayView;
    private static WindowManager windowManager;

    private MessageOverlay() {
    }

    public static void showPending(Context context) {
        Context app = context.getApplicationContext();
        PrefManager pref = new PrefManager(app);
        if (pref.isLocked()) return;
        String text = pref.getPendingMessage();
        if (text == null || text.trim().isEmpty()) return;
        new Handler(Looper.getMainLooper()).post(() -> show(app, text));
    }

    public static void show(Context context, String text) {
        Context app = context.getApplicationContext();
        PrefManager pref = new PrefManager(app);
        if (pref.isLocked()) return;
        if (overlayView != null) {
            TextView tv = overlayView.findViewWithTag("message_text");
            if (tv != null) tv.setText(text);
            return;
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.canDrawOverlays(app)) {
            showActivityOrNotification(app, text);
            return;
        }
        try {
            windowManager = (WindowManager) app.getSystemService(Context.WINDOW_SERVICE);
            if (windowManager == null) {
                showActivityOrNotification(app, text);
                return;
            }
            FrameLayout root = new FrameLayout(app) {
                @Override
                public boolean dispatchKeyEvent(KeyEvent event) {
                    if (event.getKeyCode() == KeyEvent.KEYCODE_BACK
                            && event.getAction() == KeyEvent.ACTION_UP) {
                        hide(app);
                        return true;
                    }
                    return super.dispatchKeyEvent(event);
                }
            };
            root.setBackgroundColor(Color.parseColor("#F21E4A62"));
            root.setFocusable(true);
            root.setFocusableInTouchMode(true);

            LinearLayout card = new LinearLayout(app);
            card.setOrientation(LinearLayout.VERTICAL);
            card.setGravity(Gravity.CENTER);
            card.setPadding(dp(app, 36), dp(app, 28), dp(app, 36), dp(app, 28));
            FrameLayout.LayoutParams cardParams = new FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.WRAP_CONTENT,
                    FrameLayout.LayoutParams.WRAP_CONTENT,
                    Gravity.CENTER);
            root.addView(card, cardParams);

            TextView title = new TextView(app);
            title.setText("家长留言");
            title.setTextColor(Color.WHITE);
            title.setTextSize(28);
            title.setGravity(Gravity.CENTER);
            card.addView(title);

            TextView message = new TextView(app);
            message.setTag("message_text");
            message.setText(text);
            message.setTextColor(Color.WHITE);
            message.setTextSize(22);
            message.setGravity(Gravity.CENTER);
            message.setPadding(0, dp(app, 24), 0, dp(app, 28));
            card.addView(message);

            Button exit = new Button(app);
            exit.setText("退出");
            exit.setOnClickListener(v -> hide(app));
            card.addView(exit);

            root.setOnKeyListener((v, keyCode, event) -> {
                if (keyCode == KeyEvent.KEYCODE_BACK
                        && event.getAction() == KeyEvent.ACTION_UP) {
                    hide(app);
                    return true;
                }
                return false;
            });

            WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                    WindowManager.LayoutParams.MATCH_PARENT,
                    WindowManager.LayoutParams.MATCH_PARENT,
                    Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                            ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                            : WindowManager.LayoutParams.TYPE_PHONE,
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                            | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
                            | WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
                    PixelFormat.TRANSLUCENT);
            lp.gravity = Gravity.TOP | Gravity.START;
            windowManager.addView(root, lp);
            overlayView = root;
            root.requestFocus();
            pref.setMessageVisible(true);
        } catch (Exception e) {
            overlayView = null;
            showActivityOrNotification(app, text);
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
        PrefManager pref = new PrefManager(app);
        pref.setMessageVisible(false);
        pref.clearPendingMessage();
    }

    public static boolean isShowing() {
        return overlayView != null;
    }

    private static void showActivityOrNotification(Context app, String text) {
        try {
            Intent intent = new Intent(app, MessageActivity.class);
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
            app.startActivity(intent);
        } catch (Exception e) {
            showNotification(app, text);
        }
    }

    private static void showNotification(Context app, String text) {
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

    private static int dp(Context context, int value) {
        return Math.round(value * context.getResources().getDisplayMetrics().density);
    }
}
