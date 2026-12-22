#!/usr/bin/env python3
"""Собирает version.json для обновления приложения (PLAN §6.9).

Аргументы: версия (0.4.0), путь к APK, файл со списком изменений, URL APK в релизе,
необязательно — путь к профилю .dm и его URL (установка сразу компилирует приложение по профилю).
"""
import hashlib
import json
import os
import re
import sys
from datetime import datetime, timezone

version, apk, notes_path, url = sys.argv[1:5]
dm, dm_url = (sys.argv[5:7] + [None, None])[:2]
m = re.fullmatch(r"(\d+)\.(\d{1,2})\.(\d{1,2})(?:-beta(\d{0,2}))?", version)
if not m:
    sys.exit(f"Версия должна быть вида X.Y.Z, X.Y.Z-beta или X.Y.Z-betaN: {version}")
major, minor, patch = (int(n) for n in m.groups()[:3])
# этап: тестовые 1–98 («-beta» = 1, «-beta2» = 2), стабильная 99 (та же формула — в app/build.gradle.kts и VersionMath)
stage = 99 if m[4] is None else int(m[4] or 1)
if m[4] is not None and not 1 <= stage <= 98:
    sys.exit("Номер тестовой сборки — от 1 до 98")

def sha256(path):
    h = hashlib.sha256()
    with open(path, "rb") as f:
        for chunk in iter(lambda: f.read(1 << 16), b""):
            h.update(chunk)
    return h.hexdigest()

notes = []
if os.path.exists(notes_path):
    for line in open(notes_path, encoding="utf-8"):
        line = re.sub(r"^\s*[-*•]\s*", "", line).strip()
        # подпись тега (если есть) в список изменений не попадает
        if line.startswith("-----BEGIN"):
            break
        if line:
            notes.append(line)

info = {
    "versionCode": major * 1_000_000 + minor * 10_000 + patch * 100 + stage,
    "versionName": version,
    "minSdk": 26,
    "apkUrl": url,
    "size": os.path.getsize(apk),
    "sha256": sha256(apk),
    "publishedAt": os.environ.get("PUBLISHED_AT")
    or datetime.now(timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ"),
    "notes": notes or ["Исправления и улучшения"],
    "minSupportedVersionCode": int(os.environ.get("MIN_SUPPORTED_VERSION_CODE", "0")),
}
if dm and dm_url and os.path.exists(dm):
    info["dmUrl"] = dm_url
    info["dmSize"] = os.path.getsize(dm)
    info["dmSha256"] = sha256(dm)
print(json.dumps(info, ensure_ascii=False, indent=2))
