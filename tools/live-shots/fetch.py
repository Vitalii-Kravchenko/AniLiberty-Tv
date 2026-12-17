#!/usr/bin/env python3
"""Свежие данные API для снимков на настоящих данных (LiveShotsTest).

Скачивает «Новые эпизоды», расписание недели, полные релизы из «Новых эпизодов», их франшизы и все
картинки из них (постеры, широкие фоны, кадры серий) в папку вне git:

    python3 tools/live-shots/fetch.py [папка]      # по умолчанию app/build/live-shots

Картинки кладутся как img/<md5 пути>, так их ищет тест. Только публичный API, без токенов.
"""
import concurrent.futures
import hashlib
import json
import os
import sys
import urllib.request

API = "https://anilibria.top/api/v1"
SITE = "https://anilibria.top"
UA = {"User-Agent": "AniLibertyTV-live-shots"}


def get(url: str) -> bytes:
    req = urllib.request.Request(url, headers=UA)
    with urllib.request.urlopen(req, timeout=30) as r:
        return r.read()


def save_json(path: str, data) -> None:
    with open(path, "w", encoding="utf-8") as f:
        json.dump(data, f, ensure_ascii=False)


def images(node, out: set) -> None:
    """Все пути картинок из ответа: строки вида /storage/…"""
    if isinstance(node, dict):
        for v in node.values():
            images(v, out)
    elif isinstance(node, list):
        for v in node:
            images(v, out)
    elif isinstance(node, str) and node.startswith("/storage/") and node.rsplit(".", 1)[-1] in ("jpg", "jpeg", "png", "webp"):
        out.add(node)


def main() -> None:
    root = os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
    out = sys.argv[1] if len(sys.argv) > 1 else os.path.join(root, "app", "build", "live-shots")
    img_dir = os.path.join(out, "img")
    os.makedirs(img_dir, exist_ok=True)

    latest = json.loads(get(f"{API}/anime/releases/latest?limit=20"))
    week = json.loads(get(f"{API}/anime/schedule/week"))
    save_json(os.path.join(out, "latest.json"), latest)
    save_json(os.path.join(out, "week.json"), week)

    paths: set = set()
    images(latest, paths)
    images(week, paths)
    for r in latest:
        full = json.loads(get(f"{API}/anime/releases/{r['id']}"))
        save_json(os.path.join(out, f"r{r['id']}.json"), full)
        images(full, paths)
        franchises = json.loads(get(f"{API}/anime/franchises/release/{r['id']}"))
        save_json(os.path.join(out, f"fr{r['id']}.json"), franchises)
        images(franchises, paths)

    def load(p: str) -> bool:
        dest = os.path.join(img_dir, hashlib.md5(p.encode()).hexdigest())
        if os.path.exists(dest):
            return True
        try:
            data = get(SITE + p)
        except Exception as e:  # битая картинка на сайте — тест покажет, какая
            print(f"нет {p}: {e}", file=sys.stderr)
            return False
        with open(dest, "wb") as f:
            f.write(data)
        return True

    with concurrent.futures.ThreadPoolExecutor(8) as pool:
        ok = sum(pool.map(load, sorted(paths)))
    print(f"{out}: релизов {len(latest)}, в расписании {len(week)}, картинок {ok} из {len(paths)}")


if __name__ == "__main__":
    main()
