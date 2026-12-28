package com.anilibertytv.box

import androidx.activity.ComponentActivity
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.anilibertytv.box.core.designsystem.AniLibertyTheme
import com.anilibertytv.box.core.util.UiState
import com.anilibertytv.box.feature.home.HomeContent
import com.anilibertytv.shared.progress.ContinueItem
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Что наверху главной, когда фокус ушёл в боковое меню: то же, что было. Раньше вместо рекомендованного
 * возвращалась карточка, на которой стояли последней, — менялись и фон, и описание.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "ru-w960dp-h540dp-land-television-xhdpi")
class HeroMenuTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val items = (1..8).map { ContinueItem(it, "a$it", "Аниме $it", null, "r$it-e3", "3", null, null, 600, 1400, false, 0) }

    private fun open() {
        compose.setContent {
            AniLibertyTheme {
                Row {
                    Box(Modifier.width(60.dp).fillMaxHeight().testTag("menu").focusable())
                    HomeContent(UiState.Content(Samples.home), items, false, {})
                }
            }
        }
        settle()
    }

    private fun settle() { compose.mainClock.advanceTimeBy(1_000); compose.waitForIdle() }

    private fun press(key: Key, wait: Boolean = true) {
        compose.onRoot().performKeyInput { pressKey(key) }
        if (wait) settle()
    }

    private fun card() = compose.onAllNodes(hasText(compose.activity.getString(R.string.home_over_continue), substring = true)).fetchSemanticsNodes().isNotEmpty()

    @Test fun slideStaysBehindMenu() {
        open()
        assertEquals("сначала слайд", false, card())
        press(Key.DirectionDown)
        assertEquals("карточка", true, card())
        press(Key.DirectionUp)
        assertEquals("вернулись к слайду", false, card())
        press(Key.DirectionDown)
        assertEquals("та же карточка снова", true, card())
        press(Key.DirectionUp)
        press(Key.DirectionLeft)
        compose.onNodeWithTag("menu").assertIsFocused()
        assertEquals("меню открыто, наверху слайд", false, card())
    }

    @Test fun cardStaysBehindMenu() {
        open()
        press(Key.DirectionDown)
        press(Key.DirectionLeft)
        compose.onNodeWithTag("menu").assertIsFocused()
        assertEquals("меню открыто, наверху карточка", true, card())
    }

    /** Мелькнули по карточке и сразу назад к слайду: через 300 мс карточка его не заменяет. */
    @Test fun quickPassOverCard() {
        open()
        press(Key.DirectionDown, wait = false)
        press(Key.DirectionUp, wait = false)
        settle()
        assertEquals(false, card())
        press(Key.DirectionLeft)
        assertEquals(false, card())
    }
}
