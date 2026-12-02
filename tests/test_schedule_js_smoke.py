#!/usr/bin/env python3
"""Run the schedule modal frontend smoke test with Node.

schedule.js is plain ES5 and exports its pure helpers when required from Node,
so validation / copy / sort behaviour can be tested without a browser.
"""
import shutil
import subprocess
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
SCRIPT = ROOT / "tests" / "js" / "schedule_smoke.js"


class ScheduleJsSmokeTest(unittest.TestCase):
    def test_schedule_smoke(self):
        node = shutil.which("node")
        if not node:
            self.skipTest("node 不可用，跳过日程前端冒烟测试")
        result = subprocess.run([node, str(SCRIPT)], cwd=str(ROOT))
        self.assertEqual(result.returncode, 0)


if __name__ == "__main__":
    unittest.main(verbosity=2)
