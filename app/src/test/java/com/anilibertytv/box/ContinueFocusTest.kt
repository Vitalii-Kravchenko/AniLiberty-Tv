package com.anilibertytv.box

import androidx.activity.ComponentActivity
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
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
import com.anilibertytv.box.core.util.UiState
import com.anilibertytv.box.feature.home.HomeContent
import com.anilibertytv.shared.progress.ContinueItem
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Из «Продолжить просмотр» включили серию и вернулись: аниме в ряду теперь первое, а серия на карточке —
 * другая. Фокус — на том же аниме (§6.5), а не наверху страницы, на «Смотреть».
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "ru-w960dp-h540dp-land-television-xhdpi")
class ContinueFocusTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private var home by mutableStateOf(true)
    private var items by mutableStateOf((1..8).map { item(it, episode = 3) })

    private fun item(release: Int, episode: Int, next: Boolean = false) = ContinueItem(
        release, "a$release", "Аниме $release", null, "r$release-e$episode", "$episode", null, null, if (next) 0 else 600, 1400, next, 0,
    )

    private fun press(key: Key, times: Int = 1) = repeat(times) { compose.onRoot().performKeyInput { pressKey(key) }; compose.waitForIdle() }

    private fun check(name: String) {
        compose.mainClock.advanceTimeBy(2_000)
        compose.waitForIdle()
        val node = compose.onNode(isFocused())
        val c = node.fetchSemanticsNode().config
        val text = (c.getOrNull(SemanticsProperties.ContentDescription).orEmpty() + c.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text }).joinToString(" ")
        assertTrue("фокус не на «$name»: $text", name in text)
        node.assertIsDisplayed()
    }

    /** Открыли главную и встали на карточку [n] ряда. */
    private fun open(n: Int) {
        compose.setContent {
            val holder = rememberSaveableStateHolder()
            AniLibertyTheme {
                if (home) holder.SaveableStateProvider("home") { HomeContent(UiState.Content(Samples.home), items, false, {}) }
                else Box(Modifier.fillMaxSize().focusable())
            }
        }
        compose.waitForIdle()
        press(Key.DirectionDown)
        press(Key.DirectionRight, n - 1)
        check("Аниме $n")
    }

    /** Плеер: [n]-е аниме досмотрели до серии [episode], и в ряду оно встало первым. */
    private fun watched(n: Int, episode: Int) = listOf(item(n, episode, next = episode > 3)) + items.filter { it.releaseId != n }

    private fun player(change: () -> Unit) {
        home = false
        compose.waitForIdle()
        change()
        compose.waitForIdle()
        home = true
        compose.waitForIdle()
    }

    @Test fun nextEpisodeOnTheCard() {
        open(1)
        player { items = watched(1, episode = 4) }
        check("Аниме 1")
    }

    @Test fun movedToTheStart() {
        open(6)
        player { items = watched(6, episode = 3) }
        check("Аниме 6")
    }

    @Test fun movedWithNextEpisode() {
        open(8)
        player { items = watched(8, episode = 5) }
        check("Аниме 8")
    }

    /** Место записалось, когда главная уже на экране. */
    @Test fun progressArrivesLate() {
        open(5)
        player { }
        items = watched(5, episode = 4)
        check("Аниме 5")
    }

    @Test fun progressArrivesLateAtTheEnd() {
        open(8)
        player { }
        items = watched(8, episode = 3)
        check("Аниме 8")
    }

    /** Первое, что посмотрели: ряд «Продолжить просмотр» появился над тем, где был фокус. */
    @Test fun rowAppearsAbove() {
        items = emptyList()
        val name = Samples.home.latest[3].name.main
        compose.setContent {
            val holder = rememberSaveableStateHolder()
            AniLibertyTheme {
                if (home) holder.SaveableStateProvider("home") { HomeContent(UiState.Content(Samples.home), items, false, {}) }
                else Box(Modifier.fillMaxSize().focusable())
            }
        }
        compose.waitForIdle()
        press(Key.DirectionDown)
        press(Key.DirectionRight, 3)
        check(name)
        player { items = listOf(item(1, 1)) }
        check(name)
    }
}
