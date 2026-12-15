# AniLiberty для Android TV

Неофіційний клієнт [AniLiberty](https://aniliberty.top) для Android TV. Головна ціль — **Xiaomi TV Box S (3rd Gen)** з Google TV, але застосунок працює й на інших Android TV / Google TV (Android 8+). Спільна логіка винесена в мультиплатформний модуль, щоб пізніше можна було зробити версії для LG webOS, Samsung Tizen та інших смарт-ТВ (`PLAN.md`, §1.6). Дані й відео беруться з відкритого API AniLiberty (`https://anilibria.top/api/v1`), оформлення повторює стиль сайту. Інтерфейс додатка російською.

## Що зараз у репозиторії

Етап планування, коду ще немає.

| Шлях | Що це |
|---|---|
| [`PLAN.md`](PLAN.md) | Повний план: дослідження API й сайту, керування пультом, дизайн-система, усі екрани, плеєр, архітектура, акаунт і налаштування, реклама як в оригіналі, чекліст надійності, карта API, етапи розробки, додаткові функції |
| [`design/`](design) | Макети всіх екранів 1920×1080 (PNG) з реальними даними й постерами з API |
| [`design/motion.html`](design/motion.html), [`motion-demo.mp4`](design/motion-demo.mp4) | Живі приклади анімацій і відео з ними |
| [`design/31-resolutions.png`](design/31-resolutions.png) | Як застосунок виглядає в 720p, 1080p, 1440p, 4K і на широких екранах |
| [`design/32-text-size.png`](design/32-text-size.png) | Великий системний текст (130%): що ламається і правила, які це прибирають |
| [`design/29-tv-home.png`](design/29-tv-home.png) | Як наші картки «Продолжить просмотр» виглядають на головному екрані Google TV |
| [`design/33-splash.png`](design/33-splash.png), [`splash.html`](design/splash.html), [`splash-demo.mp4`](design/splash-demo.mp4) | Стартовий екран з анімацією логотипа сайту: розкадровка, живий приклад і відео |
| [`design/34-screensaver.png`](design/34-screensaver.png) | Заставка телевізора без спойлерів: три стилі, вигляд на різних екранах і правила |
| [`design/35`](design/35-settings-storage.png)–[`37`](design/37-settings-storage-low.png) | «Память и кэш»: серії заздалегідь, вибір місця під серії, стан «мало місця» |
| [`design/index.html`](design/index.html) | Усі макети на одній сторінці з поясненнями |
| [`design/mockup-source.html`](design/mockup-source.html) | Шаблон, з якого збираються макети |

## Стек (план)

Kotlin, Jetpack Compose for TV, Media3 ExoPlayer (HLS, IMA для реклами), Ktor Client + kotlinx.serialization (у модулі `shared` на Kotlin Multiplatform), Coil 3, Room, DataStore, WorkManager, Hilt. minSdk 26, targetSdk 35. applicationId `com.anilibertytv.box`.

## Етапи

0. Каркас → 1. Перегляд без акаунта → 1b. Реклама як в оригіналі → 2. Каталог, пошук, розклад → 3. Акаунт → 4. Налаштування акаунта → 5. Налаштування додатка → 6. Полірування → 7. Реліз APK. Детально — `PLAN.md`, §10.

---

Проєкт не пов'язаний з командою AniLiberty. Усі права на контент, назви й логотипи належать їхнім власникам.
