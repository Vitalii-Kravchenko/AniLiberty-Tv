package com.anilibertytv.box

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.anilibertytv.box.core.designsystem.AniLibertyTheme
import com.anilibertytv.box.feature.player.NEXT_LINE_TAG
import com.anilibertytv.box.feature.player.NextEpisodeCard
import com.anilibertytv.box.feature.player.PlayerFocus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** «Далее · через 10 с»: следующая серия включается, только когда красная полоса дошла до края (жалоба с приставки). */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "ru-w960dp-h540dp-land-television-xhdpi")
class NextCountdownTest {
    @get:Rule val compose = createComposeRule()

    private val running = mutableStateOf(true)
    private var videoLeft = Long.MAX_VALUE
    private var played = 0

    private fun show(total: Int) {
        compose.mainClock.autoAdvance = false
        compose.setContent {
            AniLibertyTheme {
                Box(Modifier.fillMaxSize()) {
                    NextEpisodeCard(
                        Samples.release, Samples.episodes[4], countdown = true, running = running.value, lifted = false, focus = PlayerFocus(),
                        onPlay = { played++ }, onCancel = {}, modifier = Modifier.align(Alignment.BottomEnd), total = total, videoLeftMs = { videoLeft },
                    )
                }
            }
        }
        compose.mainClock.advanceTimeByFrame()
    }

    /** Закрашенная часть полосы. */
    private fun line(): Float {
        val px = compose.onNodeWithTag(NEXT_LINE_TAG, useUnmergedTree = true).captureToImage().toPixelMap()
        return (0 until px.width).count { px[it, px.height / 2].run { red > 0.9f && green < 0.4f } } / px.width.toFloat()
    }

    private fun says(sec: Int) = compose.onAllNodesWithText("через $sec с", substring = true, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()

    /** До перехода: сколько прошло, мс. Перед самым переходом полоса полная. */
    private fun untilPlayed(): Long {
        val from = compose.mainClock.currentTime
        var full = 0f
        while (played == 0) {
            if (compose.mainClock.currentTime - from > 30_000) error("перехода нет, полоса $full")
            full = line()
            compose.mainClock.advanceTimeBy(100)
        }
        assertEquals("полоса перед переходом", 1f, full, 0.005f)
        return compose.mainClock.currentTime - from
    }

    private fun whole(total: Int) {
        show(total)
        assertTrue("в начале — $total", says(total))
        compose.mainClock.advanceTimeBy(total * 500L)
        assertEquals("в середине", 0.5f, line(), 0.04f)
        assertTrue(says(total - total / 2) || says(total - total / 2 + 1))
        val ms = total * 500L + untilPlayed()
        assertTrue("отсчёт $total с занял $ms мс", ms in total * 1_000L - 200..total * 1_000L + 300)
    }

    @Test fun ten() = whole(10)
    @Test fun five() = whole(5)
    @Test fun fifteen() = whole(15)

    /** Пауза: полоса стоит на месте и потом идёт дальше. */
    @Test fun pauseHolds() {
        show(10)
        compose.mainClock.advanceTimeBy(4_000)
        running.value = false
        compose.mainClock.advanceTimeBy(100)
        val at = line()
        compose.mainClock.advanceTimeBy(20_000)
        assertEquals(at, line(), 0.001f)
        assertEquals(0, played)
        running.value = true
        assertTrue(untilPlayed() in 5_500..6_400)
    }

    /** Полоса идёт ровно: за каждую секунду — одна и та же доля. */
    @Test fun steady() {
        videoLeft = 10_050
        show(10)
        val at = (0..9).map { line().also { compose.mainClock.advanceTimeBy(1_000) } }
        val steps = at.zipWithNext { a, b -> b - a }
        assertTrue("$steps", steps.all { it in 0.098f..0.108f })
    }

    /** Перемотали к самому концу: полоса доходит вместе с серией. */
    @Test fun soughtToTheEnd() {
        videoLeft = 6_000
        show(10)
        assertTrue("цифра — сколько осталось на деле", says(6))
        assertTrue(untilPlayed() in 5_700..6_300)
    }
}
