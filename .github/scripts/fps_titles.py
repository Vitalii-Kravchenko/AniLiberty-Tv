"""Серии для замера частоты кадров (ReportsFps): «псевдоним|серия|длительность».

Берём то, где частота скорее всего не 23,976: веб-серии, дорамы, старое, фильмы — и немного обычных
сериалов для сравнения. fps_titles.py <часть> <сколько частей>
"""
import json, random, sys, time, urllib.request
from concurrent.futures import ThreadPoolExecutor

API = "https://anilibria.top/api/v1/"


def get(path):
    for n in range(4):
        try:
            return json.load(urllib.request.urlopen(urllib.request.Request(API + path, headers={"User-Agent": "Mozilla/5.0"}), timeout=30))
        except Exception as e:
            err = e
            time.sleep(2 * (n + 1))
    print(path, err, file=sys.stderr)
    return None


def main(part, parts):
    first = get("anime/catalog/releases?page=1&limit=50")
    pages = first["meta"]["pagination"]["total_pages"]
    with ThreadPoolExecutor(6) as ex:
        got = list(ex.map(lambda p: get(f"anime/catalog/releases?page={p}&limit=50"), range(1, pages + 1)))
        rel = sorted((r for p in got if p for r in p["data"]), key=lambda r: r["id"])
        kind = lambda r: (r["type"] or {}).get("value")
        web = [r for r in rel if kind(r) in ("ONA", "WEB", "DORAMA", None)]
        rest = [r for r in rel if r not in web]
        old = sorted(rest, key=lambda r: r["year"])[:40]
        rnd = random.Random(1)
        movies = rnd.sample([r for r in rest if kind(r) == "MOVIE"], 25)
        tv = rnd.sample([r for r in rest if kind(r) == "TV" and r not in old], 40)
        chosen = (web + old + movies + tv)[part::parts]
        for full in ex.map(lambda r: get(f"anime/releases/{r['id']}"), chosen):
            eps = [e for e in (full or {}).get("episodes") or [] if e.get("hls_480") or e.get("hls_720") or e.get("hls_1080")]
            if eps:
                e = eps[len(eps) // 2]
                print(f"{full['alias']}|{e['id']}|{e.get('duration') or 600}")


main(int(sys.argv[1]), int(sys.argv[2]))
