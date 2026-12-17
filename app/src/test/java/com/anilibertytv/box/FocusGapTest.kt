package com.anilibertytv.box

import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.unit.Density
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.anilibertytv.box.core.designsystem.AniLibertyTheme
import com.anilibertytv.box.core.util.PagedState
import com.anilibertytv.box.core.util.UiState
import com.anilibertytv.box.feature.home.HomeContent
import com.anilibertytv.box.feature.my.MyActions
import com.anilibertytv.box.feature.my.MyContent
import com.anilibertytv.box.feature.my.MyPage
import com.anilibertytv.box.feature.my.MyTab
import com.anilibertytv.box.feature.my.MyViewModel.Companion.toMy
import com.anilibertytv.box.feature.release.ReleaseContent
import com.anilibertytv.box.navigation.AppScaffold
import com.anilibertytv.box.navigation.RailItem
import com.anilibertytv.shared.account.FavoriteSort
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Чек-лист §8: карточка в фокусе (с увеличением и рамкой) не подходит к соседу ближе 12 dp,
 * кнопки и чипы — ближе 4 dp. Меряем по-настоящему: проходим пультом по рядам и сеткам и
 * сравниваем границы элемента в фокусе (с увеличением слоя) с границами соседей.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "ru-w960dp-h540dp-land-television-xhdpi")
class FocusGapTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private fun press(key: Key) {
        compose.onRoot().performKeyInput { pressKey(key) }
        compose.waitForIdle()
        // анимация увеличения закончилась
        compose.mainClock.advanceTimeBy(600)
        compose.waitForIdle()
    }

    private val density get() = compose.activity.resources.displayMetrics.density

    private fun SemanticsNode.label(): String =
        (config.getOrNull(SemanticsProperties.ContentDescription).orEmpty() + config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text })
            .joinToString(" ").take(40)

    /** Зазоры слева и справа от элемента в фокусе до ближайших соседей в том же ряду (dp). */
    private data class Gap(val what: String, val card: Boolean, val left: Float?, val right: Float?, val scaled: Float)

    private fun measure(): Gap {
        val f = compose.onNode(isFocused()).fetchSemanticsNode()
        val fb = f.boundsInRoot
        val others = compose.onAllNodes(hasClickAction()).fetchSemanticsNodes().filter { it.id != f.id }.map { it.boundsInRoot }
        fun sameRow(b: Rect): Boolean {
            val overlap = minOf(b.bottom, fb.bottom) - maxOf(b.top, fb.top)
            return overlap > 0.5f * minOf(b.height, fb.height)
        }
        val row = others.filter(::sameRow)
        val right = row.filter { it.left >= fb.center.x }.minOfOrNull { it.left - fb.right }
        val left = row.filter { it.right <= fb.center.x }.minOfOrNull { fb.left - it.right }
        // карточки — высокие элементы с картинкой; кнопки и чипы ниже 80 dp
        val card = fb.height / density > 80f
        val sameSize = row.firstOrNull { kotlin.math.abs(it.height - fb.height) < fb.height * 0.1f }
        return Gap(f.label(), card, left?.div(density), right?.div(density), sameSize?.let { fb.width / it.width } ?: 1f)
    }

    private fun check(gaps: List<Gap>) {
        val bad = gaps.filter { g ->
            val min = if (g.card) 12f else 4f
            (g.left != null && g.left < min - 0.5f) || (g.right != null && g.right < min - 0.5f)
        }
        assertTrue("слишком близко к соседу: $bad", bad.isEmpty())
        // увеличение в фокусе действительно попало в замер, иначе тест ничего не проверяет
        assertTrue("увеличение не видно в границах: $gaps", gaps.filter { it.card }.any { it.scaled > 1.02f })
    }

    /** Все ряды главной: вход в ряд, шаг вправо — замер. */
    @Test fun homeRows() {
        compose.setContent {
            AniLibertyTheme {
                AppScaffold(RailItem.Home, {}) {
                    HomeContent(UiState.Content(Samples.homeAll), Samples.continueItems, false, {}, deviceOnly = false, newEpisodes = Samples.others.take(5))
                }
            }
        }
        compose.waitForIdle()
        val gaps = mutableListOf<Gap>()
        repeat(14) {
            press(Key.DirectionDown)
            press(Key.DirectionRight)
            gaps += measure()
        }
        assertTrue("прошли мало рядов: $gaps", gaps.count { it.card } >= 8)
        check(gaps)
    }

    @Test fun homeRowsFont130() {
        compose.setContent {
            val d = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(d.density, 1.3f)) {
                AniLibertyTheme {
                    AppScaffold(RailItem.Home, {}) {
                        HomeContent(UiState.Content(Samples.homeAll), Samples.continueItems, false, {}, deviceOnly = false, newEpisodes = Samples.others.take(5))
                    }
                }
            }
        }
        compose.waitForIdle()
        val gaps = mutableListOf<Gap>()
        repeat(14) {
            press(Key.DirectionDown)
            press(Key.DirectionRight)
            gaps += measure()
        }
        check(gaps)
    }

    /** Сетка «Моё»: соседи слева и справа, и ряд ниже. */
    @Config(qualifiers = "ru-w960dp-h540dp-land-television-tvdpi")
    @Test fun myGrid720p() {
        val items = (listOf(Samples.release) + Samples.others).map { it.toMy(null, flagNew = true) }
        val page = MyPage(MyTab.Watching, releases = PagedState(items, total = items.size, loading = false, end = true))
        compose.setContent {
            AniLibertyTheme {
                AppScaffold(RailItem.My, {}) { MyContent(true, page, emptyMap(), FavoriteSort.FreshDesc, null, MyActions()) }
            }
        }
        compose.waitForIdle()
        val gaps = mutableListOf<Gap>()
        press(Key.DirectionDown)
        repeat(3) { press(Key.DirectionRight); gaps += measure() }
        press(Key.DirectionDown)
        gaps += measure()
        check(gaps)
    }

    /** Релиз: кнопки шапки (4 dp), ряд эпизодов и «Похожие» (12 dp). */
    @Test fun releasePage() {
        compose.setContent {
            AniLibertyTheme {
                AppScaffold(RailItem.Home, {}) { ReleaseContent(UiState.Content(Samples.releaseData), Samples.timecodes, {}) }
            }
        }
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(600)
        val gaps = mutableListOf<Gap>()
        gaps += measure()
        press(Key.DirectionRight)
        gaps += measure()
        // ряды ниже шапки, как с пульта: из «Продолжить» вниз; в каждом ряду карточек — шаг вправо
        press(Key.DirectionLeft)
        repeat(10) {
            press(Key.DirectionDown)
            if (measure().card) {
                press(Key.DirectionRight)
                gaps += measure()
            }
        }
        assertTrue("до рядов не дошли: $gaps", gaps.count { it.card } >= 2)
        check(gaps)
    }
}
