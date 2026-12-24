package com.anilibertytv.box

import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.anilibertytv.box.core.designsystem.AniLibertyTheme
import com.anilibertytv.box.core.designsystem.AppButton
import com.anilibertytv.box.core.designsystem.LocalEndPress
import com.anilibertytv.box.core.designsystem.OkGuard
import com.anilibertytv.box.core.util.UiState
import com.anilibertytv.box.feature.home.HomeContent
import com.anilibertytv.box.navigation.HomeRoute
import com.anilibertytv.box.navigation.ReleaseRoute
import com.anilibertytv.box.navigation.screen
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** 0.9.0: «Продолжить просмотр» — короткое OK включает серию, долгое открывает страницу аниме. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "ru-w960dp-h540dp-land-television-xhdpi")
class ContinueHoldTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private lateinit var nav: NavHostController
    private val ok = OkGuard()
    private val did = mutableListOf<String>()

    /** Кнопка пульта — тем же путём, что в MainActivity. */
    private fun key(action: Int, repeat: Int = 0, code: Int = KeyEvent.KEYCODE_DPAD_CENTER) {
        compose.runOnUiThread { KeyEvent(0, 0, action, code, repeat).let { if (!ok.isStray(it)) compose.activity.dispatchKeyEvent(it) } }
    }

    private fun press(code: Int) { key(KeyEvent.ACTION_DOWN, code = code); key(KeyEvent.ACTION_UP, code = code); compose.waitForIdle() }

    private fun focused() = compose.onNode(isFocused()).fetchSemanticsNode().config.let { c ->
        (c.getOrNull(SemanticsProperties.ContentDescription).orEmpty() + c.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text }).joinToString(" ")
    }

    private fun show() {
        compose.setContent {
            nav = rememberNavController()
            CompositionLocalProvider(LocalEndPress provides { ok.endPress { compose.activity.dispatchKeyEvent(it) } }) {
                AniLibertyTheme {
                    NavHost(nav, HomeRoute) {
                        screen<HomeRoute>(nav) {
                            HomeContent(
                                UiState.Content(Samples.home), Samples.continueItems, false, {},
                                onOpenRelease = { did += "аниме $it"; nav.navigate(ReleaseRoute(it)) }, onPlay = { did += "серия ${it.episodeId} с ${it.startSec}" },
                            )
                        }
                        screen<ReleaseRoute>(nav) { e ->
                            val f = remember { FocusRequester() }
                            AppButton("Смотреть ${e.toRoute<ReleaseRoute>().idOrAlias}", onClick = { did += "смотреть" }, modifier = Modifier.focusRequester(f))
                            LaunchedEffect(Unit) { f.requestFocus() }
                        }
                    }
                }
            }
        }
        compose.waitForIdle()
        press(KeyEvent.KEYCODE_DPAD_DOWN)
    }

    @Test fun shortPressPlays() {
        show()
        press(KeyEvent.KEYCODE_DPAD_CENTER)
        assertEquals(listOf("серия ep5 с 751"), did)
    }

    @Test fun holdOpensReleaseOnceAndPressesNothingThere() {
        for (code in listOf(KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER)) {
            did.clear()
            if (code == KeyEvent.KEYCODE_DPAD_CENTER) show()
            key(KeyEvent.ACTION_DOWN, code = code)
            key(KeyEvent.ACTION_DOWN, 1, code)
            compose.waitForIdle()
            assertEquals("открылась, пока кнопку держат", listOf("аниме fool-night"), did)
            assertEquals("Смотреть fool-night", focused())
            for (n in 2..20) key(KeyEvent.ACTION_DOWN, n, code)
            key(KeyEvent.ACTION_UP, code = code)
            compose.waitForIdle()
            assertEquals(listOf("аниме fool-night"), did)
            press(code)
            assertEquals("следующее OK — обычное", listOf("аниме fool-night", "смотреть"), did)
            compose.runOnUiThread { nav.popBackStack() }
            compose.waitForIdle()
            assertTrue(focused(), focused().startsWith("Ночь дурака"))
        }
    }

    /** «Назад», пока главная ещё гаснет: карточка та же самая, и следующее OK она не пропускает. */
    @Test fun okWorksAfterQuickBack() {
        show()
        compose.mainClock.autoAdvance = false
        key(KeyEvent.ACTION_DOWN); key(KeyEvent.ACTION_DOWN, 1)
        compose.mainClock.advanceTimeBy(48)
        compose.runOnUiThread { nav.popBackStack() }
        key(KeyEvent.ACTION_UP)
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
        did.clear()
        press(KeyEvent.KEYCODE_DPAD_CENTER)
        assertEquals(listOf("серия ep5 с 751"), did)
    }

    @Test fun hintIsUnderCard() {
        show()
        compose.mainClock.advanceTimeBy(1_000)
        compose.onNode(hasText("Удерживайте OK — страница аниме")).assertIsDisplayed()
        compose.onRoot().captureChecked("build/outputs/roborazzi/home-continue-hold.png")
        press(KeyEvent.KEYCODE_DPAD_DOWN)
        compose.mainClock.advanceTimeBy(1_000)
        compose.onNode(hasText("Удерживайте OK — страница аниме")).assertDoesNotExist()
    }
}
