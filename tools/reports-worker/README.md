# Сервер отчётов о проблемах

Маленький Cloudflare Worker для §6.8 PLAN.md. Приставка отправляет сюда отчёт («Сообщить о проблеме» или
падение), а Worker создаёт задачу в **приватном** репозитории `AniLiberty-Tv-Reports`. На телевизоре
появляется QR-код со страницей «Опишите, что случилось»: описание с телефона добавляется комментарием к
той же задаче. Аккаунт для этого не нужен.

Ключ GitHub хранится только в секретах Cloudflare. В приложении, в репозитории и в чате его нет.

## Что делает

| Запрос | Что происходит |
|---|---|
| `POST /report` | Проверка: размер до 200 КБ, номер `R-XXXX`, не больше 5 отчётов в сутки с устройства (и 30 с адреса). Падение с той же подписью стека не создаёт новую задачу: в старую добавляется комментарий, в заголовке растёт счётчик `[×N]`. Ответ: `{ id, url }`. |
| `GET /r/R-XXXX` | Страница для телефона: поле «Что случилось» и необязательный контакт. Живёт 30 дней. |
| `POST /r/R-XXXX` | Описание уходит комментарием к задаче (до 5 описаний на отчёт). Его шлёт страница для телефона или само приложение — кнопка «Написать здесь» (поле `source=tv`, комментарий «Описание с телевизора»). Старая версия Worker тоже принимает такое описание, только подпишет его «с телефона». |

Упоминания `@имя` и ссылки `#123` в тексте из интернета обезвреживаются, чтобы никого не тегать.

## Как развернуть (один раз)

1. **Репозиторий.** На GitHub создайте приватный репозиторий `AniLiberty-Tv-Reports`. Метки
   `падение` и `проблема` создадутся сами при первом отчёте.
2. **Токен GitHub.** Settings → Developer settings → Fine-grained tokens → Generate new token:
   - Repository access: **Only select repositories** → `AniLiberty-Tv-Reports`;
   - Permissions → Repository → **Issues: Read and write** (больше ничего).
3. **Cloudflare.** Зарегистрируйтесь на cloudflare.com (бесплатный план). Дальше один из двух способов —
   результат одинаковый.

   **Способ А: только сайт Cloudflare, компьютер с Node.js не нужен.**
   1. Workers & Pages → Create → Worker → шаблон «Hello World» → имя `aniliberty-tv-reports` → Deploy.
   2. Edit code: удалите шаблонный код, вставьте целиком [`worker.js`](worker.js) из этой папки → Deploy.
   3. Storage & Databases → Workers KV → Create namespace, имя `REPORTS`.
   4. Откройте Worker → Settings → Bindings → Add → KV namespace: Variable name `REPORTS`,
      namespace `REPORTS` → Save.
   5. Settings → Variables and Secrets → Add:
      - тип **Text**, имя `REPO`, значение `Vitalii-Kravchenko/AniLiberty-Tv-Reports`;
      - тип **Secret**, имя `GITHUB_TOKEN`, значение — токен из шага 2 (вводится только здесь) → Deploy.
   6. Адрес Worker виден вверху страницы: `https://aniliberty-tv-reports.<имя>.workers.dev`.

   **Способ Б: командная строка** на своём компьютере (нужен Node.js 20+). Склонируйте репозиторий
   `AniLiberty-Tv`, перейдите в папку `tools/reports-worker` и выполните:
   ```sh
   npx wrangler login                           # откроется браузер, войдите в Cloudflare
   npx wrangler kv namespace create REPORTS     # id из ответа вставьте в wrangler.toml
   npx wrangler secret put GITHUB_TOKEN         # вставьте токен из шага 2, когда спросит
   npx wrangler deploy
   ```
   В конце wrangler покажет адрес, например `https://aniliberty-tv-reports.<имя>.workers.dev`.
   Изменённый `wrangler.toml` с id хранилища коммитить не обязательно.
4. **Сборка приложения.** В репозитории `AniLiberty-Tv`: Settings → Secrets and variables → Actions →
   вкладка **Variables** → New repository variable `REPORTS_URL` = адрес из шага 3 (без `/` в конце). Это не секрет:
   адрес всё равно виден в приложении. Следующий релиз будет отправлять отчёты на сервер.

Пока `REPORTS_URL` не задан, приложение показывает QR-код на готовую задачу GitHub в публичном
репозитории (нужен вход в GitHub). Этого хватает для тестирования.

## Проверка

```sh
curl -s -X POST "$URL/report" -H 'Content-Type: application/json' \
  -d '{"id":"R-TEST","kind":"manual","device_id":"0000test","title":"[R-TEST] Проверка","body":"Проверка сервера"}'
```
В ответе будет `{"id":"R-TEST","url":".../r/R-TEST"}`, а в `AniLiberty-Tv-Reports` появится задача.
