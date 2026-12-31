package com.anilibertytv.box.baselineprofile

import android.graphics.Rect
import android.os.Build
import android.os.SystemClock
import android.util.Log
import android.view.InputDevice
import android.view.KeyCharacterMap
import android.view.KeyEvent
import androidx.benchmark.macro.MacrobenchmarkScope
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.BySelector
import androidx.test.uiautomator.StaleObjectException
import androidx.test.uiautomator.UiObject2
import androidx.test.uiautomator.Until
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.regex.Pattern
import kotlin.math.abs

/**
 * Пункты из отчётов и чек-листа (docs/device-checklist.md), которые можно проверить без приставки: гость,
 * пульт, живые данные сайта. Каждый пункт пишет строку «OK» или «НЕТ» в журнал с меткой REPORTS и снимок
 * экрана; провал одного пункта остальным не мешает. Запуск — workflow «Проверка по отчётам».
 */
abstract class ReportsBase {
    private val inst = InstrumentationRegistry.getInstrumentation()
    protected val args = InstrumentationRegistry.getArguments()
    protected val scope = MacrobenchmarkScope(PACKAGE, true)
    protected val device get() = scope.device
    private val failed = mutableListOf<String>()
    protected val shots = File("/sdcard/Download/reports")

    /** Без этого аргумента (профиль запуска, замеры) проверки пропускаются: они долгие и выключают сеть. */
    private val asked = args.getString("reports") == "1"

    @Before fun prepare() {
        assumeTrue("только из workflow «Проверка по отчётам»", asked)
        sh("mkdir -p $shots")
        sh("cmd package compile -m speed-profile -f $PACKAGE")
        online()
        launcherTips()
    }

    @After fun finish() {
        if (!asked) return
        runCatching { online() }
        assertTrue("Не прошли: $failed", failed.isEmpty())
    }

    protected fun sh(cmd: String): String = device.executeShellCommand(cmd)
    protected fun log(text: String) { Log.i("REPORTS", text) }
    protected fun shot(name: String) { sh("screencap -p $shots/$name.png") }

    /** Один пункт: [block] возвращает подробность для журнала или бросает исключение. */
    protected fun item(id: String, what: String, block: () -> String) {
        val wasOnline = !cut
        val r = runCatching(block)
        // пункт сорвался без сети — следующие не должны падать из-за него
        if (r.isFailure && wasOnline && cut) runCatching { online() }
        shot(id.replace(Regex("[^0-9a-zA-Z.-]"), "_"))
        r.onSuccess { log("OK  | $id | $what | $it") }
        r.onFailure {
            failed += id
            log("НЕТ | $id | $what | ${(it.message ?: "$it в ${it.stackTrace.firstOrNull { s -> "baselineprofile" in s.className }}").replace('\n', ' ').take(600)}")
        }
    }

    // ── пульт ──

    protected fun event(action: Int, code: Int, down: Long, repeat: Int) = inst.uiAutomation.injectInputEvent(
        KeyEvent(down, SystemClock.uptimeMillis(), action, code, repeat, 0, KeyCharacterMap.VIRTUAL_KEYBOARD, 0, KeyEvent.FLAG_FROM_SYSTEM, InputDevice.SOURCE_KEYBOARD), true,
    )

    /** Удержание, как у настоящего пульта: первое нажатие, через 400 мс — повторы каждые 50 мс. */
    protected fun hold(code: Int, ms: Long) {
        val down = SystemClock.uptimeMillis()
        event(KeyEvent.ACTION_DOWN, code, down, 0)
        SystemClock.sleep(400)
        var n = 1
        while (SystemClock.uptimeMillis() - down < ms) {
            event(KeyEvent.ACTION_DOWN, code, down, n++)
            SystemClock.sleep(50)
        }
        event(KeyEvent.ACTION_UP, code, down, 0)
        SystemClock.sleep(1_500)
    }

    protected fun tap(code: Int, pauseMs: Long = 700) {
        val down = SystemClock.uptimeMillis()
        event(KeyEvent.ACTION_DOWN, code, down, 0)
        event(KeyEvent.ACTION_UP, code, down, 0)
        SystemClock.sleep(pauseMs)
    }

    protected val up = KeyEvent.KEYCODE_DPAD_UP
    protected val down = KeyEvent.KEYCODE_DPAD_DOWN
    protected val left = KeyEvent.KEYCODE_DPAD_LEFT
    protected val right = KeyEvent.KEYCODE_DPAD_RIGHT
    protected val ok = KeyEvent.KEYCODE_DPAD_CENTER
    protected val back = KeyEvent.KEYCODE_BACK

    // ── что на экране ──

    protected fun fresh() { if (Build.VERSION.SDK_INT >= 34) inst.uiAutomation.clearCache() }

    /** Элемент с фокусом: самый вложенный (сам ComposeView тоже «в фокусе»). */
    protected fun focused(): UiObject2? = steady {
        fresh()
        device.findObjects(By.pkg(PACKAGE).focused(true)).lastOrNull()?.takeIf { it.className != "androidx.compose.ui.platform.ComposeView" }
    }

    protected fun UiObject2.words(): String {
        // элемент мог исчезнуть, пока его читают (StaleObjectException): это не провал пункта
        val own = runCatching { listOfNotNull(text, contentDescription) }.getOrDefault(emptyList())
        val inner = runCatching { findObjects(By.text(Pattern.compile(".+", Pattern.DOTALL))).mapNotNull { it.text } }.getOrDefault(emptyList())
        // у кнопок плеера без подписи название — описание значка, а не текст
        val icons = runCatching { findObjects(By.desc(Pattern.compile(".+", Pattern.DOTALL))).mapNotNull { it.contentDescription } }.getOrDefault(emptyList())
        return (own + inner + icons).distinct().joinToString(" / ").take(140)
    }

    /**
     * Экран перерисовался между поиском элемента и чтением — UiAutomator бросает StaleObjectException без текста.
     * Это не провал пункта: ищем заново.
     */
    protected fun <T> steady(read: () -> T): T {
        repeat(4) { try { return read() } catch (_: StaleObjectException) { SystemClock.sleep(200) } }
        return read()
    }

    protected fun focusWords(): String = focused()?.words() ?: "фокуса нет"
    protected fun focusRect(): Rect = steady { checkNotNull(focused()) { "фокуса нет" }.visibleBounds }
    protected fun texts(): List<String> { fresh(); return runCatching { device.findObjects(By.pkg(PACKAGE).text(Pattern.compile(".+", Pattern.DOTALL))).mapNotNull { it.text } }.getOrDefault(emptyList()) }
    protected fun has(s: BySelector) = run { fresh(); device.hasObject(s) }
    protected fun need(s: BySelector, what: String, ms: Long = 30_000) = scope.waitFor(s, what, ms)
    protected fun railIsOpen() = has(By.text("Расписание")) && has(By.text("Настройки"))

    /** Фокус есть и целиком на экране. */
    protected fun focusOnScreen(where: String): String {
        val r = focusRect()
        check(r.width() > 8 && r.height() > 8 && r.top >= 0 && r.bottom <= device.displayHeight && r.left >= 0 && r.right <= device.displayWidth) { "$where: фокус вне экрана $r (${focusWords()})" }
        return focusWords()
    }

    /**
     * Свернули, и система закрыла приложение: памяти не хватило. Закрывается только процесс — экран она
     * восстанавливает сама, когда приложение открывают снова.
     */
    protected fun closedBySystem() {
        device.pressHome(); SystemClock.sleep(5_000)
        fun pid() = sh("pidof $PACKAGE").trim()
        val was = pid()
        val until = SystemClock.elapsedRealtime() + 60_000
        while (pid().isNotEmpty() && SystemClock.elapsedRealtime() < until) { sh("am kill $PACKAGE"); SystemClock.sleep(2_000) }
        check(was.isNotEmpty() && pid().isEmpty()) { "процесс не закрылся: $was → ${pid()}" }
        start(); SystemClock.sleep(6_000)
    }

    /** Пультом к месту на экране: по вертикали, потом по горизонтали. */
    protected fun goTo(target: Rect): Boolean {
        repeat(30) {
            val r = focusRect()
            if (r.contains(target.centerX(), target.centerY()) || target.contains(r.centerX(), r.centerY())) return true
            val dy = target.centerY() - r.centerY(); val dx = target.centerX() - r.centerX()
            // фокус в сетке правее клавиатуры: сначала ←, иначе ↓ и ↑ ходили бы по её рядам
            val beyond = r.left > target.right + device.displayWidth / 20
            tap(if (abs(dy) > target.height() / 2 && !beyond) (if (dy > 0) down else up) else if (dx > 0) right else left, 400)
        }
        return false
    }

    // ── приложение и сеть ──

    protected fun start() { sh("am start -W -n $PACKAGE/.MainActivity") }
    protected fun stop() { sh("am force-stop $PACKAGE") }
    protected fun link(url: String) { sh("am start -W -a android.intent.action.VIEW -d $url $PACKAGE") }

    protected fun home() {
        fun open() = scope.startToHome { stop(); launcherTips(); start(); launcherTips() }
        runCatching { open() }.onFailure {
            // подсказка лаунчера всплыла уже поверх приложения — закрываем и открываем заново
            if (device.currentPackageName == PACKAGE) throw it
            log("поверх приложения ${device.currentPackageName}"); launcherTips(); open()
        }
    }

    /** Лаунчер эмулятора показывает свои подсказки («Buy and rent movies…») поверх чего угодно — закрываем. */
    protected fun launcherTips() {
        repeat(3) { (device.findObject(By.text("Dismiss")) ?: return).click(); SystemClock.sleep(1_500) }
    }

    /** Раздел настроек по номеру (порядок — SettingsSection); фокус — на первом пункте справа. */
    protected fun settings(n: Int) {
        scope.open(Section.Settings); SystemClock.sleep(1_000)
        // настройки помнят раздел, где были в прошлый раз: сначала к первому
        repeat(11) { tap(up, 200) }
        repeat(n) { tap(down, 300) }
        tap(ok, 1_500)
    }

    /** ↓, пока фокус не дойдёт до строки с таким заголовком («Заставка», а не «Заставка на паузе»; «…·» — начало). */
    protected fun toRow(text: String, max: Int = 20) {
        repeat(max) { if (focusWords().split(" / ").any { it == text || (text.endsWith("·") && it.startsWith(text)) }) return; tap(down, 450) }
        error("не дошли до «$text», фокус: ${focusWords()}; на экране: ${texts().take(15)}")
    }

    protected fun pick(text: String) = pick(By.text(text), text)
    protected fun pickStart(text: String) = pick(By.textStartsWith(text), text)

    private fun pick(what: BySelector, text: String) {
        val at = steady { checkNotNull(device.findObject(what)) { "нет «$text»: ${texts().take(60)}" }.visibleBounds }
        check(goTo(at)) { "не дошли до «$text», фокус: ${focusWords()}" }
        tap(ok, 1_500)
    }

    /** Просьба к компьютеру, на котором эмулятор (reports-check.sh): скорость сети, недоступный адрес. */
    protected fun host(cmd: String) {
        Log.i("REPORTS_HOST", cmd)
        val until = SystemClock.elapsedRealtime() + 40_000
        while (SystemClock.elapsedRealtime() < until) {
            when (val r = sh("getprop debug.reports.host").trim()) { cmd -> return; "fail $cmd" -> error("компьютер: $r"); else -> SystemClock.sleep(500) }
        }
        error("компьютер не ответил на «$cmd»")
    }

    /** Сколько Мбит/с приходит сейчас: счётчики сетевых карт за [ms]. */
    protected fun speed(ms: Long): Double {
        val a = deviceBytes(); SystemClock.sleep(ms)
        return (deviceBytes() - a) * 8 / 1000.0 / ms
    }

    protected fun deviceBytes(): Long =
        sh("cat /proc/net/dev").lines().filter { ":" in it && "lo:" !in it && "tun" !in it }.sumOf { it.substringAfter(':').trim().split(Regex("\\s+"))[0].toLongOrNull() ?: 0 }

    private val uid by lazy { Regex("uid:(\\d+)").find(sh("pm list packages -U $PACKAGE"))?.groupValues?.get(1) }

    /** Сколько байт пришло самому приложению: эмулятор и сам качает обновления. null — система не говорит. */
    protected fun appBytes(): Long? {
        sh("dumpsys netstats").substringAfter("mAppUidStatsMap", "").lines()
            .map { it.trim().split(Regex("\\s+")) }.firstOrNull { it.size >= 5 && it[0] == uid }?.get(1)?.toLongOrNull()?.let { return it }
        // Android 14 таблицу не печатает — складываем историю по приложениям
        var ours = false; var section = false; var sum = 0L; var seen = false
        sh("dumpsys netstats --poll detail").lines().forEach { l ->
            if (l.startsWith("UID stats")) section = true else if (l.isNotEmpty() && !l[0].isWhitespace()) section = false
            if (!section) return@forEach
            if ("uid=" in l) ours = Regex("uid=(\\d+) .*tag=0x0\\b").find(l)?.groupValues?.get(1) == uid
            else if (ours) Regex("\\brb=(\\d+)").find(l)?.let { sum += it.groupValues[1].toLong(); seen = true }
        }
        return sum.takeIf { seen }
    }

    /** Сеть по умолчанию; null — сети нет. */
    private fun network(): String? = sh("dumpsys connectivity").lineSequence().firstOrNull { "Active default network" in it }
        ?.substringAfter(':')?.trim()?.takeIf { it != "none" }

    private fun network(on: Boolean) {
        sh("cmd connectivity airplane-mode ${if (on) "disable" else "enable"}")
        sh("svc wifi ${if (on) "enable" else "disable"}")
        sh("svc data ${if (on) "enable" else "disable"}")
        // у эмулятора телевизора ещё и провод — авиарежим его не трогает
        ethernet(on)
        val until = SystemClock.elapsedRealtime() + 60_000
        while (SystemClock.elapsedRealtime() < until) {
            val id = network()
            if (!on && id == null) return
            // включили — ждём, пока система проверит, что интернет есть
            if (on && id != null && agents().any { "network{$id}" in it && "&VALIDATED" in it }) return
            SystemClock.sleep(1_000)
        }
        val seen = "сеть ${network()}: ${agents().joinToString { it.take(700) }}"
        if (on && network() != null) return log("нет отметки VALIDATED: $seen")
        log("сеть не ${if (on) "включилась" else "выключилась"}: $seen; ${sh("ip -o link").lines().joinToString { it.take(60) }}; ${sh("id")}")
        error("сеть не ${if (on) "включилась" else "выключилась"}")
    }

    private fun agents() = sh("dumpsys connectivity").lines().filter { "NetworkAgentInfo{" in it }.map { it.trim() }

    /** Проводная сеть: метод скрытый, а право на него есть только у shell. */
    private fun ethernet(on: Boolean) {
        if (Build.VERSION.SDK_INT < 29) return // таких прав проверке ещё не дают
        runCatching {
            inst.uiAutomation.adoptShellPermissionIdentity()
            val manager = checkNotNull(inst.context.getSystemService("ethernet")) { "нет службы ethernet" }
            manager.javaClass.getMethod("setEthernetEnabled", Boolean::class.javaPrimitiveType).invoke(manager, on)
        }.onFailure { log("ethernet: ${it.cause ?: it}") }
        inst.uiAutomation.dropShellPermissionIdentity()
    }

    protected var cut = false
        private set
    protected fun offline() { cut = true; network(false) }
    protected fun online() { cut = false; network(true) }
}

/** Без интернета: главная, релиз, расписание, каталог, плеер, заставка и возвращение сети. */
@RunWith(AndroidJUnit4::class)
class ReportsOffline : ReportsBase() {
    private val playerError = By.text(Pattern.compile("Не удалось открыть эпизод|Эпизод временно недоступен|Нет интернета"))

    @Test fun offlineEverything() {
        home()
        // постеры главной попадают в кеш картинок, релиз и расписание — в кеш данных
        scope.browseHome(rows = 4)
        scope.open(Section.Schedule)
        SystemClock.sleep(2_000)
        val release = "anilibertytv://release/${args.getString("alias")}"
        link(release)
        need(By.desc("В коллекцию"), "релиз")
        SystemClock.sleep(4_000)

        item("40.1b", "Назад на заставке выходит из приложения") {
            stop(); sh("am start -n $PACKAGE/.MainActivity")
            SystemClock.sleep(1_200)
            tap(back, 3_000)
            check(!has(By.pkg(PACKAGE))) { "приложение осталось: ${texts().take(8)}" }
            "вышли"
        }
        offline()
        item("40.1", "Без интернета открывается главная из кеша с плашкой") {
            stop()
            val t = SystemClock.elapsedRealtime()
            start()
            need(By.textContains("Нет соединения"), "плашка", 40_000)
            val ms = SystemClock.elapsedRealtime() - t
            need(Section.Home.ready, "главная", 5_000)
            opened(Section.Home)
            "за ${ms / 100 / 10.0} с"
        }
        SystemClock.sleep(8_000)
        item("47.8a", "Без сети открывается уже открывавшийся релиз") {
            stop(); link(release)
            need(By.desc("В коллекцию"), "релиз", 30_000)
            SystemClock.sleep(3_000)
            shot("47.8a-release")
            check(has(By.textContains("Нет соединения"))) { "нет плашки: ${texts().take(12)}" }
            // медленный запуск: система отдаёт фокус первому эпизоду раньше страницы
            check("Смотреть" in focusWords() || "Продолжить" in focusWords()) { "фокус не на «Смотреть»: ${focusWords()}" }
            "открылся, плашка есть, фокус ${focusWords()}"
        }
        item("56.4", "Плеер без сети: ошибка, «Повторить» несколько раз, кнопки живые") {
            check("Смотреть" in focusWords() || "Продолжить" in focusWords()) { "фокус на релизе: ${focusWords()}" }
            tap(ok, 2_000)
            need(playerError, "ошибка плеера", 90_000)
            repeat(3) {
                check("Повторить" in focusWords()) { "фокус: ${focusWords()}" }
                tap(ok, 4_000)
                need(playerError, "ошибка после «Повторить»", 60_000)
            }
            tap(back, 2_000)
            need(By.desc("В коллекцию"), "релиз после плеера", 10_000)
            "3 раза «Повторить», фокус на месте, «Назад» выходит"
        }
        item("47.11", "Без сети «Эпизоды» открываются из сохранённой страницы") {
            stop(); link(release)
            need(By.desc("В коллекцию"), "релиз", 30_000)
            SystemClock.sleep(2_000)
            need(By.desc("Эпизоды"), "кнопка со списком серий", 10_000)
            check(goTo(device.findObject(By.desc("Эпизоды")).visibleBounds)) { "не дошли до «Эпизоды», фокус: ${focusWords()}" }
            tap(ok, 2_500)
            need(By.text("Сначала первые"), "список серий", 20_000)
            shot("47.11-episodes")
            check(has(By.textContains("Нет соединения"))) { "нет плашки: ${texts().take(12)}" }
            val where = focusOnScreen("список серий")
            check("эпизод" in where.lowercase()) { "фокус не на серии: $where" }
            tap(back, 2_000)
            need(By.desc("В коллекцию"), "релиз после списка", 10_000)
            "список и плашка есть, $where"
        }
        item("47.8b", "Без сети открывается расписание") {
            home()
            scope.open(Section.Schedule)
            SystemClock.sleep(2_000)
            check(texts().any { "эпизод" in it || "Ждём" in it }) { "нет карточек: ${texts().take(12)}" }
            "плашка: ${has(By.textContains("Нет соединения"))}"
        }
        item("56.3", "Каталог без сети: «Повторить» не мигает, фокус на месте") {
            var seen = ""
            home()
            // раздел не «готов» — там ошибка, а не счётчик релизов
            runCatching { scope.open(Section.Catalog) }
            need(By.text("Повторить"), "ошибка каталога", 40_000)
            repeat(3) {
                check("Повторить" in focusWords()) { "фокус: ${focusWords()}" }
                tap(ok, 100)
                // первые 2 с смотрим часто: меню не раскрывается, экран ошибки не пропадает
                repeat(10) { if (railIsOpen()) seen += "меню "; if (!has(By.text("Повторить"))) seen += "экран пропал "; SystemClock.sleep(150) }
                SystemClock.sleep(2_000)
            }
            check(seen.isEmpty()) { "мигает: $seen" }
            "3 раза"
        }
        item("saver-offline", "Заставка без сети — с картинками, а не чёрный экран") {
            home(); SystemClock.sleep(2_000)
            SystemClock.sleep(5 * 60_000L + 8_000)
            shot("saver-offline-1")
            need(By.textContains("OK — открыть"), "заставка с картинкой", 20_000)
            val first = texts().filter { it.length > 6 }
            SystemClock.sleep(16_000)
            shot("saver-offline-2")
            val second = texts().filter { it.length > 6 }
            check(first != second) { "картинка не сменилась: $first" }
            tap(back, 2_000)
            check(!has(By.textContains("OK — открыть"))) { "заставка не закрылась" }
            check(!railIsOpen()) { "раскрылось меню" }
            "${first - second.toSet()} → ${second - first.toSet()}; после выхода: ${focusOnScreen("главная")}"
        }
        item("47.9", "Интернет вернулся — плашка исчезает сама") {
            check(has(By.textContains("Нет соединения"))) { "плашки и не было" }
            val t = SystemClock.elapsedRealtime()
            online()
            check(device.wait(Until.gone(By.textContains("Нет соединения")), 60_000) == true) { "плашка висит 60 с" }
            "за ${(SystemClock.elapsedRealtime() - t) / 1000} с"
        }
        item("47.9b", "Интернет вернулся — экран ошибки каталога загружается сам") {
            offline(); home()
            runCatching { scope.open(Section.Catalog) }
            need(By.text("Повторить"), "ошибка каталога", 40_000)
            val t = SystemClock.elapsedRealtime()
            online()
            need(Section.Catalog.ready, "каталог", 60_000)
            SystemClock.sleep(1_500)
            check(!railIsOpen()) { "раскрылось меню" }
            "за ${(SystemClock.elapsedRealtime() - t) / 1000} с, фокус ${focusWords()}"
        }
    }
}

/** Помощники для проверок с плеером: открыть серию с места, прочитать место, дождаться, что она идёт. */
abstract class ReportsVideo : ReportsBase() {
    private val clock = Pattern.compile("(\\d+:)?\\d+:\\d\\d / .+")
    protected val controls = By.desc("Назад на 10 секунд")

    /** Показать панель, не ставя на паузу дольше, чем нужно, и прочитать место в серии. */
    protected fun showControls() {
        val seen = mutableListOf<String>()
        // увидели — сразу выходим: вопрос к экрану идёт до секунды, и лишние вопросы съедали 5 с, на
        // которые появляется управление, — к следующему шагу его уже не было
        repeat(7) { if (has(controls)) return; seen += focusWords(); tap(down, 900) }
        error("панель плеера не появилась: ${texts().take(8)}; фокус при нажатиях: $seen; ${player()}; ${sh("dumpsys window").lines().filter { "mCurrentFocus" in it }.map { it.trim() }}")
    }

    protected fun position(): Int {
        // управление могло погаснуть между «есть» и чтением времени — показываем ещё раз
        val t = (0..2).firstNotNullOfOrNull { showControls(); runCatching { device.findObject(By.text(clock))?.text }.getOrNull() }
        checkNotNull(t) { "нет времени: ${texts().take(12)}" }
        return t.substringBefore(" /").split(":").fold(0) { a, p -> a * 60 + p.toInt() }
    }

    protected fun play(alias: String, episode: String, at: Int, what: String) {
        stop()
        link("anilibertytv://release/$alias?episode=$episode&t=$at")
        val until = SystemClock.elapsedRealtime() + 60_000
        while (SystemClock.elapsedRealtime() < until) {
            SystemClock.sleep(1_500)
            // поверх приложения бывает своё окно лаунчера эмулятора («Buy and rent movies…»)
            if (device.currentPackageName != PACKAGE) { launcherTips(); link("anilibertytv://release/$alias?episode=$episode&t=$at"); SystemClock.sleep(3_000); continue }
            if (runCatching { position() }.getOrDefault(-1) >= at) return
        }
        error("$what не запустилась: ${texts().take(10)}; ${player()}")
    }

    /** Что думает о плеере система: играет, стоит на паузе или ждёт данных. */
    protected fun player(): String = sh("dumpsys media_session").lines().firstOrNull { "state=PlaybackState" in it }?.trim().orEmpty().take(160)

    protected fun awaitProgress(from: Int, ms: Long): Int {
        val until = SystemClock.elapsedRealtime() + ms
        var p = from
        while (SystemClock.elapsedRealtime() < until) {
            SystemClock.sleep(2_000)
            p = runCatching { position() }.getOrDefault(p)
            if (p > from + 2) return p
        }
        error("серия стоит на $p с (было $from): ${texts().take(12)}; ${player()}")
    }

    /** Кнопка управления плеера: от «Паузы» в сторону [side], пока подпись не совпадёт. */
    protected fun toControl(name: String, side: Int) = toControl(Regex(Regex.escape(name)), side)

    protected fun toControl(name: Regex, side: Int) {
        // управление уже видно — фокус может быть где угодно: ждём, пока скроется, и открываем с «Паузы»
        val until = SystemClock.elapsedRealtime() + 12_000
        while (has(controls) && SystemClock.elapsedRealtime() < until) SystemClock.sleep(500)
        showControls()
        for (n in 0..12) {
            if (name.containsMatchIn(focusWords())) return
            // на медленном эмуляторе управление успевает скрыться, и стрелка перематывала бы серию
            if (has(controls)) tap(side, 350) else showControls()
        }
        error("не дошли до «$name», фокус: ${focusWords()}")
    }

    /**
     * Карточки канала — «ключ | название | подпись | картинка | ссылка»: приложение в сборке для
     * эмулятора пишет их в журнал. Из TvProvider чужие карточки не прочитать даже из adb shell.
     */
    protected fun programs(): List<String> {
        val lines = sh("logcat -d -v raw -s TvChannel:I").lines().map { it.trim() }
        val at = lines.indexOfLast { it.startsWith("channel ") }
        val rows = if (at < 0) emptyList() else lines.drop(at + 1).filter { it.startsWith("card ") }.map { it.removePrefix("card ") }
        log("канал: ${rows.size} карточек; ${if (rows.isEmpty()) lines.takeLast(3) else rows.take(2)}")
        return rows
    }
}

/** Плеер, продолжение просмотра и карточки на главном экране телевизора. */
@RunWith(AndroidJUnit4::class)
class ReportsPlayer : ReportsVideo() {
    @Test fun playerEverything() {
        val alias = checkNotNull(args.getString("alias"))
        val ep3 = checkNotNull(args.getString("ep3"))
        val dur3 = checkNotNull(args.getString("dur3")).toInt()
        val season = checkNotNull(args.getString("season"))
        val last = checkNotNull(args.getString("last"))
        val durLast = checkNotNull(args.getString("durLast")).toInt()
        home() // первый запуск: вопрос о краях экрана

        item("42.1a", "Смена качества не теряет место") {
            play(alias, ep3, 300, "серия")
            val before = position()
            // «Пауза» в центре; вправо до кнопки качества
            toControl(Regex("\\d{3,4}p|Авто"), right)
            tap(ok, 1_200)
            need(By.text("Качество"), "панель качества", 5_000)
            shot("42.1a-panel")
            val was = focusWords()
            tap(if ("480" in was) up else down, 500)
            val now = focusWords()
            tap(ok, 5_000)
            val after = awaitProgress(before, 40_000)
            check(after - before in 0..60) { "было $before с, стало $after с" }
            "$was → $now, $before с → $after с"
        }
        item("42.1c", "Другая серия и обратно — место не потеряно") {
            val before = position()
            toControl("Следующий эпизод", right); tap(ok, 5_000)
            showControls(); check(has(By.textContains("Эпизод 4"))) { "не 4-я серия: ${texts().take(8)}" }
            toControl("Предыдущий эпизод", left); tap(ok, 5_000)
            val after = awaitProgress(before - 15, 40_000)
            showControls(); check(has(By.textContains("Эпизод 3"))) { "не 3-я серия: ${texts().take(8)}" }
            check(after - before in -10..45) { "было $before с, стало $after с" }
            "$before с → 4-я серия → 3-я с $after с"
        }
        item("42.2", "Home посреди серии и обратно — с того же места") {
            val before = position()
            device.pressHome(); SystemClock.sleep(6_000)
            start(); SystemClock.sleep(2_000)
            val after = position()
            check(after - before in -3..25) { "было $before с, стало $after с" }
            "$before с → $after с"
        }
        item("42.3", "Пропала сеть посреди серии — плеер восстанавливается сам") {
            val before = position()
            offline()
            // перематываем кнопкой «Вперёд» за буфер: дальше играть нечего
            // (пока сеть выключалась, запас мог кончиться и сам: тогда OK нажимал бы кнопки на экране «Нет интернета»)
            val explained = By.text("Нет интернета")
            for (n in 0..5) { if (has(explained) || "Вперёд" in focusWords()) break; tap(right, 400) }
            for (n in 1..18) { if (has(explained)) break; tap(ok, 250) }
            // загруженное доиграло — через несколько секунд объяснение, а не кольцо на чёрном
            val since = SystemClock.elapsedRealtime()
            need(By.text("Нет интернета"), "экран «Нет интернета»", 25_000)
            val told = (SystemClock.elapsedRealtime() - since) / 1000
            shot("42.3-offline")
            SystemClock.sleep(5_000)
            val middle = texts().take(10)
            online()
            val p = runCatching { position() }.getOrDefault(before)
            val after = awaitProgress(p, 60_000)
            "было $before с, после сети идёт с $after с; «Нет интернета» через $told с: $middle"
        }
        item("42.1b", "Следующая серия включается сама") {
            stop()
            link("anilibertytv://release/$alias?episode=$ep3&t=${dur3 - 75}")
            val begin = SystemClock.elapsedRealtime(); val until = begin + 150_000
            var card = false
            while (SystemClock.elapsedRealtime() < until && !has(By.textStartsWith("Эпизод 4"))) {
                if (!card && has(By.textContains("Далее"))) { card = true; shot("42.1b-card") }
                // кнопок не трогаем: карточка видна, только когда управление скрыто, и серия должна
                // смениться без пульта. Управление показываем, когда смена уже должна была случиться
                if (!card && SystemClock.elapsedRealtime() - begin > 100_000 && !has(controls)) tap(down, 500)
                SystemClock.sleep(1_000)
                if (card && !has(By.textContains("Далее"))) { SystemClock.sleep(4_000); tap(down, 900) }
            }
            check(has(By.textStartsWith("Эпизод 4"))) { "не 4-я серия: ${texts().take(12)}; карточка «Далее»: $card" }
            val p = awaitProgress(0, 40_000)
            "4-я серия идёт, $p с; карточка «Далее» была: $card"
        }
        item("46.5b", "Серию досмотрели — карточка на главном экране ТВ про следующую") {
            device.pressHome(); SystemClock.sleep(25_000)
            val card = checkNotNull(programs().firstOrNull { it.startsWith("c:") }) { "нет карточки" }
            check("4 эпизод" in card) { "карточка не про 4-ю серию: $card" }
            card.substringBefore(" | content").take(200)
        }
        item("42.9", "Перемотка в эндинг, OK, и ещё раз OK на карточке — следующая серия") {
            // 4-я: у 3-й после эндинга ещё минута, и карточка с 0.8.25 ждёт конца серии
            play(alias, "a315a4b7-69f1-4292-bb6b-087387dbb24a", 1290, "серия")
            tap(back, 1_500) // управление скрыто: → перематывает сразу
            repeat(5) { tap(right, 150) }
            tap(ok, 2_500)
            shot("42.9-card")
            val card = texts()
            check(has(By.textContains("Далее"))) { "нет карточки: ${card.take(12)}" }
            check("Смотреть сейчас" in focusWords()) { "фокус: ${focusWords()}; ${card.take(12)}" }
            tap(ok, 4_000)
            showControls(); check(has(By.textContains("Эпизод 5"))) { "второе OK не сработало: ${texts().take(12)}" }
            "${card.filter { "Далее" in it || "Эпизод" in it }} → ${awaitProgress(0, 30_000)} с 5-й серии"
        }
        item("46.5", "«Продолжить» в канале: карточка с плашкой и полосой, OK — с того же места") {
            play(alias, ep3, 700, "серия")
            SystemClock.sleep(15_000)
            val at = position()
            device.pressHome(); SystemClock.sleep(25_000)
            val rows = programs()
            shot("46.5-tvhome")
            val card = checkNotNull(rows.firstOrNull { it.startsWith("c:") }) { "нет карточки «Продолжить»: ${rows.take(3)}" }
            check("content://" in card) { "картинка без плашки: $card" }
            repeat(4) { n -> tap(down, 2_500); shot("46.5-tvhome-down${n + 1}") }
            stop(); link(linkOf(card))
            SystemClock.sleep(4_000)
            val after = awaitProgress(at - 10, 60_000)
            check(after - at in -10..40) { "остановились на $at с, открылось на $after с" }
            "$at с → $after с; $card"
        }
        item("43.4", "Просмотренное — первым в «Продолжить просмотр» на главной") {
            home()
            tap(down, 1_500)
            // между слайдом и рядами — подсказка о входе
            if ("Войти" in focusWords()) tap(down, 1_500)
            check(has(By.text("Продолжить просмотр"))) { "ряда нет: ${texts().take(15)}" }
            "первая карточка: ${focusWords()}"
        }
        item("46.2", "Канал: новые серии с подписями, OK открывает страницу аниме") {
            val rows = programs()
            val news = rows.filter { !it.startsWith("c:") }
            check(news.size >= 10) { "карточек: ${news.size}" }
            device.pressHome(); SystemClock.sleep(2_000)
            link(linkOf(news.first()))
            need(By.desc("В коллекцию"), "страница аниме из канала")
            check("Смотреть" in focusWords() || "Продолжить" in focusWords() || "В избранное" in focusWords()) { "фокус: ${focusWords()}" }
            check(!railIsOpen()) { "раскрыто меню" }
            "карточек ${news.size}; фокус: ${focusWords()}; ${news.first().take(160)}"
        }
        item("42.7", "После последней серии — следующий сезон") {
            play(season, last, durLast - 25, "последняя серия")
            need(By.text("Дальше во франшизе"), "экран окончания", 90_000)
            SystemClock.sleep(1_500)
            check("Смотреть дальше" in focusWords()) { "фокус: ${focusWords()}" }
            shot("42.7-end")
            tap(ok, 6_000)
            val p = awaitProgress(0, 60_000)
            val now = texts().filter { it.length > 4 }.take(3)
            for (n in 1..3) { tap(back, 2_500); if (has(By.desc("В коллекцию")) || has(Section.Home.ready)) break }
            check(has(By.desc("В коллекцию")) || has(Section.Home.ready)) { "«Назад» никуда не привёл: ${texts().take(8)}" }
            "следующая часть играет, $p с: $now; «Назад» → ${if (has(By.desc("В коллекцию"))) "страница аниме" else "главная"}, фокус ${focusOnScreen("после «Назад»")}"
        }
        item("43.4b", "Посмотрели аниме из середины «Продолжить просмотр» — фокус на нём же, теперь первом") {
            home(); tap(down, 1_500)
            if ("Войти" in focusWords()) tap(down, 1_500)
            val firstAt = focusRect(); val first = title(firstAt)
            tap(right, 1_000)
            val chosen = title(focusRect())
            check(chosen != first && focusRect() != firstAt) { "в ряду одна карточка: $first" }
            tap(ok, 6_000)
            if (has(By.desc("В коллекцию"))) tap(ok, 6_000)
            awaitProgress(0, 40_000); SystemClock.sleep(20_000)
            for (n in 1..5) { tap(back, 2_500); if (has(Section.Home.ready)) break }
            need(Section.Home.ready, "главная"); SystemClock.sleep(2_500)
            shot("43.4b-back")
            check(title(focusRect()) == chosen) { "фокус на «${title(focusRect())}», смотрели «$chosen»" }
            check(abs(focusRect().left - firstAt.left) < 12) { "«$chosen» не первое: ${focusRect()}, первое место $firstAt" }
            "$first, $chosen → «$chosen» первое и в фокусе"
        }
    }

    /** Подпись под карточкой в этом месте экрана. */
    private fun title(card: Rect): String? = device.findObjects(By.pkg(PACKAGE).text(Pattern.compile(".+"))).filter {
        val r = it.visibleBounds; r.top in card.bottom - 10..card.bottom + device.displayHeight / 12 && r.left < card.right && r.right > card.left
    }.minByOrNull { it.visibleBounds.top }?.text

    private fun linkOf(card: String) = card.substringAfterLast(" | ")
}

/** Фокус, сетки, меню, поиск, страница аниме, заставка. */
@RunWith(AndroidJUnit4::class)
class ReportsNav : ReportsBase() {
    @Test fun navEverything() {
        home()
        item("41.1", "На каждом экране виден фокус") {
            val seen = mutableListOf("Главная: ${focusOnScreen("главная")}")
            for (s in listOf(Section.Catalog, Section.Schedule, Section.My, Section.Genres, Section.Settings, Section.Search)) {
                scope.open(s); SystemClock.sleep(1_500)
                seen += "${s.label}: ${focusOnScreen(s.label)}"
                check(!railIsOpen()) { "${s.label}: меню осталось открытым" }
            }
            seen.joinToString("; ").take(500)
        }
        item("41.1c", "После Назад фокус возвращается на ту же карточку") {
            scope.open(Section.Catalog)
            tap(right, 1_000); repeat(3) { tap(down) }; repeat(2) { tap(right) }
            val before = focusWords(); val at = focusRect()
            tap(ok, 1_000); need(By.desc("В коллекцию"), "релиз")
            tap(back, 2_000); need(Section.Catalog.ready, "каталог")
            check(focusWords() == before && focusRect() == at) { "было $before $at, стало ${focusWords()} ${focusRect()}" }
            before
        }
        item("41.5", "Назад посреди перехода не оставляет застрявших экранов") {
            scope.open(Section.Catalog); tap(right, 1_000); repeat(2) { tap(right) }
            val card = focusWords()
            val delays = listOf(30L, 80L, 150L, 250L, 350L, 450L, 600L, 900L)
            for (ms in delays) {
                tap(ok, ms); tap(back, 3_500)
                if (!has(Section.Catalog.ready)) { if (has(Section.Home.ready)) opened(Section.Home); error("после $ms мс: ${texts().take(8)}") }
                // медленный эмулятор мог ещё не закончить переход: важно, где фокус остался
                val until = SystemClock.elapsedRealtime() + 4_000
                while (focusWords() != card && SystemClock.elapsedRealtime() < until) SystemClock.sleep(400)
                check(focusWords() == card) { "после $ms мс фокус ${focusWords()}, был $card" }
            }
            "${delays.size} раз, задержки 30–900 мс, фокус на «$card»"
        }
        item("41.12", "OK нажали в другом окне, а отпустили у нас — ничего не открывается") {
            home(); tap(down, 1_500)
            val was = focusWords()
            event(KeyEvent.ACTION_UP, ok, SystemClock.uptimeMillis() - 300, 0); SystemClock.sleep(3_000)
            check(has(Section.Home.ready) && focusWords() == was) { "был фокус «$was», на экране: ${texts().take(8)}" }
            tap(ok, 5_000)
            check(!has(Section.Home.ready)) { "и обычное OK не открыло «$was»" }
            home()
            "фокус «$was»; обычное OK открывает"
        }
        item("41.3", "Каталог: удержание ↓ 10 с, страницы подгружаются, ↑ — та же колонка") {
            scope.open(Section.Catalog); tap(right, 1_000); repeat(2) { tap(right) }
            val x = focusRect().centerX(); val first = focusWords()
            hold(down, 10_000)
            val mid = focusOnScreen("после ↓"); val x1 = focusRect().centerX()
            check(mid != first) { "фокус не сдвинулся" }
            shot("41.3-down")
            hold(up, 6_000)
            focusOnScreen("после ↑")
            val x2 = focusRect().centerX()
            check(abs(x1 - x) < 12 && abs(x2 - x) < 12) { "колонка сменилась: $x → $x1 → $x2" }
            "дошли до: $mid"
        }
        for ((id, name, enter) in listOf<Triple<String, String, () -> Unit>>(
            Triple("49.5a", "Жанры", { scope.open(Section.Genres); tap(down, 1_000) }),
            Triple("49.5b", "Франшизы", { scope.open(Section.Genres); tap(right, 3_000); tap(down, 1_500) }),
            Triple("49.5c", "Каталог", { scope.open(Section.Catalog); tap(right, 1_500) }),
        )) item(id, "$name: → и ← не сдвигают сетку") {
            enter()
            val moved = StringBuilder(); val path = StringBuilder()
            for (row in 1..5) {
                SystemClock.sleep(900)
                val y = focusRect().centerY()
                path.append("ряд $row: $y; ")
                for (k in listOf(right, right, right, left, left, left)) {
                    tap(k, 900)
                    if (railIsOpen()) { tap(right, 1_200); continue } // колонок меньше: ушли в меню
                    val now = focusRect().centerY()
                    if (abs(now - y) > 2) { moved.append("ряд $row, ${focusWords().take(30)}: $y → $now; "); break }
                }
                tap(down, 1_200)
            }
            check(moved.isEmpty()) { "сдвиг: $moved" }
            path.toString()
        }
        item("41.4", "Ряд на главной: удержание → 10 с, фокус на экране") {
            scope.open(Section.Home); SystemClock.sleep(1_000)
            tap(down, 1_500)
            val first = focusWords()
            hold(right, 6_000)
            val end = focusOnScreen("конец ряда"); check(end != first) { "фокус не сдвинулся" }
            hold(left, 6_000)
            "$first → $end → ${focusOnScreen("начало ряда")}"
        }
        item("43.1", "«Сезоны и части» и низ страницы: всё видно, фокус не пропадает") {
            link("anilibertytv://release/${args.getString("season")}")
            need(By.desc("В коллекцию"), "релиз"); SystemClock.sleep(3_000)
            val path = mutableListOf(focusOnScreen("верх"))
            var similar = false; var here = false
            for (n in 1..14) {
                tap(down, 1_200)
                val w = focusOnScreen("↓ $n")
                here = here || has(By.text("Вы здесь"))
                if (path.last() == w) break
                path += w
                similar = has(By.text("Похожие"))
            }
            shot("43.1-bottom")
            check(here) { "нет «Вы здесь»: $path" }
            check(similar) { "нет «Похожие»: $path" }
            for (n in 1..14) { tap(up, 1_200); focusOnScreen("↑ $n") }
            path.joinToString(" → ").take(400)
        }
        item("43.1b", "OK на другой части открывает её") {
            val title = texts().firstOrNull { it.startsWith("Девушка") }
            for (n in 1..12) { tap(down, 1_000); if ("Вы здесь" in focusWords() || (has(By.text("Вы здесь")) && "Девушка" in focusWords())) break }
            val from = focusWords()
            tap(right, 1_000)
            val to = focusWords()
            check(to != from) { "→ не ушёл с $from" }
            tap(ok, 1_500); need(By.desc("В коллекцию"), "другая часть"); SystemClock.sleep(2_000)
            "$title: $from → $to; открылось: ${texts().filter { "Девушка" in it }.take(2)}"
        }
        item("49.3", "Эпизоды без кадра: постер и номер") {
            link("anilibertytv://release/${args.getString("season")}")
            need(By.desc("В коллекцию"), "релиз"); SystemClock.sleep(2_000)
            tap(right); tap(ok, 1_000)
            need(By.text(Pattern.compile("Сначала (первые|новые)")), "список эпизодов")
            tap(down, 2_500)
            focusOnScreen("эпизоды")
        }
        item("49.2", "Вкладки: поиск помнит запрос и результаты") {
            home()
            scope.open(Section.Search)
            repeat(2) { tap(down, 400) }; repeat(3) { tap(right, 400) }; tap(ok, 700)
            tap(up, 400); tap(ok, 700); tap(up, 400); repeat(3) { tap(right, 400) }; tap(ok, 700)
            need(By.text("Результаты"), "результаты"); SystemClock.sleep(2_500)
            val query = texts().take(3); val before = texts().size
            repeat(10) { if (focusRect().left < device.displayWidth / 2) tap(right, 500) }
            val card = focusWords()
            tap(ok, 1_000); need(By.desc("В коллекцию"), "релиз из поиска")
            scope.open(Section.Home)
            scope.open(Section.Search); SystemClock.sleep(1_500)
            check(!has(By.desc("В коллекцию"))) { "открылось аниме, а не поиск" }
            check(has(By.text("Результаты"))) { "нет результатов: ${texts().take(12)}" }
            "запрос $query, карточка $card, текстов $before → ${texts().size}"
        }
        item("45.1", "Своя клавиатура: Назад не стирает текст") {
            val before = texts().take(6)
            tap(back, 2_000)
            // Назад из поиска ведёт на главную: возвращаемся и смотрим, цел ли запрос
            if (!has(By.text("Результаты"))) { if (has(Section.Home.ready)) opened(Section.Home); scope.open(Section.Search); SystemClock.sleep(1_500) }
            check(has(By.text("Результаты"))) { "запрос пропал: ${texts().take(8)}" }
            "$before"
        }
        item("45.2", "Кнопка ⌨ открывает системную клавиатуру, текст попадает в поле") {
            val key = checkNotNull(device.findObject(By.desc("Системная клавиатура"))) { "нет кнопки: ${texts().take(8)}" }
            check(goTo(key.visibleBounds)) { "не дошли пультом до ⌨ (${key.visibleBounds}), фокус ${focusWords()} ${focusRect()}" }
            tap(ok, 2_500)
            val shown = "mInputShown=true" in sh("dumpsys input_method")
            shot("45.2-ime")
            sh("input text naruto"); SystemClock.sleep(3_000)
            check(texts().any { "naruto" in it }) { "текст не попал в поле (клавиатура показана: $shown): ${texts().take(8)}" }
            val r = "клавиатура показана: $shown"
            tap(back, 1_500)
            r
        }
        item("41.7", "Заставка → OK: открывается показанное аниме, меню не раскрывается") {
            home()
            tap(down, 1_000)
            val was = focusWords()
            SystemClock.sleep(5 * 60_000L + 8_000)
            need(By.textContains("OK — открыть"), "заставка", 30_000)
            shot("41.7-saver")
            tap(back, 2_000)
            check(focusWords() == was) { "после выхода фокус ${focusWords()}, был $was" }
            SystemClock.sleep(5 * 60_000L + 8_000)
            need(By.textContains("OK — открыть"), "вторая заставка", 30_000)
            val title = texts().filter { it.length > 8 && "OK" !in it }
            tap(ok, 100)
            var rail = false
            repeat(12) { if (railIsOpen()) rail = true; SystemClock.sleep(150) }
            need(By.desc("В коллекцию"), "аниме из заставки")
            check(!rail) { "раскрывалось меню" }
            val now = texts()
            check(title.any { it in now }) { "открылось не то: было $title, стало ${now.take(6)}" }
            "${title.take(4)} → ${focusWords()}"
        }
        item("45.5", "Журнал ошибок после прохода") {
            home()
            scope.open(Section.Settings)
            repeat(9) { tap(down, 300) }
            tap(ok, 1_000)
            repeat(8) { if ("Журнал" !in focusWords()) tap(down, 500) }
            check("Журнал" in focusWords()) { "фокус: ${focusWords()}" }
            tap(ok, 2_000)
            val all = texts()
            check(all.none { "HEAD cdn" in it || "vst.dfn-network" in it }) { "шум: ${all.filter { "HEAD" in it || "dfn" in it }.take(3)}" }
            all.take(30).joinToString(" | ").take(560)
        }
    }
}

/** Память за 30 минут листания: не растёт без конца. */
@RunWith(AndroidJUnit4::class)
class ReportsMemory : ReportsBase() {
    private fun pss(): Int = Regex("TOTAL PSS:\\s+(\\d+)").find(sh("dumpsys meminfo $PACKAGE"))?.groupValues?.get(1)?.toInt()?.div(1024) ?: -1

    @Test fun memory() {
        home()
        item("40.5", "Память за 30 минут листания не растёт") {
            val points = mutableListOf(0 to pss())
            val begin = SystemClock.elapsedRealtime()
            fun minutes() = ((SystemClock.elapsedRealtime() - begin) / 60_000).toInt()
            while (minutes() < 30) {
                scope.open(Section.Catalog); tap(right, 1_000)
                hold(down, 8_000); hold(up, 4_000)
                tap(ok, 1_000); need(By.desc("В коллекцию"), "релиз"); repeat(5) { tap(down) }
                tap(back, 1_500); need(Section.Catalog.ready, "каталог")
                scope.open(Section.Genres); tap(right, 2_000); tap(down); hold(down, 4_000)
                scope.open(Section.Home); scope.browseHome(5)
                points += minutes() to pss()
            }
            sh("am send-trim-memory $PACKAGE RUNNING_LOW"); SystemClock.sleep(3_000)
            val text = points.joinToString { "${it.first} мин — ${it.second} МБ" } + "; после очистки ${pss()} МБ"
            // первые минуты растут кеши картинок: сравниваем вторую половину с серединой
            val mid = points.filter { it.first in 6..12 }.map { it.second }.average()
            val end = points.takeLast(3).map { it.second }.average()
            check(end < mid * 1.2) { "растёт: $text" }
            text
        }
    }
}

/** Снимки экранов: 720p, 4K, крупный текст 130% — ничего не обрезано и не налезает (смотрим глазами). */
@RunWith(AndroidJUnit4::class)
class ReportsLook : ReportsBase() {
    @Test fun look() {
        val scale = args.getString("fontScale") ?: "1.0"
        sh("settings put system font_scale $scale")
        SystemClock.sleep(1_000)
        item("44-look", "Снимки экранов, текст $scale") {
            home(); shot("01-home")
            tap(down, 2_500); tap(right, 2_500); shot("02-row")
            tap(down, 2_500); shot("03-row2")
            tap(ok, 1_000); need(By.desc("В коллекцию"), "релиз"); SystemClock.sleep(4_000); shot("04-release")
            repeat(3) { tap(down, 1_200) }; SystemClock.sleep(1_500); shot("05-release-episodes")
            tap(back, 2_000)
            scope.open(Section.Catalog); SystemClock.sleep(4_000); shot("06-catalog")
            repeat(30) { if ("Больше фильтров" !in focusWords()) tap(down, 250) }
            tap(ok, 2_000); shot("07-catalog-more"); tap(back, 1_500)
            scope.open(Section.Schedule); SystemClock.sleep(4_000); shot("08-schedule")
            scope.open(Section.Genres); SystemClock.sleep(4_000); shot("09-genres")
            tap(right, 3_000); repeat(3) { tap(down, 1_000) }; SystemClock.sleep(8_000); shot("10-franchises")
            scope.open(Section.Settings); SystemClock.sleep(1_500); shot("11-settings")
            repeat(6) { tap(down, 400) }; tap(ok, 1_500); shot("12-settings-interface")
            scope.open(Section.Search); SystemClock.sleep(3_000); shot("13-search")
            scope.open(Section.Login); SystemClock.sleep(3_000); shot("14-login")
            link("anilibertytv://release/${args.getString("alias")}?episode=${args.getString("ep3")}&t=300")
            SystemClock.sleep(15_000)
            tap(ok, 1_500); shot("15-player")
            "15 снимков"
        }
        sh("settings put system font_scale 1.0")
    }
}
