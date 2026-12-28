# Для разработки и выпуска

Внутренняя памятка: сборка, устройство репозитория, выпуск версий. На главной странице репозитория
(README) — только то, что нужно зрителю.

Рядом: [профиль запуска, замеры и проверка перед релизом](benchmark.md) ·
[чек-лист на приставке](device-checklist.md) · [черновик заметок к 1.0](release-1.0.md) ·
[план](../PLAN.md). Отчёты о проблемах принимает [`tools/reports-worker`](../tools/reports-worker).

**Стек:** Kotlin 2.5, Jetpack Compose for TV, Media3 ExoPlayer (HLS), Hilt, Navigation Compose, Coil 3, Room, DataStore, WorkManager. Общая логика — модуль `shared` на Kotlin Multiplatform (Ktor + kotlinx.serialization): клиент API с автоматическим переходом на зеркала, модели, обновления, собственный VAST-движок рекламы (порт модуля сайта). Это задел под версии для LG webOS, Samsung Tizen и других смарт-ТВ. minSdk 26, targetSdk 37.

```bash
./gradlew :app:assembleDebug          # APK: app/build/outputs/apk/debug/app-debug.apk
./gradlew :shared:jvmTest             # тесты API, зеркал, рекламы, обновлений
./gradlew :app:testDebugUnitTest      # тесты приложения (Robolectric)
./gradlew :app:recordRoborazziDebug   # скриншоты экранов: app/build/outputs/roborazzi/
./gradlew :app:lintDebug
```

Нужны JDK 21 и Android SDK с платформой `android-37.2`. Готовый отладочный APK — в артефакте `aniliberty-debug-apk` последней сборки во вкладке **Actions**.

## Структура репозитория

| Путь | Что это |
|---|---|
| [`app/`](../app) | Приложение для Android TV |
| [`shared/`](../shared) | Общая логика на Kotlin Multiplatform: API, зеркала, модели, обновления, реклама |
| [`baselineprofile/`](../baselineprofile) | Профиль запуска и замеры скорости (Macrobenchmark) — [`docs/benchmark.md`](benchmark.md) |
| [`tools/reports-worker/`](../tools/reports-worker) | Сервер отчётов о проблемах (Cloudflare Worker) |
| [`PLAN.md`](../PLAN.md) | Полный план: API, управление пультом, дизайн-система, экраны, плеер, архитектура, аккаунт, реклама, чек-лист надёжности, этапы |
| [`design/`](../design) | Макеты всех экранов 1920×1080, анимации ([`motion.html`](../design/motion.html)), заставка ([`splash.html`](../design/splash.html)), разрешения и крупный текст; всё на одной странице — [`design/index.html`](../design/index.html) |
| [`.github/workflows/`](../.github/workflows) | Сборка и релиз (`android.yml`), профиль запуска, проверка перед релизом на пяти эмуляторах, скриншоты для README |

## Выпуск версии

Ключ подписи и пароли никогда не попадают в репозиторий: подписывает GitHub, ключ — в секретах репозитория (`KEYSTORE_BASE64`, `STORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD`). Локально вместо них — файл `keystore.properties` в корне (он в `.gitignore`).

1. Для стабильной версии сначала **Actions** → **Проверка перед релизом** → **Run workflow**: без неё на этом же коммите выпуск остановится. Потом **Actions** → **Android** → **Run workflow**.
2. **Версия** — например `0.8.0`; тестовая — `0.8.0-beta`, следующая — `0.8.0-beta2`; её видит только канал «Тестовые» (номера — [`PLAN.md`](../PLAN.md), §6.9).
3. **Что нового** — пункты на русском через `;`.
4. Для стабильной версии — строка в разделе «Что нового» в [`README.md`](../README.md): номер, дата, 2–4 пункта простыми словами из раздела версии в `PLAN.md`; старшая из видимых уходит в свёрнутый список.
5. Через 10–15 минут в **Releases** появятся `AniLiberty-0.8.0.apk` и `version.json`, приставки найдут обновление сами.

Пока выпуск собирается, не пушить изменения в `.github/workflows`: GitHub не даёт автоматике создать релиз на коммите, где эти файлы не такие, как в верхушке `main`, и последний шаг падает с `403 Resource not accessible by integration` (так было с 0.8.18). Уже случилось — запустить выпуск ещё раз.

Скриншоты для README снимает workflow **«Скриншоты для README»** (`ReadmeShots` из `baselineprofile`, проход пультом на эмуляторе с придуманным аккаунтом) в ветку `media`. Картинки и анимации из них собирает `.github/scripts/readme_media.py`, кадры заставки — `SplashMediaTest` (`ANILIBERTY_MEDIA=1 ./gradlew :app:recordRoborazziDebug --tests '*SplashMediaTest'`).

## Этапы

0 Каркас ✅ → 1 Просмотр без аккаунта ✅ → 1b Реклама как на сайте ✅ → 2 Каталог, поиск, расписание ✅ → 3 Аккаунт ✅ → 4 Настройки аккаунта ✅ → 5 Настройки приложения ✅ → 6 Полировка ✅ → 7 Проверка и версия 1.0 (идёт). Подробно — [`PLAN.md`](../PLAN.md), §10.
