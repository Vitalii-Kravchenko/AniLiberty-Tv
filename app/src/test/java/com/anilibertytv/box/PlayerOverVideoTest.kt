package com.anilibertytv.box

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PixelMap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.DpRect
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.anilibertytv.box.core.designsystem.AniLibertyTheme
import com.anilibertytv.box.core.designsystem.AppColors
import com.anilibertytv.box.feature.player.ControlsOverlay
import com.anilibertytv.box.feature.player.PlayerActions
import com.anilibertytv.box.feature.player.PlayerFocus
import com.anilibertytv.box.feature.player.SeekOnlyOverlay
import com.anilibertytv.box.feature.player.SkipButton
import com.anilibertytv.box.feature.player.Tick
import com.anilibertytv.shared.player.PlaybackRules
import com.anilibertytv.box.core.datastore.SkipMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.math.abs

/** То, что плеер рисует поверх картинки: на белом кадре всё читается, полоска «Пропустить» касается краёв кнопки. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "ru-w960dp-h540dp-land-television-xhdpi")
class PlayerOverVideoTest {
    @get:Rule val compose = createComposeRule()

    private object NoActions : PlayerActions
    private val tick = mutableStateOf(Tick(positionMs = 129_000, durationMs = 1_419_000, bufferedMs = 160_000, isPlaying = true))

    private fun show(color: Color, scale: Float = 1f, content: @Composable () -> Unit) = compose.setContent {
        CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, scale)) {
            AniLibertyTheme { Box(Modifier.fillMaxSize().background(color)) { content() } }
        }
    }

    private fun pixels(): PixelMap = compose.onRoot().captureToImage().toPixelMap()
    private fun bounds(text: String): DpRect = compose.onNode(hasText(text, substring = true), useUnmergedTree = true).getUnclippedBoundsInRoot()

    /** Фон рядом с текстом: белый текст на нём читается, если он темнее половины. */
    private fun assertDark(what: String, x: Float, r: DpRect) {
        val px = pixels(); val k = px.width / 960f
        val c = px[(x * k).toInt(), (r.bottom.value * k).toInt() - 2]
        assertTrue("фон у «$what» слишком светлый: ${(c.red * 255).toInt()}", c.red < 0.47f)
    }

    private fun controlsOnWhite(scale: Float) {
        show(Color.White, scale) {
            ControlsOverlay(Samples.player, tick, PlayerFocus(), active = true, NoActions, skipVisible = false, onPanel = {}, onInput = {}, modifier = Modifier.fillMaxSize())
        }
        compose.onRoot().captureChecked("build/outputs/roborazzi/player-white-frame${if (scale > 1f) "-font130" else ""}.png")
        bounds("Эпизод ").let { assertDark("Эпизод", it.right.value + 6, it) }
        bounds("2:09").let { assertDark("время", it.right.value + 6, it) }
        bounds("−21:30").let { assertDark("остаток", it.left.value - 6, it) }
    }

    @Test fun controlsReadableOnWhiteFrame() = controlsOnWhite(1f)
    @Test fun controlsReadableOnWhiteFrameWithLargeText() = controlsOnWhite(1.3f)

    @Test fun seekLineReadableOnWhiteFrame() {
        show(Color.White) { SeekOnlyOverlay(Samples.player, tick, Modifier.fillMaxSize()) }
        compose.onRoot().captureChecked("build/outputs/roborazzi/player-white-frame-seek.png")
        bounds("2:09").let { assertDark("время", it.right.value + 6, it) }
        bounds("−21:30").let { assertDark("остаток", it.left.value - 6, it) }
    }

    /** Просьба с приставки: полоска впритык к низу, выезжает от левого края кнопки и доходит до правого. */
    @Test fun skipLineTouchesButtonEdges() {
        val passed = mutableStateOf(0f)
        val focus = PlayerFocus()
        show(Color.Blue) {
            Box(Modifier.fillMaxSize()) {
                SkipButton(
                    PlaybackRules.Segment.Opening, SkipMode.Manual, lifted = false, focus = focus, onSkip = {}, onHiddenKey = { false },
                    modifier = Modifier.align(Alignment.BottomEnd), passed = { passed.value },
                )
            }
        }
        fun red(c: Color) = abs(c.red - AppColors.Brand.red) < 0.1f && abs(c.green - AppColors.Brand.green) < 0.1f
        for (focused in listOf(false, true)) {
            if (focused) compose.runOnIdle { focus.skip.requestFocus() }
            passed.value = 0.5f
            compose.waitForIdle()
            val half = pixels()
            // кнопка — всё, что не синий фон; её размер в фокусе больше, полоска растёт вместе с ней
            fun button(px: PixelMap, y: Int) = (0 until px.width).filter { px[it, y].blue < 0.99f || px[it, y].red > 0.1f }
            val rows = (0 until half.height).filter { button(half, it).size > 40 }
            val bottom = rows.last()
            val left = button(half, (rows.first() + bottom) / 2).first(); val right = button(half, (rows.first() + bottom) / 2).last()
            compose.onRoot().captureChecked("build/outputs/roborazzi/player-skip-line${if (focused) "-focused" else ""}.png")
            val line = button(half, bottom - 1).filter { red(half[it, bottom - 1]) }
            assertTrue("полоска не касается низа (фокус: $focused)", line.size > 60)
            // у самого низа край скруглён на 12 dp; полоска начинается там же, где кнопка
            assertTrue("полоска начинается не от края", line.first() - button(half, bottom - 1).first() <= 3)
            // у самого края кнопки пиксели закрашены частично: из-под полоски не проступает её белый фон
            val edge = line.drop(8).dropLast(8).flatMap { x -> (bottom - 3..minOf(bottom + 2, half.height - 1)).map { half[x, it].green } }.max()
            assertTrue("под полоской видна сама кнопка (фокус: $focused): $edge", edge < 0.25f)
            val top = button(half, bottom - 7).filter { red(half[it, bottom - 7]) }
            assertTrue("половина отсчёта — половина кнопки: ${top.last()} из $left..$right", abs(top.last() - (left + right) / 2) <= 4)
            passed.value = 1f
            compose.waitForIdle()
            val full = pixels()
            val end = button(full, bottom - 1)
            assertEquals("полоска не доходит до правого края", end.last().toFloat(), end.last { red(full[it, bottom - 1]) }.toFloat(), 3f)
            passed.value = 0f
            compose.waitForIdle()
            val none = pixels()
            assertTrue("полоска видна до начала отсчёта", button(none, bottom - 1).none { red(none[it, bottom - 1]) })
        }
    }
}
