package com.anilibertytv.box

import androidx.activity.ComponentActivity
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusManager
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.tv.material3.Text
import com.anilibertytv.box.core.designsystem.AniLibertyTheme
import com.anilibertytv.box.core.designsystem.AppButton
import com.anilibertytv.box.core.util.UiState
import com.anilibertytv.box.feature.episodes.EpisodesContent
import com.anilibertytv.box.feature.home.HomeContent
import com.anilibertytv.box.feature.release.ReleaseContent
import com.anilibertytv.box.navigation.AppScaffold
import com.anilibertytv.box.navigation.LeavingScreen
import com.anilibertytv.box.navigation.RailItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** Фокус после очень быстрого «Назад» и после того, как его отобрали у открывшейся страницы (Reports #140). */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "ru-w960dp-h540dp-land-television-xhdpi")
class ScreenReturnTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private lateinit var nav: NavHostController
    private lateinit var focus: FocusManager

    private fun focused(): String {
        val c = compose.onAllNodes(isFocused()).fetchSemanticsNodes().lastOrNull()?.config ?: return "нет"
        return (c.getOrNull(SemanticsProperties.ContentDescription).orEmpty() + c.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text }).joinToString(" ")
    }

    private fun press(key: Key) { compose.onRoot().performKeyInput { pressKey(key) }; compose.waitForIdle() }

    private fun show(second: @Composable () -> Unit = { Taker() }, first: @Composable () -> Unit) {
        compose.setContent {
            nav = rememberNavController()
            focus = LocalFocusManager.current
            val entry by nav.currentBackStackEntryAsState()
            AniLibertyTheme {
                AppScaffold(RailItem.Home, {}, navKey = entry?.id) {
                    NavHost(
                        nav, "first", Modifier.fillMaxSize(),
                        enterTransition = { fadeIn(tween(250, delayMillis = 100)) }, exitTransition = { fadeOut(tween(150)) },
                        popEnterTransition = { fadeIn(tween(250)) }, popExitTransition = { fadeOut(tween(100)) },
                    ) {
                        composable("first") { e -> LeavingScreen(nav, e) { first() } }
                        composable("second") { e -> LeavingScreen(nav, e) { second() } }
                    }
                }
            }
        }
        compose.waitForIdle()
    }

    /** Страница, которая уже в памяти: берёт фокус сразу. */
    @Composable private fun Taker(name: String = "Вторая") {
        val main = remember { FocusRequester() }
        Column { AppButton(name, {}, Modifier.focusRequester(main)) }
        LaunchedEffect(Unit) { main.requestFocus() }
    }

    /** Открыли и закрыли через 0–400 мс: фокус там же, где был. */
    private fun quickBack() {
        val was = focused()
        val bad = mutableListOf<String>()
        for (ms in 0L..400L step 16L) {
            compose.mainClock.autoAdvance = false
            compose.runOnUiThread { nav.navigate("second") }
            if (ms > 0) compose.mainClock.advanceTimeBy(ms)
            compose.runOnUiThread { nav.popBackStack() }
            compose.mainClock.advanceTimeBy(3_500)
            compose.mainClock.autoAdvance = true
            compose.waitForIdle()
            if (focused() != was) bad += "$ms: ${focused()}, был $was"
        }
        assertEquals(emptyList<String>(), bad)
    }

    @Test fun homeCardAfterQuickBack() {
        show { HomeContent(UiState.Content(Samples.homeAll), Samples.continueItems, false, {}) }
        repeat(2) { press(Key.DirectionDown) }
        press(Key.DirectionRight)
        quickBack()
    }

    @Test fun releaseEpisodeAfterQuickBack() {
        show { ReleaseContent(UiState.Content(Samples.releaseData), Samples.timecodes, {}) }
        press(Key.DirectionDown); press(Key.DirectionRight)
        assertTrue(focused(), "Смотреть" !in focused() && "Продолжить" !in focused())
        quickBack()
    }

    @Test fun episodeAfterQuickBack() {
        val r = Samples.release.copy(episodes = (1..48).map { Samples.episodes[0].copy(id = "e$it", name = "Имя $it", ordinal = it.toDouble(), sortOrder = it) }, episodesTotal = 48)
        show { EpisodesContent(UiState.Content(r), emptyMap(), {}, {}, {}, {}) }
        repeat(4) { press(Key.DirectionDown) }
        assertTrue(focused(), "Эпизод" in focused())
        quickBack()
    }

    /** Страница открылась, взяла фокус, и его тут же отобрали: она ставит его снова. */
    @Test fun releaseTakesFocusBack() {
        for (ms in listOf(32L, 100L, 200L, 300L)) {
            if (ms == 32L) show({ ReleaseContent(UiState.Content(Samples.releaseData), Samples.timecodes, {}) }) { Taker("Плеер") }
            compose.mainClock.autoAdvance = false
            compose.runOnUiThread { nav.navigate("second") }
            compose.mainClock.advanceTimeBy(ms)
            compose.runOnUiThread { focus.clearFocus(force = true) }
            compose.mainClock.advanceTimeBy(300)
            assertTrue("$ms мс: ${focused()}", "Продолжить" in focused() || "Смотреть" in focused())
            compose.mainClock.autoAdvance = true
            compose.runOnUiThread { nav.popBackStack() }
            compose.waitForIdle()
        }
    }

    /** Экран загрузился, но фокус сам не взял: ждать 15 с, как раньше, не приходится. */
    @Test fun fallbackDoesNotWaitForLock() {
        var loaded by mutableStateOf(false)
        show({ if (loaded) AppButton("Кнопка", {}) else Text("Загрузка") }) { Taker("Первая") }
        assertEquals("Первая", focused())
        compose.mainClock.autoAdvance = false
        compose.runOnUiThread { nav.navigate("second") }
        compose.mainClock.advanceTimeBy(3_000)
        assertEquals("нет", focused())
        compose.runOnUiThread { loaded = true }
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(2_500)
        assertEquals("Кнопка", focused())
    }
}
