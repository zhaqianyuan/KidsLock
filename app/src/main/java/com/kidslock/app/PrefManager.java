package com.kidslock.app;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.util.Log;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.SystemClock;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * SharedPreferences 封装：管理所有持久化设置和状态。
 * 状态在重启后仍然保留，保证锁屏不会被绕过。
 *
 * 改造新增：运行模式(CHILD/PARENT)、年级、教材版、出题间隔、知识点掌握度。
 */
public class PrefManager {

    public static final String MODE_CHILD = "CHILD";
    public static final String MODE_PARENT = "PARENT";
    public static final String MODE_SCHEDULE = "SCHEDULE";
    /** 桌面应用筛选/顺序变化（仅应用内广播，KidsHomeActivity 收到后重建桌面）。 */
    public static final String ACTION_DESKTOP_APPS_CHANGED =
            "com.kidslock.app.action.DESKTOP_APPS_CHANGED";
    private static final String KEY_SCHEDULE_JSON = "schedule_json";
    private static final String KEY_SCHEDULE_DEFAULT = "schedule_default";
    /** 上一次日程有效模式，用于识别家长→孩子时段切换。 */
    private static final String KEY_LAST_SCHEDULE_EFFECTIVE_MODE = "last_schedule_effective_mode";

    private static final String PREF_NAME = "kids_lock_prefs";
    private static final String DIRECT_BOOT_PREF = "kids_lock_directboot";
    private final SharedPreferences prefs;
    private final Context appContext;
    private String scheduleCacheJson;
    private String scheduleCacheDay;
    private int scheduleCacheMinute = -1;
    private String scheduleCacheMode = MODE_PARENT;
    /**
     * 每日统计的读改写必须互斥（P-21）：PrefManager 有多个实例
     * （Activity / 各 Service / Web 服务各 new 一个），因此用静态锁。
     */
    private static final Object DAILY_LOCK = new Object();
    /** 计时状态（开始/停止/暂停/恢复）读改写必须原子（复审 N-12）。 */
    private static final Object TIMER_LOCK = new Object();
    /** 学科/版本范围 JSON 的读改写必须原子，否则 TV 与网页同时保存会互相覆盖（复审 N-63）。 */
    private static final Object SCOPE_LOCK = new Object();
    private static final String TAG = "PrefManager";

    // Keys
    private static final String KEY_AUTO_START = "auto_start";
    private static final String KEY_INTERVAL_MIN = "interval_min";
    /** 间隔锁屏模式：all=全局开，off=全局关，whitelist=白名单内不锁。 */
    private static final String KEY_INTERVAL_LOCK_MODE = "interval_lock_mode";
    /** 白名单应用：仅 whitelist 模式生效。 */
    private static final String KEY_INTERVAL_WHITELIST = "interval_lock_whitelist";
    private static final String KEY_UNLOCK_COUNT = "unlock_count";
    private static final String KEY_QUIZ_ORIENTATION = "quiz_orientation";

    public static final String QUIZ_ORIENTATION_AUTO = "auto";
    public static final String QUIZ_ORIENTATION_LANDSCAPE = "landscape";
    public static final String QUIZ_ORIENTATION_PORTRAIT = "portrait";
    private static final String KEY_IS_LOCKED = "is_locked";
    private static final String KEY_TIMER_ACTIVE = "timer_active";
    private static final String KEY_TIMER_END_TIME = "timer_end_time";
    private static final String KEY_TIMER_PAUSE_AT = "timer_pause_at";
    /** 与 wall clock 并行的单调时钟基准：改系统时间不会延长观看时长。 */
    private static final String KEY_TIMER_END_ELAPSED = "timer_end_elapsed";
    private static final String KEY_TIMER_PAUSE_ELAPSED = "timer_pause_at_elapsed";
    /** 计时暂停原因：practice=主动答题，prompt=家长留言/受限提示页。 */
    private static final String KEY_TIMER_PAUSE_REASON = "timer_pause_reason";
    public static final String PAUSE_REASON_PRACTICE = "practice";
    public static final String PAUSE_REASON_PROMPT = "prompt";
    /** 后台服务心跳（毫秒时间戳），供看门狗判断服务是否已被系统清理。 */
    private static final String KEY_LAST_HEARTBEAT = "last_heartbeat";
    /** 最近一次收到开机广播的时间（毫秒时间戳），用于设置页诊断。 */
    private static final String KEY_LAST_BOOT_AT = "last_boot_at";
    /** 开机广播累计次数。 */
    private static final String KEY_BOOT_COUNT = "boot_count";
    /** 最近一次触发锁屏的时间与界面呈现方式（overlay/activity/notification）。 */
    private static final String KEY_LAST_LOCK_AT = "last_lock_at";
    private static final String KEY_LAST_LOCK_SURFACE = "last_lock_surface";
    /** 本次锁屏是否真的把界面显示出来了（用于区分「以为弹了」和「实际没弹」）。 */
    private static final String KEY_LAST_LOCK_SHOWN = "last_lock_shown";
    /** 最近一次锁屏失败原因，例如 overlay_denied。 */
    private static final String KEY_LAST_LOCK_ERROR = "last_lock_error";
    /** 最近一次 Web 远程重启请求（审计）。 */
    private static final String KEY_LAST_REBOOT_REQUEST_AT = "last_reboot_request_at";
    private static final String KEY_LAST_REBOOT_SOURCE = "last_reboot_source";
    private static final String KEY_LAST_REBOOT_RESULT = "last_reboot_result";
    private static final String KEY_LAST_REBOOT_ERROR = "last_reboot_error";
    /** 开机自启测试：标记待验证时间 / 验证通过时间。 */
    private static final String KEY_BOOT_TEST_PENDING_AT = "boot_test_pending_at";
    private static final String KEY_BOOT_TEST_OK_AT = "boot_test_ok_at";
    private static final String KEY_PARENT_PIN = "parent_pin";
    private static final String KEY_PIN_FAIL_COUNT = "pin_fail_count";
    private static final String KEY_PIN_LOCK_UNTIL = "pin_lock_until";
    private static final String KEY_MODE = "mode";
    private static final String KEY_UNINSTALL_BLOCK = "uninstall_block";
    private static final String KEY_GRADE = "grade";
    private static final String KEY_MASTERY = "mastery_json";
    private static final String KEY_ONLINE = "online_enabled";
    private static final String KEY_SERVER_URL = "server_url";
    private static final String KEY_CHILD_ID = "child_id";
    private static final String KEY_WRONG_ADVANCE = "wrong_advance";
    private static final String KEY_WRONG_DELAY_SEC = "wrong_delay_sec";
    /** 出题范围：{"subjects":["语文",...],"editions":{"语文":"人教版","英语":""}}；"" = 任意版本 */
    private static final String KEY_SUBJECT_SCOPE = "subject_scope";
    /** 桌面模式应用列表筛选：JSON 数组存包名；不存在表示「未配置 = 全部显示」。 */
    private static final String KEY_APP_FILTER = "app_filter";
    private static final String KEY_CUSTOM_HOME = "custom_home_pkg";
    private static final String KEY_APP_BLOCK_ENABLED = "app_block_enabled";
    private static final String KEY_TITLE_BLOCK_ENABLED = "title_block_enabled";
    private static final String KEY_TITLE_BLOCK_KEYWORDS = "title_block_keywords";
    private static final String KEY_TITLE_BLOCK_APPS = "title_block_apps";
    private static final String KEY_BLOCKED_APPS = "blocked_apps";
    private static final String KEY_NOW_PLAYING_PACKAGE = "now_playing_package";
    private static final String KEY_NOW_PLAYING_TITLE = "now_playing_title";
    private static final String KEY_NOW_PLAYING_ARTIST = "now_playing_artist";
    private static final String KEY_NOW_PLAYING_AT = "now_playing_at";
    private static final String KEY_UI_TITLE = "ui_title";
    private static final String KEY_UI_TITLE_PACKAGE = "ui_title_package";
    private static final String KEY_UI_TITLE_AT = "ui_title_at";
    /** 桌面模式应用顺序：JSON 数组存包名（自定义排序，未列出的排后面）。 */
    private static final String KEY_APP_ORDER = "app_order";

    /** 每日自由观看总时长限制（0 分钟 = 关闭）。 */
    private static final String KEY_DAILY_LIMIT_ENABLED = "daily_limit_enabled";
    private static final String KEY_DAILY_LIMIT_MINUTES = "daily_limit_minutes";
    private static final String KEY_CHALLENGE_ENABLED = "challenge_enabled";
    private static final String KEY_CHALLENGE_QUESTIONS = "challenge_questions";
    private static final String KEY_CHALLENGE_MAX_WRONG = "challenge_max_wrong";
    /** 是否限制每日发放奖励的挑战成功次数（默认关闭，关闭=不限制）。 */
    private static final String KEY_CHALLENGE_REWARD_LIMIT_ENABLED = "challenge_reward_limit_enabled";
    /** 每日奖励次数上限（1~20）。 */
    private static final String KEY_CHALLENGE_REWARD_LIMIT = "challenge_reward_limit";
    /** D-42：出题范围是否包含待复核题（默认 false=排除）。 */
    private static final String KEY_INCLUDE_REVIEW_PENDING = "include_review_pending";
    /** 上次提示「无障碍未开启」的时间（6 小时内不重复打扰）。 */
    private static final String KEY_A11Y_PROMPT_AT = "a11y_prompt_at";
    /** 今日已发放奖励的次数（= 金星/皇冠里的皇冠数）。 */
    private static final String KEY_DAILY_CHALLENGE_REWARDS = "daily_challenge_rewards";
    /** 今日挑战成功总次数（皇冠 + 星星）。 */
    private static final String KEY_DAILY_CHALLENGE_SUCCESS = "daily_challenge_success";
    /** 集章期：day / week / month（只影响徽章统计，不影响每日奖励次数）。 */
    private static final String KEY_BADGE_PERIOD = "badge_period";
    /** 按日历史：{"yyyy-MM-dd": [当日奖励数, 当日成功数]}，保留最近 62 天。 */
    private static final String KEY_BADGE_HISTORY = "badge_history";
    /** 是否在答题界面显示徽章（只影响显示，不影响统计）。 */
    private static final String KEY_BADGE_VISIBLE = "challenge_badge_visible";
    private static final String KEY_REWARD_MINUTES = "reward_minutes";
    /** 旧版结束时刻键：只用于一次性迁移。 */
    private static final String KEY_REWARD_END_TIME = "reward_end_time";
    private static final String KEY_REWARD_END_ELAPSED = "reward_end_elapsed";
    /** D-43：奖励改为「剩余毫秒」，只在观看时扣减，关机不扣，跨天清零。 */
    private static final String KEY_REWARD_REMAINING_MS = "reward_remaining_ms";
    /** 上次扣减时的开机时长；间隔过大说明服务刚启动/刚恢复，只重建基准。 */
    private static final String KEY_REWARD_LAST_TICK = "reward_last_tick";
    private static final long MAX_REWARD_TICK_GAP_MS = 5_000L;
    private static final String KEY_DAILY_LIMIT_ROUNDS = "daily_limit_rounds";
    private static final String KEY_DAILY_CHALLENGE_ROUNDS = "daily_challenge_rounds";
    private static final String KEY_DAILY_REWARD_SECONDS = "daily_reward_seconds";
    /** 旧版奖励累计值的一次性迁移标记（P-38）。 */
    private static final String KEY_REWARD_TOTAL_MIGRATED = "daily_reward_migrated";
    /** 最近一次提示的呈现方式与失败原因（与锁屏类的 lastLockSurface 对齐）。 */
    /** 服务启动/最后活动快照：用于核对「关机前后今日已用时长」。 */
    private static final String KEY_SERVICE_START_AT = "service_start_at";
    private static final String KEY_SERVICE_START_USED = "service_start_used_seconds";
    private static final String KEY_SERVICE_LAST_ALIVE_AT = "service_last_alive_at";
    private static final String KEY_SERVICE_LAST_ALIVE_USED = "service_last_alive_used_seconds";
    private static final String KEY_LAST_PROMPT_SURFACE = "last_prompt_surface";
    private static final String KEY_LAST_PROMPT_ERROR = "last_prompt_error";
    private static final String KEY_DAILY_DATE = "daily_date";
    /** 用于每日限制判断的已用秒数；家长解锁会清零。 */
    private static final String KEY_DAILY_WATCH_SECONDS = "daily_watch_seconds";
    /** 今日实际自由观看总秒数；只在次日清零，家长解锁不清零。 */
    private static final String KEY_DAILY_TOTAL_SECONDS = "daily_total_seconds";
    /** 单次观看增量上限：防止时钟跳变/服务重启把 epoch 秒写入统计。 */
    private static final long MAX_WATCH_DELTA_SECONDS = 300L;
    /** 今日数据的合理上限：超过 7 天视为历史脏数据，启动时清理。 */
    private static final long MAX_REASONABLE_DAILY_SECONDS = 7L * 24 * 3600;
    private static final String KEY_DAILY_LOCK_ROUNDS = "daily_lock_rounds";
    private static final String KEY_DAILY_PRACTICE_ROUNDS = "daily_practice_rounds";
    private static final String KEY_DAILY_ANSWERED = "daily_answered";
    private static final String KEY_DAILY_CORRECT = "daily_correct";
    private static final String KEY_DAILY_WRONG = "daily_wrong";
    /** 当前前台应用（无障碍服务写入），用于排除桌面时间。 */
    private static final String KEY_FOREGROUND_PACKAGE = "foreground_package";
    private static final String KEY_FOREGROUND_CLASS = "foreground_class";
    /** 设置页是否在前台，用于排除设置页时间。 */
    private static final String KEY_SETTINGS_VISIBLE = "settings_visible";
    /** 学科配额轮换偏移：题数少于学科数时，每轮轮换学科顺序。 */
    private static final String KEY_SUBJECT_ROTATION_OFFSET = "subject_rotation_offset";
    /** 最近一次取题结果：online_ok / online_empty_local / online_error_local / local_empty / local_ok。 */
    private static final String KEY_LAST_FETCH_RESULT = "last_fetch_result";
    private static final String KEY_LAST_FETCH_AT = "last_fetch_at";
    /** 上次执行「开机自动锁屏」的 boot count，避免无障碍服务重绑时重复锁屏。 */
    private static final String KEY_LAST_AUTOSTART_BOOT = "last_autostart_boot_count";
    /** Web 远程管理：默认关闭，默认端口 8080。 */
    private static final String KEY_DEVICE_ID = "device_id";
    private static final String KEY_WEB_REFRESH_TOKEN = "web_refresh_token";
    private static final String KEY_WEB_REFRESH_TOKEN_PREV = "web_refresh_token_prev";
    private static final String KEY_WEB_REFRESH_TOKEN_ROTATED_AT = "web_refresh_token_rotated_at";
    private static final long WEB_REFRESH_ROTATE_MS = 30L * 24 * 60 * 60 * 1000;
    private static final long WEB_REFRESH_GRACE_MS = 10L * 60 * 1000;
    private static final String KEY_LOG_ENABLED = "log_enabled";
    private static final String KEY_LOG_RETENTION_DAYS = "log_retention_days";
    private static final String KEY_LOGGED_APPS = "logged_apps";
    private static final String KEY_WEB_REMOTE_ENABLED = "web_remote_enabled";
    private static final String KEY_WEB_REMOTE_PORT = "web_remote_port";
    private static final int DEFAULT_WEB_PORT = 8080;

    // Defaults
    private static final boolean DEFAULT_AUTO_START = true;
    private static final int DEFAULT_INTERVAL_MIN = 10;
    private static final int DEFAULT_UNLOCK_COUNT = 3;
    private static final int DEFAULT_WRONG_DELAY_SEC = 3;
    private static final String DEFAULT_PARENT_PIN = "1234";
    private static final int DEFAULT_GRADE = 5;
    private static final int MAX_PIN_FAILS = 5;
    private static final long PIN_LOCKOUT_MS = 30_000;

    public PrefManager(Context context) {
        appContext = context.getApplicationContext();
        prefs = appContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE);
        sanitizeDailyTotals();
    }

    // --- Auto Start ---
    public boolean isAutoStart() {
        return prefs.getBoolean(KEY_AUTO_START, DEFAULT_AUTO_START);
    }

    public void setAutoStart(boolean enabled) {
        prefs.edit().putBoolean(KEY_AUTO_START, enabled).apply();
    }

    // --- Mode ---
    public String getMode() {
        return prefs.getString(KEY_MODE, MODE_CHILD);
    }

    public void setMode(String mode) {
        if (!MODE_CHILD.equals(mode) && !MODE_PARENT.equals(mode)
                && !MODE_SCHEDULE.equals(mode)) {
            mode = MODE_CHILD;
        }
        String previousEffective = getEffectiveMode();
        prefs.edit()
                .putString(KEY_LAST_SCHEDULE_EFFECTIVE_MODE, previousEffective)
                .putString(KEY_MODE, mode)
                .apply();
        clearScheduleCache();
    }

    /** 明确选择的模式；SCHEDULE 表示按日程计算。 */
    public boolean isScheduleMode() {
        return MODE_SCHEDULE.equals(getMode());
    }

    /** 当前有效模式：日程模式下按当前时间计算。 */
    public String getEffectiveMode() {
        return getEffectiveMode(System.currentTimeMillis());
    }

    public String getEffectiveMode(long nowMillis) {
        String stored = getMode();
        if (!MODE_SCHEDULE.equals(stored)) return stored;
        String json = getScheduleJson();
        java.util.Calendar cal = java.util.Calendar.getInstance();
        cal.setTimeInMillis(nowMillis);
        int day = cal.get(java.util.Calendar.DAY_OF_WEEK);
        int minute = cal.get(java.util.Calendar.HOUR_OF_DAY) * 60
                + cal.get(java.util.Calendar.MINUTE);
        String key = dayKey(day);
        if (json.equals(scheduleCacheJson) && minute == scheduleCacheMinute
                && key.equals(scheduleCacheDay)) {
            return scheduleCacheMode;
        }
        String mode = evaluateSchedule(json, key, minute);
        scheduleCacheJson = json;
        scheduleCacheDay = key;
        scheduleCacheMinute = minute;
        scheduleCacheMode = mode;
        return mode;
    }

    private String evaluateSchedule(String json, String key, int minute) {
        String fallback = getScheduleDefaultMode();
        try {
            JSONObject root = new JSONObject(json == null || json.isEmpty() ? "{}" : json);
            JSONObject days = root.optJSONObject("days");
            JSONArray ranges = days == null ? null : days.optJSONArray(key);
            if (ranges != null) {
                for (int i = 0; i < ranges.length(); i++) {
                    JSONObject r = ranges.optJSONObject(i);
                    if (r == null) continue;
                    int start = parseMinute(r.optString("start", ""));
                    int end = parseMinute(r.optString("end", ""));
                    if (start < 0 || end <= start) continue;
                    if (minute >= start && minute < end) {
                        String mode = r.optString("mode", MODE_CHILD);
                        return MODE_PARENT.equals(mode) ? MODE_PARENT : MODE_CHILD;
                    }
                }
            }
        } catch (Exception ignore) {
        }
        return fallback;
    }

    private static int parseMinute(String value) {
        try {
            String[] parts = value.trim().split(":");
            if (parts.length != 2) return -1;
            int h = Integer.parseInt(parts[0]);
            int m = Integer.parseInt(parts[1]);
            if (h < 0 || h > 24 || m < 0 || m > 59) return -1;
            return h * 60 + m;
        } catch (Exception e) {
            return -1;
        }
    }

    private static String dayKey(int dayOfWeek) {
        switch (dayOfWeek) {
            case java.util.Calendar.MONDAY: return "mon";
            case java.util.Calendar.TUESDAY: return "tue";
            case java.util.Calendar.WEDNESDAY: return "wed";
            case java.util.Calendar.THURSDAY: return "thu";
            case java.util.Calendar.FRIDAY: return "fri";
            case java.util.Calendar.SATURDAY: return "sat";
            default: return "sun";
        }
    }

    public String getScheduleJson() {
        return prefs.getString(KEY_SCHEDULE_JSON, "{}");
    }

    public void setScheduleJson(String json) {
        prefs.edit().putString(KEY_SCHEDULE_JSON,
                json == null || json.isEmpty() ? "{}" : json).apply();
        clearScheduleCache();
    }

    public String getScheduleDefaultMode() {
        String value = prefs.getString(KEY_SCHEDULE_DEFAULT, MODE_PARENT);
        return MODE_CHILD.equals(value) ? MODE_CHILD : MODE_PARENT;
    }

    public void setScheduleDefaultMode(String mode) {
        prefs.edit().putString(KEY_SCHEDULE_DEFAULT,
                MODE_CHILD.equals(mode) ? MODE_CHILD : MODE_PARENT).apply();
        clearScheduleCache();
    }

    public String getLastScheduleEffectiveMode() {
        return prefs.getString(KEY_LAST_SCHEDULE_EFFECTIVE_MODE, "");
    }

    public void setLastScheduleEffectiveMode(String mode) {
        if (MODE_CHILD.equals(mode) || MODE_PARENT.equals(mode)) {
            prefs.edit().putString(KEY_LAST_SCHEDULE_EFFECTIVE_MODE, mode).apply();
        }
    }

    private void clearScheduleCache() {
        scheduleCacheJson = null;
        scheduleCacheDay = null;
        scheduleCacheMinute = -1;
        scheduleCacheMode = MODE_PARENT;
    }

    /** 当前星期对应的日程 key：mon…sun。 */
    public String currentScheduleDayKey() {
        return dayKey(java.util.Calendar.getInstance().get(java.util.Calendar.DAY_OF_WEEK));
    }

    /**
     * 取当前日的独立覆盖；没有配置或 inherit=true 时返回 null，表示用全局设置。
     */
    private JSONObject scheduleOverride(String section) {
        try {
            JSONObject root = new JSONObject(getScheduleJson());
            JSONObject overrides = root.optJSONObject("overrides");
            if (overrides == null) return null;
            JSONObject day = overrides.optJSONObject(currentScheduleDayKey());
            if (day == null) return null;
            JSONObject value = day.optJSONObject(section);
            if (value == null || value.optBoolean("inherit", false)) return null;
            return value;
        } catch (Exception ignore) {
            return null;
        }
    }

    private int clampDailyMinutes(int minutes) {
        return Math.min(1439, Math.max(0, minutes));
    }

    /** 当前日生效的每日限时开关；无独立覆盖时沿用全局。 */
    public boolean isDailyLimitEnabledToday() {
        JSONObject o = scheduleOverride("daily");
        if (o == null) return isDailyLimitEnabled();
        return o.optBoolean("enabled", false)
                && clampDailyMinutes(o.optInt("minutes", getDailyLimitMinutes())) > 0;
    }

    /** 当前日生效的每日限时分钟数。 */
    public int getDailyLimitMinutesToday() {
        JSONObject o = scheduleOverride("daily");
        return o == null ? getDailyLimitMinutes()
                : clampDailyMinutes(o.optInt("minutes", getDailyLimitMinutes()));
    }

    /** 当前日生效的答题挑战开关。 */
    public boolean isChallengeEnabledToday() {
        JSONObject o = scheduleOverride("challenge");
        return o == null ? isChallengeEnabled() : o.optBoolean("enabled", false);
    }

    /** 当前日生效的挑战题数。 */
    public int getChallengeQuestionsToday() {
        JSONObject o = scheduleOverride("challenge");
        int value = o == null ? getChallengeQuestions()
                : Math.min(100, Math.max(1, o.optInt("questions", getChallengeQuestions())));
        return value;
    }

    /** 当前日生效的允许错题数。 */
    public int getChallengeMaxWrongToday() {
        JSONObject o = scheduleOverride("challenge");
        int questions = getChallengeQuestionsToday();
        int value = o == null ? getChallengeMaxWrong()
                : Math.max(0, Math.min(50, o.optInt("maxWrong", getChallengeMaxWrong())));
        return Math.min(Math.max(0, questions - 1), value);
    }

    /** 当前日生效的每日奖励次数开关。 */
    public boolean isChallengeRewardLimitEnabledToday() {
        JSONObject o = scheduleOverride("challenge");
        return o == null ? isChallengeRewardLimitEnabled()
                : o.optBoolean("rewardLimitEnabled", false);
    }

    /** 当前日是否有独立的每日限时覆盖。 */
    public boolean hasDailyLimitOverrideToday() {
        return scheduleOverride("daily") != null;
    }

    /** 当前日是否有独立的答题挑战覆盖。 */
    public boolean hasChallengeOverrideToday() {
        return scheduleOverride("challenge") != null;
    }

    /** 当前日生效的每日奖励时长（分钟）。 */
    public int getRewardMinutesToday() {
        JSONObject o = scheduleOverride("challenge");
        if (o == null || !o.has("rewardMinutes")) return getRewardMinutes();
        return Math.min(1439, Math.max(1, o.optInt("rewardMinutes", getRewardMinutes())));
    }

    /** 当前日生效的每日奖励次数。 */
    public int getChallengeRewardLimitToday() {
        JSONObject o = scheduleOverride("challenge");
        return o == null ? getChallengeRewardLimit()
                : Math.min(20, Math.max(1, o.optInt("rewardLimit", getChallengeRewardLimit())));
    }

    public boolean isChildMode() {
        return MODE_CHILD.equals(getEffectiveMode());
    }

    public boolean isParentMode() {
        return MODE_PARENT.equals(getEffectiveMode());
    }

    // --- 防卸载（仅设备所有者时可生效）---
    public boolean isUninstallBlocked() {
        return prefs.getBoolean(KEY_UNINSTALL_BLOCK, false);
    }

    public void setUninstallBlocked(boolean blocked) {
        prefs.edit().putBoolean(KEY_UNINSTALL_BLOCK, blocked).apply();
    }

    // --- Grade / Edition ---
    public int getGrade() {
        return prefs.getInt(KEY_GRADE, DEFAULT_GRADE);
    }

    public void setGrade(int grade) {
        prefs.edit().putInt(KEY_GRADE, grade).apply();
    }

    // --- 出题范围（学科多选 + 每学科版本）---

    private JSONObject getSubjectScope() {
        try {
            return new JSONObject(prefs.getString(KEY_SUBJECT_SCOPE, "{}"));
        } catch (Exception e) {
            return new JSONObject();
        }
    }

    /**
     * 已选学科（按存储顺序）。未配置过时返回 allSubjects（默认全选）；
     * 只保留当前年级确实存在的学科。
     */
    public List<String> getSelectedSubjects(List<String> allSubjects) {
        List<String> out = new ArrayList<>();
        JSONArray arr = getSubjectScope().optJSONArray("subjects");
        if (arr == null || arr.length() == 0) {
            out.addAll(allSubjects);
            return out;
        }
        for (int i = 0; i < arr.length(); i++) {
            String s = arr.optString(i, "");
            if (!s.isEmpty() && !out.contains(s) && allSubjects.contains(s)) out.add(s);
        }
        return out;
    }

    public boolean isSubjectSelected(String subject) {
        JSONArray arr = getSubjectScope().optJSONArray("subjects");
        if (arr == null || arr.length() == 0) return true; // 默认全选
        for (int i = 0; i < arr.length(); i++) {
            if (subject.equals(arr.optString(i))) return true;
        }
        return false;
    }

    /** 勾选/取消某学科；至少保留一个。allSubjects 用于展开"默认全选"。 */
    public void setSubjectSelected(String subject, boolean selected, List<String> allSubjects) {
        List<String> cur = getSelectedSubjects(allSubjects);
        if (selected) {
            if (!cur.contains(subject)) cur.add(subject);
        } else {
            cur.remove(subject);
        }
        if (cur.isEmpty()) return;
        JSONObject scope = getSubjectScope();
        try {
            JSONArray arr = new JSONArray();
            for (String s : cur) arr.put(s);
            scope.put("subjects", arr);
            prefs.edit().putString(KEY_SUBJECT_SCOPE, scope.toString()).apply();
        } catch (Exception ignore) {
        }
    }

    /** 一次性写入最终学科选择（Web 保存用），避免逐个修改产生中间空列表。 */
    public void setSelectedSubjects(List<String> selected, List<String> allSubjects) {
        synchronized (SCOPE_LOCK) {
            setSelectedSubjectsLocked(selected, allSubjects);
        }
    }

    private void setSelectedSubjectsLocked(List<String> selected, List<String> allSubjects) {
        List<String> clean = new ArrayList<>();
        if (selected != null && allSubjects != null) {
            for (String s : selected) {
                if (s != null && allSubjects.contains(s) && !clean.contains(s)) clean.add(s);
            }
        }
        if (clean.isEmpty() && allSubjects != null && !allSubjects.isEmpty()) {
            clean.add(allSubjects.get(0));
        }
        JSONObject scope = getSubjectScope();
        try {
            JSONArray arr = new JSONArray();
            for (String s : clean) arr.put(s);
            scope.put("subjects", arr);
            prefs.edit().putString(KEY_SUBJECT_SCOPE, scope.toString()).apply();
        } catch (Exception ignore) {
        }
    }

    /** 某学科的出题版本；"" 表示任意版本。 */
    public String getEditionForSubject(String subject) {
        JSONObject editions = getSubjectScope().optJSONObject("editions");
        return editions == null ? "" : editions.optString(subject, "");
    }

    public void setSubjectEdition(String subject, String edition) {
        synchronized (SCOPE_LOCK) {
            setSubjectEditionLocked(subject, edition);
        }
    }

    private void setSubjectEditionLocked(String subject, String edition) {
        JSONObject scope = getSubjectScope();
        try {
            JSONObject editions = scope.optJSONObject("editions");
            if (editions == null) {
                editions = new JSONObject();
                scope.put("editions", editions);
            }
            if (edition == null || edition.isEmpty()) {
                editions.remove(subject);
            } else {
                editions.put(subject, edition);
            }
            prefs.edit().putString(KEY_SUBJECT_SCOPE, scope.toString()).apply();
        } catch (Exception ignore) {
        }
    }

    /** 学科 -> 版本 映射（"" 表示任意），供题库筛选使用。 */
    public Map<String, String> getEditionScope(List<String> subjects) {
        Map<String, String> map = new HashMap<>();
        for (String s : subjects) map.put(s, getEditionForSubject(s));
        return map;
    }

    /**
     * 年级切换后规范化学科/版本：
     * - 已选学科只保留新年级存在的；若为空则默认全选新年级学科
     * - 版本不在新年级列表中的清空为“任意版本”
     * - 删除不在新年级/未选学科上的版本记录
     */
    public void normalizeScopeForGrade(List<String> allSubjects,
                                       Map<String, List<String>> validEditions) {
        synchronized (SCOPE_LOCK) {
            normalizeScopeForGradeLocked(allSubjects, validEditions);
        }
    }

    private void normalizeScopeForGradeLocked(List<String> allSubjects,
                                              Map<String, List<String>> validEditions) {
        if (allSubjects == null || allSubjects.isEmpty()) return;
        List<String> selected = getSelectedSubjects(allSubjects);
        if (selected.isEmpty()) selected = new ArrayList<>(allSubjects);
        try {
            JSONObject scope = getSubjectScope();
            JSONArray arr = new JSONArray();
            for (String s : selected) arr.put(s);
            scope.put("subjects", arr);

            JSONObject kept = new JSONObject();
            JSONObject editions = scope.optJSONObject("editions");
            if (editions != null) {
                for (String subject : selected) {
                    String edition = editions.optString(subject, "");
                    List<String> valid = validEditions == null ? null : validEditions.get(subject);
                    if (!edition.isEmpty() && valid != null && valid.contains(edition)) {
                        kept.put(subject, edition);
                    }
                }
            }
            scope.put("editions", kept);
            prefs.edit().putString(KEY_SUBJECT_SCOPE, scope.toString()).apply();
        } catch (Exception ignore) {
        }
    }

    /** 出题范围是否包含待复核题（D-42，默认 false：排除待复核题）。 */
    public boolean isIncludeReviewPending() {
        return prefs.getBoolean(KEY_INCLUDE_REVIEW_PENDING, false);
    }

    public void setIncludeReviewPending(boolean include) {
        prefs.edit().putBoolean(KEY_INCLUDE_REVIEW_PENDING, include).apply();
    }

    public long getA11yPromptAt() {
        return prefs.getLong(KEY_A11Y_PROMPT_AT, 0L);
    }

    public void setA11yPromptAt(long at) {
        prefs.edit().putLong(KEY_A11Y_PROMPT_AT, at).apply();
    }

    // --- 在线题库（NAS 后台）---
    /** 是否启用联网拉题（关闭则用内置题库）。 */
    public boolean isOnline() {
        return prefs.getBoolean(KEY_ONLINE, false);
    }

    public void setOnline(boolean enabled) {
        prefs.edit().putBoolean(KEY_ONLINE, enabled).apply();
    }

    /** NAS 后台地址，如 http://192.168.1.10:8000（可为空=未配置）。 */
    public String getServerUrl() {
        return prefs.getString(KEY_SERVER_URL, "");
    }

    public void setServerUrl(String url) {
        prefs.edit().putString(KEY_SERVER_URL, url == null ? "" : url).apply();
    }

    /** 孩子ID（后台 /api/next 用；后台会在缺失时自动创建）。 */
    public String getChildId() {
        return prefs.getString(KEY_CHILD_ID, "");
    }

    public void setChildId(String childId) {
        prefs.edit().putString(KEY_CHILD_ID, childId == null ? "" : childId).apply();
    }

    // --- Interval (自由观看窗口，分钟) ---
    /** 出题间隔：分钟，范围 1~120。 */
    public int getIntervalMinutes() {
        int v = prefs.getInt(KEY_INTERVAL_MIN, DEFAULT_INTERVAL_MIN);
        return Math.min(120, Math.max(1, v));
    }

    public static final String INTERVAL_MODE_ALL = "all";
    public static final String INTERVAL_MODE_OFF = "off";
    public static final String INTERVAL_MODE_WHITELIST = "whitelist";

    public String getIntervalLockMode() {
        String value = prefs.getString(KEY_INTERVAL_LOCK_MODE, INTERVAL_MODE_ALL);
        if (INTERVAL_MODE_OFF.equals(value) || INTERVAL_MODE_WHITELIST.equals(value)) {
            return value;
        }
        return INTERVAL_MODE_ALL;
    }

    public void setIntervalLockMode(String mode) {
        if (!INTERVAL_MODE_OFF.equals(mode) && !INTERVAL_MODE_WHITELIST.equals(mode)) {
            mode = INTERVAL_MODE_ALL;
        }
        prefs.edit().putString(KEY_INTERVAL_LOCK_MODE, mode).apply();
    }

    public Set<String> getIntervalLockWhitelist() {
        Set<String> set = prefs.getStringSet(KEY_INTERVAL_WHITELIST, null);
        return set == null ? new HashSet<String>() : new HashSet<>(set);
    }

    public void setIntervalLockWhitelist(Set<String> packages) {
        prefs.edit().putStringSet(KEY_INTERVAL_WHITELIST,
                packages == null ? new HashSet<String>() : new HashSet<>(packages)).apply();
    }

    public void setIntervalMinutes(int minutes) {
        prefs.edit().putInt(KEY_INTERVAL_MIN, Math.min(120, Math.max(1, minutes))).apply();
    }

    // --- 桌面模式：应用列表筛选 ---

    /** 是否已经配置过筛选（没配置过 = 桌面显示全部应用）。 */
    public String getCustomHomePackage() {
        return prefs.getString(KEY_CUSTOM_HOME, "").trim();
    }

    public void setCustomHomePackage(String pkg) {
        prefs.edit().putString(KEY_CUSTOM_HOME, pkg == null ? "" : pkg.trim()).apply();
    }

    public boolean isAppFilterConfigured() {
        return prefs.contains(KEY_APP_FILTER);
    }

    public Set<String> getAppFilter() {
        Set<String> out = new HashSet<>();
        try {
            JSONArray arr = new JSONArray(prefs.getString(KEY_APP_FILTER, "[]"));
            for (int i = 0; i < arr.length(); i++) {
                String p = arr.optString(i, "");
                if (!p.isEmpty()) out.add(p);
            }
        } catch (Exception ignore) {
        }
        return out;
    }

    public void setAppFilter(Set<String> packages) {
        JSONArray arr = new JSONArray();
        if (packages != null) {
            for (String p : packages) {
                if (p != null && !p.isEmpty()) arr.put(p);
            }
        }
        prefs.edit().putString(KEY_APP_FILTER, arr.toString()).apply();
        notifyDesktopAppsChanged();
    }

    /** 桌面模式下该应用是否显示；未配置筛选时默认全部显示。 */
    public boolean isAppVisible(String pkg) {
        if (!isAppFilterConfigured()) return true;
        return getAppFilter().contains(pkg);
    }

    /** 监听限制相关配置变化（无障碍服务用于实时拦截）。 */
    public void registerPreferenceChangeListener(SharedPreferences.OnSharedPreferenceChangeListener listener) {
        prefs.registerOnSharedPreferenceChangeListener(listener);
    }

    public void unregisterPreferenceChangeListener(SharedPreferences.OnSharedPreferenceChangeListener listener) {
        prefs.unregisterOnSharedPreferenceChangeListener(listener);
    }

    public static boolean isRestrictionRelatedKey(String key) {
        return KEY_MODE.equals(key)
                || KEY_IS_LOCKED.equals(key)
                || KEY_APP_BLOCK_ENABLED.equals(key)
                || KEY_BLOCKED_APPS.equals(key)
                || KEY_TITLE_BLOCK_ENABLED.equals(key)
                || KEY_TITLE_BLOCK_KEYWORDS.equals(key)
                || KEY_NOW_PLAYING_PACKAGE.equals(key)
                || KEY_NOW_PLAYING_TITLE.equals(key)
                || KEY_UI_TITLE.equals(key)
                || KEY_UI_TITLE_PACKAGE.equals(key)
                || KEY_TITLE_BLOCK_APPS.equals(key)
                || KEY_CUSTOM_HOME.equals(key);
    }

    // --- 应用使用限制 ---
    public boolean isAppBlockEnabled() {
        return prefs.getBoolean(KEY_APP_BLOCK_ENABLED, false);
    }

    public void setAppBlockEnabled(boolean enabled) {
        prefs.edit().putBoolean(KEY_APP_BLOCK_ENABLED, enabled).apply();
    }

    public Set<String> getBlockedApps() {
        Set<String> out = new HashSet<>();
        try {
            JSONArray arr = new JSONArray(prefs.getString(KEY_BLOCKED_APPS, "[]"));
            for (int i = 0; i < arr.length(); i++) {
                String p = arr.optString(i, "");
                if (!p.isEmpty()) out.add(p);
            }
        } catch (Exception ignore) {
        }
        return out;
    }

    public void setBlockedApps(Set<String> packages) {
        JSONArray arr = new JSONArray();
        if (packages != null) {
            for (String p : packages) {
                if (p != null && !p.isEmpty()) arr.put(p);
            }
        }
        prefs.edit().putString(KEY_BLOCKED_APPS, arr.toString()).apply();
    }

    public boolean isAppBlocked(String pkg) {
        return pkg != null && !pkg.isEmpty() && getBlockedApps().contains(pkg);
    }

    public boolean isTitleBlockEnabled() {
        return prefs.getBoolean(KEY_TITLE_BLOCK_ENABLED, false);
    }

    public void setTitleBlockEnabled(boolean enabled) {
        prefs.edit().putBoolean(KEY_TITLE_BLOCK_ENABLED, enabled).apply();
    }

    public Set<String> getTitleBlockApps() {
        Set<String> out = new HashSet<>();
        try {
            JSONArray arr = new JSONArray(prefs.getString(KEY_TITLE_BLOCK_APPS, "[]"));
            for (int i = 0; i < arr.length(); i++) {
                String p = arr.optString(i, "");
                if (!p.isEmpty()) out.add(p);
            }
        } catch (Exception ignore) {
        }
        return out;
    }

    public void setTitleBlockApps(Set<String> packages) {
        JSONArray arr = new JSONArray();
        if (packages != null) {
            for (String p : packages) {
                if (p != null && !p.isEmpty()) arr.put(p);
            }
        }
        prefs.edit().putString(KEY_TITLE_BLOCK_APPS, arr.toString()).apply();
    }

    /**
     * 未选择任何应用时，标题关键词限制不生效（避免默认限制所有应用）。
     */
    public boolean isTitleBlockApp(String pkg) {
        return pkg != null && !pkg.isEmpty() && getTitleBlockApps().contains(pkg);
    }

    public String getTitleBlockKeywords() {
        return prefs.getString(KEY_TITLE_BLOCK_KEYWORDS, "");
    }

    public void setTitleBlockKeywords(String keywords) {
        prefs.edit().putString(KEY_TITLE_BLOCK_KEYWORDS,
                keywords == null ? "" : keywords.trim()).apply();
    }

    // --- 当前播放器（MediaSession） ---
    /** 播放信息缓存的 TTL：超过后不再参与标题拦截/展示。 */
    public static final long NOW_PLAYING_TTL_MS = 30_000L;

    public boolean isNowPlayingFresh() {
        long at = getNowPlayingAt();
        return at > 0 && System.currentTimeMillis() - at <= NOW_PLAYING_TTL_MS;
    }

    public void setNowPlaying(String pkg, String title, String artist) {
        prefs.edit()
                .putString(KEY_NOW_PLAYING_PACKAGE, pkg == null ? "" : pkg)
                .putString(KEY_NOW_PLAYING_TITLE, title == null ? "" : title)
                .putString(KEY_NOW_PLAYING_ARTIST, artist == null ? "" : artist)
                .putLong(KEY_NOW_PLAYING_AT, System.currentTimeMillis())
                .apply();
    }

    public void clearNowPlaying() {
        prefs.edit()
                .remove(KEY_NOW_PLAYING_PACKAGE)
                .remove(KEY_NOW_PLAYING_TITLE)
                .remove(KEY_NOW_PLAYING_ARTIST)
                .remove(KEY_NOW_PLAYING_AT)
                .apply();
    }

    public void setUiTitle(String pkg, String title) {
        prefs.edit()
                .putString(KEY_UI_TITLE_PACKAGE, pkg == null ? "" : pkg)
                .putString(KEY_UI_TITLE, title == null ? "" : title)
                .putLong(KEY_UI_TITLE_AT, System.currentTimeMillis())
                .apply();
    }

    public String getUiTitle() {
        return prefs.getString(KEY_UI_TITLE, "");
    }

    public String getUiTitlePackage() {
        return prefs.getString(KEY_UI_TITLE_PACKAGE, "");
    }

    public long getUiTitleAt() {
        return prefs.getLong(KEY_UI_TITLE_AT, 0L);
    }

    public void clearUiTitle() {
        prefs.edit()
                .remove(KEY_UI_TITLE)
                .remove(KEY_UI_TITLE_PACKAGE)
                .remove(KEY_UI_TITLE_AT)
                .apply();
    }

    public String getNowPlayingPackage() {
        return prefs.getString(KEY_NOW_PLAYING_PACKAGE, "");
    }

    public String getNowPlayingTitle() {
        return prefs.getString(KEY_NOW_PLAYING_TITLE, "");
    }

    public String getNowPlayingArtist() {
        return prefs.getString(KEY_NOW_PLAYING_ARTIST, "");
    }

    public long getNowPlayingAt() {
        return prefs.getLong(KEY_NOW_PLAYING_AT, 0L);
    }

    // --- 桌面模式：应用顺序 ---

    public List<String> getAppOrder() {
        List<String> out = new ArrayList<>();
        try {
            JSONArray arr = new JSONArray(prefs.getString(KEY_APP_ORDER, "[]"));
            for (int i = 0; i < arr.length(); i++) {
                String p = arr.optString(i, "");
                if (!p.isEmpty() && !out.contains(p)) out.add(p);
            }
        } catch (Exception ignore) {
        }
        return out;
    }

    public void setAppOrder(List<String> order) {
        JSONArray arr = new JSONArray();
        if (order != null) {
            for (String p : order) {
                if (p != null && !p.isEmpty()) arr.put(p);
            }
        }
        prefs.edit().putString(KEY_APP_ORDER, arr.toString()).apply();
        notifyDesktopAppsChanged();
    }

    /** 通知正在显示的桌面立即重建应用列表（仅应用内，避免外部伪造）。 */
    private void notifyDesktopAppsChanged() {
        try {
            Intent intent = new Intent(ACTION_DESKTOP_APPS_CHANGED);
            intent.setPackage(appContext.getPackageName());
            appContext.sendBroadcast(intent);
        } catch (Exception e) {
            Log.w(TAG, "notify desktop apps failed", e);
        }
    }

    // --- 每日自由观看限制与统计 ---

    /** 日期变化时清零当天观看时长、轮数与答题统计（含今日奖励时长）。 */
    private void ensureDailyReset() {
        String today = new SimpleDateFormat("yyyy-MM-dd", Locale.US).format(new Date());
        synchronized (DAILY_LOCK) {
            String stored = prefs.getString(KEY_DAILY_DATE, "");
            if (today.equals(stored)) return;
            // 日期回拨保护：把日期调早时不清零，否则改一次日期就能重获整份时长（复审 N-11）
            if (!stored.isEmpty() && today.compareTo(stored) < 0) {
                Log.w(TAG, "daily date moved backwards, keep usage: " + stored + " -> " + today);
                return;
            }
            // D-43：奖励与今日限时一致，跨天直接清零（不再把剩余结转到新的一天）。
            prefs.edit()
                    .putString(KEY_DAILY_DATE, today)
                    .putLong(KEY_DAILY_WATCH_SECONDS, 0)
                    .putLong(KEY_DAILY_TOTAL_SECONDS, 0)
                    .putInt(KEY_DAILY_LOCK_ROUNDS, 0)
                    .putInt(KEY_DAILY_PRACTICE_ROUNDS, 0)
                    .putInt(KEY_DAILY_LIMIT_ROUNDS, 0)
                    .putInt(KEY_DAILY_CHALLENGE_ROUNDS, 0)
                    .putInt(KEY_DAILY_CHALLENGE_REWARDS, 0)
                    .putInt(KEY_DAILY_CHALLENGE_SUCCESS, 0)
                    .putInt(KEY_DAILY_ANSWERED, 0)
                    .putInt(KEY_DAILY_CORRECT, 0)
                    .putInt(KEY_DAILY_WRONG, 0)
                    .putLong(KEY_DAILY_REWARD_SECONDS, 0)
                    .remove(KEY_REWARD_REMAINING_MS)
                    .remove(KEY_REWARD_LAST_TICK)
                    .remove(KEY_REWARD_END_TIME)
                    .remove(KEY_REWARD_END_ELAPSED)
                    .apply();
        }
    }

    /** 老数据没有 daily_total_seconds 时，用已用时长初始化，避免升级后总时长丢失。 */
    private void ensureDailyTotalInitialized() {
        if (!prefs.contains(KEY_DAILY_TOTAL_SECONDS)) {
            prefs.edit().putLong(KEY_DAILY_TOTAL_SECONDS,
                    Math.max(0L, prefs.getLong(KEY_DAILY_WATCH_SECONDS, 0L))).apply();
        }
    }

    /**
     * 清理历史脏数据：旧版本/日程首 tick 曾把 epoch 秒写入今日统计，
     * 数值会远大于 7 天；启动时一次性归零并记日志，避免继续显示 99 万小时。
     */
    private void sanitizeDailyTotals() {
        long total = prefs.getLong(KEY_DAILY_TOTAL_SECONDS, 0L);
        long used = prefs.getLong(KEY_DAILY_WATCH_SECONDS, 0L);
        if (total <= MAX_REASONABLE_DAILY_SECONDS && used <= MAX_REASONABLE_DAILY_SECONDS) {
            return;
        }
        Log.w(TAG, "reset abnormal daily totals: total=" + total + " used=" + used);
        prefs.edit()
                .putLong(KEY_DAILY_TOTAL_SECONDS, 0L)
                .putLong(KEY_DAILY_WATCH_SECONDS, 0L)
                .apply();
    }

    /** 是否启用每日总时长限制（0 分钟视为关闭）。 */
    public boolean isDailyLimitEnabled() {
        ensureDailyReset();
        return prefs.getBoolean(KEY_DAILY_LIMIT_ENABLED, false) && getDailyLimitMinutes() > 0;
    }

    public void setDailyLimitEnabled(boolean enabled) {
        ensureDailyReset();
        if (enabled && getDailyLimitMinutes() <= 0) {
            prefs.edit().putBoolean(KEY_DAILY_LIMIT_ENABLED, false).apply();
            return;
        }
        SharedPreferences.Editor editor = prefs.edit()
                .putBoolean(KEY_DAILY_LIMIT_ENABLED, enabled);
        editor.apply();
    }

    /** 每日限制分钟数：0~1439（0 = 关闭）。 */
    public int getDailyLimitMinutes() {
        return Math.min(1439, Math.max(0, prefs.getInt(KEY_DAILY_LIMIT_MINUTES, 0)));
    }

    public void setDailyLimitMinutes(int minutes) {
        ensureDailyReset();
        int value = Math.min(1439, Math.max(0, minutes));
        SharedPreferences.Editor editor = prefs.edit().putInt(KEY_DAILY_LIMIT_MINUTES, value);
        if (value == 0) {
            editor.putBoolean(KEY_DAILY_LIMIT_ENABLED, false);
        }
        // DECISIONS D-03：收紧限额时保留今日已用时长；若已超出新上限，
        // 由 LockService 每秒检查后立即锁屏，不再清零放水。
        editor.apply();
    }

    /** 限制已用秒数（家长解锁会清零）。 */
    public long getDailyUsedSeconds() {
        ensureDailyReset();
        return Math.max(0L, prefs.getLong(KEY_DAILY_WATCH_SECONDS, 0L));
    }

    /** 今日实际观看总秒数（只在次日清零）。 */
    public long getDailyTotalSeconds() {
        ensureDailyReset();
        ensureDailyTotalInitialized();
        return Math.max(0L, prefs.getLong(KEY_DAILY_TOTAL_SECONDS, 0L));
    }

    /** 今日可观看剩余秒数（限制未启用时为 0）。 */
    public long getDailyRemainingSeconds() {
        if (!isDailyLimitEnabledToday()) return 0L;
        return Math.max(0L, getDailyLimitMinutesToday() * 60L - getDailyUsedSeconds());
    }

    /** 兼容旧调用：返回限制已用秒数。 */
    public long getDailyWatchSeconds() {
        return getDailyUsedSeconds();
    }

    public void addDailyWatchSeconds(long seconds) {
        if (seconds <= 0) return;
        if (seconds > MAX_WATCH_DELTA_SECONDS) {
            Log.w(TAG, "skip abnormal daily delta: " + seconds);
            return;
        }
        synchronized (DAILY_LOCK) {
            ensureDailyReset();
            ensureDailyTotalInitialized();
            SharedPreferences.Editor editor = prefs.edit()
                    .putLong(KEY_DAILY_TOTAL_SECONDS, getDailyTotalSeconds() + seconds);
            // 奖励期间只累计真实观看总时长，不再增加每日限制已用量。
            if (!isRewardActive()) {
                editor.putLong(KEY_DAILY_WATCH_SECONDS, getDailyUsedSeconds() + seconds);
            }
            editor.apply();
        }
    }

    // --- 日志设置 ---
    public boolean isLogEnabled() {
        return prefs.getBoolean(KEY_LOG_ENABLED, false);
    }

    public void setLogEnabled(boolean enabled) {
        prefs.edit().putBoolean(KEY_LOG_ENABLED, enabled).apply();
    }

    public int getLogRetentionDays() {
        return Math.min(365, Math.max(1, prefs.getInt(KEY_LOG_RETENTION_DAYS, 30)));
    }

    public void setLogRetentionDays(int days) {
        prefs.edit().putInt(KEY_LOG_RETENTION_DAYS,
                Math.min(365, Math.max(1, days))).apply();
    }

    public Set<String> getLoggedApps() {
        Set<String> out = new HashSet<>();
        try {
            JSONArray arr = new JSONArray(prefs.getString(KEY_LOGGED_APPS, "[]"));
            for (int i = 0; i < arr.length(); i++) {
                String pkg = arr.optString(i, "").trim();
                if (!pkg.isEmpty()) out.add(pkg);
            }
        } catch (Exception ignore) {
        }
        return out;
    }

    public void setLoggedApps(Set<String> packages) {
        JSONArray arr = new JSONArray();
        if (packages != null) {
            for (String pkg : packages) {
                if (pkg != null && !pkg.trim().isEmpty()) arr.put(pkg.trim());
            }
        }
        prefs.edit().putString(KEY_LOGGED_APPS, arr.toString()).apply();
    }

    public boolean isLoggedApp(String pkg) {
        return pkg != null && getLoggedApps().contains(pkg);
    }

    // --- 答题挑战 / 奖励时长 ---
    public boolean isChallengeEnabled() {
        return prefs.getBoolean(KEY_CHALLENGE_ENABLED, false);
    }

    public void setChallengeEnabled(boolean enabled) {
        prefs.edit().putBoolean(KEY_CHALLENGE_ENABLED, enabled).apply();
    }

    public int getChallengeQuestions() {
        int value = prefs.getInt(KEY_CHALLENGE_QUESTIONS, 20);
        return Math.min(100, Math.max(1, value));
    }

    public void setChallengeQuestions(int count) {
        int questions = Math.min(100, Math.max(1, count));
        int maxWrong = Math.min(getChallengeMaxWrong(), questions - 1);
        prefs.edit()
                .putInt(KEY_CHALLENGE_QUESTIONS, questions)
                .putInt(KEY_CHALLENGE_MAX_WRONG, Math.max(0, maxWrong))
                .apply();
    }

    public int getChallengeMaxWrong() {
        int value = prefs.getInt(KEY_CHALLENGE_MAX_WRONG, 3);
        // 允许错题数必须小于挑战题数：读取时也夹一次，避免历史数据非法
        int limit = Math.max(0, getChallengeQuestions() - 1);
        return Math.min(limit, Math.max(0, value));
    }

    public void setChallengeMaxWrong(int count) {
        int limit = Math.max(0, getChallengeQuestions() - 1);
        prefs.edit().putInt(KEY_CHALLENGE_MAX_WRONG, Math.min(limit, Math.max(0, count))).apply();
    }

    /** 是否限制每日奖励次数；关闭时不限制（每次成功都发奖励）。 */
    public boolean isChallengeRewardLimitEnabled() {
        return prefs.getBoolean(KEY_CHALLENGE_REWARD_LIMIT_ENABLED, false);
    }

    public void setChallengeRewardLimitEnabled(boolean enabled) {
        prefs.edit().putBoolean(KEY_CHALLENGE_REWARD_LIMIT_ENABLED, enabled).apply();
    }

    /** 每日奖励次数上限：1~20，默认 3。 */
    public int getChallengeRewardLimit() {
        int value = prefs.getInt(KEY_CHALLENGE_REWARD_LIMIT, 3);
        return Math.min(20, Math.max(1, value));
    }

    public void setChallengeRewardLimit(int count) {
        prefs.edit().putInt(KEY_CHALLENGE_REWARD_LIMIT, Math.min(20, Math.max(1, count))).apply();
    }

    /** 今日是否还能发放奖励：未开启限制时永远可以。 */
    public boolean canRewardChallenge() {
        if (!isChallengeRewardLimitEnabledToday()) return true;
        return getDailyChallengeRewards() < getChallengeRewardLimitToday();
    }

    public void recordChallengeReward() {
        synchronized (DAILY_LOCK) {
            ensureDailyReset();
            prefs.edit().putInt(KEY_DAILY_CHALLENGE_REWARDS,
                    getDailyChallengeRewards() + 1).apply();
        }
    }

    public int getDailyChallengeRewards() {
        ensureDailyReset();
        return prefs.getInt(KEY_DAILY_CHALLENGE_REWARDS, 0);
    }

    public void recordChallengeSuccess() {
        synchronized (DAILY_LOCK) {
            ensureDailyReset();
            prefs.edit().putInt(KEY_DAILY_CHALLENGE_SUCCESS,
                    getDailyChallengeSuccess() + 1).apply();
        }
    }

    public int getDailyChallengeSuccess() {
        ensureDailyReset();
        return prefs.getInt(KEY_DAILY_CHALLENGE_SUCCESS, 0);
    }

    // --- 集章期（徽章统计周期） ---

    public static final String BADGE_PERIOD_DAY = "day";
    public static final String BADGE_PERIOD_WEEK = "week";
    public static final String BADGE_PERIOD_MONTH = "month";
    /** 历史保留天数：覆盖「月」视图且不无限增长。 */
    private static final int BADGE_HISTORY_DAYS = 62;

    public String getBadgePeriod() {
        String value = prefs.getString(KEY_BADGE_PERIOD, BADGE_PERIOD_DAY);
        if (BADGE_PERIOD_WEEK.equals(value) || BADGE_PERIOD_MONTH.equals(value)) {
            return value;
        }
        return BADGE_PERIOD_DAY;
    }

    public boolean isChallengeBadgeVisible() {
        return prefs.getBoolean(KEY_BADGE_VISIBLE, true);
    }

    public void setChallengeBadgeVisible(boolean visible) {
        prefs.edit().putBoolean(KEY_BADGE_VISIBLE, visible).apply();
    }

    public void setBadgePeriod(String period) {
        if (!BADGE_PERIOD_WEEK.equals(period) && !BADGE_PERIOD_MONTH.equals(period)) {
            period = BADGE_PERIOD_DAY;
        }
        prefs.edit().putString(KEY_BADGE_PERIOD, period).apply();
    }

    /**
     * 记录一次挑战成功（rewarded=本次是否发了奖励）。
     * 同时更新每日计数（奖励上限用）和按日历史（徽章用）。
     */
    public void recordChallengeBadge(boolean rewarded) {
        synchronized (DAILY_LOCK) {
            ensureDailyReset();
            int rewards = getDailyChallengeRewards() + (rewarded ? 1 : 0);
            int success = getDailyChallengeSuccess() + 1;
            prefs.edit()
                    .putInt(KEY_DAILY_CHALLENGE_REWARDS, rewards)
                    .putInt(KEY_DAILY_CHALLENGE_SUCCESS, success)
                    .apply();
            JSONObject history = readBadgeHistory();
            try {
                JSONArray arr = new JSONArray();
                arr.put(rewards);
                arr.put(success);
                history.put(badgeDayKey(System.currentTimeMillis()), arr);
            } catch (Exception ignore) {
            }
            pruneBadgeHistory(history);
            prefs.edit().putString(KEY_BADGE_HISTORY, history.toString()).apply();
        }
    }

    /** 当前集章期内的 (奖励数, 成功数)；周期边界按日历计算。 */
    public int[] getBadgeCounts() {
        synchronized (DAILY_LOCK) {
            ensureDailyReset();
            JSONObject history = readBadgeHistory();
            String today = badgeDayKey(System.currentTimeMillis());
            if (!history.has(today)) {
                int rewards = getDailyChallengeRewards();
                int success = getDailyChallengeSuccess();
                if (rewards > 0 || success > 0) {
                    try {
                        JSONArray arr = new JSONArray();
                        arr.put(rewards);
                        arr.put(success);
                        history.put(today, arr);
                    } catch (Exception ignore) {
                    }
                }
            }
            int[] sum = new int[]{0, 0};
            Calendar calendar = Calendar.getInstance();
            calendar.setFirstDayOfWeek(Calendar.MONDAY);
            calendar.setMinimalDaysInFirstWeek(4);
            String period = getBadgePeriod();
            int days;
            if (BADGE_PERIOD_WEEK.equals(period)) {
                // Calendar: 周日=1 … 周六=7；换算成「周一=0」的偏移
                int offset = (calendar.get(Calendar.DAY_OF_WEEK) + 5) % 7;
                calendar.add(Calendar.DAY_OF_MONTH, -offset);
                days = 7;
            } else if (BADGE_PERIOD_MONTH.equals(period)) {
                calendar.set(Calendar.DAY_OF_MONTH, 1);
                days = calendar.getActualMaximum(Calendar.DAY_OF_MONTH);
            } else {
                days = 1;
            }
            for (int i = 0; i < days; i++) {
                JSONArray arr = history.optJSONArray(badgeDayKey(calendar.getTimeInMillis()));
                if (arr != null) {
                    sum[0] += arr.optInt(0, 0);
                    sum[1] += arr.optInt(1, 0);
                }
                calendar.add(Calendar.DAY_OF_MONTH, 1);
            }
            if (sum[0] > sum[1]) sum[0] = sum[1];
            return sum;
        }
    }

    private JSONObject readBadgeHistory() {
        try {
            return new JSONObject(prefs.getString(KEY_BADGE_HISTORY, "{}"));
        } catch (Exception e) {
            return new JSONObject();
        }
    }

    private void pruneBadgeHistory(JSONObject history) {
        try {
            long cutoff = System.currentTimeMillis() - BADGE_HISTORY_DAYS * 24L * 60L * 60L * 1000L;
            String cutoffKey = badgeDayKey(cutoff);
            java.util.Iterator<String> keys = history.keys();
            java.util.ArrayList<String> stale = new java.util.ArrayList<>();
            while (keys.hasNext()) {
                String key = keys.next();
                if (key.compareTo(cutoffKey) < 0) stale.add(key);
            }
            for (String key : stale) history.remove(key);
        } catch (Exception ignore) {
        }
    }

    private String badgeDayKey(long millis) {
        return new SimpleDateFormat("yyyy-MM-dd", Locale.US).format(new Date(millis));
    }

    public int getRewardMinutes() {
        int value = prefs.getInt(KEY_REWARD_MINUTES, 30);
        return Math.min(1439, Math.max(1, value));
    }

    public void setRewardMinutes(int minutes) {
        prefs.edit().putInt(KEY_REWARD_MINUTES, Math.min(1439, Math.max(1, minutes))).apply();
    }

    public void startReward(int minutes) {
        int safeMinutes = Math.min(1439, Math.max(1, minutes));
        long duration = (long) safeMinutes * 60 * 1000L;
        synchronized (DAILY_LOCK) {
            ensureDailyReset();
            migrateRewardToRemaining();
            // 累加而不是覆盖：连续两次挑战成功不能抹掉剩余奖励（D-40）。
            long base = Math.max(0L, prefs.getLong(KEY_REWARD_REMAINING_MS, 0L));
            prefs.edit()
                    .putLong(KEY_REWARD_REMAINING_MS, base + duration)
                    .putLong(KEY_REWARD_LAST_TICK, SystemClock.elapsedRealtime())
                    .putLong(KEY_DAILY_REWARD_SECONDS, getDailyRewardSeconds() + safeMinutes * 60L)
                    .apply();
        }
    }

    /** 今日累计发放的奖励时长（秒）。 */
    public long getDailyRewardSeconds() {
        ensureDailyReset();
        ensureDailyRewardMigrated();
        return Math.max(0L, prefs.getLong(KEY_DAILY_REWARD_SECONDS, 0L));
    }

    /**
     * 一次性迁移：旧版本跨天不清零，daily_reward_seconds 会无限累加。
     * 升级后首次读取时按「当前剩余奖励」重建，避免用户继续看到历史累计值。
     */
    private void ensureDailyRewardMigrated() {
        if (prefs.getBoolean(KEY_REWARD_TOTAL_MIGRATED, false)) return;
        synchronized (DAILY_LOCK) {
            if (prefs.getBoolean(KEY_REWARD_TOTAL_MIGRATED, false)) return;
            long remaining = getRewardRemainingMillis();
            long seconds = remaining > 0 ? (remaining + 999L) / 1000L : 0L;
            prefs.edit()
                    .putLong(KEY_DAILY_REWARD_SECONDS, seconds)
                    .putBoolean(KEY_REWARD_TOTAL_MIGRATED, true)
                    .apply();
        }
    }

    public boolean isRewardActive() {
        return getRewardRemainingMillis() > 0;
    }

    public long getRewardRemainingMillis() {
        migrateRewardToRemaining();
        return Math.max(0L, prefs.getLong(KEY_REWARD_REMAINING_MS, 0L));
    }

    /** 旧的「结束时刻」数据一次性折算成剩余毫秒。 */
    private void migrateRewardToRemaining() {
        if (prefs.contains(KEY_REWARD_REMAINING_MS)) return;
        long endWall = prefs.getLong(KEY_REWARD_END_TIME, 0L);
        long endElapsed = prefs.getLong(KEY_REWARD_END_ELAPSED, 0L);
        if (endWall <= 0 && endElapsed <= 0) return;
        long remaining = endWall > 0
                ? Math.max(0L, endWall - System.currentTimeMillis()) : 0L;
        if (endElapsed > 0) {
            long elapsedRemaining = Math.max(0L, endElapsed - SystemClock.elapsedRealtime());
            remaining = remaining > 0 ? Math.min(remaining, elapsedRemaining) : elapsedRemaining;
        }
        synchronized (DAILY_LOCK) {
            SharedPreferences.Editor editor = prefs.edit();
            if (remaining > 0) editor.putLong(KEY_REWARD_REMAINING_MS, remaining);
            editor.remove(KEY_REWARD_END_TIME).remove(KEY_REWARD_END_ELAPSED).apply();
        }
    }

    /**
     * 观看时扣减奖励（D-43）：只在 shouldCountDailyWatch() 成立时由 LockService 调用。
     * 距上次扣减超过 MAX_REWARD_TICK_GAP_MS（服务刚启动/刚恢复/息屏回来）只重建基准，
     * 不把暂停或关机期间的时间补扣掉。
     */
    public void consumeReward() {
        synchronized (DAILY_LOCK) {
            migrateRewardToRemaining();
            long remaining = prefs.getLong(KEY_REWARD_REMAINING_MS, 0L);
            if (remaining <= 0) return;
            long now = SystemClock.elapsedRealtime();
            long last = prefs.getLong(KEY_REWARD_LAST_TICK, 0L);
            if (last <= 0 || now < last || now - last > MAX_REWARD_TICK_GAP_MS) {
                prefs.edit().putLong(KEY_REWARD_LAST_TICK, now).apply();
                return;
            }
            long value = Math.max(0L, remaining - (now - last));
            prefs.edit()
                    .putLong(KEY_REWARD_REMAINING_MS, value)
                    .putLong(KEY_REWARD_LAST_TICK, now)
                    .apply();
        }
    }

    public void clearReward() {
        synchronized (DAILY_LOCK) {
            prefs.edit()
                    .remove(KEY_REWARD_REMAINING_MS)
                    .remove(KEY_REWARD_LAST_TICK)
                    .remove(KEY_REWARD_END_TIME)
                    .remove(KEY_REWARD_END_ELAPSED)
                    .apply();
        }
    }

    /** 重置剩余奖励（今日发放统计保留，便于家长看到当天发过多少）。 */
    public void resetRewardRemaining() {
        synchronized (DAILY_LOCK) {
            clearReward();
        }
    }

    public void recordLimitRound() {
        synchronized (DAILY_LOCK) {
            ensureDailyReset();
            prefs.edit().putInt(KEY_DAILY_LIMIT_ROUNDS, getDailyLimitRounds() + 1).apply();
        }
    }

    public int getDailyLimitRounds() {
        ensureDailyReset();
        return prefs.getInt(KEY_DAILY_LIMIT_ROUNDS, 0);
    }

    public void recordChallengeRound() {
        synchronized (DAILY_LOCK) {
            ensureDailyReset();
            prefs.edit().putInt(KEY_DAILY_CHALLENGE_ROUNDS, getDailyChallengeRounds() + 1).apply();
        }
    }

    public int getDailyChallengeRounds() {
        ensureDailyReset();
        return prefs.getInt(KEY_DAILY_CHALLENGE_ROUNDS, 0);
    }

    /** 计时服务启动时记录当时的今日已用时长。 */
    public void recordServiceStart(long usedSeconds) {
        prefs.edit()
                .putLong(KEY_SERVICE_START_AT, System.currentTimeMillis())
                .putLong(KEY_SERVICE_START_USED, Math.max(0L, usedSeconds))
                .apply();
    }

    public long getServiceStartAt() {
        return prefs.getLong(KEY_SERVICE_START_AT, 0L);
    }

    public long getServiceStartUsedSeconds() {
        return prefs.getLong(KEY_SERVICE_START_USED, 0L);
    }

    /** 计时过程中定期记录「最后活动」快照，异常断电也能知道关机前的大致状态。 */
    public void recordServiceLastAlive(long usedSeconds) {
        prefs.edit()
                .putLong(KEY_SERVICE_LAST_ALIVE_AT, System.currentTimeMillis())
                .putLong(KEY_SERVICE_LAST_ALIVE_USED, Math.max(0L, usedSeconds))
                .apply();
    }

    public long getServiceLastAliveAt() {
        return prefs.getLong(KEY_SERVICE_LAST_ALIVE_AT, 0L);
    }

    public long getServiceLastAliveUsedSeconds() {
        return prefs.getLong(KEY_SERVICE_LAST_ALIVE_USED, 0L);
    }

    public void setLastPromptResult(String surface, String error) {
        prefs.edit()
                .putString(KEY_LAST_PROMPT_SURFACE, surface == null ? "" : surface)
                .putString(KEY_LAST_PROMPT_ERROR, error == null ? "" : error)
                .apply();
    }

    public String getLastPromptSurface() {
        return prefs.getString(KEY_LAST_PROMPT_SURFACE, "");
    }

    public String getLastPromptError() {
        return prefs.getString(KEY_LAST_PROMPT_ERROR, "");
    }

    /** 家长解锁：只清零限制用量，保留今日已观看总时长。 */
    public void resetDailyWatch() {
        synchronized (DAILY_LOCK) {
            ensureDailyReset();
            prefs.edit().putLong(KEY_DAILY_WATCH_SECONDS, 0L).apply();
        }
    }

    /** 今日是否已达自由观看上限。 */
    public boolean isDailyLimitReached() {
        return isDailyLimitEnabledToday()
                && !isRewardActive()
                && getDailyUsedSeconds() >= getDailyLimitMinutesToday() * 60L;
    }

    /** 答题轮数：active/practice 分开统计；答错重开也算一轮（方案 A）。 */
    public void recordRound(boolean practice) {
        synchronized (DAILY_LOCK) {
            ensureDailyReset();
            if (practice) {
                prefs.edit().putInt(KEY_DAILY_PRACTICE_ROUNDS, getDailyPracticeRounds() + 1).apply();
            } else {
                prefs.edit().putInt(KEY_DAILY_LOCK_ROUNDS, getDailyLockRounds() + 1).apply();
            }
        }
    }

    public int getDailyLockRounds() {
        ensureDailyReset();
        return prefs.getInt(KEY_DAILY_LOCK_ROUNDS, 0);
    }

    public int getDailyPracticeRounds() {
        ensureDailyReset();
        return prefs.getInt(KEY_DAILY_PRACTICE_ROUNDS, 0);
    }

    public void recordAnswer(boolean correct) {
        synchronized (DAILY_LOCK) {
            ensureDailyReset();
            SharedPreferences.Editor editor = prefs.edit();
            editor.putInt(KEY_DAILY_ANSWERED, getDailyAnswered() + 1);
            if (correct) {
                editor.putInt(KEY_DAILY_CORRECT, getDailyCorrectCount() + 1);
            } else {
                editor.putInt(KEY_DAILY_WRONG, getDailyWrongCount() + 1);
            }
            editor.apply();
        }
    }

    public int getDailyAnswered() {
        ensureDailyReset();
        return prefs.getInt(KEY_DAILY_ANSWERED, 0);
    }

    public int getDailyCorrectCount() {
        ensureDailyReset();
        return prefs.getInt(KEY_DAILY_CORRECT, 0);
    }

    public int getDailyWrongCount() {
        ensureDailyReset();
        return prefs.getInt(KEY_DAILY_WRONG, 0);
    }

    // --- 前台应用 / 设置页可见状态（用于每日时长排除） ---

    public void setForegroundApp(String packageName, String className) {
        String pkg = packageName == null ? "" : packageName;
        String cls = className == null ? "" : className;
        if (pkg.equals(prefs.getString(KEY_FOREGROUND_PACKAGE, ""))
                && cls.equals(prefs.getString(KEY_FOREGROUND_CLASS, ""))) {
            return;
        }
        prefs.edit()
                .putString(KEY_FOREGROUND_PACKAGE, pkg)
                .putString(KEY_FOREGROUND_CLASS, cls)
                .apply();
    }

    public String getForegroundPackage() {
        return prefs.getString(KEY_FOREGROUND_PACKAGE, "");
    }

    public String getForegroundClass() {
        return prefs.getString(KEY_FOREGROUND_CLASS, "");
    }

    public void setSettingsVisible(boolean visible) {
        prefs.edit().putBoolean(KEY_SETTINGS_VISIBLE, visible).apply();
    }

    public boolean isSettingsVisible() {
        return prefs.getBoolean(KEY_SETTINGS_VISIBLE, false);
    }

    public int getSubjectRotationOffset() {
        return Math.max(0, prefs.getInt(KEY_SUBJECT_ROTATION_OFFSET, 0));
    }

    public void setSubjectRotationOffset(int offset) {
        prefs.edit().putInt(KEY_SUBJECT_ROTATION_OFFSET, Math.max(0, offset)).apply();
    }

    public void setLastFetchResult(String result) {
        prefs.edit()
                .putString(KEY_LAST_FETCH_RESULT, result == null ? "" : result)
                .putLong(KEY_LAST_FETCH_AT, System.currentTimeMillis())
                .apply();
    }

    public String getLastFetchResult() {
        return prefs.getString(KEY_LAST_FETCH_RESULT, "");
    }

    public long getLastFetchAt() {
        return prefs.getLong(KEY_LAST_FETCH_AT, 0L);
    }

    public int getLastAutostartBootCount() {
        return prefs.getInt(KEY_LAST_AUTOSTART_BOOT, -1);
    }

    public void setLastAutostartBootCount(int bootCount) {
        prefs.edit().putInt(KEY_LAST_AUTOSTART_BOOT, bootCount).apply();
    }

    // --- Web 远程管理 ---

    public String getDeviceId() {
        String id = prefs.getString(KEY_DEVICE_ID, "");
        if (id != null && !id.trim().isEmpty()) return id.trim();
        id = UUID.randomUUID().toString();
        prefs.edit().putString(KEY_DEVICE_ID, id).apply();
        return id;
    }

    /** 设备间刷新令牌：只发给 NAS 心跳，不返回给管理页。 */
    public synchronized String getWebRefreshToken() {
        String token = prefs.getString(KEY_WEB_REFRESH_TOKEN, "");
        long now = System.currentTimeMillis();
        long rotatedAt = prefs.getLong(KEY_WEB_REFRESH_TOKEN_ROTATED_AT, 0L);
        if (token == null || token.trim().isEmpty()) {
            token = UUID.randomUUID().toString().replace("-", "");
            prefs.edit().putString(KEY_WEB_REFRESH_TOKEN, token)
                    .putLong(KEY_WEB_REFRESH_TOKEN_ROTATED_AT, now).apply();
            return token;
        }
        token = token.trim();
        if (rotatedAt <= 0) {
            prefs.edit().putLong(KEY_WEB_REFRESH_TOKEN_ROTATED_AT, now).apply();
            return token;
        }
        if (now - rotatedAt >= WEB_REFRESH_ROTATE_MS) {
            String next = UUID.randomUUID().toString().replace("-", "");
            prefs.edit().putString(KEY_WEB_REFRESH_TOKEN_PREV, token)
                    .putString(KEY_WEB_REFRESH_TOKEN, next)
                    .putLong(KEY_WEB_REFRESH_TOKEN_ROTATED_AT, now).apply();
            return next;
        }
        return token;
    }

    /** 轮换后 10 分钟内仍接受旧令牌，覆盖 NAS 未收到新心跳的窗口。 */
    public synchronized String getPreviousWebRefreshToken() {
        long rotatedAt = prefs.getLong(KEY_WEB_REFRESH_TOKEN_ROTATED_AT, 0L);
        if (rotatedAt <= 0 || System.currentTimeMillis() - rotatedAt > WEB_REFRESH_GRACE_MS) {
            return "";
        }
        String prev = prefs.getString(KEY_WEB_REFRESH_TOKEN_PREV, "");
        return prev == null ? "" : prev.trim();
    }

    public boolean isWebRemoteEnabled() {
        return prefs.getBoolean(KEY_WEB_REMOTE_ENABLED, false);
    }

    public void setWebRemoteEnabled(boolean enabled) {
        prefs.edit().putBoolean(KEY_WEB_REMOTE_ENABLED, enabled).apply();
    }

    public int getWebPort() {
        int port = prefs.getInt(KEY_WEB_REMOTE_PORT, DEFAULT_WEB_PORT);
        return Math.min(65535, Math.max(1024, port));
    }

    public void setWebPort(int port) {
        prefs.edit().putInt(KEY_WEB_REMOTE_PORT, Math.min(65535, Math.max(1024, port))).apply();
    }

    // --- Unlock Question Count ---
    public int getUnlockCount() {
        return prefs.getInt(KEY_UNLOCK_COUNT, DEFAULT_UNLOCK_COUNT);
    }

    public void setUnlockCount(int count) {
        prefs.edit().putInt(KEY_UNLOCK_COUNT, count).apply();
    }

    /** 答题界面方向：auto / landscape / portrait，默认保持原有横屏。 */
    public String getQuizOrientation() {
        String value = prefs.getString(KEY_QUIZ_ORIENTATION, QUIZ_ORIENTATION_LANDSCAPE);
        if (QUIZ_ORIENTATION_AUTO.equals(value)
                || QUIZ_ORIENTATION_PORTRAIT.equals(value)
                || QUIZ_ORIENTATION_LANDSCAPE.equals(value)) {
            return value;
        }
        return QUIZ_ORIENTATION_LANDSCAPE;
    }

    public void setQuizOrientation(String value) {
        String normalized = QUIZ_ORIENTATION_LANDSCAPE;
        if (QUIZ_ORIENTATION_AUTO.equals(value) || QUIZ_ORIENTATION_PORTRAIT.equals(value)) {
            normalized = value;
        }
        prefs.edit().putString(KEY_QUIZ_ORIENTATION, normalized).apply();
    }

    // --- 答错后跳转方式（延时自动 / 任意操作）---
    public static final String WRONG_ADVANCE_DELAY = "delay";
    public static final String WRONG_ADVANCE_MANUAL = "manual";

    public String getWrongAdvanceMode() {
        return prefs.getString(KEY_WRONG_ADVANCE, WRONG_ADVANCE_DELAY);
    }

    public void setWrongAdvanceMode(String mode) {
        prefs.edit().putString(KEY_WRONG_ADVANCE,
                WRONG_ADVANCE_MANUAL.equals(mode) ? WRONG_ADVANCE_MANUAL : WRONG_ADVANCE_DELAY).apply();
    }

    /** true = 显示延时后自动下一题；false = 任意操作才下一题。 */
    public boolean isWrongAdvanceDelay() {
        return WRONG_ADVANCE_DELAY.equals(getWrongAdvanceMode());
    }

    /** 答错后延时秒数（1~60，默认 3）。 */
    public int getWrongDelaySeconds() {
        int v = prefs.getInt(KEY_WRONG_DELAY_SEC, DEFAULT_WRONG_DELAY_SEC);
        return Math.min(60, Math.max(1, v));
    }

    public void setWrongDelaySeconds(int seconds) {
        prefs.edit().putInt(KEY_WRONG_DELAY_SEC, Math.min(60, Math.max(1, seconds))).apply();
    }

    // --- Lock State ---
    public boolean isLocked() {
        return prefs.getBoolean(KEY_IS_LOCKED, false);
    }

    public void setLocked(boolean locked) {
        prefs.edit().putBoolean(KEY_IS_LOCKED, locked).apply();
    }

    // --- Timer (复用为"自由观看窗口") ---
    public boolean isTimerActive() {
        return prefs.getBoolean(KEY_TIMER_ACTIVE, false);
    }

    public void setTimerActive(boolean active) {
        prefs.edit().putBoolean(KEY_TIMER_ACTIVE, active).apply();
    }

    public long getTimerEndTime() {
        return prefs.getLong(KEY_TIMER_END_TIME, 0);
    }

    public void setTimerEndTime(long endTime) {
        prefs.edit().putLong(KEY_TIMER_END_TIME, endTime).apply();
    }

    /**
     * 剩余观看时长：同时参考 wall clock 与单调时钟（elapsedRealtime），取较小值。
     * 这样把系统时间往回调无法延长观看时长；单调时钟在待机/睡眠期间也会继续走，
     * 电视待机醒来后能立即按真实流逝时间判断是否该锁屏。
     */
    public long getRemainingMillis() {
        boolean paused = isTimerPaused();
        long nowWall = paused ? prefs.getLong(KEY_TIMER_PAUSE_AT, 0) : System.currentTimeMillis();
        long wallRemaining = Math.max(0, getTimerEndTime() - nowWall);

        long endElapsed = prefs.getLong(KEY_TIMER_END_ELAPSED, 0);
        if (endElapsed <= 0) return wallRemaining; // 旧数据没有单调时钟基准
        long nowElapsed = paused
                ? prefs.getLong(KEY_TIMER_PAUSE_ELAPSED, 0)
                : SystemClock.elapsedRealtime();
        long elapsedRemaining = Math.max(0, endElapsed - nowElapsed);
        return Math.min(wallRemaining, elapsedRemaining);
    }

    /**
     * 暂停计时（用于"主动答题"）：记录暂停时刻，剩余时长冻结。
     * 计时未激活或已暂停时无副作用。
     */
    public void pauseTimer() {
        pauseTimer(PAUSE_REASON_PRACTICE);
    }

    /** 暂停计时并记录原因：practice / prompt。 */
    public void pauseTimer(String reason) {
        synchronized (TIMER_LOCK) {
            pauseTimerLocked(reason);
        }
    }

    private void pauseTimerLocked(String reason) {
        if (!isTimerActive() || isTimerPaused()) return;
        if (!PAUSE_REASON_PROMPT.equals(reason)) reason = PAUSE_REASON_PRACTICE;
        prefs.edit()
                .putLong(KEY_TIMER_PAUSE_AT, System.currentTimeMillis())
                .putLong(KEY_TIMER_PAUSE_ELAPSED, SystemClock.elapsedRealtime())
                .putString(KEY_TIMER_PAUSE_REASON, reason)
                .apply();
    }

    public boolean isTimerPaused() {
        return prefs.getLong(KEY_TIMER_PAUSE_AT, 0) > 0;
    }

    /** 当前暂停原因；未暂停返回空串。旧数据没有原因时按 practice 兼容。 */
    public String getTimerPauseReason() {
        if (!isTimerPaused()) return "";
        String reason = prefs.getString(KEY_TIMER_PAUSE_REASON, "");
        return PAUSE_REASON_PROMPT.equals(reason) ? PAUSE_REASON_PROMPT : PAUSE_REASON_PRACTICE;
    }

    /**
     * 恢复计时：把暂停的时长补回结束时间，剩余时长与暂停前一致。
     */
    public void resumeTimer() {
        synchronized (TIMER_LOCK) {
            resumeTimerLocked();
        }
    }

    private void resumeTimerLocked() {
        long pauseAt = prefs.getLong(KEY_TIMER_PAUSE_AT, 0);
        if (pauseAt <= 0) return;
        long deltaWall = Math.max(0, System.currentTimeMillis() - pauseAt);
        long pauseElapsed = prefs.getLong(KEY_TIMER_PAUSE_ELAPSED, 0);
        long deltaElapsed = pauseElapsed > 0
                ? Math.max(0, SystemClock.elapsedRealtime() - pauseElapsed)
                : deltaWall;
        long endElapsed = prefs.getLong(KEY_TIMER_END_ELAPSED, 0);
        prefs.edit()
                .putLong(KEY_TIMER_END_TIME, getTimerEndTime() + deltaWall)
                .putLong(KEY_TIMER_END_ELAPSED, endElapsed > 0 ? endElapsed + deltaElapsed : 0)
                .putLong(KEY_TIMER_PAUSE_AT, 0)
                .putLong(KEY_TIMER_PAUSE_ELAPSED, 0)
                .remove(KEY_TIMER_PAUSE_REASON)
                .apply();
    }

    // --- 保活心跳 / 开机记录 ---

    /** 服务每次 tick 写入心跳，看门狗据此判断服务是否还活着。 */
    public void setServiceHeartbeatAt(long at) {
        prefs.edit().putLong(KEY_LAST_HEARTBEAT, at).apply();
    }

    public long getServiceHeartbeatAt() {
        return prefs.getLong(KEY_LAST_HEARTBEAT, 0);
    }

    public void setLastBootAt(long at) {
        prefs.edit().putLong(KEY_LAST_BOOT_AT, at).apply();
    }

    public long getLastBootAt() {
        return prefs.getLong(KEY_LAST_BOOT_AT, 0);
    }

    public void incrementBootCount() {
        prefs.edit().putInt(KEY_BOOT_COUNT, getBootCount() + 1).apply();
    }

    public int getBootCount() {
        return prefs.getInt(KEY_BOOT_COUNT, 0);
    }

    /**
     * 直接启动（LOCKED_BOOT_COMPLETED）次数。写在 device-protected 存储里，
     * 这样即使设备用 FBE、解锁前拿不到普通 SharedPreferences 也能记录，
     * 用来判断「开机广播到底有没有到达应用」。
     */
    public int getLockedBootCount() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N) return 0;
        try {
            Context dp = appContext.createDeviceProtectedStorageContext();
            return dp.getSharedPreferences(DIRECT_BOOT_PREF, Context.MODE_PRIVATE)
                    .getInt("locked_boot_count", 0);
        } catch (Exception e) {
            return 0;
        }
    }

    // --- 锁屏呈现方式（诊断） ---

    public void setLastLockAt(long at) {
        prefs.edit().putLong(KEY_LAST_LOCK_AT, at).apply();
    }

    public long getLastLockAt() {
        return prefs.getLong(KEY_LAST_LOCK_AT, 0);
    }

    /** overlay = 悬浮窗覆盖；activity = 直接拉起答题页；notification = 只发了通知。 */
    public void setLastLockSurface(String surface) {
        prefs.edit().putString(KEY_LAST_LOCK_SURFACE, surface == null ? "" : surface).apply();
    }

    public String getLastLockSurface() {
        return prefs.getString(KEY_LAST_LOCK_SURFACE, "");
    }

    /** 锁屏界面是否真的显示出来了（false = 被系统拦截或只发了通知）。 */
    public void setLastLockShown(boolean shown) {
        prefs.edit().putBoolean(KEY_LAST_LOCK_SHOWN, shown).apply();
    }

    public boolean isLastLockShown() {
        return prefs.getBoolean(KEY_LAST_LOCK_SHOWN, false);
    }

    public void setLastLockError(String error) {
        prefs.edit().putString(KEY_LAST_LOCK_ERROR, error == null ? "" : error).apply();
    }

    public String getLastLockError() {
        return prefs.getString(KEY_LAST_LOCK_ERROR, "");
    }

    public void setLastRebootRequestAt(long at) {
        prefs.edit().putLong(KEY_LAST_REBOOT_REQUEST_AT, at).apply();
    }

    public long getLastRebootRequestAt() {
        return prefs.getLong(KEY_LAST_REBOOT_REQUEST_AT, 0);
    }

    public void setLastRebootSource(String source) {
        prefs.edit().putString(KEY_LAST_REBOOT_SOURCE, source == null ? "" : source).apply();
    }

    public String getLastRebootSource() {
        return prefs.getString(KEY_LAST_REBOOT_SOURCE, "");
    }

    public void setLastRebootResult(String result) {
        prefs.edit().putString(KEY_LAST_REBOOT_RESULT, result == null ? "" : result).apply();
    }

    public String getLastRebootResult() {
        return prefs.getString(KEY_LAST_REBOOT_RESULT, "");
    }

    public void setLastRebootError(String error) {
        prefs.edit().putString(KEY_LAST_REBOOT_ERROR, error == null ? "" : error).apply();
    }

    public String getLastRebootError() {
        return prefs.getString(KEY_LAST_REBOOT_ERROR, "");
    }

    // --- 开机自启测试 ---

    public void setBootTestPendingAt(long at) {
        prefs.edit().putLong(KEY_BOOT_TEST_PENDING_AT, at).apply();
    }

    public long getBootTestPendingAt() {
        return prefs.getLong(KEY_BOOT_TEST_PENDING_AT, 0);
    }

    public void setBootTestOkAt(long at) {
        prefs.edit().putLong(KEY_BOOT_TEST_OK_AT, at).apply();
    }

    public long getBootTestOkAt() {
        return prefs.getLong(KEY_BOOT_TEST_OK_AT, 0);
    }

    // --- Parent PIN ---
    public String getParentPin() {
        return prefs.getString(KEY_PARENT_PIN, DEFAULT_PARENT_PIN);
    }

    public void setParentPin(String pin) {
        prefs.edit().putString(KEY_PARENT_PIN, pin).apply();
    }

    /** 当前是否仍在使用出厂默认 PIN。 */
    public boolean isUsingDefaultPin() {
        return DEFAULT_PARENT_PIN.equals(getParentPin());
    }

    /** 某个 PIN 是否等于出厂默认值（默认 PIN 不允许用于 Web 远程，见 DECISIONS D-02）。 */
    public static boolean isDefaultPinValue(String pin) {
        return DEFAULT_PARENT_PIN.equals(pin == null ? "" : pin.trim());
    }

    // --- PIN 防暴力尝试 ---
    public boolean isPinLocked() {
        return System.currentTimeMillis() < prefs.getLong(KEY_PIN_LOCK_UNTIL, 0);
    }

    public long getPinLockRemainingMillis() {
        long until = prefs.getLong(KEY_PIN_LOCK_UNTIL, 0);
        return Math.max(0, until - System.currentTimeMillis());
    }

    public void recordPinFailure() {
        int fails = prefs.getInt(KEY_PIN_FAIL_COUNT, 0) + 1;
        if (fails >= MAX_PIN_FAILS) {
            prefs.edit()
                    .putInt(KEY_PIN_FAIL_COUNT, 0)
                    .putLong(KEY_PIN_LOCK_UNTIL, System.currentTimeMillis() + PIN_LOCKOUT_MS)
                    .apply();
        } else {
            prefs.edit().putInt(KEY_PIN_FAIL_COUNT, fails).apply();
        }
    }

    public void resetPinFailures() {
        prefs.edit().putInt(KEY_PIN_FAIL_COUNT, 0).putLong(KEY_PIN_LOCK_UNTIL, 0).apply();
    }

    // --- 自由窗口计时：复用原计时机制（wall clock + 单调时钟双基准） ---
    public void startTimer(int minutes) {
        synchronized (TIMER_LOCK) {
            startTimerLocked(minutes);
        }
    }

    private void startTimerLocked(int minutes) {
        long now = System.currentTimeMillis();
        long duration = (long) minutes * 60 * 1000;
        prefs.edit()
                .putLong(KEY_TIMER_END_TIME, now + duration)
                .putLong(KEY_TIMER_END_ELAPSED, SystemClock.elapsedRealtime() + duration)
                .putLong(KEY_TIMER_PAUSE_AT, 0)
                .putLong(KEY_TIMER_PAUSE_ELAPSED, 0)
                .putBoolean(KEY_TIMER_ACTIVE, true)
                .putBoolean(KEY_IS_LOCKED, false)
                .apply();
    }

    public void stopTimer() {
        synchronized (TIMER_LOCK) {
            stopTimerLocked();
        }
    }

    private void stopTimerLocked() {
        prefs.edit()
                .putBoolean(KEY_TIMER_ACTIVE, false)
                .putLong(KEY_TIMER_END_TIME, 0)
                .putLong(KEY_TIMER_END_ELAPSED, 0)
                .putLong(KEY_TIMER_PAUSE_AT, 0)
                .putLong(KEY_TIMER_PAUSE_ELAPSED, 0)
                .apply();
    }

    public boolean isTimerExpired() {
        return isTimerActive() && getRemainingMillis() <= 0;
    }

    /**
     * 重启后 elapsedRealtime 会归零，旧基准不再可比：用 wall clock 的剩余时长重建单调基准。
     * 只在开机时调用，避免把「系统时间被改」误当成重启。
     */
    public void rebaseTimerElapsed() {
        if (!isTimerActive()) return;
        long pauseAt = prefs.getLong(KEY_TIMER_PAUSE_AT, 0);
        boolean paused = pauseAt > 0;
        // 暂停中重启：剩余时长以「暂停时刻」冻结，而不是按当前墙钟继续扣
        long remaining = paused
                ? Math.max(0, getTimerEndTime() - pauseAt)
                : Math.max(0, getTimerEndTime() - System.currentTimeMillis());
        SharedPreferences.Editor editor = prefs.edit()
                .putLong(KEY_TIMER_END_ELAPSED, SystemClock.elapsedRealtime() + remaining);
        if (paused) {
            // elapsedRealtime 归零后旧基准不可比，换成当前基准，resume 时 delta 才不为 0
            editor.putLong(KEY_TIMER_PAUSE_ELAPSED, SystemClock.elapsedRealtime());
        }
        editor.apply();
    }

    // --- 知识点掌握度（进度模型） ---
    public String getMasteryJson() {
        return prefs.getString(KEY_MASTERY, "{}");
    }

    /** 本地选题目：最近题目与知识点轮次。 */
    public String getSelectionJson() {
        return prefs.getString("selection_json", "{}");
    }

    public void setSelectionJson(String value) {
        prefs.edit().putString("selection_json",
                value == null || value.isEmpty() ? "{}" : value).apply();
    }

    /**
     * 记录一次答题结果，更新知识点掌握度(0~1)：
     * 答对 +0.15（封顶1），答错 -0.2（保底0）。
     */
    public void recordAnswer(String knowledge, boolean correct) {
        if (knowledge == null || knowledge.isEmpty()) return;
        JSONObject m;
        try {
            m = new JSONObject(prefs.getString(KEY_MASTERY, "{}"));
        } catch (Exception e) {
            m = new JSONObject();
        }
        double v = m.optDouble(knowledge, 0.5);
        v = correct ? Math.min(1.0, v + 0.15) : Math.max(0.0, v - 0.2);
        try {
            m.put(knowledge, v);
        } catch (Exception ignore) {
        }
        prefs.edit().putString(KEY_MASTERY, m.toString()).apply();
    }

    /**
     * 旧版通过启用 HOME 别名（LockScreenHome）来拦截 HOME 键。
     * 该别名会在锁屏/解锁时反复启用、禁用，导致系统每次开机都弹「选择桌面应用」，
     * 而且包内存在 HOME 组件时部分电视桌面会把本应用从应用列表里隐藏。
     * v5 起已移除该别名，保留空实现兼容旧调用。
     */
    public void setHomeAliasEnabled(Context context, boolean enabled) {
        // no-op：不再动态切换 HOME 组件
    }

    // --- 桌面模式（KidsHomeAlias，默认关闭） ---

    private static final String HOME_ALIAS = "com.kidslock.app.KidsHomeAlias";
    private static final String KEY_HOME_MODE_ENABLED_AT = "home_mode_enabled_at";

    /** 桌面模式是否已开启（KidsHomeAlias 组件是否启用）。 */
    public boolean isHomeModeEnabled() {
        try {
            int state = appContext.getPackageManager().getComponentEnabledSetting(
                    new ComponentName(appContext, HOME_ALIAS));
            return state == PackageManager.COMPONENT_ENABLED_STATE_ENABLED;
        } catch (Exception e) {
            return false;
        }
    }

    /** 启用/禁用桌面模式：启用后才把 KidsHomeAlias 注册成 HOME 候选。 */
    public void setHomeModeEnabled(boolean enabled) {
        try {
            appContext.getPackageManager().setComponentEnabledSetting(
                    new ComponentName(appContext, HOME_ALIAS),
                    enabled ? PackageManager.COMPONENT_ENABLED_STATE_ENABLED
                            : PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                    PackageManager.DONT_KILL_APP);
            if (enabled) setHomeModeEnabledAt(System.currentTimeMillis());
        } catch (Exception ignore) {
        }
    }

    public void setHomeModeEnabledAt(long at) {
        prefs.edit().putLong(KEY_HOME_MODE_ENABLED_AT, at).apply();
    }

    public long getHomeModeEnabledAt() {
        return prefs.getLong(KEY_HOME_MODE_ENABLED_AT, 0);
    }
}
