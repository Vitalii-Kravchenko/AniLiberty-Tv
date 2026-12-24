package com.anilibertytv.box

import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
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
import com.anilibertytv.box.core.data.ReleaseText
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
    private val items = mutableStateOf(Samples.continueItems)
    private val texts = mutableStateOf(emptyMap<Int, ReleaseText>())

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
                                UiState.Content(Samples.home), items.value, false, {},
                                onOpenRelease = { did += "аниме $it"; nav.navigate(ReleaseRoute(it)) }, onPlay = { did += "серия ${it.episodeId} с ${it.startSec}" },
                                texts = texts.value,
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

    /** Вверху — жанры и описание аниме, подсказка — в подписи ряда. Описание дошло позже фокуса — появляется само. */
    @Test fun textAndHint() {
        show()
        compose.mainClock.advanceTimeBy(1_000)
        compose.onNode(hasText("на этом устройстве · удерживайте OK — страница аниме")).assertIsDisplayed()
        texts.value = mapOf(Samples.continueItems.first().releaseId to ReleaseText(listOf("Экшен", "Драма"), "Город ночью засыпает."))
        compose.waitForIdle()
        compose.onNode(hasText("Экшен  •  Драма")).assertIsDisplayed()
        compose.onNode(hasText("Город ночью засыпает.")).assertIsDisplayed()
        compose.onRoot().captureChecked("build/outputs/roborazzi/home-continue-hold.png")
        press(KeyEvent.KEYCODE_DPAD_DOWN)
        compose.mainClock.advanceTimeBy(1_000)
        compose.onNode(hasText("Город ночью засыпает.")).assertDoesNotExist()
    }

    /** Что видно вверху главной и где стоит ряд — на каждом кадре возвращения. */
    private fun framesOnReturn(): List<String> {
        val seen = mutableListOf<String>()
        val slides = Samples.home.slides.mapNotNull { it.release?.name?.main ?: it.promo?.title }
        compose.mainClock.autoAdvance = false
        compose.runOnUiThread { nav.popBackStack() }
        repeat(60) {
            compose.mainClock.advanceTimeByFrame()
            val nodes = compose.onAllNodes(hasText("", substring = true), useUnmergedTree = true).fetchSemanticsNodes()
                .flatMap { n -> n.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text to n } }
            val over = nodes.filter { (t, n) -> n.size.height > 60 && n.boundsInRoot.top < 200f && (t in slides || Samples.continueItems.any { it.releaseName == t }) }.map { it.first }
            val row = nodes.firstOrNull { it.first == "Продолжить просмотр" }?.second?.positionInRoot?.y
            val card = nodes.lastOrNull { it.first.startsWith("Магическая битва") && it.second.size.height < 60 }?.second?.positionInRoot
            seen += "$over ряд $row карточка $card"
        }
        compose.mainClock.autoAdvance = true
        return seen
    }

    @Test fun returnShowsSameCardFromFirstFrame() {
        show()
        press(KeyEvent.KEYCODE_DPAD_RIGHT)
        compose.mainClock.advanceTimeBy(1_000)
        key(KeyEvent.ACTION_DOWN); key(KeyEvent.ACTION_DOWN, 1); key(KeyEvent.ACTION_UP)
        compose.waitForIdle()
        val seen = framesOnReturn()
        val drawn = seen.dropWhile { "null" in it }
        assertTrue("$seen", drawn.size > 40)
        assertEquals("первый же кадр — как последний", listOf(drawn.last()), drawn.distinct())
        assertTrue(drawn.last(), "[Магическая битва]" in drawn.last())
    }

    /** Серию посмотрели, запись дошла уже на главной: описание вверху — то же, что на карточке. */
    @Test fun heroFollowsProgress() {
        show()
        compose.mainClock.advanceTimeBy(1_000)
        compose.onNode(hasText("Эпизод 5 · осталось 14 мин", substring = true)).assertIsDisplayed()
        items.value = items.value.map { if (it.releaseId == 1) it.copy(positionSec = it.durationSec - 170) else it }
        compose.waitForIdle()
        compose.onNode(hasText("Эпизод 5 · осталось 3 мин", substring = true)).assertIsDisplayed()
    }
}
