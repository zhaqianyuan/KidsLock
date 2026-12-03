#!/usr/bin/env python3
"""Run the settings page load smoke test with Node."""
import shutil
import subprocess
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
SCRIPT = ROOT / "tests" / "js" / "settings_page_smoke.js"


class SettingsPageJsSmokeTest(unittest.TestCase):
    def test_settings_page_smoke(self):
        node = shutil.which("node")
        if not node:
            self.skipTest("node 不可用，跳过设置页加载冒烟")
        result = subprocess.run([node, str(SCRIPT)], cwd=str(ROOT))
        self.assertEqual(result.returncode, 0)


if __name__ == "__main__":
    unittest.main(verbosity=2)
