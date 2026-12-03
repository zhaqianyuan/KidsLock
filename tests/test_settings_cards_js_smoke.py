#!/usr/bin/env python3
"""Run the settings summary cards frontend smoke test with Node."""
import shutil
import subprocess
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
SCRIPT = ROOT / "tests" / "js" / "settings_cards_smoke.js"


class SettingsCardsJsSmokeTest(unittest.TestCase):
    def test_settings_cards_smoke(self):
        node = shutil.which("node")
        if not node:
            self.skipTest("node 不可用，跳过摘要卡冒烟测试")
        result = subprocess.run([node, str(SCRIPT)], cwd=str(ROOT))
        self.assertEqual(result.returncode, 0)


if __name__ == "__main__":
    unittest.main(verbosity=2)
