# AniLiberty для Android TV

Неофіційний клієнт [AniLiberty](https://aniliberty.top) для Android TV. Головна ціль — **Xiaomi TV Box S (3rd Gen)** з Google TV, але застосунок працює й на інших Android TV / Google TV (Android 8+). Спільна логіка винесена в мультиплатформний модуль, щоб пізніше можна було зробити версії для LG webOS, Samsung Tizen та інших смарт-ТВ (`PLAN.md`, §1.6). Дані й відео беруться з відкритого API AniLiberty (`https://anilibria.top/api/v1`), оформлення повторює стиль сайту. Інтерфейс додатка російською.

## Що зараз у репозиторії

**Етап 0 (каркас) готовий:** застосунок запускається на Android TV, бере дані з API AniLiberty (з автоматичним переходом на дзеркало, якщо сайт недоступний), показує бокове меню й ряд «Новые эпизоды» з постерами. Інші розділи поки що заглушки — вони з'являться на наступних етапах.

| Шлях | Що це |
|---|---|
| [`app/`](app) | Застосунок для Android TV (Compose for TV, Hilt, Coil, навігація) |
| [`shared/`](shared) | Спільна логіка на Kotlin Multiplatform: клієнт API, дзеркала, моделі даних, тести |
| [`.github/workflows/android.yml`](.github/workflows/android.yml) | Автозбірка: APK, тести, lint і скриншоти на кожен push; підписаний реліз на тег `v*` |
| [`PLAN.md`](PLAN.md) | Повний план: дослідження API й сайту, керування пультом, дизайн-система, усі екрани, плеєр, архітектура, акаунт і налаштування, реклама як в оригіналі, чекліст надійності, карта API, етапи розробки, додаткові функції |
| [`design/`](design) | Макети всіх екранів 1920×1080 (PNG) з реальними даними й постерами з API |
| [`design/motion.html`](design/motion.html), [`motion-demo.mp4`](design/motion-demo.mp4) | Живі приклади анімацій і відео з ними |
| [`design/31-resolutions.png`](design/31-resolutions.png) | Як застосунок виглядає в 720p, 1080p, 1440p, 4K і на широких екранах |
| [`design/32-text-size.png`](design/32-text-size.png) | Великий системний текст (130%): що ламається і правила, які це прибирають |
| [`design/29-tv-home.png`](design/29-tv-home.png) | Як наші картки «Продолжить просмотр» виглядають на головному екрані Google TV |
| [`design/33-splash.png`](design/33-splash.png), [`splash.html`](design/splash.html), [`splash-demo.mp4`](design/splash-demo.mp4) | Стартовий екран з анімацією логотипа сайту: розкадровка, живий приклад і відео |
| [`design/34-screensaver.png`](design/34-screensaver.png) | Заставка телевізора без спойлерів: три стилі, вигляд на різних екранах і правила |
| [`design/35`](design/35-settings-storage.png)–[`37`](design/37-settings-storage-low.png) | «Память и кэш»: серії заздалегідь, вибір місця під серії, стан «мало місця» |
| [`design/38`](design/38-settings-about.png)–[`41`](design/41-update-permission.png) | Оновлення застосунку: «О приложении», вікно «Доступно обновление», усі стани, дозвіл на встановлення |
| [`design/42`](design/42-home-first.png), [`43`](design/43-home-guest.png) | Перший запуск (питання про краї екрана) і головна без входу (прогрес на цьому пристрої, підказка про вхід) |
| [`design/index.html`](design/index.html) | Усі макети на одній сторінці з поясненнями |
| [`design/mockup-source.html`](design/mockup-source.html) | Шаблон, з якого збираються макети |

## Стек

Kotlin 2.5, Jetpack Compose for TV, Ktor Client + kotlinx.serialization (у модулі `shared` на Kotlin Multiplatform), Coil 3, DataStore, Hilt, Navigation Compose. Далі додадуться Media3 ExoPlayer (HLS, IMA для реклами), Room і WorkManager. minSdk 26 (Android 8), targetSdk 37. applicationId `com.anilibertytv.box`.

## Як зібрати

Потрібні JDK 21 і Android SDK з платформою `android-37.2`.

```bash
./gradlew :app:assembleDebug        # APK: app/build/outputs/apk/debug/app-debug.apk
./gradlew :shared:jvmTest           # тести клієнта API і дзеркал
./gradlew :app:recordRoborazziDebug # скриншоти екранів: app/build/outputs/roborazzi/
./gradlew :app:lintDebug            # перевірка lint
```

Найпростіше взяти готовий APK: вкладка **Actions** на GitHub → остання збірка → артефакт `aniliberty-debug-apk`.

**Підписаний реліз.** Ключ і паролі ніколи не потрапляють у репозиторій. Локально — файл `keystore.properties` у корені (`release.store.file`, `release.store.password`, `release.key.alias`, `release.key.password`). У GitHub — секрети `KEYSTORE_BASE64` (вміст `.jks` у base64), `STORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD`; після цього тег `v0.1.0` сам збирає реліз.

**Перший реліз і оновлення (PLAN §6.9).**
1. Один раз створити ключ (зберігати поза репозиторієм; втратиш ключ — оновити встановлені копії вже не вийде):
   `keytool -genkeypair -v -keystore aniliberty.jks -alias aniliberty -keyalg RSA -keysize 4096 -validity 10000`
2. У GitHub → Settings → Secrets and variables → Actions додати 4 секрети: `KEYSTORE_BASE64` (`base64 -w0 aniliberty.jks`), `STORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD`.
3. Випустити версію анотованим тегом; текст тегу (російською, по рядку на пункт) стане списком «Что нового»:
   `git tag -a v0.2.0 -m "Пропуск опенинга одной кнопкой" && git push origin v0.2.0`
4. CI збере `AniLiberty-0.2.0.apk` і `version.json` та викладе їх у GitHub Release. Встановлені копії знайдуть оновлення самі (при запуску й раз на 12 год) або кнопкою «Проверить сейчас».
- Тег із дефісом (`v0.3.0-beta`) — тестовий реліз, його бачить лише канал «Тестовые».
- Перший раз релізний APK ставлять вручну (через «Downloader» чи флешку); debug-збірку релізом оновити не можна.

## Як поставити на Xiaomi TV Box S

1. На приставці: «Настройки → Система → Об устройстве» → 7 разів натиснути «Сборка ОС Android TV», щоб увімкнути режим розробника.
2. «Настройки → Система → Для разработчиков» → увімкнути «Отладка по USB» (і «Отладка по сети», якщо є). IP приставки — у «Настройки → Сеть и Интернет».
3. З комп'ютера в тій самій мережі: `adb connect <IP-приставки>:5555`, потім `adb install -r app-debug.apk`. На екрані ТВ підтвердити підключення.
4. Іконка AniLiberty з'явиться в списку застосунків Google TV.

Без комп'ютера: залити APK на Google Диск, відкрити його на приставці через файловий менеджер (наприклад, File Commander) і дозволити встановлення з цього джерела.

## Етапи

0. Каркас ✅ → 1. Перегляд без акаунта → 1b. Реклама як в оригіналі → 2. Каталог, пошук, розклад → 3. Акаунт → 4. Налаштування акаунта → 5. Налаштування додатка → 6. Полірування → 7. Реліз APK. Детально — `PLAN.md`, §10.

---

Проєкт не пов'язаний з командою AniLiberty. Усі права на контент, назви й логотипи належать їхнім власникам.
