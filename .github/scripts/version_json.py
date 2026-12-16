#!/usr/bin/env python3
"""Собирает version.json для обновления приложения (PLAN §6.9).

Аргументы: версия (0.4.0), путь к APK, файл со списком изменений, URL APK в релизе.
"""
import hashlib
import json
import os
import re
import sys
from datetime import datetime, timezone

version, apk, notes_path, url = sys.argv[1:5]
nums = version.split("-")[0].split(".")
if len(nums) != 3 or not all(n.isdigit() for n in nums):
    sys.exit(f"Версия должна быть вида X.Y.Z: {version}")
major, minor, patch = map(int, nums)
if minor > 99 or patch > 99:
    sys.exit("Минор и патч — до 99")

sha = hashlib.sha256()
with open(apk, "rb") as f:
    for chunk in iter(lambda: f.read(1 << 16), b""):
        sha.update(chunk)

notes = []
if os.path.exists(notes_path):
    for line in open(notes_path, encoding="utf-8"):
        line = re.sub(r"^\s*[-*•]\s*", "", line).strip()
        # подпись тега (если есть) в список изменений не попадает
        if line.startswith("-----BEGIN"):
            break
        if line:
            notes.append(line)

print(json.dumps({
    "versionCode": major * 10000 + minor * 100 + patch,
    "versionName": version,
    "minSdk": 26,
    "apkUrl": url,
    "size": os.path.getsize(apk),
    "sha256": sha.hexdigest(),
    "publishedAt": os.environ.get("PUBLISHED_AT")
    or datetime.now(timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ"),
    "notes": notes or ["Исправления и улучшения"],
    "minSupportedVersionCode": int(os.environ.get("MIN_SUPPORTED_VERSION_CODE", "0")),
}, ensure_ascii=False, indent=2))
