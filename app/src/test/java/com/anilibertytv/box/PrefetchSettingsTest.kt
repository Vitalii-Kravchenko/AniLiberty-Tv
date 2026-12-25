package com.anilibertytv.box

import com.anilibertytv.shared.player.Quality
import com.anilibertytv.box.feature.settings.DownloadQualityUi
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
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
import com.anilibertytv.box.core.designsystem.AniLibertyTheme
import com.anilibertytv.box.core.update.UpdateSettings
import com.anilibertytv.box.core.update.UpdateState
import com.anilibertytv.box.feature.settings.PrefetchItem
import com.anilibertytv.box.feature.settings.PrefetchUi
import com.anilibertytv.box.feature.settings.SettingsContent
import com.anilibertytv.box.feature.settings.SettingsSection
import com.anilibertytv.box.feature.settings.StorageActions
import com.anilibertytv.box.feature.settings.StorageState
import com.anilibertytv.box.feature.update.UpdateActions
import com.anilibertytv.box.navigation.AppScaffold
import com.anilibertytv.box.navigation.RailItem
import com.anilibertytv.shared.prefetch.PrefetchBlock
import com.anilibertytv.shared.prefetch.PrefetchCapacity
import com.anilibertytv.shared.prefetch.PrefetchMode
import com.anilibertytv.shared.storage.StorageMath.GB
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** «Память и кэш → Серии заранее» (§5.5, макеты 35–37). */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "ru-w960dp-h540dp-land-television-xhdpi")
class PrefetchSettingsTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private fun key(k: Key) {
        compose.onAllNodes(isRoot()).onLast().performKeyInput { pressKey(k) }
        compose.waitForIdle()
    }

    private fun shot(name: String) = captureScreen("build/outputs/roborazzi/$name.png")

    private val now = System.currentTimeMillis()
    private val day = 24 * 60 * 60_000L

    /** Как в макете 35: Xiaomi TV Box S, 32 ГБ, свободно 16,8, скачано 1,7. */
    private val box = StorageState(
        total = 32 * GB, free = 16_800_000_000L, cache = 300_000_000L, episodes = 1_700_000_000L, loaded = true,
        prefetch = PrefetchUi(
            limit = 3_500_000_000L, available = 15_300_000_000L, perEpisode = 700_000_000L, height = 1080, used = 1_700_000_000L,
            items = listOf(
                PrefetchItem(1, "Ночь дурака", null, listOf("5", "6"), 1080, 1_300_000_000L, now - 60_000),
                PrefetchItem(2, "Голубая шкатулка 2", null, listOf("3"), 720, 400_000_000L, now - day - 60_000, partial = 60),
            ),
        ),
    )

    private class Recorder : StorageActions {
        val calls = mutableListOf<String>()
        override fun load() { calls += "load" }
        override fun setPrefetchMode(m: PrefetchMode) { calls += "mode:$m" }
        override fun setPrefetchLimit(bytes: Long?) { calls += "limit:$bytes" }
        override fun removeAnime(id: Int) { calls += "remove:$id" }
        override fun clearEpisodes() { calls += "clear" }
        override fun setDownloadQuality(q: Quality?) { calls += "quality:$q" }
    }

    private fun show(state: StorageState, actions: StorageActions = Recorder(), fontScale: Float = 1f) {
        compose.setContent {
            val d = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(d.density, fontScale)) {
                AniLibertyTheme {
                    AppScaffold(RailItem.Settings, {}) {
                        SettingsContent(
                            UpdateState.Idle, UpdateSettings(), true, UpdateActions(), {}, {}, {},
                            initial = SettingsSection.Storage, storage = state, storageActions = actions,
                        )
                    }
                }
            }
        }
        compose.waitForIdle()
    }

    @Test fun storageWithEpisodes() {
        val a = Recorder()
        show(box, a)
        compose.onNode(hasText("Авто · 3,5 ГБ")).assertExists()
        compose.onNode(hasText("ЗАГРУЖЕНО · 1,7 ГБ ИЗ 3,5 ГБ")).assertExists()
        compose.onNode(hasText("эп. 5 и 6 · 1080p · смотрели сегодня")).assertExists()
        compose.onNode(hasText("эп. 3, загружено 60% · 720p · вчера · удалится через 2 дня")).assertExists()
        compose.onNode(hasText("Место под серии") ).requestFocus()
        compose.waitForIdle()
        shot("settings-storage-episodes")
        // OK на строке аниме удаляет его серии
        compose.onNode(hasText("Ночь дурака")).requestFocus()
        compose.waitForIdle()
        key(Key.DirectionCenter)
        assertEquals(listOf("load", "remove:1"), a.calls)
        shot("settings-storage-episodes-bottom")
    }

    /** «Качество загрузки»: по умолчанию — как в плеере, видно, какое это сейчас и сколько весит серия. */
    @Test fun downloadQuality() {
        val a = Recorder()
        show(box.copy(download = DownloadQualityUi(sizes = mapOf(Quality.P1080 to 900_000_000L, Quality.P720 to 450_000_000L, Quality.P480 to 225_000_000L))), a)
        compose.onNode(hasText("Качество загрузки") and hasText("Как в плеере · 1080p")).assertExists()
        compose.onNode(hasText("Качество загрузки") and hasClickAction()).requestFocus()
        compose.waitForIdle()
        shot("settings-storage-quality-row")
        key(Key.DirectionCenter)
        shot("settings-storage-quality")
        key(Key.DirectionDown); key(Key.DirectionDown); key(Key.DirectionCenter)
        assertEquals("quality:P720", a.calls.last())
    }

    @Test fun limitSheet() {
        val a = Recorder()
        show(box, a)
        compose.onNode(hasText("Место под серии") and hasClickAction()).requestFocus()
        compose.waitForIdle()
        key(Key.DirectionCenter)
        shot("settings-storage-limit")
        compose.onNode(hasText("≈ 2 аниме по 2 серии 1080p · меняется вместе со свободным местом")).assertExists()
        compose.onNode(hasText("максимум для этого устройства")).assertExists()
        compose.onNode(hasText("не хватит места: свободно 15,3 ГБ сверх запаса системы")).assertExists()
        shot("settings-storage-limit")
        // ✓ на «Авто»; вниз на 1 ГБ, вниз на 2 ГБ
        key(Key.DirectionDown)
        key(Key.DirectionDown)
        key(Key.DirectionCenter)
        assertEquals("limit:${2 * GB}", a.calls.last())
    }

    @Test fun modeSheet() {
        val a = Recorder()
        show(box, a)
        compose.onNode(hasText("Загружать заранее") and hasClickAction()).requestFocus()
        compose.waitForIdle()
        key(Key.DirectionCenter)
        key(Key.DirectionDown)
        key(Key.DirectionCenter)
        assertEquals("mode:Current", a.calls.last())
    }

    /** Макет 37: 8 ГБ, свободно 0,9 — функция выключена, видно, сколько не хватает. */
    @Test fun lowSpace() {
        val a = Recorder()
        show(
            StorageState(
                total = 8 * GB, free = 900_000_000L, cache = 200_000_000L, loaded = true,
                prefetch = PrefetchUi(perEpisode = 700_000_000L, capacity = PrefetchCapacity.Off(PrefetchBlock.NoSpace, 2_700_000_000L)),
            ),
            a,
        )
        compose.onNode(hasText("Серии заранее недоступны")).assertExists()
        compose.onNode(hasText("Недоступно")).assertExists()
        compose.onNode(hasText("Проверить снова")).requestFocus()
        compose.waitForIdle()
        shot("settings-storage-low")
        key(Key.DirectionCenter)
        assertEquals(listOf("load", "load"), a.calls)
    }

    @Config(qualifiers = "ru-w960dp-h540dp-land-television-tvdpi")
    @Test fun storage720pFont130() {
        show(box, fontScale = 1.3f)
        compose.onNode(hasText("Голубая шкатулка 2")).requestFocus()
        compose.waitForIdle()
        shot("settings-storage-episodes-720p-font130")
    }

    @Config(qualifiers = "ru-w960dp-h540dp-land-television-tvdpi")
    @Test fun lowSpace720pFont130() {
        show(
            StorageState(
                total = 8 * GB, free = 900_000_000L, cache = 200_000_000L, loaded = true,
                prefetch = PrefetchUi(perEpisode = 1_400_000_000L, capacity = PrefetchCapacity.Off(PrefetchBlock.NoSpace, 3_400_000_000L)),
            ),
            fontScale = 1.3f,
        )
        shot("settings-storage-low-720p-font130")
    }

    /** Как в приложении: удалённое пропадает из состояния чуть позже нажатия. */
    private class Live(start: StorageState) : StorageActions {
        val state = androidx.compose.runtime.mutableStateOf(start)
        var next: ((StorageState) -> StorageState)? = null
        override fun load() { next?.let { state.value = it(state.value) }; next = null }
        override fun removeAnime(id: Int) { next = { s -> s.copy(prefetch = s.prefetch.copy(items = s.prefetch.items.filter { it.id != id })) } }
        override fun clearEpisodes() { next = { s -> s.copy(prefetch = s.prefetch.copy(items = emptyList())) } }
    }

    private fun live(start: StorageState) = Live(start).also { a ->
        compose.setContent {
            AniLibertyTheme {
                AppScaffold(RailItem.Settings, {}) {
                    SettingsContent(
                        UpdateState.Idle, UpdateSettings(), true, UpdateActions(), {}, {}, {},
                        initial = SettingsSection.Storage, storage = a.state.value, storageActions = a,
                    )
                }
            }
        }
        compose.waitForIdle()
    }

    private fun focused(): String {
        val c = compose.onAllNodes(androidx.compose.ui.test.isFocused()).onLast().fetchSemanticsNode().config
        return c.getOrElse(androidx.compose.ui.semantics.SemanticsProperties.Text) { emptyList() }.joinToString(" ") { it.text }
    }

    /** Состояние обновилось; по кадрам смотрим, что фокус не уходит в разделы слева и в меню. */
    private fun reload(a: Live) {
        compose.mainClock.autoAdvance = false
        compose.runOnUiThread { a.load() }
        repeat(60) {
            compose.mainClock.advanceTimeByFrame()
            compose.onNode(hasText("Расписание")).assertDoesNotExist()
        }
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
    }

    /** Удалили серии аниме: фокус — на соседнем, а после последнего — на «Место под серии». */
    @Test fun removeKeepsFocusNearby() {
        val a = live(box)
        compose.onNode(hasText("Место под серии") and hasClickAction()).requestFocus()
        key(Key.DirectionDown)
        assertTrue(focused(), "Ночь дурака" in focused())
        key(Key.DirectionCenter)
        reload(a)
        assertTrue(focused(), "Голубая шкатулка 2" in focused())
        key(Key.DirectionCenter)
        reload(a)
        assertTrue(focused(), "Место под серии" in focused())
    }

    @Test fun clearAllKeepsFocusNearby() {
        val a = live(box)
        compose.onNode(hasText("Очистить всё")).requestFocus()
        compose.waitForIdle()
        key(Key.DirectionCenter)
        // вопрос «Удалить?»: подтверждение
        compose.onNode(hasText("Удалить") and hasClickAction()).requestFocus()
        compose.waitForIdle()
        key(Key.DirectionCenter)
        reload(a)
        assertTrue(focused(), "Картинки и данные" in focused())
    }

    /** Место нашлось: карточка «недоступны» исчезает, фокус — на «Загружать заранее» под ней. */
    @Test fun recheckKeepsFocus() {
        val a = live(
            StorageState(
                total = 8 * GB, free = 900_000_000L, cache = 200_000_000L, loaded = true,
                prefetch = PrefetchUi(perEpisode = 700_000_000L, capacity = PrefetchCapacity.Off(PrefetchBlock.NoSpace, 2_700_000_000L)),
            ),
        )
        compose.onNode(hasText("Проверить снова")).requestFocus()
        compose.waitForIdle()
        key(Key.DirectionCenter)
        assertTrue(focused(), "Проверить снова" in focused())
        a.next = { box }
        reload(a)
        assertTrue(focused(), "Загружать заранее" in focused())
    }
}
