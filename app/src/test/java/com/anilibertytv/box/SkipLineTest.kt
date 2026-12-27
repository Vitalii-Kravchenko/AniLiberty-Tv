package com.anilibertytv.box

import androidx.compose.ui.unit.dp
import androidx.compose.ui.focus.focusRequester
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.focusable
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.Density
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.anilibertytv.box.core.datastore.SkipMode
import com.anilibertytv.box.core.designsystem.AniLibertyTheme
import com.anilibertytv.box.feature.player.PlayerFocus
import com.anilibertytv.box.feature.player.SkipButton
import com.anilibertytv.shared.player.PlaybackRules
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * «Пропустить опенинг / эндинг»: под красной полоской отсчёта не видно самой кнопки — ни белой (в фокусе),
 * ни чёрной. Проверяется каждый кадр: появление, вход и уход фокуса, подъём над меню.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "ru-w960dp-h540dp-land-television-xhdpi")
class SkipLineTest {
    @get:Rule val compose = createComposeRule()

    private val frame = mutableStateOf(Color.White)
    private val alpha = mutableStateOf(1f)
    private val lifted = mutableStateOf(false)
    private val focus = PlayerFocus()

    private fun show(segment: PlaybackRules.Segment, scale: Float) = compose.setContent {
        CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, scale)) {
            AniLibertyTheme {
                Box(Modifier.fillMaxSize().background(frame.value)) {
                    // куда уходит фокус с кнопки
                    Box(Modifier.size(1.dp).focusRequester(focus.play).focusable())
                    SkipButton(
                        segment, SkipMode.Manual, lifted = lifted.value, focus = focus, onSkip = {}, onHiddenKey = { false },
                        modifier = Modifier.align(Alignment.BottomEnd).graphicsLayer { this.alpha = this@SkipLineTest.alpha.value }, passed = { 1f },
                    )
                }
            }
        }
    }

    /** Что видно под полоской, снизу вверх: только кадр, красный и их смесь. Возвращает найденное чужое. */
    private fun foreign(what: String, still: Boolean = false): List<String> {
        val px = compose.onRoot().captureToImage().toPixelMap()
        val out = mutableListOf<String>()
        // середина кнопки: слева и справа от неё полоска скруглена
        val red = (0 until px.height).flatMap { y -> listOf(1420, 1600, 1700).map { it to y } }
        for (x in listOf(1420, 1600, 1700)) {
            val rows = (0 until px.height).filter { y -> red.contains(x to y) && px[x, y].let { it.red > 0.9f && it.green < 0.3f && it.blue < 0.3f } }
            val last = rows.maxOrNull() ?: continue
            for (y in last + 1..minOf(last + 3, px.height - 1)) {
                val c = px[x, y]
                // на белом кадре красная составляющая и у полоски, и у кадра полная; на чёрном зелёной почти нет
                val bad = if (frame.value == Color.White) c.red < 0.97f else c.green > 0.22f || (c.red > 0.1f && c.green > c.red * 0.4f)
                if (bad) out += "$what x=$x y=$y (под полоской +${y - last}): ${(c.red * 255).toInt()},${(c.green * 255).toInt()},${(c.blue * 255).toInt()}"
                // кнопка стоит на месте — под полоской сразу кадр, без полузакрашенной строки
                if (still && c != frame.value) out += "$what x=$x: край размыт ${(c.red * 255).toInt()},${(c.green * 255).toInt()},${(c.blue * 255).toInt()}"
            }
        }
        return out
    }

    private fun check(segment: PlaybackRules.Segment, scale: Float = 1f) {
        show(segment, scale)
        compose.waitForIdle()
        val bad = mutableListOf<String>()
        for (f in listOf(Color.White, Color.Black)) {
            frame.value = f
            compose.waitForIdle()
            bad += foreign("$segment кадр $f, без фокуса", still = true)
            compose.mainClock.autoAdvance = false
            compose.runOnUiThread { focus.skip.requestFocus() }
            repeat(16) { compose.mainClock.advanceTimeByFrame(); bad += foreign("$segment кадр $f, фокус, кадр $it") }
            repeat(30) { compose.mainClock.advanceTimeByFrame() }
            bad += foreign("$segment кадр $f, в фокусе", still = true)
            lifted.value = true
            repeat(16) { compose.mainClock.advanceTimeByFrame(); bad += foreign("$segment кадр $f, подъём, кадр $it") }
            lifted.value = false
            compose.runOnUiThread { focus.play.requestFocus() }
            repeat(16) { compose.mainClock.advanceTimeByFrame(); bad += foreign("$segment кадр $f, вниз, кадр $it") }
            compose.mainClock.autoAdvance = true
            compose.waitForIdle()
        }
        assertEquals(bad.joinToString("\n"), 0, bad.size)
    }

    /** Кнопка появилась сама: первым же видимым кадром — белая, без чёрной вспышки до прихода фокуса. */
    private fun appears(segment: PlaybackRules.Segment) {
        val on = mutableStateOf(false)
        val gray = Color(0xFF808080)
        compose.setContent {
            AniLibertyTheme {
                Box(Modifier.fillMaxSize().background(gray)) {
                    Box(Modifier.size(1.dp).focusRequester(focus.play).focusable())
                    if (on.value) SkipButton(segment, SkipMode.Manual, lifted = lifted.value, focus = focus, onSkip = {}, onHiddenKey = { false }, modifier = Modifier.align(Alignment.BottomEnd), passed = { 0f })
                }
            }
        }
        compose.waitForIdle()
        compose.runOnUiThread { focus.play.requestFocus() }
        compose.waitForIdle()
        compose.mainClock.autoAdvance = false
        on.value = true
        val seen = (0 until 20).map { n ->
            compose.mainClock.advanceTimeByFrame()
            // как в плеере: фокус просят через кадр после появления
            if (n == 3) compose.runOnUiThread { focus.skip.requestFocus() }
            // справа от слов
            compose.onRoot().captureToImage().toPixelMap()[1800, 930].let { (it.red * 255).toInt() }
        }
        println("$segment: $seen")
        assertEquals("ни одного чёрного кадра: $seen", emptyList<Int>(), seen.filter { it < 120 })
        assertEquals("стала белой: $seen", true, seen.last() > 240)
    }

    @Test fun openingAppearsWhite() = appears(PlaybackRules.Segment.Opening)
    @Test fun endingAppearsWhite() = appears(PlaybackRules.Segment.Ending)

    /** Фокус так и не пришёл (его держит другое окно) — кнопка всё равно видна. */
    @Test fun visibleWithoutFocus() {
        frame.value = Color.White
        show(PlaybackRules.Segment.Opening, 1f)
        compose.waitForIdle()
        assertEquals(true, compose.onRoot().captureToImage().toPixelMap()[1800, 930].red < 0.3f)
    }

    @Test fun opening() = check(PlaybackRules.Segment.Opening)
    @Test fun ending() = check(PlaybackRules.Segment.Ending)
    @Test fun endingLargeText() = check(PlaybackRules.Segment.Ending, 1.3f)
}
