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
import androidx.compose.ui.test.onNodeWithText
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
 * «Пропустить опенинг / эндинг», белая и чёрная: ни сверху, ни снизу, ни над красной полоской отсчёта нет чужих
 * черт — все границы на целых пикселях. Проверяется каждый кадр: вход и уход фокуса, подъём над меню.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "ru-w960dp-h540dp-land-television-xhdpi")
class SkipLineTest {
    @get:Rule val compose = createComposeRule()

    private val frame = mutableStateOf(Color.White)
    private val alpha = mutableStateOf(1f)
    private val lifted = mutableStateOf(false)
    private val passed = mutableStateOf<Float?>(1f)
    private val focus = PlayerFocus()

    private fun show(segment: PlaybackRules.Segment, scale: Float) = compose.setContent {
        CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, scale)) {
            AniLibertyTheme {
                Box(Modifier.fillMaxSize().background(frame.value)) {
                    // куда уходит фокус с кнопки
                    Box(Modifier.size(1.dp).focusRequester(focus.play).focusable())
                    SkipButton(
                        segment, SkipMode.Manual, lifted = lifted.value, focus = focus, onSkip = {}, onHiddenKey = { false },
                        modifier = Modifier.align(Alignment.BottomEnd).graphicsLayer { this.alpha = this@SkipLineTest.alpha.value }, passed = passed.value?.let { v -> { v } },
                    )
                }
            }
        }
    }

    private fun hex(c: Color) = "%02x%02x%02x".format((c.red * 255).toInt(), (c.green * 255).toInt(), (c.blue * 255).toInt())

    /** Столбцы сквозь кнопку в её полях, слева и справа от слов: сверху вниз только кадр, кнопка, полоска и снова кадр. */
    private fun foreign(what: String, red: Boolean): List<String> {
        val px = compose.onRoot().captureToImage().toPixelMap()
        val b = compose.onNodeWithText("Пропустить", substring = true, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        val d = px.height / 540f
        val bg = hex(frame.value)
        return listOf(b.left - 44 * d, b.right + 9 * d).mapNotNull { at ->
            val x = at.toInt()
            val seen = (0 until px.height).map { hex(px[x, it]) }.fold(listOf<String>()) { l, c -> if (l.lastOrNull() == c) l else l + c }
            // белая кнопка на белом кадре с ним сливается
            fun way(plate: String) = (listOf(bg, plate) + (if (red) listOf("fe3635") else emptyList()) + bg).fold(listOf<String>()) { l, c -> if (l.lastOrNull() == c) l else l + c }
            if (seen == way("ffffff") || seen == way("202020")) null else "$what x=$x: $seen"
        }
    }

    private fun check(segment: PlaybackRules.Segment, scale: Float = 1f) {
        show(segment, scale)
        compose.waitForIdle()
        val bad = mutableListOf<String>()
        for (part in listOf(1f, null)) for (f in listOf(Color(0xFF00A000), Color.White, Color.Black)) {
            passed.value = part
            frame.value = f
            compose.waitForIdle()
            val name = "$segment, отсчёт $part, кадр ${hex(f)}"
            fun look(what: String) { bad += foreign("$name, $what", red = part != null) }
            look("без фокуса")
            compose.mainClock.autoAdvance = false
            compose.runOnUiThread { focus.skip.requestFocus() }
            repeat(14) { compose.mainClock.advanceTimeByFrame(); look("фокус, кадр $it") }
            repeat(30) { compose.mainClock.advanceTimeByFrame() }
            look("в фокусе")
            lifted.value = true
            repeat(14) { compose.mainClock.advanceTimeByFrame(); look("подъём, кадр $it") }
            lifted.value = false
            compose.runOnUiThread { focus.play.requestFocus() }
            repeat(14) { compose.mainClock.advanceTimeByFrame(); look("вниз, кадр $it") }
            compose.mainClock.autoAdvance = true
            compose.waitForIdle()
        }
        assertEquals(bad.joinToString("\n"), 0, bad.size)
    }

    /** Полоска на полпути: у её правого конца — сразу кнопка, без щели. */
    @Test fun noGapAtTheEnd() {
        passed.value = 0.437f
        frame.value = Color.Black
        show(PlaybackRules.Segment.Opening, 1f)
        for (on in listOf(false, true)) {
            compose.runOnUiThread { (if (on) focus.skip else focus.play).requestFocus() }
            compose.waitForIdle()
            val px = compose.onRoot().captureToImage().toPixelMap()
            val plate = if (on) "ffffff" else "202020"
            val y = (0 until px.height).last { hex(px[1800, it]) == plate } - 3
            val row = (1450 until 1800).map { hex(px[it, y]) }.fold(listOf<String>()) { l, c -> if (l.lastOrNull() == c) l else l + c }
            assertEquals("фокус $on", listOf("fe3635", plate), row)
        }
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
    @Test @Config(qualifiers = "ru-w960dp-h540dp-land-television-tvdpi") fun opening720p() = check(PlaybackRules.Segment.Opening)
    @Test @Config(qualifiers = "ru-w960dp-h540dp-land-television-xxxhdpi") fun ending4k() = check(PlaybackRules.Segment.Ending)
    @Test fun endingLargeText() = check(PlaybackRules.Segment.Ending, 1.3f)
}
