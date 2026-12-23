package com.anilibertytv.box

import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.unit.Density
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.anilibertytv.box.core.designsystem.AniLibertyTheme
import com.anilibertytv.box.feature.player.AdUi
import com.anilibertytv.box.feature.player.ads.AD_TAKING_LONG_MS
import com.anilibertytv.box.feature.player.ads.AdActions
import com.anilibertytv.box.feature.player.ads.AdScreen
import com.anilibertytv.shared.ads.AdPod
import com.anilibertytv.shared.ads.AdState
import com.anilibertytv.shared.model.AdMarkingDto
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Реклама перед эпизодом (§7.6): тексты и раскладка плеера сайта, автофокус кнопок, пульт.
 * Скриншоты: 1080p, 720p, 4K, 21:9; текст 100% и 130%.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "ru-w960dp-h540dp-land-television-xhdpi")
class AdScreenTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private class Recorder : AdActions {
        val calls = mutableListOf<String>()
        override fun skip() { calls += "skip" }
        override fun dismiss() { calls += "dismiss" }
        override fun pause() { calls += "pause" }
        override fun resume() { calls += "resume" }
        override fun togglePause() { calls += "toggle" }
    }

    private val marking = AdMarkingDto("ad1", erid = "x9wv57c6NTy", companyItn = "874095003025", companyName = "ООО «Рекламная сеть»")
    private val loading = AdUi(AdState(active = true, loading = true, pod = AdPod(1, 3)))
    private val waiting = AdUi(
        AdState(active = true, currentSec = 3.2, durationSec = 20.0, skipAfterSec = 5.0, id = "ad1", pod = AdPod(1, 3)),
        marking,
    )
    private val skippable = AdUi(waiting.state.copy(currentSec = 6.0, skippable = true), marking)
    private val paused = AdUi(waiting.state.copy(paused = true), marking)

    private val actions = Recorder()
    private var backs = 0
    private val state = mutableStateOf(loading)

    private val long = mutableStateOf(false)
    private val version = mutableStateOf(0)
    private var shown = false

    /** Контент ставится один раз; новый экран — через key(version), как новый показ. */
    private fun start(ad: AdUi, fontScale: Float = 1f, long: Boolean = false) {
        state.value = ad
        this.long.value = long
        version.value++
        if (!shown) {
            shown = true
            compose.setContent {
                val d = LocalDensity.current
                CompositionLocalProvider(LocalDensity provides Density(d.density, fontScale)) {
                    AniLibertyTheme {
                        key(version.value) {
                            AdScreen(
                                ad = state.value,
                                actions = actions,
                                onBack = { backs++ },
                                initialTakingLong = this@AdScreenTest.long.value,
                                video = {
                                    // вместо ролика — «кадр» с градиентом
                                    Box(Modifier.fillMaxSize().background(Brush.linearGradient(listOf(Color(0xFF3B5B7A), Color(0xFF7A3B5B)))))
                                },
                            )
                        }
                    }
                }
            }
        }
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(500)
    }

    private fun focused(): String {
        val c = compose.onNode(isFocused()).fetchSemanticsNode().config
        return c.getOrNull(SemanticsProperties.Text).orEmpty().joinToString(" ") { it.text }
    }

    private fun press(key: Key) {
        compose.onRoot().performKeyInput { pressKey(key) }
        compose.mainClock.advanceTimeBy(300)
    }

    private fun shot(name: String) = captureScreen("build/outputs/roborazzi/$name.png")

    private fun states(prefix: String, fontScale: Float) {
        start(loading, fontScale)
        compose.onNode(hasText("Загружается реклама 1 из 3")).assertExists()
        compose.onNode(hasText("Эпизод начнётся сразу после рекламы")).assertExists()
        shot("$prefix-loading")
        start(loading, fontScale, long = true)
        assertEquals("Продолжить без рекламы", focused())
        shot("$prefix-long")
        start(waiting, fontScale)
        compose.onNode(hasText("Пропустить через 2")).assertExists()
        compose.onNode(hasText("erid: x9wv57c6NTy · ИНН: 874095003025")).assertExists()
        shot("$prefix-playing")
        start(skippable, fontScale)
        assertEquals("Пропустить рекламу", focused())
        shot("$prefix-skip")
        start(paused, fontScale)
        assertEquals("Продолжить", focused())
        shot("$prefix-paused")
    }

    @Test fun screens1080p() = states("ad", 1f)
    @Test fun screensFont130() = states("ad-font130", 1.3f)

    @Config(qualifiers = "ru-w960dp-h540dp-land-television-tvdpi")
    @Test fun screens720p() = states("ad-720p", 1f)

    @Config(qualifiers = "ru-w960dp-h540dp-land-television-xxxhdpi")
    @Test fun screens4kFont130() = states("ad-4k-font130", 1.3f)

    @Config(qualifiers = "ru-w1260dp-h540dp-land-television-xhdpi")
    @Test fun screens21x9() = states("ad-21x9", 1f)

    @Test fun takingLongAfterFourSeconds() {
        start(loading)
        compose.onNode(hasText("Дольше обычного — можно продолжить без рекламы")).assertDoesNotExist()
        compose.mainClock.advanceTimeBy(AD_TAKING_LONG_MS)
        compose.waitForIdle()
        compose.onNode(hasText("Дольше обычного — можно продолжить без рекламы")).assertExists()
        assertEquals("Продолжить без рекламы", focused())
        press(Key.DirectionCenter)
        assertEquals(listOf("dismiss"), actions.calls)
    }

    @Test fun remoteDuringAd() {
        start(waiting)
        // стрелки не перематывают и не уводят фокус
        press(Key.DirectionLeft)
        press(Key.DirectionRight)
        press(Key.DirectionUp)
        assertEquals(emptyList<String>(), actions.calls)
        press(Key.MediaPlayPause)
        press(Key.DirectionCenter)
        assertEquals(listOf("toggle", "toggle"), actions.calls)
        // кнопка пропуска появилась — фокус на ней, OK пропускает
        state.value = skippable
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(300)
        assertEquals("Пропустить рекламу", focused())
        press(Key.DirectionLeft)
        assertEquals("Пропустить рекламу", focused())
        press(Key.DirectionCenter)
        assertEquals(listOf("toggle", "toggle", "skip"), actions.calls)
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        assertEquals(1, backs)
    }

    /** OK без кнопки — пауза; «Продолжить» появилась под тем же нажатием, и отпускание снимало паузу само. */
    @Test fun okPausesOnce() {
        start(waiting)
        fun ok(ms: Long) = compose.onRoot().performKeyInput {
            keyDown(Key.DirectionCenter)
            advanceEventTime(20)
        }.also {
            state.value = if (state.value.state.paused) waiting else paused
            compose.waitForIdle()
            compose.mainClock.advanceTimeBy(200)
            compose.onRoot().performKeyInput { advanceEventTime(ms); keyUp(Key.DirectionCenter) }
            compose.mainClock.advanceTimeBy(300)
        }
        ok(60)
        assertEquals(listOf("toggle"), actions.calls)
        assertEquals("Продолжить", focused())
        // и если OK придержали
        state.value = waiting
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(300)
        actions.calls.clear()
        ok(1_200)
        assertEquals(listOf("toggle"), actions.calls)
        // следующее нажатие — как обычно
        press(Key.DirectionCenter)
        assertEquals(listOf("toggle", "resume"), actions.calls)
    }
}
