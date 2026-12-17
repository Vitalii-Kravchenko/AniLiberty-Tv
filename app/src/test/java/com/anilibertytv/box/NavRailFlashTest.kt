package com.anilibertytv.box

import androidx.activity.ComponentActivity
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.isFocusable
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.anilibertytv.box.core.designsystem.AniLibertyTheme
import com.anilibertytv.box.core.designsystem.AppButton
import com.anilibertytv.box.navigation.AppScaffold
import com.anilibertytv.box.navigation.RailItem
import kotlinx.coroutines.delay
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Жалоба с приставки: открываешь релиз из каталога или с главной — боковое меню раскрывается
 * на долю секунды и сворачивается: замок меню держался 1,5 с, а релиз грузился дольше.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "ru-w960dp-h540dp-land-television-xhdpi")
class NavRailFlashTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private fun railExpanded() = compose.onAllNodesWithText("Каталог").fetchSemanticsNodes().isNotEmpty()

    private fun openAndWatch(loadMs: Long): Int {
        compose.setContent {
            AniLibertyTheme {
                val nav = rememberNavController()
                val entry by nav.currentBackStackEntryAsState()
                AppScaffold(RailItem.Catalog, {}, navKey = entry?.id) {
                    NavHost(
                        nav, "list", Modifier.fillMaxSize(),
                        enterTransition = { fadeIn(tween(250, delayMillis = 100)) },
                        exitTransition = { fadeOut(tween(150)) },
                    ) {
                        composable("list") {
                            Column { AppButton("Карточка", { nav.navigate("release") }) }
                        }
                        composable("release") {
                            var loaded by remember { mutableStateOf(false) }
                            LaunchedEffect(Unit) { delay(loadMs); loaded = true }
                            if (loaded) {
                                val main = remember { FocusRequester() }
                                Column { AppButton("Смотреть", {}, Modifier.focusRequester(main)) }
                                LaunchedEffect(Unit) { main.requestFocus() }
                            }
                        }
                    }
                }
            }
        }
        compose.waitForIdle()
        compose.onNode(hasText("Карточка")).requestFocus()
        compose.waitForIdle()
        compose.mainClock.autoAdvance = false
        compose.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }
        repeat(120) { compose.mainClock.advanceTimeByFrame() }
        check(compose.onAllNodesWithText("Смотреть").fetchSemanticsNodes().isEmpty()) { "экран уже загрузился" }
        // экран ещё грузится; Android отдаёт фокус первому, что найдёт слева, — меню. Оно его не берёт
        compose.onAllNodes(hasContentDescription("Главная", substring = true) and isFocusable()).onFirst().requestFocus()
        repeat(3) { compose.mainClock.advanceTimeByFrame() }
        val expanded = railExpanded()
        compose.mainClock.autoAdvance = true
        return if (expanded) 1 else 0
    }

    /** Релиз грузится дольше прежних 1,5 с замка: меню не раскрывается, фокус — на «Смотреть». */
    @Test fun slowReleaseKeepsRailClosed() {
        assertEquals(0, openAndWatch(3_000))
        compose.mainClock.advanceTimeBy(2_000)
        compose.waitForIdle()
        assertFalse(railExpanded())
        compose.onNode(hasText("Смотреть") and isFocused()).assertExists()
    }
}
