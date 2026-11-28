package com.kidslock.app;

import android.content.Context;
import android.util.Log;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;

/** 内置题库的可写副本：filesDir/questions.json，升级不覆盖，写前备份 .bak。 */
public final class BuiltinBank {
    private static final String TAG = "BuiltinBank";
    private static final String FILE = "questions.json";
    private static final String BAK = "questions.json.bak";
    /** 读改写全部串行化：Web 线程（8 线程池）与主线程会同时读写同一份文件（复审 N-05）。 */
    private static final Object LOCK = new Object();

    private BuiltinBank() {
    }

    public static File file(Context context) {
        return new File(context.getFilesDir(), FILE);
    }

    public static File backupFile(Context context) {
        return new File(context.getFilesDir(), BAK);
    }

    public static String loadRaw(Context context) {
        synchronized (LOCK) {
            File f = file(context);
            if (!f.exists()) {
                // 文件不在（首次启动，或上次写盘在 rename 前被打断）：
                // 先试 .bak，避免直接用 asset 覆盖掉家长最后一次保存。
                String bak = readFile(backupFile(context));
                if (bak != null && isValid(bak)) {
                    try {
                        writeRawLocked(context, bak, false);
                        return bak;
                    } catch (Exception e) {
                        Log.w(TAG, "restore from bak failed", e);
                        return bak;
                    }
                }
                String asset = readAsset(context);
                if (asset != null) {
                    try { writeRawLocked(context, asset, false); } catch (Exception ignore) { }
                    return asset;
                }
                return null;
            }
            String text = readFile(f);
            if (text != null && isValid(text)) return text;
            // 主文件损坏：先隔离，避免下一次 save() 的 backupLocked 把好备份覆盖掉（复审 R-17）
            quarantineCorrupt(context, f);
            String bak = readFile(backupFile(context));
            if (bak != null && isValid(bak)) {
                try {
                    writeRawLocked(context, bak, false);
                } catch (Exception e) {
                    Log.w(TAG, "restore from bak failed", e);
                }
                return bak;
            }
            String asset = readAsset(context);
            if (asset != null) {
                try { writeRawLocked(context, asset, false); } catch (Exception ignore) { }
            }
            return asset;
        }
    }

    public static JSONObject loadRoot(Context context) throws Exception {
        return new JSONObject(loadRaw(context));
    }

    public static void save(Context context, JSONObject root) throws Exception {
        writeRaw(context, root.toString(), true);
    }

    public static void reset(Context context) throws Exception {
        synchronized (LOCK) {
            String asset = readAsset(context);
            if (asset == null) throw new Exception(AdminMessages.get("errors", "ASSET_BANK_UNREADABLE"));
            writeRawLocked(context, asset, true);
        }
    }

    /** 恢复最近一次 questions.json.bak（不覆盖备份本身）。 */
    public static void restore(Context context) throws Exception {
        synchronized (LOCK) {
            String bak = readFile(backupFile(context));
            if (bak == null || !isValid(bak)) {
                throw new Exception(AdminMessages.get("errors", "BACKUP_NOT_FOUND"));
            }
            writeRawLocked(context, bak, false);
        }
    }

    public static void backup(Context context) {
        synchronized (LOCK) {
            backupLocked(context);
        }
    }

    /** 把损坏的主文件改名留档；改名失败就删掉，绝不能让坏文件继续当备份源。 */
    private static void quarantineCorrupt(Context context, File f) {
        if (f == null || !f.exists()) return;
        File bad = new File(context.getFilesDir(),
                FILE + ".corrupt." + System.currentTimeMillis());
        try {
            if (f.renameTo(bad)) {
                Log.w(TAG, "corrupt bank quarantined: " + bad.getName());
                return;
            }
        } catch (Exception ignore) {
        }
        try {
            if (f.delete()) Log.w(TAG, "corrupt bank deleted");
        } catch (Exception ignore) {
        }
    }

    private static void backupLocked(Context context) {
        try {
            File f = file(context);
            if (!f.exists()) return;
            copy(f, backupFile(context));
        } catch (Exception e) {
            Log.w(TAG, "backup failed", e);
        }
    }

    private static void writeRaw(Context context, String text, boolean backup) throws Exception {
        synchronized (LOCK) {
            writeRawLocked(context, text, backup);
        }
    }

    /**
     * 原子替换：写唯一临时文件 → fsync → rename 覆盖目标。
     * 不再「先 delete 再 rename」，避免中间窗口文件不存在。
     */
    private static void writeRawLocked(Context context, String text, boolean backup) throws Exception {
        if (backup) backupLocked(context);
        File f = file(context);
        File tmp = new File(context.getFilesDir(),
                FILE + ".tmp." + System.nanoTime());
        try (FileOutputStream out = new FileOutputStream(tmp)) {
            out.write(text.getBytes(StandardCharsets.UTF_8));
            out.flush();
            out.getFD().sync();
        }
        if (tmp.renameTo(f)) return;
        // rename 失败（极少数文件系统）：退回「删旧 + 复制」，但仍保证 tmp 不残留
        Log.w(TAG, "rename over bank failed, fallback to copy");
        if (f.exists() && !f.delete()) {
            Log.w(TAG, "delete old bank failed");
        }
        try {
            copy(tmp, f);
        } finally {
            //noinspection ResultOfMethodCallIgnored
            tmp.delete();
        }
    }

    private static String readAsset(Context context) {
        try (InputStream is = context.getAssets().open("questions.json")) {
            return readAll(is);
        } catch (Exception e) {
            Log.e(TAG, "read asset failed", e);
            return null;
        }
    }

    private static String readFile(File f) {
        if (f == null || !f.exists()) return null;
        try (FileInputStream is = new FileInputStream(f)) {
            return readAll(is);
        } catch (Exception e) {
            return null;
        }
    }

    private static String readAll(InputStream is) throws Exception {
        StringBuilder sb = new StringBuilder();
        try (BufferedReader r = new BufferedReader(new InputStreamReader(is, StandardCharsets.UTF_8))) {
            String line;
            while ((line = r.readLine()) != null) sb.append(line).append('\n');
        }
        return sb.toString();
    }

    private static boolean isValid(String text) {
        try {
            new JSONObject(text).getJSONArray("questions");
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    private static void copy(File src, File dst) throws Exception {
        try (FileInputStream in = new FileInputStream(src);
             FileOutputStream out = new FileOutputStream(dst)) {
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            out.flush();
            out.getFD().sync();
        }
    }
}
