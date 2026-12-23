package com.anilibertytv.box

import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.unit.Density
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.anilibertytv.box.core.designsystem.AniLibertyTheme
import com.anilibertytv.box.core.util.PagedState
import com.anilibertytv.box.core.util.UiState
import com.anilibertytv.box.feature.common.EpisodeMenuActions
import com.anilibertytv.box.feature.episodes.EpisodesContent
import com.anilibertytv.box.feature.genres.FranchiseContent
import com.anilibertytv.box.feature.genres.GenreContent
import com.anilibertytv.box.feature.genres.GenresContent
import com.anilibertytv.box.navigation.AppScaffold
import com.anilibertytv.box.navigation.PlayerRoute
import com.anilibertytv.box.navigation.RailItem
import com.anilibertytv.shared.model.EpisodeDto
import com.anilibertytv.shared.model.FranchiseDto
import com.anilibertytv.shared.model.FranchiseReleaseDto
import com.anilibertytv.shared.model.GenreDto
import com.anilibertytv.shared.model.ReleaseDto
import com.anilibertytv.shared.progress.LocalTimecode
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Все эпизоды (§4.5), жанры, жанр и франшиза (§4.11). */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "ru-w960dp-h540dp-land-television-xhdpi")
class BrowseScreensTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val genres = listOf(
        "Боевые искусства" to 23, "Вампиры" to 31, "Гарем" to 48, "Демоны" to 102, "Детектив" to 64, "Дзёсей" to 12,
        "Драма" to 512, "Игры" to 40, "Исекай" to 210, "Исторический" to 57, "Киберпанк" to 9, "Комедия" to 830,
        "Магия" to 300, "Махо-сёдзё" to 14, "Меха" to 66, "Мистика" to 150, "Музыка" to 33, "Повседневность" to 260,
        "Постапокалиптика" to 19, "Приключения" to 410,
    ).mapIndexed { i, (n, c) -> GenreDto(i + 1, n, totalReleases = c) }

    private val franchises = listOf(
        "7 семян", "Атака титанов", "Магическая битва", "Ван-Пис", "Клинок, рассекающий демонов", "Поднятие уровня в одиночку",
        "Провожающая в последний путь Фрирен", "Семья шпиона", "Дандадан",
    ).mapIndexed { i, n ->
        FranchiseDto(
            id = "f$i", name = n, nameEnglish = "Franchise $i", firstYear = 2013 + i, lastYear = 2013 + i + i % 4,
            totalEpisodes = 12 * (i + 1), totalReleases = i % 5 + 1, totalDuration = "${5 * (i + 1)} часов",
        )
    }

    private val franchise = franchises[1].copy(
        releases = Samples.others.take(5).mapIndexed { i, r ->
            FranchiseReleaseDto(sortOrder = i, releaseId = r.id, release = r.copy(episodesTotal = 12 + i * 13))
        },
        totalReleases = 5,
    )

    private fun focused(): String {
        val c = compose.onAllNodes(isFocused()).onLast().fetchSemanticsNode().config
        return (c.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text } + c.getOrNull(SemanticsProperties.ContentDescription).orEmpty()).joinToString(" ")
    }

    private fun setScreen(fontScale: Float, rail: RailItem, content: @androidx.compose.runtime.Composable () -> Unit) {
        compose.setContent {
            val d = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(d.density, fontScale)) {
                AniLibertyTheme { AppScaffold(rail, {}) { content() } }
            }
        }
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(400)
    }

    /** Нажать OK на элементе, как с пульта: у tv-Surface клик приходит только с клавиши. */
    private fun SemanticsNodeInteraction.press() {
        requestFocus()
        compose.waitForIdle()
        compose.onAllNodes(isRoot()).onLast().performKeyInput { pressKey(Key.DirectionCenter) }
        compose.waitForIdle()
    }

    private fun shot(name: String) = captureScreen("build/outputs/roborazzi/$name.png")

    // ——— все эпизоды ———

    private fun manyEpisodes(n: Int): ReleaseDto = Samples.release.copy(
        episodes = (1..n).map { EpisodeDto(id = "m$it", name = "Эпизод номер $it", ordinal = it.toDouble(), sortOrder = it, duration = 1_420) },
        episodesTotal = n + 4,
    )

    private fun showEpisodes(
        r: ReleaseDto = Samples.release,
        tc: Map<String, LocalTimecode> = Samples.timecodes,
        fontScale: Float = 1f,
        onPlay: (PlayerRoute) -> Unit = {},
        onMark: () -> Unit = {},
        menu: EpisodeMenuActions = EpisodeMenuActions(),
        signedIn: Boolean = true,
        offline: Boolean = false,
    ) = setScreen(fontScale, RailItem.Catalog) {
        EpisodesContent(UiState.Content(r), tc, onPlay, {}, onMark, {}, menu, signedIn, offline)
    }

    /** Долгое OK на эпизоде в фокусе — меню эпизода (§4.4, макет 09). */
    private fun longPress() {
        compose.onAllNodes(isRoot()).onLast().performKeyInput { pressKey(Key.DirectionCenter, 1_000) }
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(400)
    }

    @Test fun episodeMenu() {
        var watched: Pair<String, Boolean>? = null
        showEpisodes(menu = EpisodeMenuActions(setWatched = { ep, w -> watched = ep.id to w }))
        longPress()
        compose.onNode(hasText("Смотреть с начала")).assertExists()
        compose.onNode(hasText("Удалить из истории")).assertExists()
        compose.onNode(hasText("Прогресс синхронизируется", substring = true)).assertExists()
        assertEquals(true, focused().contains("Не просмотрено"))
        shot("episode-menu")
        compose.onAllNodes(isFocused()).onLast().press()
        assertEquals(Samples.episodes[0].id to false, watched)
        compose.onNode(hasText("Смотреть с начала")).assertDoesNotExist()
    }

    @Test fun episodeMenuFromStart() {
        var route: PlayerRoute? = null
        showEpisodes(onPlay = { route = it })
        longPress()
        compose.onNode(hasText("Смотреть с начала") and hasClickAction()).press()
        assertEquals(true, route?.fromBeginning)
        assertEquals(Samples.episodes[0].id, route?.episodeId)
    }

    @Test fun episodeMenuGuestReset() {
        var reset = false
        showEpisodes(tc = emptyMap(), signedIn = false, menu = EpisodeMenuActions(resetRelease = { reset = true }))
        longPress()
        compose.onNode(hasText("Удалить из истории")).assertDoesNotExist()
        compose.onNode(hasText("Прогресс синхронизируется", substring = true)).assertDoesNotExist()
        assertEquals(true, focused().contains("Отметить просмотренным"))
        compose.onNode(hasText("Сбросить прогресс") and hasClickAction()).press()
        compose.onNode(hasText("будут удалены на этом устройстве.", substring = true)).assertExists()
        shot("episode-menu-reset")
        compose.onNode(hasText("Сбросить") and hasClickAction()).press()
        assertEquals(true, reset)
    }

    @Test fun episodeMenuFont130() { showEpisodes(fontScale = 1.3f); longPress(); shot("episode-menu-font130") }

    @Config(qualifiers = "ru-w960dp-h540dp-land-television-tvdpi")
    @Test fun episodeMenu720p() { showEpisodes(); longPress(); shot("episode-menu-720p") }

    @Test fun episodesOffline() { showEpisodes(fontScale = 1.3f, offline = true); shot("episodes-offline-font130") }

    @Test fun episodes() {
        showEpisodes()
        assertEquals(true, focused().contains("Эпизод 1, Паучья лилия"))
        compose.onAllNodes(hasContentDescription("Ещё не вышел", substring = true)).onFirst().assertExists()
        shot("episodes")
    }

    @Test fun episodesFont130() { showEpisodes(fontScale = 1.3f); shot("episodes-font130") }

    @Config(qualifiers = "ru-w960dp-h540dp-land-television-tvdpi")
    @Test fun episodes720p() { showEpisodes(); shot("episodes-720p") }

    @Config(qualifiers = "ru-w1260dp-h540dp-land-television-xhdpi")
    @Test fun episodesWide() { showEpisodes(); shot("episodes-21x9") }

    @Test fun episodesRanges() {
        showEpisodes(manyEpisodes(120), emptyMap())
        compose.onNode(hasText("51–100")).assertExists()
        compose.onNode(hasText("101–124")).assertExists()
        compose.onNode(hasText("51–100")).press()
        compose.waitForIdle()
        compose.onAllNodes(hasContentDescription("Эпизод 51, ", substring = true)).onFirst().assertExists()
        shot("episodes-ranges")
    }

    @Test fun episodesSortAndPlay() {
        var played: PlayerRoute? = null
        showEpisodes(onPlay = { played = it })
        compose.onNode(hasText("Сначала первые")).press()
        compose.waitForIdle()
        compose.onNode(hasText("Сначала новые")).assertExists()
        compose.onAllNodes(hasContentDescription("Эпизод 6", substring = true)).onFirst().press()
        assertEquals(PlayerRoute("fool-night", "ep6"), played)
    }

    @Test fun markAllToggles() {
        var marked = 0
        var tc by mutableStateOf(Samples.timecodes)
        compose.setContent {
            AniLibertyTheme {
                AppScaffold(RailItem.Catalog, {}) {
                    EpisodesContent(UiState.Content(Samples.release), tc, {}, {}, { marked++ }, { tc = emptyMap() })
                }
            }
        }
        compose.waitForIdle()
        compose.onNode(hasText("Отметить все просмотренными")).press()
        assertEquals(1, marked)
        tc = Samples.release.episodes.associate { ep ->
            ep.id to Samples.timecodes.values.first().copy(episodeId = ep.id, watched = true)
        }
        compose.waitForIdle()
        compose.onNode(hasText("Снять отметки")).press()
        compose.waitForIdle()
        compose.onNode(hasText("Отметить все просмотренными")).assertExists()
    }

    // ——— жанры и франшизы ———

    private fun showGenres(fontScale: Float = 1f) = setScreen(fontScale, RailItem.Genres) {
        GenresContent(UiState.Content(genres), UiState.Content(franchises), {}, {}, {})
    }

    @Test fun genresScreen() {
        showGenres()
        assertEquals(true, focused().startsWith("Жанры"))
        compose.onNode(hasContentDescription("Драма, 512 релизов")).assertExists()
        shot("genres")
    }

    @Test fun genresFont130() { showGenres(1.3f); shot("genres-font130") }

    @Config(qualifiers = "ru-w960dp-h540dp-land-television-tvdpi")
    @Test fun genres720p() { showGenres(); shot("genres-720p") }

    @Config(qualifiers = "ru-w1260dp-h540dp-land-television-xhdpi")
    @Test fun genresWide() { showGenres(); shot("genres-21x9") }

    @Test fun franchisesTab() {
        showGenres()
        compose.onNode(hasText("Франшизы")).requestFocus()
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(400)
        compose.onAllNodes(hasContentDescription("Атака титанов", substring = true)).onFirst().assertExists()
        compose.onNode(hasContentDescription("Атака титанов, 2014–2015 · 2 части")).assertExists()
        shot("genres-franchises")
    }

    @Test fun genre() {
        setScreen(1f, RailItem.Genres) {
            GenreContent("Драма", PagedState(Samples.others + Samples.others.map { it.copy(id = it.id + 100) }, total = 512, loading = false), {}, {}, {})
        }
        compose.onNode(hasText("512 релизов")).assertExists()
        assertEquals(true, focused().contains(Samples.others.first().name.main))
        shot("genre")
    }

    @Test fun franchiseScreen() {
        setScreen(1f, RailItem.Genres) { FranchiseContent(UiState.Content(franchise), {}, {}) }
        compose.onNode(hasText("2014–2015 · 5 частей · 24 эпизода · 10 часов")).assertExists()
        shot("franchise")
    }

    @Test fun franchiseFont130() {
        setScreen(1.3f, RailItem.Genres) { FranchiseContent(UiState.Content(franchise), {}, {}) }
        shot("franchise-font130")
    }
}
