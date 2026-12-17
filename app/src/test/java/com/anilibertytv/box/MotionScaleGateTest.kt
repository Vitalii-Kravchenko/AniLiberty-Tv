package com.anilibertytv.box

import com.anilibertytv.box.core.designsystem.AppMotion
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Смена режима «Анимации» (выбор в настройках, вердикт «Авто», системный масштаб) не должна
 * дёргать анимацию на середине: множитель меняется только в паузе без кадров.
 */
class MotionScaleGateTest {

    @Test
    fun waitsWhileFramesAreDrawn() {
        // кадр был 16 мс назад — идёт анимация, ждём
        assertFalse(AppMotion.quiet(nowMs = 10_016, lastFrameMs = 10_000, sinceMs = 10_000))
        assertFalse(AppMotion.quiet(nowMs = 10_199, lastFrameMs = 10_000, sinceMs = 9_000))
    }

    @Test
    fun appliesAfterQuietGap() {
        assertTrue(AppMotion.quiet(nowMs = 10_000 + AppMotion.QUIET_MS, lastFrameMs = 10_000, sinceMs = 10_000))
    }

    @Test
    fun doesNotWaitForever() {
        // экран рисует без перерыва (видео с полосой, прокрутка) — через 5 с всё равно применяем
        val since = 1_000L
        assertFalse(AppMotion.quiet(nowMs = since + AppMotion.MAX_WAIT_MS - 1, lastFrameMs = since + AppMotion.MAX_WAIT_MS - 17, sinceMs = since))
        assertTrue(AppMotion.quiet(nowMs = since + AppMotion.MAX_WAIT_MS, lastFrameMs = since + AppMotion.MAX_WAIT_MS - 16, sinceMs = since))
    }
}
