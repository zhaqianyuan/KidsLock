#!/usr/bin/env python3
"""D-34 文案分层护栏（默认只报告，不阻断）。

检查两项：
1. `strings.xml` 是否新增了 `web_*` 文案（D-34 规定不得新增 token 文案）；
2. `WebRemoteServer` 里中文字面量的行数是否增加（后端不应新增中文句子）。

基线保存在 `dev-docs/copy-layering-baseline.json`；迁移/削减后运行
`python scripts/check_copy_layering.py --update` 更新基线。
默认退出码恒为 0（只报告）；`--strict` 时有问题退出 1。
"""
import argparse
import json
import re
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
BASELINE = ROOT / "dev-docs" / "copy-layering-baseline.json"
STRINGS = ROOT / "app" / "src" / "main" / "res" / "values" / "strings.xml"
SERVER = ROOT / "app" / "src" / "main" / "java" / "com" / "kidslock" / "app" / "WebRemoteServer.java"

CJK_LITERAL = re.compile(r'"[^"]*[\u4e00-\u9fff][^"]*"')


def web_string_keys():
    text = STRINGS.read_text(encoding="utf-8")
    return sorted(set(re.findall(r'<string name="(web_[^"]+)"', text)))


def server_cjk_lines():
    lines = SERVER.read_text(encoding="utf-8").splitlines()
    return [line.strip() for line in lines if CJK_LITERAL.search(line)]


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--update", action="store_true", help="用当前状态覆盖基线")
    parser.add_argument("--strict", action="store_true", help="发现问题时退出码 1")
    args = parser.parse_args()

    keys = web_string_keys()
    cjk = server_cjk_lines()
    current = {
        "web_string_keys": keys,
        "webremote_cjk_lines": len(cjk),
        "note": "D-34 基线：Web 页面不得新增 web_*；WebRemoteServer 不得新增中文字面量。",
    }

    if args.update:
        BASELINE.parent.mkdir(parents=True, exist_ok=True)
        BASELINE.write_text(json.dumps(current, ensure_ascii=False, indent=2) + "\n",
                            encoding="utf-8")
        print("baseline updated: %d web_* keys, %d CJK lines in WebRemoteServer"
              % (len(keys), len(cjk)))
        return 0

    baseline = json.loads(BASELINE.read_text(encoding="utf-8"))
    base_keys = set(baseline["web_string_keys"])
    added_keys = sorted(set(keys) - base_keys)
    removed_keys = sorted(base_keys - set(keys))
    base_cjk = int(baseline["webremote_cjk_lines"])
    grew = len(cjk) - base_cjk

    print("D-34 copy layering: web_* %d (baseline %d); WebRemoteServer CJK lines %d (baseline %d)"
          % (len(keys), len(base_keys), len(cjk), base_cjk))

    problems = []
    for key in added_keys:
        problems.append("strings.xml 新增 web_* 文案：%s" % key)
    if grew > 0:
        problems.append("WebRemoteServer 新增中文字面量 %d 行" % grew)

    for problem in problems:
        print("::warning::" + problem)

    for key in removed_keys:
        print("note: 已移除 web_* 文案：%s（请运行 --update 更新基线）" % key)

    if not problems:
        print("copy layering OK")
    if args.strict and problems:
        return 1
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
