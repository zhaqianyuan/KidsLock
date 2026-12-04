#!/usr/bin/env python3
"""R-07/R-08/R-10 服务端容量、审计持久化与更新包下载说明的静态守卫。"""
import pathlib
import unittest

ROOT = pathlib.Path(__file__).resolve().parents[1]


class ServerCapacityGuardTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.server = (ROOT / "server" / "server.py").read_text(encoding="utf-8")
        cls.readme = (ROOT / "server" / "README.md").read_text(encoding="utf-8")
        cls.api = (ROOT / "docs" / "SERVER_API.md").read_text(encoding="utf-8")

    def test_http_timeout_and_api_connection_close(self):
        """R-07：空闲 keep-alive 默认 10 秒释放，API JSON 即用即关。"""
        self.assertIn("KIDSLOCK_HTTP_TIMEOUT", self.server)
        self.assertIn('os.environ.get("KIDSLOCK_HTTP_TIMEOUT", "10")', self.server)
        self.assertIn('self.send_header("Connection", "close")', self.server)
        self.assertIn("self.close_connection = True", self.server)

    def test_audit_fsync_is_opt_in(self):
        """R-08：审计默认只 flush，强持久化需显式开环境变量。"""
        self.assertIn("KIDSLOCK_AUDIT_FSYNC", self.server)
        self.assertIn("if AUDIT_FSYNC:", self.server)

    def test_update_apk_download_is_documented(self):
        """R-10：/updates/<sha256>.apk 不鉴权，需在文档中明确。"""
        self.assertIn("/updates/<sha256>.apk", self.readme)
        self.assertIn("/updates/<sha256>.apk", self.api)


if __name__ == "__main__":
    unittest.main(verbosity=2)
