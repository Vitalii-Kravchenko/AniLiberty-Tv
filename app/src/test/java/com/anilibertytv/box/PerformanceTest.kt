package com.anilibertytv.box

import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.anilibertytv.box.core.designsystem.AniLibertyTheme
import com.anilibertytv.box.core.designsystem.AnimationMode
import com.anilibertytv.box.core.designsystem.AnimationSettings
import com.anilibertytv.box.core.designsystem.LocalAnimationMode
import com.anilibertytv.box.core.designsystem.backdropSize
import com.anilibertytv.box.core.update.UpdateSettings
import com.anilibertytv.box.core.update.UpdateState
import com.anilibertytv.box.core.util.DeviceProfile
import com.anilibertytv.box.core.util.UiState
import com.anilibertytv.box.feature.home.HomeContent
import com.anilibertytv.box.feature.settings.SettingsContent
import com.anilibertytv.box.feature.settings.SettingsSection
import com.anilibertytv.box.feature.update.UpdateActions
import com.anilibertytv.box.navigation.AppScaffold
import com.anilibertytv.box.navigation.RailItem
import com.github.takahirom.roborazzi.captureScreenRoboImage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Оптимизация для слабых приставок (§1.6 п.5, §3.5 п.10): «Анимации», класс устройства, размер фона. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "ru-w960dp-h540dp-land-television-xhdpi")
class PerformanceTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private fun focused(): String {
        val c = compose.onAllNodes(isFocused()).onLast().fetchSemanticsNode().config
        return (c.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text } + c.getOrNull(SemanticsProperties.ContentDescription).orEmpty()).joinToString(" ")
    }

    private fun key(k: Key) {
        compose.onAllNodes(isRoot()).onLast().performKeyInput { pressKey(k) }
        compose.waitForIdle()
    }

    private fun SemanticsNodeInteraction.press() {
        requestFocus()
        compose.waitForIdle()
        key(Key.DirectionCenter)
    }

    private fun shot(name: String) = captureScreenRoboImage("build/outputs/roborazzi/$name.png")

    @Test fun animationsSettingPicksMode() {
        var settings by mutableStateOf(AnimationSettings(choice = null, auto = AnimationMode.Reduced))
        val picked = mutableListOf<AnimationMode?>()
        compose.setContent {
            AniLibertyTheme {
                AppScaffold(RailItem.Settings, {}) {
                    SettingsContent(
                        UpdateState.Idle, UpdateSettings(), true, UpdateActions(), {}, {}, {},
                        initial = SettingsSection.Interface,
                        animations = settings,
                        onAnimations = { picked += it; settings = settings.copy(choice = it) },
                    )
                }
            }
        }
        compose.waitForIdle()
        // «Авто» на слабой приставке — «Упрощённые»
        compose.onNode(hasText("Авто · Упрощённые")).assertExists()
        shot("perf-settings-interface")

        compose.onNode(hasText("Анимации")).press()
        compose.mainClock.advanceTimeBy(400)
        // фокус — на текущем выборе
        assertTrue(focused(), focused().startsWith("Авто"))
        compose.onNode(hasText("Подобрано под эту приставку: сейчас «Упрощённые»")).assertExists()
        shot("perf-animations-sheet")

        key(Key.DirectionDown)
        assertTrue(focused(), focused().startsWith("Полные"))
        key(Key.DirectionCenter)
        assertEquals(listOf<AnimationMode?>(AnimationMode.Full), picked)
        compose.onNode(hasText("Полные")).assertExists()
    }

    @Test fun systemAnimationsOffWins() {
        compose.setContent {
            AniLibertyTheme {
                AppScaffold(RailItem.Settings, {}) {
                    SettingsContent(
                        UpdateState.Idle, UpdateSettings(), true, UpdateActions(), {}, {}, {},
                        initial = SettingsSection.Interface,
                        animations = AnimationSettings(choice = AnimationMode.Full, systemOff = true),
                    )
                }
            }
        }
        compose.waitForIdle()
        compose.onNode(hasText("Выключены")).assertExists()
        compose.onNode(hasText("В настройках Android анимации выключены — здесь они тоже выключены")).assertExists()
    }

    @Test fun effectiveMode() {
        assertEquals(AnimationMode.Full, AnimationSettings().effective)
        assertEquals(AnimationMode.Reduced, AnimationSettings(auto = AnimationMode.Reduced).effective)
        assertEquals(AnimationMode.Full, AnimationSettings(choice = AnimationMode.Full, auto = AnimationMode.Reduced).effective)
        assertEquals(AnimationMode.Off, AnimationSettings(choice = AnimationMode.Full, systemOff = true).effective)
    }

    @Test fun backdropDecodeSizeIsCapped() {
        // 4K-окно: фон декодируем в 1080p (8 МБ вместо 33), на слабой — в 720p
        assertEquals(IntSize(1920, 1080), backdropSize(IntSize(3840, 2160), weak = false))
        assertEquals(IntSize(1280, 720), backdropSize(IntSize(3840, 2160), weak = true))
        assertEquals(IntSize(1280, 720), backdropSize(IntSize(1920, 1080), weak = true))
        // 21:9 сохраняет пропорции, 720p и 1080p не трогаем
        assertEquals(IntSize(1920, 810), backdropSize(IntSize(2560, 1080), weak = false))
        assertEquals(IntSize(1920, 1080), backdropSize(IntSize(1920, 1080), weak = false))
        assertEquals(IntSize(1280, 720), backdropSize(IntSize(1280, 720), weak = false))
    }

    @Test fun weakDeviceProfile() {
        // Xiaomi TV Box S 3-го поколения: 2 ГБ, 4 ядра — полный режим
        assertFalse(DeviceProfile(lowRam = false, totalMemMb = 1_900, memoryClassMb = 192, cores = 4).weak)
        // Android сам считает слабым
        assertTrue(DeviceProfile(lowRam = true, totalMemMb = 1_900, memoryClassMb = 192, cores = 4).weak)
        // 1 ГБ памяти, маленький heap, 2 ядра
        assertTrue(DeviceProfile(lowRam = false, totalMemMb = 950, memoryClassMb = 128, cores = 4).weak)
        assertTrue(DeviceProfile(lowRam = false, totalMemMb = 1_900, memoryClassMb = 80, cores = 4).weak)
        assertTrue(DeviceProfile(lowRam = false, totalMemMb = 1_900, memoryClassMb = 192, cores = 2).weak)
        // память или heap не определились — на всякий случай упрощённый режим
        assertTrue(DeviceProfile(lowRam = false, totalMemMb = 0, memoryClassMb = 192, cores = 4).weak)
        assertTrue(DeviceProfile(lowRam = false, totalMemMb = 1_900, memoryClassMb = 0, cores = 4).weak)
    }

    /** Главная в «Упрощённых» и «Выключенных»: всё на месте, скелеты стоят без пульса. */
    @Test fun homeInReducedModes() {
        var mode by mutableStateOf(AnimationMode.Reduced)
        compose.setContent {
            val d = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(d.density, 1f), LocalAnimationMode provides mode) {
                AniLibertyTheme {
                    AppScaffold(RailItem.Home, {}) { HomeContent(UiState.Content(Samples.home), emptyList(), false, {}) }
                }
            }
        }
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(600)
        shot("perf-home-reduced")
        mode = AnimationMode.Off
        compose.waitForIdle()
        compose.onNode(hasText("Смотреть")).assertExists()
    }

    @Test fun loadingWithAnimationsOff() {
        compose.setContent {
            CompositionLocalProvider(LocalAnimationMode provides AnimationMode.Off) {
                AniLibertyTheme { AppScaffold(RailItem.Home, {}) { HomeContent(UiState.Loading, emptyList(), false, {}) } }
            }
        }
        compose.waitForIdle()
        shot("perf-home-loading-off")
    }
}
