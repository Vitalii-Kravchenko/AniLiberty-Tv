package com.anilibertytv.box.baselineprofile

import android.os.SystemClock
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiObject2
import androidx.test.uiautomator.Until
import org.junit.Test
import org.junit.runner.RunWith
import java.util.regex.Pattern
import kotlin.math.abs

/** Вопросы серверу аккаунта (`.github/scripts/fake_account.py`) и вход — общее для обеих проверок аккаунта. */
internal class AccountServer(private val send: (String) -> Unit, private val read: () -> String) {
    // номер: одну и ту же команду спрашивают не раз, а ответ приходит через системное свойство
    private var n = 0

    fun ask(cmd: String): String { send("account ${++n} $cmd"); return read() }

    /** Ждём, пока сервер узнает о том, что сделали на телевизоре. */
    fun until(cmd: String, what: String, ms: Long = 30_000, ok: (String) -> Boolean): String {
        val end = SystemClock.elapsedRealtime() + ms
        var last: String
        do {
            last = ask(cmd)
            if (ok(last)) return last
            SystemClock.sleep(1_500)
        } while (SystemClock.elapsedRealtime() < end)
        error("$what: сервер за ${ms / 1000} с отвечает «$last»")
    }
}

/**
 * Аккаунт: вход по коду и паролю, «Моё» с фильтрами и страницами, ♥, прогресс туда и обратно, без интернета,
 * закрытая сессия, выход. Настоящего аккаунта здесь нет: личное хранит подставной сервер, остальное — сайт.
 */
@RunWith(AndroidJUnit4::class)
class ReportsAccount : ReportsVideo() {
    private val server = AccountServer({ host(it) }) { sh("getprop debug.reports.answer").trim() }
    private val tabs = listOf("Избранное", "Смотрю", "Запланировано", "Просмотрено", "Отложено", "Брошено", "История")
    private val guest = By.text("Ваше избранное и история — после входа")

    /** Последний элемент с такой подписью: панель и окно рисуются поверх экрана. */
    private fun top(text: String): UiObject2? { fresh(); return (device.findObjects(By.text(text)) + device.findObjects(By.desc(text))).lastOrNull() }

    private fun choose(text: String) {
        val o = checkNotNull(top(text)) { "нет «$text»: ${texts().take(40)}" }
        check(goTo(o.visibleBounds)) { "не дошли до «$text», фокус: ${focusWords()}" }
        tap(ok, 1_500)
    }

    /** ↓ по колонке, пока [text] не покажется: ниже края экрана его в дереве нет. */
    private fun scrollTo(text: String) { repeat(15) { if (top(text) != null) return; tap(down, 500) }; error("не нашли «$text»: ${texts().take(30)}") }

    /** Кнопка окна подтверждения: такая же подпись бывает и на экране под ним. */
    private fun confirm(title: String, text: String) {
        need(By.text(title), "вопрос «$title»", 10_000); SystemClock.sleep(700)
        val at = checkNotNull(top(title)).visibleBounds
        val b = device.findObjects(By.text(text)).map { it.visibleBounds }.minBy { abs(it.centerX() - at.centerX()) + abs(it.centerY() - at.centerY()) }
        check(goTo(b)) { "не дошли до «$text» в окне, фокус: ${focusWords()}" }
        tap(ok, 1_500)
    }

    /** «Моё» на вкладке [tab]; фокус — на ней. */
    private fun my(tab: String) {
        scope.open(Section.My); SystemClock.sleep(1_500)
        fun now() = tabs.indexOfFirst { focusWords().startsWith(it) }
        repeat(9) { val at = now(); check(at >= 0) { "фокус не на вкладке: ${focusWords()}" }; if (tabs[at] == tab) return SystemClock.sleep(3_000); tap(if (tabs.indexOf(tab) > at) right else left, 500) }
        error("не дошли до вкладки «$tab»: ${focusWords()}")
    }

    /** ↓ до конца сетки, но не больше [max] рядов: что было в фокусе. */
    private fun walkDown(max: Int): List<String> {
        val seen = mutableListOf<String>()
        while (seen.size < max) {
            tap(down, 900)
            // страница могла ещё грузиться: у края ждём и пробуем ещё раз
            if (focusWords() == seen.lastOrNull()) { SystemClock.sleep(4_000); tap(down, 900) }
            val words = focusOnScreen("ряд ${seen.size + 1}")
            check(!railIsOpen()) { "ряд ${seen.size + 1}: раскрылось меню" }
            if (words == seen.lastOrNull()) return seen
            seen += words
        }
        return seen
    }

    /** ↓ по панели фильтров до варианта, похожего на [what], и OK. Возвращает его подпись. */
    private fun chip(what: Regex): String {
        repeat(40) { val w = focusWords().substringBefore(" / "); if (what.matches(w)) { tap(ok, 700); return w }; tap(down, 350) }
        error("нет варианта ${what.pattern}; фокус: ${focusWords()}; на экране: ${texts().take(30)}")
    }

    /** Каждый фильтр по очереди; «Сбросить фильтры» возвращает всё. Возвращает, что ответил сервер. */
    private fun filters(list: String, title: String): String {
        val all = server.until("asked $list", "список открыт") { it.substringBefore(' ').toInt() > 0 }.substringBefore(' ').toInt()
        val seen = mutableListOf("всего $all")
        val kinds = listOf("types" to Regex("ТВ|О?ОNA|ONA|WEB|OVA|OAD|Фильм|Дорама|Спешл"), "years" to Regex("\\d{4}"), "age_ratings" to Regex("\\d{1,2}\\+"), "genres" to Regex("[А-ЯЁ][а-яё]+.*"))
        for ((kind, look) in kinds) {
            choose("Фильтры")
            need(By.text(title), "панель «$title»", 10_000)
            need(By.text("Жанры"), "варианты фильтров", 20_000); SystemClock.sleep(1_000)
            val chosen = chip(look)
            if (kind == "types") shot("filters-$list")
            tap(back, 1_500)
            val answer = server.until("asked $list", "фильтр «$chosen»") { "$kind=" in it }
            val n = answer.substringBefore(' ').toInt()
            SystemClock.sleep(2_000)
            // значения фильтров у коллекций общие для всех пяти (так их отдаёт сайт): в этой может не быть ничего
            val nothing = n == 0 && list == "collections" && has(By.textContains("Ничего не нашлось"))
            check(n in 1..all || nothing) { "«$chosen»: $answer из $all; ${texts().take(12)}" }
            check(has(By.text("1"))) { "на кнопке нет числа фильтров: ${texts().take(12)}" }
            if (kind == "years") {
                val other = texts().filter { Regex("\\d{4} • .*").matches(it) && !it.startsWith(chosen) }
                check(other.isEmpty()) { "год $chosen, а на экране $other" }
            }
            focusOnScreen("после фильтра «$chosen»")
            seen += "$chosen → $n"
            // сбрасываем там же, в панели
            choose("Фильтры"); need(By.text("Сбросить фильтры"), "«Сбросить фильтры»", 10_000); SystemClock.sleep(1_000)
            choose("Сбросить фильтры"); tap(back, 1_500)
            server.until("asked $list", "после сброса") { "=" !in it.replace(Regex("page=\\d+"), "") && it.startsWith("$all ") }
            SystemClock.sleep(1_500)
        }
        return seen.joinToString("; ")
    }

    /** Этот зритель аниме не смотрел: на странице «Смотреть», а не «Продолжить». */
    private fun notStarted(alias: String) {
        home(); link("anilibertytv://release/$alias"); need(By.text("Смотреть"), "«Смотреть»"); SystemClock.sleep(3_000)
        check(!has(By.textStartsWith("Продолжить"))) { "чужой прогресс: ${texts().take(12)}" }
    }

    @Test fun accountEverything() {
        val alias = checkNotNull(args.getString("alias")); val ep3 = checkNotNull(args.getString("ep3"))
        val season = checkNotNull(args.getString("season")); val last = checkNotNull(args.getString("last"))
        fun seconds(answer: String) = answer.substringBefore(' ').toIntOrNull() ?: -1
        home() // первый запуск: вопрос о краях экрана

        item("46.3", "Вход по коду: просмотр гостя в аккаунт не переходит") {
            play(alias, ep3, 300, "серия")
            val at = position()
            device.pressHome(); SystemClock.sleep(3_000)
            check(server.ask("time $ep3") == "none") { "сервер уже знает о серии" }
            home(); scope.open(Section.Login)
            need(By.text("Ждём подтверждения на сайте…"), "код"); shot("46.3-code")
            server.ask("confirm")
            need(By.text("Вы вошли"), "«Вы вошли»"); shot("46.3-welcome")
            SystemClock.sleep(40_000) // очередь уходит через 30 с
            check(server.ask("time $ep3") == "none") { "просмотр гостя ушёл в аккаунт: ${server.ask("time $ep3")}" }
            notStarted(alias); shot("46.3-own")
            "гостем до $at с, в аккаунте и на экране — ничего"
        }
        item("41.3a", "«Моё»: при прокрутке вниз подгружаются новые страницы, фокус не теряется") {
            home(); my("Избранное")
            val fav = walkDown(12); shot("41.3a-favorites")
            val asked = server.ask("asked favorites")
            check(fav.size >= 6 && fav.distinct().size == fav.size && "page=2" in asked) { "рядов ${fav.size}, сервер: $asked; ${fav.map { it.take(30) }}" }
            my("Смотрю")
            val col = walkDown(12)
            check(col.size >= 6 && col.distinct().size == col.size && "page=2" in server.ask("asked collections")) { "«Смотрю»: рядов ${col.size}; ${server.ask("asked collections")}" }
            my("История")
            val his = walkDown(12); shot("41.3a-history")
            check(his.size >= 5 && his.distinct().size == his.size && "page=2" in server.ask("asked history")) { "«История»: рядов ${his.size}; ${server.ask("asked history")}" }
            "рядов: избранное ${fav.size}, «Смотрю» ${col.size}, история ${his.size}"
        }
        item("41.3b", "Каталог: при прокрутке вниз подгружаются новые страницы, фокус не теряется") {
            home(); scope.open(Section.Catalog); tap(right, 1_000); repeat(2) { tap(right) } // мимо фильтров — к карточкам
            val rows = walkDown(16); shot("41.3b-catalog")
            check(rows.size == 16 && rows.distinct().size == 16) { "рядов ${rows.size}: ${rows.map { it.take(30) }}" }
            "16 рядов, последний «${rows.last().take(40)}»"
        }
        item("43.10", "Избранное: фильтры по типу, году, возрасту и жанру, «Сбросить фильтры»") {
            home(); my("Избранное"); filters("favorites", "Фильтры избранного")
        }
        item("43.2", "Коллекции: «Фильтры коллекций» работают") {
            home(); my("Смотрю"); filters("collections", "Фильтры коллекций")
        }
        item("43.11", "История: фильтры по периоду и статусу") {
            home(); my("История")
            // под узким постером остаётся «Эпизод 3»: «просмотрен» не помещается никогда, время «8:03» — как повезёт с цифрами.
            // Поэтому смотрим, какие аниме на экране (название идёт сразу за подписью), а не только подписи
            fun marks() = texts().filter { it.startsWith("Эпизод ") }
            fun names() = texts().zipWithNext().filter { it.first.startsWith("Эпизод ") }.map { it.second }.toSet()
            fun hasTime(s: String) = Regex("\\d:\\d\\d").containsMatchIn(s)
            tap(up, 700)
            choose("Все эпизоды"); choose("Не досмотрены"); SystemClock.sleep(3_000)
            val half = server.ask("asked history"); val a = marks(); val open = names(); shot("43.11-unwatched")
            check("status=unwatched" in half && open.size > 3 && a.none { "просмотрен" in it }) { "$half; $a; $open" }
            choose("Не досмотрены"); choose("Просмотрены"); SystemClock.sleep(3_000)
            val done = server.ask("asked history"); val b = marks(); val seen = names(); shot("43.11-watched")
            check("status=watched" in done && seen.size > 3 && b.none(::hasTime) && open.none { it in seen }) { "$done; $b; $open; $seen" }
            choose("За всё время"); choose("За неделю"); SystemClock.sleep(3_000)
            val week = server.ask("asked history")
            check("period=week" in week && "status=watched" in week && seconds(week) in 1..seconds(done)) { week }
            choose("За неделю"); choose("За всё время"); choose("Просмотрены"); choose("Все эпизоды"); SystemClock.sleep(3_000)
            val all = server.ask("asked history")
            check("status" !in all && "period" !in all && seconds(all) >= seconds(half) + seconds(done)) { "после сброса: $all" }
            "не досмотрены: $half; просмотрены: $done; за неделю: $week; всё: $all"
        }
        item("54.1", "♥, коллекция и оценка на странице аниме доходят до сервера") {
            link("anilibertytv://release/$season"); need(By.desc("В коллекцию"), "страница аниме"); SystemClock.sleep(3_000)
            val before = server.ask("marks $season")
            check(goTo(checkNotNull(top("В коллекцию")).visibleBounds)); tap(left, 700)
            check(Regex("[\\d\\s]+").matches(focusWords())) { "фокус не на ♥: ${focusWords()}" }
            tap(ok, 1_000)
            server.until("marks $season", "♥") { "fav=true" in it }
            tap(right, 700); tap(ok, 1_500); choose("Запланировано")
            server.until("marks $season", "коллекция") { "col=PLANNED" in it }
            choose("Оценить"); tap(ok, 1_500)
            need(By.text("Ваша оценка 10"), "оценка", 10_000)
            val after = server.until("marks $season", "оценка") { "score=10" in it }
            "$before → $after"
        }
        item("54.2", "Прогресс вошедшего доходит до сервера") {
            play(season, last, 500, "серия")
            val at = position()
            device.pressHome()
            // не по таймеру через 30 с: в фоне Android замораживает приложение раньше
            "остановились на $at с, на сервере ${server.until("time $last", "прогресс после «Домой»", 12_000) { seconds(it) >= at - 10 }}"
        }
        item("46.1", "Карточка «Продолжить» на главном экране ТВ есть у вошедшего") {
            SystemClock.sleep(25_000)
            val card = checkNotNull(programs().firstOrNull { it.startsWith("c:") }) { "карточки нет" }
            check(last in card) { "первая карточка — не то, что смотрели: $card" }
            card.substringBefore(" | content").take(200)
        }
        item("54.3", "Смотрели на другом устройстве — телевизор предлагает продолжить оттуда") {
            stop(); server.ask("watch $last 900"); SystemClock.sleep(2_000)
            home(); SystemClock.sleep(8_000)
            link("anilibertytv://release/$season?episode=$last")
            need(By.textStartsWith("Продолжить с "), "вопрос «Продолжить с …»", 60_000)
            val asked = texts().first { it.startsWith("Продолжить с ") }
            check(Regex("Продолжить с (15:0\\d|14:5\\d)").matches(asked)) { "на другом устройстве 15:00, а предлагает «$asked»" }
            asked
        }
        item("54.3b", "Смотрели на другом устройстве — карточка главного экрана ТВ включает с нового места") {
            stop(); server.ask("watch $last 1100"); SystemClock.sleep(2_000)
            link("anilibertytv://release/$season?episode=$last&t=900&src=tvhome")
            val from = awaitProgress(1_000, 60_000)
            check(from in 1_095..1_250) { "на другом устройстве 18:20, а серия идёт с $from с" }
            "на карточке 15:00, на другом устройстве 18:20, серия идёт с $from с"
        }
        item("54.4a", "Без интернета: «Моё» и отметки на месте, сеть вернулась — плашка уходит") {
            home(); my("Избранное"); SystemClock.sleep(2_000)
            tap(down, 700); val card = focusWords()
            stop(); offline(); start(); need(Section.Home.ready, "главная", 60_000); opened(Section.Home); SystemClock.sleep(10_000)
            my("Избранное"); shot("54.4a-offline")
            check(has(By.textContains("Нет соединения"))) { "нет плашки: ${texts().take(12)}" }
            tap(down, 700)
            check(focusWords().take(20) == card.take(20)) { "было «$card», без сети «${focusWords()}»" }
            online()
            check(device.wait(Until.gone(By.textContains("Нет соединения")), 60_000) == true) { "плашка висит 60 с" }
            SystemClock.sleep(3_000)
            "первая карточка «${card.take(40)}», после сети фокус: ${focusOnScreen("после сети").take(40)}"
        }
        item("54.4b", "Сброс прогресса без интернета доходит до аккаунта, когда сеть вернулась") {
            check(server.ask("time $last") != "none") { "на сервере прогресса и не было" }
            link("anilibertytv://release/$season"); need(By.textContains("Продолжить"), "страница аниме"); SystemClock.sleep(3_000)
            offline()
            repeat(6) { if (!focusWords().startsWith("Эпизод") && "Эпизод " !in focusWords()) tap(down, 900) }
            hold(ok, 1_200); shot("54.4b-menu")
            choose("Сбросить прогресс"); choose("Сбросить"); SystemClock.sleep(2_000)
            check(server.ask("time $last") != "none") { "сервер узнал без интернета?" }
            online()
            server.until("time $last", "сброс", 90_000) { it == "none" }
            home(); SystemClock.sleep(6_000)
            link("anilibertytv://release/$season"); need(By.text("Смотреть"), "«Смотреть» вместо «Продолжить»"); SystemClock.sleep(3_000)
            check(!has(By.textStartsWith("Продолжить"))) { "прогресс вернулся: ${texts().take(12)}" }
            "сервер и телевизор — без прогресса"
        }
        item("54.5", "Профиль: никнейм, реклама и закрытие чужой сессии") {
            home(); scope.open(Section.Login); SystemClock.sleep(3_000); shot("54.5-profile")
            choose("Сменить никнейм"); SystemClock.sleep(1_000); shot("54.5-form")
            sh("input text Kitsune"); SystemClock.sleep(700); sh("input keyevent 66")
            need(By.text("Никнейм был успешно обновлен!"), "подсказка о никнейме", 15_000)
            check("Сменить никнейм" in focusWords()) { "после сохранения фокус: ${focusWords()}" }
            val ads = server.ask("ads")
            tap(right, 1_000) // правая колонка
            choose("Показывать видео рекламу")
            val now = server.until("ads", "переключатель рекламы") { it != ads }
            scrollTo("Закрыть")
            choose("Закрыть"); choose("Да, закрыть")
            need(By.text("Других активных сессий нет"), "сессия закрыта", 15_000)
            focusOnScreen("после закрытия сессии")
            "реклама: $ads → $now; никнейм ${texts().firstOrNull { "Kitsune" in it }}"
        }
        item("54.6", "Сессию закрыли на сайте: при запуске «Сессия закончилась», в меню — «Войти»") {
            stop(); server.ask("close")
            start(); need(By.text("Сессия закончилась"), "подсказка", 60_000); shot("54.6-expired")
            home(); scope.open(Section.My)
            check(has(guest)) { "«Моё» не гостя: ${texts().take(12)}" }
            scope.open(Section.Login)
            check(has(By.text("Войти в аккаунт"))) { "не экран входа: ${texts().take(12)}" }
            "подсказка есть, дальше — гость"
        }
        item("54.7", "Вход по паролю с обычной клавиатуры: неверный пароль, потом верный") {
            choose("Войти по паролю"); SystemClock.sleep(1_500)
            fun type(text: String) { sh("input text $text"); SystemClock.sleep(700); sh("input keyevent 66"); SystemClock.sleep(1_000) }
            type("animeshnik"); type("wrong12")
            need(By.text("Неверный логин или пароль"), "ошибка", 15_000); shot("54.7-wrong")
            type("secret1")
            need(By.text("Вы вошли"), "«Вы вошли»", 20_000)
            home(); my("Избранное"); val first = walkDown(1)
            "вошли; первая карточка ${first.first().take(40)}"
        }
        item("54.8", "Выход: «Моё» пусто, на экранах и главном экране ТВ — только просмотр гостя") {
            scope.open(Section.Login); SystemClock.sleep(2_000)
            scrollTo("Выйти из аккаунта"); choose("Выйти из аккаунта"); shot("54.8-ask"); confirm("Выйти из аккаунта?", "Выйти из аккаунта")
            check(device.wait(Until.gone(By.text("Сменить никнейм")), 15_000) == true) { "профиль не закрылся: ${texts().take(12)}" }
            SystemClock.sleep(3_000)
            home(); scope.open(Section.My)
            check(has(guest)) { "«Моё» не гостя: ${texts().take(12)}" }
            link("anilibertytv://release/$alias?episode=$ep3")
            need(By.textStartsWith("Продолжить с "), "прогресс на устройстве", 60_000)
            val asked = texts().first { it.startsWith("Продолжить с ") }
            stop(); start(); SystemClock.sleep(25_000)
            val cards = programs().filter { it.startsWith("c:") }
            check(cards.size == 1 && ep3 in cards.first()) { "карточки не гостя: $cards" }
            asked
        }
        item("54.9", "Другой аккаунт: истории гостя и первого аккаунта в нём нет") {
            server.ask("switch")
            home(); scope.open(Section.Login)
            need(By.text("Ждём подтверждения на сайте…"), "код")
            server.ask("confirm")
            need(By.text("Вы вошли"), "«Вы вошли»"); SystemClock.sleep(40_000)
            check(server.ask("sizes") == "0 0 0") { "в новый аккаунт что-то ушло: ${server.ask("sizes")}" }
            notStarted(alias); shot("54.9-second")
            home(); scope.open(Section.My); SystemClock.sleep(3_000)
            check(!has(guest)) { "не вошли: ${texts().take(12)}" }
            val cards = programs().filter { it.startsWith("c:") }
            check(cards.isEmpty()) { "карточки чужие: $cards" }
            "избранное, коллекции и просмотр пусты"
        }
    }
}

/** Случайный пульт вошедшего зрителя: те же правила, что у [ReportsWalk], но с профилем, «Моё» и ♥. */
@RunWith(AndroidJUnit4::class)
class ReportsAccountWalk : ReportsWalk() {
    private val server = AccountServer({ host(it) }) { sh("getprop debug.reports.answer").trim() }

    /** Случайные нажатия могли и выйти из аккаунта: тогда входим снова. */
    override fun prepareWalk() {
        scope.open(Section.Login)
        if (has(By.text("Войти в аккаунт"))) {
            need(By.text("Ждём подтверждения на сайте…"), "код")
            server.ask("confirm")
            need(By.text(Pattern.compile("Вы вошли")), "«Вы вошли»")
        }
        home()
    }
}
