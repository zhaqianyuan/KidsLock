#!/usr/bin/env python3
"""Static checks for Android string resources and removed UI-message assets.

Runs before the APK build:
- strings.xml is valid XML with unique names;
- every ``R.string.x`` / ``@string/x`` reference is defined;
- every defined string is referenced somewhere (no dead resources);
- no accidental duplicate values (a few intentional same-text pairs allowed);
- no references to the removed ``ui-messages`` frontend assets.
"""
import re
import sys
import unittest
import xml.etree.ElementTree as ET
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
STRINGS = ROOT / "app" / "src" / "main" / "res" / "values" / "strings.xml"

# Different screens legitimately share the same text; keep the list short.
# Keyed by value: generic actions/status labels are allowed to be referenced
# from several semantic keys (e.g. action "完成" vs answer-log result "完成").
SHARED_VALUE_ALLOWLIST = {
    "家长解锁",
    "返回",
    "主动答题",
    "答题挑战",
    "完成",
    "退出",
    "时间到",
}


def iter_source_files():
    for path in (ROOT / "app").rglob("*"):
        if path.suffix in (".java", ".xml") and path.is_file():
            yield path
    for folder in (ROOT / "shared", ROOT / "server"):
        for path in folder.rglob("*"):
            if path.suffix in (".js", ".html", ".py", ".json") and path.is_file():
                yield path


class StringsResourcesTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.tree = ET.parse(STRINGS)
        cls.entries = [(e.get("name"), (e.text or "").strip())
                       for e in cls.tree.getroot().findall("string")]
        cls.names = [n for n, _ in cls.entries]

    def test_names_are_unique(self):
        duplicates = {n for n in self.names if self.names.count(n) > 1}
        self.assertEqual(duplicates, set())

    def test_references_are_defined(self):
        defined = set(self.names)
        pattern = re.compile(r'(?:R\.string\.|@string/)([A-Za-z0-9_]+)')
        missing = set()
        for path in iter_source_files():
            if path == STRINGS:
                continue
            text = path.read_text(encoding="utf-8", errors="replace")
            for name in pattern.findall(text):
                if name not in defined:
                    missing.add("%s (%s)" % (name, path.relative_to(ROOT)))
        self.assertEqual(missing, set())

    def test_no_unquoted_edge_spaces(self):
        """字符串值不能用裸空格/制表符开头或结尾：Android 会裁剪（N-27）。"""
        offenders = []
        for e in self.tree.getroot().findall("string"):
            raw = e.text or ""
            if raw.startswith('"') and raw.endswith('"'):
                continue
            if raw != raw.strip(" \t"):
                offenders.append(e.get("name"))
        self.assertEqual(offenders, [], "以下字符串首尾有裸空格：%s" % offenders)

    def test_no_dead_strings(self):
        pattern = re.compile(r'(?:R\.string\.|@string/)([A-Za-z0-9_]+)')
        used = set()
        for path in iter_source_files():
            if path == STRINGS:
                continue
            used.update(pattern.findall(path.read_text(encoding="utf-8", errors="replace")))
        dead = [n for n in self.names if n not in used]
        self.assertEqual(dead, [])

    def test_no_accidental_duplicate_values(self):
        by_value = {}
        for name, value in self.entries:
            if value:
                by_value.setdefault(value, []).append(name)
        found = []
        for value, names in by_value.items():
            if len(names) < 2:
                continue
            if value in SHARED_VALUE_ALLOWLIST:
                continue
            found.append("%s => %r" % ("/".join(names), value))
        self.assertEqual(found, [])

    def test_format_placeholders_are_complete(self):
        """含 % 的字符串必须是完整占位符（%n$s / %n$d / %n$02d 或 %%）。

        背景：曾出现 ``连接成功，但%1$s没有题目`` 被脚本截断成 ``...但%1``，
        运行时 getString(res, arg) 抛 UnknownFormatConversionException 导致闪退。
        """
        bad_placeholder = re.compile(r"%(?!\d+\$(?:\d+)?[sd])")
        offenders = []
        for name, value in self.entries:
            if "%" not in value:
                continue
            # %% 是转义的百分号，先剔除再检查
            probe = value.replace("%%", "")
            if bad_placeholder.search(probe):
                offenders.append("%s => %r" % (name, value))
        self.assertEqual(offenders, [])

    def test_no_ui_messages_references(self):
        offenders = []
        for path in iter_source_files():
            text = path.read_text(encoding="utf-8", errors="replace")
            if "ui-messages" in text or "ui_messages" in text or "uiMessages" in text:
                offenders.append(str(path.relative_to(ROOT)))
        self.assertEqual(offenders, [])


if __name__ == "__main__":
    unittest.main(verbosity=2)
