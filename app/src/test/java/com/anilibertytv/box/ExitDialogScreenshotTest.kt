package com.anilibertytv.box

import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.unit.Density
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.anilibertytv.box.core.designsystem.AniLibertyTheme
import com.anilibertytv.box.core.util.UiState
import com.anilibertytv.box.feature.common.ConfirmDialog
import com.anilibertytv.box.feature.home.HomeContent
import com.anilibertytv.box.navigation.AppScaffold
import com.anilibertytv.box.navigation.RailItem
import com.github.takahirom.roborazzi.captureScreenRoboImage
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Диалог «Выйти из AniLiberty?» (§2.1): компактный, всё по центру; фокус сразу на «Остаться»;
 * «Выйти» красная, в фокусе — белая. Текст 100% и 130%, 720p / 1080p / 4K.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "ru-w960dp-h540dp-land-television-xhdpi")
class ExitDialogScreenshotTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private fun focused(): String {
        // у главной под диалогом свой фокус (своё окно) — смотрим только в диалоге
        val c = compose.onNode(isFocused() and hasAnyAncestor(isDialog())).fetchSemanticsNode().config
        return c.getOrNull(SemanticsProperties.Text).orEmpty().joinToString(" ") { it.text }
    }

    private fun shots(name: String, fontScale: Float) {
        compose.setContent {
            val d = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(d.density, fontScale)) {
                AniLibertyTheme {
                    AppScaffold(RailItem.Home, {}) { HomeContent(UiState.Content(Samples.home), Samples.continueItems, false, {}) }
                    ConfirmDialog("Выйти из AniLiberty?", "Выйти", "Остаться", {}, {})
                }
            }
        }
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(600)
        // фокус сразу на безопасной кнопке
        assertEquals("Остаться", focused())
        captureScreenRoboImage("build/outputs/roborazzi/$name.png")
        compose.onNode(isDialog()).performKeyInput { pressKey(Key.DirectionRight) }
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(600)
        assertEquals("Выйти", focused())
        captureScreenRoboImage("build/outputs/roborazzi/$name-exit.png")
    }

    @Test fun dialog() = shots("exit-dialog", 1f)
    @Test fun dialogFont130() = shots("exit-dialog-font130", 1.3f)

    @Config(qualifiers = "ru-w960dp-h540dp-land-television-tvdpi")
    @Test fun dialog720p() = shots("exit-dialog-720p", 1f)

    @Config(qualifiers = "ru-w960dp-h540dp-land-television-xxxhdpi")
    @Test fun dialog4k() = shots("exit-dialog-4k", 1.3f)
}
