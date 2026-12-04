"""静态资源护栏：Font Awesome 必须自托管，禁止外部 CDN。"""
import io
import re
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
SHARED = ROOT / "shared"
FA_CSS = SHARED / "fa.css"
FA_FONT = SHARED / "fa-solid-900.woff2"
EXTERNAL = re.compile(r"(cdnjs\.cloudflare|cdn\.jsdelivr|unpkg\.com|fontawesome.*\.css)", re.I)
AUTH_CSS_LINK = re.compile(r'<link rel="stylesheet" href="/auth\.css\?v=\d+">')
AUTH_MODAL_SCRIPT = re.compile(r'<script src="/auth-modal\.js\?v=\d+" defer></script>')


class StaticAssetsTest(unittest.TestCase):
    def test_font_awesome_is_self_hosted(self):
        self.assertTrue(FA_CSS.is_file(), "缺少 shared/fa.css")
        self.assertTrue(FA_FONT.is_file(), "缺少 shared/fa-solid-900.woff2")
        css = FA_CSS.read_text(encoding="utf-8")
        self.assertIn("@font-face", css)
        self.assertNotIn("../webfonts", css, "字体路径必须改成同目录")
        self.assertNotIn(".ttf", css, "只保留 woff2，避免 404")
        self.assertIn("fa-solid-900.woff2", css)

    def test_font_file_is_valid_woff2(self):
        data = FA_FONT.read_bytes()
        self.assertGreater(len(data), 100_000, "字体文件过小，可能没下载完整")
        self.assertEqual(data[:4], b"wOF2", "不是合法 woff2")

    def test_no_external_cdn_in_shared(self):
        offenders = []
        for path in SHARED.glob("*.html"):
            text = path.read_text(encoding="utf-8", errors="replace")
            if EXTERNAL.search(text):
                offenders.append(path.name)
        self.assertEqual(offenders, [], "还有页面引用外部 CDN：%s" % offenders)

    ASSET_REF = re.compile(
        r'(?:href|src)="(?:/)?([A-Za-z0-9_\-\.]+\.(?:css|js))(?:\?v=(\d+))?"')

    def test_same_asset_uses_same_version(self):
        """R-07：同一静态资源在所有页面的 ?v= 必须一致（否则缓存会新旧混用）。"""
        pages = list(SHARED.glob("*.html")) + list(
            (ROOT / "app" / "src" / "main" / "assets" / "web-remote").glob("*.html"))
        versions = {}
        for page in pages:
            text = page.read_text(encoding="utf-8", errors="replace")
            for name, ver in self.ASSET_REF.findall(text):
                if ver:
                    versions.setdefault(name, set()).add(ver)
        conflicts = {name: sorted(v) for name, v in versions.items() if len(v) > 1}
        self.assertEqual({}, conflicts, "同一资源出现多个 ?v=：%s" % conflicts)

    def test_admin_page_assets_have_app_routes(self):
        """R-06：内置题库页引用的每个本地资源，App 侧都必须有路由。

        App 渲染时会剥掉 NAS 的鉴权资源（auth.css / auth-modal.js），
        这里先模拟同样的剥离，再检查剩下的资源。
        """
        html = (SHARED / "admin-page.html").read_text(encoding="utf-8")
        html = AUTH_CSS_LINK.sub("", html)
        html = AUTH_MODAL_SCRIPT.sub("", html)
        refs = {name for name, _ in self.ASSET_REF.findall(html)}
        self.assertTrue(refs)
        java = (ROOT / "app" / "src" / "main" / "java" / "com" / "kidslock" / "app"
                / "WebRemoteServer.java").read_text(encoding="utf-8")
        missing = sorted(name for name in refs if ('"/%s"' % name) not in java)
        self.assertEqual([], missing, "App 缺少这些资源的静态路由：%s" % missing)

    def test_builtin_page_strips_auth_assets(self):
        """R-06：App 内置题库没有登录/改密，渲染时必须剥掉 NAS 的鉴权资源。"""
        html = (SHARED / "admin-page.html").read_text(encoding="utf-8")
        self.assertIn("/auth.css?v=1", html)
        self.assertRegex(html, r"/auth-modal\.js\?v=\d+")
        # 账号入口与默认密码横幅是 NAS 专属，内置题库必须置空
        self.assertIn("{{ACCOUNT_ROW}}", html)
        self.assertIn("{{AUTH_WARNING}}", html)
        java = (ROOT / "app" / "src" / "main" / "java" / "com" / "kidslock" / "app"
                / "BuiltinAdminPage.java").read_text(encoding="utf-8")
        self.assertIn("auth.css", java)
        self.assertIn("auth-modal.js", java)
        self.assertIn('"{{ACCOUNT_ROW}}", ""', java)
        self.assertIn('"{{AUTH_WARNING}}", ""', java)

    def test_builtin_admin_render_has_no_auth_entries(self):
        """模拟 BuiltinAdminPage 的替换：内置题库页不得出现账号入口/横幅/鉴权资源。"""
        page = (SHARED / "admin-page.html").read_text(encoding="utf-8")
        page = (page.replace("{{TITLE}}", "t")
                    .replace("{{MODE}}", "builtin")
                    .replace("{{ACCOUNT_ROW}}", "")
                    .replace("{{AUTH_WARNING}}", "")
                    .replace("{{BODY_CLASS}}", "admin-builtin")
                    .replace("{{CSRF_META}}", ""))
        page = AUTH_CSS_LINK.sub("", page)
        page = AUTH_MODAL_SCRIPT.sub("", page)
        for bad in ("/password", "/logout", "account-row", "{{AUTH_WARNING}}",
                    "{{ACCOUNT_ROW}}"):
            self.assertNotIn(bad, page)

    def test_page_fragments_live_in_shared_partials(self):
        """页面片段在 shared/partials/，server.py 不再拼账号入口/横幅/登录错误框。"""
        for name in ("account-row.html", "auth-warning.html"):
            self.assertTrue((SHARED / "partials" / name).is_file(), name)
        source = (ROOT / "server" / "server.py").read_text(encoding="utf-8")
        self.assertNotIn('class="account-row"', source)
        self.assertNotIn('class="auth-error"', source)
        self.assertIn("ACCOUNT_ROW_HTML", source)
        self.assertIn("AUTH_WARNING_HTML", source)
        for page in ("admin-page.html", "devices-page.html", "audit-page.html"):
            self.assertIn("{{AUTH_WARNING}}",
                          (SHARED / page).read_text(encoding="utf-8"), page)
        login = (SHARED / "login.html").read_text(encoding="utf-8")
        self.assertIn("{{ERROR_TEXT}}", login)
        self.assertIn("{{ERROR_HIDDEN}}", login)
        self.assertNotIn("{{ERROR}}", login)

    def test_single_file_server_embeds_partials(self):
        """单文件服务端构建必须把 shared/partials/ 也嵌进去（否则部署后 500）。"""
        import subprocess
        import sys
        out = ROOT / "tests" / ".single-server-check.py"
        try:
            result = subprocess.run(
                [sys.executable,
                 str(ROOT / "scripts" / "build_single_server.py"),
                 "--server", str(ROOT / "server" / "server.py"),
                 "--shared", str(ROOT / "shared"),
                 "--out", str(out)],
                capture_output=True, text=True)
            self.assertEqual(0, result.returncode, result.stderr[-800:])
            text = out.read_text(encoding="utf-8")
        finally:
            if out.exists():
                out.unlink()
        self.assertIn('"partials/account-row.html"', text)
        self.assertIn('"partials/auth-warning.html"', text)

    def test_web_remote_assets_have_app_routes(self):
        """settings/dashboard 引用的本地脚本/样式，App 侧都必须有静态路由。"""
        pages = ROOT / "app" / "src" / "main" / "assets" / "web-remote"
        java = (ROOT / "app" / "src" / "main" / "java" / "com" / "kidslock" / "app"
                / "WebRemoteServer.java").read_text(encoding="utf-8")
        for name in ("settings.html", "dashboard.html", "logs.html", "login.html", "reboot.html"):
            html = (pages / name).read_text(encoding="utf-8")
            refs = {ref for ref, _ in self.ASSET_REF.findall(html)}
            self.assertTrue(refs, name)
            missing = sorted(ref for ref in refs if ('"/%s"' % ref) not in java)
            self.assertEqual([], missing, "%s 缺少这些资源的静态路由：%s" % (name, missing))

    def test_copy_layering_report_runs(self):
        """D-34 文案分层护栏可运行（报告模式恒成功）。"""
        import subprocess
        import sys
        result = subprocess.run(
            [sys.executable, str(ROOT / "scripts" / "check_copy_layering.py")],
            capture_output=True, text=True)
        self.assertEqual(0, result.returncode, result.stderr[-500:])
        self.assertIn("D-34 copy layering", result.stdout)

    def test_shared_modal_templates_present(self):
        """改密弹窗三页共用模板；日志页含表格行/空态模板；两个脚本不拼 HTML。"""
        for page in ("admin-page.html", "audit-page.html", "devices-page.html"):
            html = (SHARED / page).read_text(encoding="utf-8")
            self.assertIn('id="authPasswordTpl"', html, page)
        audit = (SHARED / "audit-page.html").read_text(encoding="utf-8")
        for tpl in ("auditRowTpl", "auditEmptyTpl"):
            self.assertIn('id="%s"' % tpl, audit)
        for name in ("audit.js", "auth-modal.js"):
            js = (SHARED / name).read_text(encoding="utf-8")
            self.assertNotIn("<div", js, name)
            self.assertNotIn("<tr", js, name)
            self.assertNotIn("insertAdjacentHTML", js, name)

    def test_pages_link_local_fa_css(self):
        # 断言必须在循环内，否则只校验最后一个页面（R-04）
        for name in ("admin-page.html", "devices-page.html"):
            text = (SHARED / name).read_text(encoding="utf-8")
            # fa.css 可能带版本号（N-68），这里只要求引用本地 fa.css
            self.assertRegex(text, r'href="fa\.css(\?v=\d+)?"',
                             name + " 未引用本地 fa.css")


if __name__ == "__main__":
    unittest.main(verbosity=2)
