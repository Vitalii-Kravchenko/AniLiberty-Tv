package com.anilibertytv.box.baselineprofile

import android.view.KeyEvent
import androidx.benchmark.macro.MacrobenchmarkScope
import androidx.test.uiautomator.By
import androidx.test.uiautomator.BySelector
import androidx.test.uiautomator.Until
import java.util.regex.Pattern

/** Пакет приложения: release и сборки для замеров — без суффикса. */
const val PACKAGE = "com.anilibertytv.box"

/**
 * Сценарии пультом, общие для профиля, замеров и проверки перед релизом. Всё — только D-pad, OK
 * и Назад, как у человека с пультом. Каждый экран ждём по тексту, который есть только на нём:
 * не открылся — сценарий падает с его названием. Раньше сценарий шёл дальше вслепую, и «Каталог»
 * молча ни разу не открылся ни в профиле, ни в проверке перед релизом.
 */
internal fun MacrobenchmarkScope.key(code: Int, times: Int = 1, pauseMs: Long = 250) {
    repeat(times) {
        device.pressKeyCode(code)
        device.waitForIdle(1_000)
        Thread.sleep(pauseMs)
    }
}

internal fun MacrobenchmarkScope.down(times: Int = 1) = key(KeyEvent.KEYCODE_DPAD_DOWN, times)
internal fun MacrobenchmarkScope.up(times: Int = 1) = key(KeyEvent.KEYCODE_DPAD_UP, times)
internal fun MacrobenchmarkScope.right(times: Int = 1) = key(KeyEvent.KEYCODE_DPAD_RIGHT, times)
internal fun MacrobenchmarkScope.left(times: Int = 1) = key(KeyEvent.KEYCODE_DPAD_LEFT, times)
internal fun MacrobenchmarkScope.ok() = key(KeyEvent.KEYCODE_DPAD_CENTER, pauseMs = 1_000)
internal fun MacrobenchmarkScope.back() = key(KeyEvent.KEYCODE_BACK, pauseMs = 1_000)

/** Разделы бокового меню — в том же порядке — и что видно, когда раздел открылся и загрузился. */
internal enum class Section(val label: String, val ready: BySelector) {
    // поиск помнит запрос: вернулись в раздел — сразу результаты
    Search("Поиск", By.text(Pattern.compile("Популярное|Результаты"))),
    // первый слайд может быть рекламным — без «Смотреть» и «Подробнее»; ряд под ним есть всегда
    Home("Главная", By.text(Pattern.compile("Новые эпизоды|Продолжить просмотр|Подробнее"))),
    Catalog("Каталог", By.text(Pattern.compile(".*\\d.релиз(а|ов)?"))),
    Schedule("Расписание", By.text("Расписание выхода серий")),
    // гость или вошедший (вкладки)
    My("Моё", By.text(Pattern.compile("Ваше избранное и история — после входа|Избранное|Загружено"))),
    Genres("Жанры", By.textContains("Франшизы")),
    Settings("Настройки", By.text("Сеть и зеркала")),
    // после входа на этом месте профиль
    Login("Войти", By.text(Pattern.compile("Войти в аккаунт|Сменить никнейм"))),
}

/** Ждём экран; не появился — падаем и называем, что на экране вместо него. */
internal fun MacrobenchmarkScope.waitFor(ready: BySelector, what: String, timeoutMs: Long = 30_000) {
    if (device.wait(Until.hasObject(ready), timeoutMs) == true) return
    val seen = runCatching { device.findObjects(By.text(Pattern.compile(".+"))).mapNotNull { it.text }.take(25) }.getOrDefault(emptyList())
    error("$what не открылся за ${timeoutMs / 1000} с. На экране: $seen")
}

/** Раздел, который открыт сейчас: с него начинает фокус, когда заходим в боковое меню. */
private var current = Section.Home

/** Раздел открылся не через [open]: перезапуск, «Назад» на главную. */
internal fun opened(section: Section) { current = section }

/** Отметка в журнале эмулятора: по ней видно, где сценарий встал (release-check.sh). */
internal fun step(what: String) { android.util.Log.i("ReleaseCheck", what) }

/** Подписи пунктов видны, только когда фокус в меню и оно раскрыто. */
private val railOpen = By.text(Section.Schedule.label)

/**
 * Раздел через боковое меню: ← до меню, ↑/↓ до пункта, OK и ждём сам экран. Шаги считаем от
 * открытого раздела: фокус по дереву доступности узнавать нельзя — UiAutomator держит его в кеше
 * и после нажатия ещё отдаёт прежний пункт.
 */
internal fun MacrobenchmarkScope.open(section: Section) {
    step("раздел «${section.label}»")
    repeat(12) { if (!device.hasObject(railOpen)) left() }
    check(device.wait(Until.hasObject(railOpen), 3_000) == true) { "боковое меню не открылось перед «${section.label}»" }
    val steps = section.ordinal - current.ordinal
    if (steps > 0) down(steps) else up(-steps)
    ok()
    waitFor(section.ready, "раздел «${section.label}»")
    current = section
    // меню закрывается не сразу: следующий open() решил бы, что оно уже открыто, и нажал бы OK на экране
    check(device.wait(Until.gone(railOpen), 12_000) == true) { "«${section.label}»: меню осталось открытым" }
}

/**
 * Запуск до главной: ждём, пока она загрузится и уйдёт заставка; при первом запуске отвечаем на
 * вопрос о краях экрана («Все уголки видны») и о сезонном оформлении («Оставить»).
 */
internal fun MacrobenchmarkScope.startToHome(launch: () -> Unit = { startActivityAndWait() }) {
    step("запуск")
    pressHome()
    launch()
    step("запустилось")
    waitFor(By.text(Pattern.compile("Новые эпизоды|Продолжить просмотр|Подробнее|Все уголки видны|Оставить")), "главная", 60_000)
    current = Section.Home
    // главная уже собрана, но поверх ещё заставка, и кнопки она не пропускает (на эмуляторе — дольше
    // 10 с): жмём ←, пока не раскроется меню, и возвращаемся на «Смотреть»
    val until = System.currentTimeMillis() + 40_000
    val corners = By.text("Все уголки видны")
    val season = By.text("Оставить")
    while ((device.hasObject(season) || !device.hasObject(railOpen)) && System.currentTimeMillis() < until) {
        // вопрос о краях экрана — когда заставка ушла: фокус на «Все уголки видны»
        // часы перевели вперёд — приложение проверило обновление и показывает окно
        when {
            // следом за ним всегда второй вопрос: ← в промежутке раскрыло бы меню под его окном
            device.hasObject(corners) -> { ok(); device.wait(Until.hasObject(season), 5_000) }
            device.hasObject(season) -> ok()
            device.hasObject(By.text("Позже")) -> back()
            else -> left()
        }
    }
    check(device.hasObject(railOpen)) { "главная не отвечает на кнопки: заставка не закончилась за 40 с" }
    step("главная отвечает на кнопки")
    right()
    // меню закрывается не сразу: пока его подписи на экране, open() решил бы, что оно уже открыто
    check(device.wait(Until.gone(railOpen), 5_000) == true) { "боковое меню не закрылось по →" }
}

/** Главная: вниз по рядам, в каждом — несколько карточек вправо, затем обратно к hero. */
internal fun MacrobenchmarkScope.browseHome(rows: Int = 6) {
    repeat(rows) {
        down()
        right(4)
    }
    up(rows)
}

/** Все экраны, до которых гость доходит пультом. Главная уже открыта ([startToHome]). */
internal fun MacrobenchmarkScope.browseScreens() {
    browseCatalog()
    browseSchedule()
    browseGenres()
    open(Section.My)
    browseSettings()
    browseSearch()
    // вход — во весь экран: Назад возвращает в приложение
    open(Section.Login)
    back()
}

/**
 * Кнопка коллекции есть только на странице релиза: по «Эпизодам» её не отличить от плеера. Ищем по описанию:
 * рядом с «Продолжить Э1 · 0:40» слово не помещается, и от кнопки остаётся значок ([ButtonLine] в приложении).
 */
private val releaseReady = By.desc("В коллекцию")

/** «Каталог»: сетка вниз и вверх, карточка → релиз → список эпизодов и плеер. */
private fun MacrobenchmarkScope.browseCatalog() {
    open(Section.Catalog)
    // фокус на «Сортировке» в панели фильтров; → — сетка результатов
    right()
    down(4)
    right(3)
    up(3)
    ok()
    waitFor(releaseReady, "релиз")
    // фокус на «Смотреть», справа от неё — «Эпизоды»
    right()
    ok()
    waitFor(By.text(Pattern.compile("Сначала (первые|новые)")), "список эпизодов")
    down(2)
    back()
    waitFor(releaseReady, "релиз после списка эпизодов")
    left()
    ok()
    browsePlayer()
    // первое «Назад» закрывает панель управления, а если она уже погасла — показывает её; плеер
    // закрывает второе. Панель гаснет через 4 с: ждать между ними дольше — «Назад» снова её покажет
    repeat(4) { if (!device.hasObject(releaseReady)) { back(); device.wait(Until.hasObject(releaseReady), 2_000) } }
    waitFor(releaseReady, "релиз после плеера")
    down(4)
    right(3)
    back()
    waitFor(Section.Catalog.ready, "каталог после релиза")
}

/** Плеер: дождаться видео, перемотка, панель эпизодов. Реклама в сборке для эмулятора выключена. */
private fun MacrobenchmarkScope.browsePlayer() {
    Thread.sleep(3_000)
    device.findObject(By.text("Сначала"))?.let { right(); ok() }
    val controls = By.desc("Назад на 10 секунд")
    // управление само прячется через несколько секунд: OK показывает его снова
    repeat(4) { if (device.wait(Until.hasObject(controls), 4_000) != true) ok() }
    waitFor(controls, "плеер")
    check(!device.hasObject(By.textContains("Не удалось открыть эпизод"))) { "плеер не открыл эпизод" }
    right(3)
    left()
}

/** «Расписание»: по дням и вниз по карточкам. */
private fun MacrobenchmarkScope.browseSchedule() {
    open(Section.Schedule)
    right(2)
    down(3)
    up(3)
}

/** «Жанры»: жанр с его релизами, «Франшизы» и страница франшизы. */
private fun MacrobenchmarkScope.browseGenres() {
    open(Section.Genres)
    down(2)
    up()
    ok()
    waitFor(Section.Catalog.ready, "жанр")
    down(2)
    back()
    waitFor(Section.Genres.ready, "жанры после жанра")
    // заходим в раздел заново — фокус на первой вкладке, → «Франшизы»
    open(Section.Genres)
    right()
    Thread.sleep(2_000)
    down()
    ok()
    waitFor(By.text("Сезоны и части"), "франшиза")
    down(2)
    back()
    waitFor(Section.Genres.ready, "жанры после франшизы")
}

/** «Настройки»: фокус на разделе сразу показывает его справа — проходим все сверху вниз. */
private fun MacrobenchmarkScope.browseSettings() {
    open(Section.Settings)
    down(9)
    waitFor(By.text("Проверить сейчас"), "«О приложении» в настройках", 10_000)
}

/** «Поиск»: «маг» своей клавиатурой (фокус начинается на «й») и результаты. */
private fun MacrobenchmarkScope.browseSearch() {
    open(Section.Search)
    down(2); right(3); ok()
    up(); ok()
    up(); right(3); ok()
    waitFor(By.text("Результаты"), "результаты поиска")
}
