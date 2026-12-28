package com.anilibertytv.box

import com.anilibertytv.box.feature.download.DownloadsContent
import com.anilibertytv.box.core.prefetch.DownloadGroup
import com.anilibertytv.box.core.prefetch.DownloadItem
import com.anilibertytv.box.core.prefetch.DownloadPhase
import com.anilibertytv.box.core.prefetch.EpisodeDownload
import androidx.compose.ui.focus.FocusRequester
import com.anilibertytv.shared.model.EpisodeDto
import com.anilibertytv.box.feature.episodes.EpisodesContent
import androidx.compose.ui.unit.Density
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsDisplayed
import com.anilibertytv.box.core.util.UiState
import com.anilibertytv.box.feature.genres.GenresContent
import com.anilibertytv.shared.model.FranchiseDto
import androidx.compose.ui.test.hasContentDescription
import androidx.activity.ComponentActivity
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performKeyPress
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.requestFocus
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.anilibertytv.box.core.designsystem.AniLibertyTheme
import com.anilibertytv.box.feature.common.ReleaseGrid
import com.anilibertytv.box.feature.common.ReleaseGridCard
import com.anilibertytv.box.feature.genres.GenreContent
import com.anilibertytv.box.navigation.AppScaffold
import com.anilibertytv.box.navigation.RailItem
import com.anilibertytv.box.core.util.PagedState
import androidx.compose.ui.test.hasText
import com.anilibertytv.shared.model.NameDto
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import com.anilibertytv.box.core.designsystem.PlainSize
import com.anilibertytv.box.core.designsystem.rowDistance
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.foundation.gestures.animateScrollBy
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Жалоба с приставки: в каталоге ниже первого ряда ←/→ подёргивали картинку вверх-вниз.
 * Снаружи ставим правило прокрутки как у Android TV (элемент в фокусе — на 30 % высоты):
 * сетка должна прокручиваться только «по краю», и ←/→ внутри ряда её не двигают.
 */
@OptIn(ExperimentalFoundationApi::class)
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "ru-w960dp-h540dp-land-television-xhdpi")
class GridScrollTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val tvPivot = object : BringIntoViewSpec {
        override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float =
            offset - containerSize * 0.3f
    }

    private fun press(k: Key) {
        compose.onRoot().performKeyInput { pressKey(k) }
        compose.waitForIdle()
    }

    @Test fun sidewaysInLowerRowDoesNotScroll() {
        // названия разной длины: карточки в ряду разной высоты
        val items = (0 until 40).map { i ->
            Samples.others[i % Samples.others.size].copy(id = 1000 + i, alias = "g$i", name = NameDto(if (i % 3 == 0) "Очень длинное название аниме номер $i для двух строк" else "Аниме $i"))
        }
        val state = LazyGridState()
        compose.setContent {
            AniLibertyTheme {
                CompositionLocalProvider(LocalBringIntoViewSpec provides tvPivot) {
                    ReleaseGrid(items, state = state) { r, _, w -> ReleaseGridCard(r, w, {}) }
                }
            }
        }
        compose.waitForIdle()
        compose.onAllNodes(hasClickAction()).onFirst().requestFocus()
        compose.waitForIdle()
        repeat(3) { press(Key.DirectionDown) }
        // первый проход может один раз подтянуть ряд под самую высокую карточку (название в две строки)
        repeat(3) { press(Key.DirectionRight) }
        repeat(3) { press(Key.DirectionLeft) }
        // покадрово: при ←/→ сетка не должна сдвигаться ни на кадр (раньше ехала на ~8 px и обратно)
        val before = state.firstVisibleItemIndex to state.firstVisibleItemScrollOffset
        compose.mainClock.autoAdvance = false
        val seen = mutableSetOf(before)
        repeat(2) {
            listOf(Key.DirectionRight, Key.DirectionRight, Key.DirectionLeft, Key.DirectionLeft).forEach { k ->
                compose.onRoot().performKeyInput { pressKey(k) }
                repeat(30) {
                    compose.mainClock.advanceTimeByFrame()
                    seen += state.firstVisibleItemIndex to state.firstVisibleItemScrollOffset
                }
            }
        }
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
        assertEquals("←/→ в нижнем ряду сдвигали сетку: $seen", setOf(before), seen)
        // карточка в фокусе видна целиком
        val n = compose.onNode(isFocused()).fetchSemanticsNode()
        val h = compose.onRoot().fetchSemanticsNode().size.height
        assertTrue(n.positionInRoot.y >= 0f && n.positionInRoot.y + n.size.height <= h)
    }

    /**
     * Жалоба с приставки (0.8.10): в «Жанрах» ↓ на 3–4 ряд, затем → — вся сетка чуть
     * подскакивает вверх. Экран жанра как есть (заголовок, свои отступы), покадрово.
     */
    @Test fun genreSidewaysDoesNotShift() {
        fun name(i: Int) = if (i % 3 == 0) "Очень длинное название аниме номер $i для двух строк" else "Аниме $i"
        val all = (0 until 150).map { i -> Samples.others[i % Samples.others.size].copy(id = 1000 + i, alias = "g$i", name = NameDto(name(i))) }
        // как в приложении: страницы по 30, следующая приходит не сразу (плашки загрузки внизу)
        var state by mutableStateOf(PagedState(all.take(30), total = 512, loading = false))
        compose.setContent {
            val scope = rememberCoroutineScope()
            AniLibertyTheme {
              AppScaffold(RailItem.Genres, {}) {
                GenreContent("Драма", state, {}, {
                    if (!state.loading) {
                        state = state.copy(loading = true)
                        scope.launch { delay(700); state = PagedState(all.take(state.items.size + 30), total = 512, loading = false) }
                    }
                }, {})
              }
            }
        }
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(2_000)
        compose.waitForIdle()
        val tops = compose.onAllNodes(hasClickAction()).fetchSemanticsNodes().map { it.positionInRoot.y }
        // первая карточка в фокусе увеличена — ряд считаем по второй
        val cols = tops.count { it == tops[1] } + 1
        var probe = 0
        // последняя карточка ряда в фокусе: фокус на неё не попадает, по ней видно, едет ли сетка
        fun probeY(): Float = compose.onNode(hasText(name(probe))).fetchSemanticsNode().positionInRoot.y
        // как на приставке: быстро ↓↓↓ сверху, потом →
        compose.mainClock.autoAdvance = false
        repeat(2) {
            compose.onRoot().performKeyInput { pressKey(Key.DirectionDown) }
            repeat(6) { compose.mainClock.advanceTimeByFrame() }
        }
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
        for (down in 3..5) {
            probe = (down + 1) * cols - 1
            press(Key.DirectionDown)
            compose.mainClock.advanceTimeBy(1_000)
            compose.waitForIdle()
            val before = probeY()
            compose.mainClock.autoAdvance = false
            val seen = mutableSetOf(before)
            listOf(Key.DirectionRight, Key.DirectionRight, Key.DirectionLeft, Key.DirectionLeft).forEach { k ->
                compose.onRoot().performKeyInput { pressKey(k) }
                repeat(40) {
                    compose.mainClock.advanceTimeByFrame()
                    seen += probeY()
                }
            }
            compose.mainClock.autoAdvance = true
            compose.waitForIdle()
            assertEquals("ряд ${down + 1}: ←/→ сдвигали сетку: $seen", setOf(before), seen)
        }
    }

    /**
     * Проверка на эмуляторе (49.5): во «Франшизах» ↓ на 4–5 ряд, затем → — сетка чуть подскакивала
     * вверх, а верхний ряд стоял обрезанным. Удержание ↓/↑ сохраняет колонку, как в каталоге.
     */
    @Test fun franchisesStandByRowsAndKeepColumn() {
        val all = (0 until 80).map { i ->
            FranchiseDto(id = "f$i", name = if (i % 5 == 0) "Очень длинное название франшизы номер $i для двух строк" else "Франшиза $i", firstYear = 2000, lastYear = 2001, totalReleases = 2)
        }
        compose.setContent {
            AniLibertyTheme { AppScaffold(RailItem.Genres, {}) { GenresContent(UiState.Empty, UiState.Content(all), {}, {}, {}) } }
        }
        compose.waitForIdle()
        press(Key.DirectionRight)
        press(Key.DirectionDown)
        fun cards() = compose.onAllNodes(hasClickAction() and hasContentDescription("2 части", substring = true)).fetchSemanticsNodes()
            .filter { it.layoutInfo.isPlaced && it.boundsInRoot.height > 0f }
        fun focusedIndex(): Int {
            val c = compose.onNode(isFocused()).fetchSemanticsNode().config[androidx.compose.ui.semantics.SemanticsProperties.ContentDescription].joinToString()
            return Regex("\\d+").find(c)!!.value.toInt()
        }
        fun probeY(i: Int) = cards().first { n -> n.config[androidx.compose.ui.semantics.SemanticsProperties.ContentDescription].any { Regex(" $i( |,)").containsMatchIn(it) } }.positionInRoot.y
        assertEquals(0, focusedIndex())
        for (down in 1..5) {
            press(Key.DirectionDown)
            compose.mainClock.advanceTimeBy(1_000)
            compose.waitForIdle()
            assertEquals(down * 4, focusedIndex())
            val probe = down * 4 + 3
            val before = probeY(probe)
            val seen = mutableSetOf(before)
            compose.mainClock.autoAdvance = false
            listOf(Key.DirectionRight, Key.DirectionRight, Key.DirectionLeft, Key.DirectionLeft).forEach { k ->
                compose.onRoot().performKeyInput { pressKey(k) }
                repeat(40) { compose.mainClock.advanceTimeByFrame(); seen += probeY(probe) }
            }
            compose.mainClock.autoAdvance = true
            compose.waitForIdle()
            assertEquals("ряд ${down + 1}: ←/→ сдвигали сетку: $seen", setOf(before), seen)
        }
        press(Key.DirectionRight)
        press(Key.DirectionRight)
        fun hold(k: Key, ms: Long) {
            compose.onRoot().performKeyInput { keyDown(k); advanceEventTime(ms); keyUp(k) }
            compose.mainClock.advanceTimeBy(1_000)
            compose.waitForIdle()
        }
        hold(Key.DirectionDown, 1_200)
        val low = focusedIndex()
        assertTrue("удержание ↓ не прокрутило: $low", low >= 40)
        assertEquals("после ↓ сменилась колонка: $low", 2, low % 4)
        hold(Key.DirectionUp, 800)
        val high = focusedIndex()
        assertTrue("удержание ↑ не прокрутило: $low → $high", high < low)
        assertEquals("после ↑ сменилась колонка: $low → $high", 2, high % 4)
    }

    /**
     * Жалоба с приставки (0.9.7): «Все эпизоды», 16 серий, ↓ до последнего ряда, → — все карточки
     * чуть подскакивают вверх. Покадрово, в каждом ряду.
     */
    private fun episodesStandStill(fontScale: Float, cols: Int) {
        val r = Samples.release.copy(episodes = sixteen, episodesTotal = 16, isOngoing = false)
        show(fontScale, RailItem.Catalog) { EpisodesContent(UiState.Content(r), emptyMap(), {}, {}, {}, {}) }
        rowsStandStill(cols)
        // вверх до кнопок: заголовок страницы снова виден
        repeat(8) { press(Key.DirectionUp) }
        compose.onNode(hasText("Эпизоды")).assertIsDisplayed()
    }

    /** То же в «Загружено»: те же карточки, та же прокрутка. */
    private fun downloadsStandStill(fontScale: Float, cols: Int) {
        val items = sixteen.map { DownloadItem(it, 1080, EpisodeDownload(Samples.release.id, 100, DownloadPhase.Done, 1080), null) }
        show(fontScale, RailItem.My) {
            DownloadsContent(listOf(DownloadGroup(Samples.release, items, 1_000_000_000L)), {}, {}, androidx.compose.runtime.remember { FocusRequester() })
        }
        rowsStandStill(cols)
        // над первым рядом — название аниме
        repeat(8) { press(Key.DirectionUp) }
        compose.onNode(hasText(Samples.release.name.main)).assertIsDisplayed()
    }

    private val sixteen = (1..16).map { EpisodeDto(id = "s$it", ordinal = it.toDouble(), name = "Название серии $it", duration = 1440) }

    private fun show(fontScale: Float, rail: RailItem, content: @androidx.compose.runtime.Composable () -> Unit) {
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale)) {
                AniLibertyTheme { AppScaffold(rail, {}) { content() } }
            }
        }
        compose.waitForIdle()
    }

    private fun rowsStandStill(cols: Int) {
        fun card(n: Int) = compose.onNode(hasContentDescription("Эпизод $n, ", substring = true) and hasClickAction())
        fun y(n: Int) = card(n).fetchSemanticsNode().positionInRoot.y
        card(1).requestFocus(); compose.waitForIdle()
        for (row in 0..(15 / cols)) {
            if (row > 0) press(Key.DirectionDown)
            compose.mainClock.advanceTimeBy(1_000); compose.waitForIdle()
            val first = row * cols + 1; val last = minOf(first + cols - 1, 16)
            card(first).assertIsFocused()
            // ряд виден целиком, с названиями
            val n = compose.onNode(hasText("Эпизод $first · ", substring = true)).fetchSemanticsNode()
            assertTrue("ряд ${row + 1}: низ обрезан", n.positionInRoot.y + n.size.height < compose.onRoot().fetchSemanticsNode().size.height)
            if (last == first) continue
            // карточка в фокусе увеличивается, поэтому смотрим на ту, до которой фокус не доходит
            for ((probe, times) in listOf(last to last - first - 1, first to 3)) {
                val before = y(probe); val seen = mutableSetOf(before)
                compose.mainClock.autoAdvance = false
                repeat(times) {
                    compose.onRoot().performKeyInput { pressKey(Key.DirectionRight) }
                    repeat(40) { compose.mainClock.advanceTimeByFrame(); seen += y(probe) }
                }
                compose.mainClock.autoAdvance = true; compose.waitForIdle()
                assertEquals("ряд ${row + 1}: → сдвигала сетку: $seen", setOf(before), seen)
            }
            repeat(cols) { if (runCatching { card(first).assertIsFocused() }.isFailure) press(Key.DirectionLeft) }
        }
    }

    @Test fun downloadsSidewaysDoesNotShift() = downloadsStandStill(1f, 4)
    @Test fun downloadsSidewaysDoesNotShiftFont130() = downloadsStandStill(1.3f, 3)
    @Config(qualifiers = "ru-w960dp-h540dp-land-television-tvdpi")
    @Test fun episodesSidewaysDoesNotShift720p() = episodesStandStill(1f, 4)
    @Test fun episodesSidewaysDoesNotShift() = episodesStandStill(1f, 4)
    @Test fun episodesSidewaysDoesNotShiftFont130() = episodesStandStill(1.3f, 3)

    /** Жалоба с приставки (#9): после ↓ на 2–3 ряд и → в нижнем ряду верхний видимый ряд обрезан. */
    @Test fun topRowNeverCut() {
        var focused = -1
        val items = (0 until 40).map { i ->
            Samples.others[i % Samples.others.size].copy(id = 1000 + i, alias = "g$i", name = NameDto(if (i % 3 == 0) "Очень длинное название аниме номер $i для двух строк" else "Аниме $i"))
        }
        val state = LazyGridState()
        compose.setContent {
            AniLibertyTheme { ReleaseGrid(items, state = state) { r, i, w -> ReleaseGridCard(r, w, {}, Modifier.onFocusChanged { if (it.hasFocus) focused = i }) } }
        }
        compose.waitForIdle()
        compose.onAllNodes(hasClickAction()).onFirst().requestFocus()
        compose.waitForIdle()
        fun check(step: String) {
            compose.mainClock.advanceTimeBy(1_000)
            compose.waitForIdle()
            // карточка целиком, с названием под постером
            val info = state.layoutInfo
            val cut = info.visibleItemsInfo
                .filter { it.offset.y < info.viewportStartOffset - 4 && it.offset.y + it.size.height > info.viewportStartOffset + 4 }
                .map { "#${it.index} y=${it.offset.y} h=${it.size.height}" }
            assertTrue("$step: верхний ряд обрезан $cut", cut.isEmpty())
            // ряд с фокусом виден целиком, с названием в две строки (#9: снизу обрезало подписи)
            val row = info.visibleItemsInfo.firstOrNull { it.index == focused }
            assertTrue("$step: карточка с фокусом не видна", row != null)
            val bottom = info.visibleItemsInfo.filter { it.offset.y == row!!.offset.y }.maxOf { it.offset.y + it.size.height }
            assertTrue("$step: низ ряда с фокусом обрезан (низ $bottom, край ${info.viewportEndOffset})", bottom <= info.viewportEndOffset)
        }
        listOf("d1" to Key.DirectionDown, "d2" to Key.DirectionDown, "r1" to Key.DirectionRight, "r2" to Key.DirectionRight, "d3" to Key.DirectionDown, "r3" to Key.DirectionRight, "u1" to Key.DirectionUp, "u2" to Key.DirectionUp)
            .forEach { (n, k) -> press(k); check(n) }
    }

    /**
     * #9: границы карточки в фокусе приходят увеличенными, и пока увеличение идёт, — с разным
     * масштабом. Раньше ряд считался «у края» с допуском до 25 px и вставал на десяток пикселей
     * ниже: сверху виднелись хвосты подписей прежнего ряда. Теперь положение — по карточке без
     * увеличения, до пикселя, на любом кадре анимации.
     */
    @Test fun rowDistanceIsExactWhileCardScales() {
        val plain = 400f
        val top = 24f
        val sizer = PlainSize()
        sizer.of(plain) // первый раз — ещё без увеличения
        for (scale in listOf(1f, 1.02f, 1.04f, 1.06f)) {
            val size = plain * scale
            // карточка без увеличения стоит на 10 px ниже края: верх увеличенной — выше на (size - plain) / 2
            val offset = top + 10f - (size - plain) / 2
            val d = rowDistance(offset, size, 1080f, top, 152f, aligned = false, plain = sizer.of(size))
            assertEquals("масштаб $scale", 10f, d, 0.01f)
            // ровно у края — сетка стоит
            val still = rowDistance(top - (size - plain) / 2, size, 1080f, top, 152f, aligned = true, plain = sizer.of(size))
            assertEquals("масштаб $scale: у края не двигаем", 0f, still, 0.01f)
        }
        // другой вид элементов (кнопка 60 px) не путается с карточками
        assertEquals(60f, sizer.of(60f), 0f)
        assertEquals(plain, sizer.of(plain * 1.05f), 0f)
    }

    /** Внизу списка ряд нельзя поставить к верху: ←/→ и ↑/↓ не зацикливают прокрутку. */
    @Test fun bottomOfListSettles() {
        val items = (0 until 18).map { i -> Samples.others[i % Samples.others.size].copy(id = 2000 + i, alias = "b$i") }
        val state = LazyGridState()
        compose.setContent {
            AniLibertyTheme { ReleaseGrid(items, state = state) { r, _, w -> ReleaseGridCard(r, w, {}) } }
        }
        compose.waitForIdle()
        compose.onAllNodes(hasClickAction()).onFirst().requestFocus()
        compose.waitForIdle()
        repeat(6) { press(Key.DirectionDown) }
        val bottom = state.firstVisibleItemIndex to state.firstVisibleItemScrollOffset
        repeat(3) { press(Key.DirectionRight) }
        repeat(3) { press(Key.DirectionLeft) }
        assertEquals("внизу ←/→ двигали сетку", bottom, state.firstVisibleItemIndex to state.firstVisibleItemScrollOffset)
        assertTrue(compose.onNode(isFocused()).fetchSemanticsNode().positionInRoot.y >= -4f)
    }

    /** Сетка остановилась чуть ниже края ряда — сверху хвосты подписей (#9): докрутка прячет их. */
    @Test fun stoppedGridSettlesToRowEdge() {
        val items = (0 until 40).map { i -> Samples.others[i % Samples.others.size].copy(id = 2000 + i, alias = "s$i") }
        val state = LazyGridState()
        lateinit var scope: kotlinx.coroutines.CoroutineScope
        compose.setContent {
            scope = androidx.compose.runtime.rememberCoroutineScope()
            AniLibertyTheme { ReleaseGrid(items, state = state) { r, _, w -> ReleaseGridCard(r, w, {}) } }
        }
        compose.waitForIdle()
        val info = state.layoutInfo
        val row = info.visibleItemsInfo.first().size.height
        // как после неточной прокрутки: второй ряд почти у верха, от первого видны 10 px
        compose.runOnIdle { scope.launch { state.animateScrollBy((row - 10).toFloat()) } }
        compose.mainClock.advanceTimeBy(1_500)
        compose.waitForIdle()
        val after = state.layoutInfo
        val cut = after.visibleItemsInfo.filter { it.offset.y < after.viewportStartOffset - 1 && it.offset.y + it.size.height > after.viewportStartOffset + 1 }
        assertTrue("сверху виден край ряда: ${cut.map { "#${it.index} y=${it.offset.y}" }}", cut.isEmpty())
    }

    /**
     * Жалоба с приставки (0.8.12): в каталоге удержание ↓, потом удержание ↑ с третьей карточки
     * ряда — фокус перескакивал на крайнюю правую. Колонка при удержании должна сохраняться.
     */
    @Test fun holdingUpKeepsColumn() {
        val all = (0 until 150).map { i -> Samples.others[i % Samples.others.size].copy(id = 1000 + i, alias = "h$i", name = NameDto("Аниме $i")) }
        val state = PagedState(all, total = 150, loading = false)
        compose.setContent {
            AniLibertyTheme {
                AppScaffold(RailItem.Genres, {}) { GenreContent("Драма", state, {}, {}, {}) }
            }
        }
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(2_000)
        compose.waitForIdle()
        val tops = compose.onAllNodes(hasClickAction()).fetchSemanticsNodes().map { it.positionInRoot.y }
        val cols = tops.count { it == tops[1] } + 1
        // название — под постером, вне узла с фокусом: ищем его по левому краю и ближайшее ниже.
        // isPlaced: сетка держит построенными и ряды за экраном, у них остаются старые координаты
        fun focusedIndex(): Int {
            val f = compose.onAllNodes(isFocused()).fetchSemanticsNodes().first().boundsInRoot
            val titles = compose.onAllNodes(hasText("Аниме ", substring = true), useUnmergedTree = true).fetchSemanticsNodes()
                .filter { it.layoutInfo.isPlaced && it.boundsInRoot.left in (f.left - 6f)..f.center.x && it.boundsInRoot.top >= f.top }
            val t = titles.minByOrNull { it.boundsInRoot.top } ?: error("нет названия под карточкой в фокусе")
            return t.config[androidx.compose.ui.semantics.SemanticsProperties.Text].joinToString { it.text }.removePrefix("Аниме ").trim().toInt()
        }
        press(Key.DirectionRight)
        press(Key.DirectionRight)
        compose.mainClock.advanceTimeBy(1_000)
        assertEquals(2, focusedIndex() % cols)
        fun hold(k: Key, ms: Long) {
            compose.onRoot().performKeyInput {
                keyDown(k)
                advanceEventTime(ms)
                keyUp(k)
            }
            compose.mainClock.advanceTimeBy(1_000)
            compose.waitForIdle()
        }
        hold(Key.DirectionDown, 1_500)
        val low = focusedIndex()
        assertTrue("удержание ↓ не прокрутило сетку: $low", low >= cols * 4)
        assertEquals("после ↓ сменилась колонка: $low", 2, low % cols)
        hold(Key.DirectionUp, 1_000)
        val high = focusedIndex()
        assertTrue("удержание ↑ не прокрутило сетку: $low → $high", high < low)
        assertEquals("после ↑ сменилась колонка: $low → $high", 2, high % cols)
        // отдельные нажатия ↑: каждый раз ровно на ряд выше, без пропусков, и карточка видна целиком
        hold(Key.DirectionDown, 1_500)
        var prev = focusedIndex()
        repeat(6) {
            press(Key.DirectionUp)
            compose.mainClock.advanceTimeBy(1_000)
            compose.waitForIdle()
            val now = focusedIndex()
            assertEquals("↑ ушёл не на соседний ряд: $prev → $now", prev - cols, now)
            val f = compose.onAllNodes(isFocused()).fetchSemanticsNodes().first().boundsInRoot
            assertTrue("карточка в фокусе обрезана сверху: ${f.top}", f.top >= 0f)
            prev = now
        }
    }

    /**
     * Удержание ↑ кадр за кадром (жалоба на 0.8.14: «проскальзывает ряд, потом переходит»). Рамка фокуса
     * и ряды должны двигаться в одном кадре: если сетка уехала, а фокус ещё на прежней карточке,
     * та на пару кадров оказывается рядом ниже — это и видно как проскальзывание.
     */
    @Test fun holdingUpMovesRowAndFocusTogether() {
        val all = (0 until 150).map { i ->
            // названия разной длины: высота рядов разная, как в настоящем каталоге
            Samples.others[i % Samples.others.size].copy(id = 1000 + i, alias = "h$i", name = NameDto(if (i / 7 % 2 == 0) "Аниме $i" else "Аниме $i с длинным названием в две строки"))
        }
        compose.setContent {
            AniLibertyTheme {
                AppScaffold(RailItem.Genres, {}) { GenreContent("Драма", PagedState(all, total = 150, loading = false), {}, {}, {}) }
            }
        }
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(2_000)
        compose.waitForIdle()
        fun focused() = compose.onAllNodes(isFocused()).fetchSemanticsNodes().firstOrNull()?.boundsInRoot ?: Rect.Zero
        fun index(): Int {
            val f = focused()
            return compose.onAllNodes(hasText("Аниме ", substring = true), useUnmergedTree = true).fetchSemanticsNodes()
                .filter { it.layoutInfo.isPlaced && it.boundsInRoot.left in (f.left - 6f)..f.center.x && it.boundsInRoot.top >= f.top }
                .minByOrNull { it.boundsInRoot.top }?.config?.getOrNull(androidx.compose.ui.semantics.SemanticsProperties.Text)
                ?.joinToString { it.text }?.removePrefix("Аниме ")?.trim()?.substringBefore(' ')?.toInt() ?: -1
        }
        val rowTops = compose.onAllNodes(hasClickAction()).fetchSemanticsNodes().map { it.positionInRoot.y }
        val cols = rowTops.count { it == rowTops[1] } + 1
        press(Key.DirectionRight)
        press(Key.DirectionRight)
        compose.onRoot().performKeyInput { keyDown(Key.DirectionDown); advanceEventTime(2_000); keyUp(Key.DirectionDown) }
        compose.mainClock.advanceTimeBy(1_000)
        compose.waitForIdle()

        // повторы шлём сами, как Android: первый через 400 мс, дальше каждые 50 мс, — и смотрим каждый кадр
        val path = mutableListOf(index() to focused().top)
        val t0 = android.os.SystemClock.uptimeMillis()
        var sent = 0
        compose.mainClock.autoAdvance = false // иначе проверка сама прокручивает промежуточные кадры
        for (frame in 0 until 110) {
            val ms = frame * 16L
            val due = if (ms < 400) 1 else 2 + ((ms - 400) / 50).toInt()
            if (sent < due) {
                val e = android.view.KeyEvent(t0, t0 + ms, android.view.KeyEvent.ACTION_DOWN, android.view.KeyEvent.KEYCODE_DPAD_UP, sent)
                compose.onRoot().performKeyPress(androidx.compose.ui.input.key.KeyEvent(e))
                sent++
            }
            compose.mainClock.advanceTimeBy(16)
            path += index() to focused().top
        }
        compose.onRoot().performKeyPress(
            androidx.compose.ui.input.key.KeyEvent(android.view.KeyEvent(t0, t0 + 1_800, android.view.KeyEvent.ACTION_UP, android.view.KeyEvent.KEYCODE_DPAD_UP, 0)),
        )
        compose.mainClock.autoAdvance = true
        // первое нажатие — ещё не удержание: сетка едет плавно, и карточка пару кадров за верхним краем (top = 0)
        val held = path.drop(26)
        assertTrue("фокус пропал или за краем: $held", held.none { it.second == 0f })
        val steps = held.zipWithNext().filter { (a, b) -> a.first != b.first }
        assertTrue("удержание ↑ почти не двигает фокус: ${held.map { it.first }.distinct()}", steps.size >= 10)
        steps.forEach { (a, b) -> assertEquals("фокус перескочил: ${a.first} → ${b.first}", a.first - cols, b.first) }
        // рамка стоит на месте, а едут ряды под ней — в каждом кадре
        val top = held.last().second
        held.forEachIndexed { n, (i, y) -> assertTrue("кадр $n: карточка $i на ${y - top} px мимо верхнего ряда; $held", kotlin.math.abs(y - top) < 4f) }
    }
}
