#!/usr/bin/env python3
"""
Подставной сервер для проверки аккаунта на эмуляторе (reports-check.sh, класс ReportsAccount).

Всё, что видит гость, — настоящее: такие запросы уходят на сайт без изменений. Запросы аккаунта сервер
обслуживает сам, с придуманным зрителем: настоящего аккаунта и токена в проверке нет. Ответы и коды —
как у сайта (проверено 16–23.12.2026), включая неудобное: закрытой сессии он отвечает 403, а не 401, и
минуту отдаёт прежний ответ по тому же адресу.

Команды проверки — GET /_test/<команда>/<параметры>, ответ — одна короткая строка.
"""
import json
import re
import threading
import time
import urllib.error
import urllib.parse
import urllib.request
from datetime import datetime, timedelta, timezone
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

SITE = "https://anilibria.top"
API = "/api/v1"
PORT = 8099
REFUSED = {"message": "This action is unauthorized."}
COLLECTIONS = ("WATCHING", "PLANNED", "WATCHED", "POSTPONED", "ABANDONED")

lock = threading.RLock()
site_cache = {}
own_cache = {}


def iso(t=None):
    return datetime.fromtimestamp(t if t is not None else time.time(), timezone.utc).strftime("%Y-%m-%dT%H:%M:%S+00:00")


def site(path, ttl=600):
    """GET с сайта: (код, тип, тело). Повторы — из памяти, чтобы не дёргать сайт проверкой."""
    with lock:
        hit = site_cache.get(path)
        if hit and hit[0] > time.time():
            return hit[1]
    req = urllib.request.Request(SITE + path, headers={"User-Agent": "AniLibertyTvBox/check (Android TV)", "Accept": "application/json"})
    try:
        with urllib.request.urlopen(req, timeout=20) as r:
            out = (r.status, r.headers.get("Content-Type", "application/json"), r.read())
    except urllib.error.HTTPError as e:
        return e.code, e.headers.get("Content-Type", "application/json"), e.read()
    with lock:
        site_cache[path] = (time.time() + ttl, out)
    return out


def site_json(path):
    code, _, body = site(API + path)
    return json.loads(body) if code == 200 else None


class State:
    def __init__(self):
        self.codes = {}      # код входа → подтверждён ли на сайте
        self.accept = False
        self.tokens = {}     # токен → жив ли
        self.favorites = {}  # релиз → когда добавлен
        self.collections = {}
        self.ratings = {}
        self.views = {}      # серия → {time, is_watched, updated_at}
        self.last = {}       # что спросили последним: для проверок фильтров
        self.releases = {}
        self.sessions = [
            {"id": "otherSession", "device": {"name": "iPhone", "version": 18.7, "platform": "iOS"}, "browser": {"name": "Safari", "version": 27.2},
             "user_id": 42, "location": {"country": "Germany", "iso_code": "DE"}, "is_mobile": True, "is_desktop": False, "is_current": False, "last_active": iso(time.time() - 7200)},
        ]
        self.profile = {
            "id": 42, "login": "animeshnik", "email": "user@example.com", "nickname": "Animeshnik",
            "avatar": {"preview": None, "thumbnail": None, "optimized": {"preview": None, "thumbnail": None}},
            "torrents": {"passkey": "x", "uploaded": None, "downloaded": None}, "is_banned": False, "is_new": True, "is_admin": False,
            "permissions": [], "created_at": "2026-12-16T19:59:30+00:00", "is_with_video_ads": True, "is_with_content_ads": True, "is_with_video_ads_always": False,
        }

        self.second = None   # второй аккаунт сайта: свой профиль, избранное и история

    OWN = ("profile", "favorites", "collections", "ratings", "views")

    def switch(self):
        """Дальше входят в другой аккаунт: у него всё своё."""
        mine = {k: getattr(self, k) for k in self.OWN}
        new = self.second or {
            "profile": {**self.profile, "id": 43, "login": "second", "nickname": "Second"}, "favorites": {}, "collections": {}, "ratings": {}, "views": {},
        }
        for k, v in new.items():
            setattr(self, k, v)
        self.second = mine

    def seed(self):
        """Избранное и «Смотрю» — на две страницы, история — на две: 40 релизов каталога."""
        items = []
        for page in (1, 2):
            got = site_json(f"/anime/catalog/releases?page={page}&limit=50&f%5Bsorting%5D=FRESH_AT_DESC")
            items += got["data"] if got else []
        for r in items:
            self.releases[r["id"]] = r
        ids = [r["id"] for r in items]
        now = time.time()
        self.favorites = {r: now - i * 3600 for i, r in enumerate(ids[:40])}
        self.collections = {r: "WATCHING" for r in ids[30:75]}
        self.collections.update({r: "PLANNED" for r in ids[75:80]})
        self.collections.update({r: "WATCHED" for r in ids[80:83]})
        for i, r in enumerate(ids[40:75]):
            full = site_json(f"/anime/releases/{r}")
            eps = sorted((full or {}).get("episodes") or [], key=lambda e: e.get("sort_order") or 0)
            if not eps:
                continue
            e = eps[0]
            dur = e.get("duration") or 1400
            done = i % 3 == 0
            # первая — сегодня, дальше — всё старше: есть и «Сегодня», и «За неделю», и «За месяц»
            self.views[e["id"]] = {"time": dur if done else dur // 3, "is_watched": done, "updated_at": now - i * i * 1800, "episode": self.episode(e, full)}

    @staticmethod
    def episode(e, release):
        rel = {k: v for k, v in release.items() if k not in ("episodes", "torrents", "members", "sponsor")}
        return {**e, "release_id": release["id"], "release": rel}

    def release(self, rid):
        if rid not in self.releases:
            full = site_json(f"/anime/releases/{rid}")
            if full:
                self.releases[rid] = full
        return self.releases.get(rid)

    def view(self, eid, seconds, watched):
        old = self.views.get(eid)
        ep = old["episode"] if old else None
        if ep is None:
            e = site_json(f"/anime/releases/episodes/{eid}")
            if e:
                ep = self.episode(e, e["release"])
        self.views[eid] = {"time": seconds, "is_watched": watched, "updated_at": time.time(), "episode": ep}


state = State()


def page(items, q, extra=None):
    limit = int(q.get("limit", ["30"])[0])
    n = int(q.get("page", ["1"])[0])
    part = items[(n - 1) * limit:n * limit]
    pages = max(1, -(-len(items) // limit))
    meta = {"pagination": {"total": len(items), "count": len(part), "per_page": limit, "current_page": n, "total_pages": pages, "links": {}}}
    return {"data": part, "meta": {**(extra or {}), **meta}}


def cut(release, q):
    drop = set(",".join(q.get("exclude", [])).split(","))
    return {k: v for k, v in release.items() if k not in drop}


def filtered(ids, q):
    """Фильтры, как у сайта: жанры — все выбранные, остальное — любой из выбранных."""
    def chosen(name):
        return [v for v in ",".join(q.get(f"f[{name}]", [])).split(",") if v]
    out = []
    for r in filter(None, map(state.release, ids)):
        if not all(int(g) in [x["id"] for x in r.get("genres") or []] for g in chosen("genres")):
            continue
        if chosen("types") and (r.get("type") or {}).get("value") not in chosen("types"):
            continue
        if chosen("years") and str(r.get("year")) not in chosen("years"):
            continue
        if chosen("age_ratings") and (r.get("age_rating") or {}).get("value") not in chosen("age_ratings"):
            continue
        text = "".join(q.get("f[search]", [])).lower()
        if text and text not in json.dumps(r.get("name"), ensure_ascii=False).lower():
            continue
        out.append(r)
    return out


def ordered(items, sorting):
    key, back = sorting.rsplit("_", 1)
    value = {
        "FRESH_AT": lambda r: r.get("fresh_at") or "", "CREATED_AT": lambda r: state.favorites.get(r["id"], 0),
        "RATING": lambda r: (r.get("rating") or {}).get("average") or 0, "YEAR": lambda r: r.get("year") or 0,
    }.get(key, lambda r: 0)
    return sorted(items, key=value, reverse=back == "DESC")


def references(kind, ids):
    rs = list(filter(None, map(state.release, ids)))
    if kind == "genres":
        return list({g["id"]: g for r in rs for g in r.get("genres") or []}.values())
    if kind == "years":
        return sorted({r["year"] for r in rs if r.get("year")})
    field = "type" if kind == "types" else "age_rating"
    return list({r[field]["value"]: r[field] for r in rs if r.get(field)}.values())


def history(q):
    today = datetime.now(timezone.utc).replace(hour=0, minute=0, second=0, microsecond=0)
    since = {"today": today, "yesterday": today - timedelta(days=1), "week": today - timedelta(days=7), "month": today - timedelta(days=30)}
    rows = sorted((v for v in state.views.items() if v[1]["episode"]), key=lambda v: -v[1]["updated_at"])

    def within(v, period):
        t = v[1]["updated_at"]
        return t >= since[period].timestamp() and (period != "yesterday" or t < today.timestamp())
    counts = {p: sum(within(v, p) for v in rows) for p in since}
    counts.update(unwatched=sum(not v[1]["is_watched"] for v in rows), watched=sum(v[1]["is_watched"] for v in rows))
    if "f[period]" in q:
        rows = [v for v in rows if within(v, q["f[period]"][0])]
    if "f[status]" in q:
        rows = [v for v in rows if v[1]["is_watched"] == (q["f[status]"][0] == "watched")]
    data = [{
        "id": abs(hash(e)) % 10**9, "time": v["time"], "user_id": 42, "is_watched": v["is_watched"], "updated_at": iso(v["updated_at"]),
        "release_episode_id": e, "release_episode": v["episode"],
    } for e, v in rows]
    return page(data, q, {"counts": counts})


def own_get(path, q):
    """Чтения аккаунта: (код, ответ)."""
    me = "/accounts/users/me"
    if path == f"{me}/profile":
        return 200, state.profile
    if path == f"{me}/favorites/ids":
        return 200, list(state.favorites)
    if path == f"{me}/collections/ids":
        return 200, [[r, c] for r, c in state.collections.items()]
    if path == f"{me}/favorites/releases":
        items = ordered(filtered(state.favorites, q), q.get("f[sorting]", ["FRESH_AT_DESC"])[0])
        state.last["favorites"] = (q, len(items))
        return 200, page([cut(r, q) for r in items], q)
    if path == f"{me}/collections/releases":
        kind = q.get("type_of_collection", ["WATCHING"])[0]
        items = filtered([r for r, c in state.collections.items() if c == kind], q)
        state.last["collections"] = (q, len(items))
        return 200, page([cut(r, q) for r in items], q)
    m = re.fullmatch(rf"{me}/(favorites|collections)/references/(genres|types|years|age-ratings)", path)
    if m:
        return 200, references(m[2], state.favorites if m[1] == "favorites" else state.collections)
    if path == f"{me}/views/history":
        out = history(q)
        state.last["history"] = (q, out["meta"]["pagination"]["total"])
        return 200, out
    if path == f"{me}/views/timecodes":
        since = datetime.fromisoformat(q["since"][0]).timestamp() if "since" in q else 0
        return 200, [[e, v["time"], v["is_watched"]] for e, v in state.views.items() if v["updated_at"] >= since]
    m = re.fullmatch(r"/anime/releases/(\d+)/episodes/timecodes", path)
    if m:
        return 200, [{"time": v["time"], "is_watched": v["is_watched"], "updated_at": iso(v["updated_at"]), "release_episode_id": e, "user_id": 42}
                     for e, v in state.views.items() if v["episode"] and v["episode"]["release_id"] == int(m[1])]
    m = re.fullmatch(r"/anime/releases/(\d+)/rating", path)
    if m:
        return 200, {"release_id": int(m[1]), "score": state.ratings.get(int(m[1]))}
    if path == f"{me}/settings/sessions/fetchUserSessions":
        current = {"id": "thisSession", "device": {"name": False, "version": False, "platform": False}, "browser": {"name": False, "version": False}, "user_id": 42,
                   "location": {"country": "Poland", "iso_code": "PL"}, "is_mobile": False, "is_desktop": False, "is_current": True, "last_active": iso()}
        return 200, [current] + state.sessions
    return None


def own_change(method, path, body):
    """Изменения в аккаунте: (код, ответ)."""
    me = "/accounts/users/me"
    if path == "/accounts/users/auth/logout":
        return 200, {}
    if path == f"{me}/favorites":
        for x in body:
            state.favorites.pop(x["release_id"], None) if method == "DELETE" else state.favorites.setdefault(x["release_id"], time.time())
        return 200, list(state.favorites)
    if path == f"{me}/collections":
        for x in body:
            if method == "DELETE":
                state.collections.pop(x["release_id"], None)
            elif x["type_of_collection"] in COLLECTIONS:
                state.collections[x["release_id"]] = x["type_of_collection"]
        return 200, [[r, c] for r, c in state.collections.items()]
    if path == f"{me}/views/timecodes":
        for x in body:
            state.views.pop(x["release_episode_id"], None) if method == "DELETE" else state.view(x["release_episode_id"], x["time"], x["is_watched"])
        return 200, []
    m = re.fullmatch(r"/anime/releases/(\d+)/rating", path)
    if m:
        state.ratings.pop(int(m[1]), None) if method == "DELETE" else state.ratings.__setitem__(int(m[1]), body["score"])
        return 200, {"release_id": int(m[1]), "score": state.ratings.get(int(m[1]))}
    m = re.fullmatch(rf"{me}/settings/site/toggleIsWith(VideoAds|VideoAdsAlways|ContentAds)", path)
    if m:
        key = {"VideoAds": "is_with_video_ads", "VideoAdsAlways": "is_with_video_ads_always", "ContentAds": "is_with_content_ads"}[m[1]]
        state.profile[key] = not state.profile[key]
        return 200, state.profile
    if path == f"{me}/settings/account/updateNickname":
        state.profile["nickname"] = body["new_nickname"]
        return 200, state.profile
    if path == f"{me}/settings/account/updateLogin":
        state.profile["login"] = body["new_login"]
        return 200, state.profile
    if path == f"{me}/settings/account/updatePassword":
        if body["current_password"] != "secret1":
            return 422, {"message": "Неверный пароль", "errors": {"current_password": ["Неверный пароль"]}}
        return 200, {}
    if path.startswith(f"{me}/settings/sessions/"):
        name = path.rsplit("/", 1)[1]
        state.sessions = [] if name == "deleteAllOtherSessions" else [s for s in state.sessions if s["id"] != name]
        return 200, {}
    return None


def login(path, body):
    if path == "/accounts/otp/get":
        code = f"{100000 + int(time.time() * 7) % 899999}"
        state.codes[code] = body.get("device_id")
        return 200, {"otp": {"code": code, "user_id": None, "device_id": body.get("device_id"), "expired_at": iso(time.time() + 300)}, "remaining_time": 299.9}
    if path == "/accounts/otp/login":
        if state.codes.get(str(body["code"])) != body["device_id"]:
            return 404, {"message": "Код не найден"}
        if not state.accept:
            return 401, {"code": "CODE_IS_NOT_ACCEPTED", "message": "Код ещё не подтверждён"}
        state.accept = False
    elif path == "/accounts/users/auth/login":
        if (body.get("login"), body.get("password")) != ("animeshnik", "secret1"):
            return 401, {"error": "Неверный логин или пароль"}
    else:
        return None
    token = f"check-{len(state.tokens) + 1}"
    state.tokens[token] = True
    return 200, {"token": token}


def command(parts):
    """Команды проверки: подтвердить код, посмотреть с другого устройства, закрыть сессию, спросить состояние."""
    name, *a = parts
    # ответ уходит в системное свойство эмулятора: только латиница, до 90 знаков
    if name == "confirm":
        state.accept = True
    elif name == "close":
        state.tokens = {t: False for t in state.tokens}
    elif name == "switch":
        state.switch()
    elif name == "watch":
        state.view(a[0], int(a[1]), False)
    elif name == "time":
        v = state.views.get(a[0])
        return f"{int(v['time'])} {str(v['is_watched']).lower()}" if v else "none"
    elif name == "marks":
        r = site_json(f"/anime/releases/{a[0]}")["id"]
        return f"fav={str(r in state.favorites).lower()} col={state.collections.get(r)} score={state.ratings.get(r)}"
    elif name == "asked":
        q, n = state.last.get(a[0], ({}, -1))
        shown = {k.removeprefix("f[").removesuffix("]"): v[0] for k, v in q.items() if k == "page" or k.startswith("f[")}
        return " ".join([str(n)] + [f"{k}={v}" for k, v in shown.items() if k != "sorting"])
    elif name == "ads":
        return " ".join(str(state.profile[k]).lower() for k in ("is_with_video_ads", "is_with_video_ads_always", "is_with_content_ads"))
    elif name == "sizes":
        return f"{len(state.favorites)} {len(state.collections)} {len(state.views)}"
    else:
        return "unknown"
    return "ok"


class Handler(BaseHTTPRequestHandler):
    protocol_version = "HTTP/1.1"

    def log_message(self, *_):
        pass

    def answer(self, code, body, kind="application/json"):
        data = body if isinstance(body, bytes) else json.dumps(body, ensure_ascii=False).encode()
        self.send_response(code)
        self.send_header("Content-Type", kind)
        self.send_header("Cache-Control", "no-cache, private")
        self.send_header("Content-Length", str(len(data)))
        self.end_headers()
        self.wfile.write(data)

    def handle_any(self):
        length = int(self.headers.get("Content-Length") or 0)
        raw = self.rfile.read(length) if length else b""
        path, _, query = self.path.partition("?")
        if path.startswith("/_test/"):
            with lock:
                out = command(path[len("/_test/"):].split("/"))
            return self.answer(200, out.encode(), "text/plain; charset=utf-8")
        own = path.removeprefix(API)
        q = urllib.parse.parse_qs(query)
        body = json.loads(raw) if raw else {}
        if own == "/app/status":
            # без списка зеркал: иначе приложение после первого сбоя ушло бы на настоящий сайт
            return self.answer(200, {"request": {"country": "Poland", "iso_code": "PL"}, "is_alive": True, "available_api_endpoints": []})
        if self.command == "POST":
            with lock:
                out = login(own, body)
            if out:
                return self.answer(*out)
        personal = own.startswith("/accounts/") or re.fullmatch(r"/anime/releases/\d+/(rating|episodes/timecodes)", own)
        if personal:
            token = (self.headers.get("Authorization") or "").removeprefix("Bearer ")
            key = (token, self.path)
            if self.command == "GET" and key in own_cache and own_cache[key][0] > time.time():
                _, out, last = own_cache[key]
                state.last.update(last)
                return self.answer(*out)
            if not state.tokens.get(token):
                return self.answer(403, REFUSED)
            with lock:
                before = dict(state.last)
                out = own_get(own, q) if self.command == "GET" else own_change(self.command, own, body)
                if own == "/accounts/users/auth/logout":
                    state.tokens[token] = False
                if out and self.command == "GET":
                    out = (out[0], json.dumps(out[1], ensure_ascii=False).encode())
                    own_cache[key] = (time.time() + 60, out, {k: v for k, v in state.last.items() if before.get(k) is not v})
                if self.command != "GET":
                    print(f"{iso()} {self.command} {own} {raw.decode()[:300]} → {out[0] if out else 404}", flush=True)
            return self.answer(*(out or (404, {"message": "Нет такого адреса"})))
        if self.command != "GET":
            return self.answer(404, {"message": "Нет такого адреса"})
        try:
            code, kind, data = site(self.path)
        except OSError as e:
            return self.answer(502, {"message": str(e)})
        return self.answer(code, data, kind)

    do_GET = do_POST = do_DELETE = handle_any


if __name__ == "__main__":
    state.seed()
    print(f"{iso()} готов: избранное, коллекции, история — {command(['sizes'])}", flush=True)
    ThreadingHTTPServer(("0.0.0.0", PORT), Handler).serve_forever()
