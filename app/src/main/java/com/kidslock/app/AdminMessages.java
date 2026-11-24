package com.kidslock.app;

import android.content.Context;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

/** 题库后台文案字典，按 errors / logs / status 分类读取。 */
final class AdminMessages {
    private static JSONObject messages;

    private AdminMessages() {
    }

    static synchronized void init(Context context) {
        if (messages != null) return;
        try (InputStream is = context.getAssets().open("admin-messages.json")) {
            ByteArrayOutputStream buffer = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = is.read(buf)) > 0) buffer.write(buf, 0, n);
            messages = new JSONObject(new String(buffer.toByteArray(), StandardCharsets.UTF_8));
        } catch (Exception e) {
            messages = new JSONObject();
        }
    }

    static String get(String section, String key, String... pairs) {
        JSONObject group = messages == null ? null : messages.optJSONObject(section);
        String text = group == null ? key : group.optString(key, key);
        if (pairs != null) {
            for (int i = 0; i + 1 < pairs.length; i += 2) {
                text = text.replace("{" + pairs[i] + "}", pairs[i + 1]);
            }
        }
        return text;
    }
}
