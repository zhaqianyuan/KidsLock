package com.kidslock.app;

import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;

import org.json.JSONObject;

/**
 * 「正在播放」快照（心跳与 Web 概览共用）。
 *
 * 优先用通知监听拿到的 now-playing（30 秒新鲜期）；否则回退到无障碍读到的界面标题
 * （要求标题有效、标题包名 = 前台包名、不是默认桌面、60 秒内），并标记 uiFallback。
 * 两处以前各写一份，导致概览有标题、NAS 设备卡片显示「未检测到可读标题」。
 */
public final class PlayingSnapshot {

    private static final long UI_TITLE_TTL_MS = 60_000L;

    private PlayingSnapshot() {
    }

    public static JSONObject build(Context context, PrefManager pref) {
        JSONObject o = new JSONObject();
        try {
            boolean fresh = pref.isNowPlayingFresh();
            String title = fresh ? pref.getNowPlayingTitle() : "";
            String artist = fresh ? pref.getNowPlayingArtist() : "";
            String pkg = fresh ? pref.getNowPlayingPackage() : "";
            boolean uiFallback = false;
            if (title == null || title.trim().isEmpty()) {
                String ui = pref.getUiTitle();
                if (NowPlayingService.isValidTitle(ui)
                        && pref.getUiTitlePackage().equals(pref.getForegroundPackage())
                        && !pref.getUiTitlePackage().equals(defaultHomePackage(context))
                        && System.currentTimeMillis() - pref.getUiTitleAt() <= UI_TITLE_TTL_MS) {
                    title = ui;
                    pkg = pref.getUiTitlePackage();
                    artist = "";
                    uiFallback = true;
                }
            }
            boolean active = title != null && !title.trim().isEmpty();
            o.put("active", active);
            o.put("title", title == null ? "" : title);
            o.put("artist", artist == null ? "" : artist);
            o.put("package", pkg == null ? "" : pkg);
            o.put("uiFallback", uiFallback);
        } catch (Exception ignore) {
        }
        return o;
    }

    private static String defaultHomePackage(Context context) {
        try {
            Intent home = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME);
            ResolveInfo info = context.getPackageManager()
                    .resolveActivity(home, PackageManager.MATCH_DEFAULT_ONLY);
            return info == null || info.activityInfo == null ? "" : info.activityInfo.packageName;
        } catch (Exception e) {
            return "";
        }
    }
}
