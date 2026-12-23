package com.anilibertytv.box

import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.Density
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.anilibertytv.box.core.designsystem.AniLibertyTheme
import com.anilibertytv.box.core.update.UpdateSettings
import com.anilibertytv.box.core.update.UpdateState
import com.anilibertytv.box.core.util.UiState
import com.anilibertytv.box.feature.home.HomeContent
import com.anilibertytv.box.core.util.PagedState
import com.anilibertytv.box.feature.episodes.EpisodesContent
import com.anilibertytv.box.feature.genres.GenreContent
import com.anilibertytv.box.feature.genres.GenresContent
import com.anilibertytv.box.feature.schedule.ScheduleContent
import com.anilibertytv.shared.schedule.groupByDay
import com.anilibertytv.box.feature.release.ReleaseContent
import com.anilibertytv.box.feature.settings.SettingsContent
import com.anilibertytv.box.feature.update.UpdateActions
import com.anilibertytv.box.navigation.AppScaffold
import com.anilibertytv.box.navigation.RailItem
import com.anilibertytv.shared.model.FranchiseDto
import com.anilibertytv.shared.model.FranchiseReleaseDto
import com.anilibertytv.shared.model.MemberDto
import com.anilibertytv.shared.model.NameDto
import com.anilibertytv.shared.model.PublishDayDto
import com.anilibertytv.shared.model.ScheduleItemDto
import com.anilibertytv.shared.model.ValueDto
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Случайный пульт с помехами: несколько быстрых ↓ на главной — и карточка в фокусе осталась за краем экрана:
 * фокус ушёл на ряд, до которого список ещё не доехал. На каждом длинном экране жмём ↓ и ↑ быстрее, чем
 * он прокручивается, и ждём: карточка в фокусе видна целиком.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "ru-w960dp-h540dp-land-television-xhdpi")
class FastPressesTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private fun fast(key: Key, times: Int, every: Long) = repeat(times) {
        compose.onRoot().performKeyInput { pressKey(key, 10) }
        compose.mainClock.advanceTimeBy(every)
    }

    private fun focusTop(): String {
        val node = compose.onNode(isFocused()).fetchSemanticsNode()
        val c = node.config
        val name = (c.getOrNull(SemanticsProperties.ContentDescription).orEmpty() + c.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text }).joinToString(" ").take(30)
        val r = node.boundsInRoot
        return "«$name» ${r.top.toInt()}..${r.bottom.toInt()} из ${node.size.height}"
    }

    private fun wholeOnScreen(): Boolean {
        val node = compose.onNode(isFocused()).fetchSemanticsNode()
        return node.boundsInRoot.height >= node.size.height - 4
    }

    /** [deep] — самая длинная очередь ↓; [before] — нажатия до проверки (другая вкладка). */
    private fun check(deep: Int, before: List<Key> = emptyList(), content: @Composable () -> Unit) {
        compose.setContent { AniLibertyTheme(content = content) }
        compose.waitForIdle()
        before.forEach { k -> compose.onRoot().performKeyInput { pressKey(k) }; compose.waitForIdle() }
        compose.mainClock.advanceTimeBy(2_000)
        compose.mainClock.autoAdvance = false
        val bad = mutableListOf<String>()
        val places = mutableSetOf<String>()
        for (every in listOf(0L, 48L, 96L, 144L)) for (n in 2..deep) {
            fast(Key.DirectionUp, deep + 3, 400)
            compose.mainClock.advanceTimeBy(1_500)
            fast(Key.DirectionDown, n, every)
            compose.mainClock.advanceTimeBy(2_000)
            places += focusTop()
            if (!wholeOnScreen()) bad += "↓×$n через $every мс: ${focusTop()}"
            fast(Key.DirectionUp, n - 1, every)
            compose.mainClock.advanceTimeBy(2_000)
            if (!wholeOnScreen()) bad += "↓×$n ↑×${n - 1} через $every мс: ${focusTop()}"
        }
        assertTrue(bad.joinToString("\n"), bad.isEmpty())
        assertTrue("фокус не идёт вниз: $places", places.size >= deep - 2)
    }

    @Test fun home() = check(6) { HomeContent(UiState.Content(Samples.homeAll), emptyList(), false, {}) }

    /** Быстрые → и ← в ряду: карточка в фокусе снова на своём месте, а не наполовину за левым краем. */
    @Test fun rowFollowsQuickReturn() {
        compose.setContent { AniLibertyTheme { AppScaffold(RailItem.Home, {}) { HomeContent(UiState.Content(Samples.homeAll), emptyList(), false, {}) } } }
        compose.waitForIdle()
        compose.mainClock.autoAdvance = false
        fun left() = compose.onNode(isFocused()).fetchSemanticsNode().positionInRoot.x.toInt()
        val bad = mutableListOf<String>()
        for (row in 1..7) {
            fast(Key.DirectionDown, 1, 1_500)
            for (steps in 1..3) for (a in 0L..240L step 16) for (b in listOf(16L, 80L, 160L)) {
                val from = left()
                fast(Key.DirectionRight, steps, a)
                fast(Key.DirectionLeft, steps, b)
                compose.mainClock.advanceTimeBy(1_500)
                if (kotlin.math.abs(left() - from) > 4) bad += "ряд $row, →×$steps через $a, ← через $b: $from → ${left()} ${focusTop()}"
                if (left() != from) { fast(Key.DirectionRight, 1, 1_500); fast(Key.DirectionLeft, 1, 1_500) }
            }
        }
        assertTrue("${bad.size}\n" + bad.take(20).joinToString("\n"), bad.isEmpty())
    }

    /** Быстрые ↑ и ↓ в сетке: сетка возвращается к карточке, на которой фокус. */
    @Test fun gridFollowsQuickReturn() {
        val grid = (0 until 90).map { i -> Samples.others[i % Samples.others.size].copy(id = 1000 + i, alias = "h$i") }
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, 1.3f)) {
                AniLibertyTheme { AppScaffold(RailItem.Home, {}) { GenreContent("Драма", PagedState(grid, total = grid.size, loading = false), {}, {}, {}) } }
            }
        }
        compose.waitForIdle()
        compose.mainClock.autoAdvance = false
        val bad = mutableListOf<String>()
        fun check(what: String) {
            compose.mainClock.advanceTimeBy(2_000)
            val n = compose.onNode(isFocused()).fetchSemanticsNode()
            if (n.boundsInRoot.height < n.size.height - 4) bad += "$what: ${focusTop()}"
        }
        for (row in 1..8) {
            fast(Key.DirectionDown, 1, 1_500)
            for (a in 0L..240L step 16) for (b in listOf(16L, 80L, 160L)) {
                fast(Key.DirectionUp, 1, a); fast(Key.DirectionDown, 1, b); check("ряд $row, ↑ через $a, ↓ через $b")
                fast(Key.DirectionDown, 1, a); fast(Key.DirectionUp, 1, b); check("ряд $row, ↓ через $a, ↑ через $b")
            }
        }
        assertTrue("${bad.size}\n" + bad.take(20).joinToString("\n"), bad.isEmpty())
    }

    @Test fun release() {
        val members = listOf("voicing" to "Озвучка" to 5, "timing" to "Работа со звуком" to 1, "translating" to "Перевод" to 2)
            .flatMap { (role, n) -> (1..n).map { MemberDto("${role.first}:$it", ValueDto(role.first, role.second), "${role.second} $it") } }
        val franchise = FranchiseDto(
            id = "f1", name = "Ночь дурака", totalReleases = 3,
            releases = (listOf(Samples.release) + Samples.others.take(2)).mapIndexed { i, r -> FranchiseReleaseDto(sortOrder = i, releaseId = r.id, release = r) },
        )
        val data = Samples.releaseData.copy(release = Samples.release.copy(members = members), franchise = franchise, similar = Samples.others.drop(2))
        check(10) { AppScaffold(RailItem.Home, {}) { ReleaseContent(UiState.Content(data), Samples.timecodes, {}) } }
    }

    @Test fun genre() {
        val all = (0 until 150).map { i -> Samples.others[i % Samples.others.size].copy(id = 1000 + i, alias = "h$i", name = NameDto("Аниме $i")) }
        check(8) { AppScaffold(RailItem.Genres, {}) { GenreContent("Драма", PagedState(all, total = 150, loading = false), {}, {}, {}) } }
    }

    @Test fun franchises() {
        val all = (0 until 60).map { FranchiseDto(id = "f$it", name = "Франшиза $it", totalReleases = 2) }
        check(8, listOf(Key.DirectionRight)) { AppScaffold(RailItem.Genres, {}) { GenresContent(UiState.Empty, UiState.Content(all), {}, {}, {}) } }
    }

    @Test fun schedule() {
        val week = groupByDay((0 until 40).map { i -> ScheduleItemDto(release = Samples.others[i % Samples.others.size].copy(id = 900 + i, publishDay = PublishDayDto(2, ""), episodesTotal = 24), nextEpisodeNumber = 11) })
        check(6) { AppScaffold(RailItem.Schedule, {}) { ScheduleContent(UiState.Content(week), today = 2, onOpen = {}, onRetry = {}) } }
    }

    @Test fun episodes() {
        val r = Samples.release.copy(episodes = (1..60).map { Samples.episodes[0].copy(id = "m$it", name = null, ordinal = it.toDouble(), sortOrder = it) }, episodesTotal = 60)
        check(8) { AppScaffold(RailItem.Home, {}) { EpisodesContent(UiState.Content(r), emptyMap(), {}, {}, {}, {}) } }
    }

    /** Разделы слева и сами настройки справа. */
    @Test fun settings() = check(9) {
        AppScaffold(RailItem.Settings, {}) { SettingsContent(UpdateState.UpToDate(0), UpdateSettings(), true, UpdateActions(), {}, {}, {}) }
    }

    /** Вернулись с аниме к нижнему ряду: сверху — описание карточки в фокусе, а не слайд. */
    @Test fun returnShowsCardInfo() {
        val shown = mutableStateOf(true)
        compose.setContent {
            val holder = rememberSaveableStateHolder()
            AniLibertyTheme {
                if (shown.value) holder.SaveableStateProvider("home") { HomeContent(UiState.Content(Samples.homeAll), emptyList(), false, {}) }
            }
        }
        compose.waitForIdle()
        repeat(3) { compose.onRoot().performKeyInput { pressKey(Key.DirectionDown) }; compose.waitForIdle() }
        compose.mainClock.advanceTimeBy(1_000)
        val card = focusTop()
        assertTrue("описание ролика", overline("ВИДЕО ANILIBERTY"))
        shown.value = false
        compose.waitForIdle()
        shown.value = true
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(1_000)
        compose.waitForIdle()
        assertEquals(card, focusTop())
        assertTrue("после возврата сверху слайд", overline("ВИДЕО ANILIBERTY"))
        assertTrue("после возврата сверху слайд", !overline("НОВЫЙ ЭПИЗОД"))
    }

    private fun overline(text: String) = compose.onAllNodes(hasText(text)).fetchSemanticsNodes().isNotEmpty()
}
