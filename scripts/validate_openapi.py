#!/usr/bin/env python3
"""Validate the NAS OpenAPI contract used by the server checks."""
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


def latest_tag():
    try:
        result = subprocess.run(
            ["git", "describe", "--tags", "--abbrev=0"],
            check=True,
            capture_output=True,
            text=True,
        )
        return result.stdout.strip()
    except Exception:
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
            raise SystemExit(
                "OpenAPI info.version %r does not match latest tag %r" % (actual, tag)
            )

    print("OpenAPI OK: %s (%d paths, version %s)" % (
        path, len(paths), (spec.get("info") or {}).get("version")))


if __name__ == "__main__":
    main()
