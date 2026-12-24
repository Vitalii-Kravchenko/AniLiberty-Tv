package com.anilibertytv.box.baselineprofile

import android.os.SystemClock
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.uiautomator.By
import androidx.test.uiautomator.StaleObjectException
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.random.Random

/**
 * Случайный пульт: полчаса случайных нажатий — по одному, очередями и с удержанием. Другие проверки
 * ходят известными дорогами, а ошибки прячутся между ними. Правила, которые верны на любом экране:
 * приложение не падает; фокус всегда есть и виден; меню раскрывается только по ←; экран не пустой;
 * «Назад» всегда доводит до главной. Нарушено — в журнале последние нажатия, снимок экрана — в ветке.
 * Настоящих отчётов и входов в аккаунт не бывает: такие кнопки пропускаются, а адрес отчётов ещё и закрыт.
 */
@RunWith(AndroidJUnit4::class)
open class ReportsWalk : ReportsVideo() {
    private val seed = args.getString("seed")?.toLongOrNull() ?: 1L
    protected val random = Random(seed)
    private val trail = ArrayDeque<String>()
    private val visited = sortedSetOf<String>()
    private var found = 0
    private var pid = ""
    private var railWasOpen = false

    private val forbidden = Regex("Отправить|Сообщить о проблеме|Написать здесь|становить|Проверить сейчас|Открыть настройки")
    private val names = mapOf(up to "↑", down to "↓", left to "←", right to "→", ok to "OK", back to "Назад")

    protected fun note(what: String) { trail += what; while (trail.size > 60) trail.removeFirst() }
    private fun now() = SystemClock.elapsedRealtime()
    protected fun pidof() = sh("pidof $PACKAGE").trim()
    private fun playing() = player().isNotEmpty() && "state=NONE" !in player()

    private fun press(code: Int, pause: Long) { note(names.getValue(code)); tap(code, pause) }

    /** Перед каждым новым началом: приложение уже на главной. */
    protected open fun prepareWalk() = Unit

    /** Перед каждым шагом: помешать — отключить сеть, свернуть приложение ([ReportsRoughWalk]). */
    protected open fun disturb() = Unit

    /** Приложение вернулось на экран, возможно, новым процессом. */
    protected fun returned() {
        pid = pidof().substringBefore(" ")
        // под вопросом о выходе меню свёрнуто, а «Остаться» вернёт в него, если фокус был там
        railWasOpen = railIsOpen() || railWasOpen && has(By.text("Выйти из AniLiberty?"))
    }

    @Test fun walk() {
        val blocked = sh("ping -c 1 -W 2 aniliberty-tv-reports.vitalii-kravchenko-work.workers.dev").lines().firstOrNull().orEmpty()
        check("127.0.0.1" in blocked || blocked.isBlank()) { "адрес отчётов не закрыт: $blocked" }
        val scale = args.getString("fontScale") ?: "1.0"
        sh("settings put system font_scale $scale")
        log("случайный пульт, номер $seed, текст $scale")
        val end = now() + (args.getString("minutes")?.toLongOrNull() ?: 30L) * 60_000
        var steps = 0
        // проверка сорвалась сама (главная не открылась…): без этой строки в журнале не было и причины
        val broken = runCatching { while (now() < end && found < 12) {
            if (steps % 70 == 0) begin()
            steps++
            disturb()
            // элемент исчез с экрана, пока его спрашивали, — не сбой приложения: идём дальше
            val why = try {
                val keys = step()
                problem(keys) ?: if (steps % 70 == 69) wayHome() else null
            } catch (e: StaleObjectException) {
                railWasOpen = runCatching { railIsOpen() }.getOrDefault(railWasOpen)
                null
            }
            if (why != null) {
                log("путь | ${trail.joinToString(" ")}")
                item("walk-${++found}", why) { error("шаг $steps; фокус: ${focusWords()}; на экране: ${texts().take(14)}") }
                begin()
            }
        } }.exceptionOrNull()
        if (broken != null) {
            log("путь | ${trail.joinToString(" ")}")
            item("walk-0", "Проверка сорвалась") { error("шаг $steps: ${broken.message ?: broken}; на экране: ${texts().take(14)}") }
        }
        item("walk", "Случайный пульт: приложение не падает, фокус виден, «Назад» ведёт на главную") {
            check(found == 0) { "нарушений: $found, шагов: $steps" }
            "шагов $steps; экраны: ${visited.joinToString().take(500)}"
        }
    }

    /** Новое начало: приложение заново, дальше — случайный раздел или страница аниме. */
    private fun begin() {
        trail.clear()
        home()
        runCatching { prepareWalk() }.onFailure { log("подготовка сорвалась: ${it.message?.take(200)}"); home() }
        pid = pidof().substringBefore(" ")
        runCatching {
            when (random.nextInt(4)) {
                0 -> { val a = listOf("alias", "season", "announce", "fresh").random(random).let { args.getString(it) }; note("ссылка $a"); link("anilibertytv://release/$a"); SystemClock.sleep(4_000) }
                1 -> note("главная")
                else -> { val s = Section.entries.random(random); note("раздел «${s.label}»"); scope.open(s) }
            }
        }.onFailure { log("начало сорвалось: ${it.message?.take(200)}") }
        railWasOpen = railIsOpen()
    }

    /** Один шаг: нажатие, иногда сразу очередь ещё из нескольких или удержание. Возвращает, что нажали. */
    private fun step(): List<Int> {
        val keys = mutableListOf<Int>()
        fun arrow() = random.nextInt(100).let { if (it < 38) down else if (it < 68) right else if (it < 84) up else left }
        val r = random.nextInt(100)
        when {
            r < 34 -> {
                val words = focusWords()
                val login = words.split(" / ").any { it == "Войти" } && !railIsOpen()
                if (forbidden.containsMatchIn(words) || login) { keys += down; press(down, 300) }
                else {
                    keys += ok; note("OK «${words.take(40)}»"); visited += texts().firstOrNull { it.length in 4..28 }.orEmpty()
                    // иногда держат: меню серии, а у «Продолжить просмотр» — страница аниме
                    if (random.nextInt(8) == 0) hold(ok, random.nextLong(700, 1_800))
                    else tap(ok, if (random.nextBoolean()) 1_200 else random.nextLong(20, 400))
                }
            }
            r < 42 -> { keys += back; press(back, 600) }
            r < 46 -> { val k = arrow(); keys += k; note("${names[k]}…"); hold(k, random.nextLong(900, 3_500)) }
            else -> { val k = arrow(); keys += k; press(k, 300) }
        }
        // очередь: быстрее, чем открывается экран; OK в ней нет — неизвестно, на чём он окажется
        if (random.nextInt(4) == 0) repeat(random.nextInt(2, 8)) {
            val k = if (random.nextInt(9) == 0) back else arrow()
            keys += k; press(k, random.nextLong(30, 180))
        }
        return keys
    }

    private fun problem(keys: List<Int>): String? {
        // на миг процессов бывает два: система отделила от приложения свой служебный — само оно живо
        pidof().let { if (pid !in it.split(" ") && device.currentPackageName == PACKAGE || it.isEmpty() && crashed()) return "приложение закрылось само (процесс $pid → $it)" }
        if (device.currentPackageName != PACKAGE) { returnToApp(); return null }
        // вопрос о выходе — поверх экрана: меню под ним сворачивается, а «Остаться» возвращает фокус
        // туда, где он был, — и в открытое меню тоже. Помним, каким оно было до вопроса
        if (has(By.text("Выйти из AniLiberty?"))) { if (left in keys) railWasOpen = true; return null }
        // то же с окном рекламы и ролика: ← успели нажать раньше, чем оно открылось, — «Закрыть» вернёт в меню
        if (has(By.text("Закрыть"))) { if (left in keys) railWasOpen = true; return null }
        val rail = railIsOpen()
        if (rail && !railWasOpen && left !in keys) return "меню раскрылось без ←"
        railWasOpen = rail
        // экран ещё открывается или грузится: ждём, и только если само не прошло — это ошибка
        val until = now() + 12_000
        var why: String?
        do {
            why = look() ?: return null
            SystemClock.sleep(500)
        } while (now() < until && device.currentPackageName == PACKAGE)
        return if (device.currentPackageName == PACKAGE) why else null
    }

    private fun look(): String? {
        val f = runCatching { focused()?.visibleBounds }.getOrNull()
        if (f != null) return if (f.width() > 8 && f.height() > 8) null else "фокус не виден: $f"
        // управление плеера спрятано: фокуса и не должно быть
        if (playing()) return null
        return if (texts().isEmpty()) "пустой экран" else "фокуса нет"
    }

    private fun crashed() = sh("logcat -d -b crash").contains("Process: $PACKAGE,")

    /** Вышли из приложения («Назад» на главной, ролик YouTube, системное окно) — возвращаемся в него. */
    private fun returnToApp() {
        note("[${device.currentPackageName}]")
        launcherTips()
        repeat(3) { start(); SystemClock.sleep(3_000); if (device.currentPackageName == PACKAGE) { pid = pidof().substringBefore(" "); railWasOpen = railIsOpen(); return } }
        begin()
    }

    /** «Назад» откуда угодно: не больше чем за 12 нажатий — вопрос о выходе, а он бывает только на главной. */
    private fun wayHome(): String? {
        repeat(12) {
            if (has(By.text("Выйти из AniLiberty?")) || device.currentPackageName != PACKAGE) return null
            press(back, 1_500)
        }
        return "«Назад» не доводит до главной"
    }
}

/**
 * Случайный пульт с помехами: интернет пропадает и возвращается, приложение сворачивают, а система
 * закрывает его в фоне, как на приставке с 2 ГБ. Правила те же: не падает, фокус виден, экран не пустой.
 */
@RunWith(AndroidJUnit4::class)
class ReportsRoughWalk : ReportsWalk() {
    private var connected = true

    override fun prepareWalk() { if (!connected) connect(true) }

    override fun disturb() {
        if (random.nextInt(9) != 0 || device.currentPackageName != PACKAGE) return
        when (random.nextInt(5)) {
            0, 1, 2 -> connect(!connected)
            3 -> { note("[свернули]"); device.pressHome(); SystemClock.sleep(random.nextLong(500, 6_000)); back() }
            else -> {
                note("[закрыла система]"); device.pressHome(); SystemClock.sleep(4_000)
                val until = SystemClock.elapsedRealtime() + 20_000
                while (pidof().isNotEmpty() && SystemClock.elapsedRealtime() < until) { sh("am kill $PACKAGE"); SystemClock.sleep(1_500) }
                if (pidof().isNotEmpty()) note("[не закрылось]")
                back()
            }
        }
    }

    private fun connect(on: Boolean) {
        note(if (on) "[сеть есть]" else "[сети нет]")
        connected = on
        runCatching { if (on) online() else offline() }.onFailure { log("сеть: ${it.message?.take(200)}") }
        // нажатия идут и в тот миг, когда приложение только узнаёт о сети
        SystemClock.sleep(random.nextLong(100, 3_000))
    }

    private fun back() {
        start(); SystemClock.sleep(3_000)
        returned()
    }
}
