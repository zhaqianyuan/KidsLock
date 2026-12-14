"""第 3 批（P2）源码级护栏：防止已修的问题被后续改动悄悄改回去。"""

import json
import re
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
JAVA = ROOT / "app" / "src" / "main" / "java" / "com" / "kidslock" / "app"


def read(name):
    return (JAVA / name).read_text(encoding="utf-8")


class P2GuardsTest(unittest.TestCase):
    def test_overlay_only_mode_is_removed(self):
        """R-15：overlayOnlyMode 是死字段，已删除；不要再引回来。"""
        self.assertNotIn("overlayOnlyMode", read("LockService.java"))

    def test_logstore_upgrade_creates_indexes(self):
        """R-16：历史库升级时必须补索引，不能只在 onCreate 建。"""
        src = read("LogStore.java")
        start = src.index("public void onUpgrade")
        body = src[start:src.index("\n        }", start)]
        self.assertIn("idx_answer_started", body)
        self.assertIn("idx_app_opened", body)

    def test_badge_refresh_after_rotation(self):
        """旋转会重建布局，必须重新绘制徽章，否则新 View 默认 gone。"""
        src = read("LockScreenActivity.java")
        idx = src.index("public void onConfigurationChanged")
        body = src[idx:src.index("\n    }", idx)]
        self.assertIn("updateChallengeBadges()", body)

    def test_badge_period_uses_calendar_history(self):
        """集章期按日历周/月汇总，数据来自按日历史，不影响每日奖励计数。"""
        src = read("PrefManager.java")
        self.assertIn("badge_history", src)
        self.assertIn("Calendar.MONDAY", src)
        self.assertIn("getActualMaximum", src)
        self.assertIn("recordChallengeBadge", src)
        self.assertIn("BADGE_PERIOD_WEEK", src)

    def test_reward_exhausted_title(self):
        """奖励次数用完后，标题要改成「需家长解锁」的文案。"""
        src = read("LockScreenActivity.java")
        self.assertIn("lock_locked_daily_challenge_noreward", src)

    def test_portrait_layout_has_badges(self):
        """竖屏使用 layout-port，必须同样有徽章 View（否则竖屏永远不显示）。"""
        page = (ROOT / "app" / "src" / "main" / "res" / "layout-port"
                / "activity_lock_screen.xml").read_text(encoding="utf-8")
        self.assertIn("tvChallengeBadges", page)
        self.assertIn('android:layout_gravity="center"', page)

    def test_badges_overlay_without_inset(self):
        """徽章改为覆盖显示，不再给主内容留白（避免题目被压缩）。"""
        src = read("LockScreenActivity.java")
        self.assertNotIn("applyBadgeInset", src)
        self.assertIn("bringToFront", src)

    def test_reward_limit_steps_stay_clickable(self):
        """只读时加减按钮也要可聚焦：不能按 limitOn/editable 直接禁用。"""
        src = read("MainActivity.java")
        self.assertNotIn("setEnabled(limitOn && editable)", src)
        self.assertIn("btnChallengeRewardLimitMinus.setEnabled(true)", src)

    def test_challenge_wrong_below_questions(self):
        """允许错题数必须小于挑战题数：读取/写入/UI 三处都要夹。"""
        pref = read("PrefManager.java")
        self.assertIn("getChallengeQuestions() - 1", pref)
        main = read("MainActivity.java")
        self.assertIn("challenge_wrong_must_be_less", main)
        web = read("WebRemoteServer.java")
        self.assertIn("challengeQuestions - 1", web)

    def test_badge_visibility_switch(self):
        """答题徽章显示开关：只影响显示，不影响统计。"""
        pref = read("PrefManager.java")
        self.assertIn("challenge_badge_visible", pref)
        self.assertIn("isChallengeBadgeVisible", pref)
        lock = read("LockScreenActivity.java")
        self.assertIn("isChallengeBadgeVisible()", lock)
        web = read("WebRemoteServer.java")
        self.assertIn("setChallengeBadgeVisible", web)

    def test_interval_lock_modes(self):
        """间隔锁屏：三种模式 + 白名单，跳过后要重新计时且不影响每日限时。"""
        pref = read("PrefManager.java")
        self.assertIn("interval_lock_mode", pref)
        self.assertIn("interval_lock_whitelist", pref)
        self.assertIn("INTERVAL_MODE_WHITELIST", pref)
        svc = read("LockService.java")
        self.assertIn("skipIntervalLockAndRestart", svc)
        # 每日限时锁屏不能被跳过逻辑包住
        self.assertIn("Daily free watch limit reached", svc)

    def test_app_picker_reused_for_interval_and_title(self):
        """TV 设置页的白名单/关键词应用选择复用 AppPickerActivity。"""
        picker = read("AppPickerActivity.java")
        self.assertIn("MODE_INTERVAL", picker)
        self.assertIn("MODE_TITLE", picker)
        main = read("MainActivity.java")
        self.assertIn("openAppPicker(", main)
        self.assertIn("openIntervalWhitelistPicker", main)
        self.assertIn("openTitleAppsPicker", main)

    def test_web_app_picker_modal(self):
        """Web 应用选择统一为浮窗组件，页面不再各自内联搜索框。"""
        html = (ROOT / "app" / "src" / "main" / "assets" / "web-remote" / "settings.html").read_text(encoding="utf-8")
        content_tpl = (ROOT / "app" / "src" / "main" / "assets" / "web-remote"
                       / "section-content.html").read_text(encoding="utf-8")
        self.assertIn("app-picker-btn", content_tpl)
        self.assertIn("app-picker.js", html)
        self.assertNotIn("filterAppList('blockedApps'", html)
        java = read("WebRemoteServer.java")
        self.assertIn("/app-picker.js", java)
        self.assertIn("intervalapp_", java)

    def test_message_hint_is_realtime(self):
        dashboard = (ROOT / "app" / "src" / "main" / "assets" / "web-remote" / "dashboard.html").read_text(encoding="utf-8")
        self.assertIn("发送的消息会实时显示在电视上", dashboard)
        self.assertNotIn("答完/家长解锁后显示", dashboard)

    def test_app_picker_saves_immediately(self):
        """应用选择浮窗「完成」直接保存，不再依赖整页保存。"""
        java = read("WebRemoteServer.java")
        self.assertIn("/api/app/settings/apps", java)
        self.assertIn("handleAppListSave", java)
        js = (ROOT / "app" / "src" / "main" / "assets" / "web-remote" / "app-picker.js").read_text(encoding="utf-8")
        self.assertIn("/api/app/settings/apps", js)
        self.assertIn("X-CSRF-Token", js)
        html = (ROOT / "app" / "src" / "main" / "assets" / "web-remote" / "settings.html").read_text(encoding="utf-8")
        content_tpl = (ROOT / "app" / "src" / "main" / "assets" / "web-remote"
                       / "section-content.html").read_text(encoding="utf-8")
        for kind in ("blocked", "title"):
            self.assertIn("data-kind=" + kind, content_tpl)
        # 出题间隔的白名单按钮已随字段片段移到 assets 模板
        interval_tpl = (ROOT / "app" / "src" / "main" / "assets" / "web-remote"
                        / "section-interval.html").read_text(encoding="utf-8")
        self.assertIn("data-kind=interval", interval_tpl)

    def test_app_picker_cancel_and_scroll(self):
        """应用选择浮窗用取消按钮关闭，遮罩/浮窗自身不出现滚动条。"""
        js = (ROOT / "app" / "src" / "main" / "assets" / "web-remote" / "app-picker.js").read_text(encoding="utf-8")
        self.assertNotIn("app-picker-close", js)
        self.assertIn("data-act=cancel", js)
        css = (ROOT / "app" / "src" / "main" / "assets" / "web-remote" / "web.css").read_text(encoding="utf-8")
        self.assertIn("padding:6vh 16px;overflow:hidden", css)
        self.assertIn("max-height:88vh;overflow:hidden", css)
        self.assertIn("max-height:45vh;overflow-y:auto", css)

    def test_web_settings_buttons_and_subtitles(self):
        """应用选择按钮默认占满宽度，row 内才收缩；卡片子标题显式换行。"""
        css = (ROOT / "app" / "src" / "main" / "assets" / "web-remote" / "web.css").read_text(encoding="utf-8")
        self.assertIn(".app-picker-btn{padding:8px 18px", css)
        self.assertIn("width:100%", css)
        self.assertIn(".row .app-picker-btn{width:auto", css)
        self.assertIn(".card .sub-title{display:block", css)
        self.assertIn(".section-fields .subject{min-width:0", css)
        html = (ROOT / "app" / "src" / "main" / "assets" / "web-remote" / "settings.html").read_text(encoding="utf-8")
        content_tpl = (ROOT / "app" / "src" / "main" / "assets" / "web-remote"
                       / "section-content.html").read_text(encoding="utf-8")
        self.assertIn("<b class=sub-title>自定义桌面</b>", content_tpl)
        # 出题范围的子标题在 assets 片段模板里，字号与出题年级一致（同为 <b>）
        range_tpl = (ROOT / "app" / "src" / "main" / "assets" / "web-remote"
                     / "section-range.html").read_text(encoding="utf-8")
        self.assertIn("<b>出题学科与教材版本</b>", range_tpl)
        self.assertNotIn("class=sub-title", range_tpl)
        # 出题年级与出题学科分成两张卡片
        self.assertIn('data-field-section="range"', range_tpl)
        self.assertIn('data-field-section="range-subjects"', range_tpl)

    def test_local_update_via_web(self):
        """Web 设备维护卡片可上传 APK 本机升级。"""
        java = read("WebRemoteServer.java")
        self.assertIn("/api/app/update/inspect", java)
        self.assertIn("handleUpdateInspect", java)
        html = (ROOT / "app" / "src" / "main" / "assets" / "web-remote" / "settings.html").read_text(encoding="utf-8")
        self.assertIn('id="btnUpdate"', html)
        self.assertIn("id=\"updateModal\"", html)
        self.assertIn("updateInspect", html)
        self.assertIn("<b>本机升级</b>", html)

    def test_remote_update_client(self):
        """远程升级：权限、安装器、心跳结果上报、启动恢复检查齐全。"""
        manifest = (ROOT / "app" / "src" / "main" / "AndroidManifest.xml").read_text(encoding="utf-8")
        self.assertIn("REQUEST_INSTALL_PACKAGES", manifest)
        self.assertIn("UpdateResultReceiver", manifest)
        upd = read("UpdateManager.java")
        self.assertIn("PackageInstaller", upd)
        self.assertIn("SIGNATURE_MISMATCH", upd)
        self.assertIn("checkPending", upd)
        hb = read("DeviceHeartbeat.java")
        self.assertIn("update_result", hb)
        self.assertIn("onUpdateCommand", hb)
        boot = read("BootReceiver.java")
        self.assertIn("checkPending", boot)

    def test_web_css_legacy_compat(self):
        """Web CSS 不用旧内核不支持的新语法（inset / min() / max()）。"""
        css = (ROOT / "app" / "src" / "main" / "assets" / "web-remote" / "web.css").read_text(encoding="utf-8")
        self.assertNotIn("inset:", css)
        self.assertNotIn("min(", css)
        self.assertNotIn("max(", css)
        self.assertIn(".app-picker-overlay.open{display:block}", css)

    def test_web_settings_cards(self):
        """Web 设置页卡片化：分组顺序、提示位置、保存按钮在权限卡前。"""
        html = (ROOT / "app" / "src" / "main" / "assets" / "web-remote" / "settings.html").read_text(encoding="utf-8")
        self.assertIn("<b>运行模式</b>", html)
        self.assertIn('id="appModeCard"', html)
        # 分区卡片容器在权限状态卡前，且不再有整页保存按钮
        self.assertIn('id="sectionCards"', html)
        self.assertIn("{{section_cards_json}}", html)
        self.assertLess(html.index('id="sectionCards"'), html.index('id="permAccessibility"'))
        self.assertNotIn("{{section_cards}}", html)
        self.assertNotIn("{{save}}", html)
        # 关键词提示在列表后；白名单列表/提示已移到 assets 片段模板
        content_tpl = (ROOT / "app" / "src" / "main" / "assets" / "web-remote"
                       / "section-content.html").read_text(encoding="utf-8")
        self.assertLess(content_tpl.index("id=titleApps"), content_tpl.index("仅选中的应用参与标题关键词限制"))
        interval_tpl = (ROOT / "app" / "src" / "main" / "assets" / "web-remote"
                        / "section-interval.html").read_text(encoding="utf-8")
        self.assertLess(interval_tpl.index("id=intervalApps"),
                        interval_tpl.index("仅白名单模式生效"))
        # 不再有「关键词限制应用」小标题
        self.assertNotIn("<h3>{{title_apps_title}}", content_tpl)
        # 设备维护卡片不再有 ADB 标题与说明
        self.assertNotIn("web_adb_card_hint", read("WebRemoteServer.java"))

    def test_web_settings_section_fragments(self):
        """分区字段模板：出题范围不再留隐藏卡片，浮窗按分区请求服务端片段。"""
        html = (ROOT / "app" / "src" / "main" / "assets" / "web-remote" / "settings.html").read_text(encoding="utf-8")
        js = (ROOT / "app" / "src" / "main" / "assets" / "web-remote" / "settings.js").read_text(encoding="utf-8")
        # 页面只保留摘要卡，出题范围整张卡片已删除
        self.assertNotIn("id=secRange", html)
        self.assertNotIn("{{grade_select}}", html)
        self.assertNotIn("{{subject_rows}}", html)
        # 浮窗按分区取片段，年级切换走同一接口
        self.assertIn("'/settings/section/' + encodeURIComponent(name)", js)
        self.assertIn("loadRemoteSection(conf.remote, e.target.value)", js)
        # 关闭浮窗丢弃片段，不残留 DOM
        self.assertIn("body.innerHTML = ''", js)
        java = read("WebRemoteServer.java")
        self.assertIn('path.startsWith("/settings/section/")', java)
        self.assertIn("private String sectionFields(", java)
        self.assertIn("private String rangeFields(", java)
        # 出题间隔同样改为片段（间隔 + 答错后两张卡），页面不再有对应卡片
        self.assertNotIn("id=secInterval", html)
        self.assertNotIn("id=secWrong", html)
        self.assertIn("interval: {title: SETTINGS_TEXT.sections.interval, remote: 'interval'}", js)
        self.assertIn("private String intervalFields(", java)
        self.assertIn("intervalapp_", java)
        # 片段 HTML 回到 assets，Java 只组装 token（同一套 {{token}} 机制）
        assets = ROOT / "app" / "src" / "main" / "assets" / "web-remote"
        range_tpl = (assets / "section-range.html").read_text(encoding="utf-8")
        interval_tpl = (assets / "section-interval.html").read_text(encoding="utf-8")
        self.assertIn('class="card section-fields" data-field-section="range"', range_tpl)
        self.assertIn('data-field-section="interval"', interval_tpl)
        self.assertIn('data-field-section="wrong"', interval_tpl)
        self.assertIn('renderTemplate("web-remote/section-range.html"', java)
        self.assertIn('renderTemplate("web-remote/section-interval.html"', java)
        self.assertNotIn('class=\\"card section-fields\\"', java)
        # 每日限时 / 答题挑战 / 在线题库同样改为片段
        for key, sec_id in (("daily", "secDaily"), ("challenge", "secChallenge"), ("online", "secOnline")):
            self.assertNotIn("id=" + sec_id, html)
            self.assertIn("%s: {title: " % key, js)
            self.assertIn("remote: '%s'" % key, js)
        for method in ("dailyFields", "challengeFields", "onlineFields"):
            self.assertIn("private String " + method + "(", java)
        for tpl in ("section-daily.html", "section-challenge.html", "section-online.html"):
            self.assertTrue((assets / tpl).is_file(), tpl)
            self.assertIn('renderTemplate("web-remote/%s"' % tpl, java)
        # 内容限制：应用拦截 + 标题关键词两张卡
        for sec_id in ("secContentApps", "secContentTitle"):
            self.assertNotIn("id=" + sec_id, html)
        self.assertIn("content: {title: SETTINGS_TEXT.sections.content, remote: 'content'}", js)
        self.assertIn("private String contentFields(", java)
        self.assertTrue((assets / "section-content.html").is_file())
        self.assertIn('renderTemplate("web-remote/section-content.html"', java)
        # 六个分区都走片段后，页面里不再有隐藏卡片/搬运逻辑
        self.assertNotIn("settings-source", html)
        self.assertNotIn("hideSources", html)
        # 保存仍走分区接口，只写对应分区字段
        self.assertIn('if ("range".equals(section))', java)
        self.assertIn('if ("interval".equals(section))', java)
        self.assertIn("applySection(section, params)", java)

    def test_section_fragment_tokens_are_all_set(self):
        """片段模板里的每个 {{token}} 都必须由 Java 赋值，否则页面会漏出占位符。"""
        java = read("WebRemoteServer.java")
        assets = ROOT / "app" / "src" / "main" / "assets" / "web-remote"
        for tpl, method in (("section-range.html", "rangeFields"),
                            ("section-interval.html", "intervalFields"),
                            ("section-daily.html", "dailyFields"),
                            ("section-challenge.html", "challengeFields"),
                            ("section-online.html", "onlineFields"),
                            ("section-content.html", "contentFields")):
            text = (assets / tpl).read_text(encoding="utf-8")
            names = set(re.findall(r"\{\{(\w+)\}\}", text))
            self.assertTrue(names, tpl + " 没有任何 token")
            start = java.index("private String " + method)
            end = java.index("\n    }", start)
            body = java[start:end]
            missing = sorted(n for n in names if ('"%s"' % n) not in body)
            self.assertEqual([], missing, "%s 缺少 token：%s" % (tpl, missing))

    def test_interval_section_saves_unlock(self):
        """解锁题数输入框在出题间隔卡里，分区保存必须一起写（不能只出现在整页保存）。"""
        java = read("WebRemoteServer.java")
        start = java.index('if ("interval".equals(section))')
        end = java.index('if ("daily".equals(section))', start)
        body = java[start:end]
        self.assertIn("setUnlockCount", body)
        # 片段模板里保留解锁题数输入框
        interval_tpl = (ROOT / "app" / "src" / "main" / "assets" / "web-remote"
                        / "section-interval.html").read_text(encoding="utf-8")
        self.assertIn("name=unlock", interval_tpl)

    def test_section_card_summaries(self):
        """摘要卡由前端渲染：内容限制开关、每日限时限制/已看时长仍在卡片上。"""
        js = (ROOT / "app" / "src" / "main" / "assets" / "web-remote" / "settings-cards.js").read_text(encoding="utf-8")
        self.assertIn("appBlockPrefix", js)
        self.assertIn("dailyLimitPrefix", js)
        self.assertIn("watchedPrefix", js)
        self.assertIn("remainingSeconds", js)
        settings_js = (ROOT / "app" / "src" / "main" / "assets" / "web-remote" / "settings.js").read_text(encoding="utf-8")
        for key in ("appBlockPrefix:", "dailyLimitPrefix:", "watchedPrefix:"):
            self.assertIn(key, settings_js)
        java = read("WebRemoteServer.java")
        self.assertNotIn("private String sectionCards()", java)
        self.assertIn("sectionCardsJson", java)
        self.assertIn("getDailyLimitMinutes()", java)
        self.assertIn("getDailyTotalSeconds()", java)

    def test_schedule_modal_is_external_script(self):
        """日程浮窗脚本已抽到 assets/schedule.js；每次打开从已保存日程重建。"""
        html = (ROOT / "app" / "src" / "main" / "assets" / "web-remote" / "settings.html").read_text(encoding="utf-8")
        self.assertIn('<script src="/schedule.js?v=3"></script>', html)
        self.assertIn('id="scheduleData"', html)
        self.assertNotIn("function copyWeekdays()", html)
        js = (ROOT / "app" / "src" / "main" / "assets" / "web-remote" / "schedule.js").read_text(encoding="utf-8")
        self.assertIn("function copyDays(", js)
        self.assertIn("function validate(", js)
        self.assertIn("draft = clone(saved)", js)
        self.assertIn("root.openScheduleModal", js)
        # 行内文案集中到 TEXT 表，实时校验按天定位
        self.assertIn("var TEXT = {", js)
        self.assertIn("validateDayRows", js)
        self.assertIn("sched-day-error", js)
        css = (ROOT / "app" / "src" / "main" / "assets" / "web-remote" / "web.css").read_text(encoding="utf-8")
        self.assertIn(".sched-row-invalid{border-color:#e63946}", css)
        self.assertIn(".sched-day-error{", css)

    def test_schedule_errors_use_codes(self):
        """D-34：日程保存错误直接返回 code，不在 Java 里拼中文句子。"""
        java = read("WebRemoteServer.java")
        for code in ("SCHEDULE_TOO_LARGE", "SCHEDULE_INVALID_JSON", "SCHEDULE_OVERLAP",
                     "SCHEDULE_TIME_INVALID", "SCHEDULE_TIME_ORDER", "SCHEDULE_MODE_INVALID",
                     "SCHEDULE_DAILY_INVALID", "SCHEDULE_CHALLENGE_INVALID"):
            self.assertIn('"' + code + '"', java)
        self.assertNotIn('"日程数据过大"', java)
        self.assertNotIn('"同一天时段不能重叠"', java)
        self.assertNotIn("private static String dayLabel(", java)
        self.assertIn("MODE_INVALID", java)
        self.assertIn("UNKNOWN_SECTION", java)

    def test_web_remote_copy_text_tables(self):
        """D-34：设置页与选择器文案集中在页面/组件 TEXT 表（页面 JS 里）。"""
        settings_js = (ROOT / "app" / "src" / "main" / "assets" / "web-remote" / "settings.js").read_text(encoding="utf-8")
        self.assertIn("window.SETTINGS_TEXT = {", settings_js)
        for key in ("errors", "adb", "foreground", "update", "section", "mode", "sections", "flash"):
            self.assertIn("  " + key + ": {", settings_js)
        self.assertIn("SETTINGS_TEXT.adb.checking", settings_js)
        self.assertIn("SETTINGS_TEXT.update.sameVersionHint", settings_js)
        self.assertIn("SETTINGS_TEXT.sections.range", settings_js)
        picker = (ROOT / "app" / "src" / "main" / "assets" / "web-remote" / "app-picker.js").read_text(encoding="utf-8")
        self.assertIn("var PICKER_TEXT = {", picker)
        self.assertIn("PICKER_TEXT.saveFailedPrefix", picker)
        self.assertIn("PICKER_TEXT.countPrefix", picker)

    def test_settings_logic_is_external(self):
        """D-35：settings.html 只留数据注入，页面逻辑在 settings.js。"""
        pages = ROOT / "app" / "src" / "main" / "assets" / "web-remote"
        html = (pages / "settings.html").read_text(encoding="utf-8")
        self.assertIn('<script src="/settings.js?v=22"></script>', html)
        script_lines = 0
        for block in __import__("re").findall(r"<script(?![^>]*src)[^>]*>(.*?)</script>", html, __import__("re").S):
            script_lines += len([line for line in block.splitlines() if line.strip()])
        self.assertLessEqual(script_lines, 6, "settings.html 只允许数据注入脚本")
        js = (pages / "settings.js").read_text(encoding="utf-8")
        for fn in ("openPinModal", "openRebootModal", "openAdbModal", "openUpdateModal",
                   "openSectionModal", "loadRemoteSection"):
            self.assertIn(fn, js)
        self.assertNotIn("function openPinModal()", html)

    def test_section_dynamic_text_is_client_side(self):
        """D-35：覆盖统计与每日限时由前端渲染，Java 不再拼句子。"""
        java = read("WebRemoteServer.java")
        self.assertIn("coverageData", java)
        self.assertNotIn("coverageBlock", java)
        self.assertIn("coverage_json", java)
        self.assertIn("daily_remaining", java)
        self.assertNotIn("web_daily_remaining_prefix", java)
        self.assertNotIn("web_scope_quota", java)
        assets = ROOT / "app" / "src" / "main" / "assets" / "web-remote"
        range_tpl = (assets / "section-range.html").read_text(encoding="utf-8")
        self.assertIn("id=coverageData", range_tpl)
        self.assertIn("coverage_json", range_tpl)
        daily_tpl = (assets / "section-daily.html").read_text(encoding="utf-8")
        self.assertIn("id=dailyStatus", daily_tpl)
        self.assertIn("data-remaining", daily_tpl)
        js = (assets / "settings.js").read_text(encoding="utf-8")
        for fn in ("renderCoverage", "renderDaily", "SETTINGS_TEXT.coverage", "SETTINGS_TEXT.daily"):
            self.assertIn(fn, js)

    def test_logs_device_ops_renders_none(self):
        """日志页设备操作卡：没有重启记录时也要显示「上次重启：无」，不能留空。"""
        assets = ROOT / "app" / "src" / "main" / "assets" / "web-remote"
        html = (assets / "logs.html").read_text(encoding="utf-8")
        self.assertIn('id="lastRebootLine"', html)
        js = (assets / "logs.js").read_text(encoding="utf-8")
        self.assertIn("TEXT.lastRebootNone", js)
        self.assertIn("if (!reboot)", js)
        self.assertIn("DOMContentLoaded", js)
        self.assertIn("blockedSum:", js)
        self.assertIn("blockedPendingSum:", js)
        self.assertIn("tag(titles[0].blocked)", js)
        self.assertIn("tag(seg.blocked)", js)
        self.assertIn("tag-blocked tag-blocked-pending", js)
        self.assertIn("colgroup", js)

    def test_status_cards_client_side(self):
        """D-35：权限/诊断/设备卡状态由 settings.js 渲染，Java 不再拼卡片。"""
        java = read("WebRemoteServer.java")
        self.assertIn("cardsJson", java)
        for method in ("deviceCard", "permissionsCard", "diagnosticsCard"):
            self.assertNotIn("private String " + method + "(", java)
        assets = ROOT / "app" / "src" / "main" / "assets" / "web-remote"
        html = (assets / "settings.html").read_text(encoding="utf-8")
        self.assertIn('id="cardsData"', html)
        for key in ('id="permAccessibility"', 'id="diagnosticService"', 'id="deviceRebootState"'):
            self.assertIn(key, html)
        js = (assets / "settings.js").read_text(encoding="utf-8")
        for key in ("renderCards", "SETTINGS_TEXT.statusCards", "cardShow"):
            self.assertIn(key, js)

    def test_dashboard_text_is_client_side(self):
        """D-35：概览页今日/状态句子由 dashboard.js 渲染，Java 只给数据。"""
        java = read("WebRemoteServer.java")
        self.assertIn("dashboardJson", java)
        self.assertNotIn("web_today_answered", java)
        self.assertNotIn("web_playing_label", java)
        assets = ROOT / "app" / "src" / "main" / "assets" / "web-remote"
        html = (assets / "dashboard.html").read_text(encoding="utf-8")
        self.assertIn('id="dashboardData"', html)
        self.assertIn("/dashboard.js?v=7", html)
        self.assertIn('id="dashStatus"', html)
        self.assertIn('id="unlockForm"', html)
        self.assertNotIn('id="defaultPinWarning"', html)
        js = (assets / "dashboard.js").read_text(encoding="utf-8")
        for key in ("todayAnswered", "todayRounds", "dashVersion", "FLASH_TEXT",
                    "TEXT.mode + fill(TEXT.schedule"):
            self.assertIn(key, js)
        self.assertNotIn("schedule: '当前模式：", js)

    def test_flash_uses_codes(self):
        """D-34：flash 只传 code；页面用 FLASH_TEXT 渲染，不再由服务端拼 HTML。"""
        pages = ROOT / "app" / "src" / "main" / "assets" / "web-remote"
        for name in ("settings.html", "dashboard.html", "logs.html"):
            html = (pages / name).read_text(encoding="utf-8")
            self.assertIn('id="flashBox"', html, name)
            self.assertIn("{{flash_json}}", html, name)
            self.assertIn("/flash.js?v=2", html, name)
            self.assertIn('id="flashData"', html, name)
            self.assertNotIn("{{flash}}", html, name)
        settings_js = (pages / "settings.js").read_text(encoding="utf-8")
        self.assertIn("  flash: {", settings_js)
        self.assertIn("PIN_DEFAULT_NOT_ALLOWED", settings_js)
        java = read("WebRemoteServer.java")
        self.assertNotIn('tokens.put("flash"', java)
        self.assertIn('tokens.put("flash_json"', java)
        self.assertIn('"PIN_RETRY|"', java)
        self.assertNotIn("web_flash_saved", java)

    def test_settings_grouping(self):
        """间隔锁屏模式/白名单放在出题设置最前；关键词应用入口紧跟标题拦截开关。"""
        xml = (ROOT / "app" / "src" / "main" / "res" / "layout" / "activity_main.xml").read_text(encoding="utf-8")
        self.assertLess(xml.index("btnIntervalLockMode"), xml.index("tvInterval"))
        self.assertLess(xml.index("btnIntervalWhitelist"), xml.index("tvInterval"))
        self.assertGreater(xml.index("btnTitleApps"), xml.index("btnTitleBlockToggle"))

    def test_web_health_and_adb_api(self):
        """重启后探测 Web、ADB 状态/操作都走 JSON 接口；设置页不再探测 5555。"""
        java = read("WebRemoteServer.java")
        self.assertIn("/api/app/web-health", java)
        self.assertIn("/api/app/adb/status", java)
        self.assertIn("/api/app/adb", java)
        self.assertIn("handleAdbAction", java)
        html = (ROOT / "app" / "src" / "main" / "assets" / "web-remote" / "settings.html").read_text(encoding="utf-8")
        js = (ROOT / "app" / "src" / "main" / "assets" / "web-remote" / "settings.js").read_text(encoding="utf-8")
        self.assertIn("openAdbModal", js)
        self.assertIn("adbConfirm", html)
        self.assertIn("rebootConfirm", html)
        self.assertLess(html.index("id=adbPin"), html.index("id=adbConfirm"))
        self.assertLess(html.index("name=pin inputmode=numeric"), html.index("id=rebootConfirm"))

    def test_whitelist_accessibility_hint(self):
        """白名单模式要提示无障碍状态：TV 常驻小字 + Web 警告。"""
        xml = (ROOT / "app" / "src" / "main" / "res" / "layout" / "activity_main.xml").read_text(encoding="utf-8")
        self.assertIn("tvIntervalWhitelistHint", xml)
        main = read("MainActivity.java")
        self.assertIn("interval_whitelist_a11y_off", main)
        # Web 警告随出题间隔片段模板渲染
        interval_tpl = (ROOT / "app" / "src" / "main" / "assets" / "web-remote"
                        / "section-interval.html").read_text(encoding="utf-8")
        self.assertIn("whitelistA11yWarning", interval_tpl)
        self.assertIn("id=whitelistA11yWarning", interval_tpl)
        self.assertIn("interval_json", interval_tpl)
        self.assertIn("白名单需要无障碍权限", interval_tpl)

    def test_interval_whitelist_add_foreground(self):
        """Web 白名单支持加入当前前台应用（含无 launcher 入口的包）。"""
        java = read("WebRemoteServer.java")
        self.assertIn("/api/app/foreground-app", java)
        self.assertIn("handleIntervalWhitelist", java)
        interval_tpl = (ROOT / "app" / "src" / "main" / "assets" / "web-remote" / "section-interval.html").read_text(encoding="utf-8")
        self.assertIn("加入当前前台应用", interval_tpl)
        js = (ROOT / "app" / "src" / "main" / "assets" / "web-remote" / "settings.js").read_text(encoding="utf-8")
        self.assertIn("addForegroundApp", js)

    def test_adb_off_restore_guard(self):
        """关闭 ADB 后仍在监听且开关为关时，自动恢复开启并提示固件不支持。"""
        java = read("WebRemoteServer.java")
        self.assertIn("listeningBefore", java)
        self.assertIn("ADB_RESTORE_UNSUPPORTED", java)
        self.assertIn("ADB_RESTORE_FAILED", java)
        js = (ROOT / "app" / "src" / "main" / "assets" / "web-remote" / "settings.js").read_text(encoding="utf-8")
        self.assertIn("j.restored", js)
        self.assertIn("ADB_RESTORE_UNSUPPORTED", js)
        self.assertIn("ADB_RESTORE_FAILED", js)

    def test_device_card_merged(self):
        """ADB 合并进设备维护卡片；浮窗按钮为「尝试启用/尝试关闭」并按状态着色。"""
        java = read("WebRemoteServer.java")
        self.assertIn("cardsJson", java)
        self.assertNotIn('tokens.put("device_card"', java)
        html = (ROOT / "app" / "src" / "main" / "assets" / "web-remote" / "settings.html").read_text(encoding="utf-8")
        self.assertNotIn("{{adb_card}}", html)
        self.assertIn("modal-enable", html)
        self.assertIn("modal-danger", html)
        css = (ROOT / "app" / "src" / "main" / "assets" / "web-remote" / "web.css").read_text(encoding="utf-8")
        self.assertIn(".modal-actions button.modal-enable", css)
        self.assertIn(".modal-actions button.modal-danger", css)

    def test_challenge_mode_updates_mastery(self):
        """R-23：挑战模式分支要先更新本地掌握度，再走挑战判定。"""
        src = read("LockScreenActivity.java")
        idx = src.index("handleChallengeAnswer(correct, index)")
        window = src[max(0, idx - 400):idx]
        self.assertIn("recordAnswer(current.knowledge, correct)", window)


    def test_api_paths_are_app_namespaced(self):
        """App 专属 API 统一在 /api/app，内置题库页改为 /builtin-qbank。"""
        java = read("WebRemoteServer.java")
        for old in ("/api/web-sso", "/api/device/refresh", "/api/web-health",
                    "/api/debug/adb", "/api/foreground-app", "/api/settings/apps",
                    "/api/settings/interval-whitelist", "/api/update/inspect",
                    "/api/update/install"):
            self.assertNotIn('"' + old + '"', java, old)
        for new in ("/api/app/web-sso", "/api/app/refresh", "/api/app/web-health",
                    "/api/app/adb/status", "/api/app/adb", "/api/app/foreground-app",
                    "/api/app/settings/interval-whitelist", "/api/app/settings/apps",
                    "/api/app/update/inspect", "/api/app/update/install"):
            self.assertIn('"' + new + '"', java, new)
        self.assertIn("/builtin-qbank", java)
        self.assertNotIn('"/builtin-admin"', java)


    def test_settings_gate_dashboard_row_and_pin_flash(self):
        """未解锁时关键词/间隔白名单入口先弹 PIN；概览三按钮同排；PIN 提示分场景。"""
        main = read("MainActivity.java")
        self.assertIn(
            "private void openTitleAppsPicker() {\n        if (!requireEditMode()) return;",
            main)
        self.assertIn(
            "private void openIntervalWhitelistPicker() {\n        if (!requireEditMode()) return;",
            main)
        dash = (ROOT / "app" / "src" / "main" / "assets" / "web-remote" / "dashboard.html").read_text(encoding="utf-8")
        self.assertIn('class="mode-actions"', dash)
        for name in ("dashboard.html", "logs.html", "settings.html"):
            html = (ROOT / "app" / "src" / "main" / "assets" / "web-remote" / name).read_text(encoding="utf-8")
            self.assertNotIn("defaultPinWarning", html, name)
        js = (ROOT / "app" / "src" / "main" / "assets" / "web-remote" / "settings.js").read_text(encoding="utf-8")
        self.assertIn("PIN_WRONG: '家长 PIN 错误'", js)
        self.assertIn("REBOOT_PIN_WRONG: '家长 PIN 错误，已取消重启'", js)
        self.assertIn('setFlash(session, "REBOOT_PIN_WRONG")', read("WebRemoteServer.java"))
        dev = (ROOT / "shared" / "devices-common.js").read_text(encoding="utf-8")
        self.assertIn("typeof d.child_mode === 'boolean'", dev)


    def test_audit_mobile_scope_and_pager_rows(self):
        """审计表不再套用题库手机卡片样式；分页栏拆成 info/actions 两行。"""
        css = (ROOT / "shared" / "admin.css").read_text(encoding="utf-8")
        self.assertIn("#tableBox tbody td:nth-child(3)::before", css)
        self.assertNotIn("\n  tbody td:nth-child(3)::before", css)
        self.assertIn(".pager-info,.pager-actions", css)
        self.assertIn(".table-pager{flex-direction:column", css)
        js = (ROOT / "shared" / "admin-page.js").read_text(encoding="utf-8")
        self.assertIn("infoWrap.className = 'pager-info'", js)
        self.assertIn("actions.className = 'pager-actions'", js)
        audit = (ROOT / "shared" / "audit.css").read_text(encoding="utf-8")
        self.assertIn("attr(data-label)", audit)


    def test_update_upload_path_prefix(self):
        """本机升级 APK 上传必须命中 /api/app/update 前缀（2026-12-04 复审 R-01）。"""
        java = read("WebRemoteServer.java")
        self.assertEqual(java.count('path.startsWith("/api/app/update/")'), 2)
        self.assertNotIn('path.startsWith("/api/update/")', java)

    def test_desktop_apps_live_refresh(self):
        """保存桌面应用列表后，正在显示的桌面通过应用内广播立即重建。"""
        pref = (ROOT / "app" / "src" / "main" / "java" / "com" / "kidslock" / "app"
                / "PrefManager.java").read_text(encoding="utf-8")
        self.assertIn("ACTION_DESKTOP_APPS_CHANGED", pref)
        self.assertIn("notifyDesktopAppsChanged();", pref)
        home = (ROOT / "app" / "src" / "main" / "java" / "com" / "kidslock" / "app"
                / "KidsHomeActivity.java").read_text(encoding="utf-8")
        self.assertIn("ContextCompat.registerReceiver(this, appsChangedReceiver", home)
        self.assertIn("PrefManager.ACTION_DESKTOP_APPS_CHANGED", home)
        self.assertIn("buildAppList();", home)


    def test_web_ui_batch_2026_12_04(self):
        """审计 401 跳登录、概览锁屏/解锁布局、设备卡片按钮换行。"""
        audit = (ROOT / "shared" / "audit.js").read_text(encoding="utf-8")
        self.assertIn("res.status === 401", audit)
        self.assertIn("location.href = '/login'", audit)
        self.assertIn("/audit.js?v=6", (ROOT / "shared" / "audit-page.html").read_text(encoding="utf-8"))

        dash = (ROOT / "app" / "src" / "main" / "assets" / "web-remote" / "dashboard.html").read_text(encoding="utf-8")
        self.assertIn('class="lock-actions"', dash)
        self.assertIn("btn-danger", dash)
        self.assertLess(dash.index('action="/child-lock"'), dash.index('id="unlockForm"'))
        self.assertNotIn('action="/child-lock"', dash[dash.index('class="mode-actions"'):])
        self.assertIn('action=/reset-reward', dash)

        css = (ROOT / "app" / "src" / "main" / "assets" / "web-remote" / "web.css").read_text(encoding="utf-8")
        self.assertIn(".lock-actions", css)
        self.assertIn(".btn-danger", css)
        for page in ("dashboard.html", "login.html", "logs.html", "reboot.html", "settings.html"):
            self.assertIn("/web.css?v=27", (ROOT / "app" / "src" / "main" / "assets" / "web-remote" / page).read_text(encoding="utf-8"), page)

        devices = (ROOT / "shared" / "devices.css").read_text(encoding="utf-8")
        self.assertIn("grid-template-columns:repeat(5,minmax(0,1fr))", devices)
        self.assertIn("container-type:inline-size", devices)
        self.assertIn("@container (max-width: 660px)", devices)
        self.assertIn("grid-template-columns: repeat(auto-fit, minmax(120px, 1fr))", devices)
        self.assertIn("grid-template-columns: repeat(3, minmax(0, 1fr))", devices)
        self.assertIn("display: contents", devices)
        self.assertIn("/devices.css?v=16", (ROOT / "shared" / "devices-page.html").read_text(encoding="utf-8"))



    def test_app_only_error_codes_in_catalog(self):
        """App 专属错误码必须在 admin-messages.json 里有文案（2026-12-04 复审 R-02）。"""
        messages = json.loads((ROOT / "shared" / "admin-messages.json")
                              .read_text(encoding="utf-8"))
        codes = [
            "UPDATE_NOT_OWNER", "ADB_CONFIRM_REQUIRED", "ADB_PIN_LOCKED",
            "ADB_PIN_WRONG", "ADB_NOT_OWNER", "ADB_TOGGLE_FAILED",
            "ADB_RESTORE_FAILED", "INTERVAL_BAD_PACKAGE", "INTERVAL_SELF",
            "INTERVAL_APP_MISSING",
        ]
        missing = [code for code in codes if not messages.get("errors", {}).get(code)]
        self.assertEqual(missing, [])



    def test_nas_error_texts_are_cataloged(self):
        """NAS 错误文案必须走 devices-messages.json（2026-12-04 复审 R-03）。"""
        server = (ROOT / "server" / "server.py").read_text(encoding="utf-8")
        for text in ("失败日志不存在", "缺少设备 key", "sha256 无效", "服务端没有该 APK"):
            self.assertNotIn(text, server, text)
        dev = json.loads((ROOT / "shared" / "devices-messages.json")
                         .read_text(encoding="utf-8"))
        for key in ("KEY_REQUIRED", "LOG_NOT_FOUND"):
            self.assertTrue(dev.get("errors", {}).get(key), key)



    def test_schedule_tick_epoch_guard(self):
        """日程孩子时段首 tick 不得把 epoch 秒当观看增量（2026-12-04 事故）。"""
        lock = read("LockService.java")
        self.assertIn("MAX_TICK_DELTA_SECONDS", lock)
        self.assertIn("lastWatchTickAt <= 0", lock)
        self.assertIn("lastWatchTickAt = System.currentTimeMillis();", lock)
        pref = read("PrefManager.java")
        self.assertIn("sanitizeDailyTotals();", pref)
        self.assertIn("MAX_REASONABLE_DAILY_SECONDS", pref)
        self.assertIn("MAX_WATCH_DELTA_SECONDS", pref)



    def test_update_inspect_stages_temp_file(self):
        """R-11：本机升级先写临时文件并校验，通过后才替换 local.apk。"""
        java = read("WebRemoteServer.java")
        self.assertIn('"local.apk.tmp"', java)
        self.assertIn("packageOk", java)
        self.assertIn("signatureOk", java)
        self.assertIn("renameTo(apk)", java)



    def test_update_poll_timeout_and_manual_refresh(self):
        """升级后 health 轮询必须有超时/继续轮询/手动刷新，且原生有延迟重试。"""
        js = (ROOT / "app" / "src" / "main" / "assets" / "web-remote" / "settings.js").read_text(encoding="utf-8")
        self.assertIn("UPDATE_POLL_REQUEST_TIMEOUT_MS", js)
        self.assertIn("AbortController", js)
        self.assertIn("beginUpdatePolling", js)
        self.assertIn("showUpdateRefreshHint", js)
        html = (ROOT / "app" / "src" / "main" / "assets" / "web-remote" / "settings.html").read_text(encoding="utf-8")
        self.assertIn('id="updateRefresh"', html)
        self.assertIn("/settings.js?v=22", html)
        css = (ROOT / "app" / "src" / "main" / "assets" / "web-remote" / "web.css").read_text(encoding="utf-8")
        self.assertIn(".modal-actions button[hidden]", css)
        boot = read("BootReceiver.java")
        self.assertIn("ACTION_POST_UPDATE_RESTART", boot)
        update = read("UpdateManager.java")
        self.assertIn("scheduleWebRestart", update)
        self.assertIn("AlarmManager", update)



    def test_adb_tcp_unsupported_state(self):
        """ADB 开关已开但 5555 未监听时，提示固件未开启 TCP ADB 并禁用按钮。"""
        js = (ROOT / "app" / "src" / "main" / "assets" / "web-remote" / "settings.js").read_text(encoding="utf-8")
        self.assertIn("tcpUnsupported", js)
        self.assertIn("adbBlocked", js)
        self.assertIn("ADB_TCP_UNSUPPORTED", js)
        java = read("WebRemoteServer.java")
        self.assertIn("tcpUnsupported", java)
        self.assertIn("ADB_TCP_UNSUPPORTED", java)
        messages = json.loads((ROOT / "shared" / "admin-messages.json").read_text(encoding="utf-8"))
        self.assertIn("ADB_TCP_UNSUPPORTED", messages.get("errors", {}))



    def test_owner_badge_merge_and_uninstall_warning(self):
        """所有者只显示一枚；有所有者但未开启禁止卸载用黄色警告。"""
        js = (ROOT / "shared" / "devices-common.js").read_text(encoding="utf-8")
        self.assertIn("function ownerChip", js)
        self.assertIn("function uninstallChip", js)
        self.assertIn("owner: '所有者'", js)
        self.assertIn("未显式开启，建议开启；所有者通常仍可阻止卸载", js)
        self.assertIn("/devices-common.js?v=39", (ROOT / "shared" / "devices-page.html").read_text(encoding="utf-8"))
        readme = (ROOT / "README.md").read_text(encoding="utf-8")
        self.assertIn("| App 锁屏与答题 | 题库管理 | 集中管控 |", readme)
        shots = (ROOT / "docs" / "screenshots.md").read_text(encoding="utf-8")
        self.assertIn("## 6. 题库管理", shots)
        self.assertIn("### 集中管控", shots)


    def test_adb_grant_error_and_overlay_close_verify(self):
        """ADB 权限失败不能显示 undefined；关闭悬浮窗不能被误判为未生效。"""
        js = (ROOT / "shared" / "devices-common.js").read_text(encoding="utf-8")
        self.assertIn("TEXT.hints.failed + (e.message || e)", js)
        self.assertNotIn("TEXT.upgradeUi.failed", js)
        server = (ROOT / "server" / "server.py").read_text(encoding="utf-8")
        self.assertIn("(app_ok == on) and (granted == on)", server)
        self.assertIn("return app_ok == on,", server)


    def test_accessibility_home_consumed_only_with_lock_ui(self):
        """锁屏 HOME 由无障碍消费，但只在锁屏 UI 真正可见时。"""
        xml = (ROOT / "app" / "src" / "main" / "res" / "xml" / "guard_accessibility.xml").read_text(encoding="utf-8")
        self.assertIn("flagRequestFilterKeyEvents", xml)
        self.assertIn('canRequestFilterKeyEvents="true"', xml)
        guard = read("GuardAccessibilityService.java")
        self.assertIn("KeyEvent.KEYCODE_HOME", guard)
        self.assertIn("LockService.isLockUiActive()", guard)
        lock = read("LockService.java")
        self.assertIn("public static boolean isLockUiActive()", lock)


    def test_schedule_tick_does_not_stop_new_lock_ui(self):
        """日程切回孩子模式后，旧 schedule tick 不能把刚启动的锁屏服务停掉。"""
        lock = read("LockService.java")
        self.assertIn("private void stopScheduleTicking()", lock)
        self.assertIn("schedule left, keep child lock ui", lock)
        self.assertIn("stopScheduleTicking();\n            if (pref.isChildMode())", lock)


    def test_schedule_child_switch_keeps_lock_state(self):
        """切日程孩子时段保留锁屏，家长时段清锁并收界面。"""
        web = (ROOT / "app" / "src" / "main" / "java" / "com" / "kidslock" / "app" / "WebRemoteServer.java").read_text(encoding="utf-8")
        self.assertIn("boolean childPeriod = pref.isChildMode();", web)
        self.assertIn("if (childPeriod) {", web)
        self.assertNotIn("pref.setMode(PrefManager.MODE_SCHEDULE);\n        pref.setLocked(false);", web)
        lock = read("LockService.java")
        self.assertIn("schedule child with stale lock ui, restoring locked", lock)
        self.assertIn("即使 locked 已被外部清掉", lock)


    def test_lock_now_keeps_schedule_mode(self):
        """D-41：日程模式下「立即锁屏」只锁不切模式；切成 MODE_CHILD 会让 schedule tick 永久停表。"""
        ui = read("UiLauncher.java")
        self.assertIn("public static boolean requestLockNow(Context context, String reason)", ui)
        self.assertIn("if (schedule && !pref.isChildMode())", ui)
        self.assertIn("if (!schedule) {", ui)
        main = read("MainActivity.java")
        self.assertIn('UiLauncher.requestLockNow(this, "settings_lock_now")', main)
        self.assertNotIn(
            "btnEnableChild.setOnClickListener(v -> {\n            pref.setMode(PrefManager.MODE_CHILD);",
            main)
        web = read("WebRemoteServer.java")
        self.assertIn('remoteChildLock() ? "CHILD_MODE_ON" : "LOCK_NOW_PARENT_PERIOD"', web)
        self.assertIn("return UiLauncher.requestLockNow(context, \"web_child_lock\");", web)


    def test_schedule_override_visible_without_schedule_mode(self):
        """D-41：非日程模式也要显示今日独立覆盖，不能只靠隐藏摘要掩饰。"""
        main = read("MainActivity.java")
        self.assertIn("boolean dailyOverride = pref.hasDailyLimitOverrideToday();", main)
        self.assertIn("scheduleOverridesText(info, true)", main)
        self.assertIn("!schedule && !dailyOverride && !challengeOverride", main)
        js = (ROOT / "app" / "src" / "main" / "assets" / "web-remote" / "settings.js").read_text(encoding="utf-8")
        self.assertIn("if (!scheduled && !dailyOverride && !challengeOverride)", js)
        self.assertIn("lines.push(t.overrideToday);", js)


    def test_question_review_button(self):
        """D-42 方案 B：进度行右侧的「这题有问题？」勾选框，按题目来源分流写回。"""
        layout = (ROOT / "app" / "src" / "main" / "res" / "layout"
                  / "activity_lock_screen.xml").read_text(encoding="utf-8")
        self.assertIn('android:id="@+id/cbQuestionFlag"', layout)
        self.assertIn("@string/lock_review_ask", layout)
        lock = read("LockScreenActivity.java")
        self.assertIn("private void toggleQuestionFlag()", lock)
        self.assertIn('"online".equals(q.source)', lock)
        self.assertIn("QuestionBank.flagReview(", lock)
        self.assertIn("saveLocalReviewFlag(", lock)
        self.assertIn("R.string.lock_review_unsupported", lock)
        # 加载题目时整行隐藏，避免只有勾选框浮在空题干下面
        self.assertIn("layoutProgressRow.setVisibility(View.GONE)", lock)
        self.assertIn("layoutProgressRow.setVisibility(hasQuestion ? View.VISIBLE : View.GONE)", lock)
        strings = (ROOT / "app" / "src" / "main" / "res" / "values"
                   / "strings.xml").read_text(encoding="utf-8")
        for key in ("lock_review_ask", "lock_review_flagged",
                    "lock_review_failed", "lock_review_unsupported"):
            self.assertIn('name="%s"' % key, strings)


    def test_admin_review_ui(self):
        """D-42 PR-C：管理页复核筛选、行内徽章、弹窗「复核完成」。"""
        html = (ROOT / "shared" / "admin-page.html").read_text(encoding="utf-8")
        self.assertIn('id="filterReview"', html)
        self.assertIn('id="aqReviewDone"', html)
        self.assertIn('id="aqReviewIntent"', html)
        self.assertIn('id="aqReviewStatus"', html)
        core = (ROOT / "shared" / "admin-core.js").read_text(encoding="utf-8")
        self.assertIn("filters.review === 'pending'", core)
        self.assertIn("filters.review === 'done' && !q.review_done_at", core)
        self.assertIn("review-tag", core)
        form = (ROOT / "shared" / "admin-question-form.js").read_text(encoding="utf-8")
        self.assertIn("q.review_pending = false", form)
        self.assertIn("q.review_done_at = Date.now()", form)
        self.assertIn("aqReviewIntent", form)
        self.assertIn("reviewStatusPending", form)
        self.assertIn("reviewDone", form)
        page_js = (ROOT / "shared" / "admin-page.js").read_text(encoding="utf-8")
        self.assertIn("reviewPendingTag", page_js)
        api = (ROOT / "shared" / "admin-api.js").read_text(encoding="utf-8")
        self.assertIn("reviewDone", api)
        self.assertIn("/api/questions/review-done", api)
        boot = (ROOT / "shared" / "admin-boot.js").read_text(encoding="utf-8")
        self.assertIn("review: ''", boot)
        css = (ROOT / "shared" / "admin.css").read_text(encoding="utf-8")
        self.assertIn(".review-tag", css)


    def test_schedule_parent_keeps_voluntary(self):
        """日程切家长时段只收锁屏会话，主动答题/挑战不能被 LockService 关掉。"""
        lock = read("LockScreenActivity.java")
        self.assertIn("static void finishForScheduleParent()", lock)
        self.assertIn("!activity.policy().voluntary()", lock)
        service = read("LockService.java")
        self.assertIn("LockScreenActivity.finishForScheduleParent();", service)


    def test_online_empty_falls_back_to_local(self):
        """在线题库为空/不可用时走本地选题算法，不能用池头硬拼（会每轮同一题）。"""
        lock = read("LockScreenActivity.java")
        guard = "onlineStrict == null && onlineAny == null"
        self.assertIn(guard, lock)
        seg = lock[lock.index(guard):lock.index(guard) + 500]
        self.assertIn("loadLocalRound()", seg)
        self.assertIn('pref.setLastFetchResult("online_empty_local")', lock)
        qb = read("QuestionBank.java")
        self.assertIn("out.isEmpty() ? null : out", qb)


    def test_boot_lock_respects_parent_mode(self):
        """D-44：重启前是锁屏，开机后家长模式/家长时段也不恢复锁屏。"""
        boot = read("BootReceiver.java")
        self.assertEqual(boot.count("pref.setLocked(false);"), 2)
        self.assertIn("Parent mode, no lock on boot", boot)
        guard = read("GuardAccessibilityService.java")
        self.assertIn("if (pref.isLocked() && pref.isChildMode())", guard)
        home = read("KidsHomeActivity.java")
        self.assertEqual(home.count("pref.isLocked() && pref.isChildMode()"), 3)


    def test_reward_counts_down_and_pauses(self):
        """D-43：奖励按剩余量扣减，只在观看时扣（关机/桌面/息屏不扣），跨天清零。"""
        pref = read("PrefManager.java")
        self.assertIn('"reward_remaining_ms"', pref)
        self.assertIn("MAX_REWARD_TICK_GAP_MS", pref)
        self.assertIn("public void consumeReward()", pref)
        self.assertIn("migrateRewardToRemaining", pref)
        self.assertIn("putLong(KEY_REWARD_REMAINING_MS, base + duration)", pref)
        self.assertNotIn("putLong(KEY_REWARD_END_TIME", pref)
        self.assertIn(".remove(KEY_REWARD_REMAINING_MS)", pref)
        lock = read("LockService.java")
        self.assertEqual(lock.count("pref.consumeReward();"), 2)


    def test_update_list_prunes_missing_files(self):
        """升级列表以实际文件为准；清理文件时同步收口索引。"""
        server = (ROOT / "server" / "server.py").read_text(encoding="utf-8")
        self.assertIn("_update_file_exists", server)
        self.assertIn("if not _update_file_exists(sha):", server)
        self.assertIn("alive = [it for it in index if _update_file_exists(", server)


    def test_web_start_state_and_playing_snapshot(self):
        """Web 启动状态机、无障碍提示、播放快照统一（A1/A1b/A2）。"""
        main = read("MainActivity.java")
        self.assertIn("WEB_START_GRACE_MS", main)
        self.assertIn("showWebStartFailedDialog", main)
        self.assertIn("R.string.remote_starting", main)
        self.assertIn("maybeWarnAccessibility", main)
        pref = read("PrefManager.java")
        self.assertIn('"a11y_prompt_at"', pref)
        snap = read("PlayingSnapshot.java")
        self.assertIn("uiFallback", snap)
        self.assertIn("PlayingSnapshot.build(context, pref)", read("DeviceHeartbeat.java"))
        self.assertIn("PlayingSnapshot.build(context, pref)", read("WebRemoteServer.java"))
        strings = (ROOT / "app" / "src" / "main" / "res" / "values" / "strings.xml").read_text(encoding="utf-8")
        for key in ("remote_starting", "remote_start_failed_dialog_title", "a11y_missing_title", "action_later"):
            self.assertIn('name="%s"' % key, strings)
        js = (ROOT / "shared" / "devices-common.js").read_text(encoding="utf-8")
        self.assertIn("uiTitleTag", js)
        self.assertIn("uiTitleTag: ' \u00b7 \u754c\u9762\u8bc6\u522b'", js)
        page = (ROOT / "shared" / "devices-page.html").read_text(encoding="utf-8")
        self.assertIn("/devices-common.js?v=39", page)
        self.assertIn("\"uiFallback\": bool", (ROOT / "server" / "server.py").read_text(encoding="utf-8"))


    def test_notification_help_and_device_badges(self):
        """通知 ADB 帮助分开关闭路径；设备卡片徽章顺序/离线/边线。"""
        main = read("MainActivity.java")
        self.assertIn("showNotificationAdbHelp(boolean disable)", main)
        self.assertIn("AdbCommands.hint(this, \"notifications\", !disable", main)
        self.assertIn("R.string.confirm_disable_notifications_title", main)
        strings = (ROOT / "app" / "src" / "main" / "res" / "values" / "strings.xml").read_text(encoding="utf-8")
        self.assertIn('name="confirm_disable_notifications_title"', strings)
        cmds = (ROOT / "shared" / "adb-commands.json").read_text(encoding="utf-8")
        self.assertIn('"21": {', cmds)
        js = (ROOT / "shared" / "devices-common.js").read_text(encoding="utf-8")
        self.assertIn("['accessibility', 'overlay', 'full_screen_intent', 'notifications']", js)
        self.assertIn("d.app_online === false ? ' stale' : ''", js)
        css = (ROOT / "shared" / "devices.css").read_text(encoding="utf-8")
        self.assertIn(".device-badge.stale{opacity:.55}", css)
        self.assertIn(".device-badge.mode-child { background:#d4edda; color:#0d5e2e; border:1px solid #a9d9b8; }", css)
        self.assertIn(".device-badge.mode-parent { background:#fff3cd; color:#8a5b00; border:1px solid #f1d48a; }", css)
        page = (ROOT / "shared" / "devices-page.html").read_text(encoding="utf-8")
        self.assertIn("/devices.css?v=16", page)
        self.assertIn("/devices-common.js?v=39", page)
        self.assertIn("\"uiFallback\": bool", (ROOT / "server" / "server.py").read_text(encoding="utf-8"))


    def test_service_restart_recovers_heartbeat(self):
        """进程重启后 Web/Lock 服务要补启心跳，并重新武装看门狗。"""
        web = read("WebRemoteService.java")
        self.assertIn("restoreChildGuard()", web)
        self.assertIn("DeviceHeartbeat.start(this)", web)
        self.assertIn("KeepAlive.startService(this, null)", web)
        self.assertIn("KeepAlive.armWatchdog(this)", web)
        lock = read("LockService.java")
        self.assertIn("DeviceHeartbeat.start(this)", lock)


    def test_admin_refresh_button(self):
        """题库页工具条刷新按钮：静默 reload、清空选中、失败保留旧列表。"""
        shell = (ROOT / "shared" / "admin-shell.js").read_text(encoding="utf-8")
        self.assertIn("id: 'refreshBtn'", shell)
        self.assertIn("refresh: '刷新'", shell)
        boot = (ROOT / "shared" / "admin-boot.js").read_text(encoding="utf-8")
        self.assertIn("bind('refreshBtn', refreshNow)", boot)
        self.assertIn("state.selected.clear()", boot)
        self.assertIn("if (loadFailed)", boot)
        self.assertIn("['addBtn', 'subjectsBtn', 'refreshBtn'", boot)


    def test_review_undo_keeps_done_at_null(self):
        """D-42：撤销反馈只清 pending，不写 review_done_at（撤销 != 复核完成）。"""
        server = (ROOT / "server" / "server.py").read_text(encoding="utf-8")
        self.assertIn("撤销只清 pending", server)
        head = server[server.index('if p == "/api/question-review"'):]
        block = head[head.index("def mutate(data):"):head.index("_mutate_bank(mutate)")]
        self.assertNotIn('item["review_done_at"]', block)
        lock = read("LockScreenActivity.java")
        self.assertIn('if (pending) q.put("review_flag_at"', lock)


    def test_include_review_pending_setting(self):
        """D-42 PR-D：出题范围「包含待复核题」开关（默认排除，取题联动）。"""
        pref = read("PrefManager.java")
        self.assertIn('"include_review_pending"', pref)
        self.assertIn("isIncludeReviewPending()", pref)
        self.assertIn("prefs.getBoolean(KEY_INCLUDE_REVIEW_PENDING, false)", pref)
        main = read("MainActivity.java")
        self.assertIn("R.id.cbIncludeReviewPending", main)
        self.assertIn("setIncludeReviewPending(", main)
        server = read("WebRemoteServer.java")
        self.assertIn('p.containsKey("include_review_pending")', server)
        self.assertIn('put(root, "include_review_pending"', server)
        bank = read("QuestionBank.java")
        self.assertIn('"&exclude_pending=1"', bank)
        self.assertIn("consumePendingFallback", bank)
        lock = read("LockScreenActivity.java")
        self.assertIn("!pref.isIncludeReviewPending()", lock)
        self.assertIn("consumePendingFallback()", lock)
        self.assertIn("R.string.lock_review_fallback", lock)
        strings = (ROOT / "app" / "src" / "main" / "res" / "values" / "strings.xml").read_text(encoding="utf-8")
        for key in ("settings_include_review_pending", "settings_include_review_pending_tip",
                    "lock_review_fallback"):
            self.assertIn('name="%s"' % key, strings)
        layout = (ROOT / "app" / "src" / "main" / "res" / "layout" / "activity_main.xml").read_text(encoding="utf-8")
        self.assertIn('@+id/cbIncludeReviewPending', layout)
        self.assertIn('@+id/tvIncludeReviewPendingTip', layout)


    def test_accessibility_first_lock_ui(self):
        """有可用无障碍时先由无障碍拉 Activity，超时再悬浮层/通知。"""
        lock = read("LockService.java")
        self.assertIn("ACCESSIBILITY_FIRST_TIMEOUT_MS", lock)
        self.assertIn("accessibility first, waiting for activity", lock)
        self.assertIn("accessibility first timeout, fallback to overlay/activity", lock)
        self.assertIn("if (isAccessibilityEnabled() && !accessibilityFirstAttempted)", lock)


    def test_schedule_child_uses_unified_lock_surface(self):
        """日程孩子时段走统一锁屏入口；远程解锁先收 UI，不立刻重锁。"""
        lock = read("LockService.java")
        free_pos = lock.index("if (KeepAlive.ACTION_FREE_WINDOW.equals(action))")
        schedule_pos = lock.index("if (pref.isScheduleMode())")
        self.assertLess(free_pos, schedule_pos)
        self.assertIn("lastFreeWindowAt = System.currentTimeMillis();", lock)
        self.assertIn("attemptLockUi();", lock)
        self.assertIn("!pref.isTimerActive()", lock)
        self.assertIn("System.currentTimeMillis() - lastFreeWindowAt > 3_000L", lock)


    def test_prompt_only_pauses_timer(self):
        """家长留言/应用受限/内容受限页面应暂停间隔计时和每日统计。"""
        activity = read("LockScreenActivity.java")
        self.assertIn("private boolean promptPausedTimer;", activity)
        self.assertIn("private void pauseTimerForPrompt()", activity)
        self.assertIn("private void resumeTimerForPrompt()", activity)
        self.assertIn("pauseTimerForPrompt();\n            LockService.setLockScreenVisible(true);", activity)
        self.assertIn("if (promptOnlyMode) {\n            resumeTimerForPrompt();", activity)


    def test_prompt_pause_has_separate_status(self):
        """提示页暂停不能显示成主动答题，需有独立 pauseReason 和状态文案。"""
        pref = read("PrefManager.java")
        self.assertIn("PAUSE_REASON_PROMPT", pref)
        self.assertIn("public String getTimerPauseReason()", pref)
        self.assertIn("pref.pauseTimer(PrefManager.PAUSE_REASON_PROMPT)", read("LockScreenActivity.java"))
        self.assertIn('"prompt_paused"', read("DeviceHeartbeat.java"))
        self.assertIn('"pauseReason"', read("WebRemoteServer.java"))
        dash = (ROOT / "app" / "src" / "main" / "assets" / "web-remote" / "dashboard.js").read_text(encoding="utf-8")
        self.assertIn("promptPaused", dash)
        devices = (ROOT / "shared" / "devices-common.js").read_text(encoding="utf-8")
        self.assertIn("prompt_paused", devices)


    def test_owner_state_fallback_and_profile_owner_api(self):
        """设备 API 顶层要返回 profile_owner；前端兼容旧 NAS 的 permissions 兜底。"""
        server = (ROOT / "server" / "server.py").read_text(encoding="utf-8")
        self.assertIn('"profile_owner": rec.get("profile_owner"),\n        "update_supported"', server)
        js = (ROOT / "shared" / "devices-common.js").read_text(encoding="utf-8")
        self.assertIn("function ownerState(d, key)", js)
        self.assertIn("d.permissions[key]", js)
        self.assertIn("ownerState(d, 'profile_owner')", js)
        settings = (ROOT / "app" / "src" / "main" / "assets" / "web-remote" / "settings.html").read_text(encoding="utf-8")
        self.assertIn('class=modal-cancel data-action="closeSectionModal"', settings)
        self.assertIn('class=modal-cancel data-action="closeScheduleModal"', settings)


    def test_overlay_state_does_not_check_special_permission(self):
        """SYSTEM_ALERT_WINDOW 不能当普通权限检查，否则 Android 14 会误报未开启。"""
        src = read("OverlayState.java")
        self.assertNotIn('checkSelfPermission("android.permission.SYSTEM_ALERT_WINDOW")', src)
        self.assertIn("isAppOpsDenied", src)
        self.assertIn("Settings.canDrawOverlays", src)


    def test_schedule_per_day_overrides(self):
        """日程每日限时/答题挑战覆盖：继承全局、按天生效、后端校验。"""
        pref = read("PrefManager.java")
        for name in ("currentScheduleDayKey", "isDailyLimitEnabledToday",
                     "getDailyLimitMinutesToday", "isChallengeEnabledToday",
                     "getChallengeQuestionsToday", "getChallengeMaxWrongToday",
                     "isChallengeRewardLimitEnabledToday", "getChallengeRewardLimitToday",
                     "getRewardMinutesToday"):
            self.assertIn(name, pref)
        web = read("WebRemoteServer.java")
        self.assertIn("SCHEDULE_DAILY_INVALID", web)
        self.assertIn("SCHEDULE_CHALLENGE_INVALID", web)
        self.assertIn("normalizedOverrides", web)
        self.assertIn('"rewardMinutes"', web)
        js = (ROOT / "app" / "src" / "main" / "assets" / "web-remote" / "schedule.js").read_text(encoding="utf-8")
        self.assertIn("function overrideHtml()", js)
        self.assertIn("function readOverrides(wrap)", js)
        self.assertIn("TEXT.useGlobal", js)
        self.assertIn("out.overrides", js)
        self.assertIn("schedChallengeRewardHour", js)
        self.assertIn("sched-overrides-toggle", js)
        css = (ROOT / "app" / "src" / "main" / "assets" / "web-remote" / "web.css").read_text(encoding="utf-8")
        self.assertIn(".sched-overrides{", css)
        self.assertIn(".sched-overrides-body[hidden]", css)
        self.assertIn('id=scheduleTodaySummary', (ROOT / "app" / "src" / "main" / "assets" / "web-remote" / "settings.html").read_text(encoding="utf-8"))
        self.assertIn("function renderScheduleSummary(data)", (ROOT / "app" / "src" / "main" / "assets" / "web-remote" / "settings.js").read_text(encoding="utf-8"))
        self.assertIn("scheduleTodayJson()", web)
        self.assertIn('put(root, "schedule"', web)


    def test_schedule_child_entry_sends_parent_notice(self):
        """家长时段进入孩子时段时发一条家长消息，提示限时开始。"""
        pref = read("PrefManager.java")
        self.assertIn("getLastScheduleEffectiveMode", pref)
        self.assertIn("setLastScheduleEffectiveMode", pref)
        lock = read("LockService.java")
        self.assertIn("schedule entered child period, send parent notice", lock)
        self.assertIn("PromptManager.showMessage", lock)
        strings = (ROOT / "app" / "src" / "main" / "res" / "values" / "strings.xml").read_text(encoding="utf-8")
        self.assertIn("schedule_child_notice", strings)


    def test_daily_remaining_rounds_up(self):
        """剩余限时统一向上取整，避免 54:59 显示成 54 分钟。"""
        cards = (ROOT / "app" / "src" / "main" / "assets" / "web-remote" / "settings-cards.js").read_text(encoding="utf-8")
        self.assertIn("Math.ceil((item.remainingSeconds || 0) / 60)", cards)
        js = (ROOT / "app" / "src" / "main" / "assets" / "web-remote" / "settings.js").read_text(encoding="utf-8")
        self.assertIn("durationText(daily.remainingSeconds || 0, true)", js)


    def test_run_record_limit_and_challenge_count_text(self):
        """运行记录要拿到今日限时；挑战奖励次数不能多出尾部斜杠。"""
        web = read("WebRemoteServer.java")
        self.assertIn('put(today, "limitMinutes", pref.getDailyLimitMinutesToday());', web)
        js = (ROOT / "app" / "src" / "main" / "assets" / "web-remote" / "settings.js").read_text(encoding="utf-8")
        self.assertIn("奖励次数 {3}'", js)
        self.assertNotIn("奖励次数 {3}/{4}", js)
        dash = (ROOT / "app" / "src" / "main" / "assets" / "web-remote" / "dashboard.js").read_text(encoding="utf-8")
        self.assertIn("duration(remaining, true)", dash)


    def test_native_schedule_mode_summary(self):
        """TV 设置页日程模式文案与今日摘要和 Web 端共用数据模型。"""
        main = read("MainActivity.java")
        self.assertIn("updateSchedulePanel(schedule)", main)
        self.assertIn("R.string.mode_schedule_child", main)
        self.assertIn("R.string.mode_schedule_parent", main)
        self.assertNotIn("R.string.mode_parent_readonly", main)
        self.assertNotIn("R.string.mode_parent_edit", main)
        model = (ROOT / "app" / "src" / "main" / "java" / "com" / "kidslock" / "app" / "ScheduleTodayInfo.java").read_text(encoding="utf-8")
        self.assertIn("public final class ScheduleTodayInfo", model)
        self.assertIn("public static ScheduleTodayInfo from(PrefManager pref)", model)
        web = read("WebRemoteServer.java")
        self.assertIn("ScheduleTodayInfo.from(pref)", web)
        layout = (ROOT / "app" / "src" / "main" / "res" / "layout" / "activity_main.xml").read_text(encoding="utf-8")
        self.assertIn('android:id="@+id/tvScheduleHint"', layout)
        self.assertIn('android:id="@+id/tvScheduleSummary"', layout)
        self.assertIn('android:id="@+id/scheduleSummaryBox"', layout)
        self.assertIn('android:textColor="@color/warning_orange"', layout)
        self.assertIn('android:gravity="center"', layout)
        strings = (ROOT / "app" / "src" / "main" / "res" / "values" / "strings.xml").read_text(encoding="utf-8")
        for name in ("mode_schedule_child", "mode_schedule_parent", "schedule_web_needed",
                     "schedule_need_config", "schedule_configured",
                     "schedule_today", "schedule_daily", "schedule_challenge"):
            self.assertIn('name="' + name + '"', strings)


    def test_wrong_handling_moved_above_orientation(self):
        """错题处理移到答题方向之前，且不再用 weight 撑满整行。"""
        layout = (ROOT / "app" / "src" / "main" / "res" / "layout" / "activity_main.xml").read_text(encoding="utf-8")
        self.assertLess(layout.index("settings_section_wrong"), layout.index("@+id/btnQuizOrientation"))
        start = layout.index('android:id="@+id/btnAdvanceDelay"')
        end = layout.index("</LinearLayout>", start)
        block = layout[start:end]
        self.assertNotIn("layout_weight", block)
        self.assertEqual(2, block.count('android:layout_width="@dimen/btn_width_pair"'))
        self.assertEqual(2, block.count('android:singleLine="true"'))

    def test_settings_buttons_use_width_tokens(self):
        """设置页按钮宽度归一为 5 类，错题处理用成对宽度。"""
        import xml.etree.ElementTree as ET
        layout_path = ROOT / "app" / "src" / "main" / "res" / "layout" / "activity_main.xml"
        root = ET.parse(layout_path).getroot()
        ns = "{http://schemas.android.com/apk/res/android}"
        buttons = [e for e in root.iter() if e.tag.split("}")[-1] == "Button"]
        self.assertEqual(64, len(buttons))
        for button in buttons:
            min_width = button.get(ns + "minWidth")
            if min_width is not None:
                self.assertTrue(min_width.startswith("@dimen/"), min_width)
        step_buttons = [b for b in buttons if b.get(ns + "minWidth") == "@dimen/btn_width_step"]
        self.assertEqual(25, len(step_buttons))
        for button in step_buttons:
            self.assertEqual("@dimen/btn_width_step", button.get(ns + "layout_width"))
            self.assertEqual("true", button.get(ns + "singleLine"))
            self.assertEqual("@dimen/btn_step_text_size", button.get(ns + "textSize"))
            self.assertEqual("@dimen/btn_step_margin", button.get(ns + "layout_margin"))
        for button_id in ("btnQuizOrientation", "btnResetReward", "btnConfigOnline", "btnAppBlockChoose"):
            button = next(b for b in buttons if b.get(ns + "id") == "@+id/" + button_id)
            self.assertEqual("@dimen/btn_width_primary", button.get(ns + "minWidth"))
        dimen = (ROOT / "app" / "src" / "main" / "res" / "values" / "dimens.xml").read_text(encoding="utf-8")
        for name in ("btn_width_step", "btn_width_short", "btn_width_pair",
                     "btn_width_medium", "btn_width_primary", "btn_width_wide",
                     "btn_step_margin", "btn_step_text_size",
                     "delay_label_width", "delay_label_text_size"):
            self.assertIn('name="' + name + '"', dimen)
        port = ROOT / "app" / "src" / "main" / "res" / "values-port" / "dimens.xml"
        self.assertTrue(port.exists())
        port_text = port.read_text(encoding="utf-8")
        for expected in ('<dimen name="btn_width_pair">120dp</dimen>',
                         '<dimen name="btn_width_step">80dp</dimen>',
                         '<dimen name="btn_step_margin">4dp</dimen>',
                         '<dimen name="btn_step_text_size">16sp</dimen>',
                         '<dimen name="delay_label_width">70dp</dimen>',
                         '<dimen name="delay_label_text_size">16sp</dimen>'):
            self.assertIn(expected, port_text)
        layout = (ROOT / "app" / "src" / "main" / "res" / "layout" / "activity_main.xml").read_text(encoding="utf-8")
        start = layout.index('android:id="@+id/tvDelaySeconds"')
        block = layout[start:layout.index("/>", start)]
        self.assertIn("@dimen/delay_label_width", block)
        self.assertIn("@dimen/delay_label_text_size", block)
        strings = (ROOT / "app" / "src" / "main" / "res" / "values" / "strings.xml").read_text(encoding="utf-8")
        self.assertIn('<string name="settings_wrong_delay">%1$d 秒</string>', strings)

    def test_subject_scope_includes_subject_name(self):
        """出题学科摘要必须同时显示学科名和版本，不能只显示版本。"""
        main = read("MainActivity.java")
        self.assertIn("String subject = selected.get(i);", main)
        self.assertIn("sb.append(subject);", main)
        self.assertIn('R.string.edition_paren', main)


if __name__ == "__main__":
    unittest.main(verbosity=2)
