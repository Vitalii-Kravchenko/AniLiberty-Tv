package com.anilibertytv.box.baselineprofile

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Rect
import android.os.SystemClock
import android.view.KeyEvent
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Until
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.util.regex.Pattern
import kotlin.math.abs

/** Каталог без результатов, меню, панели, края клавиатуры, поля экрана, фон главной и даты. */
@RunWith(AndroidJUnit4::class)
class ReportsScreens : ReportsBase() {
    @Test fun screensEverything() {
        home()
        item("43.5", "Каталог: ничего не нашлось — фокус на месте, «Сбросить фильтры» возвращает всё") {
            scope.open(Section.Catalog); SystemClock.sleep(2_000)
            pick("WEB"); toRow("Все жанры ·"); tap(ok, 1_500); pick("Боевые искусства")
            tap(back, 2_000)
            need(By.text("Ничего не нашлось"), "пустой результат")
            shot("43.5-empty")
            val chip = focusOnScreen("пустой каталог")
            check("Все жанры" in chip) { "фокус: $chip" }
            tap(right, 1_000)
            check("Сбросить" in focusWords()) { "→ не ведёт к «Сбросить фильтры»: ${focusWords()}" }
            tap(ok, 1_500)
            need(Section.Catalog.ready, "каталог после сброса"); SystemClock.sleep(2_000)
            check(!railIsOpen()) { "раскрылось меню" }
            "фокус: $chip → после сброса: ${focusOnScreen("после сброса")}"
        }
        item("41.9", "Открываем аниме и анонс — боковое меню не мигает") {
            val seen = mutableListOf<String>()
            fun watch(where: String, open: () -> Unit) {
                open()
                repeat(20) { if (railIsOpen()) seen += where; SystemClock.sleep(60) }
                need(By.desc("В коллекцию"), where); SystemClock.sleep(1_000)
            }
            scope.open(Section.Catalog); tap(right, 1_500)
            repeat(3) { n -> watch("каталог, карточка ${n + 1}") { tap(ok, 0) }; tap(back, 2_500); tap(right, 700) }
            scope.open(Section.Home); SystemClock.sleep(1_000)
            repeat(4) { if ("Эп." !in focusWords()) tap(down, 1_200) }
            watch("главная") { tap(ok, 0) }
            tap(back, 2_500)
            watch("анонс") { link("anilibertytv://release/${args.getString("announce")}") }
            val announce = focusWords()
            shot("41.9-announce")
            check(seen.isEmpty()) { "меню мелькнуло: ${seen.distinct()}" }
            // на кнопке ♥ — только число
            check(Regex("[\\d\\s]+").matches(announce)) { "у анонса фокус на «$announce»" }
            "5 раз; анонс: фокус «$announce»"
        }
        item("41.2", "Из любого места ← приводит в меню, «Назад» — на главную") {
            val path = StringBuilder()
            val places = listOf<Pair<String, () -> Unit>>(
                "каталог" to { scope.open(Section.Catalog); tap(right, 1_000); repeat(3) { tap(down) }; repeat(3) { tap(right) } },
                "расписание" to { scope.open(Section.Schedule); repeat(3) { tap(right) }; repeat(3) { tap(down) } },
                "жанры" to { scope.open(Section.Genres); repeat(3) { tap(down) }; repeat(2) { tap(right) } },
                "настройки" to { settings(6); repeat(4) { tap(down) } },
                "поиск" to { scope.open(Section.Search); repeat(8) { tap(right) } },
                "аниме, низ страницы" to { link("anilibertytv://release/${args.getString("season")}"); need(By.desc("В коллекцию"), "релиз"); SystemClock.sleep(2_000); repeat(9) { tap(down) }; tap(right) },
                "серии" to { link("anilibertytv://release/${args.getString("alias")}"); need(By.desc("В коллекцию"), "релиз"); SystemClock.sleep(1_500); tap(right); tap(ok, 1_500); repeat(3) { tap(down) }; tap(right) },
            )
            for ((name, go) in places) {
                home(); go()
                val at = focusOnScreen(name)
                var steps = 0
                while (!railIsOpen() && steps < 25) { tap(left, 500); steps++ }
                check(railIsOpen()) { "$name: ← $steps раз, меню нет, фокус ${focusWords()}" }
                tap(right, 1_500)
                focusOnScreen("$name: после меню")
                var backs = 0
                while (!has(Section.Home.ready) && backs < 5) { tap(back, 2_500); backs++ }
                check(has(Section.Home.ready)) { "$name: «Назад» $backs раз, это не главная: ${texts().take(8)}" }
                path.append("$name («${at.take(20)}»): ← $steps, «Назад» $backs; ")
            }
            path.toString()
        }
        item("41.5b", "«Назад» посреди открытия панели и окна — ничего не застревает") {
            val delays = listOf(30L, 100L, 180L, 260L, 400L)
            fun tryAll(row: String, inside: String) {
                for (ms in delays) {
                    tap(ok, ms); tap(back, 2_500)
                    if (has(By.textStartsWith(inside))) { tap(back, 2_000); error("«$row», $ms мс: осталась панель") }
                    check(row in focusWords()) { "«$row», $ms мс: фокус ${focusWords()}; ${texts().take(8)}" }
                }
            }
            home()
            scope.open(Section.Catalog)
            toRow("Больше фильтров", 30); tryAll("Больше фильтров", "Статус выхода")
            settings(6)
            toRow("Поля экрана"); tryAll("Поля экрана", "Подгоните рамку")
            toRow("Заставка"); tryAll("Заставка", "Стена постеров")
            "панель фильтров, окно «Поля экрана», список «Заставка» — по ${delays.size} раз, задержки 30–400 мс"
        }
        item("45.1b", "Своя клавиатура: стрелки на краях ведут в предсказуемые места") {
            home(); scope.open(Section.Search); SystemClock.sleep(1_500)
            val path = StringBuilder(focusOnScreen("поиск"))
            for ((name, key, n) in listOf(Triple("↑", up, 3), Triple("↓", down, 9), Triple("→", right, 9), Triple("↑", up, 6))) {
                repeat(n) { tap(key, 450); path.append(" $name ${focusOnScreen("поиск $name").take(14)}") }
            }
            repeat(15) { if (!railIsOpen()) tap(left, 500) }
            check(railIsOpen()) { "← не привела в меню: $path" }
            tap(right, 1_500)
            "$path; → из меню: ${focusOnScreen("после меню")}"
        }
        item("45.3", "Голос без разрешения и распознавания — понятный выход") {
            home(); scope.open(Section.Search); SystemClock.sleep(1_500)
            val mic = checkNotNull(device.findObject(By.desc("Голосовой ввод"))) { "нет кнопки голоса: ${texts().take(8)}" }
            check(goTo(mic.visibleBounds)) { "не дошли до 🎤, фокус ${focusWords()}" }
            tap(ok, 4_000)
            shot("45.3-voice-1")
            fun any() = device.findObjects(By.text(Pattern.compile(".+"))).mapNotNull { runCatching { it.text }.getOrNull() }.take(12)
            val first = any()
            tap(back, 3_000); shot("45.3-voice-2")
            val second = any()
            for (n in 1..3) { if (has(By.text("Популярное"))) break; tap(back, 2_500) }
            if (has(Section.Home.ready)) opened(Section.Home)
            "$first → «Назад» → $second; в конце фокус ${focusOnScreen("после голоса")}"
        }
        item("44.5", "Главная: фон меняется на обложку, чёрного кадра нет") {
            home(); tap(down, 1_500)
            if ("Войти" in focusWords()) tap(down, 1_500)
            SystemClock.sleep(3_000)
            val area = Rect(device.displayWidth / 2, device.displayHeight / 12, device.displayWidth * 19 / 20, device.displayHeight * 2 / 5)
            val info = StringBuilder(); var before = colors(area)
            for (n in 1..5) {
                tap(right, 0)
                val light = mutableListOf<Int>()
                val until = SystemClock.uptimeMillis() + 5_000
                while (SystemClock.uptimeMillis() < until) light += colors(area).average().toInt()
                val after = colors(area)
                val diff = after.zip(before).map { (a, b) -> abs(a - b) }.average()
                info.append("карточка ${n + 1}: снимков ${light.size}, яркость ${light.min()}–${light.max()}, фон изменился на ${diff.toInt()}; ")
                if (n <= 3) shot("44.5-card${n + 1}")
                check(light.min() >= 4) { "чёрный кадр: $info $light" }
                check(diff >= 1.0) { "фон не сменился: $info" }
                before = after
            }
            info.toString()
        }
        item("44.2", "«Поля экрана»: «Большие» убирают всё от краёв") {
            home(); settings(6)
            toRow("Поля экрана"); tap(ok, 1_500)
            need(By.textStartsWith("Подгоните рамку"), "окно", 5_000)
            repeat(2) { tap(right, 800) }
            shot("44.2-calibration")
            check("Большие" in focusWords()) { "фокус: ${focusWords()}" }
            tap(ok, 1_500)
            check("5%" in focusWords()) { "не сохранилось: ${focusWords()}" }
            val w = device.displayWidth; val h = device.displayHeight
            val out = mutableListOf<String>()
            for (s in listOf(Section.Home, Section.Catalog, Section.Schedule, Section.Settings, Section.Search)) {
                scope.open(s); SystemClock.sleep(2_500)
                shot("44.2-${s.name}")
                val r = focusRect()
                if (r.left < w / 20 || r.top < h / 20 || r.right > w * 19 / 20 || r.bottom > h * 19 / 20) out += "${s.label}: фокус $r"
                // слева и сверху — всё; снизу и справа ряды и сетки уходят за край, их видно на снимке
                device.findObjects(By.pkg(PACKAGE).text(Pattern.compile(".+"))).forEach {
                    val b = it.visibleBounds
                    if (b.width() > 0 && b.height() > 0 && (b.left < w / 20 - 1 || (b.top < h / 20 - 1 && b.bottom > h / 20))) out += "${s.label}: «${it.text.take(20)}» $b"
                }
            }
            settings(6); toRow("Поля экрана"); tap(ok, 1_500); repeat(2) { tap(left, 700) }; tap(ok, 1_500)
            check(out.isEmpty()) { "за полями: ${out.take(6)}" }
            check("0%" in focusWords()) { "не вернулось: ${focusWords()}" }
            "5 экранов, 5% с каждой стороны"
        }
        item("44.6", "Даты серий — по часовому поясу телевизора") {
            sh("settings put global auto_time_zone 0")
            val was = sh("getprop persist.sys.timezone").trim()
            val seen = mutableListOf<String>()
            try {
                val at = listOf("Etc/UTC", "Asia/Tokyo", "America/New_York").map { id ->
                    sh("cmd alarm set-timezone $id")
                    if (sh("getprop persist.sys.timezone").trim() != id) sh("service call alarm 3 s16 $id")
                    val now = sh("getprop persist.sys.timezone").trim()
                    check(now == id) { "часовой пояс не меняется: $now" }
                    home(); link("anilibertytv://release/${args.getString("fresh")}")
                    need(By.desc("В коллекцию"), "релиз"); SystemClock.sleep(1_500)
                    tap(right); tap(ok, 1_500)
                    need(By.text(Pattern.compile("Сначала (первые|новые)")), "список серий")
                    // на кнопке — порядок, который сейчас: свежая серия должна быть первой
                    if (has(By.text("Сначала первые"))) pick("Сначала первые")
                    SystemClock.sleep(1_500)
                    fun date() = texts().firstOrNull { Regex("(сегодня|вчера) в \\d\\d:\\d\\d").containsMatchIn(it) }
                    // первыми могут идти ещё не вышедшие серии, у них даты нет
                    for (i in 0 until 12) { if (date() != null) break; tap(down, 700) }
                    shot("44.6-${id.substringAfter('/')}")
                    val label = checkNotNull(date()) { "нет даты у серии: ${texts().take(15)}" }
                    seen += "$id: $label"
                    val m = checkNotNull(Regex("(сегодня|вчера) в (\\d\\d:\\d\\d)").find(label))
                    val zone = ZoneId.of(id)
                    val day = LocalDate.now(zone).minusDays(if (m.groupValues[1] == "вчера") 1 else 0)
                    day.atTime(LocalTime.parse(m.groupValues[2])).atZone(zone).toInstant()
                }
                check(at.distinct().size == 1) { "разное время: $seen → $at" }
                "$seen → ${at.first()}"
            } finally {
                sh("cmd alarm set-timezone $was"); sh("settings put global auto_time_zone 1")
            }
        }
    }

    /** Яркость фона: сетка точек 12 × 8 в этой части экрана. */
    private fun colors(area: Rect): List<Int> {
        val hard = InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot() ?: return emptyList()
        val b = hard.copy(Bitmap.Config.ARGB_8888, false); hard.recycle()
        val out = ArrayList<Int>(96)
        for (y in 0 until 8) for (x in 0 until 12) {
            val c = b.getPixel(area.left + area.width() * x / 12, area.top + area.height() * y / 8)
            out += ((c shr 16 and 255) * 3 + (c shr 8 and 255) * 6 + (c and 255)) / 10
        }
        b.recycle()
        return out
    }
}

/** Три стиля заставки: появляется через 5 минут, в безопасной зоне, картинки меняются, выход туда же. */
@RunWith(AndroidJUnit4::class)
class ReportsSaver : ReportsBase() {
    /** 0.9.8: просмотр из настроек и «По очереди». */
    @Test fun previewAndRotation() {
        val hint = "Назад — выйти"
        fun shown(style: String) = need(By.textContains("«$style»"), "просмотр «$style»", 20_000)
        item("74.1", "«Посмотреть заставки»: ← → перебирают, «Назад» возвращает на строку") {
            settings(6); toRow("Посмотреть заставки"); tap(ok, 3_000)
            shown("Постеры"); shot("74.1-posters")
            tap(right, 3_000); shown("Стена постеров"); shot("74.1-wall")
            tap(right, 3_000); shown("Кадры без спойлеров"); shot("74.1-frames")
            tap(right, 2_000); shown("Постеры")
            tap(back, 2_000)
            check(!has(By.textContains(hint))) { "не закрылся: ${texts().take(6)}" }
            check("Посмотреть заставки" in focusWords()) { "фокус: ${focusWords()}" }
            focusWords()
        }
        item("74.2", "OK в просмотре выбирает показанную") {
            settings(6); toRow("Посмотреть заставки"); tap(ok, 3_000)
            shown("Постеры"); tap(right, 2_000); shown("Стена постеров"); tap(ok, 2_000)
            check(!has(By.textContains(hint))) { "не закрылся" }
            home(); settings(6); toRow("Заставка")
            check("Стена постеров" in focusWords()) { "не выбралась: ${focusWords()}" }
            focusWords()
        }
        item("74.3", "«По очереди»: через 3 минуты другая заставка") {
            tap(ok, 1_500); pick("По очереди")
            check("По очереди" in focusWords()) { "не выбралась: ${focusWords()}" }
            home(); tap(down, 1_000)
            SystemClock.sleep(5 * 60_000L + 8_000)
            need(By.textContains("OK — открыть"), "«Постеры»", 30_000); shot("74.3-1")
            need(By.text("Любая кнопка — выйти"), "«Стена»", 3 * 60_000L + 30_000); shot("74.3-2")
            need(By.textContains("OK — открыть"), "«Кадры»", 3 * 60_000L + 30_000); shot("74.3-3")
            check(texts().any { it.endsWith(" эпизод") }) { "не «Кадры»: ${texts().take(8)}" }
            tap(back, 2_000)
            check(!has(By.textContains("OK — открыть"))) { "не закрылась" }
            "Постеры → Стена → Кадры"
        }
    }

    /** «Стена»: верхние углы затемнены, как и всё остальное (1.0.1-beta: два угла были без затемнения). Внизу лежит снег. */
    private fun evenCorners() {
        val b = checkNotNull(InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot()) { "нет снимка" }.copy(Bitmap.Config.ARGB_8888, false)
        val n = b.height / 10
        for (x0 in listOf(0, b.width - n)) {
            var bright = 0; var all = 0
            for (x in x0 until x0 + n step 2) for (y in 0 until n step 2) {
                val c = b.getPixel(x, y)
                all++
                // под затемнением 35% даже белый постер не ярче 166; пролетающие снежинки — не больше нескольких процентов
                if (maxOf(c shr 16 and 255, c shr 8 and 255, c and 255) > 175) bright++
            }
            check(bright * 100 <= all * 6) { "верхний угол $x0 без затемнения: светлых точек $bright из $all" }
        }
        b.recycle()
    }

    @Test fun savers() {
        home()
        for ((id, style, hint) in listOf(
            Triple("44.4a", "Стена постеров", "ыйти"), Triple("44.4b", "Кадры без спойлеров", "OK — открыть"), Triple("44.4c", "Постеры", "OK — открыть"),
        )) item(id, "Заставка «$style»") {
            settings(6); toRow("Заставка"); tap(ok, 1_500)
            pick(style)
            check(style in focusWords()) { "не выбралась: ${focusWords()}" }
            home(); tap(down, 1_000)
            val was = focusWords()
            val under = texts().toSet() // главная остаётся под заставкой: её карточки уходят за край
            SystemClock.sleep(5 * 60_000L + 8_000)
            need(By.textContains(hint), "заставка", 30_000)
            shot("$id-1")
            if (id == "44.4a") evenCorners()
            val w = device.displayWidth; val h = device.displayHeight
            val out = device.findObjects(By.pkg(PACKAGE).text(Pattern.compile(".+"))).filter {
                val r = it.visibleBounds; r.left < w / 20 - 2 || r.top < h / 20 - 2 || r.right > w * 19 / 20 + 2 || r.bottom > h * 19 / 20 + 2
            }.filter { it.text !in under }.map { "«${it.text}» ${it.visibleBounds}" }
            check(out.isEmpty()) { "вне безопасной зоны: $out" }
            val first = texts()
            SystemClock.sleep(17_000)
            shot("$id-2")
            val second = texts()
            if (id != "44.4a") check(first != second) { "картинка не сменилась: $first" }
            tap(if (id == "44.4a") ok else back, 2_500)
            check(!has(By.textContains(hint))) { "не закрылась: ${texts().take(6)}" }
            check(!railIsOpen() && focusWords() == was) { "после выхода фокус ${focusWords()}, был $was" }
            "${first.filter { it.length > 4 }.take(4)} → ${second.filter { it.length > 4 }.take(4)}"
        }
    }
}

/** Что на диске и что делает загрузчик: строки [что | МБ | аниме: серия=скачано/всего] из журнала. */
abstract class ReportsDiskBase : ReportsVideo() {
    private val fill = (1..20).map { "/data/local/tmp/reports-fill-$it" }
    /** Занять место, оставив [left] МБ: файлами по 1,9 ГБ — больше 32-разрядный fallocate не умеет. */
    protected fun fill(left: Long) {
        for (f in fill) { val mb = minOf(freeMb() - left, 1_900L); if (mb < 50) return; sh("fallocate -l ${mb * 1024 * 1024} $f") }
    }
    protected fun release() = fill.forEach { sh("rm -f $it") }
    protected fun freeMb() = sh("df -k /data").trim().lines().last().split(Regex("\\s+"))[3].toLong() / 1024

    /** Страница аниме, фокус на карточке серии [n]. */
    protected fun card(alias: String, n: String) {
        link("anilibertytv://release/$alias")
        need(By.desc("В коллекцию"), "страница аниме", 40_000); SystemClock.sleep(2_000)
        for (i in 0..12) { if ("Эпизод " in focusWords()) break; tap(down, 500) }
        for (i in 0..14) {
            val now = Regex("Эпизод (\\d+)").find(focusWords())?.groupValues?.get(1)?.toInt() ?: error("не на серии: ${focusWords()}")
            if (now == n.toInt()) return
            tap(if (now < n.toInt()) right else left, 500)
        }
        error("не дошли до серии $n: ${focusWords()}")
    }

    /** Меню серии по долгому OK и пункт в нём. */
    protected fun choose(what: String) {
        hold(ok, 900)
        need(By.text(what), "пункт «$what»", 10_000)
        toRow(what, 8)
    }

    protected fun traces(): List<String> = sh("logcat -d -v raw -s Prefetch:I").lines().map { it.trim() }.filter { " | " in it }
    protected fun last(): String = traces().lastOrNull() ?: "журнал пуст"

    /**
     * Скачано сегментов серии [number] у аниме [alias]; −1 — серии на диске нет. На медленном интернете плеер сам
     * уходит на качество ниже, и серия записана дважды: «3=1/142 (1080p), 3=105/142 (720p)» — берём большее.
     */
    protected fun have(line: String, alias: String, number: String): Int =
        line.substringAfterLast(" | ").split("; ").firstOrNull { it.startsWith("$alias: ") }
            ?.let { Regex("(?:: |, )$number=(\\d+)/").findAll(it.replaceFirst(alias, "")).maxOfOrNull { m -> m.groupValues[1].toInt() } } ?: -1

    protected fun await(ms: Long, what: String, done: (String) -> Boolean): String {
        val from = traces().size; val until = SystemClock.elapsedRealtime() + ms
        while (SystemClock.elapsedRealtime() < until) {
            traces().drop(from).firstOrNull(done)?.let { return it }
            SystemClock.sleep(2_000)
        }
        error("$what: не дождались за ${ms / 1000} с; ${last()}")
    }

    /** Настройки → Память и кэш. */
    protected fun storage(shotName: String): List<String> {
        settings(8); SystemClock.sleep(1_500)
        val top = texts()
        repeat(5) { tap(down, 400) }
        shot(shotName)
        return (top + texts()).distinct()
    }
}

/** «Серии заранее»: порядок загрузки, следующая серия — с диска, чужие серии не трогаем. */
@RunWith(AndroidJUnit4::class)
class ReportsPrefetch : ReportsDiskBase() {
    @Test fun prefetch() {
        val alias = checkNotNull(args.getString("alias")); val ep3 = checkNotNull(args.getString("ep3"))
        val season = checkNotNull(args.getString("season")); val last = checkNotNull(args.getString("last"))
        home()
        item("47.10a", "«Серии заранее» включены: места хватает на две серии") {
            val t = storage("47.10a-storage")
            check(t.any { "Сначала текущую, потом следующую" in it }) { "$t" }
            t.filter { "Авто" in it || "ГБ" in it }.take(5).joinToString(" | ")
        }
        item("47.4a", "Следующая серия качается только после текущей") {
            // с 200-й секунды: тишина, пока не наберётся 5 мин, потом остаток серии и вся следующая — до эндинга успевают
            play(alias, ep3, 200, "серия")
            val first = await(14 * 60_000L, "загрузка следующей") { have(it, alias, "4") > 0 }
            val all = traces().filter { it.startsWith("загрузка") }
            val until = all.takeWhile { have(it, alias, "4") <= 0 }
            check(until.size > 5) { "текущая почти не качалась: $first" }
            val current = have(first, alias, "3"); val end = await(9 * 60_000L, "следующая целиком") { "4=" in it && Regex("4=(\\d+)/\\1 ").containsMatchIn(it) }
            check(have(end, alias, "3") == current) { "текущую докачивали вместе со следующей: $first → $end" }
            "до следующей — ${until.size} шагов только текущей; $first → $end"
        }
        item("47.10b", "Серия закончилась — следующая сразу, с диска") {
            val until = SystemClock.elapsedRealtime() + 14 * 60_000L
            while (!has(By.textContains("Далее"))) { check(SystemClock.elapsedRealtime() < until) { "нет карточки: ${texts().take(8)}" }; SystemClock.sleep(1_000) }
            shot("47.10b-card")
            val card = texts()
            check(card.any { "Загружено" in it }) { "на карточке нет «Загружено»: ${card.take(12)}" }
            val from = traces().size; val end = SystemClock.elapsedRealtime() + 120_000
            while (traces().drop(from).none { it.startsWith("серия 4") }) { check(SystemClock.elapsedRealtime() < end) { "4-я серия не началась: ${last()}" }; SystemClock.sleep(300) }
            val began = SystemClock.elapsedRealtime()
            val p = awaitProgress(-3, 20_000)
            "через ${(SystemClock.elapsedRealtime() - began) / 1000} с на ${p} с; ${card.filter { "Далее" in it || "Загружено" in it }}"
        }
        item("47.4b", "Перешли на следующую — прошлая серия этого аниме удалена") {
            // 47.10b мог не дойти до смены серии — ждём её здесь
            val end = SystemClock.elapsedRealtime() + 120_000
            while (traces().none { it.startsWith("серия 4") } && SystemClock.elapsedRealtime() < end) SystemClock.sleep(500)
            val l = last()
            check(have(l, alias, "3") < 0 && have(l, alias, "4") > 0) { l }
            l
        }
        item("47.10c", "Скачанная серия идёт без интернета") {
            offline()
            try {
                val a = position()
                toControl("Вперёд", right)
                repeat(30) { tap(ok, 250) } // далеко за буфер плеера: дальше — только с диска
                val state = player()
                SystemClock.sleep(3_000)
                check("PAUSED" !in player()) { "стоит на паузе: сразу после перемотки $state, теперь ${player()}, фокус ${focusWords()}" }
                val b = position(); val c = awaitProgress(b + 25, 60_000)
                check(b - a > 200) { "перемотка не сработала: $a → $b" }
                check(!has(By.text("Нет интернета"))) { "«Нет интернета»" }
                "без сети: $a с → $b с → $c с"
            } finally { online() }
        }
        item("47.10e", "Без интернета приложение открыли заново: скачанная серия запускается со страницы аниме") {
            stop(); offline()
            try {
                // страницу этого аниме ещё не открывали — только плеер по ссылке
                link("anilibertytv://release/$alias")
                need(By.textStartsWith("Продолжить"), "кнопка «Продолжить»", 40_000)
                SystemClock.sleep(1_500); shot("47.10e-release")
                check("Продолжить" in focusWords()) { "фокус: ${focusWords()}" }
                tap(ok, 3_000)
                val a = awaitProgress(-3, 40_000); val b = awaitProgress(a + 15, 60_000)
                "без сети: началась с $a с, дошла до $b с"
            } finally { online() }
        }
        item("47.4c", "Другое аниме: серии первого не тронуты; возврат — удаляются только свои") {
            play(season, last, 300, "другое аниме")
            val two = await(8 * 60_000L, "загрузка другого аниме") { it.startsWith("загрузка") && "$season: " in it }
            check(have(two, alias, "4") > 0) { "серии первого аниме пропали: $two" }
            SystemClock.sleep(20_000)
            play(alias, ep3, 100, "серия первого аниме")
            val back = traces().last { it.startsWith("серия 3") }
            check("$season: " in back) { "серии другого аниме пропали: $back" }
            check(have(back, alias, "4") > 0) { "следующая (4-я) удалена зря: $back" }
            "$two → $back"
        }
        item("47.10d", "Настройки → Память и кэш: что загружено") {
            home()
            val t = storage("47.10d-storage")
            check(t.any { it.startsWith("Загружено · ", ignoreCase = true) } && t.any { "эп. " in it }) { "$t" }
            t.filter { it.contains("Загружено", ignoreCase = true) || "эп. " in it }.joinToString(" | ")
        }
        item("47.5c", "Лимит места не превышается: серии другого аниме уступают место") {
            home(); settings(8); SystemClock.sleep(1_500)
            toRow("Место под серии"); tap(ok, 1_500); tap(down, 600)
            shot("47.5c-limit")
            check("1 ГБ" in focusWords()) { "фокус: ${focusWords()}" }
            tap(ok, 2_000)
            check(texts().any { it == "1 ГБ" }) { "лимит не выбран: ${texts().take(25)}" }
            val from = traces().size
            play(alias, ep3, 200, "серия")
            val freed = await(10 * 60_000L, "другое аниме должно уступить место") { it.startsWith("загрузка") && "$season: " !in it }
            SystemClock.sleep(90_000)
            val sizes = traces().drop(from).mapNotNull { l -> Regex("\\| (\\d+) МБ \\|").find(l)?.groupValues?.get(1)?.toInt() }
            check(sizes.max() <= 1_000) { "больше 1 ГБ: ${sizes.max()} МБ" }
            "занято до ${sizes.max()} МБ из 1000; $freed → ${last()}"
        }
    }
}

/** «Серии заранее»: лимитная сеть, «попробовал и закрыл», обрыв посреди загрузки, мало места. */
@RunWith(AndroidJUnit4::class)
class ReportsDisk : ReportsDiskBase() {
    @Test fun disk() {
        val alias = checkNotNull(args.getString("alias")); val ep3 = checkNotNull(args.getString("ep3"))
        home()
        var limited = ""
        item("47.5b", "Лимитная сеть: ничего не качается") {
            // сеть Wi-Fi объявляем лимитной; если эмулятор на проводе — экономия трафика, для приложения то же самое
            sh("cmd netpolicy list wifi-networks").lines().map { it.substringBeforeLast(';').trim() }.filter { it.isNotEmpty() }
                .forEach { sh("cmd netpolicy set metered-network $it true") }
            val metered = sh("dumpsys connectivity").lines().filter { "NetworkAgentInfo{" in it }.none { "NOT_METERED" in it }
            if (!metered) sh("cmd netpolicy set restrict-background true")
            limited = if (metered) "лимитная сеть" else "экономия трафика"
            play(alias, ep3, 60, "серия")
            await(6 * 60_000L, "загрузчик должен был проснуться") { it.startsWith("ждём: выключено или лимитная") }
            SystemClock.sleep(5 * 60_000L + 30_000)
            val loads = traces().filter { it.startsWith("загрузка") }
            check(loads.isEmpty()) { "качал: ${loads.take(3)}" }
            "$limited, больше 5 минут просмотра; ${last()}"
        }
        item("47.5a", "«Попробовал и закрыл» — на диске ничего не остаётся") {
            sh("cmd netpolicy set restrict-background false")
            sh("cmd netpolicy list wifi-networks").lines().map { it.substringBeforeLast(';').trim() }.filter { it.isNotEmpty() }
                .forEach { sh("cmd netpolicy set metered-network $it false") }
            val got = await(60_000, "загрузка после снятия лимита") { it.startsWith("загрузка") && have(it, alias, "3") > 2 }
            fun gone() = traces().lastOrNull { it.startsWith("ушли из плеера") }
            check(gone() == null) { "уже ушли из плеера: ${gone()}" }
            for (n in 1..3) { if (has(By.desc("В коллекцию")) || has(Section.Home.ready)) break; tap(back, 1_500) }
            val until = SystemClock.elapsedRealtime() + 15_000
            while (gone() == null && SystemClock.elapsedRealtime() < until) SystemClock.sleep(500)
            val left = checkNotNull(gone()) { "уборки не было: ${last()}" }
            check(left.endsWith("| 0 МБ |") || left.contains("| 0 МБ | ") || left.trimEnd().endsWith("0 МБ |")) { "осталось: $left" }
            check(alias !in left) { "осталось: $left" }
            "$got → $left"
        }
        item("47.7", "Процесс убит посреди загрузки: после запуска кеш цел, серия играет") {
            host("speed 20")
            play(alias, ep3, 200, "серия")
            val cut = await(7 * 60_000L, "загрузка") { it.startsWith("загрузка") && have(it, alias, "3") > 4 }
            stop()
            home()
            val t = storage("47.7-storage")
            check(t.any { "эп. " in it }) { "скачанное пропало: $t" }
            play(alias, ep3, 200, "серия после обрыва")
            val p = position(); val q = awaitProgress(p + 15, 60_000)
            check(have(last(), alias, "3") >= have(cut, alias, "3")) { "кеш пропал: $cut → ${last()}" }
            "обрыв на: $cut; после запуска: ${t.filter { "эп. " in it || "Загружено" in it }}; играет $p → $q с"
        }
        item("47.6a", "Диск заполнился во время загрузки: она останавливается, видео идёт") {
            play(alias, ep3, 200, "серия")
            await(7 * 60_000L, "загрузка") { it.startsWith("загрузка") }
            val was = freeMb()
            fill(left = 700)
            val now = freeMb()
            check(now < 1_100) { "диск не заполнился: было $was МБ, стало $now МБ" }
            val stopped = await(120_000, "остановка загрузки") { it.startsWith("ждём: ") }
            val a = position(); val t0 = SystemClock.elapsedRealtime()
            SystemClock.sleep(75_000)
            val b = position(); val wall = (SystemClock.elapsedRealtime() - t0) / 1000
            check(b - a >= wall - 6) { "видео вставало: за $wall с прошло ${b - a} с" }
            val after = traces().takeLastWhile { !it.startsWith("ждём: ") }.filter { it.startsWith("загрузка") }
            check(after.isEmpty()) { "продолжает качать: ${after.take(2)}" }
            "свободно $was → $now МБ; $stopped; видео за $wall с прошло ${b - a} с"
        }
        item("47.6b", "Мало места: функция выключена с пояснением, место появилось — включается") {
            host("speed 0")
            home()
            settings(8); SystemClock.sleep(2_000)
            shot("47.6b-low")
            check(has(By.text("Серии заранее недоступны"))) { "нет пояснения: ${texts().take(15)}" }
            val why = texts().firstOrNull { "На диске свободно" in it }
            release()
            toRow("Проверить снова"); tap(ok, 2_500)
            check(!has(By.text("Серии заранее недоступны"))) { "место есть, а пояснение висит: ${texts().take(12)}" }
            // диск был полон, и система могла стереть кеш: стёртая серия не остаётся в списке
            check(texts().none { "загружено 0%" in it }) { "в списке серия, от которой ничего не осталось: ${texts().filter { "загружено" in it }}" }
            "$why → после освобождения: ${focusOnScreen("после «Проверить снова»")}"
        }
        item("51.1", "На диске нет места совсем: приложение открывается, серия играет") {
            // система, увидев полный диск, стирает кеши приложений — перед каждым шагом занимаем и это место
            var n = 0
            val rest = mutableListOf<String>()
            fun full(): Long {
                fill(left = 0)
                rest += "/data/local/tmp/reports-rest-${n++}"
                sh("dd if=/dev/zero of=${rest.last()} bs=4096")
                return freeMb()
            }
            fun crashes() = sh("logcat -d -b crash").lines().filter { "Process: $PACKAGE," in it }.size
            val before = crashes()
            try {
                stop()
                val a = full()
                home()
                check(crashes() == before) { "падение при запуске: ${sh("logcat -d -b crash").lines().takeLast(12)}" }
                val b = full()
                play(alias, ep3, 60, "серия")
                val p = position(); val q = awaitProgress(p + 10, 60_000)
                check(crashes() == before) { "падение в плеере: ${sh("logcat -d -b crash").lines().takeLast(12)}" }
                rest.forEach { sh("rm -f $it") }; release()
                home()
                check(crashes() == before) { "падение, когда место появилось: ${sh("logcat -d -b crash").lines().takeLast(12)}" }
                "свободно $a и $b МБ; серия $p → $q с; место появилось — главная открылась"
            } finally {
                rest.forEach { sh("rm -f $it") }
            }
        }
        release()
    }
}

/** Недоступное зеркало и медленный интернет. */
@RunWith(AndroidJUnit4::class)
class ReportsNetwork : ReportsDiskBase() {
    @Test fun network() {
        val alias = checkNotNull(args.getString("alias")); val ep3 = checkNotNull(args.getString("ep3"))
        val dead = "aniliberty.top"
        item("47.1", "Зеркало не отвечает — приложение само переходит на другое") {
            host("block $dead")
            offline(); online() // адреса, которые система уже запомнила
            val ping = sh("ping -c 1 -W 2 $dead").lines().firstOrNull().orEmpty()
            check("127.0.0.1" in ping) { "адрес доступен: $ping" }
            val t = SystemClock.elapsedRealtime()
            // не открылась — адрес всё равно возвращаем: следующий пункт не про него
            runCatching { home() }.onFailure { runCatching { host("unblock") }; throw it }
            val ms = SystemClock.elapsedRealtime() - t
            check(!has(By.textContains("Нет соединения"))) { "плашка «Нет соединения»" }
            settings(7); SystemClock.sleep(1_000)
            val now = texts().firstOrNull { "Сейчас работаем через" in it }
            check(now != null && dead !in now) { "$now: ${texts().take(12)}" }
            toRow("Проверить соединение"); tap(ok, 12_000)
            shot("47.1-check")
            val rows = texts().dropWhile { !it.equals("Проверка", ignoreCase = true) }.take(12)
            check("Не отвечает" in rows) { "проверка не заметила: $rows" }
            host("unblock")
            "главная за ${ms / 1000} с; $now; $rows"
        }
        item("57.1", "Интернет есть, а сайт не отвечает: так и написано, ожил — всё открывается само") {
            home(); stop()
            try {
                // свежая главная (до 10 минут) сайт не спрашивает: сначала плашка без интернета, потом он вернулся
                offline(); start()
                need(By.textContains("Нет соединения"), "плашка без интернета", 60_000)
                host("block aniliberty.top"); host("block anilibria.top")
                online()
                need(By.textContains("Сайт не отвечает"), "плашка на главной", 90_000)
                shot("57.1-home")
                check(!has(By.textContains("Нет соединения"))) { "две плашки: ${texts().take(12)}" }
                link("anilibertytv://release/tsuki-ga-michibiku-isekai-douchuu")
                need(By.textContains("Интернет есть, но сайт AniLiberty"), "ошибка на странице аниме", 90_000)
                shot("57.1-error")
                check("Повторить" in focusWords()) { "фокус: ${focusWords()}" }
                host("unblock")
                // сеть не трогаем и ничего не нажимаем: система ещё помнит прежний адрес, а попытки всё реже
                val t = SystemClock.elapsedRealtime()
                need(By.desc("В коллекцию"), "страница аниме сама", 400_000)
                shot("57.1-back")
                "страница открылась сама через ${(SystemClock.elapsedRealtime() - t) / 1000} с, фокус: ${focusOnScreen("после ошибки").take(40)}"
            } finally { host("unblock") }
        }
        item("58.1", "Серию включили со страницы аниме: она качается один раз") {
            host("unblock"); home()
            // «Серии заранее» молчат (экономия трафика): качает только плеер
            sh("cmd netpolicy set restrict-background true")
            fun watch(): Pair<Double, Int> {
                SystemClock.sleep(50_000)
                val a = position(); val app = appBytes(); val device = deviceBytes()
                val rate = speed(110_000)
                val mine = appBytes()?.let { b -> app?.let { b - it } }
                log("58.1 | с $a с: приложение ${mine?.div(1_000_000)} МБ, всё устройство ${(deviceBytes() - device) / 1_000_000} МБ")
                // эмулятор в это время может обновлять свои приложения: считаем только наше
                return (mine?.let { it * 8 / 1000.0 / 110_000 } ?: rate) to position() - a
            }
            try {
            // со страницы — и то же место той же серии по ссылке: от сцены к сцене битрейт меняется в полтора раза
            play(alias, ep3, 200, "серия")
            SystemClock.sleep(20_000)
            stop()
            link("anilibertytv://release/$alias")
            need(By.textStartsWith("Продолжить"), "кнопка «Продолжить»", 60_000)
            SystemClock.sleep(3_000)
            check("Продолжить" in focusWords()) { "фокус: ${focusWords()}" }
            tap(ok, 3_000)
            val at = awaitProgress(-3, 60_000)
            val page = watch()
            play(alias, ep3, at, "серия")
            val direct = watch()
            val text = "с $at с: со страницы %.1f Мбит/с (${page.second} с серии), по ссылке %.1f Мбит/с (${direct.second} с)".format(page.first, direct.first)
            check(direct.second > 90 && page.second > 90) { "серия стояла: $text" }
            check(page.first < direct.first * 1.4) { "лишнее: $text" }
            text
            } finally { sh("cmd netpolicy set restrict-background false") }
        }
        item("47.3", "Медленный интернет: загрузка не мешает текущей серии") {
            host("unblock"); offline(); online()
            host("speed 5")
            home()
            play(alias, ep3, 100, "серия")
            fun stall(ms: Long): Triple<Int, Long, Double> {
                val a = position(); val t = SystemClock.elapsedRealtime()
                val rate = speed(ms)
                val b = position(); val wall = (SystemClock.elapsedRealtime() - t) / 1000
                return Triple((wall - (b - a)).toInt().coerceAtLeast(0), wall, rate)
            }
            SystemClock.sleep(20_000)
            // первые 5 минут загрузчик молчит — это образец; потом он работает рядом с плеером
            val alone = stall(4 * 60_000L)
            shot("47.3-player")
            val began = await(4 * 60_000L, "загрузчик") { true }
            val both = stall(5 * 60_000L)
            val text = "без загрузки: паузы ${alone.first} с из ${alone.second}, %.1f Мбит/с; вместе с ней: ${both.first} с из ${both.second}, %.1f Мбит/с; $began → ${last()}".format(alone.third, both.third)
            check(alone.third < 8 && both.third < 8) { "интернет не замедлился: $text" }
            // замеры разной длины: сравниваем паузы за минуту. Полторы секунды — разброс самого эмулятора
            fun perMinute(x: Triple<Int, Long, Double>) = x.first * 60.0 / x.second.coerceAtLeast(1)
            check(perMinute(both) <= perMinute(alone) + 1.5) { "загрузка мешает: $text" }
            text
        }
        runCatching { host("speed 0") }
    }
}

/**
 * «Пропустить опенинг / эндинг» над настоящим видео: что на экране под красной полоской. Пиксели — в журнале,
 * снизу вверх от края кнопки; кнопка белая (в фокусе) и чёрная (фокус ушёл в меню).
 */
@RunWith(AndroidJUnit4::class)
class ReportsSkip : ReportsVideo() {
    /**
     * Сверху, снизу и над полоской — ни одной чужой строки: кнопка, полоска и сразу кадр. Черта у края кнопки шла бы
     * по всей её ширине, поэтому строку у края сравниваем со следующей за ней по середине отличий (медиане): линии
     * рисунка в самом аниме медиану не сдвигают.
     */
    private fun edges(id: String, words: String, needLine: Boolean): String {
        val box = checkNotNull(device.findObject(By.textContains(words))) { "кнопки нет" }.visibleBounds
        val px = checkNotNull(InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot()) { "нет снимка" }.copy(Bitmap.Config.ARGB_8888, false)
        val d = box.height() / 26f
        fun rgb(x: Int, y: Int) = px.getPixel(x, y).let { Triple(it shr 16 and 255, it shr 8 and 255, it and 255) }
        fun line(c: Triple<Int, Int, Int>) = c.first > 225 && c.second in 30..80 && c.third in 30..80
        fun far(a: Triple<Int, Int, Int>, b: Triple<Int, Int, Int>) = maxOf(kotlin.math.abs(a.first - b.first), kotlin.math.abs(a.second - b.second), kotlin.math.abs(a.third - b.third))
        // от значка до конца слов: скруглённых углов здесь нет
        val xs = ((box.left - 44 * d).toInt()..box.right).toList()
        val x = xs.first()
        val plate = rgb(x, box.top)
        fun isPlate(c: Triple<Int, Int, Int>) = far(c, plate) <= 2
        check(isPlate(Triple(255, 255, 255)) || isPlate(Triple(32, 32, 32))) { "кнопка ещё меняет цвет: $plate" }
        var top = box.top; while (top > 4 && isPlate(rgb(x, top - 1))) top--
        var end = box.bottom; while (end < px.height - 6 && isPlate(rgb(x, end + 1))) end++
        val seam = end
        val red = line(rgb(x, end + 1)); if (red) while (end < px.height - 6 && line(rgb(x, end + 1))) end++
        if (needLine) check(red) { "полоски нет, под кнопкой ${(1..4).map { rgb(x, end + it) }}" }
        fun median(a: Int, b: Int) = xs.map { far(rgb(it, a), rgb(it, b)) }.sorted()[xs.size / 2]
        val above = median(top - 1, top - 2); val below = median(end + 1, end + 2)
        val text = "${if (plate.first > 128) "белая" else "чёрная"}, строки $top–$end, ${if (red) "полоска с ${seam + 1}" else "без полоски"}; " +
            "отличие строки у края: сверху $above, снизу $below; над кнопкой ${(1..3).map { rgb(x, top - it) }}, под ней ${(1..3).map { rgb(x, end + it) }}"
        if (above > 16 || below > 16) { shot("$id-bad"); error("ЧЕРТА: $text") }
        shot(id)
        return text
    }

    private fun both(id: String, words: String): String {
        need(By.textContains(words), "кнопка", 60_000)
        // полоска идёт вместе с видео: пока оно грузится, до столбцов у значка она не доходит
        val until = SystemClock.elapsedRealtime() + 20_000
        val tries = mutableListOf<String>()
        var white: String? = null
        while (white == null) {
            white = runCatching { edges("$id-white", words, needLine = true) }.getOrElse {
                tries += it.message.orEmpty()
                check("ЧЕРТА" !in it.message.orEmpty() && SystemClock.elapsedRealtime() < until) { tries.distinct().joinToString(" / ") }
                null
            }
        }
        tap(down, 900)
        // отсчёт мог кончиться, пока открывалось меню: тогда кнопка в нём без полоски, края проверяем те же
        return "$white || ${edges("$id-black", words, needLine = false)}" + if (tries.isEmpty()) "" else " || раньше: ${tries.distinct().joinToString(" / ")}"
    }

    @Test fun underTheLine() {
        val alias = checkNotNull(args.getString("alias")); val ep3 = checkNotNull(args.getString("ep3")); val op3 = checkNotNull(args.getString("op3")).toInt()
        home()
        for (n in 1..3) item("70.$n", "Опенинг: сверху, снизу и над полоской нет черт") {
            stop(); link("anilibertytv://release/$alias?episode=$ep3&t=${op3 - 12 + (n - 1) * 25}")
            both("70.$n", "Пропустить опенинг")
        }
        for (n in 1..2) item("71.$n", "Эндинг: сверху, снизу и над полоской нет черт") {
            stop(); link("anilibertytv://release/arknights-rise-from-ember?episode=9fb47b60-fb9f-468c-81c7-7c162d370b46&t=${985 + (n - 1) * 30}")
            both("71.$n", "Пропустить эндинг")
        }
    }
}

/** Запись экрана, разобранная по кадрам: главная при запуске с карточки ТВ и чёрная вспышка кнопки «Пропустить». */
@RunWith(AndroidJUnit4::class)
class ReportsFlash : ReportsVideo() {
    /** Кадры записи, пока идёт [during]. */
    private fun record(sec: Int, during: () -> Unit): List<Bitmap> {
        val file = "/sdcard/Download/flash.mp4"
        val rec = Thread { sh("screenrecord --size 1280x720 --time-limit $sec $file") }.apply { start() }
        SystemClock.sleep(1_500)
        during()
        rec.join((sec + 10) * 1_000L)
        SystemClock.sleep(1_000)
        val r = android.media.MediaMetadataRetriever()
        InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommand("cat $file").use { fd ->
            val copy = java.io.File(InstrumentationRegistry.getInstrumentation().targetContext.cacheDir, "flash.mp4")
            android.os.ParcelFileDescriptor.AutoCloseInputStream(fd).use { i -> copy.outputStream().use { i.copyTo(it) } }
            r.setDataSource(copy.path)
        }
        val n = r.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_VIDEO_FRAME_COUNT)!!.toInt()
        // уменьшенные: сотня полных кадров не поместится в память
        return (0 until n).mapNotNull { i -> r.getFrameAtIndex(i)?.let { b -> Bitmap.createScaledBitmap(b, 640, 360, false).also { if (it !== b) b.recycle() } } }.also { r.release() }
    }

    private fun Bitmap.rgb(x: Int, y: Int) = getPixel(x, y).let { Triple(it shr 16 and 255, it shr 8 and 255, it and 255) }

    /** Красный значок вверху бокового меню. */
    private fun railSeen(b: Bitmap): Boolean = (13..34 step 3).count { x -> b.rgb(x, 21).let { it.first > 170 && it.second < 90 && it.third < 90 } } >= 5

    @Test fun flashes() {
        val alias = checkNotNull(args.getString("alias")); val ep3 = checkNotNull(args.getString("ep3")); val op3 = checkNotNull(args.getString("op3")).toInt()
        home()
        item("72.0", "Значок меню на записи находится") {
            val frames = record(6) { stop(); scope.startActivityAndWait() }
            check(frames.any(::railSeen)) { "на главной значок не найден: ${frames.last().rgb(22, 21)}" }
            "кадров ${frames.size}, с меню ${frames.count(::railSeen)}"
        }
        for (n in 1..3) item("72.$n", "Приложение закрыто, серия с карточки ТВ: главная не мелькает") {
            stop(); SystemClock.sleep(800)
            val frames = record(12) { link("anilibertytv://release/$alias?episode=$ep3&t=${300 + n * 60}&src=tvhome") }
            shot("72.$n")
            val bad = frames.indices.filter { railSeen(frames[it]) }
            check(bad.isEmpty()) { "меню в кадрах $bad из ${frames.size}" }
            "кадров ${frames.size}"
        }
        for (n in 1..3) item("73.$n", "«Пропустить опенинг» появляется сразу белой") {
            // запись замедляет эмулятор: сперва дожидаемся, пока серия пойдёт, и только потом записываем
            stop(); link("anilibertytv://release/$alias?episode=$ep3&t=${op3 - 20}")
            val until = SystemClock.elapsedRealtime() + 60_000
            while ("PLAYING" !in player()) { check(SystemClock.elapsedRealtime() < until) { "серия не пошла: ${player()}" }; SystemClock.sleep(300) }
            SystemClock.sleep(9_000)
            var at: android.graphics.Rect? = null
            val frames = record(40) { val skip = By.textContains("Пропустить опенинг"); need(skip, "кнопка", 36_000); at = device.findObject(skip)?.visibleBounds }
            val r = checkNotNull(at) { "место кнопки не узнали" }
            // точки внутри кнопки сразу справа от слов: белая кнопка — все белые, чёрная — все одинаково тёмные
            val k = 640f / device.displayWidth
            val points = listOf(8 to -8, 8 to 8, 14 to 0).map { (dx, dy) -> ((r.right + dx) * k).toInt() to ((r.centerY() + dy) * k).toInt() }
            val what = frames.map { f ->
                val c = points.map { (x, y) -> f.rgb(x, y) }
                when {
                    c.all { it.first > 225 && it.second > 225 && it.third > 225 } -> 'Б'
                    c.all { p -> listOf(p.first, p.second, p.third).all { it in 16..66 } && maxOf(p.first, p.second, p.third) - minOf(p.first, p.second, p.third) < 14 } -> 'ч'
                    else -> '.'
                }
            }.joinToString("")
            // место кнопки кадр за кадром: 8 до появления и 4 после
            val from = (what.indexOf("ББББ").takeIf { it >= 0 } ?: (frames.size / 2)).minus(8).coerceAtLeast(0)
            val sheet = Bitmap.createBitmap(960, 360, Bitmap.Config.ARGB_8888)
            for (i in 0 until 12) frames.getOrNull(from + i)?.let { f ->
                android.graphics.Canvas(sheet).drawBitmap(f, android.graphics.Rect(400, 270, 640, 360), android.graphics.Rect(i % 4 * 240, i / 4 * 120, i % 4 * 240 + 236, i / 4 * 120 + 88), null)
            }
            val png = java.io.File(InstrumentationRegistry.getInstrumentation().targetContext.externalCacheDir, "sheet.png")
            png.outputStream().use { sheet.compress(Bitmap.CompressFormat.PNG, 100, it) }
            sh("cp ${png.path} $shots/73.$n-frames.png")
            val first = what.indexOf("ББББ")
            check(first >= 0) { "кнопка на записи не найдена (слова $r, точки $points): $what" }
            check('ч' !in what.substring(maxOf(0, first - 12), first)) { "чёрная перед белой: $what" }
            what
        }
    }
}

/** Новое в 0.8.18: серии без кадров, «Пропустить опенинг», «Мне повезёт», счётчик кадров, журнал. */
@RunWith(AndroidJUnit4::class)
class ReportsFresh : ReportsVideo() {
    @Test fun newThings() {
        val alias = checkNotNull(args.getString("alias")); val ep3 = checkNotNull(args.getString("ep3"))
        val op3 = checkNotNull(args.getString("op3")).toInt()
        home()
        item("50.1", "Плеер → «Эпизоды»: у серий без кадра — постер с номером") {
            play("tsuki-ga-michibiku-isekai-douchuu", "95db6919-789e-11ec-ae92-0242ac120002", 200, "серия без кадра")
            toControl("Эпизоды", left); tap(ok, 4_000)
            val t = texts()
            shot("50.1-panel")
            check(listOf("2", "3").all { it in t }) { "нет номеров на плитках: ${t.take(20)}" }
            tap(down, 700); tap(down, 1_500); shot("50.1-panel-down")
            t.filter { it.length <= 2 }.joinToString()
        }
        item("50.2", "«Пропустить опенинг» сама исчезает через 8 с, меню показывает её снова") {
            stop()
            link("anilibertytv://release/$alias?episode=$ep3&t=${op3 - 12}")
            val skip = By.textContains("Пропустить опенинг")
            need(skip, "кнопка", 60_000)
            val from = SystemClock.elapsedRealtime()
            check("Пропустить опенинг" in focusWords()) { "фокус: ${focusWords()}" }
            shot("50.2-button")
            while (has(skip)) { check(SystemClock.elapsedRealtime() - from < 20_000) { "кнопка не исчезла за 20 с" }; SystemClock.sleep(200) }
            val ms = SystemClock.elapsedRealtime() - from
            shot("50.2-gone")
            check(ms in 4_000..14_000) { "была ${ms / 1000} с" }
            // меню само скрывается через 5 с, а вопрос к экрану на эмуляторе бывает долгим: «кнопки нет»
            // засчитываем, только если меню видно и до вопроса о кнопке, и после него
            var without = 0; var seen = false
            for (n in 1..4) {
                showControls()
                if (has(skip)) { seen = true; break }
                if (has(controls)) { without++; shot("50.2-menu-without-$n"); if (without > 1) break }
            }
            shot("50.2-menu-now")
            check(seen && without < 2) { "меню открыто, а кнопки нет ($without раза): ${texts().take(12)}" }
            shot("50.2-menu")
            val at = position()
            check(at in op3..op3 + 88) { "опенинг не идёт: $at с" }
            SystemClock.sleep(6_000)
            check(!has(controls) && !has(skip)) { "меню скрылось, а кнопка осталась" }
            "была ${ms / 1000} с; опенинг идёт дальше, $at с"
        }
        // Arknights: Rise from Ember — у 7-й титры до конца (1332–1420), у 8-й после них (993–1082) ещё шесть минут
        val ark = "arknights-rise-from-ember"; val ark8 = "9fb47b60-fb9f-468c-81c7-7c162d370b46"
        item("55.1", "Следующая серия включилась сама — у прежней ✓") {
            play(ark, "9fa592e9-0f38-4bbf-aa63-3a0edb68d8b5", 1320, "серия")
            need(By.textContains("Далее"), "карточка на титрах", 40_000)
            shot("55.1-card")
            val until = SystemClock.elapsedRealtime() + 60_000
            while (true) {
                if (runCatching { showControls(); has(By.textContains("Эпизод 8")) }.getOrDefault(false)) break
                check(SystemClock.elapsedRealtime() < until) { "8-я не включилась: ${texts().take(12)}" }
            }
            toControl("Эпизоды", left); tap(ok, 4_000)
            shot("55.1-panel")
            check(has(By.desc("Просмотрено"))) { "у 7-й нет ✓: ${texts().take(20)}" }
            "7-я досмотрена до титров, играет 8-я, у 7-й ✓"
        }
        item("55.2", "Сцена после титров не пропускается") {
            stop()
            link("anilibertytv://release/$ark?episode=$ark8&t=985")
            need(By.textContains("Пропустить эндинг"), "кнопка на титрах", 60_000)
            SystemClock.sleep(1_000)
            shot("55.2-credits")
            check(!has(By.textContains("Далее"))) { "карточка следующей на титрах: ${texts().take(12)}" }
            tap(ok, 3_000)
            val at = awaitProgress(1_070, 40_000)
            check(at in 1_080..1_130) { "после «Пропустить эндинг» — $at с" }
            play(ark, ark8, 1395, "конец серии")
            need(By.textContains("Далее"), "карточка в конце серии", 40_000)
            shot("55.2-end")
            "титры без карточки, пропуск → $at с, карточка — в конце серии"
        }
        item("55.3", "Интернет вернулся, главная обновилась — фокус на той же карточке ряда «Рекомендуемые»") {
            stop(); offline()
            try {
                home()
                var rows = 0
                while ("РЕКОМЕНДУЕМ" !in texts() || rows == 0) { check(++rows < 14) { "ряда «Рекомендуемые» нет: ${texts().take(12)}" }; tap(down, 1_200) }
                tap(right, 600); tap(right, 1_500)
                val was = focusWords()
                online(); SystemClock.sleep(15_000)
                shot("55.3-online")
                check(focusWords() == was) { "был «$was», стал «${focusWords()}»" }
                "ряд ${rows}-й, фокус на «$was»"
            } finally { online() }
        }
        item("51.2", "Серию оставили кнопкой Home и открыли с карточки главного экрана ТВ: прогресс не откатывается") {
            play(alias, ep3, 200, "серия")
            device.pressHome(); SystemClock.sleep(5_000)
            link("anilibertytv://release/$alias?episode=$ep3&t=600&src=tvhome")
            SystemClock.sleep(5_000)
            // место на карточке отстаёт — серия идёт с места, где остановились, а не с карточки
            val from = awaitProgress(195, 60_000)
            check(from in 195..300) { "остановились около 210 с, а серия идёт с $from с" }
            tap(back, 1_500); repeat(30) { tap(right, 150) }
            val at = awaitProgress(from + 250, 60_000)
            // «Назад»: управление гаснет → страница этого аниме → главная приложения
            for (n in 1..3) { if (has(By.desc("В коллекцию"))) break; tap(back, 2_500) }
            need(By.desc("В коллекцию"), "страница аниме после плеера с карточки")
            check(!railIsOpen() && ("Продолжить" in focusWords() || "Смотреть" in focusWords())) { "фокус на странице аниме: ${focusWords()}" }
            shot("51.2-release")
            tap(back, 2_500); need(Section.Home.ready, "главная после страницы аниме", 40_000); shot("51.2-home")
            tap(back, 1_500); check(device.currentPackageName == PACKAGE && has(By.textContains("Выйти"))) { "нет вопроса о выходе: ${texts().take(12)}" }
            tap(back, 1_500)
            check(!player().contains("state=PLAYING")) { "прежний плеер ожил: ${player()}; ${texts().take(12)}" }
            stop()
            link("anilibertytv://release/$alias?episode=$ep3")
            need(By.textStartsWith("Продолжить с "), "вопрос «Продолжить с …»", 60_000)
            val asked = texts().first { it.startsWith("Продолжить с ") }
            val sec = asked.removePrefix("Продолжить с ").trim().split(":").fold(0) { a, p -> a * 60 + p.toInt() }
            check(sec >= at - 10) { "смотрели до $at с, а предлагает «$asked»" }
            "было 200 с, с карточки досмотрели до $at с, предлагает «$asked»"
        }
        item("53.1", "Система закрыла приложение в фоне: плеер возвращается на ту же серию и то же место") {
            play(alias, ep3, 200, "серия")
            toControl("Следующий эпизод", right); tap(ok, 5_000)
            showControls(); check(has(By.textContains("Эпизод 4"))) { "не 4-я серия: ${texts().take(8)}" }
            tap(back, 1_500); repeat(20) { tap(right, 150) }
            val at = awaitProgress(120, 60_000)
            closedBySystem()
            val now = awaitProgress(at - 10, 60_000)
            showControls(); shot("53.1-back")
            // пока снимали экран, управление могло погаснуть
            check((0..2).any { showControls(); has(By.textContains("Эпизод 4")) }) { "не 4-я серия: ${texts().take(12)}" }
            check(now in at - 10..at + 120) { "остановились на $at с, а серия идёт с $now с" }
            "4-я серия: было $at с, вернулись на $now с"
        }
        item("60.1", "Система закрыла приложение, пока смотрели аниме из каталога: «Назад» — на ту же карточку") {
            home(); scope.open(Section.Catalog); tap(right, 1_000)
            // десятый ряд: это уже вторая страница каталога
            repeat(10) { tap(down, 900) }
            tap(right, 1_000); SystemClock.sleep(2_000)
            val card = focusOnScreen("каталог"); val was = focusWords()
            tap(ok, 4_000); need(By.desc("В коллекцию"), "страница аниме")
            closedBySystem()
            need(By.desc("В коллекцию"), "страница аниме после закрытия", 40_000)
            tap(back, 0); need(Section.Catalog.ready, "каталог", 40_000)
            val until = SystemClock.elapsedRealtime() + 20_000
            while (focusWords() != was && SystemClock.elapsedRealtime() < until) SystemClock.sleep(500)
            SystemClock.sleep(1_500); shot("60.1-back")
            check(focusWords() == was) { "был «$was» ($card), стал «${focusWords()}»" }
            focusOnScreen("каталог после закрытия")
            "«$was»"
        }
        item("60.2", "То же на главной: жанры в ряду уже другие, но фокус в том же ряду") {
            home(); repeat(14) { if ("релиз" !in focusWords()) tap(down, 1_200) }
            val was = focusWords()
            check("релиз" in was) { "не дошли до жанров: $was" }
            tap(ok, 4_000); need(By.textContains("релиз"), "жанр")
            closedBySystem()
            tap(back, 8_000); shot("60.2-back")
            focusOnScreen("главная после закрытия")
            check("релиз" in focusWords()) { "был «$was», стал «${focusWords()}»" }
            "«$was» → «${focusWords()}»"
        }
        item("52.1", "«Все эпизоды»: посмотрели серию из нижнего ряда и вернулись — фокус на ней же") {
            stop(); link("anilibertytv://release/tsuki-ga-michibiku-isekai-douchuu")
            need(By.desc("В коллекцию"), "страница аниме"); SystemClock.sleep(2_000)
            need(By.desc("Эпизоды"), "кнопка со списком серий", 10_000)
            check(goTo(device.findObject(By.desc("Эпизоды")).visibleBounds)) { "не дошли до «Эпизоды», фокус: ${focusWords()}" }
            tap(ok, 2_500)
            need(By.text("Сначала первые"), "список серий", 20_000)
            repeat(6) { tap(down, 700) }
            fun episode() = Regex("Эпизод \\d+").find(focusWords())?.value
            focusOnScreen("список серий")
            val chosen = checkNotNull(episode()) { "фокус не на серии: ${focusWords()}" }
            check(chosen !in listOf("Эпизод 1", "Эпизод 2", "Эпизод 3", "Эпизод 4")) { "ниже первого ряда не ушли: $chosen" }
            tap(ok, 5_000)
            awaitProgress(0, 60_000)
            for (n in 1..4) { tap(back, 2_500); if (!player().contains("state=PLAYING") && episode() != null) break }
            // список серий при этом собирается заново
            closedBySystem()
            shot("52.1-back")
            focusOnScreen("список серий после плеера")
            check(episode() == chosen) { "смотрели «$chosen», а фокус: ${focusWords()}" }
            "$chosen → плеер → $chosen"
        }
        item("52.2", "Два OK подряд по карточке — аниме открыто один раз, «Назад» сразу в каталог") {
            home(); scope.open(Section.Catalog); tap(right, 1_000); repeat(2) { tap(right) }
            val card = focusWords()
            val delays = listOf(30L, 80L, 150L, 250L, 400L)
            for (ms in delays) {
                tap(ok, ms); tap(ok, 4_000)
                // второе OK могло прийтись уже на «Смотреть» открытой страницы — тогда сначала выходим из плеера
                // (первый «Назад» там бывает прячет панель или вопрос «Продолжить с …»)
                for (n in 1..5) { if (has(By.desc("В коллекцию"))) break; tap(back, 2_500) }
                need(By.desc("В коллекцию"), "страница аниме, $ms мс")
                tap(back, 3_500)
                check(has(Section.Catalog.ready)) { "$ms мс: после одного «Назад» не каталог: ${texts().take(8)}" }
                check(focusWords() == card) { "$ms мс: фокус ${focusWords()}, был $card" }
            }
            "${delays.size} раз, задержки 30–400 мс, фокус на «$card»"
        }
        item("50.3", "«Мне повезёт» → «Назад» → «Мне повезёт» быстро: каждый раз другое аниме") {
            home(); scope.open(Section.Catalog); SystemClock.sleep(1_500)
            repeat(12) { if ("Мне повезёт" !in focusWords()) tap(up, 250) }
            check("Мне повезёт" in focusWords()) { "фокус: ${focusWords()}" }
            val seen = mutableListOf<String>()
            repeat(8) { n ->
                tap(ok, 0)
                need(By.desc("В коллекцию"), "аниме ${n + 1}", 20_000)
                seen += texts().filter { it.length > 3 }.take(9).joinToString(" / ") // теги, название и под ним: одних тегов мало, год и сезон совпадают
                tap(back, 0); need(Section.Catalog.ready, "каталог ${n + 1}")
                val until = SystemClock.elapsedRealtime() + 5_000
                while ("Мне повезёт" !in focusWords() && SystemClock.elapsedRealtime() < until) SystemClock.sleep(100)
                check("Мне повезёт" in focusWords()) { "после «Назад» фокус: ${focusWords()}" }
            }
            check(seen.distinct().size == seen.size) { "повтор: $seen" }
            seen.joinToString("; ") { it.take(90) }
        }
        item("50.5", "Журнал ошибок: без интернета — пусто, технические записи не видны") {
            home(); offline()
            try {
                // разделы без сети показывают ошибку, а не содержимое: [Section.ready] не дождаться
                runCatching { scope.open(Section.Catalog) }; shot("50.5-offline")
                runCatching { scope.open(Section.Genres) }
            } finally { online() }
            // раздел без сети не открылся до конца, и счёт пунктов меню сбился: начинаем с главной
            SystemClock.sleep(3_000); home()
            settings(9); toRow("Журнал ошибок")
            val row = focusWords()
            tap(ok, 1_500); shot("50.5-journal")
            val t = texts()
            check(has(By.text("Ошибок нет"))) { "в журнале: ${t.takeLast(12)}" }
            tap(back, 1_000)
            row
        }
        item("50.4", "Счётчик кадров: герцы экрана, кадры аниме и остальное") {
            home(); settings(9); tap(up, 500)
            repeat(7) { tap(ok, 250) }
            SystemClock.sleep(4_000)
            val screen = texts().filter { "Гц" in it || "Память " in it || "рывков" in it }
            shot("50.4-settings")
            check(screen.any { Regex("Экран \\d+×\\d+ · [\\d,]+ Гц").containsMatchIn(it) } && screen.any { "свободно" in it }) { "$screen; ${texts().take(12)}" }
            link("anilibertytv://release/$alias?episode=$ep3&t=300")
            val until = SystemClock.elapsedRealtime() + 60_000
            fun video() = texts().filter { it.startsWith("Аниме ") || "потеряно кадров" in it }
            while (video().none { "к/с ·" in it } && SystemClock.elapsedRealtime() < until) SystemClock.sleep(1_000)
            val v = video()
            shot("50.4-player")
            check(v.any { Regex("Аниме \\d+×\\d+ · [\\d,]+ к/с").containsMatchIn(it) } && v.any { "буфер" in it }) { "$v; ${texts().take(12)}" }
            (screen + v).joinToString(" | ")
        }
    }
}

/**
 * Какие частоты кадров бывают у серий AniLiberty: список серий кладёт .github/scripts/fps_titles.py, частоту
 * показывает счётчик кадров в плеере. Не проверка, а замер: проходит, если измерилось большинство.
 */
@RunWith(AndroidJUnit4::class)
class ReportsFps : ReportsVideo() {
    @Test fun rates() {
        val list = sh("cat /data/local/tmp/fps.txt").lines().map { it.trim().split("|") }.filter { it.size == 3 }
        home(); settings(9); tap(up, 500)
        repeat(7) { tap(ok, 250) }
        val got = mutableListOf<String>()
        item("fps", "Частота кадров у ${list.size} серий") {
            for ((alias, episode, duration) in list) {
                // через главный экран: плеер каждый раз новый, прежняя частота не примешается
                device.pressHome(); SystemClock.sleep(1_200)
                val at = (duration.toInt() / 3).coerceAtMost(400)
                link("anilibertytv://release/$alias?episode=$episode&t=$at")
                val until = SystemClock.elapsedRealtime() + 40_000
                var line: String? = null
                while (line == null && SystemClock.elapsedRealtime() < until) {
                    SystemClock.sleep(1_000)
                    if (device.currentPackageName != PACKAGE) launcherTips()
                    line = texts().firstOrNull { it.startsWith("Аниме ") && Regex("[\\d,]+ к/с").containsMatchIn(it) }
                }
                log("FPS | $alias | ${line ?: "не измерилась: ${texts().filter { "Аниме" in it || "Экран" in it || "ошибк" in it.lowercase() }.take(3)}"}")
                line?.let { got += Regex("[\\d,]+ к/с").find(it)!!.value }
            }
            check(got.size * 2 > list.size) { "измерилось ${got.size} из ${list.size}" }
            got.groupingBy { it }.eachCount().toString()
        }
    }
}

/**
 * «Частота экрана как у видео» → «Всегда» с сериями разной частоты. Телевизор — ненастоящий (ImitatedTv): у
 * эмулятора один режим. Серии, замер их частоты и сворачивание приложения — настоящие.
 */
@RunWith(AndroidJUnit4::class)
class ReportsRates : ReportsVideo() {
    /** Как телевизор менял режим с прошлого вопроса. */
    private var seen = 0
    private fun changes(): List<String> {
        val all = sh("logcat -d -v raw -s AppLog:I").lines().filter { it.startsWith("tv: ") }.map { it.removePrefix("tv: ").trim() }
        return all.drop(seen).also { seen = all.size }
    }

    private fun measured(): String {
        val until = SystemClock.elapsedRealtime() + 60_000
        while (SystemClock.elapsedRealtime() < until) {
            SystemClock.sleep(1_000)
            texts().firstNotNullOfOrNull { t -> t.takeIf { it.startsWith("Аниме ") }?.let { Regex("[\\d,]+ к/с").find(it)?.value } }?.let { return it }
        }
        error("частота не измерилась: ${texts().take(12)}; ${player()}")
    }

    /** Открыть серию (плеер — новый), дождаться замера; ответ — «частота: что сделал экран». */
    private fun open(alias: String, episode: String, fps: String, screen: List<String>, leaveFirst: Boolean = true): String {
        if (leaveFirst) { repeat(2) { tap(back, 1_500) }; check(changes().isEmpty()) { "вышли из плеера — экран переключился" } }
        link("anilibertytv://release/$alias?episode=$episode&t=400")
        SystemClock.sleep(4_000)
        val got = measured()
        // экран переключился — серия должна пойти дальше сама
        SystemClock.sleep(5_000)
        val did = changes()
        check(got == "$fps к/с") { "у серии $got, ждали $fps" }
        check(did == screen) { "$got: экран переключался $did, ждали $screen" }
        awaitProgress(position(), 30_000)
        return "$got: ${did.ifEmpty { listOf("не менялся") }.joinToString(" → ")}"
    }

    @Test fun rates() {
        val uhd = "3840×2160"
        sh("settings put global aniliberty_modes 3840x2160@60,3840x2160@59.94,3840x2160@50,3840x2160@25,3840x2160@24,3840x2160@23.976,1920x1080@60")
        home()
        settings(9); tap(up, 500); repeat(7) { tap(ok, 250) }
        item("59.1", "Включили «Всегда» — экран сразу на частоте аниме, при выходе — прежний, при входе — снова") {
            changes()
            settings(2); toRow("Частота экрана как у видео"); tap(ok, 1_500); shot("59.1-options"); tap(down, 600); tap(ok, 4_000)
            val on = changes()
            device.pressHome(); SystemClock.sleep(4_000)
            val off = changes()
            start(); SystemClock.sleep(6_000)
            val again = changes()
            check(on == listOf("$uhd 23.976 Гц") && off == listOf("$uhd 60 Гц") && again == on) { "включили $on, вышли $off, вошли $again" }
            "$on, $off, $again"
        }
        item("59.2", "Обычное аниме, следующая серия, смена качества, выход из плеера — экран не меняется") {
            val a = open("romelia-senki", "a3059470-3701-4fda-8775-10874faf7fdd", "23,976", emptyList(), leaveFirst = false)
            toControl("Следующий эпизод", right); tap(ok, 6_000)
            val b = measured(); SystemClock.sleep(4_000)
            check(b == "23,976 к/с") { "у 4-й серии $b" }
            toControl(Regex("\\d{3,4}p|Авто"), right); tap(ok, 1_200); tap(down, 500); tap(ok, 8_000)
            repeat(2) { tap(back, 2_000) }
            val did = changes()
            check(did.isEmpty()) { "экран переключался: $did" }
            "$a; 4-я серия $b"
        }
        item("59.3", "24 к/с: экран на 24 Гц, следующая серия — без мигания, после плеера осталось 24") {
            val a = open("lookism", "657cd97f-8ab8-43b0-ae98-a2fa0946d20e", "24", listOf("$uhd 24 Гц"))
            toControl("Следующий эпизод", right); tap(ok, 6_000)
            val b = measured(); SystemClock.sleep(4_000)
            repeat(2) { tap(back, 2_000) }; SystemClock.sleep(3_000)
            val did = changes()
            check(b == "24 к/с" && did.isEmpty()) { "2-я серия $b, экран: $did" }
            "$a; 2-я серия $b"
        }
        item("59.4", "Свернули плеер с 24 к/с и вернулись в него — сразу 24 Гц") {
            open("lookism", "657cd97f-8ab8-43b0-ae98-a2fa0946d20e", "24", emptyList(), leaveFirst = false)
            device.pressHome(); SystemClock.sleep(4_000); start(); SystemClock.sleep(12_000)
            val did = changes()
            check(did == listOf("$uhd 60 Гц", "$uhd 24 Гц")) { "$did" }
            "$did"
        }
        item("59.5", "Разные аниме подряд: 25, 29,97, 30 и снова 23,976 к/с") {
            listOf(
                open("mo-dao-zu-shi", "95c2b50a-789e-11ec-ae92-0242ac120002", "25", listOf("$uhd 25 Гц")),
                open("scarlet-heart-ryeo", "95b2ee58-789e-11ec-ae92-0242ac120002", "29,97", listOf("$uhd 59.94 Гц")),
                open("sword-art-online-unansweredbutterfly", "a280079b-f84a-4ed8-8208-46bd297c49d2", "30", listOf("$uhd 60 Гц")),
                open("romelia-senki", "a3059470-3701-4fda-8775-10874faf7fdd", "23,976", listOf("$uhd 23.976 Гц")),
            ).joinToString("; ")
        }
        item("59.6", "После 24 к/с вышли из приложения и вернулись — снова 23,976 Гц") {
            open("lookism", "657cd97f-8ab8-43b0-ae98-a2fa0946d20e", "24", listOf("$uhd 24 Гц"))
            repeat(2) { tap(back, 2_000) }
            device.pressHome(); SystemClock.sleep(4_000); start(); SystemClock.sleep(6_000)
            val did = changes()
            check(did == listOf("$uhd 60 Гц", "$uhd 23.976 Гц")) { "$did" }
            "$did"
        }
        item("59.7", "Приложение закрыто, серию открыли карточкой: экран переключается один раз, серия идёт") {
            stop(); SystemClock.sleep(1_000); changes()
            // процесс новый, счётчик кадров выключен: смотрим только на экран и место в серии
            link("anilibertytv://release/romelia-senki?episode=a3059470-3701-4fda-8775-10874faf7fdd&t=400")
            SystemClock.sleep(20_000)
            val did = changes()
            check(did == listOf("$uhd 23.976 Гц")) { "экран: $did" }
            "$did, с 400 с → ${awaitProgress(position(), 30_000)} с"
        }
        item("59.8", "«Сейлор Мун: Кристалл»: счётчик не пишет «измеряем» без конца") {
            home(); settings(9); tap(up, 500); repeat(7) { tap(ok, 250) }
            link("anilibertytv://release/bishoujo-senshi-sailor-moon?episode=${checkNotNull(args.getString("sailor"))}&t=400")
            val until = SystemClock.elapsedRealtime() + 90_000
            fun line() = texts().firstOrNull { it.startsWith("Аниме ") && "измеряем" !in it }
            while (line() == null && SystemClock.elapsedRealtime() < until) SystemClock.sleep(1_000)
            checkNotNull(line()) { "${texts().take(8)}" }
        }
        item("59.9", "Телевизор 4K 120 Гц: приложение на 119,88 Гц, 24 к/с экран не меняет, после 25 к/с — снова 119,88") {
            device.pressHome(); SystemClock.sleep(2_000); stop()
            sh("settings put global aniliberty_modes 3840x2160@60,3840x2160@25,3840x2160@24,3840x2160@23.976,3840x2160@120,3840x2160@119.88")
            changes(); start(); SystemClock.sleep(8_000)
            val on = changes()
            check(on == listOf("$uhd 119.88 Гц")) { "вошли: $on" }
            fun watch(alias: String, episode: String, leaveFirst: Boolean = true): List<String> {
                if (leaveFirst) repeat(2) { tap(back, 1_500) }
                link("anilibertytv://release/$alias?episode=$episode&t=400")
                SystemClock.sleep(20_000)
                awaitProgress(position(), 30_000)
                return changes()
            }
            val at24 = watch("lookism", "657cd97f-8ab8-43b0-ae98-a2fa0946d20e", leaveFirst = false)
            val at25 = watch("mo-dao-zu-shi", "95c2b50a-789e-11ec-ae92-0242ac120002")
            val usual = watch("romelia-senki", "a3059470-3701-4fda-8775-10874faf7fdd")
            device.pressHome(); SystemClock.sleep(4_000)
            val off = changes()
            check(at24.isEmpty() && at25 == listOf("$uhd 25 Гц") && usual == on && off == listOf("$uhd 60 Гц")) { "24 к/с: $at24, 25: $at25, 23,976: $usual, вышли: $off" }
            "$on; 24 к/с — не менялся; 25 к/с: $at25; 23,976: $usual; вышли: $off"
        }
        sh("settings delete global aniliberty_modes")
    }
}

/** Перемотка и время, через которое над полосой появляется кадр. */
abstract class ReportsThumbBase : ReportsDiskBase() {
    protected data class Shown(val near: Long?, val exact: Long?)

    /** Отметку — на [presses] шагов, дождаться точного кадра и отпустить. */
    protected fun scrub(side: Int, presses: Int): Shown {
        // управление гаснет через 5 с: показываем заново, чтобы ↑ попал на полосу, а не в скрытый плеер
        hidden(); showControls(); tap(up, 500)
        val before = thumbLines().size
        repeat(presses) { tap(side, 120) }
        val until = SystemClock.elapsedRealtime() + 25_000
        var got = thumbLines().drop(before)
        while (SystemClock.elapsedRealtime() < until) {
            SystemClock.sleep(700)
            got = thumbLines().drop(before)
            // точный кадр последнего места, а не того, что проскочили
            if (got.isNotEmpty() && got.last().second == "exact") { SystemClock.sleep(1_200); val now = thumbLines().drop(before); if (now.size == got.size) break; got = now }
        }
        val target = got.lastOrNull()?.first
        val last = got.filter { it.first == target }
        tap(back, 1_200)
        return Shown(last.firstOrNull()?.third, last.firstOrNull { it.second == "exact" }?.third)
    }

    /** Ждём, пока управление погаснет само: лишний «Назад» вышел бы из плеера. */
    protected fun hidden() { device.wait(Until.gone(controls), 10_000) }

    /** Место, вид, мс. */
    protected fun thumbLines() = sh("logcat -d -v raw -s AppLog:I").lines().filter { it.startsWith("thumb: ") }.map { it.split(" ") }
        .filter { it.size == 4 }.map { Triple(it[1], it[2], it[3].toLong()) }

    protected fun series(what: List<Pair<Int, Int>>): String {
        val all = what.map { (side, n) -> scrub(side, n) }
        fun sum(ms: List<Long?>) = ms.filterNotNull().sorted().let { if (it.isEmpty()) "нет" else "медиана ${it[it.size / 2]}, худшее ${it.last()} мс (${it.size} из ${ms.size})" }
        return "первый кадр: ${sum(all.map { it.near })}; точный: ${sum(all.map { it.exact })}; ${all.map { "${it.near}/${it.exact}" }}"
    }
}

/**
 * Кадры при перемотке: через сколько после последнего нажатия над полосой появляется кадр. Время пишет само
 * приложение (сборка для эмулятора): «thumb: место near|exact мс» — ближайший готовый кадр и точный.
 */
@RunWith(AndroidJUnit4::class)
class ReportsThumbs : ReportsThumbBase() {
    private fun dropped() = texts().firstNotNullOfOrNull { Regex("потеряно кадров (\\d+)").find(it)?.groupValues?.get(1)?.toInt() } ?: -1

    @Test fun thumbs() {
        home(); settings(9); tap(up, 500); repeat(7) { tap(ok, 250) }
        settings(2); toRow("Кадры при перемотке"); tap(ok, 1_200); tap(down, 500); shot("61-option"); tap(ok, 1_500)
        val far = listOf(right to 20, left to 35, right to 50, left to 12, right to 8, left to 28)
        item("61.1", "Серия только началась — первая же перемотка") {
            play("romelia-senki", "a3059470-3701-4fda-8775-10874faf7fdd", 400, "серия")
            series(listOf(right to 3))
        }
        item("61.2", "Первые минуты: шесть перемоток в разные места") { series(far) }
        item("61.3", "Ещё через две с половиной минуты просмотра") {
            hidden(); SystemClock.sleep(1_000)
            val a = dropped()
            SystemClock.sleep(150_000)
            val b = dropped()
            val s = series(far.map { (side, n) -> side to n + 3 })
            shot("61.3-player")
            "$s; за это время потеряно кадров видео: ${b - a}"
        }
        item("61.4", "После перемоток серия идёт") { "${awaitProgress(position(), 30_000)} с" }
        item("61.5", "Сколько это стоило: кадров, времени, трафика, памяти") {
            // итог пишется, когда плеер закрывают
            for (n in 1..3) { if (has(By.desc("В коллекцию"))) break; tap(back, 2_500) }
            SystemClock.sleep(2_000)
            checkNotNull(sh("logcat -d -v raw -s AppLog:I").lines().lastOrNull { "миниатюры:" in it }) { "итога в журнале нет" }
        }
    }
}

/** Окно «Доступно обновление»: сборка проверки старая (0.1.0), и новая версия находится настоящая, с GitHub. */
@RunWith(AndroidJUnit4::class)
class ReportsUpdate : ReportsVideo() {
    private val offer = By.text("Доступно обновление")

    private fun window(on: Boolean) { sh("settings put global aniliberty_updates ${if (on) 1 else 0}") }

    /** Появилось ли окно за [ms]; сколько секунд ждали — в ответе, null — окна нет. */
    private fun offered(ms: Long): Long? {
        val from = SystemClock.elapsedRealtime()
        while (SystemClock.elapsedRealtime() - from < ms) {
            if (has(offer)) return (SystemClock.elapsedRealtime() - from) / 1000
            SystemClock.sleep(500)
        }
        return null
    }

    private fun boxTime(): Long = sh("date +%s").trim().toLong()
    private fun setClock(to: Long) {
        sh("settings put global auto_time 0")
        sh("cmd alarm set-time ${to * 1000}")
        if (abs(boxTime() - to) > 60) sh("su 0 date @$to")
        check(abs(boxTime() - to) <= 60) { "часы не переводятся: ${boxTime()} вместо $to" }
    }

    @Test fun updates() {
        val alias = checkNotNull(args.getString("alias")); val ep3 = checkNotNull(args.getString("ep3"))
        val real = boxTime(); val began = SystemClock.elapsedRealtime()
        try {
            item("48.1a", "«Проверить сейчас» находит новую версию") {
                window(false); home(); settings(9)
                check("Проверить сейчас" in focusWords()) { "фокус: ${focusWords()}" }
                tap(ok, 500)
                // нашлась — сразу окно; файл подписан другим ключом, проверку не пройдёт, и «уже загружено» было бы неправдой
                need(offer, "окно «Доступно обновление»", 40_000)
                SystemClock.sleep(8_000)
                shot("48.1a-found")
                val line = texts().first { "→" in it }
                check("уже загружено" !in line) { line }
                line
            }
            item("48.1b", "Новая версия находится сама: окно при запуске") {
                window(true); stop(); start()
                val s = checkNotNull(offered(40_000)) { "окна нет: ${texts().take(15)}" }
                SystemClock.sleep(1_000); shot("48.1b-window")
                check("Установить" in focusWords()) { "фокус: ${focusWords()}" }
                "через $s с; " + texts().filter { "→" in it }
            }
            item("48.3a", "«Позже» — при следующих запусках окна нет") {
                check(has(offer)) { "окна нет" }
                tap(right, 500)
                check("Позже" in focusWords()) { "фокус: ${focusWords()}" }
                tap(ok, 1_500)
                check(!has(offer)) { "окно не закрылось" }
                repeat(2) {
                    stop(); start()
                    check(offered(20_000) == null) { "окно снова при запуске ${it + 1}" }
                }
                "два запуска по 20 с без окна"
            }
            item("48.3b", "Через сутки после «Позже» окно снова есть") {
                setClock(boxTime() + 25 * 3600)
                stop(); start()
                val s = checkNotNull(offered(40_000)) { "окна нет: ${texts().take(15)}" }
                "через $s с после запуска"
            }
            item("48.4", "Окно не появляется поверх серии, а после выхода из плеера — появляется") {
                play(alias, ep3, 300, "серия")
                val from = position()
                val over = offered(45_000)
                check(over == null) { "окно поверх серии через $over с" }
                val to = position()
                check(to > from) { "серия не играет: $from → $to" }
                repeat(3) { if (!has(offer)) tap(back, 2_500) }
                val s = checkNotNull(offered(15_000)) { "после плеера окна нет: ${texts().take(15)}" }
                shot("48.4-after")
                "серия $from → $to с без окна; после выхода окно через $s с"
            }
        } finally {
            window(false)
            runCatching { setClock(real + (SystemClock.elapsedRealtime() - began) / 1000) }
            sh("settings put global auto_time 1")
        }
    }
}

/**
 * Обновление поверх прошлой версии и обрыв питания: части идут по очереди, между ними приложение
 * обновляет, а эмулятор перезагружает .github/scripts/reports-upgrade.sh.
 */
@RunWith(AndroidJUnit4::class)
class ReportsUpgrade : ReportsDiskBase() {
    private val alias get() = checkNotNull(args.getString("alias"))
    private val ep3 get() = checkNotNull(args.getString("ep3"))
    private val season get() = checkNotNull(args.getString("season"))
    private val last get() = checkNotNull(args.getString("last"))
    /** Номер серии [last]. */
    private val number = "12"

    // что было до обновления — в настройках самой проверки: её приложение между частями не переставляют
    private val memo = InstrumentationRegistry.getInstrumentation().context.getSharedPreferences("upgrade", Context.MODE_PRIVATE)
    private fun kept(name: String): String = memo.getString(name, "").orEmpty()

    private fun version(): String = Regex("versionName=(\\S+)").find(sh("dumpsys package $PACKAGE"))?.groupValues?.get(1) ?: "?"

    /** Строки «Загружено» и серии на диске: что показывает «Память и кэш». */
    private fun onDisk(name: String): String = storage(name).filter { it.startsWith("Загружено ·", ignoreCase = true) || "эп. " in it }.joinToString(" ")

    /** Значение строки настроек: подписи в ней — «Заставка», пояснение, «Стена постеров». */
    private fun value(section: Int, row: String): String { home(); settings(section); toRow(row); return focusWords() }

    @Test fun beforeUpdate() {
        // вход — до просмотра: то, что посмотрели гостем, в аккаунт не переходит (0.8.30)
        item("48.2e", "Прошлая версия: вход в аккаунт") {
            home(); scope.open(Section.Login)
            need(By.text("Ждём подтверждения на сайте…"), "код")
            server.ask("confirm")
            need(By.text("Вы вошли"), "«Вы вошли»")
            home()
            memo.edit().putString("favorites", favorites()).commit()
            "вошли в ${version()}; «Избранное»: ${kept("favorites")}"
        }
        item("48.2a", "Прошлая версия: настройки, прогресс и серия на диске") {
            home()
            settings(8); SystemClock.sleep(1_500); toRow("Место под серии"); tap(ok, 1_500); tap(down, 600); tap(ok, 2_000)
            val limit = value(8, "Место под серии")
            settings(6); toRow("Заставка"); tap(ok, 1_500); tap(down, 600); tap(ok, 2_000)
            val saver = value(6, "Заставка")
            // дольше 10 минут: иначе серия считается «попробовал и закрыл», и с диска её убирают
            play(alias, ep3, 200, "серия")
            SystemClock.sleep(11 * 60_000L)
            val p = position()
            check(p > 700) { "за 11 минут серия дошла только до $p с" }
            repeat(3) { if (!has(By.desc("В коллекцию"))) tap(back, 2_000) }
            val got = server.until("time $ep3", "прогресс в аккаунте") { it != "none" }
            home()
            val disk = onDisk("48.2a-storage")
            check("эп. " in disk) { "серии на диске нет: $disk" }
            memo.edit().putString("limit", limit).putString("saver", saver).putString("pos", "$p").putString("disk", disk).putString("version", version()).commit()
            "${version()}: место «$limit», заставка «$saver», серия на $p с (в аккаунте $got), на диске: $disk"
        }
    }

    private val server = AccountServer({ host(it) }) { sh("getprop debug.reports.answer").trim() }

    /** «Моё» → «Избранное»: вкладка со счётчиком и первые карточки. */
    private fun favorites(): String {
        scope.open(Section.My); SystemClock.sleep(5_000)
        check(!has(By.text("Ваше избранное и история — после входа"))) { "«Моё» как у гостя" }
        check(focusWords().startsWith("Избранное")) { "фокус: ${focusWords()}" }
        return (listOf(focusWords()) + texts().filter { Regex("\\d{4} • .*").matches(it) }.take(4)).joinToString("; ")
    }

    @Test fun afterUpdate() {
        item("48.2b", "После обновления настройки на месте") {
            check(version() != kept("version")) { "версия не сменилась: ${version()}" }
            home()
            val limit = value(8, "Место под серии"); val saver = value(6, "Заставка")
            check(limit == kept("limit") && saver == kept("saver")) { "место «$limit» вместо «${kept("limit")}», заставка «$saver» вместо «${kept("saver")}»" }
            "${kept("version")} → ${version()}: место «$limit», заставка «$saver»"
        }
        item("48.2f", "После обновления вход в аккаунт на месте") {
            home()
            val was = kept("favorites"); val now = favorites()
            shot("48.2f-my")
            check(was.isNotEmpty() && now == was) { "было «$was», стало «$now»" }
            now
        }
        item("48.2c", "После обновления серия осталась на диске") {
            home()
            val disk = onDisk("48.2c-storage")
            check(disk == kept("disk")) { "было «${kept("disk")}», стало «$disk»" }
            disk
        }
        item("48.2d", "После обновления серия продолжается с того же места, и без интернета") {
            stop(); link("anilibertytv://release/$alias")
            need(By.textStartsWith("Продолжить"), "кнопка «Продолжить»")
            // серию скачала прошлая версия: её плейлист сохраняется сейчас, пока страница открыта с сетью
            SystemClock.sleep(6_000); shot("48.2d-release")
            offline()
            try {
                check("Продолжить" in focusWords()) { "фокус: ${focusWords()}" }
                tap(ok, 3_000)
                val was = kept("pos").toInt(); val p = awaitProgress(-3, 40_000)
                check(abs(p - was) < 60) { "было $was с, стало $p с" }
                val to = awaitProgress(p, 30_000)
                "было $was с, продолжилась с $p с, дошла до $to с — без сети"
            } finally { online() }
        }
    }

    @Test fun beforePowerLoss() {
        item("47.8a", "Серия играет и загружается — сейчас пропадёт питание") {
            // другое аниме: 3-я серия первого уже на диске до конца
            play(season, last, 100, "серия")
            await(8 * 60_000L, "загрузка серии") { it.startsWith("загрузка") && have(it, season, number) > 12 }
        }
    }

    @Test fun afterPowerLoss() {
        item("47.8b", "После обрыва питания приложение открывается, раздел «Память и кэш» цел") {
            home()
            onDisk("47.8b-storage").ifEmpty { "серий на диске нет" }
        }
        item("47.8c", "После обрыва питания та же серия играет, загрузка продолжается") {
            play(season, last, 100, "серия")
            val a = position(); val b = awaitProgress(a + 40, 90_000)
            val l = await(8 * 60_000L, "загрузка серии") { it.startsWith("загрузка") }
            val more = await(3 * 60_000L, "следующий кусок") { it.startsWith("загрузка") && have(it, season, number) > have(l, season, number) }
            check(!has(By.textContains("Не удалось"))) { "ошибка: ${texts().take(12)}" }
            "играет: $a → $b с; $l → $more"
        }
    }
}

/** 0.9.0: «Продолжить просмотр» на главной — короткое OK включает серию, долгое открывает страницу аниме. */
@RunWith(AndroidJUnit4::class)
class ReportsHold : ReportsVideo() {
    private val page = By.desc("В коллекцию")

    /** Держать кнопку и посмотреть, что на экране, пока она ещё нажата. */
    private fun holdAndLook(code: Int, ms: Long): Boolean {
        val at = SystemClock.uptimeMillis()
        event(KeyEvent.ACTION_DOWN, code, at, 0)
        SystemClock.sleep(400)
        var n = 1; var seen = false
        while (SystemClock.uptimeMillis() - at < ms) {
            event(KeyEvent.ACTION_DOWN, code, at, n++)
            if (n % 10 == 0 && !seen) seen = has(page)
            SystemClock.sleep(50)
        }
        event(KeyEvent.ACTION_UP, code, at, 0)
        SystemClock.sleep(3_000)
        return seen
    }

    /** Открыта страница аниме, фокус на её главной кнопке, и сама она не нажалась. */
    private fun onPage(): String {
        need(page, "страница аниме", 20_000)
        val w = focusWords()
        check("Продолжить" in w || "Смотреть" in w) { "фокус: $w" }
        return w
    }

    /** Управление погасло, и «Назад» показал его снова: следующий «Назад» закрывает плеер. */
    private fun leaveReady() {
        check(device.wait(Until.gone(controls), 20_000)) { "управление не гаснет: ${texts().take(8)}" }
        tap(back, 1_000)
        check(has(controls)) { "«Назад» не показал управление: ${texts().take(8)}" }
    }

    /** «Назад» и подряд снимки экрана, на одном листе: видно, что мелькает, пока экран возвращается. */
    private fun backFrames(name: String): String {
        val ui = InstrumentationRegistry.getInstrumentation().uiAutomation
        val sheet = Bitmap.createBitmap(4 * 480, 5 * 270, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(sheet)
        val at = mutableListOf<Long>()
        val from = SystemClock.uptimeMillis()
        event(KeyEvent.ACTION_DOWN, back, from, 0); event(KeyEvent.ACTION_UP, back, from, 0)
        repeat(20) { n ->
            at += SystemClock.uptimeMillis() - from
            val hard = ui.takeScreenshot() ?: return@repeat
            val soft = hard.copy(Bitmap.Config.ARGB_8888, false); hard.recycle()
            canvas.drawBitmap(soft, null, Rect(n % 4 * 480, n / 4 * 270, n % 4 * 480 + 476, n / 4 * 270 + 266), null)
            soft.recycle()
        }
        val file = File(InstrumentationRegistry.getInstrumentation().context.getExternalFilesDir(null), "$name.png")
        file.outputStream().use { sheet.compress(Bitmap.CompressFormat.PNG, 100, it) }
        sh("cp ${file.path} $shots/$name.png")
        return "снимки через $at мс"
    }

    private fun toRow(): String {
        home(); tap(down, 1_500)
        if ("Войти" in focusWords()) tap(down, 1_500)
        check(has(By.text("Продолжить просмотр"))) { "ряда нет: ${texts().take(15)}" }
        return focusWords()
    }

    @Test fun holdOk() {
        val alias = checkNotNull(args.getString("alias")); val ep3 = checkNotNull(args.getString("ep3"))
        play("tsuki-ga-michibiku-isekai-douchuu", "95db6919-789e-11ec-ae92-0242ac120002", 200, "первая серия")
        awaitProgress(position(), 60_000); tap(back, 2_000)
        play(alias, ep3, 300, "вторая серия")
        awaitProgress(position(), 60_000); tap(back, 2_000); stop()
        item("62.1", "«Продолжить просмотр»: вверху описание аниме, в подписи ряда — подсказка про долгое OK") {
            val card = toRow()
            SystemClock.sleep(1_500)
            check(has(By.textContains("удерживайте OK — страница аниме"))) { "подсказки нет: ${texts().take(12)}" }
            check(texts().any { it.length > 80 }) { "описания нет: ${texts().take(12)}" }
            shot("62.1-text")
            card
        }
        for ((id, code, who) in listOf(Triple("62.2", ok, "пульт"), Triple("62.3", KeyEvent.KEYCODE_ENTER, "USB-клавиатура"))) {
            item(id, "OK держат ($who): страница аниме открывается сразу, отпускание ничего не нажимает, «Назад» — на ту же карточку") {
                toRow(); tap(right, 1_200)
                val card = focusWords()
                val seen = holdAndLook(code, 5_000); shot("$id-page")
                val button = onPage()
                check(seen) { "страница открылась только после отпускания" }
                tap(back, 2_500)
                check(focusWords() == card) { "было «$card», после «Назад» — «${focusWords()}»" }
                "$card → $button → назад"
            }
        }
        item("62.4", "Держат, «Назад» и снова подряд: карточка та же, лишних страниц нет") {
            toRow(); val card = focusWords()
            for (ms in listOf(20L, 150, 400, 900)) {
                val at = SystemClock.uptimeMillis()
                event(KeyEvent.ACTION_DOWN, ok, at, 0); SystemClock.sleep(400)
                event(KeyEvent.ACTION_DOWN, ok, at, 1); SystemClock.sleep(100)
                event(KeyEvent.ACTION_UP, ok, at, 0); SystemClock.sleep(ms)
                tap(back, 2_500)
                check(focusWords() == card) { "пауза $ms мс: было «$card», стало «${focusWords()}»; ${texts().take(10)}" }
            }
            card
        }
        item("62.7", "«Назад» на главную со страницы аниме и из плеера: ничего чужого не мелькает (снимки подряд)") {
            toRow(); val card = focusWords()
            holdAndLook(ok, 1_500); onPage()
            tap(ok, 6_000); awaitProgress(290, 60_000)
            leaveReady(); tap(back, 3_000); onPage()
            val first = backFrames("62.7-from-page"); SystemClock.sleep(2_000)
            check(focusWords().substringAfter(" / ") == card.substringAfter(" / ")) { "со страницы: было «$card», стало «${focusWords()}»" }
            tap(ok, 6_000); awaitProgress(290, 60_000); leaveReady()
            val player = backFrames("62.7-from-player"); SystemClock.sleep(2_000)
            check(focusWords().substringAfter(" / ") == card.substringAfter(" / ")) { "из плеера: было «$card», стало «${focusWords()}»" }
            "со страницы: $first; из плеера: $player"
        }
        item("62.5", "Без интернета долгое OK открывает сохранённую страницу аниме") {
            toRow(); val card = focusWords()
            offline()
            try {
                SystemClock.sleep(3_000)
                holdAndLook(ok, 1_500); shot("62.5-page")
                val button = onPage()
                tap(back, 2_500)
                check(focusWords() == card) { "было «$card», стало «${focusWords()}»" }
                button
            } finally { online() }
        }
        item("62.6", "Короткое OK — как раньше: серия с того же места, «Назад» — на карточку") {
            toRow(); val card = focusWords()
            tap(ok, 6_000)
            val p = awaitProgress(290, 60_000)
            check(p in 290..420) { "серия с $p с" }
            stop()
            "$card → $p с"
        }
    }
}

/** Серия загрузилась сама (0.9.9): миниатюры готовы заранее, в меню — «Сохранить», сеть ни для чего не нужна. */
@RunWith(AndroidJUnit4::class)
class ReportsKept : ReportsThumbBase() {
    private fun app() = sh("logcat -d -v raw -s AppLog:I").lines()
    private fun downloads() = sh("logcat -d -v raw -s Download:I").lines()

    @Test fun kept() {
        val alias = checkNotNull(args.getString("alias")); val ep3 = checkNotNull(args.getString("ep3"))
        home(); settings(2); toRow("Кадры при перемотке"); tap(ok, 1_200); tap(down, 500); tap(ok, 1_500)
        item("75.1", "Следующая серия загрузилась — её миниатюры готовятся и сохраняются") {
            play(alias, ep3, 200, "серия")
            val l = await(23 * 60_000L, "следующая целиком") { Regex("[ ,]4=(\\d+)/\\1 целиком").containsMatchIn(it) }
            // на паузе серия не кончится и не перейдёт на следующую сама
            toControl("Пауза", right); tap(ok, 800)
            val from = SystemClock.elapsedRealtime(); val until = from + 12 * 60_000L
            fun made() = app().lastOrNull { "серия на диске, миниатюры:" in it }
            while (made() == null) { check(SystemClock.elapsedRealtime() < until) { "миниатюр нет: ${app().filter { "миниатюры" in it }}" }; SystemClock.sleep(3_000) }
            "${made()}; через ${(SystemClock.elapsedRealtime() - from) / 1000} с; $l"
        }
        item("75.2", "Меню загруженной серии: «Сохранить на приставке», сказано, что она загружена и удалится сама") {
            card(alias, "4"); choose("Сохранить на приставке"); shot("75.2-menu")
            val t = texts()
            check(t.any { "Уже загружена · " in it } && t.any { "удалится автоматически" in it }) { "$t" }
            check("Скачать на приставку" !in t && "Другое качество" !in t) { "$t" }
            focusWords()
        }
        item("75.3", "«Сохранить» — без интернета") {
            offline()
            toRow("Сохранить на приставке", 8); tap(ok, 100)
            device.wait(Until.hasObject(By.textContains("останется на приставке")), 6_000)
            val toast = texts().firstOrNull { "останется на приставке" in it }; shot("75.3-toast")
            val until = SystemClock.elapsedRealtime() + 5 * 60_000L
            while (downloads().none { it.startsWith("готово: серия 4") }) { check(SystemClock.elapsedRealtime() < until) { "не сохранилась: ${downloads().lastOrNull()}" }; SystemClock.sleep(1_000) }
            check(toast != null) { "нет подсказки" }
            hold(ok, 900); need(By.text("Удалить с приставки"), "удаление вручную", 10_000); shot("75.3-menu"); tap(back, 1_000)
            "$toast; ${downloads().last { it.startsWith("готово") }}"
        }
        item("75.4", "Без интернета, приложение открыли заново: миниатюры сразу") {
            val written = traces().size
            stop(); link("anilibertytv://release/$alias")
            need(By.desc("В коллекцию"), "страница", 60_000); SystemClock.sleep(2_000)
            for (i in 0..12) { if ("Эпизод " in focusWords()) break; tap(down, 500) }
            for (i in 0..14) { if ("Эпизод 4" in focusWords()) break; tap(if (i < 8) right else left, 500) }
            tap(ok, 3_000)
            val at = awaitProgress(-3, 60_000)
            // «Серии заранее» пишут в журнал, только когда серию включают: сразу после «Сохранить» там старая строка
            check(traces().size > written && have(last(), alias, "4") < 0) { "осталась и в «Сериях заранее»: ${last()}" }
            val before = thumbLines().size
            val s = series(listOf(right to 20, right to 35, left to 28, right to 12, left to 8))
            shot("75.4-player")
            val got = thumbLines().drop(before).filter { it.second == "exact" }
            check(got.size >= 5) { "точных кадров ${got.size}: $s" }
            check(got.map { it.third }.sorted().let { it[it.size / 2] } < 1_500) { "медленно: $s" }
            online()
            "серия с $at с; $s"
        }
    }
}

/** Загрузка серий вручную (0.9.2): меню, фон, «Загружено», без интернета, обрыв, мало места, удаление. */
@RunWith(AndroidJUnit4::class)
class ReportsDownload : ReportsDiskBase() {
    private fun lines(): List<String> = sh("logcat -d -v raw -s Download:I").lines().map { it.trim() }.filter { " | " in it }
    private fun lastLine() = lines().lastOrNull() ?: "журнал пуст"

    private fun awaitLine(ms: Long, what: String, from: Int = 0, done: (String) -> Boolean): String {
        val until = SystemClock.elapsedRealtime() + ms
        while (SystemClock.elapsedRealtime() < until) {
            lines().drop(from).firstOrNull(done)?.let { return it }
            SystemClock.sleep(1_500)
        }
        error("$what: не дождались за ${ms / 1000} с; ${lastLine()}")
    }

    /** Подсказка внизу живёт пару секунд: ловим её сразу, а не после снимка экрана. */
    private fun hint(part: String): List<String> {
        device.wait(Until.hasObject(By.textContains(part)), 6_000)
        return texts()
    }

    @Test fun downloads() {
        val alias = checkNotNull(args.getString("alias"))
        home()
        item("63.1", "Долгое OK на серии → «Скачать на приставку»: загрузка пошла, на карточке — проценты") {
            card(alias, "2")
            check(texts().any { "удерживайте OK — скачать" in it }) { "нет подсказки: ${texts().take(20)}" }
            choose("Скачать на приставку"); shot("63.1-menu")
            val size = focusWords()
            check(Regex("\\d+p · ≈ ").containsMatchIn(size) && has(By.text("Другое качество"))) { "нет качества и размера: $size; ${texts().takeLast(10)}" }
            tap(ok, 100)
            val toast = hint("скачивается").firstOrNull { "скачивается" in it }
            shot("63.1-started")
            val l = awaitLine(60_000, "первый кусок") { Regex("2=[1-9]\\d*/").containsMatchIn(it) }
            check(toast != null) { "нет подсказки «скачивается»: ${texts().take(20)}" }
            check("Эпизод 2" in focusWords()) { "фокус: ${focusWords()}" }
            check(Regex("\\d+p · ≈ ").find(size)!!.value.substringBefore(" ") in toast!!) { "в меню «$size», в подсказке «$toast»" }
            "$size; $toast; $l"
        }
        item("63.2", "Приложение свернули — загрузка продолжается") {
            val was = lines().size
            device.pressHome(); SystemClock.sleep(20_000)
            val more = lines().drop(was).count { it.startsWith("загрузка") }
            check(more > 2) { "за 20 с кусков: $more; ${lastLine()}" }
            "за 20 с — $more кусков; ${lastLine()}"
        }
        item("63.3", "Процесс закрыт посреди загрузки: приложение открыли — продолжает, а не начинает заново") {
            fun got(l: String) = Regex("2=(\\d+)/(\\d+)").find(l)?.groupValues?.get(1)?.toInt() ?: -1
            val before = got(lastLine())
            stop(); SystemClock.sleep(2_000)
            val from = lines().size
            home()
            val first = awaitLine(60_000, "продолжение", from) { it.startsWith("загрузка") }
            check(got(first) > before - 2 && before > 0) { "$before → $first" }
            "было $before кусков → $first"
        }
        item("63.4", "Загрузка идёт, а смотрят другую серию: видео не встаёт") {
            val asked = SystemClock.elapsedRealtime()
            play(alias, checkNotNull(args.getString("ep3")), 60, "серия")
            val shown = SystemClock.elapsedRealtime()
            // «1:00» на экране уже тогда, когда серия ещё набирает буфер: сначала — сколько она стартовала
            val a = awaitProgress(60, 40_000); val t0 = SystemClock.elapsedRealtime()
            SystemClock.sleep(45_000)
            val b = position(); val wall = (SystemClock.elapsedRealtime() - t0) / 1000
            check(b - a >= wall - 6) { "видео вставало: за $wall с прошло ${b - a} с" }
            "старт ${(shown - asked) / 1000} + ${(t0 - shown) / 1000} с; за $wall с прошло ${b - a} с; ${lastLine()}"
        }
        item("63.5", "«Эпизоды» в плеере: долгое OK — то же меню, серия продолжает идти") {
            toControl("Эпизоды", left); tap(ok, 2_000)
            check(has(By.text("Удерживайте OK — скачать"))) { "нет подсказки: ${texts().take(20)}" }
            tap(down, 600)
            hold(ok, 900); SystemClock.sleep(800); shot("63.5-menu")
            check(has(By.text("Скачать на приставку")) && has(By.text("Смотреть"))) { "нет меню: ${texts().takeLast(8)}" }
            check("Скачать на приставку" in focusWords()) { "фокус: ${focusWords()}" }
            tap(back, 1_200)
            check(has(By.text("Удерживайте OK — скачать"))) { "вместе с меню закрылся список: ${texts().take(10)}" }
            focusOnScreen("после меню")
        }
        item("63.6", "Серия скачана целиком") {
            home()
            val done = awaitLine(12 * 60_000L, "серия целиком") { it.startsWith("готово: серия 2") }
            done
        }
        item("63.7", "Гость: «Моё» → скачанное видно без входа") {
            scope.open(Section.My); SystemClock.sleep(2_500)
            val t = texts()
            check(t.any { it == "Загружено" } && t.any { "Эпизод 2" in it } && t.any { it == "Войти" }) { "$t" }
            check("Эпизод 2" in focusWords()) { "фокус: ${focusWords()}" }
            t.take(12).joinToString(" | ")
        }
        item("63.8", "Android стёр кеши приложений: скачанное на месте") {
            home()
            val t = storage("63.8-storage")
            check(t.any { "Загружено" in it } && t.any { "1 эпизод · " in it }) { "$t" }
            // так Android чистит кеши приложений сам, когда мало места
            stop(); sh("cmd package trim-caches 99999999999999")
            val from = lines().size
            home()
            val l = awaitLine(30_000, "запуск", from) { it.startsWith("запуск") && "целиком" in it }
            "${t.filter { "Загружено" in it || " · " in it }.take(4)}; $l"
        }
        item("63.9", "Без интернета: первый ряд главной — «Загружено», OK включает серию") {
            stop(); offline()
            start(); need(By.textContains("Нет соединения"), "плашка без интернета", 90_000); SystemClock.sleep(2_000)
            // между баннером и рядом у гостя — плашка «Войдите»
            for (i in 0..3) { tap(down, 1_000); if ("1 эпизод" in focusWords()) break }
            shot("63.9-home")
            check(has(By.text("Загружено"))) { "нет ряда: ${texts().take(20)}" }
            check("1 эпизод" in focusWords()) { "фокус: ${focusWords()}" }
            tap(ok, 3_000)
            val a = awaitProgress(-3, 40_000); val b = awaitProgress(a + 15, 60_000)
            // далеко за буфер: дальше — только с диска
            toControl("Вперёд", right); repeat(30) { tap(ok, 250) }
            val c = position(); val d = awaitProgress(c + 10, 60_000)
            check(d > b + 200) { "перемотка: $b → $c → $d" }
            "без сети: $a → $b, перемотка на $c → $d с"
        }
        item("63.16", "Без интернета: другое качество не ломает серию, скачанное отмечено; сеть вернулась — включается") {
            val label = Regex("(^| )(1080|720|480)p( |$)")
            // position() сама открывает управление — до панели, а не при ней
            val a = position()
            toControl(label, right); tap(ok, 1_500); shot("63.16-panel")
            check(has(By.text("Качество")) && has(By.text("На приставке")) && has(By.text("Нужен интернет"))) { "панель: ${texts().takeLast(12)}" }
            for (i in 0..5) { if ("Нужен интернет" in focusWords()) break; tap(down, 450) }
            for (i in 0..5) { if ("Нужен интернет" in focusWords()) break; tap(up, 450) }
            val other = focusWords()
            // подсказка видна 4 с, а снимок на эмуляторе бывает дольше — сначала читаем текст
            tap(ok, 700)
            val toast = texts().firstOrNull { "Нет интернета" in it }
            shot("63.16-toast")
            val b = awaitProgress(a + 10, 40_000)
            check(toast != null && !has(By.text("Повторить"))) { "подсказка: $toast; ${texts().take(12)}" }
            // то же приложение, без перезапуска: на приставке после этого видео не грузилось
            online(); SystemClock.sleep(8_000)
            toControl(label, right); tap(ok, 1_500)
            val row = other.substringBefore(" / ")
            for (i in 0..5) { if (row in focusWords()) break; tap(down, 450) }
            for (i in 0..5) { if (row in focusWords()) break; tap(up, 450) }
            check("Нужен интернет" !in texts()) { "сеть есть: ${texts().takeLast(12)}" }
            tap(ok, 3_000)
            val c = awaitProgress(b + 15, 90_000)
            check(!has(By.text("Повторить"))) { "ошибка: ${texts().take(12)}" }
            "«$other» → «$toast», серия шла $a → $b; из сети в $row до $c с"
        }
        item("63.18", "Скачанная серия на паузе, «Домой» (коротко и с удержанием) и обратно: кольца нет, ▶ работает") {
            val ring = mutableListOf<String>()
            fun stuck() = sh("logcat -d -v raw -s AppLog:I").lines().filter { "серия встала" in it }
            val before = stuck().size
            for (n in 1..16) {
                if (n == 9) { online(); SystemClock.sleep(5_000) }
                // ↓ — управление с фокусом на «Паузе», OK — пауза, как у зрителя
                toControl("Пауза", right); tap(ok, 300 + n * 97L)
                val long = n % 3 == 0
                if (long) { sh("input keyevent --longpress KEYCODE_HOME"); SystemClock.sleep(1_500); sh("input keyevent KEYCODE_BACK"); SystemClock.sleep(500) }
                else sh("input keyevent KEYCODE_HOME")
                SystemClock.sleep(if (n % 4 == 0) 200 else 1_500)
                start(); SystemClock.sleep(if (n % 2 == 0) 700 else 4_000)
                val at = runCatching { position() }.getOrDefault(-1)
                val from = SystemClock.elapsedRealtime()
                sh("input keyevent KEYCODE_MEDIA_PLAY")
                val p = runCatching { awaitProgress(at, 25_000) }
                val took = (SystemClock.elapsedRealtime() - from) / 1000
                if (p.isFailure || took > 12) { shot("63.18-$n"); ring += "№$n ${if (long) "удержание" else "коротко"}: $at → ${p.getOrNull()} за $took с" }
            }
            val own = stuck().drop(before)
            check(ring.isEmpty() && own.isEmpty()) { "вставала: $ring; журнал: $own" }
            "16 раз без кольца"
        }
        item("63.17", "«Моё» → «Загружено»: начатая серия идёт с её места, без вопроса") {
            val was = position()
            online(); home(); scope.open(Section.My); SystemClock.sleep(2_500)
            check("Эпизод 2" in focusWords()) { "фокус: ${focusWords()}" }
            tap(ok, 4_000)
            check(!has(By.textContains("Продолжить просмотр"))) { "вопрос: ${texts().take(12)}" }
            val at = awaitProgress(was - 30, 60_000); shot("63.17")
            check(at < was + 90) { "было $was, началось с $at" }
            "ушли на $was с, идёт с $at с"
        }
        item("63.10", "Без интернета: страница аниме открывается с описанием, сериями и картинками") {
            if (!cut) offline()
            stop(); link("anilibertytv://release/$alias")
            need(By.desc("В коллекцию"), "страница", 40_000); SystemClock.sleep(3_000)
            shot("63.10-page")
            val t = texts()
            check(t.any { it.length > 80 }) { "нет описания: $t" }
            for (i in 0..12) { if ("Эпизод " in focusWords()) break; tap(down, 500) }
            SystemClock.sleep(1_500); shot("63.10-episodes")
            check("Эпизод" in focusWords()) { "нет серий: ${focusWords()}" }
            online()
            "описание: ${t.first { it.length > 80 }.take(60)}…; ${focusWords()}"
        }
        item("63.11", "Места нет: серия не ставится, сказано сколько нужно и сколько свободно") {
            online()
            try {
                home(); fill(left = 700)
                card(alias, "4"); choose("Скачать на приставку"); tap(ok, 2_500)
                shot("63.11-space")
                val t = texts().firstOrNull { it.startsWith("Нужно ") }
                check(t != null && has(By.text("Не хватает места"))) { "нет окна: ${texts().takeLast(12)}" }
                check("Отмена" in focusWords()) { "фокус: ${focusWords()}" }
                tap(right, 500); tap(ok, 2_500)
                check(has(By.text("Загружено")) && has(By.textContains("Страница аниме"))) { "не список: ${texts().take(12)}" }
                check("Эпизод 2" in focusWords()) { "фокус: ${focusWords()}" }
                "$t"
            } finally { release() }
        }
        item("63.12", "«Место под серии» занято: вопрос, «Скачать всё равно» ставит серию") {
            home(); settings(8); SystemClock.sleep(1_500)
            toRow("Место под серии"); tap(ok, 1_500); tap(down, 600)
            check("1 ГБ" in focusWords()) { "фокус: ${focusWords()}" }
            tap(ok, 1_500)
            // серий больше, чем помещается в 1 ГБ: ставим, пока не спросит
            var asked: String? = null
            for (n in 3..7) {
                card(alias, "$n"); choose("Скачать на приставку"); tap(ok, 2_500)
                asked = texts().firstOrNull { it.startsWith("Серия займёт") }
                if (asked != null) { shot("63.12-limit"); break }
            }
            check(asked != null) { "не спросил: ${lastLine()}" }
            check(has(By.text("Открыть настройки")) && has(By.text("Отмена"))) { "кнопки: ${texts().takeLast(8)}" }
            val from = lines().size
            for (i in 0..3) { if ("Скачать всё равно" in focusWords()) break; tap(right, 500) }
            tap(ok, 2_000)
            "$asked; ${awaitLine(20_000, "в очередь", from) { it.startsWith("в очередь") }}"
        }
        item("63.13", "«Удалить все скачанные» с вопросом: на диске ничего не остаётся") {
            card(alias, "2"); hold(ok, 900)
            for (i in 0..7) { if ("Удалить все скачанные" in focusWords()) break; tap(down, 450) }
            tap(ok, 1_500); shot("63.13-question")
            check(has(By.text("Удалить скачанные серии?")) && "Отмена" in focusWords()) { "${texts().takeLast(8)}; фокус ${focusWords()}" }
            val from = lines().size
            tap(right, 500); tap(ok, 2_000)
            val l = awaitLine(30_000, "удаление", from) { it.startsWith("удалено") && "| 0 " in it }
            check("Эпизод 2" in focusWords()) { "фокус: ${focusWords()}" }
            l
        }
        item("63.14", "«Другое качество»: только эта серия, сказано, где поменять для всех") {
            card(alias, "3"); choose("Другое качество"); tap(ok, 1_500); shot("63.14-sheet")
            val note = texts().firstOrNull { "«Качество загрузки»" in it }
            check(note != null && "как для всех серий" in focusWords()) { "фокус ${focusWords()}; ${texts().takeLast(10)}" }
            for (i in 0..3) { if ("480p" in focusWords()) break; tap(down, 450) }
            val size = focusWords()
            val from = lines().size
            tap(ok, 100)
            val t = hint("скачивается"); shot("63.14-toast")
            val l = awaitLine(20_000, "в очередь", from) { it.startsWith("в очередь: серия 3") }
            check(Regex("[; ]3=[^,;]*\\(480p\\)").containsMatchIn(l)) { l }
            check(t.any { it == "Эпизод 3 скачивается · 480p" } && t.any { "Качество для всех серий" in it }) { "$t" }
            check("Эпизод 3" in focusWords()) { "фокус: ${focusWords()}" }
            hold(ok, 900); SystemClock.sleep(800); shot("63.14-menu")
            val menu = texts().firstOrNull { it.endsWith("· 480p") }
            tap(back, 1_000)
            check(menu != null) { "в меню нет качества" }
            "$size; $menu; $l"
        }
        item("63.15", "Настройка «Качество загрузки»: следующая серия — в нём") {
            home(); settings(8); SystemClock.sleep(1_500)
            toRow("Качество загрузки"); val was = focusWords(); shot("63.15-row")
            check("Как в плеере" in was) { was }
            tap(ok, 1_500); shot("63.15-sheet")
            for (i in 0..4) { if (focusWords().split(" / ").any { it == "720p" }) break; tap(down, 450) }
            tap(ok, 1_500)
            check("720p" in focusWords() && "Качество загрузки" in focusWords()) { "строка: ${focusWords()}" }
            card(alias, "4"); choose("Скачать на приставку")
            check("720p · ≈ " in focusWords()) { "меню: ${focusWords()}" }
            "$was → ${focusWords()}".also { tap(back, 1_000) }
        }
    }
}
