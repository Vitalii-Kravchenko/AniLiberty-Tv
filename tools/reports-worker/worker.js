// Сервер отчётов AniLiberty для Android TV (§6.8 PLAN.md): Cloudflare Worker, бесплатный план.
// Принимает отчёты с приставок и создаёт задачи в приватном репозитории GitHub.
// Ключ GitHub хранится только здесь, в секретах Cloudflare (GITHUB_TOKEN), — не в приложении.
//
//   POST /report   — отчёт с приставки (JSON), ответ { id, url }
//   GET  /r/:id    — страница «Опишите, что случилось» для телефона (по QR-коду)
//   POST /r/:id    — описание с телефона (или с клавиатуры телевизора, source=tv) комментарием к той же задаче,
//                    с телефона — ещё и до 3 фото (снимок экрана телевизора)
//   GET  /p/:key   — фото из отчёта (хранится в KV 45 дней, ссылка случайная)

const MAX_BYTES = 200_000;   // размер отчёта, как в приложении (Reports.MAX_BYTES)
const DAILY_LIMIT = 5;       // отчётов в сутки с одного устройства
const IP_DAILY_LIMIT = 30;   // и с одного адреса — от перебора случайных device_id
const NOTES_LIMIT = 5;       // описаний к одному отчёту
// Фото: телефон сам уменьшает их до 1600 px и сжимает в JPEG (обычно 150–400 КБ), сервер проверяет.
// Худший случай для бесплатного KV (1 ГБ): 30 фото × 600 КБ × 45 дней ≈ 810 МБ.
const PHOTOS_PER_REPORT = 3;     // фото к одному отчёту, на все описания вместе
const PHOTO_MAX_BYTES = 600_000; // одно фото после сжатия
const PHOTOS_DAILY = 30;         // фото в сутки на весь сервер
const PHOTO_TTL = 45 * 24 * 60 * 60;
const FORM_MAX_BYTES = PHOTOS_PER_REPORT * PHOTO_MAX_BYTES + 64_000;
const PHOTO_KEY_RE = /^[0-9a-f]{32}$/;
const DAY = 24 * 60 * 60;
const ID_RE = /^R-[2-9A-HJ-NP-Z]{4}$/;
const DEVICE_RE = /^[0-9a-f-]{4,36}$/;
const SIG_RE = /^[0-9a-f]{8}$/;

export default {
  async fetch(request, env) {
    const url = new URL(request.url);
    try {
      if (url.pathname === "/report" && request.method === "POST") return await report(request, env, url);
      const m = url.pathname.match(/^\/r\/(R-[0-9A-Z]{4})$/);
      if (m && request.method === "GET") return await describePage(m[1], env);
      if (m && request.method === "POST") return await describe(m[1], request, env, url);
      const ph = url.pathname.match(/^\/p\/([0-9a-f]{32})$/);
      if (ph && request.method === "GET") return await photo(ph[1], env);
      return text("Не найдено", 404);
    } catch (e) {
      console.log("ошибка", e && e.stack);
      return text("Ошибка сервера", 500);
    }
  },
};

async function report(request, env, url) {
  const size = Number(request.headers.get("content-length") || 0);
  if (size > MAX_BYTES) return json({ error: "too_large" }, 413);
  const raw = await request.text();
  if (raw.length > MAX_BYTES) return json({ error: "too_large" }, 413);
  let p;
  try { p = JSON.parse(raw); } catch { return json({ error: "bad_json" }, 400); }
  if (!ID_RE.test(p.id || "") || !DEVICE_RE.test(p.device_id || "") || !["manual", "crash"].includes(p.kind)) {
    return json({ error: "bad_request" }, 400);
  }
  if (p.signature != null && !SIG_RE.test(p.signature)) return json({ error: "bad_request" }, 400);

  const day = new Date().toISOString().slice(0, 10);
  const ip = request.headers.get("cf-connecting-ip") || "?";
  if (!(await countUp(env, `rl:${p.device_id}:${day}`, DAILY_LIMIT))) return json({ error: "limit" }, 429);
  if (!(await countUp(env, `ip:${ip}:${day}`, IP_DAILY_LIMIT))) return json({ error: "limit" }, 429);

  const title = String(p.title || p.id).slice(0, 120);
  const body = quiet(String(p.body || "")).slice(0, 60_000);
  let issue;
  if (p.kind === "crash" && p.signature) {
    // одинаковые падения — в одну задачу: комментарий и счётчик в заголовке
    const known = await env.REPORTS.get(`sig:${p.signature}`, "json");
    if (known) {
      issue = known.issue;
      const count = known.count + 1;
      await gh(env, `/issues/${issue}/comments`, "POST", { body: `Повтор ×${count}: отчёт ${p.id}\n\n${body}` });
      await gh(env, `/issues/${issue}`, "PATCH", { title: `[×${count}] ${known.title}` });
      await env.REPORTS.put(`sig:${p.signature}`, JSON.stringify({ ...known, count }));
    }
  }
  if (!issue) {
    const labels = [p.kind === "crash" ? "падение" : "проблема"];
    if (p.signature) labels.push(`sig-${p.signature}`);
    const created = await gh(env, "/issues", "POST", { title, body, labels });
    issue = created.number;
    if (p.signature) await env.REPORTS.put(`sig:${p.signature}`, JSON.stringify({ issue, count: 1, title }));
  }
  await env.REPORTS.put(`r:${p.id}`, String(issue), { expirationTtl: 30 * DAY });
  return json({ id: p.id, url: `${url.origin}/r/${p.id}` });
}

async function describePage(id, env) {
  if (!(await env.REPORTS.get(`r:${id}`))) return page("Отчёт не найден", "<p>Ссылка устарела: отчёты принимают описание 30 дней.</p>", 404);
  const left = PHOTOS_PER_REPORT - Number((await env.REPORTS.get(`rp:${id}`)) || 0);
  const photos = left > 0 ? `
      <label>Фото (необязательно, до ${left})</label>
      <label class="pick">Выбрать фото<input class="hide" name="photo" type="file" accept="image/*" multiple></label>
      <p class="hint" id="photos">Например, снимок экрана телевизора с ошибкой. Фото уменьшатся перед отправкой, данные о месте съёмки не отправляются.</p>` : "";
  return page(`Отчёт ${id}`, `
    <p>Отчёт с технической информацией уже у разработчика. Опишите, что случилось, — описание прикрепится к нему.</p>
    <form method="post" enctype="multipart/form-data">
      <label>Что случилось<textarea name="text" maxlength="4000" rows="7" placeholder="Например: при переходе к следующей серии плеер показывает чёрный экран"></textarea></label>${photos}
      <label>Контакт для ответа (необязательно)<input name="contact" maxlength="200" placeholder="Telegram или email"></label>
      <button>Отправить</button>
    </form>
    <script>${PHONE_JS.replace("__MAX__", String(Math.max(left, 0))).replace("__BYTES__", String(PHOTO_MAX_BYTES))}</script>`);
}

/**
 * Скрипт страницы: фото уменьшаются и пережимаются в JPEG прямо в телефоне (заодно пропадают
 * EXIF с местом съёмки), лишние отбрасываются. Без скрипта форма уйдёт как есть — сервер проверит сам.
 */
const PHONE_JS = `
const MAX = __MAX__, BYTES = __BYTES__;
const form = document.querySelector("form"), input = form.querySelector("input[type=file]");
const hint = document.getElementById("photos");
if (input) input.addEventListener("change", () => {
  const n = input.files.length;
  if (n > MAX) hint.textContent = "Выбрано " + n + ", отправятся первые " + MAX + ".";
  else if (n) hint.textContent = "Выбрано фото: " + n + ".";
});
function load(file) {
  return new Promise((ok, fail) => {
    const img = new Image(), u = URL.createObjectURL(file);
    img.onload = () => { URL.revokeObjectURL(u); ok(img); };
    img.onerror = () => { URL.revokeObjectURL(u); fail(); };
    img.src = u;
  });
}
async function shrink(file) {
  const img = await load(file);
  for (const [side, q] of [[1600, 0.8], [1280, 0.7], [1024, 0.6]]) {
    const k = Math.min(1, side / Math.max(img.naturalWidth, img.naturalHeight));
    const c = document.createElement("canvas");
    c.width = Math.round(img.naturalWidth * k); c.height = Math.round(img.naturalHeight * k);
    c.getContext("2d").drawImage(img, 0, 0, c.width, c.height);
    const b = await new Promise((ok) => c.toBlob(ok, "image/jpeg", q));
    if (b && b.size <= BYTES) return b;
  }
  return null;
}
form.addEventListener("submit", async (e) => {
  e.preventDefault();
  const btn = form.querySelector("button");
  btn.disabled = true; btn.textContent = "Отправляем…";
  const fd = new FormData();
  fd.append("text", form.elements.text.value);
  fd.append("contact", form.elements.contact.value);
  if (input) for (const f of Array.from(input.files).slice(0, MAX)) {
    try { const b = await shrink(f); if (b) fd.append("photo", b, "photo.jpg"); } catch (_) {}
  }
  try {
    const r = await fetch(location.href, { method: "POST", body: fd });
    document.open(); document.write(await r.text()); document.close();
  } catch (_) {
    btn.disabled = false; btn.textContent = "Отправить";
    alert("Не получилось отправить. Проверьте интернет и попробуйте ещё раз.");
  }
});`;

async function describe(id, request, env, url) {
  const issue = await env.REPORTS.get(`r:${id}`);
  if (!issue) return page("Отчёт не найден", "<p>Ссылка устарела: отчёты принимают описание 30 дней.</p>", 404);
  if (Number(request.headers.get("content-length") || 0) > FORM_MAX_BYTES) {
    return page("Слишком большие фото", `<p>Можно до ${PHOTOS_PER_REPORT} фото по ${PHOTO_MAX_BYTES / 1000} КБ. Вернитесь назад и выберите меньше фото.</p>`, 413);
  }
  const form = await request.formData();
  const note = quiet(String(form.get("text") || "").replace(/\r/g, "").trim()).slice(0, 4000);
  const contact = quiet(String(form.get("contact") || "").trim()).slice(0, 200);
  // фото только с телефона: у телевизора камеры нет
  const files = form.get("source") === "tv" ? [] : form.getAll("photo").filter((f) => typeof f === "object" && f && f.size > 0);
  if (!note && !files.length) return page(`Отчёт ${id}`, "<p>Описание пустое. Вернитесь назад и напишите, что случилось.</p>", 400);
  if (!(await countUp(env, `rd:${id}`, NOTES_LIMIT, 30 * DAY))) return page("Спасибо!", "<p>К этому отчёту уже добавлено достаточно описаний.</p>", 429);

  const { links, skipped } = await savePhotos(env, id, files, url.origin);
  const quote = note ? note.split("\n").map((l) => "> " + l).join("\n") : "> (без текста)";
  const pics = links.map((u, i) => `![Фото ${i + 1}](${u})`).join("\n");
  await gh(env, `/issues/${issue}/comments`, "POST", {
    body: `Описание ${form.get("source") === "tv" ? "с телевизора" : "с телефона"}:\n\n${quote}`
      + (pics ? `\n\n${pics}` : "")
      + (skipped ? `\n\n_Не принято фото: ${skipped}._` : "")
      + (contact ? `\n\nКонтакт: ${contact}` : ""),
  });
  const extra = links.length ? ` Фото: ${links.length}.` : "";
  const warn = skipped ? `<p>Не все фото приняты: ${skipped}.</p>` : "";
  return page("Спасибо!", `<p>Описание прикреплено к отчёту ${id}.${extra} Можно закрыть страницу.</p>${warn}`);
}

/** Фото в KV со сроком хранения; ссылки — случайные. skipped — почему что-то не взяли (или ""). */
async function savePhotos(env, id, files, origin) {
  const links = [];
  const why = new Set();
  const day = new Date().toISOString().slice(0, 10);
  for (const f of files) {
    if (f.size > PHOTO_MAX_BYTES) { why.add(`больше ${PHOTO_MAX_BYTES / 1000} КБ`); continue; }
    const bytes = new Uint8Array(await f.arrayBuffer());
    const type = imageType(bytes);
    if (!type) { why.add("не картинка JPEG, PNG или WebP"); continue; }
    if (!(await countUp(env, `rp:${id}`, PHOTOS_PER_REPORT, 30 * DAY))) { why.add(`к отчёту уже ${PHOTOS_PER_REPORT} фото`); continue; }
    if (!(await countUp(env, `pd:${day}`, PHOTOS_DAILY))) { why.add("на сегодня фото достаточно"); continue; }
    const key = randomKey();
    await env.REPORTS.put(`p:${key}`, bytes, { expirationTtl: PHOTO_TTL, metadata: { type, report: id } });
    links.push(`${origin}/p/${key}`);
  }
  return { links, skipped: [...why].join(", ") };
}

async function photo(key, env) {
  if (!PHOTO_KEY_RE.test(key)) return text("Не найдено", 404);
  const { value, metadata } = await env.REPORTS.getWithMetadata(`p:${key}`, "arrayBuffer");
  if (!value || !metadata || !metadata.type) return text("Фото удалено: они хранятся 45 дней", 404);
  return new Response(value, {
    headers: {
      "Content-Type": metadata.type,
      "Cache-Control": "private, max-age=86400",
      "X-Content-Type-Options": "nosniff",
      "Content-Security-Policy": "default-src 'none'",
    },
  });
}

/** Только растровые картинки по первым байтам: SVG и HTML под видом фото не пройдут. */
function imageType(b) {
  if (b.length > 3 && b[0] === 0xff && b[1] === 0xd8 && b[2] === 0xff) return "image/jpeg";
  if (b.length > 8 && b[0] === 0x89 && b[1] === 0x50 && b[2] === 0x4e && b[3] === 0x47) return "image/png";
  if (b.length > 12 && String.fromCharCode(...b.slice(0, 4)) === "RIFF" && String.fromCharCode(...b.slice(8, 12)) === "WEBP") return "image/webp";
  return null;
}

function randomKey() {
  const b = new Uint8Array(16);
  crypto.getRandomValues(b);
  return [...b].map((x) => x.toString(16).padStart(2, "0")).join("");
}

/** Счётчик в KV с истечением; false — предел уже достигнут. */
async function countUp(env, key, limit, ttl = 2 * DAY) {
  const n = Number((await env.REPORTS.get(key)) || 0);
  if (n >= limit) return false;
  await env.REPORTS.put(key, String(n + 1), { expirationTtl: ttl });
  return true;
}

async function gh(env, path, method, body) {
  const r = await fetch(`https://api.github.com/repos/${env.REPO}${path}`, {
    method,
    headers: {
      Authorization: `Bearer ${env.GITHUB_TOKEN}`,
      Accept: "application/vnd.github+json",
      "User-Agent": "aniliberty-tv-reports",
      "Content-Type": "application/json",
    },
    body: JSON.stringify(body),
  });
  if (!r.ok) throw new Error(`GitHub ${method} ${path}: ${r.status}`);
  return r.json();
}

/** Текст из интернета не должен упоминать людей и ссылаться на задачи GitHub. */
function quiet(s) {
  return s.replace(/@/g, "@\u200b").replace(/#(\d)/g, "#\u200b$1");
}

function json(obj, status = 200) {
  return new Response(JSON.stringify(obj), { status, headers: { "Content-Type": "application/json; charset=utf-8" } });
}

function text(s, status) {
  return new Response(s, { status, headers: { "Content-Type": "text/plain; charset=utf-8" } });
}

function page(title, content, status = 200) {
  const html = `<!doctype html><html lang="ru"><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1"><title>${title} · AniLiberty</title>
<style>
  body{margin:0;background:#0e0e0e;color:#f2f2f2;font:16px/1.5 system-ui,sans-serif}
  main{max-width:520px;margin:0 auto;padding:28px 20px}
  h1{font-size:24px;margin:0 0 12px}
  p{color:#b5b5b5}
  label{display:block;margin:18px 0 0;font-weight:600}
  .hint{margin:6px 0 0;font-size:14px}
  .pick{display:block;margin-top:8px;padding:12px;border-radius:10px;border:1px dashed #555;background:#1a1a1a;text-align:center;font-weight:600;cursor:pointer}
  .hide{position:absolute;width:1px;height:1px;opacity:0}
  textarea,input{box-sizing:border-box;width:100%;margin-top:8px;padding:12px;border-radius:10px;border:1px solid #333;background:#1a1a1a;color:#f2f2f2;font:inherit}
  button{margin-top:22px;width:100%;padding:14px;border:0;border-radius:10px;background:#e8343c;color:#fff;font:600 17px system-ui,sans-serif}
</style></head><body><main><h1>${title}</h1>${content}</main></body></html>`;
  return new Response(html, { status, headers: { "Content-Type": "text/html; charset=utf-8" } });
}
