package com.anilibertytv.box

import com.anilibertytv.box.core.util.StartupGate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StartupGateTest {
    private val queue = mutableListOf<Pair<Long, () -> Unit>>()
    private var runs = 0
    private val gate = StartupGate({ ms, f -> queue += ms to f }) { runs++ }

    private fun fire(ms: Long) = queue.filter { it.first == ms }.forEach { it.second() }

    @Test fun firstFrameStartsWorkOnceAfterDelay() {
        gate.onProcessStart()
        gate.onFirstFrame()
        gate.onFirstFrame() // повторный кадр (пересоздание активности) не ставит второй запуск
        assertEquals(listOf(StartupGate.FALLBACK_MS, StartupGate.AFTER_FRAME_MS), queue.map { it.first })
        assertFalse(gate.started)
        fire(StartupGate.AFTER_FRAME_MS)
        fire(StartupGate.FALLBACK_MS) // страховка сработала позже — второй раз не запускаем
        assertEquals(1, runs)
        assertTrue(gate.started)
    }

    @Test fun withoutUiFallbackStartsWork() {
        gate.onProcessStart()
        fire(StartupGate.FALLBACK_MS)
        assertEquals(1, runs)
    }

    @Test fun delaysAreReasonable() {
        // после кадра — пока идёт заставка и грузится главная; страховка — заметно позже
        assertTrue(StartupGate.AFTER_FRAME_MS in 2_000..6_000)
        assertTrue(StartupGate.FALLBACK_MS > StartupGate.AFTER_FRAME_MS)
    }
}
