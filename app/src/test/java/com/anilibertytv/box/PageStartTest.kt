package com.anilibertytv.box

import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.anilibertytv.box.core.data.CatalogRefs
import com.anilibertytv.box.core.designsystem.AniLibertyTheme
import com.anilibertytv.box.core.util.PagedState
import com.anilibertytv.box.core.util.UiState
import com.anilibertytv.box.feature.catalog.CatalogActions
import com.anilibertytv.box.feature.catalog.CatalogContent
import com.anilibertytv.box.feature.genres.GenresContent
import com.anilibertytv.box.feature.schedule.ScheduleContent
import com.anilibertytv.box.feature.schedule.Week
import com.anilibertytv.box.navigation.AppScaffold
import com.anilibertytv.box.navigation.LocalPageStart
import com.anilibertytv.box.navigation.PageStart
import com.anilibertytv.box.navigation.RailItem
import com.anilibertytv.shared.catalog.CatalogFilter
import com.anilibertytv.shared.model.FranchiseDto
import com.anilibertytv.shared.model.GenreDto
import com.anilibertytv.shared.model.PublishDayDto
import com.anilibertytv.shared.model.ReleaseDto
import com.anilibertytv.shared.model.ScheduleItemDto
import com.anilibertytv.shared.model.SortingDto
import com.anilibertytv.shared.schedule.groupByDay
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Вкладка из бокового меню ставит фокус на первый элемент один раз — сразу. Нашла проверка на
 * эмуляторе: `scrollToItem` у сетки, которой ещё нет на экране, ждал её появления, и фокус
 * возвращался на первую вкладку, когда человек уже ушёл дальше («Жанры» → «Франшизы» — и обратно).
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "ru-w960dp-h540dp-land-television-xhdpi")
class PageStartTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private var loaded by mutableStateOf(false)
    private val releases: List<ReleaseDto> = (Samples.others + Samples.others).mapIndexed { i, r -> r.copy(id = 900 + i) }

    private fun press(key: Key, times: Int = 1) = repeat(times) {
        compose.onRoot().performKeyInput { pressKey(key) }
        compose.waitForIdle()
    }

    private fun focused(): String {
        val c = compose.onNode(isFocused()).fetchSemanticsNode().config
        return (c.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text } + c.getOrNull(SemanticsProperties.ContentDescription).orEmpty()).joinToString(" ")
    }

    private fun assertFocused(prefix: String) = assertTrue("фокус на «${focused()}», ждали «$prefix»", focused().startsWith(prefix))

    /** Вкладку только что выбрали в меню. */
    private fun openFromRail(item: RailItem, content: @Composable () -> Unit) {
        val pageStart = PageStart().apply { request(item) }
        compose.setContent {
            AniLibertyTheme {
                CompositionLocalProvider(LocalPageStart provides pageStart) { AppScaffold(item, {}) { content() } }
            }
        }
        compose.waitForIdle()
    }

    private fun load() {
        compose.runOnUiThread { loaded = true }
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(500)
        compose.waitForIdle()
    }

    @Test fun franchisesTabKeepsFocus() {
        val genres = (1..20).map { GenreDto(it, "Жанр $it", totalReleases = it) }
        val franchises = (1..12).map { FranchiseDto(id = "f$it", name = "Франшиза $it", firstYear = 2013, lastYear = 2015, totalReleases = 2) }
        openFromRail(RailItem.Genres) { GenresContent(UiState.Content(genres), UiState.Content(franchises), {}, {}, {}) }
        assertFocused("Жанры")
        press(Key.DirectionRight)
        assertFocused("Франшизы")
        press(Key.DirectionDown)
        assertFocused("Франшиза ")
    }

    /** Сеть медленная: пока каталог грузился, ушли вниз по фильтрам — фокус остаётся там. */
    @Test fun catalogLoadedLaterKeepsFocus() {
        val refs = CatalogRefs(
            sorting = listOf("A" to "Обновлены недавно", "B" to "Обновлены давно", "C" to "Самые новые").map { (v, l) -> SortingDto(v, l) },
            genres = emptyList(), types = emptyList(), seasons = emptyList(), ageRatings = emptyList(),
            publishStatuses = emptyList(), productionStatuses = emptyList(), years = (1995..2027).toList(),
        )
        val actions = object : CatalogActions {
            override fun update(change: (CatalogFilter) -> CatalogFilter) = Unit
            override fun reset() = Unit
            override fun loadMore() = Unit
            override fun retry() = Unit
            override fun lucky() = Unit
            override fun open(key: String) = Unit
        }
        openFromRail(RailItem.Catalog) {
            CatalogContent(
                UiState.Content(refs), CatalogFilter(sorting = "A"),
                if (loaded) PagedState(releases, total = releases.size, loading = false) else PagedState(emptyList(), loading = true),
                false, actions,
            )
        }
        val first = focused()
        press(Key.DirectionDown, 2)
        val moved = focused()
        assertTrue("↓ не увёл фокус с «$first»", moved != first)
        load()
        assertFocused(moved)
    }

    /** Сегодня серий нет — сетки на экране нет; уходим на день, где они есть. */
    @Test fun scheduleEmptyTodayKeepsFocus() {
        val week: Week = groupByDay(releases.map { ScheduleItemDto(release = it.copy(publishDay = PublishDayDto(3, "")), nextEpisodeNumber = 11) })
        openFromRail(RailItem.Schedule) { ScheduleContent(UiState.Content(week), today = 2, onOpen = {}, onRetry = {}) }
        assertFocused("Вторник")
        press(Key.DirectionRight)
        compose.mainClock.advanceTimeBy(500)
        compose.waitForIdle()
        assertFocused("Среда")
    }

    /** Без интернета (проверка по отчётам, 56.3): фокус уже отдан «Повторить» — страница не возвращает его в панель. */
    @Test fun catalogErrorKeepsRetryFocused() {
        var refs by mutableStateOf<UiState<CatalogRefs>>(UiState.Loading)
        var results by mutableStateOf(PagedState<ReleaseDto>(loading = true))
        val actions = object : CatalogActions {
            override fun update(change: (CatalogFilter) -> CatalogFilter) = Unit
            override fun reset() = Unit
            override fun loadMore() = Unit
            override fun retry() = Unit
            override fun lucky() = Unit
            override fun open(key: String) = Unit
        }
        compose.mainClock.autoAdvance = false
        val pageStart = PageStart().apply { request(RailItem.Catalog) }
        compose.setContent {
            AniLibertyTheme {
                CompositionLocalProvider(LocalPageStart provides pageStart) {
                    AppScaffold(RailItem.Catalog, {}) { CatalogContent(refs, CatalogFilter(sorting = "A"), results, false, actions) }
                }
            }
        }
        repeat(4) { compose.mainClock.advanceTimeByFrame() }
        // сортировок ещё нет — фокус достался единственной кнопке
        compose.onNode(hasText("Мне повезёт")).requestFocus()
        compose.mainClock.advanceTimeByFrame()
        results = PagedState(loading = false, error = "нет сети")
        repeat(4) { compose.mainClock.advanceTimeByFrame() }
        assertFocused("Повторить")
        refs = UiState.Error("нет сети")
        compose.mainClock.advanceTimeBy(1_500)
        assertFocused("Повторить")
    }
}
