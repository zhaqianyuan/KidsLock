package com.kidslock.app;

import android.content.Context;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;

/**
 * 通用题库：
 *  - 离线：从 assets/questions.json 加载内置题库；
 *  - 在线：从 NAS 后台 /api/next 拉题（后台已完成弱项优先选题），/api/submit 回传进度。
 *
 * 在线任何失败（超时/404/JSON 异常）均返回 null / 静默失败，由调用方回退内置题库，
 * 保证断网时仍可用。所有网络方法均在后台线程执行（Android 6.0+ 禁止主线程网络）。
 */
public class QuestionBank {

    private static final String TAG = "QuestionBank";
    private static final int CONNECT_TIMEOUT_MS = 4000;
    private static final int READ_TIMEOUT_MS = 6000;

    private static final List<String> PRIMARY_SUBJECTS =
            Arrays.asList("语文", "数学", "英语", "地理", "生物", "道德与法治");
    private static final List<String> JUNIOR_SUBJECTS =
            Arrays.asList("语文", "数学", "英语", "历史", "地理", "生物", "物理", "化学", "道德与法治");

    /** 1–6 年级：学科 → 可选教材版本。 */
    private static final Map<String, List<String>> PRIMARY_EDITIONS = new LinkedHashMap<>();
    /** 7–9 年级（初一–初三）：学科 → 可选教材版本。 */
    private static final Map<String, List<String>> JUNIOR_EDITIONS = new LinkedHashMap<>();

    static {
        PRIMARY_EDITIONS.put("语文", Arrays.asList("人教版"));
        PRIMARY_EDITIONS.put("数学", Arrays.asList(
                "人教版", "苏教版", "沪教版", "北师大版", "冀教版",
                "青岛版", "西南大学版", "北京版", "鲁教版"));
        PRIMARY_EDITIONS.put("英语", Arrays.asList(
                // 题库里存在「人教版PEP」这个写法，必须列出来（复审 N-64）
                "人教版", "人教版PEP", "译林版", "沪教版", "外研版", "教科版", "北师大版",
                "冀教版", "北京版", "鲁科版", "湘教版", "粤教版", "川教版",
                "重大版", "湘少版", "接力版", "闽教版", "科普版",
                "辽师大版", "陕旅版", "清华版"));
        PRIMARY_EDITIONS.put("地理", Arrays.asList("鲁教版", "中图版"));
        PRIMARY_EDITIONS.put("生物", Arrays.asList("鲁科版"));
        PRIMARY_EDITIONS.put("道德与法治", Arrays.asList("人教版"));

        JUNIOR_EDITIONS.put("语文", Arrays.asList("人教版"));
        JUNIOR_EDITIONS.put("数学", Arrays.asList(
                "人教版", "苏科版", "沪教版", "北师大版", "鲁教版", "冀教版",
                "浙教版", "沪科版", "青岛版", "北京版", "湘教版", "华东师大版"));
        JUNIOR_EDITIONS.put("英语", Arrays.asList(
                "人教版", "译林版", "沪教版", "沪外教版", "外研版",
                "教科版", "北师大版", "鲁教版", "冀教版", "仁爱版"));
        JUNIOR_EDITIONS.put("历史", Arrays.asList("人教版"));
        JUNIOR_EDITIONS.put("地理", Arrays.asList(
                "人教版", "鲁教版", "中图版", "湘教版", "粤教版",
                "商务版", "晋教版", "仁爱版"));
        JUNIOR_EDITIONS.put("生物", Arrays.asList(
                "人教版", "苏教版", "苏科版", "沪教版", "北师大版",
                "北京版", "鲁科版", "冀少版", "济南版"));
        JUNIOR_EDITIONS.put("物理", Arrays.asList(
                "人教版", "苏科版", "沪科版", "教科版", "鲁科版", "北师大版"));
        JUNIOR_EDITIONS.put("化学", Arrays.asList(
                "人教版", "沪科版", "沪教版", "鲁教版", "科粤版",
                "北京版", "仁爱版"));
        JUNIOR_EDITIONS.put("道德与法治", Arrays.asList("人教版"));
    }

    public static class Question {
        public String id;
        public String subject;
        public int grade;
        public String edition;
        public String unit;
        public String knowledge;
        public String type;
        public String stem;
        public List<String> options = new ArrayList<>();
        public String answer;
        public String explanation;
    }

    private final List<Question> all = new ArrayList<>();
    private final Random random = new Random();
    private String lastSelectionJson = "{}";

    // ==================== 离线：assets ====================

    /** 从可写内置题库加载；没有可写副本时从 assets 初始化。 */
    public static QuestionBank loadFromAssets(Context context) {
        QuestionBank bank = new QuestionBank();
        try {
            String text = BuiltinBank.loadRaw(context);
            if (text != null) {
                bank.parse(text);
                return bank;
            }
        } catch (Exception e) {
            Log.e(TAG, "load builtin failed", e);
            // 半解析的题目先清掉，避免回退 asset 后同一道题在池子里出现两次
            bank.all.clear();
        }
        try {
            InputStream is = context.getAssets().open("questions.json");
            StringBuilder sb = new StringBuilder();
            try (BufferedReader r = new BufferedReader(new InputStreamReader(is, StandardCharsets.UTF_8))) {
                String line;
                while ((line = r.readLine()) != null) sb.append(line);
            }
            bank.parse(sb.toString());
        } catch (Exception e) {
            Log.e(TAG, "load assets failed", e);
        }
        return bank;
    }

    private void parse(String json) throws Exception {
        JSONObject root = new JSONObject(json);
        JSONArray arr = root.getJSONArray("questions");
        int skipped = 0;
        for (int i = 0; i < arr.length(); i++) {
            // 单条坏题只跳过它，不要把整份自定义题库判死（复审 N-14）
            try {
                all.add(parseQuestion(arr.getJSONObject(i)));
            } catch (Exception e) {
                skipped++;
                Log.w(TAG, "skip bad question #" + i + ": " + e.getMessage());
            }
        }
        if (skipped > 0) Log.w(TAG, "parsed with " + skipped + " skipped question(s)");
    }

    private static Question parseQuestion(JSONObject o) throws Exception {
        Question q = new Question();
        q.id = o.optString("id");
        q.subject = o.optString("subject");
        q.grade = o.optInt("grade");
        q.edition = o.optString("edition");
        q.unit = o.optString("unit");
        q.knowledge = o.optString("knowledge");
        q.type = o.optString("type");
        q.stem = o.optString("stem");
        q.answer = o.optString("answer");
        q.explanation = o.optString("explanation");
        JSONArray opts = o.optJSONArray("options");
        if (opts != null) {
            for (int j = 0; j < opts.length(); j++) q.options.add(opts.getString(j));
        }
        return q;
    }

    // ==================== 在线：NAS 后台 ====================

    /**
     * 从后台拉取一轮题目（后台已按弱项优先选好）。成功返回题目列表，失败返回 null。
     * 必须在后台线程调用。
     */
    public static List<Question> fetchRoundFromServer(String baseUrl, String childId,
                                                      int grade, String edition, int count) {
        return fetchRoundFromServer(baseUrl, childId, grade, edition, count, null);
    }

    /**
     * 带学科参数的版本：服务端支持 subjects 时提前过滤；旧服务端会忽略该参数，
     * 客户端仍会按学科/版本二次过滤。
     */
    public static List<Question> fetchRoundFromServer(String baseUrl, String childId,
                                                      int grade, String edition, int count,
                                                      List<String> subjects) {
        HttpURLConnection conn = null;
        try {
            String subjectParam = buildSubjectsParam(subjects);
            String url = normalizeBase(baseUrl) + "/api/next?child_id=" + enc(childId)
                    + "&count=" + count + "&grade=" + grade + "&edition=" + enc(edition)
                    + "&edition_match=prefix"
                    + subjectParam;
            conn = (HttpURLConnection) new URL(url).openConnection();
            conn.setRequestMethod("GET");
            conn.setConnectTimeout(CONNECT_TIMEOUT_MS);
            conn.setReadTimeout(READ_TIMEOUT_MS);
            int code = conn.getResponseCode();
            if (code != 200) {
                Log.w(TAG, "fetchRound HTTP " + code);
                return null;
            }
            String body = readAll(conn.getInputStream());
            JSONObject root = new JSONObject(body);
            JSONArray arr = root.getJSONArray("questions");
            List<Question> out = new ArrayList<>();
            for (int i = 0; i < arr.length(); i++) {
                try {
                    out.add(parseQuestion(arr.getJSONObject(i)));
                } catch (Exception e) {
                    Log.w(TAG, "skip bad online question #" + i + ": " + e.getMessage());
                }
            }
            return out.isEmpty() ? null : out;
        } catch (Exception e) {
            Log.w(TAG, "fetchRoundFromServer failed: " + e.getMessage());
            return null;
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    /**
     * 回传答题结果到后台（更新掌握度）。resultsJson 形如 [{"knowledge":..,"correct":true}]。
     * 静默失败，不影响本地解锁。必须在后台线程调用。
     */
    public static void submitResults(String baseUrl, String childId, String resultsJson) {
        submitResults(baseUrl, childId, resultsJson, null);
    }

    /** 可选附带今日统计，旧服务端会忽略。 */
    public static void submitResults(String baseUrl, String childId, String resultsJson, String statsJson) {
        HttpURLConnection conn = null;
        try {
            String url = normalizeBase(baseUrl) + "/api/submit";
            conn = (HttpURLConnection) new URL(url).openConnection();
            conn.setRequestMethod("POST");
            conn.setDoOutput(true);
            conn.setConnectTimeout(CONNECT_TIMEOUT_MS);
            conn.setReadTimeout(READ_TIMEOUT_MS);
            conn.setRequestProperty("Content-Type", "application/x-www-form-urlencoded; charset=UTF-8");
            String body = "child_id=" + enc(childId) + "&results=" + enc(resultsJson);
            if (statsJson != null && !statsJson.isEmpty()) {
                body += "&stats=" + enc(statsJson);
            }
            try (OutputStream os = conn.getOutputStream()) {
                os.write(body.getBytes(StandardCharsets.UTF_8));
            }
            conn.getResponseCode();
        } catch (Exception e) {
            Log.w(TAG, "submitResults failed: " + e.getMessage());
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    private static String readAll(InputStream is) throws Exception {
        StringBuilder sb = new StringBuilder();
        try (BufferedReader r = new BufferedReader(new InputStreamReader(is, StandardCharsets.UTF_8))) {
            String line;
            while ((line = r.readLine()) != null) sb.append(line);
        }
        return sb.toString();
    }

    private static String normalizeBase(String baseUrl) {
        String u = baseUrl == null ? "" : baseUrl.trim();
        if (u.isEmpty()) return "";
        if (!u.startsWith("http://") && !u.startsWith("https://")) u = "http://" + u;
        while (u.endsWith("/")) u = u.substring(0, u.length() - 1);
        return u;
    }

    private static String buildSubjectsParam(List<String> subjects) {
        if (subjects == null || subjects.isEmpty()) return "";
        StringBuilder sb = new StringBuilder();
        for (String s : subjects) {
            if (s == null || s.isEmpty()) continue;
            if (sb.length() > 0) sb.append(',');
            sb.append(s);
        }
        return sb.length() == 0 ? "" : "&subjects=" + enc(sb.toString());
    }

    private static String enc(String s) {
        try {
            return URLEncoder.encode(s == null ? "" : s, "UTF-8");
        } catch (Exception e) {
            return "";
        }
    }

    // ==================== 选题（离线用） ====================

    /** 年级 → 科目集（小学语数英；初中主科）。 */
    public List<String> gradeSubjects(int grade) {
        return grade <= 6 ? new ArrayList<>(PRIMARY_SUBJECTS) : new ArrayList<>(JUNIOR_SUBJECTS);
    }

    /**
     * 题目是否命中出题范围：学科多选 + 每学科版本。
     * editions 为空或某学科没有条目 / 值为 "" 时表示"任意版本"。
     */
    public static boolean matchesScope(Question q, List<String> subjects, Map<String, String> editions) {
        if (subjects != null && !subjects.contains(q.subject)) return false;
        if (editions != null) {
            String edition = editions.get(q.subject);
            if (edition != null && !edition.isEmpty()) {
                String actual = q.edition == null ? "" : q.edition;
                if (!actual.startsWith(edition)) return false;
            }
        }
        return true;
    }

    /** 在线题目按同一套范围规则再筛一次（含年级校验）。 */
    public static List<Question> filterScope(List<Question> in, int grade,
                                             List<String> subjects,
                                             Map<String, String> editions) {
        List<Question> out = new ArrayList<>();
        if (in == null) return out;
        for (Question q : in) {
            if (q.grade == grade && matchesScope(q, subjects, editions)) out.add(q);
        }
        return out;
    }

    /** 兼容旧调用：不校验年级。 */
    public static List<Question> filterScope(List<Question> in, List<String> subjects,
                                             Map<String, String> editions) {
        List<Question> out = new ArrayList<>();
        if (in == null) return out;
        for (Question q : in) {
            if (matchesScope(q, subjects, editions)) out.add(q);
        }
        return out;
    }

    /** 某年级某学科的可选教材版本（按年级固定列表，不依赖题库内容）。 */
    public List<String> editionsForSubject(int grade, String subject) {
        Map<String, List<String>> map = grade <= 6 ? PRIMARY_EDITIONS : JUNIOR_EDITIONS;
        List<String> list = map.get(subject);
        return list == null ? new ArrayList<String>() : new ArrayList<>(list);
    }

    /** 兼容旧调用：返回该学科在 1–9 年级出现过的版本并集。 */
    public List<String> editionsForSubject(String subject) {
        LinkedHashSet<String> set = new LinkedHashSet<>();
        List<String> primary = PRIMARY_EDITIONS.get(subject);
        if (primary != null) set.addAll(primary);
        List<String> junior = JUNIOR_EDITIONS.get(subject);
        if (junior != null) set.addAll(junior);
        return new ArrayList<>(set);
    }

    private List<Question> filter(int grade, List<String> subjects, Map<String, String> editions) {
        List<Question> out = new ArrayList<>();
        for (Question q : all) {
            if (q.grade != grade) continue;
            if (!matchesScope(q, subjects, editions)) continue;
            out.add(q);
        }
        return out;
    }

    /** 本地题库在指定范围内的题目数量（用于设置页覆盖提示）。 */
    public int countForScope(int grade, List<String> subjects, Map<String, String> editions) {
        return filter(grade, subjects, editions).size();
    }

    /** 本地某学科候选：strict=指定版本；any=任意版本。 */
    public List<Question> localCandidates(int grade, String subject, String edition, boolean anyEdition) {
        Map<String, String> scope = new LinkedHashMap<>();
        scope.put(subject, anyEdition ? "" : (edition == null ? "" : edition));
        return filter(grade, Collections.singletonList(subject), scope);
    }

    /** 在线题库按学科统计：strict=指定版本数量，any=该科任意版本数量。失败返回 null。 */
    public static Map<String, int[]> fetchAvailability(String baseUrl, int grade,
                                                       List<String> subjects, String editionParam) {
        HttpURLConnection conn = null;
        try {
            String url = normalizeBase(baseUrl) + "/api/availability?grade=" + grade
                    + "&edition=" + enc(editionParam)
                    + "&edition_match=prefix"
                    + buildSubjectsParam(subjects);
            conn = (HttpURLConnection) new URL(url).openConnection();
            conn.setRequestMethod("GET");
            conn.setConnectTimeout(3000);
            conn.setReadTimeout(4000);
            if (conn.getResponseCode() != 200) return null;
            JSONObject root = new JSONObject(readAll(conn.getInputStream()));
            JSONArray arr = root.getJSONArray("subjects");
            Map<String, int[]> out = new LinkedHashMap<>();
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.getJSONObject(i);
                out.put(o.optString("subject"), new int[]{
                        o.optInt("strict", 0), o.optInt("any", 0)});
            }
            return out;
        } catch (Exception e) {
            Log.w(TAG, "fetchAvailability failed: " + e.getMessage());
            return null;
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    /**
     * 抽取一轮题目（默认 count 道），弱项优先。
     * masteryJson: { "知识点": 掌握度0~1 }
     */
    public List<Question> getRound(int grade, List<String> subjects, Map<String, String> editions,
                                   int count, String masteryJson) {
        JSONObject mastery = new JSONObject();
        try {
            if (masteryJson != null) mastery = new JSONObject(masteryJson);
        } catch (Exception ignore) {
        }

        // 严格范围：年级 + 学科 + 版本；不足时只放宽版本，不放宽学科/年级
        List<Question> strict = filter(grade, subjects, editions);
        List<Question> relaxed = filter(grade, subjects, null);
        Set<String> pickedIds = new HashSet<>();
        List<Question> picked = new ArrayList<>();
        pickWeighted(strict, count, mastery, pickedIds, picked);
        if (picked.size() < count) {
            pickWeighted(relaxed, count - picked.size(), mastery, pickedIds, picked);
        }
        return picked;
    }

    private void pickWeighted(List<Question> pool, int need, JSONObject mastery,
                              Set<String> pickedIds, List<Question> out) {
        if (pool == null || need <= 0) return;
        List<Question> working = new ArrayList<>();
        for (Question q : pool) {
            String key = questionKey(q);
            if (key.isEmpty() || !pickedIds.contains(key)) working.add(q);
        }
        for (int n = 0; n < need && !working.isEmpty(); n++) {
            double totalW = 0;
            double[] weights = new double[working.size()];
            for (int i = 0; i < working.size(); i++) {
                Question q = working.get(i);
                double m = mastery.optDouble(q.knowledge, 0.5);
                weights[i] = Math.max(0.05, 1.0 - m);
                totalW += weights[i];
            }
            double r = random.nextDouble() * totalW;
            int idx = working.size() - 1;
            for (int i = 0; i < weights.length; i++) {
                r -= weights[i];
                if (r <= 0) {
                    idx = i;
                    break;
                }
            }
            Question chosen = working.remove(idx);
            String key = questionKey(chosen);
            if (!key.isEmpty()) pickedIds.add(key);
            Collections.shuffle(chosen.options, random);
            out.add(chosen);
        }
    }

    private static String questionKey(Question q) {
        if (q == null) return "";
        if (q.id != null && !q.id.isEmpty()) return q.id;
        return (q.subject == null ? "" : q.subject) + "|" + (q.stem == null ? "" : q.stem);
    }

    public int size() {
        return all.size();
    }
}
