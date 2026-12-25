package com.anilibertytv.box

import com.anilibertytv.box.feature.player.StuckWatch
import com.anilibertytv.box.feature.player.StuckWatch.Step
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Кольцо при готовых данных: сначала перемотка на место, потом новый плеер, и больше ничего. */
class StuckWatchTest {
    private fun StuckWatch.run(from: Long, to: Long, stuck: Boolean = true, work: (Long) -> Long = { 0 }) =
        (from..to step 250).map { check(stuck, it, work(it)) }.filter { it != Step.None }

    @Test fun seekThenRestartThenNothing() {
        val w = StuckWatch()
        assertEquals(emptyList<Step>(), w.run(0, 2_750))
        assertEquals(listOf(Step.Seek), w.run(3_000, 5_750))
        assertEquals(listOf(Step.Restart), w.run(6_000, 60_000))
    }

    /** Обычная короткая загрузка — не наше дело, сколько бы их ни было. */
    @Test fun shortWaitsAreIgnored() {
        val w = StuckWatch()
        repeat(20) { i ->
            assertEquals(emptyList<Step>(), w.run(i * 10_000L, i * 10_000L + 2_500))
            w.run(i * 10_000L + 2_750, i * 10_000L + 3_000, stuck = false)
        }
    }

    /** Декодер идёт от начала сегмента: медленно, но идёт — перемотка сбросила бы сделанное. */
    @Test fun workingDecoderIsLeftAlone() {
        val w = StuckWatch()
        assertEquals(emptyList<Step>(), w.run(0, 15_000) { it / 1_000 })
        // и встал: 3 с после последнего кадра
        assertEquals(emptyList<Step>(), w.run(15_250, 17_750) { 15 })
        assertEquals(listOf(Step.Seek), w.run(18_000, 20_000) { 15 })
    }

    /** Работает, а кадра всё нет — тоже не ждём вечно. */
    @Test fun endlessWorkIsStopped() {
        val w = StuckWatch()
        assertEquals(listOf(Step.Seek), w.run(0, 39_750) { it })
        assertEquals(listOf(Step.Restart), w.run(40_000, 100_000) { it })
    }

    /** Серия пошла — в следующий раз снова начинаем с перемотки. */
    @Test fun readyResets() {
        val w = StuckWatch()
        assertEquals(listOf(Step.Seek), w.run(0, 4_000))
        w.reset()
        assertEquals(listOf(Step.Seek), w.run(100_000, 104_000))
    }

    @Test fun enoughData() {
        assertTrue(StuckWatch.enough(100_000, 106_000, 1_400_000, 1f))
        assertFalse(StuckWatch.enough(100_000, 105_000, 1_400_000, 1f))
        // на ×2 секунда просмотра — две секунды серии
        assertFalse(StuckWatch.enough(100_000, 110_000, 1_400_000, 2f))
        assertTrue(StuckWatch.enough(1_398_000, 1_400_000, 1_400_000, 1f))
        assertFalse(StuckWatch.enough(0, 0, 0, 1f))
    }
}
