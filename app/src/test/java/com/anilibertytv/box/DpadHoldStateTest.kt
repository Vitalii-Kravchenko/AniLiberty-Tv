package com.anilibertytv.box

import android.view.KeyEvent
import com.anilibertytv.box.core.designsystem.DpadHoldState
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Логика быстрой прокрутки: ограничение повторов и «догоняние» после отпускания. */
@OptIn(ExperimentalCoroutinesApi::class)
class DpadHoldStateTest {
    private val right = KeyEvent.KEYCODE_DPAD_RIGHT

    @Test fun repeatsAreThrottledAndHoldingEndsAfterCatchUp() = runTest {
        val s = DpadHoldState.forTest(backgroundScope)
        assertFalse(s.onKey(right, down = true, repeatCount = 0, eventTime = 0))
        assertFalse("одно нажатие — не удержание", s.holding)

        // автоповтор каждые 50 мс в течение секунды: проходит не чаще раза в 83 мс
        var passed = 0
        for (i in 1..20) if (!s.onKey(right, true, i, 500L + i * 50)) passed++
        assertTrue(s.holding)
        assertEquals(10, passed)

        s.onKey(right, down = false, repeatCount = 0, eventTime = 1600)
        advanceTimeBy(DpadHoldState.CATCH_UP_MS - 1); runCurrent()
        assertTrue("ещё 150 мс после отпускания считаем удержанием", s.holding)
        advanceTimeBy(2); runCurrent()
        assertFalse(s.holding)
    }

    @Test fun otherKeysAreIgnored() = runTest {
        val s = DpadHoldState.forTest(backgroundScope)
        assertFalse(s.onKey(KeyEvent.KEYCODE_DPAD_CENTER, true, 5, 100))
        assertFalse(s.holding)
    }
}
