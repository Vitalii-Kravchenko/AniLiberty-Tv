package com.anilibertytv.box.baselineprofile

import android.os.SystemClock
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.uiautomator.By
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.math.abs

/**
 * Снимки для страницы репозитория (README): настоящее приложение, настоящие данные сайта, только пульт.
 * Аккаунт — придуманный зритель подставного сервера (`fake_account.py`). Запускает workflow «Скриншоты для
 * README»; из снимков картинки собирает `.github/scripts/readme_media.py`. Имя пункта — имя снимка; не
 * вышел один — остальные снимаются.
 */
@RunWith(AndroidJUnit4::class)
class ReadmeShots : ReportsDiskBase() {
    private val server = AccountServer({ host(it) }) { sh("getprop debug.reports.answer").trim() }

    /** Только эти снимки (поле «only» у workflow); пусто — все. */
    private val only by lazy { sh("settings get global aniliberty_readme").trim().split(",").filter { it.isNotEmpty() && it != "null" } }

    private fun take(name: String, what: String, body: () -> String) { if (only.isEmpty() || name in only) item(name, what, body) }

    /** Серия с кадром, который хорошо смотрится на главной. */
    private class Ep(val alias: String, val id: String, val at: Int)

    // последней смотрели нижнюю: она первая в ряду «Продолжить просмотр»
    private val watched = listOf(
        Ep("ranma-2024-3rd-season", "a2fae7e5-65d4-4f77-8a50-52de69549ee7", 960),
        Ep("ao-no-hako-2nd-season", "a3048aee-8684-4e56-a0a4-a3d7a7e39825", 420),
        Ep("romelia-senki", "a315a4b7-69f1-4292-bb6b-087387dbb24a", 1_100),
        Ep("shuiro-no-kamen", "a31eb84e-4025-4d77-bfdf-b6252ea0f288", 700),
        Ep("sora-wa-akai-kawa-no-hotori", "a2641830-1a52-4b1e-bac7-b7d932d5913a", 560),
    )

    private val tabs = listOf("Избранное", "Смотрю", "Запланировано", "Просмотрено", "Отложено", "Брошено", "История", "Загружено")

    private fun release(alias: String) {
        link("anilibertytv://release/$alias")
        need(By.desc("В коллекцию"), "страница аниме", 40_000); SystemClock.sleep(5_000)
    }

    /** Поставить серию на загрузку; место под серии занято — всё равно. */
    private fun download(alias: String, n: String) {
        card(alias, n); choose("Скачать на приставку"); tap(ok, 2_500)
        if (has(By.text("Скачать всё равно"))) {
            for (i in 0..3) { if ("Скачать всё равно" in focusWords()) break; tap(right, 500) }
            tap(ok, 2_000)
        }
    }

    /** «Моё» на вкладке [tab]. */
    private fun my(tab: String) {
        scope.open(Section.My); SystemClock.sleep(2_000)
        // раздел помнит место: с постера — наверх, к вкладкам; левее первой вкладки — уже боковое меню
        for (n in 0..5) { if (tabs.any { focusWords().startsWith(it) }) break; tap(up, 600) }
        for (side in listOf(left, right)) for (n in 0..9) {
            val now = focusWords()
            if (now.startsWith(tab)) { tap(ok, 500); return SystemClock.sleep(4_000) }
            if (side == left && now.startsWith(tabs.first())) break
            tap(side, 600)
        }
        error("не дошли до вкладки «$tab»: ${focusWords()}")
    }

    /** Пауза с управлением на экране: кадр стоит, снимок не смазан. */
    private fun pause() {
        toControl("Пауза", right); tap(ok, 1_500)
    }

    /**
     * Запись экрана для анимаций на странице. Эмулятор рисует кадров мало, поэтому анимации замедлены в [SLOW]
     * раз, а запись потом во столько же раз ускоряется (screenshots.yml): движение — ровные 30 кадров в секунду.
     */
    private fun film(name: String, steps: () -> Unit) {
        sh("settings put global animator_duration_scale $SLOW"); SystemClock.sleep(6_000)
        val rec = Thread { sh("screenrecord --bit-rate 24000000 --time-limit 175 /sdcard/Download/reports/$name.mp4") }.apply { start() }
        try { SystemClock.sleep(6_000); steps(); SystemClock.sleep(6_000) } finally {
            sh("pkill -INT screenrecord"); rec.join(20_000)
            sh("settings put global animator_duration_scale 1"); SystemClock.sleep(2_000)
        }
    }

    /** Нажатия для записи: пауза между ними — с учётом ускорения. */
    private fun slow(code: Int, times: Int = 1, pause: Long = 2_600) = repeat(times) { tap(code, pause) }

    /** «Время года» в «Настройки → Интерфейс»; [name] = null — без оформления: снимки функций не зависят от даты. */
    private fun season(name: String?) {
        home(); settings(6)
        if (name == null || !has(By.text("Время года"))) { toRow("Сезонное оформление"); tap(ok, 2_500) }
        if (name != null) { toRow("Время года"); tap(ok, 1_500); pick(name); SystemClock.sleep(1_500) }
    }

    /** Имя снимка → выбор в настройках. Зима с 15 декабря по 14 января — новогодняя, для обычной переводим часы. */
    private val seasons = listOf("newyear" to "Зима", "spring" to "Весна", "summer" to "Лето", "autumn" to "Осень", "winter" to "Зима")

    private fun setDay(day: String) {
        val at = java.time.LocalDate.parse(day).atTime(12, 0).toEpochSecond(java.time.ZoneOffset.UTC)
        sh("settings put global auto_time 0"); sh("cmd alarm set-time ${at * 1000}")
        if (abs(sh("date +%s").trim().toLong() - at) > 60) sh("su 0 date @$at")
        check(abs(sh("date +%s").trim().toLong() - at) < 120) { "часы не перевелись: ${sh("date")}" }
    }

    @Test fun shots() {
        val alias = "romelia-senki"
        take("first-run", "Первый запуск: края экрана") {
            start(); need(By.text("Все уголки видны"), "вопрос о краях", 60_000); SystemClock.sleep(6_000); "есть"
        }
        take("season-question", "Первый запуск: сезонное оформление") {
            tap(ok, 1_500); need(By.text("Оставить сезонное оформление?"), "вопрос об оформлении", 20_000); SystemClock.sleep(3_000); "есть"
        }
        home()
        take("login", "Вход по коду") {
            scope.open(Section.Login); need(By.text("Ждём подтверждения на сайте…"), "код"); SystemClock.sleep(1_500); shot("login")
            server.ask("confirm"); need(By.text("Вы вошли"), "«Вы вошли»"); SystemClock.sleep(5_000)
            home(); "вошли"
        }

        take("animations", "Анимации — «Полные»: на медленном эмуляторе «Авто» их упрощает") {
            settings(6); toRow("Анимации"); tap(ok, 1_500); pick("Полные"); home(); "выбраны"
        }

        take("season-none", "Сезонное оформление выключено") { season(null); home(); "выключено" }

        take("options", "Место под серии — наибольшее") {
            home()
            settings(8); SystemClock.sleep(1_500); toRow("Место под серии"); tap(ok, 1_500); repeat(10) { tap(down, 250) }
            val size = focusWords(); shot("options-size"); tap(ok, 1_500); size
        }
        take("options-frames", "Кадры при перемотке — включены") {
            home(); settings(2); toRow("Кадры при перемотке"); tap(ok, 1_200); tap(down, 500)
            val frames = focusWords(); shot("options-seek"); tap(ok, 1_500); home(); frames
        }

        // загрузка — первой: пока снимаем остальное, серии скачиваются
        take("download-menu", "Меню серии") { card(alias, "2"); hold(ok, 900); need(By.text("Скачать на приставку"), "меню"); SystemClock.sleep(1_000); focusWords() }
        take("download-quality", "Другое качество") {
            toRow("Другое качество", 8); tap(ok, 1_500); shot("download-quality")
            tap(back, 1_200); if (!has(By.text("Скачать на приставку"))) hold(ok, 900)
            repeat(6) { tap(up, 250) }; toRow("Скачать на приставку", 8); tap(ok, 2_000); focusWords()
        }
        take("download-progress", "Серии скачиваются: проценты на карточках") {
            for (n in listOf("3", "4")) download(alias, n)
            // ещё два аниме — чтобы в «Загружено» было на что посмотреть
            for ((a, n) in listOf("sora-wa-akai-kawa-no-hotori" to "3", "shuiro-no-kamen" to "5")) download(a, n)
            card(alias, "2"); SystemClock.sleep(25_000); focusWords()
        }

        take("release", "Страница аниме") { release(alias); focusWords() }
        take("release-2", "Страница аниме: другое") { release("sora-wa-akai-kawa-no-hotori"); focusWords() }
        take("release-3", "Страница аниме: другое") { release("shuiro-no-kamen"); focusWords() }
        take("release-more", "Ниже серий: команда, части, похожее") {
            release(alias)
            for (n in 1..5) { tap(down, 1_500); SystemClock.sleep(1_500); shot("release-more-$n") }
            focusWords()
        }
        take("episodes", "Все эпизоды") { release("hunter-x-hunter"); tap(right, 700); tap(ok, 4_000); tap(down, 1_500); focusWords() }

        take("hero", "Главная: баннер") {
            home(); for (n in 1..6) { SystemClock.sleep(6_000); shot("hero-$n") }; texts().take(6).toString()
        }
        take("catalog", "Каталог") {
            scope.open(Section.Catalog); SystemClock.sleep(6_000); shot("catalog-filters")
            repeat(3) { tap(right, 700) }; SystemClock.sleep(3_000); focusWords()
        }
        take("schedule", "Расписание") {
            scope.open(Section.Schedule); SystemClock.sleep(6_000); shot("schedule-top")
            // понедельник: аниме в этот день больше всего
            repeat(4) { tap(left, 600) }; tap(ok, 3_000); shot("schedule-monday"); tap(down, 2_000); focusWords()
        }
        take("search", "Поиск") {
            scope.open(Section.Search); SystemClock.sleep(3_000)
            for (c in listOf("м", "а", "г")) pick(c)
            SystemClock.sleep(6_000); focusWords()
        }
        take("genres", "Жанры") { scope.open(Section.Genres); SystemClock.sleep(6_000); shot("genres-top"); tap(down, 2_000); focusWords() }
        take("franchises", "Франшизы") { repeat(3) { tap(up, 500) }; pickStart("Франшизы"); SystemClock.sleep(5_000); tap(down, 2_500); focusWords() }
        take("franchise", "Франшиза") { tap(ok, 6_000); focusWords() }
        take("my", "«Моё»: избранное") { home(); my("Избранное"); shot("my-top"); tap(down, 2_500); focusWords() }
        take("history", "«Моё»: история") { my("История"); focusWords() }
        take("downloads-progress", "«Загружено», пока качается") { my("Загружено"); focusWords() }
        for ((n, name) in listOf(2 to "player", 5 to "home", 6 to "interface", 8 to "storage")) {
            take("settings-$name", "Настройки: $name") { settings(n); SystemClock.sleep(2_000); focusWords() }
        }

        for ((i, e) in watched.withIndex()) take("player-$i", "Плеер на паузе: ${e.alias}") {
            play(e.alias, e.id, e.at, "серия"); awaitProgress(position(), 60_000)
            pause(); val at = position(); SystemClock.sleep(500); shot("player-$i")
            "$at с"
        }
        take("player-episodes", "Плеер: эпизоды") { toControl("Эпизоды", left); tap(ok, 3_000); focusWords() }
        take("player-seek", "Плеер: кадр при перемотке") {
            val e = watched[0]; play(e.alias, e.id, 480, "серия"); awaitProgress(position(), 60_000); SystemClock.sleep(60_000)
            for (n in 1..4) {
                SystemClock.sleep(9_000)
                repeat(5 + n * 2) { tap(right, 300) }; SystemClock.sleep(1_500); shot("player-seek-$n"); tap(back, 1_500)
            }
            "сняли"
        }
        for ((i, e) in listOf(Triple("shuiro-no-kamen", "a31eb84e-4025-4d77-bfdf-b6252ea0f288", 172), Triple("ao-no-hako-2nd-season", "a3048aee-8684-4e56-a0a4-a3d7a7e39825", 105)).withIndex()) {
            take("player-skip-$i", "Плеер: «Пропустить опенинг»") {
                stop(); link("anilibertytv://release/${e.first}?episode=${e.second}&t=${e.third}")
                need(By.textContains("Пропустить опенинг"), "кнопка", 60_000); SystemClock.sleep(1_500); shot("player-skip-$i"); "есть"
            }
        }
        take("player-next", "Плеер: следующий эпизод") {
            val e = watched[2]; stop(); link("anilibertytv://release/${e.alias}?episode=${e.id}&t=1326")
            need(By.textContains("Эпизод 5"), "карточка", 60_000)
            for (n in 1..3) { shot("player-next-$n"); SystemClock.sleep(1_500) }
            "есть"
        }

        // карточку «Продолжить» следующей серии сделал бы показ титров: место — снова посередине
        take("continue", "Главная: «Продолжить просмотр»") {
            for (e in listOf(watched[2], watched[3], watched[4])) { play(e.alias, e.id, e.at, "серия"); awaitProgress(position(), 60_000); tap(back, 2_000) }
            home(); tap(down, 4_000)
            for (n in 1..4) { shot("continue-$n"); tap(right, 4_000) }
            focusWords()
        }
        take("rows", "Главная: остальные ряды") {
            home(); tap(down, 1_500)
            for (n in 1..8) { tap(down, 3_500); shot("rows-$n-a"); tap(right, 700); tap(right, 3_500); shot("rows-$n-b") }
            focusWords()
        }
        take("downloads", "«Моё» → «Загружено»") { home(); my("Загружено"); shot("downloads-top"); tap(down, 1_000); repeat(3) { tap(left, 700) }; SystemClock.sleep(1_500); focusWords() }
        take("film-home", "Запись: главная и страница аниме") {
            home(); SystemClock.sleep(5_000)
            film("film-home") {
                // у первой карточки — длинное название: стоим, пока оно не побежит
                slow(down, pause = 21_000); slow(right, 2, 4_500); slow(down, pause = 4_000); slow(right, 3, 3_500)
                slow(ok, pause = 13_000); slow(down, 3, 3_000); slow(right, 3, 3_500)
            }
            "снято"
        }
        take("film-download", "Запись: скачать серию") {
            card(alias, "7"); SystemClock.sleep(3_000)
            film("film-download") {
                slow(right, pause = 4_000); hold(ok, 900); SystemClock.sleep(5_000)
                for (n in 0..5) { if ("Скачать на приставку" in focusWords()) break; slow(down) }
                SystemClock.sleep(3_000); slow(ok, pause = 9_000); SystemClock.sleep(16_000)
            }
            focusWords()
        }
        take("film-player", "Запись: перемотка с кадрами и панель эпизодов") {
            val e = watched[0]; play(e.alias, e.id, 480, "серия"); awaitProgress(position(), 60_000)
            // кадры по всей серии готовятся заранее, пока она идёт
            SystemClock.sleep(90_000); pause(); tap(back, 3_000)
            film("film-player") {
                repeat(9) { tap(right, 1_300) }; SystemClock.sleep(6_000); repeat(6) { tap(right, 1_300) }; SystemClock.sleep(8_000)
                slow(ok, pause = 12_000); slow(down, pause = 5_000)
                for (n in 0..4) { if ("Эпизоды" in focusWords()) break; slow(left, pause = 1_800) }
                slow(ok, pause = 6_000); slow(down, 2, 3_000); slow(back, pause = 5_000)
            }
            "снято"
        }
        take("film-search", "Запись: поиск") {
            home(); scope.open(Section.Search); SystemClock.sleep(4_000)
            film("film-search") {
                // «маг»: фокус начинается на «й»
                slow(down, 2, 1_700); slow(right, 3, 1_700); slow(ok, pause = 3_000); slow(up, pause = 1_700); slow(ok, pause = 3_000)
                slow(up, pause = 1_700); slow(right, 3, 1_700); slow(ok, pause = 10_000)
                slow(right, 6, 1_400); slow(down, 2, 3_500)
            }
            focusWords()
        }
        take("film-catalog", "Запись: каталог, меню, жанры") {
            home(); scope.open(Section.Catalog); SystemClock.sleep(5_000)
            film("film-catalog") {
                slow(right, 2, 3_000); slow(down, 3, 3_500); slow(right, 2)
                for (n in 0..9) { if (railIsOpen()) break; slow(left, pause = 1_600) }
                SystemClock.sleep(2_000); slow(down, 3, 2_200); slow(ok, pause = 12_000)
                slow(down, pause = 3_500); slow(right, 3); slow(down, pause = 3_500)
            }
            focusWords()
        }
        for ((id, name) in seasons) {
            take("season-$id", "Время года: $id") {
                // зимние праздники и обычная зима — по дате приставки
                if (id == "newyear") setDay("${java.time.Year.now().value}-12-28")
                if (id == "winter") setDay("${java.time.LocalDate.now().plusDays(20).year}-01-20")
                season(name); shot("season-$id-settings")
                home(); SystemClock.sleep(9_000); shot("season-$id-hero"); tap(down, 5_000); shot("season-$id-home")
                scope.open(Section.Schedule); SystemClock.sleep(6_000); shot("season-$id-schedule")
                scope.open(Section.Genres); SystemClock.sleep(6_000); tap(down, 3_000); shot("season-$id-genres")
                release(alias); shot("season-$id-release")
                focusWords()
            }
            take("film-season-$id", "Запись: время года $id") {
                home(); SystemClock.sleep(8_000); tap(down, 5_000)
                film("film-season-$id") { slow(right, pause = 9_000); slow(right, pause = 9_000) }
                "снято"
            }
        }
        take("season-sheet", "Выбор времени года") { home(); settings(6); toRow("Время года"); shot("season-rows"); tap(ok, 2_000); focusWords() }
        take("offline", "Главная без интернета") {
            stop(); offline(); start(); need(By.textContains("Нет соединения"), "плашка", 90_000); SystemClock.sleep(3_000); shot("offline-top")
            tap(down, 3_000); focusWords()
        }
        online()
    }

    private companion object { const val SLOW = 5 }
}
