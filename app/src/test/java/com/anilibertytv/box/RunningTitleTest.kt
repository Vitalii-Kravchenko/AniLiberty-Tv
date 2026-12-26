package com.anilibertytv.box

import androidx.activity.ComponentActivity
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.anilibertytv.box.core.designsystem.AniLibertyTheme
import com.anilibertytv.box.core.designsystem.RUNNING_TITLE_TAG
import com.anilibertytv.box.core.util.PagedState
import com.anilibertytv.box.core.util.UiState
import com.anilibertytv.box.feature.genres.GenreContent
import com.anilibertytv.box.feature.home.HeroSlide
import com.anilibertytv.box.feature.home.HomeContent
import com.anilibertytv.box.feature.home.HomeData
import com.anilibertytv.box.feature.release.ReleaseContent
import com.anilibertytv.box.navigation.AppScaffold
import com.anilibertytv.box.navigation.RailItem
import com.anilibertytv.shared.model.NameDto
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Длинное название под постером в фокусе бежит строкой; короткое и карточки без фокуса стоят. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "ru-w960dp-h540dp-land-television-xhdpi")
class RunningTitleTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    /** Самое длинное название каталога — 168 знаков. */
    private val long = "Забота об одарённой девушке: В престижной школе, полной высококлассных учеников, я буду тайно заботиться о самой красивой девушке (не имеющей никаких жизненных навыков)"
    private val items = listOf(long, "Псайрен", "Операция: Семейка Ёдзакура 2. Часть 2").mapIndexed { i, n -> Samples.others[i].copy(id = 700 + i, alias = "t$i", name = NameDto(n)) } +
        List(12) { Samples.others[0].copy(id = 800 + it, alias = "o$it", name = NameDto("Аниме №$it")) }

    private fun press(key: Key) {
        compose.onAllNodes(isRoot()).onLast().performKeyInput { pressKey(key) }
        compose.mainClock.advanceTimeBy(100)
    }

    private fun running(): String? =
        compose.onAllNodes(hasTestTag(RUNNING_TITLE_TAG), useUnmergedTree = true).fetchSemanticsNodes().singleOrNull()?.config?.get(SemanticsProperties.StateDescription)

    /** Картинка бегущей строки. */
    private fun line(): Int {
        val px = compose.onNode(hasTestTag(RUNNING_TITLE_TAG), useUnmergedTree = true).captureToImage().toPixelMap()
        return (0 until px.width step 2).flatMap { x -> (0 until px.height step 2).map { px[x, it].toArgb() } }.hashCode()
    }

    private fun top(name: String) = compose.onAllNodes(hasContentDescription(name, substring = true) and hasClickAction()).onFirst().fetchSemanticsNode().positionInRoot.y

    @Test fun underPoster() {
        compose.setContent { AniLibertyTheme { AppScaffold(RailItem.Genres, {}) { GenreContent("Драма", PagedState(items, total = 15, loading = false), {}, {}, {}) } } }
        compose.waitForIdle()
        compose.mainClock.autoAdvance = false
        compose.onAllNodes(hasContentDescription(long, substring = true) and hasClickAction()).onFirst().requestFocus()
        compose.mainClock.advanceTimeBy(500)
        assertNull("побежало сразу — при листании мелькало бы", running())
        val below = top("Аниме №8")
        compose.mainClock.advanceTimeBy(3_000)
        assertEquals(long, running())
        assertEquals("ряд ниже сдвинулся", below, top("Аниме №8"), 0f)
        captureScreen("build/outputs/roborazzi/running-title.png")
        val one = line()
        compose.mainClock.advanceTimeBy(1_000)
        assertNotEquals("строка стоит на месте", one, line())
        captureScreen("build/outputs/roborazzi/running-title-later.png")
        // три прохода по 168 знакам — больше минуты; потом снова две строки
        compose.mainClock.advanceTimeBy(150_000)
        assertNull("строка так и осталась", running())
        press(Key.DirectionRight)
        compose.mainClock.advanceTimeBy(3_000)
        assertNull("короткое название бежит", running())
        press(Key.DirectionRight)
        assertNull(running())
        compose.mainClock.advanceTimeBy(3_000)
        assertEquals(items[2].name.main, running())
    }

    /** Слайд главной сменяется через 8 с, но не раньше, чем длинное название пробежит до конца. */
    @Test fun slideWaits() {
        val slides = items.take(2).map { HeroSlide(it, R.string.home_over_new_episode, null) }
        compose.mainClock.autoAdvance = false
        compose.setContent { AniLibertyTheme { AppScaffold(RailItem.Home, {}) { HomeContent(UiState.Content(HomeData(slides, latest = items, today = emptyList(), recommended = items)), emptyList(), loginHint = false, onRetry = {}) } } }
        fun shown(name: String) = compose.onAllNodes(hasText(name), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
        compose.mainClock.advanceTimeBy(10_000)
        assertEquals(long, running())
        assertEquals("слайд сменился посреди названия", true, shown(long))
        var s = 10
        while (!shown("Псайрен") && s < 90) { compose.mainClock.advanceTimeBy(1_000); s++ }
        assertEquals("слайд так и не сменился ($s с)", true, shown("Псайрен"))
        assertNull(running())
    }

    /** «Похожие»: под постерами названий нет — название в фокусе стоит у заголовка ряда. */
    @Test fun similarRow() {
        compose.setContent { AniLibertyTheme { AppScaffold(RailItem.Catalog, {}) { ReleaseContent(UiState.Content(Samples.releaseData.copy(similar = items)), emptyMap(), {}) } } }
        compose.waitForIdle()
        fun shown(name: String) = compose.onAllNodes(hasText(name), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
        repeat(12) { if (!shown(long)) { press(Key.DirectionDown); compose.waitForIdle() } }
        assertEquals(true, shown(long))
        compose.mainClock.autoAdvance = false
        compose.mainClock.advanceTimeBy(3_000)
        assertEquals(long, running())
        press(Key.DirectionRight)
        compose.mainClock.advanceTimeBy(3_000)
        assertEquals(true, shown("Псайрен"))
        assertNull(running())
        captureScreen("build/outputs/roborazzi/running-title-similar.png")
        press(Key.DirectionUp)
        compose.mainClock.advanceTimeBy(500)
        assertEquals("название осталось, хотя фокус ушёл из ряда", false, shown("Псайрен"))
    }
}
