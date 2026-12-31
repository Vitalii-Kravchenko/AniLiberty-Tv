package com.anilibertytv.box

import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasClickAction
import com.anilibertytv.shared.model.TeamUserDto
import com.anilibertytv.shared.model.TeamRoleDto
import com.anilibertytv.shared.model.TeamDto
import com.anilibertytv.shared.model.SortingDto
import com.anilibertytv.box.navigation.RailItem
import com.anilibertytv.box.navigation.AppScaffold
import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.unit.Density
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.anilibertytv.box.core.data.CatalogRefs
import com.anilibertytv.box.core.designsystem.AniLibertyTheme
import com.anilibertytv.box.core.designsystem.AnimationMode
import com.anilibertytv.box.core.designsystem.CardDecor
import com.anilibertytv.box.core.designsystem.CardDecorHost
import com.anilibertytv.box.core.designsystem.KeyboardEvent
import com.anilibertytv.box.core.designsystem.LocalAnimationMode
import com.anilibertytv.box.core.designsystem.LocalCardDecor
import com.anilibertytv.box.core.util.PagedState
import com.anilibertytv.box.core.util.UiState
import com.anilibertytv.box.feature.catalog.CatalogActions
import com.anilibertytv.box.feature.catalog.CatalogContent
import com.anilibertytv.box.feature.episodes.EpisodesContent
import com.anilibertytv.box.feature.genres.FranchiseContent
import com.anilibertytv.box.feature.genres.GenreContent
import com.anilibertytv.box.feature.genres.GenresContent
import com.anilibertytv.box.feature.my.MyActions
import com.anilibertytv.box.feature.my.MyContent
import com.anilibertytv.box.feature.my.MyPage
import com.anilibertytv.box.feature.my.MyTab
import com.anilibertytv.box.feature.my.MyViewModel.Companion.toMy
import com.anilibertytv.box.feature.schedule.ScheduleContent
import com.anilibertytv.box.feature.search.KeyboardState
import com.anilibertytv.box.feature.search.SearchActions
import com.anilibertytv.box.feature.search.SearchContent
import com.anilibertytv.box.feature.search.SearchResults
import com.anilibertytv.box.feature.search.VoiceActions
import com.anilibertytv.box.feature.search.VoiceUi
import com.anilibertytv.box.feature.seasonal.EDGE_TALL
import com.anilibertytv.box.feature.seasonal.LocalSeason
import com.anilibertytv.box.feature.seasonal.Season
import com.anilibertytv.box.feature.seasonal.SeasonHost
import com.anilibertytv.box.feature.seasonal.SeasonLook
import com.anilibertytv.box.feature.team.TeamContent
import com.anilibertytv.shared.account.FavoriteSort
import com.anilibertytv.shared.catalog.CatalogFilter
import com.anilibertytv.shared.input.TextInput
import com.anilibertytv.shared.model.FranchiseDto
import com.anilibertytv.shared.model.FranchiseReleaseDto
import com.anilibertytv.shared.model.GenreDto
import com.anilibertytv.shared.model.NameDto
import com.anilibertytv.shared.model.ScheduleItemDto
import com.anilibertytv.shared.team.TeamDirectory
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Фигурки на карточках в сетках (жалоба с приставки, 1.0.1-beta: у карточки первого ряда в фокусе их срезало сверху).
 * Вместо рисунка — полоска высотой с самое высокое украшение: видна целиком, где бы ни стоял фокус.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "ru-w960dp-h540dp-land-television-xhdpi")
class SeasonGridTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val releases = (1..40).map { Samples.others[0].copy(id = 500 + it, alias = "z$it", name = NameDto("Аниме №$it.")) }

    private val catalogActions = object : CatalogActions {
        override fun update(change: (CatalogFilter) -> CatalogFilter) = Unit
        override fun reset() = Unit
        override fun loadMore() = Unit
        override fun retry() = Unit
        override fun lucky() = Unit
        override fun open(key: String) = Unit
    }

    private val decor = CardDecorHost().apply {
        decor = object : CardDecor {
            override fun DrawScope.draw(seed: Int) {
                val u = density / 2
                drawRect(Color.Magenta, Offset(0f, -EDGE_TALL * u), Size(size.width, 10 * u))
            }
        }
    }
    private val host = SeasonHost(frozenAt = 7.3)

    /** [enter] — как попасть в сетку (null — сразу на первую карточку), [down] — на сколько рядов уйти. */
    private fun check(name: String, down: Int, fontScale: Float = 1f, enter: List<Key>? = listOf(Key.DirectionDown), content: @Composable () -> Unit) {
        compose.setContent {
            val d = LocalDensity.current
            CompositionLocalProvider(
                LocalSeason provides host, LocalCardDecor provides decor, LocalAnimationMode provides AnimationMode.Off,
                LocalDensity provides Density(d.density, fontScale),
            ) { AniLibertyTheme { AppScaffold(RailItem.Home, {}) { content() } } }
        }
        settle()
        // без оформления карточки стоят там же
        val rest = top()
        host.season = Season.Winter
        settle()
        assertEquals("$name: страница сдвинулась", rest, top())
        if (enter == null) { compose.onNode(hasClickAction() and hasContentDescription("Аниме №1.", substring = true)).requestFocus(); settle() }
        enter?.forEach { press(it) }
        whole("$name, вход")
        captureScreen("build/outputs/roborazzi/season/grid-$name.png")
        press(Key.DirectionRight); whole("$name, →")
        repeat(down) { press(Key.DirectionDown); whole("$name, ↓ ${it + 1}") }
        captureScreen("build/outputs/roborazzi/season/grid-$name-down.png")
        repeat(down) { press(Key.DirectionUp); whole("$name, ↑ ${it + 1}") }
    }

    /** Где стоят кнопки и карточки верхней части экрана. */
    private fun top() = compose.onAllNodes(hasClickAction()).fetchSemanticsNodes().map { it.positionInRoot }.filter { it.y < 340 }.toSet()

    /** Полоска над карточкой в фокусе видна вся: и верхний её край, и нижний. */
    private fun whole(step: String) {
        val b = compose.onAllNodes(isFocused()).fetchSemanticsNodes().maxBy { it.boundsInRoot.top }.boundsInRoot
        val png = compose.onAllNodes(isRoot()).onLast().captureToImage().asAndroidBitmap()
        for (up in listOf(EDGE_TALL - 1, 22f)) {
            val y = (b.top - up * 1.04f).toInt()
            assertEquals("$step: карточка на ${b.top}, украшение на $y", android.graphics.Color.MAGENTA, png.getPixel(b.center.x.toInt(), y))
        }
    }

    private fun settle() { compose.waitForIdle(); compose.mainClock.advanceTimeBy(1_500); compose.waitForIdle() }
    private fun press(k: Key) { compose.onAllNodes(isRoot()).onLast().performKeyInput { pressKey(k) }; settle() }

    private val sortings = CatalogRefs(
        sorting = listOf("A" to "Обновлены недавно", "B" to "Обновлены давно", "C" to "Самый высокий рейтинг", "D" to "Самые новые").map { (v, l) -> SortingDto(v, l) },
        genres = emptyList(), types = emptyList(), seasons = emptyList(), ageRatings = emptyList(),
        publishStatuses = emptyList(), productionStatuses = emptyList(), years = (1995..2027).toList(),
    )
    @Test fun catalog() = check("catalog", 3, enter = null) { CatalogContent(UiState.Content(sortings), CatalogFilter(sorting = "A"), PagedState(releases, total = 1949, loading = false), false, catalogActions) }

    /** Каталог с настоящими рисунками: первый ряд, фокус по очереди на трёх карточках. */
    @Test fun real() {
        val real = SeasonHost(frozenAt = 7.3)
        real.season = Season.Winter
        compose.setContent {
            CompositionLocalProvider(LocalSeason provides real, LocalCardDecor provides real.cards, LocalAnimationMode provides AnimationMode.Off) {
                AniLibertyTheme {
                    AppScaffold(RailItem.Catalog, {}, season = SeasonLook()) { CatalogContent(UiState.Content(sortings), CatalogFilter(sorting = "A"), PagedState(releases, total = 1949, loading = false), false, catalogActions) }
                }
            }
        }
        settle()
        compose.onNode(hasClickAction() and hasContentDescription("Аниме №1.", substring = true)).requestFocus()
        for (s in Season.entries) {
            real.season = s; settle()
            captureScreen("build/outputs/roborazzi/season/catalog-$s.png")
            press(Key.DirectionRight)
        }
    }

    @Test fun genre() = check("genre", 3, enter = emptyList()) { GenreContent("Драма", PagedState(releases, total = 377, loading = false), {}, {}, {}) }
    @Test fun genreBig() = check("genre-130", 3, 1.3f, enter = emptyList()) { GenreContent("Драма", PagedState(releases, total = 377, loading = false), {}, {}, {}) }
    @Test fun genres() = check("genres", 3) { GenresContent(UiState.Content((1..40).map { GenreDto(id = it, name = "Жанр $it", totalReleases = 5) }), UiState.Empty, {}, {}, {}) }
    @Test fun franchises() = check("franchises", 3, enter = listOf(Key.DirectionRight, Key.DirectionDown)) { GenresContent(UiState.Empty, UiState.Content((1..40).map { FranchiseDto(id = "f$it", name = "Серия $it") }), {}, {}, {}) }
    @Test fun schedule() = check("schedule", 3, enter = null) { ScheduleContent(UiState.Content(mapOf(2 to releases.map { ScheduleItemDto(release = it) })), today = 2, onOpen = {}, onRetry = {}) }
    @Test fun my() = check("my", 3) { MyContent(true, MyPage(MyTab.Watching, releases = PagedState(releases.map { it.toMy(null, flagNew = false) }, total = 40, loading = false, end = true)), emptyMap(), FavoriteSort.FreshDesc, null, MyActions()) }
    @Test fun franchise() = check("franchise", 3, enter = emptyList()) { FranchiseContent(UiState.Content(FranchiseDto(id = "f", name = "Серия", releases = (1..30).map { i -> FranchiseReleaseDto(i, i, Samples.release.copy(id = i)) })), {}, {}) }
    @Test fun episodes() {
        val r = Samples.release.copy(episodesTotal = 40, episodes = (1..40).map { Samples.episodes[0].copy(id = "x$it", name = null, ordinal = it.toDouble(), sortOrder = it) })
        check("episodes", 4, enter = emptyList()) { EpisodesContent(UiState.Content(r), emptyMap(), {}, {}, {}, {}) }
    }
    @Test fun team() {
        val teams = listOf(TeamDto("t", "Лига", sortOrder = 0)); val roles = listOf(TeamRoleDto("r", "Роль", sortOrder = 0))
        val users = (0 until 60).map { i -> TeamUserDto("u$i", "ник$i", sortOrder = i, team = teams[0], roles = roles) }
        check("team", 3) { TeamContent(UiState.Content(TeamDirectory(teams, roles, users))) {} }
    }
    @Test fun search() {
        val actions = object : SearchActions {
            override fun onKey(e: KeyboardEvent) = Unit
            override fun setText(text: String) = Unit
            override fun pick(query: String) = Unit
            override fun open(key: String) = Unit
            override fun retry() = Unit
            override fun clearHistory() = Unit
            override fun remember() = Unit
        }
        val voice = object : VoiceActions {
            override val available = false
            override val dimmed = false
            override val systemDialogAvailable = false
            override fun start(force: Boolean) = Unit
            override fun finish() = Unit
            override fun cancel() = Unit
            override fun closePanel() = Unit
            override fun openSystemDialog(withLanguage: Boolean) = Unit
        }
        check("search", 3, enter = null) { SearchContent(TextInput("аниме"), KeyboardState(), emptyList(), SearchResults("аниме", items = releases), UiState.Loading, VoiceUi.Idle, voice, actions) }
    }
}
