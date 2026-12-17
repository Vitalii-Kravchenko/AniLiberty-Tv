<p align="center">
  <img src="docs/media/splash.webp" width="100%" alt="Заставка AniLiberty и главная">
</p>

<h1 align="center">AniLiberty для Android TV</h1>

<p align="center">
  Неофициальный клиент <a href="https://aniliberty.top">AniLiberty</a> для телевизоров и приставок:<br>
  аниме в озвучке AniLiberty на большом экране, всё — одним пультом.
</p>

<p align="center">
  <a href="https://github.com/Vitalii-Kravchenko/AniLiberty-Tv/releases/latest"><img src="https://img.shields.io/github/v/release/Vitalii-Kravchenko/AniLiberty-Tv?label=%D0%B2%D0%B5%D1%80%D1%81%D0%B8%D1%8F&color=e5383b&style=flat-square" alt="Версия"></a>
  <a href="https://github.com/Vitalii-Kravchenko/AniLiberty-Tv/actions/workflows/android.yml"><img src="https://img.shields.io/github/actions/workflow/status/Vitalii-Kravchenko/AniLiberty-Tv/android.yml?branch=main&label=%D1%81%D0%B1%D0%BE%D1%80%D0%BA%D0%B0&style=flat-square" alt="Сборка"></a>
  <img src="https://img.shields.io/badge/Android%20TV-8%2B-3ddc84?style=flat-square&logo=androidtv&logoColor=white" alt="Android TV 8+">
  <img src="https://img.shields.io/badge/Kotlin-Compose%20for%20TV-7f52ff?style=flat-square&logo=kotlin&logoColor=white" alt="Kotlin, Compose for TV">
</p>

<p align="center">
  <a href="https://github.com/Vitalii-Kravchenko/AniLiberty-Tv/releases/latest"><b>⬇ Скачать APK</b></a> ·
  <a href="#установка-за-две-минуты">Установка</a> ·
  <a href="#что-умеет">Возможности</a> ·
  <a href="PLAN.md">План</a>
</p>

---

<p align="center">
  <img src="docs/media/tour.webp" width="100%" alt="Главная, релиз, плеер, каталог, поиск и настройки">
</p>
<p align="center"><sub>Настоящее приложение на эмуляторе Android TV, данные — живые из API AniLiberty</sub></p>

## Что умеет

<table>
  <tr>
    <td width="50%"><img src="docs/media/home.jpg" alt="Главная"></td>
    <td width="50%"><img src="docs/media/release.jpg" alt="Страница релиза"></td>
  </tr>
  <tr>
    <td><b>Главная.</b> Большой баннер, «Продолжить просмотр», новые эпизоды, расписание на сегодня, онгоинги сезона, видео AniLiberty, жанры и франшизы. Ряды и их порядок настраиваются.</td>
    <td><b>Релиз.</b> Оценки зрителей, Шикимори и MAL, эпизоды с превью и прогрессом, команда озвучки, ♥, коллекции и своя оценка.</td>
  </tr>
  <tr>
    <td><img src="docs/media/player.jpg" alt="Плеер"></td>
    <td><img src="docs/media/search.jpg" alt="Поиск"></td>
  </tr>
  <tr>
    <td><b>Плеер</b> <sub>(макет)</sub><b>.</b> Пропуск опенинга и эндинга одной кнопкой, следующий эпизод с отсчётом, «Продолжить с 12:31?», качество по сети, скорость, серии заранее — следующая начинается сразу.</td>
    <td><b>Поиск.</b> Своя клавиатура (русская и латинская), голосовой ввод и поиск из Google Assistant.</td>
  </tr>
  <tr>
    <td><img src="docs/media/catalog.jpg" alt="Каталог"></td>
    <td><img src="docs/media/genres.jpg" alt="Жанры"></td>
  </tr>
  <tr>
    <td><b>Каталог.</b> Все фильтры сайта: жанры, тип, сезон, год, возраст, статус, сортировка — и «Мне повезёт».</td>
    <td><b>Жанры и франшизы.</b> Все части франшизы по порядку, расписание на неделю, «Моё»: избранное, пять коллекций и история.</td>
  </tr>
  <tr>
    <td><img src="docs/media/settings.jpg" alt="Настройки"></td>
    <td><img src="docs/media/first-run.jpg" alt="Первый запуск"></td>
  </tr>
  <tr>
    <td><b>Настройки.</b> Плеер, опенинги, автовоспроизведение, главная, анимации, размер текста, зеркала, память и кэш, заставка телевизора.</td>
    <td><b>Любой телевизор.</b> 720p, 1080p, 2K, 4K и широкие экраны 21:9; калибровка краёв экрана при первом запуске; крупный системный текст.</td>
  </tr>
</table>

**Аккаунт AniLiberty** — вход по QR-коду с телефона или по паролю. Прогресс, избранное и коллекции общие с сайтом; недосмотренные серии — в ряду «Продолжить просмотр» на главном экране Google TV. Без входа всё тоже работает: прогресс хранится на приставке.

**Реклама — как на сайте:** те же правила, маркировка и кнопка «Продолжить без рекламы». От показов зависит поддержка проекта; в аккаунте её можно настроить так же, как на сайте.

## Плавно даже на слабой приставке

- **Заставка ~3 секунды**, как у YouTube, по своим часам: подтормаживание приставки при запуске её не дёргает.
- **Профиль запуска** (Baseline Profile): главная, релиз, каталог и расписание скомпилированы заранее — без подёргиваний в первые минуты после установки.
- **Анимации «Авто»:** приложение само замечает, если приставка не успевает, и упрощает анимации. Режим «Полные / Упрощённые / Выключены» — в настройках.
- **Работа без сети:** главная, релизы и расписание открываются из сохранённого сразу, свежее подгружается тихо.
- **Серии заранее:** текущая серия докачивается, следующая загружается, пока смотрите; старое удаляется само.
- **Проверка перед каждым релизом** на четырёх эмуляторах: 720p, 1080p, 4K и Android TV 9 с 1 ГБ памяти.

## Установка за две минуты

1. На приставке установите из Google Play приложение **Downloader**.
2. Откройте в нём адрес `github.com/Vitalii-Kravchenko/AniLiberty-Tv/releases/latest` и скачайте `AniLiberty-X.Y.Z.apk`.
3. Разрешите Downloader установку приложений и нажмите «Установить». Значок появится среди приложений Google TV.

Дальше обновления приходят сами: приложение проверяет новую версию при запуске и раз в 12 часов («Настройки → О приложении → Проверить сейчас»). Главная цель — **Xiaomi TV Box S (3rd Gen)**, но подходит любой Android TV / Google TV с Android 8 и новее.

<details>
<summary><b>Установка через компьютер (adb)</b></summary>

1. На приставке: «Настройки → Система → Об устройстве» → 7 раз нажать «Сборка ОС Android TV», чтобы включить режим разработчика.
2. «Настройки → Система → Для разработчиков» → включить «Отладка по USB» (и «Отладка по сети», если есть). IP приставки — в «Настройки → Сеть и Интернет».
3. С компьютера в той же сети: `adb connect <IP-приставки>:5555`, затем `adb install -r AniLiberty-X.Y.Z.apk`. На экране ТВ подтвердить подключение.

Без компьютера: залить APK на Google Диск, открыть его на приставке через файловый менеджер (например, File Commander) и разрешить установку из этого источника. Отладочную сборку релизом обновить нельзя: у неё другая подпись.
</details>

<details>
<summary><b>Нашли ошибку?</b></summary>

«Настройки → О приложении → Сообщить о проблеме» (или кнопка на экране ошибки): приставка покажет QR-код, описание можно дописать с телефона. Журнал ошибок прикладывается сам. Сервер отчётов — [`tools/reports-worker`](tools/reports-worker). Что проверить на приставке перед релизом — [`docs/device-checklist.md`](docs/device-checklist.md).
</details>

## Для разработчиков

**Стек:** Kotlin 2.5, Jetpack Compose for TV, Media3 ExoPlayer (HLS), Hilt, Navigation Compose, Coil 3, Room, DataStore, WorkManager. Общая логика — модуль `shared` на Kotlin Multiplatform (Ktor + kotlinx.serialization): клиент API с автоматическим переходом на зеркала, модели, обновления, собственный VAST-движок рекламы (порт модуля сайта). Это задел под версии для LG webOS, Samsung Tizen и других смарт-ТВ. minSdk 26, targetSdk 37.

```bash
./gradlew :app:assembleDebug          # APK: app/build/outputs/apk/debug/app-debug.apk
./gradlew :shared:jvmTest             # тесты API, зеркал, рекламы, обновлений
./gradlew :app:testDebugUnitTest      # тесты приложения (Robolectric)
./gradlew :app:recordRoborazziDebug   # скриншоты экранов: app/build/outputs/roborazzi/
./gradlew :app:lintDebug
```

Нужны JDK 21 и Android SDK с платформой `android-37.2`. Готовый отладочный APK — в артефакте `aniliberty-debug-apk` последней сборки во вкладке **Actions**.

<details>
<summary><b>Структура репозитория</b></summary>

| Путь | Что это |
|---|---|
| [`app/`](app) | Приложение для Android TV |
| [`shared/`](shared) | Общая логика на Kotlin Multiplatform: API, зеркала, модели, обновления, реклама |
| [`baselineprofile/`](baselineprofile) | Профиль запуска и замеры скорости (Macrobenchmark) — [`docs/benchmark.md`](docs/benchmark.md) |
| [`tools/reports-worker/`](tools/reports-worker) | Сервер отчётов о проблемах (Cloudflare Worker) |
| [`PLAN.md`](PLAN.md) | Полный план: API, управление пультом, дизайн-система, экраны, плеер, архитектура, аккаунт, реклама, чек-лист надёжности, этапы |
| [`design/`](design) | Макеты всех экранов 1920×1080, анимации ([`motion.html`](design/motion.html)), заставка ([`splash.html`](design/splash.html)), разрешения и крупный текст; всё на одной странице — [`design/index.html`](design/index.html) |
| [`.github/workflows/`](.github/workflows) | Сборка и релиз (`android.yml`), профиль запуска, проверка перед релизом на четырёх эмуляторах, скриншоты для этой страницы |
</details>

<details>
<summary><b>Выпуск версии</b></summary>

Ключ подписи и пароли никогда не попадают в репозиторий: подписывает GitHub, ключ — в секретах репозитория (`KEYSTORE_BASE64`, `STORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD`). Локально вместо них — файл `keystore.properties` в корне (он в `.gitignore`).

1. **Actions** → **Android** → **Run workflow**.
2. **Версия** — например `0.8.0`; тестовая — с дефисом (`0.8.0-beta`), её видит только канал «Тестовые».
3. **Что нового** — пункты на русском через `;`.
4. Через 10–15 минут в **Releases** появятся `AniLiberty-0.8.0.apk` и `version.json`, приставки найдут обновление сами.

Скриншоты для этой страницы снимает workflow **«Скриншоты для README»** (`.github/scripts/tour.sh`, проход пультом на эмуляторе), анимацию заставки — `SplashMediaTest` (`ANILIBERTY_MEDIA=1 ./gradlew :app:recordRoborazziDebug --tests '*SplashMediaTest'`).
</details>

<details>
<summary><b>Этапы</b></summary>

0 Каркас ✅ → 1 Просмотр без аккаунта ✅ → 1b Реклама как на сайте ✅ → 2 Каталог, поиск, расписание ✅ → 3 Аккаунт ✅ → 4 Настройки аккаунта ✅ → 5 Настройки приложения ✅ → 6 Полировка ✅ → 7 Проверка и версия 1.0 (идёт). Подробно — [`PLAN.md`](PLAN.md), §10.
</details>

---

<sub>Проект не связан с командой AniLiberty. Видео, описания, постеры, названия и логотип принадлежат AniLiberty и правообладателям; приложение только показывает то, что отдаёт открытый API сайта.</sub>
