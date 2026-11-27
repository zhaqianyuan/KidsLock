"""源码级回归护栏：每日统计重置与读改写加锁（P-21 / P-38）。

这两类问题都没有运行期测试能覆盖（依赖跨天、跨线程时序），
所以直接约束 PrefManager 的源码结构：
1. ensureDailyReset() 必须把每个 KEY_DAILY_* 计数都清零（奖励时长例外，按剩余时长结转）；
2. 每日计数的「读-改-写」方法必须持有 DAILY_LOCK。
"""

import re
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
PREF_JAVA = ROOT / "app" / "src" / "main" / "java" / "com" / "kidslock" / "app" / "PrefManager.java"

# 跨天时必须清零的计数（不含 KEY_DAILY_DATE 本身）
RESET_KEYS = [
    "KEY_DAILY_WATCH_SECONDS",
    "KEY_DAILY_TOTAL_SECONDS",
    "KEY_DAILY_LOCK_ROUNDS",
    "KEY_DAILY_PRACTICE_ROUNDS",
    "KEY_DAILY_ANSWERED",
    "KEY_DAILY_CORRECT",
    "KEY_DAILY_WRONG",
    "KEY_DAILY_REWARD_SECONDS",
]

# 读-改-写方法：方法体内必须出现 synchronized (DAILY_LOCK)
LOCKED_METHODS = [
    "addDailyWatchSeconds",
    "recordAnswer",
    "recordRound",
    "recordLimitRound",
    "recordChallengeRound",
    "resetDailyWatch",
    "startReward",
    "resetRewardRemaining",
]


def method_body(source, signature):
    """按大括号配对截取方法体（够用即可，不做完整 Java 解析）。"""
    start = source.index(signature)
    brace = source.index("{", start)
    depth = 0
    for i in range(brace, len(source)):
        ch = source[i]
        if ch == "{":
            depth += 1
        elif ch == "}":
            depth -= 1
            if depth == 0:
                return source[brace:i + 1]
    raise AssertionError("unbalanced braces for " + signature)


class DailyResetGuardTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.source = PREF_JAVA.read_text(encoding="utf-8")

    def test_reset_covers_every_daily_counter(self):
        """每个每日计数都必须在跨天重置里被处理，否则会出现‘今日’数据不归零。"""
        body = method_body(self.source, "private void ensureDailyReset()")
        missing = [k for k in RESET_KEYS if k not in body]
        self.assertEqual([], missing, "ensureDailyReset 缺少这些计数：%s" % missing)

    def test_reward_seconds_carry_over(self):
        """奖励时长不能简单清零：跨天仍在生效的奖励要按剩余时长结转。"""
        body = method_body(self.source, "private void ensureDailyReset()")
        self.assertIn("KEY_DAILY_REWARD_SECONDS", body)
        self.assertIn("carrySeconds", body, "缺少跨天结转逻辑")

    def test_legacy_reward_total_is_migrated(self):
        """旧版无限累加的历史值要一次性迁移掉，否则用户升级后仍看到脏数据。"""
        self.assertIn("KEY_REWARD_TOTAL_MIGRATED", self.source, "缺少一次性迁移标记")
        body = method_body(self.source, "private void ensureDailyRewardMigrated()")
        self.assertIn("KEY_DAILY_REWARD_SECONDS", body)
        self.assertIn("getRewardRemainingMillis", body, "迁移应基于当前剩余奖励重建")

    def test_daily_mutators_hold_lock(self):
        """读-改-写必须互斥，否则多实例并发会丢计数。"""
        self.assertIn("private static final Object DAILY_LOCK", self.source,
                      "缺少静态锁：PrefManager 有多个实例，实例锁无效")
        unlocked = []
        for name in LOCKED_METHODS:
            signature = re.search(r"\bvoid %s\(" % re.escape(name), self.source)
            self.assertIsNotNone(signature, "找不到方法 %s" % name)
            body = method_body(self.source, "void %s(" % name)
            if "synchronized (DAILY_LOCK)" not in body:
                unlocked.append(name)
        self.assertEqual([], unlocked, "这些方法没有持有 DAILY_LOCK：%s" % unlocked)


if __name__ == "__main__":
    unittest.main(verbosity=2)
