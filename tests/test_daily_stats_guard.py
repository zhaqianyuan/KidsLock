"""源码级回归护栏：每日统计重置与读改写加锁（P-21 / P-38 / R-05）。

这类问题没有运行期测试能覆盖（依赖跨天、跨线程时序），所以直接约束 PrefManager 的源码结构：
1. ensureDailyReset() 必须把每个「每日计数」清零（奖励时长例外，按剩余时长结转）；
2. 每日计数的「读-改-写」方法必须持有 DAILY_LOCK。

R-05：计数清单不再手写，而是从 PrefManager 的 KEY_DAILY_* 声明自动推导，
只把明确的「非计数」键排除。以后新增每日计数如果忘了重置，这里会直接失败。
"""

import re
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
PREF_JAVA = ROOT / "app" / "src" / "main" / "java" / "com" / "kidslock" / "app" / "PrefManager.java"

# KEY_DAILY_* 里不是「计数」的键：配置项、日期标记、以及需要结转的奖励时长
NON_COUNTER_KEYS = {
    "KEY_DAILY_DATE",              # 日期标记，不是计数
    "KEY_DAILY_LIMIT_ENABLED",     # 每日限额开关（配置）
    "KEY_DAILY_LIMIT_MINUTES",     # 每日限额分钟数（配置）
    "KEY_DAILY_REWARD_SECONDS",    # 奖励时长：按剩余时长结转，单独断言
}

# 读-改-写方法：方法体内必须出现 synchronized (DAILY_LOCK)
LOCKED_METHODS = [
    "addDailyWatchSeconds",
    "recordAnswer",
    "recordRound",
    "recordLimitRound",
    "recordChallengeRound",
    "recordChallengeReward",
    "recordChallengeSuccess",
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
        cls.declared = sorted(set(re.findall(r"String (KEY_DAILY_[A-Z_]+)\s*=", cls.source)))
        cls.counters = [k for k in cls.declared if k not in NON_COUNTER_KEYS]

    def test_non_counter_list_is_valid(self):
        """NON_COUNTER_KEYS 不能有拼错/已删除的键，否则分类就失效了。"""
        self.assertTrue(self.declared, "没有提取到任何 KEY_DAILY_* 声明")
        unknown = [k for k in NON_COUNTER_KEYS if k not in self.declared]
        self.assertEqual([], unknown, "NON_COUNTER_KEYS 里有不存在的键：%s" % unknown)
        self.assertTrue(self.counters, "所有 KEY_DAILY_* 都被归成了非计数？")

    def test_reset_covers_every_daily_counter(self):
        """每个每日计数都必须在跨天重置里被处理，否则会出现「今日」数据不归零。"""
        body = method_body(self.source, "private void ensureDailyReset()")
        missing = [k for k in self.counters if k not in body]
        self.assertEqual([], missing, "ensureDailyReset 缺少这些计数：%s" % missing)

    def test_reward_cleared_across_day(self):
        """D-43：跨天直接清零奖励，不再把剩余结转到新的一天。"""
        body = method_body(self.source, "private void ensureDailyReset()")
        self.assertIn("KEY_DAILY_REWARD_SECONDS", body)
        self.assertIn(".remove(KEY_REWARD_REMAINING_MS)", body)
        self.assertNotIn("carrySeconds", body, "D-43 已改为跨天清零")

    def test_limit_config_is_not_reset(self):
        """每日限额的配置项不该被 ensureDailyReset 清零。"""
        body = method_body(self.source, "private void ensureDailyReset()")
        for key in ("KEY_DAILY_LIMIT_ENABLED", "KEY_DAILY_LIMIT_MINUTES"):
            self.assertNotIn(key, body, "%s 是配置项，不应在跨天重置里清零" % key)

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
