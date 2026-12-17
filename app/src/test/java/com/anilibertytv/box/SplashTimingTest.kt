package com.anilibertytv.box

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.anilibertytv.box.core.designsystem.AniLibertyTheme
import com.anilibertytv.box.core.designsystem.AnimationMode
import com.anilibertytv.box.core.designsystem.LocalAnimationMode
import com.anilibertytv.box.feature.splash.SplashMotion
import com.anilibertytv.box.feature.splash.SplashOverlay
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * Заставка (§4.1): около 3 с, как у YouTube на ТВ, в любом режиме анимаций; вступление
 * не начинается рывком на холодном старте; пропущенный кадр не прыгает вперёд.
 */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "ru-w960dp-h540dp-land-television-xhdpi")
class SplashTimingTest {
    @get:Rule val compose = createComposeRule()

    /** Сколько мс заставка на экране, если данные готовы сразу. */
    private fun shownMs(mode: AnimationMode): Long {
        var done by mutableStateOf(false)
        var introAt = -1L
        compose.mainClock.autoAdvance = false
        var t = 0L
        compose.setContent {
            AniLibertyTheme {
                CompositionLocalProvider(LocalAnimationMode provides mode) {
                    SplashOverlay(ready = true, target = null, onFinished = { done = true }, onIntroDone = { introAt = t })
                }
            }
        }
        while (!done && t < 10_000) {
            compose.mainClock.advanceTimeByFrame()
            t += 16
        }
        assertTrue("заставка не закончилась", done)
        assertTrue("вступление не отмечено", introAt >= 0)
        return t
    }

    @Test fun fullLastsAboutThreeSeconds() {
        val ms = shownMs(AnimationMode.Full)
        // 2,4 с показа + 0,6 с выхода + до 0,1 с на ровные кадры
        assertTrue("заставка $ms мс", ms in 2_950L..3_200L)
    }

    @Test fun reducedIsNotShortened() {
        assertTrue(shownMs(AnimationMode.Reduced) >= SplashMotion.MIN_SHOW + SplashMotion.FADE)
    }

    @Test fun offIsNotShortened() {
        assertTrue(shownMs(AnimationMode.Off) >= SplashMotion.MIN_SHOW)
    }

    @Test fun waitsForDataButNotForever() {
        var ready by mutableStateOf(false)
        var done by mutableStateOf(false)
        compose.mainClock.autoAdvance = false
        compose.setContent {
            AniLibertyTheme { SplashOverlay(ready = ready, target = null, onFinished = { done = true }) }
        }
        compose.mainClock.advanceTimeBy(5_000)
        assertFalse("ушла без данных раньше 8 с", done)
        ready = true
        compose.mainClock.advanceTimeBy(1_000)
        assertTrue(done)
    }

    @Test fun droppedFrameSlowsInsteadOfJumping() {
        assertEquals(116f, SplashMotion.step(100f, 16f))
        // зависание на 400 мс — шаг всего 34 мс
        assertEquals(134f, SplashMotion.step(100f, 400f))
        assertEquals(100f, SplashMotion.step(100f, -5f))
    }
}
