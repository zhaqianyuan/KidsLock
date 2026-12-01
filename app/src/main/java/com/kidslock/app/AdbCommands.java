package com.kidslock.app;

import android.content.Context;
import android.os.Build;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;

/** 从 shared/adb-commands.json 读取 App 内展示的 ADB 提示。 */
public final class AdbCommands {
    private static final String TAG = "AdbCommands";
    private static JSONObject cache;
    private static JSONObject romCache;
    private static boolean logged;

    private AdbCommands() {
    }

    public static String hint(Context context, String permission, boolean on, int fallbackRes) {
        String text = hintInternal(context, permission, on);
        if (text == null || text.isEmpty()) {
            return fallbackRes == 0 ? "" : context.getString(fallbackRes);
        }
        return text;
    }

    public static String ownerHelp(Context context) {
        String text = hintInternal(context, "device_owner", true);
        if (text == null || text.isEmpty()) {
            return context.getString(R.string.device_owner_help_message);
        }
        return text;
    }

    private static String hintInternal(Context context, String permission, boolean on) {
        try {
            JSONObject root = commands(context);
            JSONObject perm = root.optJSONObject("permissions") == null ? null
                    : root.optJSONObject("permissions").optJSONObject(permission);
            if (perm == null) return "";
            String key = on ? "hint_on" : "hint_off";
            String text = null;
            JSONObject best = pickSdk(perm.optJSONObject("sdk"));
            if (best != null) text = best.optString(key, "");
            if (text == null || text.isEmpty()) text = perm.optString(key, "");
            JSONObject override = romHint(context, permission, key);
            if (override != null) text = override.optString(key, text);
            return fill(text, root.optJSONObject("placeholders"));
        } catch (Exception e) {
            Log.w(TAG, "读取 adb-commands.json 失败", e);
            return "";
        }
    }

    private static JSONObject pickSdk(JSONObject sections) {
        if (sections == null) return null;
        int sdk = Build.VERSION.SDK_INT;
        JSONObject best = null;
        int bestKey = -1;
        JSONArray names = sections.names();
        if (names == null) return null;
        for (int i = 0; i < names.length(); i++) {
            String name = names.optString(i);
            int value;
            try {
                value = Integer.parseInt(name);
            } catch (Exception e) {
                continue;
            }
            if (value <= sdk && value > bestKey) {
                bestKey = value;
                best = sections.optJSONObject(name);
            }
        }
        return best;
    }

    private static JSONObject romHint(Context context, String permission, String key) {
        JSONObject root = romRules(context);
        if (root == null) return null;
        JSONArray rules = root.optJSONArray("rules");
        if (rules == null) return null;
        String manufacturer = Build.MANUFACTURER == null ? "" : Build.MANUFACTURER;
        String model = Build.MODEL == null ? "" : Build.MODEL;
        for (int i = 0; i < rules.length(); i++) {
            JSONObject rule = rules.optJSONObject(i);
            if (rule == null) continue;
            JSONObject match = rule.optJSONObject("match");
            if (match == null) continue;
            if (!matches(match.optString("manufacturer", ""), manufacturer)) continue;
            if (!matches(match.optString("model", ""), model)) continue;
            JSONObject hints = rule.optJSONObject("hints");
            if (hints == null) return null;
            JSONObject hint = hints.optJSONObject(permission);
            if (hint == null || hint.optString(key, "").isEmpty()) return null;
            if (!logged) {
                logged = true;
                Log.i(TAG, "ROM hint 命中：" + manufacturer + "/" + model);
            }
            return hint;
        }
        return null;
    }

    private static boolean matches(String pattern, String value) {
        if (pattern == null || pattern.isEmpty()) return true;
        String p = pattern.trim().toUpperCase();
        String v = value == null ? "" : value.trim().toUpperCase();
        if ("*".equals(p)) return true;
        if (p.endsWith("*")) return v.startsWith(p.substring(0, p.length() - 1));
        return p.equals(v);
    }

    private static String fill(String text, JSONObject placeholders) {
        if (text == null || placeholders == null) return text == null ? "" : text;
        JSONArray names = placeholders.names();
        if (names == null) return text;
        String result = text;
        for (int i = 0; i < names.length(); i++) {
            String name = names.optString(i);
            result = result.replace("{" + name + "}",
                    placeholders.optString(name, ""));
        }
        return result;
    }

    private static JSONObject commands(Context context) throws Exception {
        if (cache == null) cache = new JSONObject(readAsset(context, "adb-commands.json"));
        return cache;
    }

    private static JSONObject romRules(Context context) {
        if (romCache != null) return romCache;
        try {
            romCache = new JSONObject(readAsset(context, "device-rom-rules.json"));
        } catch (Exception e) {
            romCache = new JSONObject();
        }
        return romCache;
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
