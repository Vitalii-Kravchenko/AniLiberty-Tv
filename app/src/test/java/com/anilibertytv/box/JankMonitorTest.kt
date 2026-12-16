package com.anilibertytv.box

import com.anilibertytv.box.core.util.JankMonitor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** «Анимации: Авто» (§3.5 п.10): когда считаем, что приставка не успевает. */
class JankMonitorTest {

    /** [seconds] секунд по 60 кадров; [jankEvery] — каждый N-й кадр с подёргиванием (0 — без). Возвращает, сколько раз вынесен вердикт. */
    private fun JankMonitor.play(fromMs: Long, seconds: Int, jankEvery: Int, fps: Int = 60): Pair<Int, Long> {
        var verdicts = 0
        var t = fromMs
        repeat(seconds * fps) { i ->
            if (onFrame(t, jankEvery > 0 && i % jankEvery == 0)) verdicts++
            t += 1000L / fps
        }
        return verdicts to t
    }

    @Test
    fun twoBadWindowsInARowGiveOneVerdict() {
        val m = JankMonitor(graceMs = 0)
        // 20% кадров с подёргиванием, 95 с подряд: два плохих окна → вердикт ровно один раз
        val (verdicts, _) = m.play(0, 95, jankEvery = 5)
        assertEquals(1, verdicts)
    }

    @Test
    fun smoothDeviceNeverSlow() {
        val m = JankMonitor(graceMs = 0)
        // 5% подёргиваний — норма
        assertEquals(0, m.play(0, 300, jankEvery = 20).first)
    }

    @Test
    fun warmUpIsIgnored() {
        val m = JankMonitor()
        // первые 2 минуты всё дёргается (профиль ещё не скомпилирован), потом плавно
        val (bad, t) = m.play(0, 120, jankEvery = 2)
        assertEquals(0, bad)
        assertEquals(0, m.play(t, 120, jankEvery = 0).first)
    }

    @Test
    fun idleScreenDoesNotCount() {
        val m = JankMonitor(graceMs = 0)
        // интерфейс почти стоит: 5 кадров в секунду, все с подёргиванием — судить не по чему
        assertEquals(0, m.play(0, 200, jankEvery = 1, fps = 5).first)
    }

    @Test
    fun pauseBreaksTheChain() {
        val m = JankMonitor(graceMs = 0)
        val (first, t) = m.play(0, 35, jankEvery = 5)
        assertEquals(0, first)
        m.pause()
        // после паузы снова одно плохое окно — ещё не вердикт
        val (second, t2) = m.play(t + 600_000, 35, jankEvery = 5)
        assertEquals(0, second)
        // а дальше подряд — вердикт
        assertTrue(m.play(t2, 35, jankEvery = 5).first == 1)
        assertFalse(m.onFrame(t2 + 100_000, true))
    }
}
