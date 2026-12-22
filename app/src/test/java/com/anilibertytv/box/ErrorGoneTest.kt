package com.anilibertytv.box

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.anilibertytv.box.core.data.CatalogRefs
import com.anilibertytv.box.core.designsystem.AniLibertyTheme
import com.anilibertytv.box.core.designsystem.AppButton
import com.anilibertytv.box.core.util.PagedState
import com.anilibertytv.box.core.util.UiState
import com.anilibertytv.box.feature.catalog.CatalogActions
import com.anilibertytv.box.feature.catalog.CatalogContent
import com.anilibertytv.box.feature.common.ErrorState
import com.anilibertytv.box.navigation.AppScaffold
import com.anilibertytv.box.navigation.RailItem
import com.anilibertytv.shared.catalog.CatalogFilter
import com.anilibertytv.shared.model.ReleaseDto
import com.anilibertytv.shared.model.SortingDto
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Проверка по отчётам, 47.9b: на экране ошибки фокус стоит на «Повторить». Сеть вернулась, данные
 * загрузились сами — кнопка исчезает вместе с фокусом, и он падал в боковое меню: оно раскрывалось.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "ru-w960dp-h540dp-land-television-xhdpi")
class ErrorGoneTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private var failed by mutableStateOf(true)

    private fun railExpanded() = compose.onAllNodesWithText("Расписание").fetchSemanticsNodes().isNotEmpty()

    private fun focused(): String {
        val c = compose.onAllNodes(isFocused()).fetchSemanticsNodes().lastOrNull()?.config ?: return "нет"
        return (c.getOrNull(SemanticsProperties.ContentDescription).orEmpty() + c.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text }).joinToString(" ")
    }

    /** Фокус не только есть, но и нарисован: кнопка и чип в фокусе — белые. */
    private fun assertFocusVisible() {
        val img = compose.onNode(isFocused()).captureToImage().toPixelMap()
        val c = img[img.width / 2, img.height / 8]
        assertTrue("фокус «${focused()}» не нарисован: $c", c.red > 0.9f && c.green > 0.9f && c.blue > 0.9f)
    }

    private fun press(key: Key) {
        compose.onRoot().performKeyInput { pressKey(key) }
        compose.waitForIdle()
    }

    private fun show(tab: RailItem, content: @Composable () -> Unit) {
        compose.setContent { AniLibertyTheme { AppScaffold(tab, {}) { content() } } }
        compose.waitForIdle()
        assertTrue("фокус: ${focused()}", "Повторить" in focused())
    }

    /** Загрузилось само: по кадрам следим, что меню не раскрывается ни на мгновение. */
    private fun loadAndWatch(expected: String) {
        compose.mainClock.autoAdvance = false
        compose.runOnUiThread { failed = false }
        var open = 0
        repeat(90) { compose.mainClock.advanceTimeByFrame(); if (railExpanded()) open++ }
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
        assertEquals("меню раскрывалось, кадров; фокус: ${focused()}", 0, open)
        assertTrue("фокус: ${focused()}, ждали $expected", expected in focused())
        assertFocusVisible()
    }

    private fun simple() = show(RailItem.Genres) {
        if (failed) ErrorState("Ошибка", "Нет сети", {}) else Column { AppButton("Первая", {}); AppButton("Вторая", {}) }
    }

    @Test fun contentTakesFocusFromRetry() {
        simple()
        loadAndWatch("Первая")
    }

    /** Любая кнопка, не только «Повторить»: исчезла с фокусом — фокус на первом элементе экрана. */
    @Test fun contentTakesFocusFromAnyButton() {
        show(RailItem.Genres) {
            val retry = remember { FocusRequester() }
            Column { AppButton("Первая", {}); if (failed) AppButton("Повторить", {}, Modifier.focusRequester(retry)) }
            LaunchedEffect(Unit) { retry.requestFocus() }
        }
        loadAndWatch("Первая")
    }

    /** Фокусу некуда встать, пока экран пуст: меню закрыто, а появился элемент — фокус на нём. */
    @Test fun focusWaitsForContent() {
        var empty by mutableStateOf(false)
        show(RailItem.Genres) { if (failed) ErrorState("Ошибка", "Нет сети", {}) else if (!empty) Column { AppButton("Первая", {}) } }
        compose.runOnUiThread { empty = true; failed = false }
        compose.mainClock.advanceTimeBy(700)
        compose.waitForIdle()
        assertTrue("меню раскрылось само", !railExpanded())
        compose.runOnUiThread { empty = false }
        compose.mainClock.advanceTimeBy(700)
        compose.waitForIdle()
        assertTrue("фокус: ${focused()}", "Первая" in focused() && !railExpanded())
    }

    /** На экране ошибки меню открывается стрелкой, как везде. */
    @Test fun leftStillOpensRail() {
        simple()
        press(Key.DirectionLeft)
        assertTrue("меню не раскрылось, фокус: ${focused()}", railExpanded())
        press(Key.DirectionUp)
        assertTrue("↑ в меню: ${focused()}", focused().startsWith("Моё"))
        press(Key.DirectionRight)
        assertTrue("→ на экран ошибки: ${focused()}", "Повторить" in focused() && !railExpanded())
        press(Key.DirectionLeft)
        // зритель сам ушёл в меню — загрузившийся экран фокус не отбирает
        compose.runOnUiThread { failed = false }
        compose.mainClock.advanceTimeBy(2_000)
        compose.waitForIdle()
        assertTrue("меню закрылось само, фокус: ${focused()}", railExpanded())
    }

    @Test fun catalogTakesFocusFromRetry() {
        val refs = CatalogRefs(
            sorting = listOf("A" to "Обновлены недавно", "B" to "Обновлены давно").map { (v, l) -> SortingDto(v, l) },
            genres = emptyList(), types = emptyList(), seasons = emptyList(), ageRatings = emptyList(),
            publishStatuses = emptyList(), productionStatuses = emptyList(), years = emptyList(),
        )
        val actions = object : CatalogActions {
            override fun update(change: (CatalogFilter) -> CatalogFilter) = Unit
            override fun reset() = Unit
            override fun loadMore() = Unit
            override fun retry() = Unit
            override fun lucky() = Unit
            override fun open(key: String) = Unit
        }
        show(RailItem.Catalog) {
            CatalogContent(
                if (failed) UiState.Error("нет сети") else UiState.Content(refs), CatalogFilter(sorting = "A"),
                if (failed) PagedState<ReleaseDto>(loading = false, error = "нет сети") else PagedState(Samples.others, total = Samples.others.size, loading = false),
                false, actions,
            )
        }
        loadAndWatch("Обновлены недавно")
    }
}
