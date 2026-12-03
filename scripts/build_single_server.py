#!/usr/bin/env python3
"""Build a single-file server.py with all shared frontend assets embedded."""
import argparse
import base64
import json
import pathlib
import sys


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--server", required=True)
    parser.add_argument("--shared", required=True)
    parser.add_argument("--out", required=True)
    parser.add_argument("--version", default="dev")
    args = parser.parse_args()

    server = pathlib.Path(args.server)
    shared = pathlib.Path(args.shared)
    source = server.read_text(encoding="utf-8")
    version_marker = "VERSION = _detect_version()"
    if version_marker not in source:
        print("VERSION marker not found", file=sys.stderr)
        return 1
    source = source.replace(version_marker, "VERSION = " + json.dumps(args.version), 1)

    assets = []
    for path in sorted(shared.rglob("*")):
        if path.is_file() and path.suffix in (".js", ".css", ".html", ".json", ".woff2"):
            # 用相对 shared/ 的 posix 路径作为 key，partials/ 子目录也能被嵌入
            key = path.relative_to(shared).as_posix()
            assets.append((key, path.read_bytes()))

    if not assets:
        print("no shared assets found", file=sys.stderr)
        return 1

    marker = "EMBEDDED_ASSETS = {}"
    if marker not in source:
        print("EMBEDDED_ASSETS marker not found", file=sys.stderr)
        return 1

    lines = ["EMBEDDED_ASSETS = {"]
    for name, data in assets:
        # 用 json.dumps 生成字符串字面量：资产名里出现引号/反斜杠也不会破坏源码（N-47）
        lines.append("    %s: base64.b64decode(%s),"
                     % (json.dumps(name, ensure_ascii=False),
                        json.dumps(base64.b64encode(data).decode("ascii"))))
    lines.append("}")
    source = source.replace(marker, "\n".join(lines), 1)

    out = pathlib.Path(args.out)
    out.parent.mkdir(parents=True, exist_ok=True)
    out.write_text(source, encoding="utf-8", newline="\n")
    print("built %s with %d assets (%.1f KB)" % (out, len(assets), out.stat().st_size / 1024))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
