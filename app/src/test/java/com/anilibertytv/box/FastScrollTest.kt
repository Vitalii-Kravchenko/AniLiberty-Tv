package com.anilibertytv.box

import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.anilibertytv.box.core.designsystem.AniLibertyTheme
import com.anilibertytv.box.core.util.UiState
import com.anilibertytv.box.feature.home.HomeContent
import com.anilibertytv.box.feature.home.HomeData
import com.anilibertytv.box.navigation.AppScaffold
import com.anilibertytv.box.navigation.RailItem
import com.anilibertytv.shared.model.NameDto
import com.anilibertytv.shared.model.ReleaseShortDto
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Удержание → на ряду постеров: фокус идёт с ограниченной частотой и встаёт на пивот. */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "ru-w960dp-h540dp-land-television-xhdpi")
class FastScrollTest {
    @get:Rule val compose = createComposeRule()

    private val data = HomeData(
        slides = emptyList(),
        latest = (0 until 40).map { ReleaseShortDto(id = it, name = NameDto("Аниме $it")) },
        today = emptyList(),
        recommended = emptyList(),
    )

    private fun focusedIndex(): Int =
        compose.onNode(isFocused()).fetchSemanticsNode()
            .config[SemanticsProperties.ContentDescription].first().removePrefix("Аниме ").toInt()

    private fun focusedBounds(): Rect = compose.onNode(isFocused()).fetchSemanticsNode().boundsInRoot

    @Test fun holdRightMovesThrottledAndKeepsPivot() {
        compose.setContent {
            AniLibertyTheme { AppScaffold(RailItem.Home, {}) { HomeContent(UiState.Content(data), emptyList(), false, {}) } }
        }
        compose.onNode(hasClickAction() and hasContentDescription("Аниме 0")).requestFocus()
        compose.waitForIdle()
        assertEquals(0, focusedIndex())

        // одно нажатие — один шаг
        compose.onRoot().performKeyInput { pressKey(Key.DirectionRight) }
        compose.waitForIdle()
        assertEquals(1, focusedIndex())

        // удержание 2 с: первый шаг сразу, повторы с 500 мс каждые 50 мс, пропускаем ~каждый второй
        compose.onRoot().performKeyInput {
            keyDown(Key.DirectionRight)
            advanceEventTime(2000)
            keyUp(Key.DirectionRight)
        }
        compose.mainClock.advanceTimeBy(1000)
        compose.waitForIdle()
        val idx = focusedIndex()
        println("FAST: index after hold = $idx")
        // без ограничения было бы 1 + 1 + 30 = 32; с ограничением 1 + 1 + 15..16
        assertTrue("фокус ушёл на $idx", idx in 15..20)

        // карточка в фокусе стоит на пивоте: меню 72 dp + безопасная зона 48 dp = 120 dp (×2 px)
        val left = focusedBounds().left / 2f
        println("FAST: focused card left = $left dp")
        assertTrue("карточка на $left dp, а не на пивоте", left in 112f..124f)
    }
}
