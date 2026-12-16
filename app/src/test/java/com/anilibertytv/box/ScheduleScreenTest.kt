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
import com.github.takahirom.roborazzi.captureScreenRoboImage
import org.junit.Assert.assertEquals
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

    private fun show(state: UiState<Week> = UiState.Content(week), fontScale: Float = 1f) {
        compose.setContent {
            val d = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(d.density, fontScale)) {
                AniLibertyTheme {
                    AppScaffold(RailItem.Schedule, {}) { ScheduleContent(state, today = 2, onOpen = {}, onRetry = {}) }
                }
            }
        }
        compose.waitForIdle()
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
        captureScreenRoboImage("build/outputs/roborazzi/$name.png")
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
}
