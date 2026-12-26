package com.anilibertytv.box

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
