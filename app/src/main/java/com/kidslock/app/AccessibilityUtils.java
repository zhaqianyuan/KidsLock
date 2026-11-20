package com.kidslock.app;

import android.content.ComponentName;
import android.content.Context;
import android.provider.Settings;

/** 统一的 Accessibility 服务状态判断，避免主界面和 Web 端判断不一致。 */
public final class AccessibilityUtils {
    private AccessibilityUtils() {
    }

    public static boolean isEnabled(Context context) {
        try {
            String enabled = Settings.Secure.getString(context.getContentResolver(),
                    Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
            String accessibilityEnabled = Settings.Secure.getString(context.getContentResolver(),
                    Settings.Secure.ACCESSIBILITY_ENABLED);
            if (!"1".equals(accessibilityEnabled)) return false;
            ComponentName cn = new ComponentName(context, GuardAccessibilityService.class);
            return enabled != null
                    && (enabled.contains(cn.flattenToString())
                    || enabled.contains(cn.flattenToShortString()));
        } catch (Exception e) {
            return false;
        }
    }
}
