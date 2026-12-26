package com.anilibertytv.box

import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.input.key.Key
import org.junit.Assert.assertEquals
import com.anilibertytv.shared.progress.LocalTimecode
import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.requestFocus
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.anilibertytv.box.core.data.ReleaseText
import com.anilibertytv.box.core.designsystem.AniLibertyTheme
import com.anilibertytv.box.core.util.UiState
import com.anilibertytv.box.feature.episodes.EpisodesContent
import com.anilibertytv.box.feature.home.HomeContent
import com.anilibertytv.box.feature.home.HomeData
import com.anilibertytv.box.feature.player.FinishedScreen
import com.anilibertytv.box.feature.player.PlayerActions
import com.anilibertytv.box.feature.player.PlayerFocus
import com.anilibertytv.box.feature.release.ReleaseContent
import com.anilibertytv.box.navigation.AppScaffold
import com.anilibertytv.box.navigation.RailItem
import com.anilibertytv.shared.model.PublishDayDto
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** По каким дням выходят серии — видно не только в «Расписании». */
@OptIn(androidx.compose.ui.test.ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "ru-w960dp-h540dp-land-television-xhdpi")
class AirDayScreensTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private object NoActions : PlayerActions

    private val airing = Samples.release.copy(publishDay = PublishDayDto(3), isOngoing = true, isInProduction = true, episodesTotal = 24)
    private val finished = airing.copy(isOngoing = false, isInProduction = false)

    private fun show(content: @Composable () -> Unit) {
        compose.setContent { AniLibertyTheme { content() } }
        compose.waitForIdle()
    }

    private fun seen(text: String) = compose.onAllNodes(hasText(text, substring = true)).onFirst().assertIsDisplayed()
    private fun absent() = compose.onAllNodes(hasText("серии по средам", substring = true, ignoreCase = true)).fetchSemanticsNodes().let { check(it.isEmpty()) }

    @Test fun release() {
        val r = mutableStateOf(airing)
        show { AppScaffold(RailItem.Catalog, {}) { ReleaseContent(UiState.Content(Samples.releaseData.copy(release = r.value)), emptyMap(), {}) } }
        seen("Онгоинг · серии по средам")
        r.value = airing.copy(isOngoing = false)
        compose.waitForIdle()
        seen("В озвучке · серии по средам")
        r.value = finished
        compose.waitForIdle()
        absent()
    }

    /** Досмотрели последнюю вышедшую: кнопка предлагает её, а не первую. Вышла следующая — её. */
    @Test fun watchedAllThatIsOut() {
        val last = airing.episodes.last()
        val r = mutableStateOf(airing)
        val seen = mapOf(last.id to LocalTimecode(last.id, airing.id, airing.alias, airing.name.main, null, last.number, null, null, 1400, 1420, true, 10))
        val played = mutableListOf<String?>()
        show { AppScaffold(RailItem.Catalog, {}) { ReleaseContent(UiState.Content(Samples.releaseData.copy(release = r.value)), seen, {}, onPlay = { played += it.episodeId }) } }
        compose.onNode(hasText("Пересмотреть Э${last.number}")).let { it.requestFocus(); it.performKeyInput { pressKey(Key.DirectionCenter) } }
        compose.waitForIdle()
        assertEquals(listOf<String?>(last.id), played)
        r.value = airing.copy(episodes = airing.episodes + last.copy(id = "new", ordinal = last.ordinal + 1, sortOrder = last.sortOrder + 1))
        compose.waitForIdle()
        compose.onNode(hasText("Смотреть Э${last.ordinal.toInt() + 1}")).assertIsDisplayed()
    }

    @Test fun episodes() {
        show { AppScaffold(RailItem.Catalog, {}) { EpisodesContent(UiState.Content(airing), emptyMap(), {}, {}, {}, {}) } }
        seen("серии по средам")
    }

    @Test fun afterLastEpisode() {
        show { FinishedScreen(Samples.player.copy(release = airing), PlayerFocus(), NoActions, {}, {}) }
        seen("Новые эпизоды выходят по средам")
    }

    @Test fun home() {
        val c = Samples.continueItems.first()
        val list = listOf(airing.copy(id = 71, alias = "x"), finished.copy(id = 72, alias = "y", name = Samples.others[0].name))
        show {
            AppScaffold(RailItem.Home, {}) {
                HomeContent(
                    UiState.Content(HomeData(emptyList(), latest = list, today = emptyList(), recommended = list)), listOf(c),
                    loginHint = false, onRetry = {}, texts = mapOf(c.releaseId to ReleaseText(day = 3)),
                )
            }
        }
        fun focus(name: String) {
            compose.onAllNodes(hasClickAction() and hasContentDescription(name, substring = true)).onFirst().requestFocus()
            compose.mainClock.advanceTimeBy(1_500)
            compose.waitForIdle()
        }
        focus(c.releaseName)
        seen("ПРОДОЛЖИТЬ ПРОСМОТР · СЕРИИ ПО СРЕДАМ")
        focus(Samples.others[0].name.main)
        absent()
    }
}
