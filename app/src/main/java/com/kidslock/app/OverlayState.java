package com.kidslock.app;

import android.app.AppOpsManager;
import android.content.Context;
import android.os.Build;
import android.os.Process;
import android.provider.Settings;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;

/**
 * 悬浮窗状态判断：默认沿用 Settings.canDrawOverlays，命中 ROM 规则时按 appops 严格判断。
 */
public final class OverlayState {
    private static final String TAG = "OverlayState";
    private static boolean resolved;
    private static boolean strict;
    private static boolean logged;

    private OverlayState() {
    }

    public static boolean isAllowed(Context context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return true;
        boolean can = Settings.canDrawOverlays(context);
        if (!can) return false;
        if (!isStrictRom(context)) return true;
        if (context.checkSelfPermission("android.permission.SYSTEM_ALERT_WINDOW")
                != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            return false;
        }
        return !isAppOpsDenied(context);
    }

    private static synchronized boolean isStrictRom(Context context) {
        if (resolved) return strict;
        resolved = true;
        strict = false;
        String manufacturer = safe(Build.MANUFACTURER);
        String model = safe(Build.MODEL);
        try {
            String json = readAsset(context, "device-rom-rules.json");
            JSONObject root = new JSONObject(json);
            JSONObject def = root.optJSONObject("default");
            strict = def != null && "appops_strict".equals(def.optString("overlay", ""));
            JSONArray rules = root.optJSONArray("rules");
            if (rules != null) {
                for (int i = 0; i < rules.length(); i++) {
                    JSONObject rule = rules.optJSONObject(i);
                    if (rule == null) continue;
                    JSONObject match = rule.optJSONObject("match");
                    if (match == null) continue;
                    if (!matches(match.optString("manufacturer", ""), manufacturer)) continue;
                    if (!matches(match.optString("model", ""), model)) continue;
                    strict = "appops_strict".equals(rule.optString("overlay", ""));
                    if (!logged) {
                        logged = true;
                        Log.i(TAG, "ROM 规则命中：" + manufacturer + "/" + model
                                + " → " + (strict ? "appops_strict" : "permission"));
                    }
                    break;
                }
            }
            if (!logged) {
                logged = true;
                Log.i(TAG, "ROM 规则未命中：" + manufacturer + "/" + model
                        + " → default(permission)");
            }
        } catch (Exception e) {
            Log.w(TAG, "读取 device-rom-rules.json 失败，使用默认策略", e);
        }
        return strict;
    }

    private static boolean isAppOpsDenied(Context context) {
        try {
            AppOpsManager ops = (AppOpsManager) context.getSystemService(Context.APP_OPS_SERVICE);
            if (ops == null) return false;
            int mode = ops.checkOpNoThrow(AppOpsManager.OPSTR_SYSTEM_ALERT_WINDOW,
                    Process.myUid(), context.getPackageName());
            return mode == AppOpsManager.MODE_IGNORED || mode == 2;
        } catch (Exception e) {
            return false;
        }
    }

    private static boolean matches(String pattern, String value) {
        if (pattern == null || pattern.isEmpty()) return true;
        String p = pattern.trim().toUpperCase();
        String v = value == null ? "" : value.trim().toUpperCase();
        if ("*".equals(p)) return true;
        if (p.endsWith("*")) return v.startsWith(p.substring(0, p.length() - 1));
        return p.equals(v);
    }

    private static String safe(String value) {
        return value == null ? "" : value;
    }

    private static String readAsset(Context context, String name) throws Exception {
        StringBuilder sb = new StringBuilder();
        try (InputStream in = context.getAssets().open(name);
             BufferedReader reader = new BufferedReader(
                     new InputStreamReader(in, StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) sb.append(line).append('\n');
        }
        return sb.toString();
    }
}
