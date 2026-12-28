package com.anilibertytv.box

import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.unit.Density
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.anilibertytv.box.core.designsystem.AniLibertyTheme
import com.anilibertytv.box.core.util.UiState
import com.anilibertytv.box.feature.schedule.ScheduleContent
import com.anilibertytv.box.feature.schedule.Week
import com.anilibertytv.box.navigation.AppScaffold
import com.anilibertytv.box.navigation.RailItem
import com.anilibertytv.shared.model.EpisodeDto
import com.anilibertytv.shared.model.PublishDayDto
import com.anilibertytv.shared.model.ScheduleItemDto
import com.anilibertytv.shared.schedule.groupByDay
import org.junit.Assert.assertEquals
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Расписание (§4.9, макет 19): вкладки дней со счётчиками, «сегодня», подписи «Ждём 11-й из 24» и «7 эпизод». */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "ru-w960dp-h540dp-land-television-xhdpi")
class ScheduleScreenTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val week: Week = groupByDay(
        (Samples.others + Samples.others + listOf(Samples.release)).mapIndexed { i, r ->
            val day = if (i < 7) 2 else (i % 7) + 1
            ScheduleItemDto(
                release = r.copy(id = 900 + i, publishDay = PublishDayDto(day, ""), episodesTotal = 24),
                publishedEpisode = if (i == 3) EpisodeDto(id = "e$i", ordinal = 7.0) else null,
                nextEpisodeNumber = 11,
            )
        },
    )

    private fun focused(): String {
        val c = compose.onNode(isFocused()).fetchSemanticsNode().config
        return (c.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text } + c.getOrNull(SemanticsProperties.ContentDescription).orEmpty()).joinToString(" ")
    }

    private fun show(state: UiState<Week> = UiState.Content(week), fontScale: Float = 1f, mine: Set<Int>? = null, mineOnly: Boolean = false, offline: Boolean = false) {
        compose.setContent {
            val d = LocalDensity.current
            var only by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(mineOnly) }
            CompositionLocalProvider(LocalDensity provides Density(d.density, fontScale)) {
                AniLibertyTheme {
                    AppScaffold(RailItem.Schedule, {}) { ScheduleContent(state, today = 2, onOpen = {}, onRetry = {}, mine = mine, mineOnly = only, onToggleMine = { only = !only }, offline = offline) }
                }
            }
        }
        compose.waitForIdle()
    }

    /** Приложение не закрывали до завтра: открыта новая вкладка «сегодня», и фокус на ней, а не на вчерашней. */
    @Test fun nextDayOpensItsTab() {
        var today by androidx.compose.runtime.mutableIntStateOf(2)
        compose.setContent {
            AniLibertyTheme { AppScaffold(RailItem.Schedule, {}) { ScheduleContent(UiState.Content(week), today = today, onOpen = {}, onRetry = {}) } }
        }
        compose.waitForIdle()
        compose.onNode(hasText("Вторник · сегодня")).requestFocus()
        compose.waitForIdle()
        today = 3
        compose.waitForIdle()
        assertTrue("фокус: ${focused()}", "Среда · сегодня" in focused())
    }

    /** Ряд вкладок запоминает фокус (focusRestorer): входим через «сегодня», как с пульта, и уже внутри идём на нужный день. */
    private fun focusTab(text: String) {
        compose.onNode(hasText("Вторник · сегодня")).requestFocus()
        compose.waitForIdle()
        compose.onNode(hasText(text)).requestFocus()
        compose.waitForIdle()
    }

    private fun shots(name: String, fontScale: Float = 1f) {
        show(fontScale = fontScale)
        compose.onNode(hasText("Вторник · сегодня")).requestFocus()
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(400)
        captureScreen("build/outputs/roborazzi/$name.png")
    }

    @Test fun schedule() {
        shots("schedule")
        compose.onNode(hasText("7 эпизод")).assertExists()
        compose.onAllNodes(hasText("Ждём 11-й", substring = true)).onFirst().assertExists()
    }

    @Test fun scheduleFont130() = shots("schedule-font130", 1.3f)

    @Config(qualifiers = "ru-w960dp-h540dp-land-television-tvdpi")
    @Test fun schedule720p() = shots("schedule-720p")

    @Config(qualifiers = "ru-w1260dp-h540dp-land-television-xhdpi")
    @Test fun scheduleWide() = shots("schedule-21x9")

    /** Без сети — сохранённое расписание, плашка на месте подсказки под заголовком (§6.4). */
    private fun offlineShot(name: String, fontScale: Float = 1f) {
        show(fontScale = fontScale, mine = mine, offline = true)
        compose.onNode(hasText("Вторник · сегодня")).requestFocus()
        compose.waitForIdle()
        compose.onNode(hasText("Нет соединения · сохранённая версия")).assertExists()
        captureScreen("build/outputs/roborazzi/$name.png")
    }

    @Test fun offline() = offlineShot("schedule-offline")

    @Test fun offlineFont130() = offlineShot("schedule-offline-font130", 1.3f)

    @Config(qualifiers = "ru-w960dp-h540dp-land-television-tvdpi")
    @Test fun offline720pFont130() = offlineShot("schedule-offline-720p-font130", 1.3f)

    /** Сезон вышел: подпись помещается целиком, а не «Сезон выше…». */
    private fun complete(name: String, fontScale: Float) {
        val done = week.mapValues { (_, list) -> list.map { it.copy(nextEpisodeNumber = null, publishedEpisode = null, fullSeasonReleased = true) } }
        show(UiState.Content(done), fontScale)
        captureScreen("build/outputs/roborazzi/$name.png")
        val all = compose.onAllNodes(hasText("Сезон вышел", substring = true) or hasText("Весь сезон")).fetchSemanticsNodes()
        assertTrue("подписей нет", all.isNotEmpty())
        all.forEach { n ->
            val out = mutableListOf<androidx.compose.ui.text.TextLayoutResult>()
            n.config[androidx.compose.ui.semantics.SemanticsActions.GetTextLayoutResult].action!!(out)
            assertTrue("обрезана: ${out[0].layoutInput.text} при ${n.size}", !out[0].isLineEllipsized(0) && !out[0].hasVisualOverflow)
        }
    }

    @Test fun completeSeason() = complete("schedule-complete", 1f)
    @Test fun completeSeasonFont115() = complete("schedule-complete-font115", 1.15f)
    @Test fun completeSeasonFont130() = complete("schedule-complete-font130", 1.3f)

    @Config(qualifiers = "ru-w960dp-h540dp-land-television-tvdpi")
    @Test fun completeSeason720pFont130() = complete("schedule-complete-720p-font130", 1.3f)

    @Test fun focusOnTabSwitchesDay() {
        show()
        focusTab("Среда")
        assertEquals(true, focused().startsWith("Среда"))
        val wednesday = week.getValue(3).first().release.name.main
        compose.onAllNodes(hasContentDescription(wednesday, substring = true)).onFirst().assertExists()
    }

    @Test fun emptyDay() {
        show(UiState.Content(week + (4 to emptyList())))
        focusTab("Четверг")
        compose.onNode(hasText("В этот день новых серий нет")).assertExists()
    }

    /** «Только мои» (§4.9): избранное и «Смотрю» / «Запланировано» — 900, 901 во вторник и 909 в среду. */
    private val mine = setOf(900, 901, 909)

    private fun mineShots(name: String, fontScale: Float = 1f) {
        show(fontScale = fontScale, mine = mine, mineOnly = true)
        compose.onNode(hasText("Вторник · сегодня")).requestFocus()
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(400)
        captureScreen("build/outputs/roborazzi/$name.png")
    }

    @Test fun mineOnly() {
        mineShots("schedule-mine")
        compose.onNode(hasText("Только мои")).assertExists()
        compose.onAllNodes(hasText("3")).onFirst().assertExists()
        val tuesday = week.getValue(2)
        compose.onAllNodes(hasContentDescription(tuesday[0].release.name.main, substring = true)).onFirst().assertExists()
        compose.onAllNodes(hasContentDescription(tuesday[3].release.name.main, substring = true)).assertCountEquals(0)
        // выключили чип — снова все релизы дня
        compose.onNode(hasText("Только мои")).requestFocus()
        compose.waitForIdle()
        compose.onAllNodes(androidx.compose.ui.test.isRoot()).onLast().performKeyInput { pressKey(androidx.compose.ui.input.key.Key.DirectionCenter) }
        compose.waitForIdle()
        compose.onAllNodes(hasContentDescription(tuesday[3].release.name.main, substring = true)).onFirst().assertExists()
    }

    @Test fun mineOnlyEmptyDay() {
        show(mine = mine, mineOnly = true)
        focusTab("Пятница")
        compose.onNode(hasText("ничего из избранного", substring = true)).assertExists()
    }

    @Test fun mineGuestHasNoChip() {
        show()
        compose.onNode(hasText("Только мои")).assertDoesNotExist()
    }

    @Test fun mineFont130() = mineShots("schedule-mine-font130", 1.3f)

    @Config(qualifiers = "ru-w960dp-h540dp-land-television-tvdpi")
    @Test fun mine720p() = mineShots("schedule-mine-720p")

    /** Жалоба с приставки: из вкладки «сегодня» вниз фокус попадал на третий постер, а не на первый. */
    @Test fun downFromTabGoesToFirstPoster() {
        show()
        focusTab("Вторник · сегодня")
        compose.onAllNodes(androidx.compose.ui.test.isRoot()).onLast().performKeyInput { pressKey(androidx.compose.ui.input.key.Key.DirectionDown) }
        compose.waitForIdle()
        val first = week.getValue(2).first().release.name.main
        // без правила входа фокус вставал на третий («Провожающая…»), ближайший под вкладкой
        assertEquals(true, focused().contains(first))
        assertEquals(false, focused().contains(week.getValue(2)[2].release.name.main))
    }
}
