#!/usr/bin/env python3
"""Validate the NAS OpenAPI contract used by the server checks."""
import os
import subprocess
import sys
from pathlib import Path

import yaml
from openapi_spec_validator import validate

REQUIRED_PATHS = {
    "/api/admin/bootstrap",
    "/api/questions",
    "/api/questions/save",
    "/api/questions/delete",
    "/api/subjects",
    "/api/import",
    "/api/export.json",
    "/api/export.xlsx",
    "/api/restore",
    "/api/reset",
    "/api/mastery",
    "/api/mastery/reset",
    "/api/availability",
    "/api/next",
    "/api/submit",
    "/login",
    "/logout",
    "/password",
    "/devices",
    "/api/admin/password",
    "/api/devices",
    "/api/devices/clear",
    "/api/devices/rename",
    "/api/devices/delete",
    "/api/devices/merge",
    "/api/devices/port",
    "/api/devices/refresh",
    "/api/device/heartbeat",
}

PUBLIC_PATHS = {
    "/login",
    "/logout",
    "/api/availability",
    "/api/next",
    "/api/submit",
    "/api/device/heartbeat",
}


def _semver_tuple(text):
    """把 2.2.0 这类版本串转成可比较的元组（非数字段忽略）。"""
    import re as _re
    return tuple(int(p) for p in _re.findall(r"\d+", str(text))[:4])


def latest_tag():
    """取最近的 tag；取不到时先尝试补拉 tags，再退回 tag 列表（N-48）。"""
    def _run(cmd):
        return subprocess.run(cmd, check=True, capture_output=True, text=True,
                              timeout=20).stdout.strip()

    for cmd in (["git", "describe", "--tags", "--abbrev=0"],
                ["git", "tag", "--sort=-v:refname"]):
        try:
            out = _run(cmd)
            if out:
                return out.split("\n")[0].strip()
        except Exception:
            continue
    # 浅克隆常见：先补拉 tags 再试一次
    try:
        subprocess.run(["git", "fetch", "--tags", "--depth=1", "--quiet"],
                       capture_output=True, timeout=60)
        out = _run(["git", "describe", "--tags", "--abbrev=0"])
        if out:
            return out.split("\n")[0].strip()
    except Exception:
        pass
    return ""


def main():
    path = Path(sys.argv[1] if len(sys.argv) > 1 else "docs/server-api.yaml")
    spec = yaml.safe_load(path.read_text(encoding="utf-8"))
    if not isinstance(spec, dict):
        raise SystemExit("OpenAPI root must be an object")

    validate(spec)

    paths = spec.get("paths") or {}
    missing = sorted(REQUIRED_PATHS - set(paths))
    if missing:
        raise SystemExit("missing OpenAPI paths: " + ", ".join(missing))

    schemes = (spec.get("components") or {}).get("securitySchemes") or {}
    if "AdminCookie" not in schemes:
        raise SystemExit("missing AdminCookie security scheme")

    for path in PUBLIC_PATHS:
        for method, operation in paths.get(path, {}).items():
            if method.lower() not in ("get", "post"):
                continue
            if operation.get("security") != []:
                raise SystemExit("%s %s must be public (security: [])" % (method.upper(), path))

    tag = latest_tag()
    if tag:
        expected = tag[1:] if tag.startswith("v") else tag
        actual = str((spec.get("info") or {}).get("version") or "")
        if actual != expected:
            allow_ahead = os.environ.get("OPENAPI_ALLOW_AHEAD") == "1"
            if allow_ahead and _semver_tuple(actual) > _semver_tuple(expected):
                # 发版前置：版本号已抬高、tag 还没建，正式 tag 构建会用严格模式复核
                print("WARN: OpenAPI info.version %r 高于最新 tag %r（发版前置状态）"
                      % (actual, tag), file=sys.stderr)
            else:
                raise SystemExit(
                    "OpenAPI info.version %r does not match latest tag %r" % (actual, tag)
                )
    else:
        # 没有 tag 时不能假装通过：明确提示，CI 里可用 OPENAPI_REQUIRE_TAG=1 变硬失败（N-48）
        warning = ("WARN: 未能获取 git tag，已跳过 OpenAPI 版本一致性校验"
                   "（设置 OPENAPI_REQUIRE_TAG=1 可让这里失败）")
        print(warning, file=sys.stderr)
        if os.environ.get("OPENAPI_REQUIRE_TAG") == "1":
            raise SystemExit(warning)

    print("OpenAPI OK: %s (%d paths, version %s)" % (
        path, len(paths), (spec.get("info") or {}).get("version")))


if __name__ == "__main__":
    main()
