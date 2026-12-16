# AniLiberty для Android TV

Неофициальный клиент [AniLiberty](https://aniliberty.top) для Android TV. Главная цель — **Xiaomi TV Box S (3rd Gen)** с Google TV, но приложение работает и на других Android TV / Google TV (Android 8+). Общая логика вынесена в мультиплатформенный модуль, чтобы позже можно было сделать версии для LG webOS, Samsung Tizen и других смарт-ТВ (`PLAN.md`, §1.6). Данные и видео берутся из открытого API AniLiberty (`https://anilibria.top/api/v1`), оформление повторяет стиль сайта. Интерфейс приложения на русском.

## Что сейчас в репозитории

**Этап 0 (каркас) готов:** приложение запускается на Android TV, берёт данные из API AniLiberty (с автоматическим переходом на зеркало, если сайт недоступен), показывает боковое меню и ряд «Новые эпизоды» с постерами. Работают быстрая прокрутка постеров при удержании кнопки и обновление приложения (автоматически и кнопкой «Проверить сейчас»). Остальные разделы пока заглушки — они появятся на следующих этапах.

| Путь | Что это |
|---|---|
| [`app/`](app) | Приложение для Android TV (Compose for TV, Hilt, Coil, навигация, обновления) |
| [`shared/`](shared) | Общая логика на Kotlin Multiplatform: клиент API, зеркала, модели данных, проверка обновлений, тесты |
| [`.github/workflows/android.yml`](.github/workflows/android.yml) | Автосборка: APK, тесты, lint и скриншоты на каждый push; подписанный релиз кнопкой или по тегу `v*` |
| [`PLAN.md`](PLAN.md) | Полный план: исследование API и сайта, управление пультом, дизайн-система, все экраны, плеер, архитектура, аккаунт и настройки, реклама как в оригинале, чек-лист надёжности, карта API, этапы разработки, дополнительные функции |
| [`design/`](design) | Макеты всех экранов 1920×1080 (PNG) с реальными данными и постерами из API |
| [`design/motion.html`](design/motion.html), [`motion-demo.mp4`](design/motion-demo.mp4) | Живые примеры анимаций и видео с ними |
| [`design/31-resolutions.png`](design/31-resolutions.png) | Как приложение выглядит в 720p, 1080p, 1440p, 4K и на широких экранах |
| [`design/32-text-size.png`](design/32-text-size.png) | Крупный системный текст (130%): что ломается и правила, которые это убирают |
| [`design/29-tv-home.png`](design/29-tv-home.png) | Как наши карточки «Продолжить просмотр» выглядят на главном экране Google TV |
| [`design/33-splash.png`](design/33-splash.png), [`splash.html`](design/splash.html), [`splash-demo.mp4`](design/splash-demo.mp4) | Стартовый экран с анимацией логотипа сайта: раскадровка, живой пример и видео |
| [`design/34-screensaver.png`](design/34-screensaver.png) | Заставка телевизора без спойлеров: три стиля, вид на разных экранах и правила |
| [`design/35`](design/35-settings-storage.png)–[`37`](design/37-settings-storage-low.png) | «Память и кэш»: серии заранее, выбор места под серии, состояние «мало места» |
| [`design/38`](design/38-settings-about.png)–[`41`](design/41-update-permission.png) | Обновление приложения: «О приложении», окно «Доступно обновление», все состояния, разрешение на установку |
| [`design/42`](design/42-home-first.png), [`43`](design/43-home-guest.png) | Первый запуск (вопрос о краях экрана) и главная без входа (прогресс на этом устройстве, подсказка о входе) |
| [`design/index.html`](design/index.html) | Все макеты на одной странице с пояснениями |
| [`design/mockup-source.html`](design/mockup-source.html) | Шаблон, из которого собираются макеты |

## Стек

Kotlin 2.5, Jetpack Compose for TV, Ktor Client + kotlinx.serialization (в модуле `shared` на Kotlin Multiplatform), Coil 3, DataStore, WorkManager, Hilt, Navigation Compose. Дальше добавятся Media3 ExoPlayer (HLS, IMA для рекламы) и Room. minSdk 26 (Android 8), targetSdk 37. applicationId `com.anilibertytv.box` (отладочная сборка — `com.anilibertytv.box.debug`).

## Как собрать

Нужны JDK 21 и Android SDK с платформой `android-37.2`.

```bash
./gradlew :app:assembleDebug        # APK: app/build/outputs/apk/debug/app-debug.apk
./gradlew :shared:jvmTest           # тесты клиента API, зеркал и проверки обновлений
./gradlew :app:testDebugUnitTest    # тесты приложения (обновления, прокрутка)
./gradlew :app:recordRoborazziDebug # скриншоты экранов: app/build/outputs/roborazzi/
./gradlew :app:lintDebug            # проверка lint
```

Проще всего взять готовый APK: вкладка **Actions** на GitHub → последняя сборка → артефакт `aniliberty-debug-apk`.

## Выпуск версии (PLAN §6.9)

Ключ подписи и пароли никогда не попадают в репозиторий. Подписывает GitHub: ключ лежит в секретах репозитория (`KEYSTORE_BASE64` — файл `.jks` в base64, `STORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD`). Локально вместо них можно положить в корень файл `keystore.properties` (`release.store.file`, `release.store.password`, `release.key.alias`, `release.key.password`) — он в `.gitignore`.

**Один раз:** создать ключ (`keytool -genkeypair -v -keystore aniliberty.jks -alias aniliberty -keyalg RSA -keysize 4096 -validity 10000`), сохранить его копию вне репозитория и добавить 4 секрета в GitHub → Settings → Secrets and variables → Actions. Потеряете ключ — установленные копии больше не смогут обновиться.

**Каждая новая версия — из браузера:**
1. GitHub → вкладка **Actions** → слева **Android** → справа **Run workflow**.
2. **Версия** — например `0.2.0` (больше предыдущей). Тестовая версия — с дефисом: `0.3.0-beta`, её видит только канал «Тестовые».
3. **Что нового** — пункты на русском через `;`, например: `Пропуск опенинга одной кнопкой; Исправлено зависание`.
4. Зелёная кнопка **Run workflow**. Через 10–15 минут на странице **Releases** появятся `AniLiberty-0.2.0.apk` и `version.json`.

Установленные копии находят новую версию сами (при запуске и раз в 12 часов) или кнопкой «Проверить сейчас». Альтернатива кнопке — аннотированный тег: `git tag -a v0.2.0 -m "…"` и `git push origin v0.2.0`.

- Первый раз релизный APK ставят вручную (через Downloader или флешку), дальше обновления приходят сами.
- Отладочную сборку релизом обновить нельзя: у неё другая подпись.

## Как поставить на Xiaomi TV Box S

**Релиз (рекомендуется):** на приставке установить из Google Play приложение **Downloader**, открыть в нём `github.com/Vitalii-Kravchenko/AniLiberty-Tv/releases/latest`, скачать `AniLiberty-X.Y.Z.apk`, разрешить Downloader установку приложений и нажать «Установить».

**Отладочная сборка через компьютер:**
1. На приставке: «Настройки → Система → Об устройстве» → 7 раз нажать «Сборка ОС Android TV», чтобы включить режим разработчика.
2. «Настройки → Система → Для разработчиков» → включить «Отладка по USB» (и «Отладка по сети», если есть). IP приставки — в «Настройки → Сеть и Интернет».
3. С компьютера в той же сети: `adb connect <IP-приставки>:5555`, затем `adb install -r app-debug.apk`. На экране ТВ подтвердить подключение.
4. Значок AniLiberty появится в списке приложений Google TV.

Без компьютера: залить APK на Google Диск, открыть его на приставке через файловый менеджер (например, File Commander) и разрешить установку из этого источника.

## Этапы

0. Каркас ✅ → 1. Просмотр без аккаунта → 1b. Реклама как в оригинале → 2. Каталог, поиск, расписание → 3. Аккаунт → 4. Настройки аккаунта → 5. Настройки приложения → 6. Полировка → 7. Релиз APK. Подробно — `PLAN.md`, §10.

---

Проект не связан с командой AniLiberty. Все права на контент, названия и логотипы принадлежат их владельцам.
