package com.anilibertytv.box

import androidx.activity.ComponentActivity
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.anilibertytv.box.core.designsystem.AniLibertyTheme
import com.anilibertytv.box.core.designsystem.AppColors
import com.anilibertytv.box.feature.player.PlayerActions
import com.anilibertytv.box.feature.player.PlayerContent
import com.anilibertytv.box.feature.player.Tick
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.math.abs

/** Белый путь перемотки на полосе: видно, откуда начали, и туда можно вернуться (просьба с приставки). */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "ru-w960dp-h540dp-land-television-xhdpi")
class PlayerSeekLineTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val dur = 1_419_000L
    private val tick = mutableStateOf(Tick(positionMs = 420_000, durationMs = dur, bufferedMs = 470_000, isPlaying = true, buffering = false))

    /** Как в [com.anilibertytv.box.feature.player.PlayerViewModel]: шаги копятся, применяет их [commit]. */
    private val actions = object : PlayerActions {
        override fun seekBy(deltaSec: Int) = scrubBy(deltaSec)
        override fun scrubBy(deltaSec: Int) { tick.value = tick.value.let { it.copy(targetMs = it.shownMs + deltaSec * 1000L) } }
        override fun commitSeek() = commit()
        override fun cancelScrub() { tick.value = tick.value.copy(targetMs = null) }
    }

    private fun commit() { tick.value = tick.value.let { it.copy(targetMs = null, positionMs = it.targetMs ?: it.positionMs) } }

    private fun start(autoAdvance: Boolean = false) {
        compose.mainClock.autoAdvance = autoAdvance
        compose.setContent { AniLibertyTheme { PlayerContent(Samples.player, tick, actions, onBack = {}, onOpenRelease = {}) } }
        compose.mainClock.advanceTimeBy(500)
    }

    private fun press(key: Key, times: Int = 1) = repeat(times) {
        compose.onRoot().performKeyInput { pressKey(key) }
        compose.mainClock.advanceTimeBy(100)
    }

    /** Границы на полосе, мс серии: где кончается красное и где — белое за ним; белого пути нет — null. */
    private fun line(name: String): Pair<Long, Long?> {
        val px = compose.onRoot().captureToImage().toPixelMap()
        compose.onRoot().captureChecked("build/outputs/roborazzi/player-seek-$name.png")
        fun near(c: Color, to: Color) = abs(c.red - to.red) < 0.06f && abs(c.green - to.green) < 0.06f && abs(c.blue - to.blue) < 0.06f
        val left = 96 // отступ плеера, 48 dp; полоса симметрична
        val y = (px.height / 2 until px.height).maxBy { y -> (left until px.width - left).count { near(px[it, y], AppColors.Brand) } }
        val red = (left until px.width - left).last { near(px[it, y], AppColors.Brand) }
        val white = (red + 1 until px.width - left).lastOrNull { near(px[it, y], Color.White) }
        fun ms(x: Int) = (x - left) * dur / (px.width - 2 * left)
        // короче двух радиусов кружка (32 px) — это он сам, а не путь
        return ms(red) to white?.takeIf { it - red > 40 }?.let(::ms)
    }

    /** Допуск — радиус кружка (16 px, 13 с) и сглаживание края. */
    private fun assertNear(what: String, expected: Long, actual: Long?) =
        assertEquals(what, expected.toFloat(), actual?.toFloat() ?: -1f, 16_000f)

    @Test fun startStaysVisibleWhileLineIsShown() {
        start()
        press(Key.DirectionRight, 12)
        line("forward").let { (red, white) -> assertNear("начало", 420_000, red); assertNear("отметка", 540_000, white) }
        // шаги применились (1,5 с), серия пошла дальше — начало ещё на месте
        commit()
        compose.mainClock.advanceTimeBy(1_000)
        line("applied").let { (red, white) -> assertNear("начало после перехода", 420_000, red); assertNear("отметка", 540_000, white) }
        // вернулись назад дальше начала: белое теперь по другую сторону, начало то же
        press(Key.DirectionLeft, 30)
        line("back").let { (red, white) -> assertNear("отметка", 240_000, red); assertNear("начало", 420_000, white) }
        // полоса ушла: следующая перемотка начинается с нового места
        commit()
        compose.mainClock.advanceTimeBy(2_500)
        press(Key.DirectionRight, 12)
        line("again").let { (red, white) -> assertNear("новое начало", 240_000, red); assertNear("отметка", 360_000, white) }
    }

    @Test fun sameWithControls() {
        start(autoAdvance = true)
        press(Key.DirectionUp)
        press(Key.DirectionUp)
        compose.onNode(isFocused() and hasContentDescription("Полоса перемотки")).assertExists()
        press(Key.DirectionLeft, 18)
        line("menu-back").let { (red, white) -> assertNear("отметка", 240_000, red); assertNear("начало", 420_000, white) }
        press(Key.DirectionCenter)
        compose.mainClock.advanceTimeBy(300)
        line("menu-applied").let { (red, white) -> assertNear("новое место", 240_000, red); assertNull("белого пути больше нет", white) }
    }
}
