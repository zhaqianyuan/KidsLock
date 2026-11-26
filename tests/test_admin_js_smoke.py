#!/usr/bin/env python3
"""Run the admin page frontend smoke test with Node.

The admin page is plain ES5 scripts, so a full browser is unnecessary: the
Node script boots them against a minimal DOM stub and asserts the lazy module
loading and escaping behaviour (review items P-27 / P-28).
"""
import shutil
import subprocess
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
SCRIPT = ROOT / "tests" / "js" / "admin_page_smoke.js"


class AdminJsSmokeTest(unittest.TestCase):
    def test_admin_page_smoke(self):
        node = shutil.which("node")
        if not node:
            self.skipTest("node 不可用，跳过前端冒烟测试")
        result = subprocess.run([node, str(SCRIPT)], cwd=str(ROOT))
        self.assertEqual(result.returncode, 0)


if __name__ == "__main__":
    unittest.main(verbosity=2)
