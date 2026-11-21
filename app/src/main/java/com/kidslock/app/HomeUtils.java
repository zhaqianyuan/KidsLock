package com.kidslock.app;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;

/** 桌面返回工具：优先使用 Web 配置的自定义桌面，失败时回退系统 HOME。 */
public final class HomeUtils {
    private HomeUtils() {
    }

    public static boolean launchCustomHome(Context context) {
        try {
            String pkg = new PrefManager(context).getCustomHomePackage();
            if (pkg == null || pkg.isEmpty()) return false;
            Intent launch = context.getPackageManager().getLaunchIntentForPackage(pkg);
            if (launch == null) return false;
            launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
            context.startActivity(launch);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    public static void returnHome(Context context) {
        if (launchCustomHome(context)) return;
        if (GuardAccessibilityService.goHomeGlobal()) return;
        try {
            Intent home = new Intent(Intent.ACTION_MAIN);
            home.addCategory(Intent.CATEGORY_HOME);
            ResolveInfo info = context.getPackageManager()
                    .resolveActivity(home, PackageManager.MATCH_DEFAULT_ONLY);
            if (info != null && info.activityInfo != null) {
                Intent explicit = new Intent(Intent.ACTION_MAIN);
                explicit.setComponent(new ComponentName(info.activityInfo.packageName,
                        info.activityInfo.name));
                explicit.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                        | Intent.FLAG_ACTIVITY_CLEAR_TOP
                        | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
                context.startActivity(explicit);
                return;
            }
            home.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            context.startActivity(home);
        } catch (Exception ignore) {
        }
    }
}
