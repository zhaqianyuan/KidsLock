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

    def test_pages_link_local_fa_css(self):
        # 断言必须在循环内，否则只校验最后一个页面（R-04）
        for name in ("admin-page.html", "devices-page.html"):
            text = (SHARED / name).read_text(encoding="utf-8")
            # fa.css 可能带版本号（N-68），这里只要求引用本地 fa.css
            self.assertRegex(text, r'href="fa\.css(\?v=\d+)?"',
                             name + " 未引用本地 fa.css")


if __name__ == "__main__":
    unittest.main(verbosity=2)
