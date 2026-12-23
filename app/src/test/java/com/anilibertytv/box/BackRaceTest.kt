package com.anilibertytv.box

import androidx.activity.ComponentActivity
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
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
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.anilibertytv.box.core.designsystem.AniLibertyTheme
import com.anilibertytv.box.core.designsystem.AppButton
import com.anilibertytv.box.core.util.PagedState
import com.anilibertytv.box.core.util.UiState
import com.anilibertytv.box.feature.catalog.CatalogActions
import com.anilibertytv.box.feature.catalog.CatalogContent
import com.anilibertytv.box.core.data.CatalogRefs
import com.anilibertytv.box.navigation.AppScaffold
import com.anilibertytv.box.navigation.LeavingScreen
import com.anilibertytv.box.navigation.RailItem
import com.anilibertytv.shared.catalog.CatalogFilter
import com.anilibertytv.shared.model.SortingDto
import kotlinx.coroutines.delay
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * «Назад» сразу после OK (проверка на эмуляторе, пункт 41.5): релиз ещё не нарисован, а «Назад» уже
 * пришёл. Должны вернуться в каталог на ту же карточку, а не проскочить на главную.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "ru-w960dp-h540dp-land-television-xhdpi")
class BackRaceTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private lateinit var nav: NavHostController

    /** Через сколько загрузится релиз: 0 — уже был открыт и лежит в памяти. */
    private var loadMs = 500L
    private val items = (Samples.others + Samples.others + listOf(Samples.release)).mapIndexed { i, r -> r.copy(id = 500 + i) }

    private fun route() = nav.currentBackStackEntry?.destination?.route

    private fun focused(): String {
        val c = compose.onAllNodes(isFocused()).fetchSemanticsNodes().lastOrNull()?.config ?: return "нет"
        return (c.getOrNull(SemanticsProperties.ContentDescription).orEmpty() + c.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text }).joinToString(" ")
    }

    /** Главная → каталог → релиз; релиз появляется через полсекунды, как с сетью. */
    private fun show() {
        val refs = CatalogRefs(sorting = listOf(SortingDto("FRESH_AT_DESC", "Обновлены недавно")), genres = emptyList(), types = emptyList(), seasons = emptyList(), ageRatings = emptyList(), publishStatuses = emptyList(), productionStatuses = emptyList(), years = emptyList())
        compose.setContent {
            nav = rememberNavController()
            val entry by nav.currentBackStackEntryAsState()
            val actions = remember {
                object : CatalogActions {
                    override fun update(change: (CatalogFilter) -> CatalogFilter) = Unit
                    override fun reset() = Unit
                    override fun loadMore() = Unit
                    override fun retry() = Unit
                    override fun lucky() = nav.navigate("release")
                    override fun open(key: String) = nav.navigate("release")
                }
            }
            AniLibertyTheme {
                AppScaffold(RailItem.Catalog, {}, navKey = entry?.id) {
                    NavHost(
                        nav, "home", Modifier.fillMaxSize(),
                        enterTransition = { fadeIn(tween(250, delayMillis = 100)) }, exitTransition = { fadeOut(tween(150)) },
                        popEnterTransition = { fadeIn(tween(250)) }, popExitTransition = { fadeOut(tween(100)) },
                    ) {
                        composable("home") { Column { AppButton("Главная-кнопка", {}) } }
                        composable("catalog") { e -> LeavingScreen(nav, e) { CatalogContent(UiState.Content(refs), CatalogFilter(), PagedState(items = items, total = items.size), false, actions) } }
                        composable("release") { e -> LeavingScreen(nav, e) {
                            var loaded by remember { mutableStateOf(loadMs == 0L) }
                            LaunchedEffect(Unit) { delay(loadMs); loaded = true }
                            if (loaded) {
                                val main = remember { FocusRequester() }
                                Column { AppButton("Смотреть", {}, Modifier.focusRequester(main)) }
                                LaunchedEffect(Unit) { main.requestFocus() }
                            }
                        } }
                    }
                }
            }
        }
    }

    @Test fun backRightAfterOpenReturnsToSection() = backRace()

    /**
     * Релиз уже в памяти: он берёт фокус, пока каталог ещё гаснет. «Назад» в эти же мгновения — каталог не
     * собирается заново, и фокус на карточку вернуть было некому (Reports #140).
     */
    @Test fun backWhenReleaseIsAlreadyLoaded() { loadMs = 0; backRace() }

    @Test fun backWhenReleaseLoadsFast() { loadMs = 60; backRace() }

    private fun backRace() {
        show()
        compose.runOnUiThread { nav.navigate("catalog") }
        compose.waitForIdle()
        compose.onAllNodes(hasContentDescription(items[2].name.main, substring = true)).onFirst().requestFocus()
        compose.waitForIdle()
        val card = focused()
        val bad = mutableListOf<String>()
        for (ms in 0L..1200L step 16L) {
            compose.mainClock.autoAdvance = false
            compose.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }
            if (route() != "release") bad += "$ms: OK не открыл"
            if (ms > 0) compose.mainClock.advanceTimeBy(ms)
            compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
            compose.mainClock.advanceTimeBy(3_500)
            compose.mainClock.autoAdvance = true
            compose.waitForIdle()
            if (route() != "catalog" || focused() != card) {
                bad += "$ms: ${route()}, фокус ${focused()}"
                compose.runOnUiThread { nav.popBackStack("home", false); nav.navigate("catalog") }
                compose.waitForIdle()
                compose.onAllNodes(hasContentDescription(items[2].name.main, substring = true)).onFirst().requestFocus()
                compose.waitForIdle()
            }
        }
        assertEquals(emptyList<String>(), bad)
    }

    /** Дважды OK подряд: аниме открывается один раз, и одного «Назад» хватает, чтобы вернуться. */
    @Test fun doubleOkOpensOnce() {
        show()
        compose.runOnUiThread { nav.navigate("catalog") }
        compose.waitForIdle()
        compose.onAllNodes(hasContentDescription(items[2].name.main, substring = true)).onFirst().requestFocus()
        compose.waitForIdle()
        val bad = mutableListOf<String>()
        for (ms in 0L..400L step 16L) {
            compose.mainClock.autoAdvance = false
            compose.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }
            if (ms > 0) compose.mainClock.advanceTimeBy(ms)
            compose.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }
            compose.mainClock.advanceTimeBy(3_500)
            compose.mainClock.autoAdvance = true
            compose.waitForIdle()
            compose.runOnUiThread { nav.popBackStack() }
            compose.waitForIdle()
            if (route() != "catalog") bad += "$ms: ${route()}"
            compose.runOnUiThread { nav.popBackStack("catalog", false) }
            compose.waitForIdle()
        }
        assertEquals(emptyList<String>(), bad)
    }

    private fun press(key: Key) {
        compose.onRoot().performKeyInput { pressKey(key) }
        compose.waitForIdle()
    }

    /** «Мне повезёт» → «Назад»: фокус снова на кнопке, а не на карточке или сортировке (Reports #71). */
    @Test fun backFromLuckyReturnsToButton() {
        show()
        compose.runOnUiThread { nav.navigate("catalog") }
        compose.waitForIdle()
        // сначала побывали на карточке: раньше фокус возвращался на неё
        compose.onAllNodes(hasContentDescription(items[2].name.main, substring = true)).onFirst().requestFocus()
        compose.waitForIdle()
        // пультом: ← на сортировку, ↑ на кнопку
        repeat(4) { if ("Обновлены" !in focused()) press(Key.DirectionLeft) }
        press(Key.DirectionUp)
        assertEquals("Мне повезёт", focused())
        repeat(3) { n ->
            val before = focused()
            press(Key.DirectionCenter)
            assertEquals("раз ${n + 1}: фокус был на «$before»", "release", route())
            compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
            compose.waitForIdle()
            assertEquals("раз ${n + 1}: catalog, Мне повезёт", "раз ${n + 1}: ${route()}, ${focused()}")
        }
    }
}
