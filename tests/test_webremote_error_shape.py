"""WebRemoteServer 错误响应结构护栏（D-36 / D-37）。

- 错误 JSON 统一走 errorJson/errorCode，不允许再手写 {"error":...}
- 后端不拼 HTML 兜底页
- 错误文案仍来自 shared/admin-messages.json（D-37）
"""
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
JAVA = ROOT / "app" / "src" / "main" / "java" / "com" / "kidslock" / "app" / "WebRemoteServer.java"


class WebRemoteErrorShapeTest(unittest.TestCase):
    def setUp(self):
        self.src = JAVA.read_text(encoding="utf-8")

    def test_error_json_only_built_by_helper(self):
        # 仅允许 errorJson 构造器自身出现 \"error\" 字段
        self.assertEqual(1, self.src.count('\\"error\\":'),
                         "错误 JSON 必须统一走 errorJson，不允许手写 error 字段")
        self.assertIn("private static String errorJson(String code, String field, String message)",
                      self.src)
        self.assertIn("errorCode(", self.src, "统一错误码辅助方法缺失")

    def test_no_backend_html_fallback(self):
        self.assertNotIn("<html>", self.src, "后端不应拼 HTML 兜底页")
        self.assertNotIn("<body>", self.src)
        self.assertNotIn("insertAdjacentHTML", self.src)

    def test_error_text_still_from_catalog(self):
        # D-37：内置题库与在线题库一致，error 文案来自 admin-messages.json
        self.assertIn('AdminMessages.get("errors"', self.src)


if __name__ == "__main__":
    unittest.main(verbosity=2)
