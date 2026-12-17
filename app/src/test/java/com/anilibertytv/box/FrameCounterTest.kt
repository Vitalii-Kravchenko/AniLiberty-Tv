package com.anilibertytv.box

import com.anilibertytv.box.core.diag.FrameCounter
import com.anilibertytv.box.core.diag.FrameStats
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Скрытый счётчик кадров: секунды, рывки с момента включения, худший кадр за 5 с. */
class FrameCounterTest {
    private val ms = 1_000_000L

    @Test fun offCountsNothing() {
        val c = FrameCounter()
        repeat(10) { c.onFrame(16 * ms, false) }
        assertFalse(c.enabled.value)
        assertEquals(FrameStats(), c.stats.value)
    }

    @Test fun countsSecondsJankAndWorst() {
        val c = FrameCounter()
        c.setEnabled(true)
        repeat(58) { c.onFrame(12 * ms, false) }
        c.onFrame(48 * ms, true)
        c.onFrame(30 * ms, true)
        c.tick()
        assertEquals(FrameStats(fps = 60, janky = 2, total = 60, worstMs = 48), c.stats.value)
        // следующие секунды: худший кадр помнится 5 с, рывки копятся с момента включения
        repeat(4) {
            repeat(30) { c.onFrame(10 * ms, false) }
            c.tick()
        }
        assertEquals(48, c.stats.value.worstMs)
        assertEquals(30, c.stats.value.fps)
        repeat(30) { c.onFrame(10 * ms, false) }
        c.tick()
        assertEquals(10, c.stats.value.worstMs)
        assertEquals(2, c.stats.value.janky)
        assertEquals(210, c.stats.value.total)
        c.setEnabled(false)
    }

    @Test fun toggleResets() {
        val c = FrameCounter()
        c.toggle()
        assertTrue(c.enabled.value)
        c.onFrame(40 * ms, true)
        c.tick()
        c.toggle()
        assertFalse(c.enabled.value)
        assertEquals(FrameStats(), c.stats.value)
    }
}
