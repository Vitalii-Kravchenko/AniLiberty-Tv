package com.anilibertytv.box.baselineprofile

import android.os.SystemClock
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.uiautomator.By
import org.junit.Test
import org.junit.runner.RunWith

/** Переключает оформление и «Анимации» в настройках приложения. */
abstract class SeasonLooks : ReportsBase() {
    protected class Look(val name: String, val season: String?, val motion: String)

    private var seasonal = true

    protected fun apply(l: Look) {
        home(); settings(6)
        toRow("Анимации"); tap(ok, 1_500); pick(l.motion); SystemClock.sleep(1_000)
        if (seasonal != (l.season != null)) { toRow("Сезонное оформление"); tap(ok, 1_500); seasonal = !seasonal }
        if (l.season != null) { toRow("Время года"); tap(ok, 1_500); pick(l.season); SystemClock.sleep(1_500) }
        check(has(By.text("Время года")) == (l.season != null)) { "оформление не переключилось: ${l.name}" }
    }
}

/**
 * Сколько стоит сезонное оформление (§16): один и тот же эмулятор и путь пультом — без него и с ним, в «Полных» и
 * «Упрощённых». Сравниваются работа главного потока и потока рисования, память и время запуска: они зависят от
 * приложения, а не от того, что видеокарту эмулятора заменяет процессор. Два круга подряд: видно и разброс.
 */
@RunWith(AndroidJUnit4::class)
class ReportsSpeed : SeasonLooks() {
    private class Sum(val ui: List<Double>, val draw: List<Double>, val cpuMain: Double, val cpuRender: Double, val cpuAll: Double, val fps: Double)

    private val looks = listOf(
        Look("без оформления, полные", null, "Полные"),
        Look("новогоднее, полные", "Зима", "Полные"),
        Look("без оформления, упрощённые", null, "Упрощённые"),
        Look("новогоднее, упрощённые", "Зима", "Упрощённые"),
    )

    /** Такты процессора потоков приложения: главный, рисование, все вместе. */
    private fun ticks(): Triple<Long, Long, Long> {
        val pid = sh("pidof $PACKAGE").trim().substringBefore(' ')
        check(pid.isNotEmpty()) { "приложение не запущено" }
        fun one(line: String) = line.substringAfterLast(") ").split(' ').let { it[11].toLong() + it[12].toLong() }
        // без su и с пределом по времени: иначе не ответившая команда держит замер до конца задания
        val threads = sh("timeout 20 sh /data/local/tmp/threads.sh $pid").lines().filter { ") " in it }
        check(threads.isNotEmpty()) { "не видно потоков приложения" }
        val all = one(sh("timeout 20 cat /proc/$pid/stat").trim().also { check(") " in it) { "нет /proc/$pid/stat: «$it»" } })
        return Triple(threads.firstOrNull { it.startsWith("$pid ") }?.let(::one) ?: 0, threads.filter { "(RenderThread)" in it }.sumOf(::one), all)
    }

    /** Кадры из `dumpsys gfxinfo framestats`: сколько главный поток готовит кадр и сколько его выводит поток рисования, мс. */
    private fun frames(into: MutableMap<Long, Pair<Double, Double>>) {
        val text = sh("dumpsys gfxinfo $PACKAGE framestats").lines()
        val head = text.firstOrNull { it.startsWith("Flags,") }?.split(',') ?: return
        fun col(name: String) = head.indexOf(name).also { check(it >= 0) { "нет столбца $name: $head" } }
        val vsync = col("IntendedVsync"); val begin = col("HandleInputStart"); val queued = col("SyncQueued"); val sync = col("SyncStart"); val swap = col("SwapBuffers")
        for (line in text) {
            val v = line.split(',').mapNotNull { it.toLongOrNull() }
            if (v.size < head.size - 1 || v[0] != 0L) continue
            into[v[vsync]] = (v[queued] - v[begin]) / 1e6 to (v[swap] - v[sync]) / 1e6
        }
    }

    private fun measure(block: ((() -> Unit)) -> Unit): Sum {
        val seen = LinkedHashMap<Long, Pair<Double, Double>>()
        frames(LinkedHashMap()); sh("dumpsys gfxinfo $PACKAGE reset")
        val from = SystemClock.elapsedRealtime(); val before = ticks()
        block { frames(seen) }
        frames(seen)
        val after = ticks(); val sec = (SystemClock.elapsedRealtime() - from) / 1000.0
        // такт — 10 мс; доля одного ядра в процентах
        fun share(a: Long, b: Long) = (b - a) / sec
        val total = Regex("Total frames rendered: (\\d+)").find(sh("dumpsys gfxinfo $PACKAGE"))?.groupValues?.get(1)?.toInt() ?: 0
        return Sum(seen.values.map { it.first }, seen.values.map { it.second }, share(before.first, after.first), share(before.second, after.second), share(before.third, after.third), total / sec)
    }

    /** ← по ряду; ряд оказался короче и открылось меню — сразу обратно: меню помнит пункт, с которого ушли. */
    private fun back(times: Int) { repeat(times) { tap(left, 350); if (railIsOpen()) { tap(right, 500); repeat(20) { if (!railIsOpen()) return; SystemClock.sleep(250) } } } }

    private fun List<Double>.at(q: Double) = if (isEmpty()) 0.0 else sorted()[((size - 1) * q).toInt()]
    private fun Sum.text() = "главный поток %.1f / %.1f мс, рисование %.1f / %.1f мс (P50 / P90, %d кадров), процессор: главный %.0f%%, рисование %.0f%%, всё %.0f%%, %.0f к/с"
        .format(ui.at(.5), ui.at(.9), draw.at(.5), draw.at(.9), ui.size, cpuMain, cpuRender, cpuAll, fps)

    private fun memory() = sh("dumpsys meminfo $PACKAGE").let { t ->
        fun mb(name: String) = Regex("$name:\\s+(\\d+)").find(t)?.groupValues?.get(1)?.toInt()?.div(1024) ?: -1
        "память ${mb("TOTAL PSS")} МБ, из неё картинки и прочее native ${mb("Native Heap")} МБ, графика ${mb("Graphics")} МБ"
    }

    private fun launch(): Int = List(3) {
        stop(); SystemClock.sleep(1_500)
        val t = Regex("TotalTime: (\\d+)").find(sh("am start -W -n $PACKAGE/.MainActivity"))?.groupValues?.get(1)?.toInt() ?: -1
        SystemClock.sleep(5_000); t
    }.sorted()[1]

    @Test fun speed() {
        home()
        for (round in 1..2) for ((i, l) in looks.withIndex()) item("speed-$round-$i", "круг $round: ${l.name}") {
            log("круг $round: ${l.name}")
            apply(l); log("выбрали")
            home(); SystemClock.sleep(6_000)
            val idle = measure { grab -> repeat(6) { SystemClock.sleep(1_500); grab() } }
            log("покой: ${idle.text()}")
            val walk = measure { grab -> repeat(3) { tap(down, 700); repeat(5) { tap(right, 350) }; grab(); back(3); grab() } }
            log("ряды: ${walk.text()}")
            scope.open(Section.Catalog); SystemClock.sleep(3_000); tap(right, 800)
            val grid = measure { grab -> repeat(2) { hold(down, 3_000); grab(); hold(up, 2_500); grab() } }
            val mem = memory()
            "\n    покой: ${idle.text()}\n    ряды: ${walk.text()}\n    сетка: ${grid.text()}\n    $mem, запуск ${launch()} мс"
        }
    }
}

/**
 * Эмулятор сам пропадал посреди проверок: падал его видеодрайвер (причина — PLAN, 1.0.0). Один и тот же путь с
 * заданным оформлением (`look`), чтобы такое находить; место падения — в журнале задания (отладчик).
 */
@RunWith(AndroidJUnit4::class)
open class ReportsGpu : SeasonLooks() {
    /** Один круг: запуск, ряды главной, открыть и закрыть карточку, четыре раздела меню. */
    protected fun walk() {
        stop(); home(); SystemClock.sleep(2_500)
        repeat(3) { tap(down, 500); repeat(4) { tap(right, 250) } }
        tap(ok, 3_000); log("открыли: ${texts().take(6)}"); tap(back, 1_500)
        for (s in listOf(Section.Catalog, Section.Schedule, Section.Genres)) { scope.open(s); log("раздел ${s.name}"); SystemClock.sleep(1_500); tap(right, 500); hold(down, 2_000); hold(up, 1_500) }
    }

    @Test open fun alive() {
        val look = when (val name = args.getString("look")) {
            "asis" -> null
            "none" -> Look("без оформления", null, "Полные")
            "still" -> Look("неподвижное", "Зима", "Выключены")
            "reduced" -> Look("упрощённые", "Зима", "Упрощённые")
            "full" -> Look("полные", "Зима", "Полные")
            else -> error("какое оформление: $name")
        }
        log("начали: оформление — как при первом запуске")
        home(); log("главная открылась")
        if (look != null) { apply(look); log("выбрали «${look.name}»") }
        val from = SystemClock.elapsedRealtime(); var round = 0
        while (SystemClock.elapsedRealtime() - from < 14 * 60_000) {
            runCatching { walk() }.onFailure { log("НЕ ПРОШЁЛ: ${it.message}; на экране: ${texts().take(25)}"); shot("gpu-fail"); throw it }
            log("${look?.name ?: "как есть"}: круг ${++round}, ${(SystemClock.elapsedRealtime() - from) / 1000} с — эмулятор жив")
        }
    }
}

/** То же на прошлых версиях приложения (reports-check.yml, `app`). */
@RunWith(AndroidJUnit4::class)
class ReportsGpuBisect : ReportsGpu()

/** То же на старых Android TV с 1 ГБ памяти. */
@RunWith(AndroidJUnit4::class)
class ReportsGpuWeak : ReportsGpu()

/** То же с другими режимами видеокарты эмулятора (reports-check.yml, `gpu`). */
@RunWith(AndroidJUnit4::class)
class ReportsGpuMode : ReportsGpu()

/** Тот же путь, пока на часах полночь, — в том числе новогодняя: дата, расписание и оформление меняются на ходу. */
@RunWith(AndroidJUnit4::class)
class ReportsMidnight : ReportsGpu() {
    /** Здесь нужна только полночь. */
    override fun alive() = Unit

    private fun time() = sh("date +%d.%m_%T").trim()

    private fun clock(day: String) {
        sh("settings put global auto_time 0")
        val at = java.time.LocalDateTime.parse("${day}T23:58:00").atZone(java.time.ZoneId.systemDefault()).toEpochSecond()
        sh("cmd alarm set-time ${at * 1000}"); SystemClock.sleep(1_000)
        check("23:58" in time()) { "часы не переводятся: ${time()}" }
    }

    @Test fun midnight() {
        home()
        try {
            for (day in listOf("2026-12-30", "2026-12-31")) {
                item("midnight-walk-$day", "ходим через полночь, $day") {
                    clock(day)
                    repeat(6) { log("круг ${it + 1}, ${time()}"); walk() }
                    time()
                }
                item("midnight-idle-$day", "полночь, пока главная на экране, $day") {
                    clock(day); home()
                    while (time().substringAfter('_') >= "23:00") SystemClock.sleep(2_000)
                    SystemClock.sleep(10_000); shot("midnight-$day")
                    scope.open(Section.Catalog); scope.open(Section.Schedule); scope.open(Section.Home)
                    time()
                }
            }
        } finally { sh("settings put global auto_time 1") }
    }
}
