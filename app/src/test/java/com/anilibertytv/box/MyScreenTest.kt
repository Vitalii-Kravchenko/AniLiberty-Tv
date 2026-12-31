package com.anilibertytv.box

import com.anilibertytv.box.navigation.PageStart
import com.anilibertytv.box.navigation.LocalPageStart
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.unit.Density
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.anilibertytv.box.core.database.ReleaseSeen
import com.anilibertytv.box.core.designsystem.AniLibertyTheme
import com.anilibertytv.box.core.util.PagedState
import com.anilibertytv.box.feature.my.MyActions
import com.anilibertytv.box.feature.my.MyContent
import com.anilibertytv.box.feature.my.MyPage
import com.anilibertytv.box.feature.my.MyTab
import com.anilibertytv.box.feature.my.MyViewModel.Companion.toMy
import com.anilibertytv.box.navigation.AppScaffold
import com.anilibertytv.box.navigation.RailItem
import com.anilibertytv.box.core.util.UiState
import com.anilibertytv.shared.account.FavoriteFilter
import com.anilibertytv.shared.account.FavoriteRefs
import com.anilibertytv.shared.account.FavoriteSort
import com.anilibertytv.shared.model.AgeRatingDto
import com.anilibertytv.shared.model.GenreDto
import com.anilibertytv.shared.model.ValueDto
import com.anilibertytv.shared.account.HistoryEpisodeDto
import com.anilibertytv.shared.account.HistoryItemDto
import com.anilibertytv.shared.model.EpisodeDto
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** «Моё»: вкладки, «Эпизод 4 из 12», «НОВАЯ СЕРИЯ», история, гость (этап 3, макет 20). */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "ru-w960dp-h540dp-land-television-xhdpi")
class MyScreenTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private fun shot(name: String) = captureScreen("build/outputs/roborazzi/$name.png")

    private val counts = mapOf(MyTab.Favorites to 18, MyTab.Watching to 7, MyTab.Planned to 23, MyTab.Watched to 64, MyTab.Postponed to 3, MyTab.Abandoned to 1)

    private val day = 86_400_000L
    private val now = System.currentTimeMillis()

    /** Вышла 12-я серия, смотрели до 9-й, позавчера: «НОВАЯ СЕРИЯ». */
    private val releases = (listOf(Samples.release) + Samples.others).mapIndexed { i, r ->
        val fresh = java.time.Instant.ofEpochMilli(now - day).toString()
        val rel = r.copy(episodesTotal = 12, freshAt = fresh, latestEpisode = EpisodeDto(id = "l$i", ordinal = 12.0))
        val seen = when (i % 3) {
            0 -> ReleaseSeen(rel.id, 9.0, 8, now - 2 * day)
            1 -> ReleaseSeen(rel.id, 12.0, 12, now)
            else -> null
        }
        rel.toMy(seen, flagNew = true)
    }

    private fun my(
        page: MyPage,
        signedIn: Boolean? = true,
        fontScale: Float = 1f,
        offline: Boolean = false,
        filter: FavoriteFilter = FavoriteFilter(),
        refs: UiState<FavoriteRefs>? = null,
        actions: MyActions = MyActions(),
    ) {
        compose.setContent {
            val d = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(d.density, fontScale)) {
                AniLibertyTheme {
                    AppScaffold(RailItem.My, {}) { MyContent(signedIn, page, counts, FavoriteSort.FreshDesc, null, actions, offline, filter = filter, refs = refs) }
                }
            }
        }
        compose.waitForIdle()
    }

    private val watching = MyPage(MyTab.Watching, releases = PagedState(releases, total = releases.size, loading = false, end = true))

    @Test fun newEpisodeRule() {
        assertTrue(releases[0].newEpisode)
        assertEquals(9, releases[0].lastNumber)
        assertEquals(8f / 12, releases[0].progress!!, 0.001f)
        // досмотрели последнюю — не новая; ничего не смотрели — не новая
        assertFalse(releases[1].newEpisode)
        assertFalse(releases[2].newEpisode)
        // серия вышла раньше, чем смотрели: зритель просто отстаёт
        val old = Samples.release.copy(freshAt = java.time.Instant.ofEpochMilli(now - 5 * day).toString(), latestEpisode = EpisodeDto(id = "x", ordinal = 12.0))
        assertFalse(old.toMy(ReleaseSeen(1, 9.0, 9, now - day), flagNew = true).newEpisode)
        // в «Запланировано» бейджа нет
        assertFalse(releases[0].release.toMy(ReleaseSeen(1, 9.0, 8, now - 2 * day), flagNew = false).newEpisode)
    }

    @Test fun watchingTab() {
        my(watching)
        assertTrue(compose.onAllNodes(hasText("Эпизод 9 из 12")).fetchSemanticsNodes().isNotEmpty())
        compose.onAllNodes(hasText("НОВАЯ", substring = true)).fetchSemanticsNodes().let { assertTrue(it.isNotEmpty()) }
        shot("my-watching")
    }

    /**
     * «Моё» из бокового меню: открыта та вкладка, что и была, фокус на ней. С «Загружено» он вставал
     * на «Избранное», и через миг вместо скачанного открывалось оно.
     */
    @Test fun railKeepsTab() {
        var tab by mutableStateOf(MyTab.Downloads)
        var shown by mutableStateOf(true)
        val pageStart = PageStart()
        val calls = mutableListOf<MyTab>()
        compose.setContent {
            val holder = rememberSaveableStateHolder()
            AniLibertyTheme {
                CompositionLocalProvider(LocalPageStart provides pageStart) {
                    AppScaffold(RailItem.My, {}) {
                        if (shown) holder.SaveableStateProvider("my") {
                            MyContent(true, watching.copy(tab = tab), counts, FavoriteSort.FreshDesc, null, MyActions(select = { calls += it }), downloads = { _, _ -> })
                        }
                    }
                }
            }
        }
        for (t in listOf(MyTab.Downloads, MyTab.History, MyTab.Watching, MyTab.Favorites)) {
            compose.runOnUiThread { shown = false }
            compose.waitForIdle()
            calls.clear()
            compose.runOnUiThread { pageStart.request(RailItem.My); tab = t; shown = true }
            compose.waitForIdle()
            compose.mainClock.advanceTimeBy(1000)
            compose.waitForIdle()
            val name = mapOf(MyTab.Downloads to "Загружено", MyTab.History to "История", MyTab.Watching to "Смотрю", MyTab.Favorites to "Избранное").getValue(t)
            compose.onNode(isFocused()).assertTextContains(name)
            assertTrue("$t → $calls", calls.all { it == t })
        }
    }

    /** Без сети — сохранённая первая страница, плашка в строке заголовка рядом с сортировкой (§6.4). */
    /** Фокус на «Фильтры», сеть пропала, кнопка скрылась: фокус — на вкладке, а не потерян и не в меню. */
    @Test fun filtersButtonHidesWithFocus() {
        var offline by mutableStateOf(false)
        compose.setContent {
            AniLibertyTheme {
                AppScaffold(RailItem.My, {}) { MyContent(true, watching.copy(tab = MyTab.Favorites), counts, FavoriteSort.FreshDesc, null, MyActions(), offline) }
            }
        }
        compose.waitForIdle()
        compose.onNodeWithText("Фильтры").requestFocus()
        compose.waitForIdle()
        offline = true
        compose.mainClock.advanceTimeBy(1_000)
        compose.waitForIdle()
        compose.onNode(isFocused()).assertTextContains("Избранное", substring = true)
    }

    @Test fun offlineFavorites() { my(watching.copy(tab = MyTab.Favorites), offline = true); shot("my-offline") }

    @Config(qualifiers = "ru-w960dp-h540dp-land-television-tvdpi")
    @Test fun offlineFavorites720pFont130() { my(watching.copy(tab = MyTab.Favorites), fontScale = 1.3f, offline = true); shot("my-offline-720p-font130") }

    @Test fun watchingFont130() { my(watching, fontScale = 1.3f); shot("my-watching-font130") }

    @Config(qualifiers = "ru-w960dp-h540dp-land-television-tvdpi")
    @Test fun watching720p() { my(watching); shot("my-watching-720p") }

    @Config(qualifiers = "ru-w1260dp-h540dp-land-television-xhdpi")
    @Test fun watching21x9() { my(watching); shot("my-watching-21x9") }

    @Test fun favoritesSortSheet() {
        my(watching.copy(tab = MyTab.Favorites))
        compose.onNode(hasText("Обновлены недавно") and hasClickAction()).requestFocus()
        compose.waitForIdle()
        compose.onAllNodes(isRoot()).onLast().performKeyInput { pressKey(Key.DirectionCenter) }
        compose.waitForIdle()
        compose.onNode(hasText("Сортировка избранного")).assertExists()
        compose.onNode(hasText("Год: сначала старые")).assertExists()
        shot("my-favorites-sort")
    }

    /** Значения фильтров из избранного (как отвечает сервер, §4.10). */
    private val refs = FavoriteRefs(
        genres = listOf("Боевик", "Драма", "Комедия", "Мистика", "Повседневность", "Психологическое", "Романтика", "Сэйнэн", "Фантастика", "Фэнтези")
            .mapIndexed { i, n -> GenreDto(i + 1, n) },
        types = listOf(ValueDto("TV", "ТВ"), ValueDto("MOVIE", "Фильм"), ValueDto("ONA", "ONA")),
        years = (2026 downTo 2016).toList(),
        ageRatings = listOf(AgeRatingDto("R6_PLUS", "6+"), AgeRatingDto("R12_PLUS", "12+"), AgeRatingDto("R16_PLUS", "16+"), AgeRatingDto("R18_PLUS", "18+")),
    )

    /** Как с пульта: фокус на кнопку и OK. */
    private fun ok(m: androidx.compose.ui.test.SemanticsMatcher) {
        compose.onNode(m).requestFocus()
        compose.waitForIdle()
        compose.onAllNodes(isRoot()).onLast().performKeyInput { pressKey(Key.DirectionCenter) }
        compose.waitForIdle()
    }

    private fun openFilters() {
        compose.onNode(hasText("Фильтры") and hasClickAction()).requestFocus()
        compose.waitForIdle()
        compose.onAllNodes(isRoot()).onLast().performKeyInput { pressKey(Key.DirectionCenter) }
        compose.waitForIdle()
    }

    /** «Фильтры» открывают панель; выбор применяется одним разом по «Готово». */
    @Test fun favoritesFilters() {
        var applied: FavoriteFilter? = null
        var refsAsked = 0
        my(
            watching.copy(tab = MyTab.Favorites), filter = FavoriteFilter(genres = setOf(2)), refs = UiState.Content(refs),
            actions = MyActions(setFilter = { applied = it }, loadRefs = { refsAsked++ }),
        )
        // на кнопке — сколько значений выбрано
        compose.onNode(hasText("1") and hasClickAction() and hasText("Фильтры", substring = true)).assertExists()
        openFilters()
        assertEquals(1, refsAsked)
        compose.onNode(hasText("Фильтры избранного")).assertExists()
        shot("my-favorites-filters")
        ok(hasText("Фильм") and hasClickAction())
        ok(hasText("2024") and hasClickAction())
        compose.waitForIdle()
        assertEquals(null, applied)
        ok(hasText("Готово") and hasClickAction())
        compose.waitForIdle()
        assertEquals(FavoriteFilter(genres = setOf(2), types = setOf("MOVIE"), years = setOf(2024)), applied)
    }

    @Config(qualifiers = "ru-w960dp-h540dp-land-television-tvdpi")
    @Test fun favoritesFilters720pFont130() {
        my(watching.copy(tab = MyTab.Favorites), fontScale = 1.3f, filter = FavoriteFilter(genres = setOf(2), years = setOf(2025, 2026)), refs = UiState.Content(refs))
        shot("my-favorites-header-720p-font130")
        openFilters()
        shot("my-favorites-filters-720p-font130")
    }

    @Test fun favoritesFiltersError() {
        var force: Boolean? = null
        my(watching.copy(tab = MyTab.Favorites), refs = UiState.Error("timeout"), actions = MyActions(loadRefs = { force = it }))
        openFilters()
        assertEquals(false, force)
        compose.onNode(hasText("Не удалось загрузить фильтры", substring = true)).assertExists()
        ok(hasText("Повторить") and hasClickAction())
        assertEquals(true, force)
    }

    /** Ничего не подошло под фильтры — подсказка и «Сбросить фильтры», а не «В избранном пусто». */
    @Test fun favoritesFilteredEmpty() {
        var applied: FavoriteFilter? = null
        my(
            MyPage(MyTab.Favorites, releases = PagedState(emptyList(), total = 0, loading = false, end = true)),
            filter = FavoriteFilter(genres = setOf(1, 2)), actions = MyActions(setFilter = { applied = it }),
        )
        compose.onNode(hasText("Ничего не нашлось", substring = true)).assertExists()
        compose.onNode(hasText("В избранном пока пусто", substring = true)).assertDoesNotExist()
        shot("my-favorites-filtered-empty")
        ok(hasText("Сбросить фильтры") and hasClickAction())
        assertEquals(FavoriteFilter(), applied)
    }

    /** Кнопка сброса исчезла вместе с фильтрами — фокус на вкладке, боковое меню не раскрывается. */
    @Test fun resetKeepsFocus() {
        val filter = androidx.compose.runtime.mutableStateOf(FavoriteFilter(genres = setOf(1)))
        compose.setContent {
            val page = if (filter.value.isEmpty) watching.copy(tab = MyTab.Favorites) else MyPage(MyTab.Favorites, releases = PagedState(emptyList(), total = 0, loading = false, end = true))
            AniLibertyTheme {
                AppScaffold(RailItem.My, {}) {
                    MyContent(true, page, counts, FavoriteSort.FreshDesc, null, MyActions(setFilter = { filter.value = it }), false, filter = filter.value, refs = null)
                }
            }
        }
        compose.waitForIdle()
        ok(hasText("Сбросить фильтры") and hasClickAction())
        compose.mainClock.advanceTimeBy(1_500)
        compose.waitForIdle()
        assertEquals(FavoriteFilter(), filter.value)
        compose.onNode(androidx.compose.ui.test.isFocused() and hasText("Избранное", substring = true)).assertExists()
        compose.onNode(hasText("Расписание")).assertDoesNotExist()
    }

    @Test fun historyTab() {
        val items = releases.take(6).mapIndexed { i, m ->
            HistoryItemDto(
                id = i.toLong(), time = 312.0 + i * 100, isWatched = i % 2 == 0, episodeId = "e$i",
                episode = HistoryEpisodeDto("e$i", ordinal = (i + 1).toDouble(), duration = 1420, releaseId = m.release.id, release = m.release),
            )
        }
        my(MyPage(MyTab.History, history = PagedState(items, total = items.size, loading = false, end = true)))
        // досмотренный — «Эпизод N»; недосмотренный — с временем остановки, в узкой колонке коротко
        assertTrue(compose.onAllNodes(hasText("Эпизод 1", substring = true)).fetchSemanticsNodes().isNotEmpty())
        assertTrue("нет времени остановки", compose.onAllNodes(hasText("Э2 · 6:52")).fetchSemanticsNodes().isNotEmpty())
        shot("my-history")
    }

    @Test fun emptyTab() {
        my(MyPage(MyTab.Postponed, releases = PagedState(emptyList(), total = 0, loading = false, end = true)))
        compose.onNode(hasText("В этой коллекции пока пусто", substring = true)).assertExists()
        shot("my-empty")
    }

    @Test fun guest() {
        my(MyPage(MyTab.Favorites), signedIn = false)
        compose.onNode(hasText("Войти") and hasClickAction()).assertExists()
        shot("my-guest")
    }
}
