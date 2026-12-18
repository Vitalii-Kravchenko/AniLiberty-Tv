package com.anilibertytv.box

import androidx.activity.ComponentActivity
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.anilibertytv.box.core.designsystem.AniLibertyTheme
import com.anilibertytv.box.core.util.UiState
import com.anilibertytv.box.feature.home.HomeContent
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Жалоба с приставки: ряды «Новые эпизоды» и «Рекомендуемые» начинались с 5-й–6-й карточки —
 * фокус из кнопки справа («Войти») уходил на карточку под ней. Вход в ряд — с первой карточки,
 * возврат в ряд — туда, где был фокус (§4.2).
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "ru-w960dp-h540dp-land-television-xhdpi")
class HomeRowsTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private fun press(key: Key, times: Int = 1) = repeat(times) { compose.onRoot().performKeyInput { pressKey(key) }; compose.waitForIdle() }

    /** Текст карточки в фокусе. */
    private fun focused(): String {
        val c = compose.onNode(isFocused()).fetchSemanticsNode().config
        return (c.getOrNull(SemanticsProperties.ContentDescription).orEmpty() + c.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text }).joinToString(" ")
    }

    @Test fun rowsStartFromFirstCard() {
        compose.setContent { AniLibertyTheme { HomeContent(UiState.Content(Samples.home), emptyList(), true, {}) } }
        compose.waitForIdle()
        assertEquals("Смотреть", focused())
        press(Key.DirectionDown)
        assert(focused().startsWith("Войти")) { focused() }
        // «Войти» справа, но ряд начинается с первой карточки
        press(Key.DirectionDown)
        assert(focused().startsWith(Samples.home.latest[0].name.main)) { focused() }
        press(Key.DirectionDown)
        assert(focused().startsWith(Samples.home.today[0].release.name.main)) { focused() }
        press(Key.DirectionDown)
        assert(focused().startsWith(Samples.home.recommended[0].name.main)) { focused() }
    }

    @Test fun returnToRowRestoresCard() {
        compose.setContent { AniLibertyTheme { HomeContent(UiState.Content(Samples.home), emptyList(), false, {}) } }
        compose.waitForIdle()
        press(Key.DirectionDown)
        assert(focused().startsWith(Samples.home.latest[0].name.main)) { focused() }
        press(Key.DirectionRight, 3)
        assert(focused().startsWith(Samples.home.latest[3].name.main)) { focused() }
        // вниз — следующий ряд с первой карточки; вверх — та же карточка, где были
        press(Key.DirectionDown)
        assert(focused().startsWith(Samples.home.today[0].release.name.main)) { focused() }
        press(Key.DirectionUp)
        assert(focused().startsWith(Samples.home.latest[3].name.main)) { focused() }
    }

    /** Ряд перестроился (новые данные), а вернулись в него ↑: фокус на том же аниме, а не на том же номере. */
    @Test fun returnToReorderedRowKeepsSameRelease() {
        val state = androidx.compose.runtime.mutableStateOf(Samples.home)
        compose.setContent { AniLibertyTheme { HomeContent(UiState.Content(state.value), emptyList(), false, {}) } }
        compose.waitForIdle()
        press(Key.DirectionDown)
        press(Key.DirectionRight, 2)
        val name = Samples.home.latest[2].name.main
        assert(focused().startsWith(name)) { focused() }
        press(Key.DirectionDown)
        // карточка из конца ряда переехала в начало: остальные сдвинулись на одну вправо
        val l = Samples.home.latest
        state.value = Samples.home.copy(latest = listOf(l.last()) + l.dropLast(1))
        compose.waitForIdle()
        press(Key.DirectionUp)
        assert(focused().startsWith(name)) { "вернулись не на «$name»: ${focused()}" }
    }

    /** Жалоба с приставки: черточки слайдов hero просвечивали сквозь описание, когда фокус в рядах. */
    @Test fun heroActionsHiddenUnderText() {
        compose.setContent { AniLibertyTheme { HomeContent(UiState.Content(Samples.home), emptyList(), false, {}) } }
        compose.waitForIdle()
        press(Key.DirectionDown)
        compose.mainClock.advanceTimeBy(1000)
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/home-rows-under-text.png")
    }

    /** Ряды этапа 2 (макет 04): «Видео AniLiberty» с «АНОНС» и «Осень 2026 · онгоинги». */
    private fun stageTwoRows(name: String, fontScale: Float = 1f) {
        compose.setContent {
            val d = androidx.compose.ui.platform.LocalDensity.current
            androidx.compose.runtime.CompositionLocalProvider(androidx.compose.ui.platform.LocalDensity provides androidx.compose.ui.unit.Density(d.density, fontScale)) {
                AniLibertyTheme {
                    com.anilibertytv.box.navigation.AppScaffold(com.anilibertytv.box.navigation.RailItem.Home, {}) {
                        HomeContent(UiState.Content(Samples.homeFull), emptyList(), false, {})
                    }
                }
            }
        }
        compose.waitForIdle()
        press(Key.DirectionDown, 3)
        assert(focused().startsWith("Как АниЛибрия")) { focused() }
        compose.mainClock.advanceTimeBy(1000)
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/$name.png")
        press(Key.DirectionDown)
        assert(focused().startsWith(Samples.homeFull.season[0].name.main)) { focused() }
    }

    @Test fun videosAndSeason() {
        stageTwoRows("home-videos")
        compose.onNode(androidx.compose.ui.test.hasText("Осень 2026 · онгоинги")).assertExists()
    }

    @Test fun videosAndSeasonFont130() = stageTwoRows("home-videos-font130", 1.3f)

    @Config(qualifiers = "ru-w960dp-h540dp-land-television-tvdpi")
    @Test fun videosAndSeason720p() = stageTwoRows("home-videos-720p")

    /** «Вышли новые серии» (макет 04): зелёный бейдж, после «Сегодня в расписании». */
    private fun newEpisodesRow(name: String, fontScale: Float = 1f) {
        compose.setContent {
            val d = androidx.compose.ui.platform.LocalDensity.current
            androidx.compose.runtime.CompositionLocalProvider(androidx.compose.ui.platform.LocalDensity provides androidx.compose.ui.unit.Density(d.density, fontScale)) {
                AniLibertyTheme {
                    com.anilibertytv.box.navigation.AppScaffold(com.anilibertytv.box.navigation.RailItem.Home, {}) {
                        HomeContent(UiState.Content(Samples.homeFull), emptyList(), false, {}, deviceOnly = false, newEpisodes = Samples.others.take(5))
                    }
                }
            }
        }
        compose.waitForIdle()
        press(Key.DirectionDown, 3)
        assert(focused().startsWith(Samples.others[0].name.main)) { focused() }
        compose.onNode(androidx.compose.ui.test.hasText("Вышли новые серии")).assertExists()
        compose.mainClock.advanceTimeBy(1000)
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/$name.png")
        press(Key.DirectionDown)
        assert(focused().startsWith("Как АниЛибрия")) { focused() }
    }

    @Test fun newEpisodes() = newEpisodesRow("home-new-episodes")

    @Test fun newEpisodesFont130() = newEpisodesRow("home-new-episodes-font130", 1.3f)

    @Config(qualifiers = "ru-w960dp-h540dp-land-television-tvdpi")
    @Test fun newEpisodes720p() = newEpisodesRow("home-new-episodes-720p")

    /** «Обновления в избранном», «Франшизы», «Жанры» (§4.3 п.7, 9, 10): вход в ряд, OK открывает. */
    private fun browseRows(name: String, fontScale: Float = 1f) {
        val opened = mutableListOf<String>()
        compose.setContent {
            val d = androidx.compose.ui.platform.LocalDensity.current
            androidx.compose.runtime.CompositionLocalProvider(androidx.compose.ui.platform.LocalDensity provides androidx.compose.ui.unit.Density(d.density, fontScale)) {
                AniLibertyTheme {
                    com.anilibertytv.box.navigation.AppScaffold(com.anilibertytv.box.navigation.RailItem.Home, {}) {
                        HomeContent(
                            UiState.Content(Samples.homeAll), emptyList(), false, {}, deviceOnly = false,
                            onOpenRelease = { opened += "release:$it" },
                            rows = listOf(com.anilibertytv.box.core.datastore.HomeRow.FavoriteUpdates, com.anilibertytv.box.core.datastore.HomeRow.Franchises, com.anilibertytv.box.core.datastore.HomeRow.Genres),
                            favoriteUpdates = Samples.others.take(6),
                            onOpenGenre = { opened += "genre:${it.id}" },
                            onOpenFranchise = { opened += "franchise:$it" },
                        )
                    }
                }
            }
        }
        compose.waitForIdle()
        compose.onNode(androidx.compose.ui.test.hasText("Обновления в избранном")).assertExists()
        press(Key.DirectionDown)
        assert(focused().startsWith(Samples.others[0].name.main)) { focused() }
        press(Key.DirectionCenter)
        press(Key.DirectionDown)
        assert(focused().contains("Дом теней")) { focused() }
        press(Key.DirectionRight)
        compose.mainClock.advanceTimeBy(1000)
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/$name-franchises.png")
        press(Key.DirectionCenter)
        press(Key.DirectionDown)
        assert(focused().startsWith("Магия")) { focused() }
        compose.mainClock.advanceTimeBy(1000)
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/$name-genres.png")
        press(Key.DirectionCenter)
        assertEquals(listOf("release:r0", "franchise:fr1", "genre:100"), opened)
    }

    @Test fun browseRows() = browseRows("home-browse")

    @Test fun browseRowsFont130() = browseRows("home-browse-font130", 1.3f)

    @Config(qualifiers = "ru-w960dp-h540dp-land-television-tvdpi")
    @Test fun browseRows720p() = browseRows("home-browse-720p")
}
