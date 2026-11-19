package com.kidslock.app;

import android.content.Context;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

/** Parent dashboard messages; Android-only, not used by the online server. */
final class DashboardMessages {
    private static JSONObject messages;

    private DashboardMessages() {
    }

    static synchronized void init(Context context) {
        if (messages != null) return;
        try (InputStream is = context.getAssets().open("dashboard-messages.json")) {
            ByteArrayOutputStream buffer = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = is.read(buf)) > 0) buffer.write(buf, 0, n);
            messages = new JSONObject(new String(buffer.toByteArray(), StandardCharsets.UTF_8))
                    .optJSONObject("messages");
        } catch (Exception e) {
            messages = new JSONObject();
        }
    }

    static String get(String key, String... pairs) {
        String text = messages == null ? key : messages.optString(key, key);
        if (pairs != null) {
            for (int i = 0; i + 1 < pairs.length; i += 2) {
                text = text.replace("{" + pairs[i] + "}", pairs[i + 1]);
            }
        }
        return text;
    }
}
