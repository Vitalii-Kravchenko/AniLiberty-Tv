// Проверка Worker'а без Cloudflare: node test.mjs (Node 20+). KV и GitHub — заглушки в памяти.
import assert from "node:assert/strict";
import worker from "./worker.js";

const store = new Map();
const kv = {
  async get(k, type) { const v = store.get(k)?.value; if (v == null) return null; return type === "json" ? JSON.parse(v) : v; },
  async put(k, v, opts = {}) { store.set(k, { value: v, metadata: opts.metadata }); },
  async getWithMetadata(k) { const e = store.get(k); return e ? { value: e.value, metadata: e.metadata } : { value: null, metadata: null }; },
};
const env = { REPORTS: kv, REPO: "owner/reports", GITHUB_TOKEN: "test" };
const github = [];
globalThis.fetch = async (url, init) => {
  github.push({ url: String(url), method: init.method, body: JSON.parse(init.body) });
  return new Response(JSON.stringify({ number: 7 }), { status: 201 });
};
const call = (path, init) => worker.fetch(new Request("https://w.example" + path, init), env);
const jpeg = (n) => { const b = new Uint8Array(n); b.set([0xff, 0xd8, 0xff, 0xe0]); return new Blob([b], { type: "image/jpeg" }); };

// отчёт с приставки
let r = await call("/report", { method: "POST", body: JSON.stringify({ id: "R-TEST", kind: "manual", device_id: "0000beef", title: "t", body: "b" }) });
assert.equal(r.status, 200);

// страница для телефона: есть поле фото и скрипт сжатия
r = await call("/r/R-TEST");
let html = await r.text();
assert.match(html, /type="file"/);
assert.match(html, /до 3\)/);
assert.match(html, /const MAX = 3, BYTES = 600000/);
assert.match(html, /integrity = HEIF_SRI/);
assert.match(html, /image\\\/hei\[cf\]/);

// описание с двумя фото и одной «картинкой», которая на деле HTML
let fd = new FormData();
fd.append("text", "чёрный экран @someone");
fd.append("photo", jpeg(1000), "a.jpg");
fd.append("photo", jpeg(2000), "b.jpg");
fd.append("photo", new Blob(["<svg onload=alert(1)>"], { type: "image/svg+xml" }), "x.svg");
r = await call("/r/R-TEST", { method: "POST", body: fd });
html = await r.text();
assert.equal(r.status, 200);
assert.match(html, /Фото: 2/);
assert.match(html, /не картинка/);
let c = github.at(-1);
assert.match(c.url, /issues\/7\/comments$/);
assert.match(c.body.body, /@\u200bsomeone/);
const links = [...c.body.body.matchAll(/!\[Фото \d\]\((https:\/\/w\.example\/p\/[0-9a-f]{32})\)/g)].map((m) => m[1]);
assert.equal(links.length, 2);

// фото отдаётся как JPEG, чужой ключ — 404
r = await call(new URL(links[0]).pathname);
assert.equal(r.status, 200);
assert.equal(r.headers.get("content-type"), "image/jpeg");
assert.equal((await r.arrayBuffer()).byteLength, 1000);
assert.equal((await call("/p/" + "0".repeat(32))).status, 404);

// третье фото к отчёту принимается, четвёртое — уже нет; большое — нет
fd = new FormData();
fd.append("text", "ещё");
fd.append("photo", jpeg(1000), "c.jpg");
fd.append("photo", jpeg(1000), "d.jpg");
fd.append("photo", jpeg(700_000), "big.jpg");
r = await call("/r/R-TEST", { method: "POST", body: fd });
html = await r.text();
assert.match(html, /Фото: 1/);
assert.match(html, /уже 3 фото/);
assert.match(html, /больше 600 КБ/);

// страница больше не предлагает фото
html = await (await call("/r/R-TEST")).text();
assert.doesNotMatch(html, /type="file"/);

// только фото без текста — можно; пусто — нельзя; с телевизора фото игнорируются
fd = new FormData();
r = await call("/r/R-TEST", { method: "POST", body: fd });
assert.equal(r.status, 400);
r = await call("/r/R-TEST", { method: "POST", body: new URLSearchParams({ text: "с пульта", source: "tv" }) });
assert.equal(r.status, 200);
assert.match(github.at(-1).body.body, /с телевизора/);

// телефон сообщил, что фото не открылось (HEIF, который не удалось перевести, или битый файл)
fd = new FormData();
fd.append("text", "фото не открылось");
fd.append("failed", "1");
html = await (await call("/r/R-TEST", { method: "POST", body: fd })).text();
assert.match(html, /не открылось на телефоне: 1/);
assert.match(github.at(-1).body.body, /не открылось на телефоне: 1/);

// дневной лимит фото на сервер
const day = new Date().toISOString().slice(0, 10);
await kv.put(`pd:${day}`, "30");
await call("/report", { method: "POST", body: JSON.stringify({ id: "R-TES2", kind: "manual", device_id: "0000beef", title: "t", body: "b" }) });
fd = new FormData();
fd.append("text", "x");
fd.append("photo", jpeg(1000), "e.jpg");
html = await (await call("/r/R-TES2", { method: "POST", body: fd })).text();
assert.match(html, /на сегодня фото достаточно/);

console.log("ok: все проверки Worker'а прошли");
