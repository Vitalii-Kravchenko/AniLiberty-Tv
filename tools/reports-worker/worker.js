// Сервер отчётов AniLiberty для Android TV (§6.8 PLAN.md): Cloudflare Worker, бесплатный план.
// Принимает отчёты с приставок и создаёт задачи в приватном репозитории GitHub.
// Ключ GitHub хранится только здесь, в секретах Cloudflare (GITHUB_TOKEN), — не в приложении.
//
//   POST /report   — отчёт с приставки (JSON), ответ { id, url }
//   GET  /r/:id    — страница «Опишите, что случилось» для телефона (по QR-коду)
//   POST /r/:id    — описание с телефона (или с клавиатуры телевизора, source=tv) комментарием к той же задаче

const MAX_BYTES = 200_000;   // размер отчёта, как в приложении (Reports.MAX_BYTES)
const DAILY_LIMIT = 5;       // отчётов в сутки с одного устройства
const IP_DAILY_LIMIT = 30;   // и с одного адреса — от перебора случайных device_id
const NOTES_LIMIT = 5;       // описаний к одному отчёту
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
      if (m && request.method === "POST") return await describe(m[1], request, env);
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
  return page(`Отчёт ${id}`, `
    <p>Отчёт с технической информацией уже у разработчика. Опишите, что случилось, — описание прикрепится к нему.</p>
    <form method="post">
      <label>Что случилось<textarea name="text" required maxlength="4000" rows="7" placeholder="Например: при переходе к следующей серии плеер показывает чёрный экран"></textarea></label>
      <label>Контакт для ответа (необязательно)<input name="contact" maxlength="200" placeholder="Telegram или email"></label>
      <button>Отправить</button>
    </form>`);
}

async function describe(id, request, env) {
  const issue = await env.REPORTS.get(`r:${id}`);
  if (!issue) return page("Отчёт не найден", "<p>Ссылка устарела: отчёты принимают описание 30 дней.</p>", 404);
  if (!(await countUp(env, `rd:${id}`, NOTES_LIMIT, 30 * DAY))) return page("Спасибо!", "<p>К этому отчёту уже добавлено достаточно описаний.</p>", 429);
  const form = await request.formData();
  const note = quiet(String(form.get("text") || "").replace(/\r/g, "").trim()).slice(0, 4000);
  const contact = quiet(String(form.get("contact") || "").trim()).slice(0, 200);
  if (!note) return page(`Отчёт ${id}`, "<p>Описание пустое. Вернитесь назад и напишите, что случилось.</p>", 400);
  const quote = note.split("\n").map((l) => "> " + l).join("\n");
  await gh(env, `/issues/${issue}/comments`, "POST", {
    body: `Описание ${form.get("source") === "tv" ? "с телевизора" : "с телефона"}:\n\n${quote}` + (contact ? `\n\nКонтакт: ${contact}` : ""),
  });
  return page("Спасибо!", `<p>Описание прикреплено к отчёту ${id}. Можно закрыть страницу.</p>`);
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
  textarea,input{box-sizing:border-box;width:100%;margin-top:8px;padding:12px;border-radius:10px;border:1px solid #333;background:#1a1a1a;color:#f2f2f2;font:inherit}
  button{margin-top:22px;width:100%;padding:14px;border:0;border-radius:10px;background:#e8343c;color:#fff;font:600 17px system-ui,sans-serif}
</style></head><body><main><h1>${title}</h1>${content}</main></body></html>`;
  return new Response(html, { status, headers: { "Content-Type": "text/html; charset=utf-8" } });
}
