package com.anilibertytv.box

import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.printToLog
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.unit.Density
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.anilibertytv.box.core.data.CatalogRefs
import com.anilibertytv.box.core.designsystem.AniLibertyTheme
import com.anilibertytv.box.core.util.PagedState
import com.anilibertytv.box.core.util.UiState
import com.anilibertytv.box.feature.catalog.CatalogActions
import com.anilibertytv.box.feature.catalog.CatalogContent
import com.anilibertytv.box.navigation.AppScaffold
import com.anilibertytv.box.navigation.RailItem
import com.anilibertytv.shared.catalog.CatalogFilter
import com.anilibertytv.shared.model.AgeRatingDto
import com.anilibertytv.shared.model.GenreDto
import com.anilibertytv.shared.model.ReleaseDto
import com.anilibertytv.shared.model.SortingDto
import com.anilibertytv.shared.model.ValueDto
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Каталог (§4.7, макет 15): панель фильтров, активные фильтры, сетка 5 в ряд, панели «Жанры» и «Больше фильтров». */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "ru-w960dp-h540dp-land-television-xhdpi")
class CatalogScreenTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val refs = CatalogRefs(
        sorting = listOf(
            "FRESH_AT_DESC" to "Обновлены недавно", "FRESH_AT_ASC" to "Обновлены давно", "RATING_DESC" to "Самый высокий рейтинг",
            "RATING_ASC" to "Самый низкий рейтинг", "YEAR_DESC" to "Самые новые", "YEAR_ASC" to "Самые старые",
        ).map { (v, l) -> SortingDto(v, l) },
        genres = listOf(
            "Боевые искусства", "Вампиры", "Гарем", "Демоны", "Детектив", "Дзёсей", "Драма", "Игры", "Исекай", "Исторический",
            "Киберпанк", "Комедия", "Магия", "Меха", "Мистика", "Музыка", "Повседневность", "Приключения", "Психологическое",
            "Романтика", "Сверхъестественное", "Сёдзе", "Сёнен", "Сэйнэн", "Спорт", "Супер сила", "Триллер", "Ужасы",
            "Фантастика", "Фэнтези", "Школа", "Экшен", "Этти", "Сёдзе-ай", "Сёнен-ай",
        ).mapIndexed { i, n -> GenreDto(100 + i, n) },
        types = listOf("TV" to "ТВ", "ONA" to "ONA", "WEB" to "WEB", "OVA" to "OVA", "OAD" to "OAD", "MOVIE" to "Фильм", "DORAMA" to "Дорама", "SPECIAL" to "Спешл")
            .map { (v, d) -> ValueDto(v, d) },
        seasons = listOf("winter" to "Зима", "spring" to "Весна", "summer" to "Лето", "autumn" to "Осень").map { (v, d) -> ValueDto(v, d) },
        ageRatings = listOf("R0_PLUS" to "0+", "R6_PLUS" to "6+", "R12_PLUS" to "12+", "R16_PLUS" to "16+", "R18_PLUS" to "18+").map { (v, l) -> AgeRatingDto(v, l) },
        publishStatuses = listOf(ValueDto("IS_ONGOING", "Онгоинг"), ValueDto("IS_NOT_ONGOING", "Неонгоинг")),
        productionStatuses = listOf(ValueDto("IS_IN_PRODUCTION", "Сейчас в озвучке"), ValueDto("IS_NOT_IN_PRODUCTION", "Озвучка завершена")),
        years = (1995..2027).toList(),
    )

    private val items: List<ReleaseDto> = (Samples.others + Samples.others + listOf(Samples.release)).mapIndexed { i, r -> r.copy(id = 500 + i) }

    private val start = CatalogFilter(sorting = "RATING_DESC", types = setOf("TV"), genres = setOf(106))

    private fun focused(dialog: Boolean = false): String {
        val m = if (dialog) isFocused() and hasAnyAncestor(isDialog()) else isFocused()
        val c = compose.onNode(m).fetchSemanticsNode().config
        return (c.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text } + c.getOrNull(SemanticsProperties.ContentDescription).orEmpty()).joinToString(" ")
    }

    private fun show(
        fontScale: Float = 1f,
        results: PagedState<ReleaseDto> = PagedState(items, total = 1948, loading = false),
        afterReset: PagedState<ReleaseDto> = results,
    ): () -> CatalogFilter {
        var current = start
        compose.setContent {
            var filter by remember { mutableStateOf(start) }
            val actions = remember {
                object : CatalogActions {
                    override fun update(change: (CatalogFilter) -> CatalogFilter) { filter = change(filter); current = filter }
                    override fun reset() { filter = CatalogFilter(); current = filter }
                    override fun loadMore() = Unit
                    override fun retry() = Unit
                    override fun lucky() = Unit
                    override fun open(key: String) = Unit
                }
            }
            val d = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(d.density, fontScale)) {
                AniLibertyTheme {
                    AppScaffold(RailItem.Catalog, {}) {
                        CatalogContent(UiState.Content(refs), filter, if (filter.isDefault) afterReset else results, false, actions)
                    }
                }
            }
        }
        compose.waitForIdle()
        return { current }
    }

    private fun key(k: Key) {
        // у открытой панели свой корень (окно диалога) — клавиши идут в верхнее окно
        compose.onAllNodes(isRoot()).onLast().performKeyInput { pressKey(k) }
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(400)
    }

    private fun shots(name: String, fontScale: Float = 1f) {
        show(fontScale)
        compose.onNode(hasText("1\u00A0948 релизов")).assertExists()
        // фокус — на первую карточку, как после перехода стрелкой из фильтров
        compose.onAllNodes(hasContentDescription(items.first().name.main, substring = true)).onFirst().requestFocus()
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(400)
        captureScreen("build/outputs/roborazzi/$name.png")
    }

    /**
     * Панель фильтров запоминает фокус (focusRestorer): входим в неё через текущую сортировку,
     * как с пульта, а уже внутри панели переходим к нужному элементу.
     */
    private fun moveDownTo(text: String) {
        compose.onAllNodes(hasText("Самый высокий рейтинг")).onFirst().requestFocus()
        compose.waitForIdle()
        compose.onNode(hasText(text)).requestFocus()
        compose.waitForIdle()
        assertEquals(text, focused())
    }

    @Test fun catalog() = shots("catalog")
    @Test fun catalogFont130() = shots("catalog-font130", 1.3f)

    @Config(qualifiers = "ru-w960dp-h540dp-land-television-tvdpi")
    @Test fun catalog720p() = shots("catalog-720p")

    @Config(qualifiers = "ru-w960dp-h540dp-land-television-xxxhdpi")
    @Test fun catalog4k() = shots("catalog-4k")

    @Config(qualifiers = "ru-w1260dp-h540dp-land-television-xhdpi")
    @Test fun catalogWide() = shots("catalog-21x9")

    @Test fun removeActiveChipMovesFocusToNext() {
        val filter = show()
        // чипы: «Самый высокий рейтинг ×», «ТВ ×», «Драма ×»
        compose.onAllNodes(hasText("ТВ")).onLast().requestFocus()
        compose.waitForIdle()
        key(Key.DirectionCenter)
        assertEquals(emptySet<String>(), filter().types)
        assertEquals("Драма", focused())
    }

    @Test fun genresSheet() {
        val filter = show()
        moveDownTo("Все жанры · 35")
        key(Key.DirectionCenter)
        assertEquals("Боевые искусства", focused(dialog = true))
        key(Key.DirectionCenter)
        assertEquals(setOf(106, 100), filter().genres)
        captureScreen("build/outputs/roborazzi/catalog-genres.png")
    }

    @Test fun moreFiltersSheet() {
        val filter = show(1.3f)
        moveDownTo("Больше фильтров")
        key(Key.DirectionCenter)
        assertEquals("Зима", focused(dialog = true))
        key(Key.DirectionCenter)
        assertEquals(setOf("winter"), filter().seasons)
        captureScreen("build/outputs/roborazzi/catalog-more-font130.png")
    }

    /**
     * «Сбросить фильтры» исчезает вместе с фильтрами. Фокус пропадал с ней, и раскрывалось боковое
     * меню (проверка на эмуляторе, 43.5) — теперь он на сортировке.
     */
    @Test fun resetFromEmptyResultsKeepsFocus() = reset(last = true)

    @Test fun resetFromPanelKeepsFocus() = reset(last = false)

    private fun reset(last: Boolean) {
        val filter = show(results = PagedState(emptyList(), total = 0, loading = false), afterReset = PagedState(items, total = 1948, loading = false))
        // первая кнопка — внизу панели фильтров, вторая — под «Ничего не нашлось»
        if (last) compose.onAllNodes(hasText("Сбросить фильтры")).onLast().requestFocus() else {
            // в панель — сначала на сортировку: вход снаружи возвращает фокус на неё
            compose.onAllNodes(hasText("Самый высокий рейтинг")).onFirst().requestFocus()
            compose.waitForIdle()
            compose.onAllNodes(hasText("Сбросить фильтры")).onFirst().requestFocus()
        }
        compose.waitForIdle()
        key(Key.DirectionCenter)
        compose.mainClock.advanceTimeBy(1_500)
        assertEquals(CatalogFilter(), filter())
        assertEquals("Обновлены недавно", focused())
        compose.onNode(hasText("Расписание")).assertDoesNotExist()
    }

    /** То же в панелях «Жанры» и «Больше фильтров»: фокус — на «Готово». */
    @Test fun resetInSheetKeepsFocus() {
        val filter = show()
        moveDownTo("Все жанры · 35")
        key(Key.DirectionCenter)
        compose.onNode(hasText("Сбросить фильтры") and hasAnyAncestor(isDialog())).requestFocus()
        compose.waitForIdle()
        key(Key.DirectionCenter)
        assertEquals(emptySet<Int>(), filter().genres)
        assertEquals("Готово", focused(dialog = true))
    }

    @Test fun emptyAndLoading() {
        show(results = PagedState(emptyList(), total = 0, loading = false))
        compose.onNode(hasText("Ничего не нашлось")).assertExists()
        captureScreen("build/outputs/roborazzi/catalog-empty.png")
    }
}
