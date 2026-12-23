package com.anilibertytv.box

import androidx.activity.ComponentActivity
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.anilibertytv.box.core.designsystem.AniLibertyTheme
import com.anilibertytv.box.core.util.PagedState
import com.anilibertytv.box.core.util.UiState
import com.anilibertytv.box.feature.episodes.EpisodesContent
import com.anilibertytv.box.feature.my.MyActions
import com.anilibertytv.box.feature.my.MyContent
import com.anilibertytv.box.feature.my.MyPage
import com.anilibertytv.box.feature.my.MyTab
import com.anilibertytv.box.feature.my.MyViewModel.Companion.toMy
import com.anilibertytv.box.feature.schedule.ScheduleContent
import com.anilibertytv.shared.account.FavoriteSort
import com.anilibertytv.shared.model.NameDto
import com.anilibertytv.shared.model.ScheduleItemDto
import org.junit.Assert.assertEquals
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.requestFocus
import com.anilibertytv.box.feature.search.KeyboardState
import com.anilibertytv.box.feature.search.SearchActions
import com.anilibertytv.box.feature.search.SearchContent
import com.anilibertytv.box.feature.search.SearchResults
import com.anilibertytv.box.feature.search.VoiceActions
import com.anilibertytv.box.feature.search.VoiceUi
import com.anilibertytv.shared.account.HistoryEpisodeDto
import com.anilibertytv.shared.account.HistoryItemDto
import com.anilibertytv.box.core.designsystem.KeyboardEvent
import com.anilibertytv.shared.input.TextInput
import com.anilibertytv.shared.model.ReleaseDto
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Открыли аниме или серию не из первых рядов сетки и вернулись: фокус на той же карточке (§6.5), а
 * сетка не уезжает в начало.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "ru-w960dp-h540dp-land-television-xhdpi")
class ReturnToGridTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private var shown by mutableStateOf(true)
    private val releases = (1..40).map { Samples.others[0].copy(id = 500 + it, alias = "z$it", name = NameDto("Аниме №$it.")) }

    private fun press(key: Key, times: Int = 1) = repeat(times) { compose.onRoot().performKeyInput { pressKey(key) }; compose.mainClock.advanceTimeBy(400); compose.waitForIdle() }

    private fun focused(): String {
        compose.mainClock.advanceTimeBy(1_500)
        compose.waitForIdle()
        val c = compose.onNode(isFocused()).assertIsDisplayed().fetchSemanticsNode().config
        return (c.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text } + c.getOrNull(SemanticsProperties.ContentDescription).orEmpty()).joinToString(" ")
    }

    private fun returns(rows: Int, start: () -> Unit = {}, screen: @Composable () -> Unit) {
        compose.setContent {
            val holder = rememberSaveableStateHolder()
            AniLibertyTheme {
                if (shown) holder.SaveableStateProvider("screen") { screen() } else Box(Modifier.fillMaxSize().focusable())
            }
        }
        compose.waitForIdle()
        start()
        press(Key.DirectionDown, rows)
        press(Key.DirectionRight)
        val before = focused()
        shown = false
        compose.waitForIdle()
        shown = true
        compose.waitForIdle()
        assertEquals(before, focused())
    }

    @Test fun schedule() {
        val week = mapOf(2 to releases.map { ScheduleItemDto(release = it) })
        returns(5) { ScheduleContent(UiState.Content(week), today = 2, onOpen = {}, onRetry = {}) }
    }

    @Test fun my() {
        val page = MyPage(MyTab.Watching, releases = PagedState(releases.map { it.toMy(null, flagNew = false) }, total = 40, loading = false, end = true))
        returns(5) { MyContent(true, page, emptyMap(), FavoriteSort.FreshDesc, null, MyActions()) }
    }

    @Test fun episodes() {
        val r = Samples.release.copy(episodesTotal = 40, episodes = (1..40).map { Samples.episodes[0].copy(id = "x$it", name = null, ordinal = it.toDouble(), sortOrder = it) })
        returns(6) { EpisodesContent(UiState.Content(r), emptyMap(), {}, {}, {}, {}) }
    }

    /** Поиск: слева клавиатура, → с неё — в результаты. */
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
        returns(0, { compose.onNode(hasClickAction() and hasContentDescription("Аниме №1.", substring = true)).requestFocus(); press(Key.DirectionDown, 5) }) {
            SearchContent(TextInput("аниме"), KeyboardState(), emptyList(), SearchResults("аниме", items = releases), UiState.Loading, VoiceUi.Idle, voice, actions)
        }
    }

    /** «История»: аниме из пятого ряда после просмотра встало первым, когда экран уже открыт. */
    @Test fun historyMovesToTheStart() {
        fun page(list: List<ReleaseDto>) = MyPage(
            MyTab.History,
            history = PagedState(
                list.map { HistoryItemDto(id = it.id.toLong(), time = 300.0, isWatched = false, episodeId = "e${it.id}", episode = HistoryEpisodeDto("e${it.id}", ordinal = 1.0, duration = 1420, releaseId = it.id, release = it)) },
                total = 40, loading = false, end = true,
            ),
        )
        var page by mutableStateOf(page(releases))
        returns(5) { MyContent(true, page, emptyMap(), FavoriteSort.FreshDesc, null, MyActions()) }
        val name = Regex("Аниме №\\d+\\.").find(focused())!!.value
        val moved = releases.first { it.name.main == name }
        page = page(listOf(moved) + (releases - moved))
        compose.waitForIdle()
        assertTrue("фокус не на «$name»: ${focused()}", name in focused())
        // и стрелки идут от нового места: сбоку — бывшее первое, под ним — ряд ниже
        press(Key.DirectionRight)
        assertTrue(focused(), "Аниме №1." in focused())
        press(Key.DirectionLeft)
        press(Key.DirectionDown)
        assertTrue(focused(), (4..9).any { "Аниме №$it." in focused() })
    }
}
