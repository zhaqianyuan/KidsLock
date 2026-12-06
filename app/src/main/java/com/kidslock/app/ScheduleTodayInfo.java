package com.kidslock.app;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.List;

/**
 * 日程「今天」的只读视图：Web 运行模式卡片和 TV 设置页摘要共用。
 * 只负责数据，不拼任何 UI 文案。
 */
public final class ScheduleTodayInfo {

    public static final class Slot {
        public final String start;
        public final String end;
        /** child / parent */
        public final String mode;
        final int startMinute;
        final int endMinute;

        Slot(int startMinute, int endMinute, String mode) {
            this.startMinute = startMinute;
            this.endMinute = endMinute;
            this.start = formatMinute(startMinute);
            this.end = formatMinute(endMinute);
            this.mode = "PARENT".equals(mode) ? "parent" : "child";
        }
    }

    public final String dayKey;
    public final List<Slot> slots;
    public final Slot current;
    public final Slot next;
    public final boolean dailyIndependent;
    public final boolean dailyEnabled;
    public final int dailyMinutes;
    public final long dailyUsedSeconds;
    public final long dailyRemainingSeconds;
    public final boolean challengeIndependent;
    public final boolean challengeEnabled;
    public final int challengeQuestions;
    public final int challengeMaxWrong;
    public final int rewardMinutes;
    public final boolean rewardLimitEnabled;
    public final int rewardLimit;
    public final int rewardsUsed;

    private ScheduleTodayInfo(String dayKey, List<Slot> slots, Slot current, Slot next,
                              boolean dailyIndependent, boolean dailyEnabled, int dailyMinutes,
                              long dailyUsedSeconds, long dailyRemainingSeconds,
                              boolean challengeIndependent, boolean challengeEnabled,
                              int challengeQuestions, int challengeMaxWrong, int rewardMinutes,
                              boolean rewardLimitEnabled, int rewardLimit, int rewardsUsed) {
        this.dayKey = dayKey;
        this.slots = Collections.unmodifiableList(slots);
        this.current = current;
        this.next = next;
        this.dailyIndependent = dailyIndependent;
        this.dailyEnabled = dailyEnabled;
        this.dailyMinutes = dailyMinutes;
        this.dailyUsedSeconds = dailyUsedSeconds;
        this.dailyRemainingSeconds = dailyRemainingSeconds;
        this.challengeIndependent = challengeIndependent;
        this.challengeEnabled = challengeEnabled;
        this.challengeQuestions = challengeQuestions;
        this.challengeMaxWrong = challengeMaxWrong;
        this.rewardMinutes = rewardMinutes;
        this.rewardLimitEnabled = rewardLimitEnabled;
        this.rewardLimit = rewardLimit;
        this.rewardsUsed = rewardsUsed;
    }

    public static ScheduleTodayInfo from(PrefManager pref) {
        String dayKey = pref.currentScheduleDayKey();
        List<Slot> slots = new ArrayList<>();
        try {
            JSONObject root = new JSONObject(pref.getScheduleJson());
            JSONObject days = root.optJSONObject("days");
            JSONArray input = days == null ? null : days.optJSONArray(dayKey);
            if (input != null) {
                for (int i = 0; i < input.length(); i++) {
                    JSONObject item = input.optJSONObject(i);
                    if (item == null) continue;
                    int start = parseMinute(item.optString("start", ""));
                    int end = parseMinute(item.optString("end", ""));
                    if (start < 0 || end <= start) continue;
                    slots.add(new Slot(start, end, item.optString("mode", "CHILD")));
                }
            }
        } catch (Exception ignore) {
        }
        Collections.sort(slots, (a, b) -> Integer.compare(a.startMinute, b.startMinute));
        Calendar now = Calendar.getInstance();
        int minute = now.get(Calendar.HOUR_OF_DAY) * 60 + now.get(Calendar.MINUTE);
        Slot current = null;
        Slot next = null;
        for (Slot slot : slots) {
            if (current == null && minute >= slot.startMinute && minute < slot.endMinute) {
                current = slot;
            }
            if (next == null && slot.startMinute > minute) {
                next = slot;
            }
        }
        return new ScheduleTodayInfo(
                dayKey, slots, current, next,
                pref.hasDailyLimitOverrideToday(),
                pref.isDailyLimitEnabledToday(),
                pref.getDailyLimitMinutesToday(),
                pref.getDailyUsedSeconds(),
                pref.getDailyRemainingSeconds(),
                pref.hasChallengeOverrideToday(),
                pref.isChallengeEnabledToday(),
                pref.getChallengeQuestionsToday(),
                pref.getChallengeMaxWrongToday(),
                pref.getRewardMinutesToday(),
                pref.isChallengeRewardLimitEnabledToday(),
                pref.getChallengeRewardLimitToday(),
                pref.getDailyChallengeRewards());
    }

    public boolean hasSlots() {
        return !slots.isEmpty();
    }

    private static int parseMinute(String value) {
        try {
            String[] parts = value.trim().split(":");
            if (parts.length != 2) return -1;
            int h = Integer.parseInt(parts[0]);
            int m = Integer.parseInt(parts[1]);
            if (h < 0 || h > 23 || m < 0 || m > 59) return -1;
            return h * 60 + m;
        } catch (Exception e) {
            return -1;
        }
    }

    private static String formatMinute(int minutes) {
        return String.format(java.util.Locale.US, "%02d:%02d", minutes / 60, minutes % 60);
    }
}
