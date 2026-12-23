package com.anilibertytv.box

import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.anilibertytv.box.core.designsystem.AniLibertyTheme
import com.anilibertytv.box.core.util.UiState
import com.anilibertytv.box.feature.home.HomeContent
import com.anilibertytv.box.navigation.AppScaffold
import com.anilibertytv.box.navigation.RailItem
import com.anilibertytv.shared.model.NameDto
import com.anilibertytv.shared.model.ReleaseDto
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Главная обновилась сама (сеть вернулась, открыли через полчаса), а в ряду уже другие карточки: фокус
 * остаётся в том же ряду, а не пропадает (случайный пульт с помехами, 23.12.2026).
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "ru-w960dp-h540dp-land-television-xhdpi")
class HomeRefreshTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private fun some(name: String, ids: IntRange) = ids.map { ReleaseDto(id = it, alias = "a$it", name = NameDto(main = "$name $it")) }

    private var data by mutableStateOf(
        Samples.homeAll.copy(latest = some("Новое", 1..12), today = emptyList(), videos = emptyList(), season = emptyList(), recommended = some("Совет", 101..114)),
    )

    private fun press(key: Key, times: Int = 1) = repeat(times) { compose.onRoot().performKeyInput { pressKey(key) }; compose.waitForIdle() }

    private fun focus(): String {
        compose.mainClock.advanceTimeBy(1_000)
        compose.waitForIdle()
        val node = compose.onAllNodes(isFocused()).fetchSemanticsNodes().firstOrNull() ?: return "фокуса нет"
        val c = node.config
        return (c.getOrNull(SemanticsProperties.ContentDescription).orEmpty() + c.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text }).joinToString(" ")
    }

    private fun check(name: String) = focus().let { assertTrue("фокус не на «$name»: $it", name in it) }

    /** Открыли главную и встали на [n]-ю карточку ряда «Рекомендуемые». */
    private fun open(n: Int) {
        compose.setContent { AniLibertyTheme { AppScaffold(RailItem.Home, {}) { HomeContent(UiState.Content(data), emptyList(), false, {}) } } }
        compose.waitForIdle()
        press(Key.DirectionDown, 2)
        press(Key.DirectionRight, n - 1)
        check("Совет ${100 + n}")
    }

    @Test fun otherCardsInTheRow() {
        open(3)
        data = data.copy(recommended = some("Совет", 201..214))
        check("Совет 203")
    }

    @Test fun otherCardsAndDown() {
        open(3)
        data = data.copy(recommended = some("Совет", 201..214))
        press(Key.DirectionDown)
        check("Дом теней")
    }

    @Test fun shorterRow() {
        open(9)
        data = data.copy(recommended = some("Совет", 201..203))
        check("Совет 203")
    }

    @Test fun rowIsGone() {
        open(3)
        data = data.copy(recommended = emptyList())
        check("Смотреть")
    }

    /** Зритель в боковом меню: обновление фокус у него не забирает. */
    @Test fun menuKeepsFocus() {
        open(1)
        press(Key.DirectionLeft)
        val menu = focus()
        assertTrue(menu, "Совет" !in menu)
        data = data.copy(recommended = some("Совет", 201..214))
        focus().let { assertTrue("было «$menu», стало «$it»", it == menu) }
    }
}
