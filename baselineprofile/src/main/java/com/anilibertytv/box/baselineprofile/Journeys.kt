package com.anilibertytv.box.baselineprofile

import android.view.KeyEvent
import androidx.benchmark.macro.MacrobenchmarkScope
import androidx.test.uiautomator.By
import androidx.test.uiautomator.BySelector
import androidx.test.uiautomator.StaleObjectException
import androidx.test.uiautomator.UiObject2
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
    Search("Поиск", By.text("Популярное")),
    Home("Главная", By.text("Подробнее")),
    Catalog("Каталог", By.text(Pattern.compile(".*\\d.релиз(а|ов)?"))),
    Schedule("Расписание", By.text("Расписание выхода серий")),
    My("Моё", By.text("Ваше избранное и история — после входа")),
    Genres("Жанры", By.textContains("Франшизы")),
    Settings("Настройки", By.text("Сеть и зеркала")),
    Login("Войти", By.text("Войти в аккаунт")),
}

/** Ждём экран; не появился — падаем и называем, что на экране вместо него. */
internal fun MacrobenchmarkScope.waitFor(ready: BySelector, what: String, timeoutMs: Long = 30_000) {
    if (device.wait(Until.hasObject(ready), timeoutMs) == true) return
    val seen = runCatching { device.findObjects(By.text(Pattern.compile(".+"))).mapNotNull { it.text }.take(25) }.getOrDefault(emptyList())
    error("$what не открылся за ${timeoutMs / 1000} с. На экране: $seen")
}

/** Элемент с фокусом: самый маленький из отмеченных, чтобы не принять за него весь экран. */
private fun MacrobenchmarkScope.focused(): UiObject2? =
    device.findObjects(By.focused(true)).minByOrNull { it.visibleBounds.run { width() * height() } }

/** Какой пункт бокового меню в фокусе; null — фокус не в меню. */
private fun MacrobenchmarkScope.railSection(): Section? = try {
    focused()?.let { f -> Section.entries.firstOrNull { f.contentDescription == it.label || f.hasObject(By.desc(it.label)) } }
} catch (_: StaleObjectException) {
    null // меню как раз перерисовалось — спросим ещё раз
}

/** Раздел через боковое меню: ← до меню, ↑/↓ до пункта, OK и ждём сам экран. */
internal fun MacrobenchmarkScope.open(section: Section) {
    repeat(14) { if (railSection() == null) left() }
    repeat(14) {
        val at = railSection()
        if (at != null && at != section) { if (at.ordinal < section.ordinal) down() else up() }
    }
    check(railSection() == section) { "не дошли до «${section.label}» в боковом меню: фокус на ${railSection()?.label}" }
    ok()
    waitFor(section.ready, "раздел «${section.label}»")
}

/**
 * Запуск до главной: заставка, при первом запуске — вопрос о краях экрана («Все уголки видны»),
 * затем ждём, пока загрузится главная.
 */
internal fun MacrobenchmarkScope.startToHome() {
    pressHome()
    startActivityAndWait()
    device.wait(Until.findObject(By.text("Все уголки видны")), 8_000)?.let {
        device.pressKeyCode(KeyEvent.KEYCODE_DPAD_CENTER)
        device.waitForIdle()
    }
    waitFor(By.textContains("Смотреть"), "главная", 40_000)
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

/** «Каталог»: сетка вниз и вверх; первая карточка → релиз → эпизоды и плеер. */
private fun MacrobenchmarkScope.browseCatalog() {
    open(Section.Catalog)
    // фокус на «Сортировке» в панели фильтров; → — сетка результатов
    right()
    down(4)
    right(3)
    up(5)
    left(3)
    ok()
    val episodes = By.desc("Эпизоды")
    waitFor(episodes, "релиз")
    down(4)
    right(3)
    up(4)
    left(4)
    // «Смотреть» → «Эпизоды»
    right()
    ok()
    waitFor(By.text(Pattern.compile("Сначала (первые|новые)")), "список эпизодов")
    down(2)
    back()
    waitFor(episodes, "релиз после списка эпизодов")
    left(2)
    ok()
    browsePlayer()
    back()
    // панель управления закрывается первым «Назад», плеер — вторым
    if (device.wait(Until.hasObject(episodes), 5_000) != true) back()
    waitFor(episodes, "релиз после плеера")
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
    waitFor(By.text("Команда AniLiberty"), "«О приложении» в настройках", 10_000)
}

/** «Поиск»: «маг» своей клавиатурой (фокус начинается на «й») и результаты. */
private fun MacrobenchmarkScope.browseSearch() {
    open(Section.Search)
    down(2); right(3); ok()
    up(); ok()
    up(); right(3); ok()
    waitFor(By.text("Результаты"), "результаты поиска")
}
