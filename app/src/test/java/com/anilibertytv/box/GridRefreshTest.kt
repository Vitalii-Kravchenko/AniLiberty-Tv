package com.anilibertytv.box

import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.requestFocus
import com.anilibertytv.box.feature.schedule.ScheduleContent
import com.anilibertytv.shared.model.ScheduleItemDto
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
import com.anilibertytv.box.core.util.PagedState
import com.anilibertytv.box.feature.my.MyActions
import com.anilibertytv.box.feature.my.MyContent
import com.anilibertytv.box.feature.my.MyPage
import com.anilibertytv.box.feature.my.MyRelease
import com.anilibertytv.box.feature.my.MyTab
import com.anilibertytv.shared.account.FavoriteSort
import androidx.compose.runtime.remember

/**
 * Из сетки ушла карточка под фокусом (♥ сняли с телефона, расписание поменялось): фокус встаёт на то же
 * место сетки, а не пропадает и не прыгает к началу.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "ru-w960dp-h540dp-land-television-xhdpi")
class GridRefreshTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private companion object { const val COLS = 7 }

    private var ids by mutableStateOf((1..30).toList())
    private var tab by mutableStateOf(MyTab.Favorites)

    private fun press(key: Key, times: Int = 1) = repeat(times) { compose.onRoot().performKeyInput { pressKey(key) }; compose.waitForIdle() }

    private fun focus(): String {
        compose.mainClock.advanceTimeBy(1_000)
        compose.waitForIdle()
        val node = compose.onAllNodes(isFocused()).fetchSemanticsNodes().firstOrNull() ?: return "фокуса нет"
        val c = node.config
        return (c.getOrNull(SemanticsProperties.ContentDescription).orEmpty() + c.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text }).joinToString(" ")
    }

    private fun check(name: String) = focus().let { assertTrue("фокус не на «$name»: $it", name in it) }

    /** «Моё» → «Избранное», фокус — на карточке ряда [row] (с нуля), колонка [col]. */
    private fun open(row: Int, col: Int) {
        compose.setContent {
            val list = remember(ids) { ids.map { MyRelease(ReleaseDto(id = it, alias = "a$it", name = NameDto(main = "Аниме №$it.")), null, null, false) } }
            val page = MyPage(tab, releases = PagedState(list, total = list.size, loading = false, end = true))
            AniLibertyTheme { AppScaffold(RailItem.My, {}) { MyContent(true, page, emptyMap(), FavoriteSort.FreshDesc, null, MyActions(select = { tab = it })) } }
        }
        compose.waitForIdle()
        press(Key.DirectionDown, row + 1)
        press(Key.DirectionRight, col)
        check("№${row * COLS + col + 1}.")
    }

    @Test fun oneIsGone() {
        open(0, 2)
        ids = ids - 3
        check("№4.")
    }

    @Test fun goneInLowerRow() {
        open(2, 1)
        ids = ids - 16
        check("№17.")
        press(Key.DirectionUp)
        check("№9.")
    }

    @Test fun lastIsGone() {
        ids = listOf(1, 2, 3)
        open(0, 2)
        ids = listOf(1, 2)
        check("№2.")
    }

    @Test fun allAreGone() {
        ids = listOf(1)
        open(0, 0)
        ids = emptyList()
        check("Избранное")
    }

    /** Открыто «Смотрю»: пока фокус искал место, вкладка не переключилась. */
    @Test fun tabStays() {
        tab = MyTab.Watching
        open(1, 5)
        ids = ids - 13
        check("№14.")
        assertTrue("открыта $tab", tab == MyTab.Watching)
    }

    /** В расписании вкладка дня открывается, как только на неё встал фокус. */
    @Test fun scheduleDayStays() {
        fun day(d: Int, ids: IntRange) = ids.map { ScheduleItemDto(ReleaseDto(id = d * 100 + it, alias = "a$d$it", name = NameDto(main = "День $d №$it."))) }
        var week by mutableStateOf((1..7).associateWith { day(it, 1..10) })
        compose.setContent { AniLibertyTheme { AppScaffold(RailItem.Schedule, {}) { ScheduleContent(UiState.Content(week), today = 2, onOpen = {}, onRetry = {}) } } }
        compose.waitForIdle()
        compose.onNode(hasText("Вторник · сегодня")).requestFocus()
        compose.waitForIdle()
        press(Key.DirectionRight, 3)
        press(Key.DirectionDown); press(Key.DirectionRight, 3)
        check("День 5 №4.")
        week = week + (5 to (day(5, 1..3) + day(5, 5..10)))
        check("День 5 №5.")
    }

    /** Список сменился целиком (сохранённый без сети → свежий). */
    @Test fun otherList() {
        open(1, 3)
        ids = (101..130).toList()
        check("№111.")
    }
}
