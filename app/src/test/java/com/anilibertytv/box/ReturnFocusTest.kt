package com.anilibertytv.box

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.anilibertytv.box.core.designsystem.AniLibertyTheme
import com.anilibertytv.box.core.util.PagedState
import com.anilibertytv.box.core.util.UiState
import com.anilibertytv.box.feature.episodes.EpisodesContent
import com.anilibertytv.box.feature.genres.GenreContent
import com.anilibertytv.box.feature.home.HomeContent
import com.anilibertytv.box.feature.release.ReleaseContent
import com.anilibertytv.box.navigation.AppScaffold
import com.anilibertytv.box.navigation.RailItem
import com.anilibertytv.shared.model.GenreDto
import com.anilibertytv.shared.model.NameDto
import com.anilibertytv.shared.model.ReleaseDto
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * Пока смотрели аниме, система закрыла приложение: по «Назад» экран собирается заново и ещё грузится.
 * Фокус должен вернуться на ту же карточку (§6.5), а если её больше нет — остаться рядом.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "ru-w960dp-h540dp-land-television-xhdpi")
class ReturnFocusTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private var shown by mutableStateOf(true)
    private var loading by mutableStateOf(false)

    private fun show(content: @Composable () -> Unit) {
        compose.setContent {
            val holder = rememberSaveableStateHolder()
            AniLibertyTheme { AppScaffold(RailItem.Home, {}, navKey = shown) { if (shown) holder.SaveableStateProvider("s") { content() } } }
        }
        settle(1_000)
    }

    private fun settle(ms: Long = 500) { compose.waitForIdle(); compose.mainClock.advanceTimeBy(ms); compose.waitForIdle() }

    private fun press(key: Key) { compose.onRoot().performKeyInput { pressKey(key) }; settle() }

    private fun focused(): String {
        val nodes = compose.onAllNodes(isFocused()).fetchSemanticsNodes()
        assertEquals("фокус — один", 1, nodes.size)
        val n = nodes.single()
        assertTrue("карточка видна целиком", n.boundsInRoot.height > n.size.height - 4)
        return (n.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty() + n.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text }).joinToString(" ")
    }

    /** Ушли на аниме, приложение закрылось, вернулись; список грузится [ms]. */
    private fun closedBySystem(ms: Long, meanwhile: () -> Unit = {}) {
        shown = false; settle()
        loading = true; meanwhile()
        shown = true; settle(ms)
        loading = false; settle(1_500)
    }

    private val many: List<ReleaseDto> = (1..90).map { Samples.release.copy(id = it, alias = "a$it", name = NameDto("Аниме $it")) }

    @Test fun gridWaitsForList() {
        var list by mutableStateOf(many)
        show { GenreContent("Драма", if (loading) PagedState() else PagedState(list, total = 150, loading = false), {}, {}, {}) }
        repeat(6) { press(Key.DirectionDown) }
        press(Key.DirectionRight)
        val was = focused()
        assertTrue(was, "Аниме 44" in was)
        for (ms in listOf(20L, 300L, 3_000L)) {
            closedBySystem(ms)
            assertEquals("$ms мс", was, focused())
        }
        // новое аниме в начале списка: карточка та же, хотя место у неё другое
        closedBySystem(300) { list = many.takeLast(20).map { it.copy(id = it.id + 500, name = NameDto("Новое ${it.id}")) } + many }
        assertEquals(was, focused())
        // карточки больше нет — фокус рядом, а не нигде
        closedBySystem(300) { list = many.filter { it.id !in 30..45 } }
        assertTrue(focused(), "Аниме" in focused())
    }

    @Test fun episodesReturnToSameOne() {
        val r = Samples.release.copy(episodes = (1..48).map { Samples.episodes[0].copy(id = "e$it", name = "Имя $it", ordinal = it.toDouble(), sortOrder = it) }, episodesTotal = 48)
        show { EpisodesContent(if (loading) UiState.Loading else UiState.Content(r), emptyMap(), {}, {}, {}, {}) }
        repeat(8) { press(Key.DirectionDown) }
        val was = focused()
        assertTrue(was, "Эпизод 33" in was)
        closedBySystem(1_200)
        assertEquals(was, focused())
    }

    /** Жанры на главной сайт каждый раз выбирает заново: фокус остаётся в их ряду. */
    @Test fun homeStaysInRow() {
        fun genres(from: Int) = (from until from + 12).map { GenreDto(it, "Жанр $it", totalReleases = it) }
        var data by mutableStateOf(Samples.homeAll.copy(genres = genres(1)))
        show { HomeContent(if (loading) UiState.Loading else UiState.Content(data), Samples.continueItems, false, {}) }
        repeat(14) { if ("Жанр" !in focused()) press(Key.DirectionDown) }
        press(Key.DirectionRight)
        assertTrue(focused(), "Жанр 2" in focused())
        closedBySystem(400)
        assertTrue(focused(), "Жанр 2" in focused())
        closedBySystem(400) { data = data.copy(genres = genres(100)) }
        assertTrue(focused(), "Жанр 10" in focused())
    }

    /**
     * Первое открытие, а приставка медленная: система отдала фокус первой попавшейся карточке, ещё до того как
     * экран попросил свою. Она не место, с которого ушли: фокус — на «Смотреть».
     */
    private fun stolenAtStart(down: Int, content: @Composable () -> Unit) {
        var stolen = false
        compose.setContent {
            val focus = LocalFocusManager.current
            AniLibertyTheme {
                AppScaffold(RailItem.Home, {}) {
                    Box(Modifier.onGloballyPositioned { if (!stolen) stolen = focus.moveFocus(FocusDirection.Next) && (1..down).all { focus.moveFocus(FocusDirection.Down) } }) { content() }
                }
            }
        }
        settle(1_500)
        assertTrue("фокус не отдавали", stolen)
        assertTrue("фокус: ${focused()}", "Смотреть" in focused())
    }

    @Test fun releaseStartsOnWatch() = stolenAtStart(down = 3) { ReleaseContent(UiState.Content(Samples.releaseData), emptyMap(), {}) }
    @Test fun homeStartsOnWatch() = stolenAtStart(down = 1) { HomeContent(UiState.Content(Samples.homeAll), Samples.continueItems, false, {}) }
}
