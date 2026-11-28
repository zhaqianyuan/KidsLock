package com.kidslock.app;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;
import android.util.Log;

import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicLong;

/** 本地日志：答题轮次 + 选中应用的使用会话。所有数据库操作串行执行。 */
public final class LogStore {
    private static final String TAG = "LogStore";
    private static final String DB_NAME = "kidslock_logs.db";
    private static final int DB_VERSION = 3;
    private static final Object LOCK = new Object();
    /** 维护任务（清理）单线程执行，不阻塞主线程（复审 N-31）。 */
    private static final java.util.concurrent.ExecutorService maintenance =
            java.util.concurrent.Executors.newSingleThreadExecutor(r -> {
                Thread t = new Thread(r, "kidslock-log-maintenance");
                t.setDaemon(true);
                return t;
            });
    private static final long CLEANUP_INTERVAL_MS = 60L * 60 * 1000;
    private static volatile long lastCleanupAt;
    /**
     * 所有写操作统一走这个单线程：主线程（生命周期回调）与无障碍回调只入队，
     * 不直接碰 SQLite（复审 N-31 剩余部分）。
     */
    private static final ExecutorService writer =
            Executors.newSingleThreadExecutor(r -> {
                Thread t = new Thread(r, "kidslock-log-writer");
                t.setDaemon(true);
                return t;
            });
    /** 本地生成 app_usage_log / app_usage_title 的 id，保证调用方立刻拿到 id。 */
    private final AtomicLong nextAppLogId = new AtomicLong(0);
    private final AtomicLong nextTitleId = new AtomicLong(0);

    private long nextId(AtomicLong seq, String table) {
        if (seq.get() == 0) {
            synchronized (LOCK) {
                if (seq.get() == 0) {
                    long max = 0;
                    Cursor c = null;
                    try {
                        c = helper.getReadableDatabase().rawQuery(
                                "SELECT IFNULL(MAX(id), 0) FROM " + table, null);
                        if (c.moveToFirst()) max = c.getLong(0);
                    } catch (Exception e) {
                        Log.w(TAG, "max id query failed: " + table, e);
                    } finally {
                        if (c != null) c.close();
                    }
                    seq.set(max + 1);
                }
            }
        }
        return seq.getAndIncrement();
    }

    /** 把写任务丢给单线程队列；DB 异常只记日志。 */
    private void enqueueWrite(Runnable task) {
        try {
            writer.execute(task);
        } catch (Exception e) {
            Log.w(TAG, "enqueue write failed", e);
        }
    }
    private static volatile LogStore instance;

    public static final class AnswerLog {
        public long id;
        public long startedAt;
        public long endedAt;
        public String type;
        public int total;
        public String subjects;
        public int correct;
        public int wrong;
        public int durationSeconds;
        public String result;
    }

    public static final class AppTitle {
        public long id;
        public long logId;
        public String title;
        /** 0=无 1=拦截已弹出 2=命中但未弹出 */
        public int blocked;
        public long startedAt;
        public Long endedAt;
        public int durationSeconds;
    }

    public static final class AppLog {
        public long id;
        public String pkg;
        public String label;
        /** 0=无 1=拦截已弹出 2=命中但未弹出 */
        public int blocked;
        public String title;
        public long openedAt;
        public Long closedAt;
        public int durationSeconds;
        public List<AppTitle> titles = new ArrayList<>();
    }

    private final Helper helper;
    private final Context appContext;

    public static LogStore get(Context context) {
        LogStore local = instance;
        if (local == null) {
            synchronized (LogStore.class) {
                local = instance;
                if (local == null) {
                    local = new LogStore(context.getApplicationContext());
                    instance = local;
                }
            }
        }
        return local;
    }

    private LogStore(Context context) {
        appContext = context;
        helper = new Helper(context);
    }

    public void recordAnswer(long startedAt, long endedAt, String type, int total,
                             Map<String, Integer> subjects, int correct, int wrong,
                             int durationSeconds, String result) {
        if (!new PrefManager(appContext).isLogEnabled()) return;
        try {
            JSONObject subjectJson = new JSONObject();
            if (subjects != null) {
                for (Map.Entry<String, Integer> e : subjects.entrySet()) {
                    subjectJson.put(e.getKey(), e.getValue());
                }
            }
            final ContentValues values = new ContentValues();
            values.put("started_at", startedAt);
            values.put("ended_at", endedAt);
            values.put("type", type == null ? "" : type);
            values.put("total", total);
            values.put("subjects", subjectJson.toString());
            values.put("correct", correct);
            values.put("wrong", wrong);
            values.put("duration_seconds", Math.max(0, durationSeconds));
            values.put("result", result == null ? "" : result);
            enqueueWrite(() -> {
                synchronized (LOCK) {
                    try {
                        helper.getWritableDatabase().insert("answer_log", null, values);
                    } catch (Exception e) {
                        Log.w(TAG, "recordAnswer failed", e);
                    }
                }
            });
            scheduleCleanup();
        } catch (Exception e) {
            Log.w(TAG, "recordAnswer failed", e);
        }
    }

    /** 清理最多每小时一次，且只在后台线程执行（复审 N-31）。 */
    private void scheduleCleanup() {
        long now = System.currentTimeMillis();
        if (now - lastCleanupAt < CLEANUP_INTERVAL_MS) return;
        lastCleanupAt = now;
        try {
            maintenance.execute(() -> {
                try {
                    cleanup(new PrefManager(appContext).getLogRetentionDays());
                } catch (Exception e) {
                    Log.w(TAG, "background cleanup failed", e);
                }
            });
        } catch (Exception e) {
            Log.w(TAG, "schedule cleanup failed", e);
        }
    }

    public long startAppSession(String pkg, String label, String title, long openedAt) {
        if (pkg == null || pkg.trim().isEmpty()) return 0;
        if (!new PrefManager(appContext).isLogEnabled()) return 0;
        final long id = nextId(nextAppLogId, "app_usage_log");
        final ContentValues values = new ContentValues();
        values.put("id", id);
        values.put("pkg", pkg);
        values.put("label", label == null ? "" : label);
        values.put("title", title == null ? "" : title);
        values.put("opened_at", openedAt);
        enqueueWrite(() -> {
            synchronized (LOCK) {
                try {
                    SQLiteDatabase db = helper.getWritableDatabase();
                    closeOpenLocked(db, openedAt);
                    db.insert("app_usage_log", null, values);
                } catch (Exception e) {
                    Log.w(TAG, "startAppSession failed", e);
                }
            }
        });
        scheduleCleanup();
        return id;
    }

    public void updateAppTitle(long id, String title, long at) {
        if (id <= 0) return;
        final String value = title == null ? "" : title.trim();
        enqueueWrite(() -> {
            synchronized (LOCK) {
                try {
                    ContentValues values = new ContentValues();
                    values.put("title", value);
                    helper.getWritableDatabase().update("app_usage_log", values,
                            "id=? AND closed_at IS NULL", new String[]{String.valueOf(id)});
                } catch (Exception e) {
                    Log.w(TAG, "updateAppTitle failed", e);
                }
            }
        });
    }

    public long startTitleSegment(long logId, String title, long startedAt) {
        if (logId <= 0 || title == null || title.trim().isEmpty()) return 0;
        final long id = nextId(nextTitleId, "app_usage_title");
        final ContentValues values = new ContentValues();
        values.put("id", id);
        values.put("log_id", logId);
        values.put("title", title.trim());
        values.put("started_at", startedAt);
        values.put("duration_seconds", 0);
        enqueueWrite(() -> {
            synchronized (LOCK) {
                try {
                    helper.getWritableDatabase().insert("app_usage_title", null, values);
                } catch (Exception e) {
                    Log.w(TAG, "startTitleSegment failed", e);
                }
            }
        });
        return id;
    }

    /** 标记应用使用记录的拦截状态：1=已弹出，2=命中但未弹出。 */
    public void markAppBlocked(long logId, int state) {
        if (logId <= 0) return;
        enqueueWrite(() -> {
            synchronized (LOCK) {
                try {
                    helper.getWritableDatabase().execSQL(
                            "UPDATE app_usage_log SET blocked=? WHERE id=?",
                            new Object[]{state, logId});
                } catch (Exception e) {
                    Log.w(TAG, "markAppBlocked failed", e);
                }
            }
        });
    }

    /** 标记标题段的拦截状态：1=已弹出，2=命中但未弹出。 */
    public void markTitleBlocked(long segmentId, int state) {
        if (segmentId <= 0) return;
        enqueueWrite(() -> {
            synchronized (LOCK) {
                try {
                    helper.getWritableDatabase().execSQL(
                            "UPDATE app_usage_title SET blocked=? WHERE id=?",
                            new Object[]{state, segmentId});
                } catch (Exception e) {
                    Log.w(TAG, "markTitleBlocked failed", e);
                }
            }
        });
    }

    public void closeTitleSegment(long segmentId, long at) {
        if (segmentId <= 0) return;
        enqueueWrite(() -> {
            synchronized (LOCK) {
                try {
                    helper.getWritableDatabase().execSQL(
                            "UPDATE app_usage_title SET ended_at=?, " +
                                    "duration_seconds=MAX(0, (? - started_at) / 1000) " +
                                    "WHERE id=? AND ended_at IS NULL",
                            new Object[]{at, at, segmentId});
                } catch (Exception e) {
                    Log.w(TAG, "closeTitleSegment failed", e);
                }
            }
        });
    }

    public void closeAppSession(long id, String title, long closedAt) {
        enqueueWrite(() -> {
            synchronized (LOCK) {
                try {
                    SQLiteDatabase db = helper.getWritableDatabase();
                    if (id > 0) {
                        closeOneLocked(db, id, title, closedAt);
                    } else {
                        closeOpenLocked(db, closedAt);
                    }
                } catch (Exception e) {
                    Log.w(TAG, "closeAppSession failed", e);
                }
            }
        });
    }

    public void closeAllOpenSessions(long at) {
        enqueueWrite(() -> {
            synchronized (LOCK) {
                try {
                    closeOpenLocked(helper.getWritableDatabase(), at);
                } catch (Exception e) {
                    Log.w(TAG, "closeAllOpenSessions failed", e);
                }
            }
        });
    }

    private void closeOpenLocked(SQLiteDatabase db, long at) {
        db.beginTransaction();
        try {
            db.execSQL("UPDATE app_usage_title SET ended_at=?, " +
                            "duration_seconds=MAX(0, (? - started_at) / 1000) " +
                            "WHERE ended_at IS NULL",
                    new Object[]{at, at});
            ContentValues values = new ContentValues();
            values.put("closed_at", at);
            db.update("app_usage_log", values, "closed_at IS NULL", null);
            db.execSQL("UPDATE app_usage_log SET duration_seconds = " +
                    "MAX(0, (closed_at - opened_at) / 1000) WHERE closed_at IS NOT NULL " +
                    "AND (duration_seconds IS NULL OR duration_seconds < 0)");
            db.setTransactionSuccessful();
        } catch (Exception e) {
            Log.w(TAG, "closeOpenLocked failed", e);
        } finally {
            db.endTransaction();
        }
    }

    private void closeOneLocked(SQLiteDatabase db, long id, String title, long at) {
        db.beginTransaction();
        Cursor c = null;
        try {
            db.execSQL("UPDATE app_usage_title SET ended_at=?, " +
                            "duration_seconds=MAX(0, (? - started_at) / 1000) " +
                            "WHERE log_id=? AND ended_at IS NULL",
                    new Object[]{at, at, id});
            c = db.query("app_usage_log", new String[]{"opened_at", "title"},
                    "id=? AND closed_at IS NULL", new String[]{String.valueOf(id)},
                    null, null, null);
            if (c.moveToFirst()) {
                long openedAt = c.getLong(0);
                String existingTitle = c.getString(1);
                ContentValues values = new ContentValues();
                values.put("closed_at", at);
                values.put("duration_seconds", Math.max(0, (at - openedAt) / 1000));
                if (title != null && !title.trim().isEmpty()) {
                    values.put("title", title.trim());
                } else if (existingTitle == null) {
                    values.put("title", "");
                }
                db.update("app_usage_log", values, "id=?", new String[]{String.valueOf(id)});
            }
            db.setTransactionSuccessful();
        } catch (Exception e) {
            // 标题段关不掉时整体回滚，避免留下「父行已关、子段未关」的半状态（复审 N-62）
            Log.w(TAG, "closeOneLocked failed", e);
        } finally {
            if (c != null) c.close();
            db.endTransaction();
        }
    }

    public int cleanup(int days) {
        synchronized (LOCK) {
            try {
                return cleanupLocked(days);
            } catch (Exception e) {
                Log.w(TAG, "cleanup failed", e);
                return 0;
            }
        }
    }

    private int cleanupLocked(int days) {
        long cutoff = System.currentTimeMillis() - Math.max(1, days) * 24L * 60L * 60L * 1000L;
        SQLiteDatabase db = helper.getWritableDatabase();
        int removed = 0;
        db.beginTransaction();
        try {
            removed = db.delete("answer_log", "started_at < ?",
                    new String[]{String.valueOf(cutoff)});
            removed += db.delete("app_usage_log", "opened_at < ?",
                    new String[]{String.valueOf(cutoff)});
            db.delete("app_usage_title",
                    "log_id NOT IN (SELECT id FROM app_usage_log)", null);
            db.setTransactionSuccessful();
        } catch (Exception e) {
            Log.w(TAG, "cleanup failed", e);
        } finally {
            db.endTransaction();
        }
        return removed;
    }

    public List<AnswerLog> queryAnswers(long from, long to, String type,
                                        int limit, int offset) {
        List<AnswerLog> out = new ArrayList<>();
        synchronized (LOCK) {
            Cursor c = null;
            try {
                StringBuilder where = new StringBuilder("started_at >= ? AND started_at <= ?");
                List<String> args = new ArrayList<>();
                args.add(String.valueOf(from));
                args.add(String.valueOf(to));
                if (type != null && !type.trim().isEmpty()) {
                    where.append(" AND type=?");
                    args.add(type.trim());
                }
                c = helper.getReadableDatabase().rawQuery(
                        "SELECT * FROM answer_log WHERE " + where +
                                " ORDER BY started_at DESC LIMIT " + Math.max(1, limit) +
                                " OFFSET " + Math.max(0, offset),
                        args.toArray(new String[0]));
                while (c.moveToNext()) {
                    AnswerLog row = new AnswerLog();
                    row.id = c.getLong(c.getColumnIndexOrThrow("id"));
                    row.startedAt = c.getLong(c.getColumnIndexOrThrow("started_at"));
                    row.endedAt = c.getLong(c.getColumnIndexOrThrow("ended_at"));
                    row.type = c.getString(c.getColumnIndexOrThrow("type"));
                    row.total = c.getInt(c.getColumnIndexOrThrow("total"));
                    row.subjects = c.getString(c.getColumnIndexOrThrow("subjects"));
                    row.correct = c.getInt(c.getColumnIndexOrThrow("correct"));
                    row.wrong = c.getInt(c.getColumnIndexOrThrow("wrong"));
                    row.durationSeconds = c.getInt(c.getColumnIndexOrThrow("duration_seconds"));
                    row.result = c.getString(c.getColumnIndexOrThrow("result"));
                    out.add(row);
                }
            } catch (Exception e) {
                Log.w(TAG, "queryAnswers failed", e);
            } finally {
                if (c != null) c.close();
            }
        }
        return out;
    }

    public List<AppLog> queryApps(long from, long to, String pkg,
                                  int limit, int offset) {
        List<AppLog> out = new ArrayList<>();
        synchronized (LOCK) {
            Cursor c = null;
            try {
                StringBuilder where = new StringBuilder("opened_at >= ? AND opened_at <= ?");
                List<String> args = new ArrayList<>();
                args.add(String.valueOf(from));
                args.add(String.valueOf(to));
                if (pkg != null && !pkg.trim().isEmpty()) {
                    where.append(" AND pkg=?");
                    args.add(pkg.trim());
                }
                c = helper.getReadableDatabase().rawQuery(
                        "SELECT * FROM app_usage_log WHERE " + where +
                                " ORDER BY opened_at DESC LIMIT " + Math.max(1, limit) +
                                " OFFSET " + Math.max(0, offset),
                        args.toArray(new String[0]));
                while (c.moveToNext()) {
                    AppLog row = new AppLog();
                    row.id = c.getLong(c.getColumnIndexOrThrow("id"));
                    row.pkg = c.getString(c.getColumnIndexOrThrow("pkg"));
                    row.label = c.getString(c.getColumnIndexOrThrow("label"));
                    row.title = c.getString(c.getColumnIndexOrThrow("title"));
                    row.openedAt = c.getLong(c.getColumnIndexOrThrow("opened_at"));
                    int closedIndex = c.getColumnIndexOrThrow("closed_at");
                    row.closedAt = c.isNull(closedIndex) ? null : c.getLong(closedIndex);
                    row.durationSeconds = c.getInt(c.getColumnIndexOrThrow("duration_seconds"));
                    int blockedIndex = c.getColumnIndex("blocked");
                    row.blocked = blockedIndex < 0 ? 0 : c.getInt(blockedIndex);
                    out.add(row);
                }
            } catch (Exception e) {
                Log.w(TAG, "queryApps failed", e);
            } finally {
                if (c != null) c.close();
            }
            // 子表查询必须在同一把锁内完成，否则会与清理/写入交错（复审 N-61）
            attachTitles(out);
        }
        return out;
    }

    private void attachTitles(List<AppLog> rows) {
        if (rows == null || rows.isEmpty()) return;
        StringBuilder ids = new StringBuilder();
        List<String> args = new ArrayList<>();
        for (AppLog row : rows) {
            if (ids.length() > 0) ids.append(",");
            ids.append("?");
            args.add(String.valueOf(row.id));
        }
        Cursor c = null;
        try {
            c = helper.getReadableDatabase().rawQuery(
                    "SELECT id, log_id, title, started_at, ended_at, duration_seconds, blocked " +
                            "FROM app_usage_title WHERE log_id IN (" + ids + ") " +
                            "ORDER BY started_at ASC",
                    args.toArray(new String[0]));
            while (c.moveToNext()) {
                long logId = c.getLong(c.getColumnIndexOrThrow("log_id"));
                AppTitle title = new AppTitle();
                title.id = c.getLong(c.getColumnIndexOrThrow("id"));
                title.logId = logId;
                title.title = c.getString(c.getColumnIndexOrThrow("title"));
                title.startedAt = c.getLong(c.getColumnIndexOrThrow("started_at"));
                int endedIndex = c.getColumnIndexOrThrow("ended_at");
                title.endedAt = c.isNull(endedIndex) ? null : c.getLong(endedIndex);
                title.durationSeconds = c.getInt(c.getColumnIndexOrThrow("duration_seconds"));
                int blockedIndex = c.getColumnIndex("blocked");
                title.blocked = blockedIndex < 0 ? 0 : c.getInt(blockedIndex);
                for (AppLog row : rows) {
                    if (row.id == logId) {
                        row.titles.add(title);
                        break;
                    }
                }
            }
        } catch (Exception e) {
            Log.w(TAG, "attachTitles failed", e);
        } finally {
            if (c != null) c.close();
        }
    }

    public int countAnswers(long from, long to) {
        return countAnswers(from, to, "");
    }

    /** 带题型筛选的统计：与 queryAnswers 使用同一条件，避免分页数对不上（复审 N-21）。 */
    public int countAnswers(long from, long to, String type) {
        synchronized (LOCK) {
            Cursor c = null;
            try {
                StringBuilder where = new StringBuilder("started_at >= ? AND started_at <= ?");
                List<String> args = new ArrayList<>();
                args.add(String.valueOf(from));
                args.add(String.valueOf(to));
                if (type != null && !type.trim().isEmpty()) {
                    where.append(" AND type=?");
                    args.add(type.trim());
                }
                c = helper.getReadableDatabase().rawQuery(
                        "SELECT COUNT(*) FROM answer_log WHERE " + where,
                        args.toArray(new String[0]));
                return c.moveToFirst() ? c.getInt(0) : 0;
            } catch (Exception e) {
                return 0;
            } finally {
                if (c != null) c.close();
            }
        }
    }

    public int countApps(long from, long to) {
        return countApps(from, to, "");
    }

    /** 带应用筛选的统计（复审 N-21）。 */
    public int countApps(long from, long to, String pkg) {
        synchronized (LOCK) {
            Cursor c = null;
            try {
                StringBuilder where = new StringBuilder("opened_at >= ? AND opened_at <= ?");
                List<String> args = new ArrayList<>();
                args.add(String.valueOf(from));
                args.add(String.valueOf(to));
                if (pkg != null && !pkg.trim().isEmpty()) {
                    where.append(" AND pkg=?");
                    args.add(pkg.trim());
                }
                c = helper.getReadableDatabase().rawQuery(
                        "SELECT COUNT(*) FROM app_usage_log WHERE " + where,
                        args.toArray(new String[0]));
                return c.moveToFirst() ? c.getInt(0) : 0;
            } catch (Exception e) {
                return 0;
            } finally {
                if (c != null) c.close();
            }
        }
    }

    private static final class Helper extends SQLiteOpenHelper {
        Helper(Context context) {
            super(context, DB_NAME, null, DB_VERSION);
        }

        @Override
        public void onCreate(SQLiteDatabase db) {
            db.execSQL("CREATE TABLE IF NOT EXISTS answer_log (" +
                    "id INTEGER PRIMARY KEY AUTOINCREMENT," +
                    "started_at INTEGER NOT NULL," +
                    "ended_at INTEGER NOT NULL," +
                    "type TEXT NOT NULL," +
                    "total INTEGER NOT NULL," +
                    "subjects TEXT NOT NULL," +
                    "correct INTEGER NOT NULL," +
                    "wrong INTEGER NOT NULL," +
                    "duration_seconds INTEGER NOT NULL," +
                    "result TEXT NOT NULL)");
            db.execSQL("CREATE INDEX IF NOT EXISTS idx_answer_started ON answer_log(started_at)");
            db.execSQL("CREATE TABLE IF NOT EXISTS app_usage_log (" +
                    "id INTEGER PRIMARY KEY AUTOINCREMENT," +
                    "pkg TEXT NOT NULL," +
                    "label TEXT," +
                    "title TEXT," +
                    "opened_at INTEGER NOT NULL," +
                    "closed_at INTEGER," +
                    "duration_seconds INTEGER," +
                    "blocked INTEGER NOT NULL DEFAULT 0)");
            db.execSQL("CREATE INDEX IF NOT EXISTS idx_app_opened ON app_usage_log(opened_at)");
            db.execSQL("CREATE TABLE IF NOT EXISTS app_usage_title (" +
                    "id INTEGER PRIMARY KEY AUTOINCREMENT," +
                    "log_id INTEGER NOT NULL," +
                    "title TEXT NOT NULL," +
                    "started_at INTEGER NOT NULL," +
                    "ended_at INTEGER," +
                    "duration_seconds INTEGER NOT NULL DEFAULT 0," +
                    "blocked INTEGER NOT NULL DEFAULT 0)");
            db.execSQL("CREATE INDEX IF NOT EXISTS idx_app_title_log ON app_usage_title(log_id)");
            ensureBlockedColumns(db);
        }

        /**
         * 老库补 blocked 列：先用 PRAGMA 判断列是否存在，只跳过「已存在」，
         * 其它失败（磁盘满、库损坏）必须记日志，不能静默让拦截结果退化为 0（复审 N-15）。
         */
        private void ensureBlockedColumns(SQLiteDatabase db) {
            addColumnIfMissing(db, "app_usage_log", "blocked");
            addColumnIfMissing(db, "app_usage_title", "blocked");
        }

        private void addColumnIfMissing(SQLiteDatabase db, String table, String column) {
            if (hasColumn(db, table, column)) return;
            try {
                db.execSQL("ALTER TABLE " + table + " ADD COLUMN " + column
                        + " INTEGER NOT NULL DEFAULT 0");
            } catch (Exception e) {
                Log.e(TAG, "add column " + table + "." + column + " failed", e);
            }
        }

        private boolean hasColumn(SQLiteDatabase db, String table, String column) {
            Cursor c = null;
            try {
                c = db.rawQuery("PRAGMA table_info(" + table + ")", null);
                int nameIndex = c.getColumnIndex("name");
                while (c.moveToNext()) {
                    if (nameIndex >= 0 && column.equals(c.getString(nameIndex))) return true;
                }
            } catch (Exception e) {
                Log.w(TAG, "PRAGMA table_info failed: " + table, e);
            } finally {
                if (c != null) c.close();
            }
            return false;
        }

        @Override
        public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
            // 旧日志不迁移标题分段；新表单独创建，旧会话仍显示原 title。
            db.execSQL("CREATE TABLE IF NOT EXISTS app_usage_title (" +
                    "id INTEGER PRIMARY KEY AUTOINCREMENT," +
                    "log_id INTEGER NOT NULL," +
                    "title TEXT NOT NULL," +
                    "started_at INTEGER NOT NULL," +
                    "ended_at INTEGER," +
                    "duration_seconds INTEGER NOT NULL DEFAULT 0," +
                    "blocked INTEGER NOT NULL DEFAULT 0)");
            db.execSQL("CREATE INDEX IF NOT EXISTS idx_app_title_log ON app_usage_title(log_id)");
            // 历史库可能缺这两个索引：升级时补齐，不能只在 onCreate 建（复审 R-16）
            db.execSQL("CREATE INDEX IF NOT EXISTS idx_answer_started ON answer_log(started_at)");
            db.execSQL("CREATE INDEX IF NOT EXISTS idx_app_opened ON app_usage_log(opened_at)");
            ensureBlockedColumns(db);
        }
    }
}
