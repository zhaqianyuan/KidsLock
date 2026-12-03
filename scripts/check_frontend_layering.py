#!/usr/bin/env python3
"""前端/文案分层守卫（默认报告，--strict 阻断新增违规）。

规则见 dev-docs/DEVELOPMENT_RULES.md「前端与文案分层」。
允许存量债务登记在 dev-docs/frontend-layering-allowlist.json；
本脚本只阻止“比基线更差”，并在债务减少时提示更新基线。
"""
import argparse
import json
import re
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
ALLOWLIST = ROOT / "dev-docs" / "frontend-layering-allowlist.json"
APP_WEB = ROOT / "app" / "src" / "main" / "assets" / "web-remote"
STRINGS = ROOT / "app" / "src" / "main" / "res" / "values" / "strings.xml"
WEBREMOTE = ROOT / "app" / "src" / "main" / "java" / "com" / "kidslock" / "app" / "WebRemoteServer.java"
SERVER_PY = ROOT / "server" / "server.py"
SHARED = ROOT / "shared"

INLINE_SCRIPT = re.compile(r"<script(?![^>]*\bsrc=)(?![^>]*application/json)[^>]*>", re.I)
STYLE_ATTR = re.compile(r"\sstyle\s*=", re.I)
EVENT_ATTR = re.compile(r"\son(?:click|input|change|submit|keydown|keyup)\s*=", re.I)
HTML_TAG = re.compile(r"<(?:div|span|button|table|thead|tbody|tr|td|th|input|label|select|option|a|i)\b", re.I)
CJK_LITERAL = re.compile(r'"[^"]*[\u4e00-\u9fff][^"]*"|\'[^\']*[\u4e00-\u9fff][^\']*\'')


def count(patterns, text):
    return {name: len(regex.findall(text)) for name, regex in patterns.items()}


def scan_html(path):
    text = path.read_text(encoding="utf-8")
    result = {"inline_script": len(INLINE_SCRIPT.findall(text)),
              "inline_style": len(STYLE_ATTR.findall(text)),
              "inline_events": len(EVENT_ATTR.findall(text))}
    return result



def strip_text_table(text):
    """排除页面 TEXT 表本身；表内文案是允许的集中管理区。"""
    match = re.search(r"var\s+TEXT\s*=\s*\{", text)
    if not match:
        return text
    start = match.start()
    brace = text.index("{", match.start())
    depth = 0
    i = brace
    while i < len(text):
        if text[i] == "{":
            depth += 1
        elif text[i] == "}":
            depth -= 1
            if depth == 0:
                end = i + 1
                if end < len(text) and text[end] == ";":
                    end += 1
                return text[:start] + text[end:]
        i += 1
    return text

def scan_js(path):
    text = path.read_text(encoding="utf-8")
    scannable = strip_text_table(text)
    lines = [line for line in scannable.splitlines() if CJK_LITERAL.search(line)]
    return {"chinese_lines": len(lines),
            "html_tags": len(HTML_TAG.findall(text)),
            "style": len(STYLE_ATTR.findall(text))}


def current_state():
    state = {"app": {}, "shared_html": {}, "shared_js": {}}

    app_total = {"inline_script": 0, "inline_style": 0, "inline_events": 0}
    for path in APP_WEB.glob("*.html"):
        result = scan_html(path)
        for key in app_total:
            app_total[key] += result[key]
    strings = STRINGS.read_text(encoding="utf-8")
    app_total["strings_web"] = len(re.findall(r'<string name="web_[^"]+"', strings))
    java = WEBREMOTE.read_text(encoding="utf-8")
    app_total["webremote_html"] = len(HTML_TAG.findall(java))
    app_total["webremote_style"] = len(STYLE_ATTR.findall(java))
    app_total["webremote_events"] = len(EVENT_ATTR.findall(java))
    app_total["server_html"] = len(HTML_TAG.findall(SERVER_PY.read_text(encoding="utf-8")))
    state["app"] = app_total

    for path in sorted(SHARED.glob("*.html")):
        state["shared_html"][path.name] = scan_html(path)
    for path in sorted(SHARED.glob("*.js")):
        result = scan_js(path)
        if any(result.values()):
            state["shared_js"][path.name] = result
    return state


def diff(current, allowed):
    """返回 (新增违规, 可更新提示)。"""
    problems = []
    notes = []
    for section in ("app", "shared_html", "shared_js"):
        allowed_section = allowed.get(section, {})
        for name, values in current[section].items():
            if isinstance(values, dict):
                base = allowed_section.get(name, {})
                for metric, value in values.items():
                    limit = int(base.get(metric, 0))
                    if value > limit:
                        problems.append("%s/%s %s: %d > %d" % (section, name, metric, value, limit))
                    elif value < limit:
                        notes.append("%s/%s %s: %d < %d" % (section, name, metric, value, limit))
            else:
                limit = int(allowed_section.get(name, 0))
                if values > limit:
                    problems.append("%s %s: %d > %d" % (section, name, values, limit))
                elif values < limit:
                    notes.append("%s %s: %d < %d" % (section, name, values, limit))
    return problems, notes


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--update", action="store_true", help="用当前状态覆盖 allowlist")
    parser.add_argument("--strict", action="store_true", help="发现新增违规时退出 1")
    args = parser.parse_args()

    current = current_state()
    if args.update:
        ALLOWLIST.write_text(json.dumps(current, ensure_ascii=False, indent=2) + "\n",
                             encoding="utf-8")
        print("frontend layering baseline updated")
        return 0

    allowed = json.loads(ALLOWLIST.read_text(encoding="utf-8"))
    problems, notes = diff(current, allowed)
    for problem in problems:
        print("::warning::frontend layering 新增违规: " + problem)
    for note in notes[:10]:
        print("note: 债务已减少，可 --update: " + note)

    if problems:
        print("frontend layering: %d new violation(s) (allowlist 只减不增)" % len(problems))
        if args.strict:
            return 1
    else:
        print("frontend layering OK (existing debt is allowlisted)")
    return 0


if __name__ == "__main__":
    sys.exit(main())
