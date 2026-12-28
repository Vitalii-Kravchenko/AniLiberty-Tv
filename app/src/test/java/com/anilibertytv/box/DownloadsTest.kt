package com.anilibertytv.box

import com.anilibertytv.box.feature.update.HintToast
import com.anilibertytv.box.core.designsystem.AppColors
import com.anilibertytv.box.core.designsystem.AppIcons
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import com.anilibertytv.shared.player.Quality
import com.anilibertytv.box.core.prefetch.DownloadChoice
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.unit.Density
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.anilibertytv.box.core.designsystem.AniLibertyTheme
import com.anilibertytv.box.core.prefetch.DownloadGroup
import com.anilibertytv.box.core.prefetch.DownloadItem
import com.anilibertytv.box.core.prefetch.DownloadPhase
import com.anilibertytv.box.core.prefetch.EpisodeDownload
import com.anilibertytv.box.core.util.UiState
import com.anilibertytv.box.feature.common.EpisodeMenu
import com.anilibertytv.box.feature.common.EpisodeMenuActions
import com.anilibertytv.box.feature.download.DownloadDialog
import com.anilibertytv.box.feature.download.DownloadDialogContent
import com.anilibertytv.box.feature.download.Downloads
import com.anilibertytv.box.feature.download.DownloadsContent
import com.anilibertytv.box.feature.download.LocalDownloads
import com.anilibertytv.box.feature.home.HomeContent
import com.anilibertytv.box.feature.player.PlayerActions
import com.anilibertytv.box.feature.player.PlayerContent
import com.anilibertytv.box.feature.player.PlayerPanel
import com.anilibertytv.box.feature.player.Tick
import com.anilibertytv.box.feature.release.ReleaseContent
import com.anilibertytv.box.navigation.AppScaffold
import com.anilibertytv.box.navigation.PlayerRoute
import com.anilibertytv.box.navigation.RailItem
import com.anilibertytv.shared.model.EpisodeDto
import com.anilibertytv.shared.model.ReleaseDto
import com.anilibertytv.shared.storage.StorageMath.GB
import com.anilibertytv.shared.storage.StorageMath.MB
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Загрузка серий вручную на экранах (§5.6): меню серии, значки, окна о месте, «Загружено», ряд на главной. */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "ru-w960dp-h540dp-land-television-xhdpi")
class DownloadsTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val r = Samples.release
    private fun state(percent: Int, phase: DownloadPhase) = EpisodeDownload(r.id, percent, phase, 720)

    private inner class Fake(map: Map<String, EpisodeDownload> = emptyMap(), val onDisk: Quality? = null) : Downloads {
        override fun ready(ep: EpisodeDto) = onDisk
        override val states = MutableStateFlow(map)
        val calls = mutableListOf<String>()
        override fun download(r: ReleaseDto, ep: EpisodeDto, quality: Quality?) { calls += "download:${ep.number}" + quality?.let { ":${it.label}" }.orEmpty() }
        override suspend fun choices(r: ReleaseDto, ep: EpisodeDto) = Quality.available(ep).map { DownloadChoice(it, if (it == Quality.P1080) 900 * MB else it.height / 2 * MB, it == Quality.P1080) }
        override fun remove(episodeIds: List<String>) { calls += "remove:$episodeIds"; states.value -= episodeIds.toSet() }
    }

    private val some = mapOf(
        r.episodes[0].id to state(100, DownloadPhase.Done),
        r.episodes[1].id to state(43, DownloadPhase.Loading),
        r.episodes[2].id to state(0, DownloadPhase.Queued),
    )

    private fun shot(name: String) = captureScreen("build/outputs/roborazzi/$name.png")

    private fun key(k: Key) {
        compose.onAllNodes(isRoot()).onLast().performKeyInput { pressKey(k) }
        compose.waitForIdle()
    }

    private fun hold(k: Key) {
        compose.onAllNodes(isRoot()).onLast().performKeyInput { keyDown(k); advanceEventTime(900); keyUp(k) }
        compose.waitForIdle()
    }

    private fun focus(m: SemanticsMatcher) { compose.onAllNodes(m and hasClickAction()).onLast().requestFocus(); compose.waitForIdle() }

    private fun show(downloads: Downloads?, fontScale: Float = 1f, content: @Composable () -> Unit) {
        compose.setContent {
            val d = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(d.density, fontScale), LocalDownloads provides downloads) { AniLibertyTheme { content() } }
        }
        compose.waitForIdle()
    }

    private fun exists(text: String) = compose.onAllNodes(hasText(text, substring = true)).fetchSemanticsNodes().isNotEmpty()

    private fun menu(downloads: Downloads?, ep: EpisodeDto, name: String, fontScale: Float = 1f) {
        show(downloads, fontScale) { EpisodeMenu(r, ep, watched = false, hasProgress = true, EpisodeMenuActions(), onClose = {}) }
        shot(name)
    }

    @Test fun menuDownloads() {
        val f = Fake(some)
        menu(f, r.episodes[3], "download-menu")
        focus(hasText("Скачать на приставку"))
        key(Key.DirectionCenter)
        assertEquals(listOf("download:4"), f.calls)
    }

    /** В меню видно, в каком качестве скачается; «Другое качество» — только этой серии, и сказано, где поменять для всех. */
    private fun otherQuality(fontScale: Float, suffix: String) {
        val f = Fake()
        menu(f, r.episodes[3].copy(hls1080 = "a", hls720 = "b", hls480 = "c"), "download-menu-quality$suffix", fontScale)
        assertTrue(exists("1080p · ≈ 0,9 ГБ") || exists("1080p · ≈ 900 МБ"))
        focus(hasText("Другое качество"))
        key(Key.DirectionCenter)
        shot("download-quality$suffix")
        assertTrue(exists("как для всех серий"))
        assertTrue(exists("«Настройки» → «Память и кэш» → «Качество загрузки»"))
        key(Key.DirectionDown); key(Key.DirectionCenter)
        assertEquals(listOf("download:4:720p"), f.calls)
    }

    /** Серия уже загрузилась сама: качать нечего — её можно только оставить, и сказано, зачем. */
    private fun loadedByItself(fontScale: Float, suffix: String) {
        val f = Fake(onDisk = Quality.P1080)
        menu(f, r.episodes[3].copy(hls1080 = "a", hls720 = "b"), "download-menu-keep$suffix", fontScale)
        assertTrue(exists("Уже загружена · 1080p") && exists("потом удалится автоматически"))
        assertTrue(!exists("Скачать на приставку") && !exists("Другое качество"))
        val note = compose.onNode(hasText("пока вы не удалите её сами", substring = true)).fetchSemanticsNode().boundsInRoot
        assertTrue("$note", note.width > 0 && note.height > 0)
        focus(hasText("Сохранить на приставке"))
        key(Key.DirectionCenter)
        assertEquals(listOf("download:4:1080p"), f.calls)
    }

    @Test fun keepLoadedEpisode() = loadedByItself(1f, "")

    @Config(qualifiers = "ru-w960dp-h540dp-land-television-tvdpi")
    @Test fun keepLoadedEpisode720pFont130() = loadedByItself(1.3f, "-720p-font130")

    @Test fun keepLoadedEpisodeInPlayer() {
        show(Fake(onDisk = Quality.P1080)) { com.anilibertytv.box.feature.download.PlayerEpisodeMenu(r, r.episodes[3], onPlay = {}, onClose = {}) }
        shot("download-menu-keep-player")
        assertTrue(exists("Сохранить на приставке"))
    }

    @Test fun otherQualityForOneEpisode() = otherQuality(1f, "")

    @Config(qualifiers = "ru-w960dp-h540dp-land-television-tvdpi")
    @Test fun otherQuality720pFont130() = otherQuality(1.3f, "-720p-font130")

    /** Тост «скачан»: длинное название переносится, а не растягивает его на весь экран. */
    private fun toast(fontScale: Float, name: String) {
        compose.setContent {
            val d = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(d.density, fontScale)) {
                AniLibertyTheme {
                    Box(Modifier.fillMaxSize()) {
                        HintToast(true, "Эпизод 1 скачан", "О моём перерождении в слизь: Повседневная жизнь правителя и его верных подданных, часть вторая", AppIcons.Check, AppColors.Success, {}, Modifier.align(Alignment.BottomEnd))
                    }
                }
            }
        }
        compose.mainClock.advanceTimeBy(1000)
        val b = compose.onNode(hasText("О моём перерождении", substring = true)).fetchSemanticsNode().boundsInRoot
        val root = compose.onRoot().fetchSemanticsNode().boundsInRoot
        assertTrue("$b из $root", b.width < root.width * 0.45f)
        shot(name)
    }

    @Test fun finishedToast() = toast(1f, "download-toast")

    @Config(qualifiers = "ru-w960dp-h540dp-land-television-tvdpi")
    @Test fun finishedToast720pFont130() = toast(1.3f, "download-toast-720p-font130")

    /** Качество у серии одно — выбирать не из чего. */
    @Test fun oneQualityNoChoice() {
        menu(Fake(), r.episodes[3].copy(hls1080 = null, hls720 = "b", hls480 = null), "download-menu-one-quality")
        assertTrue(exists("Скачать на приставку"))
        assertTrue(!exists("Другое качество"))
    }

    @Test fun menuOfLoadingEpisode() {
        val f = Fake(some)
        menu(f, r.episodes[1], "download-menu-loading")
        assertTrue(exists("Скачивается · 43% · 720p"))
        focus(hasText("Отменить загрузку"))
        key(Key.DirectionCenter)
        assertEquals(listOf("remove:[${r.episodes[1].id}]"), f.calls)
    }

    @Test fun menuRemovesAllAfterQuestion() {
        val f = Fake(some)
        menu(f, r.episodes[0], "download-menu-done", fontScale = 1.3f)
        assertTrue(exists("Удалить с приставки"))
        focus(hasText("Удалить все скачанные", substring = true))
        key(Key.DirectionCenter)
        assertTrue(f.calls.isEmpty())
        shot("download-remove-all")
        focus(hasText("Удалить"))
        key(Key.DirectionCenter)
        assertEquals(1, f.calls.size)
        assertTrue(f.states.value.isEmpty())
    }

    /** Без загрузчика и у серии без своего видео пункта нет. */
    @Test fun noVideoNoItem() {
        menu(Fake(), r.episodes[0].copy(hls480 = null, hls720 = null, hls1080 = null), "download-menu-none")
        assertTrue(!exists("Скачать"))
    }

    @Test fun cardsOnReleasePage() {
        show(Fake(some)) { AppScaffold(RailItem.Home, {}) { ReleaseContent(UiState.Content(Samples.releaseData), Samples.timecodes, {}) } }
        assertTrue(exists("удерживайте OK — скачать"))
        repeat(4) { key(Key.DirectionDown) }
        shot("download-release")
    }

    private object NoActions : PlayerActions

    @Test fun playerPanelMenu() {
        val f = Fake(some)
        show(f) {
            val t = remember { mutableStateOf(Tick(positionMs = 78_000, durationMs = 1_542_000, bufferedMs = 260_000, isPlaying = true, buffering = false, segment = null)) }
            PlayerContent(Samples.player, t, NoActions, onBack = {}, onOpenRelease = {}, initialControls = false, initialPanel = PlayerPanel.Episodes)
        }
        shot("download-player")
        assertTrue(exists("Удерживайте OK — скачать"))
        focus(hasText("Лотос"))
        hold(Key.DirectionCenter)
        shot("download-player-menu")
        assertTrue(exists("Смотреть"))
        assertTrue(exists("приставк"))
    }

    private fun dialog(d: DownloadDialog, name: String, fontScale: Float = 1f, any: Boolean = true): MutableList<String> {
        val calls = mutableListOf<String>()
        show(null, fontScale) { DownloadDialogContent(d, any, { calls += "agree" }, { calls += "dismiss" }, { calls += "downloads" }, { calls += "settings" }) }
        shot(name)
        compose.onNode(isFocused()).assertExists()
        return calls
    }

    @Test fun noSpace() {
        val calls = dialog(DownloadDialog.NoSpace(1_400 * MB, 600 * MB), "download-no-space")
        assertTrue(exists("Нужно 1,4 ГБ, свободно 600 МБ") || exists("Нужно 1,4 ГБ, свободно 0,6 ГБ"))
        key(Key.DirectionRight); key(Key.DirectionCenter)
        assertEquals(listOf("dismiss", "downloads"), calls)
    }

    @Test fun overLimit() {
        val calls = dialog(DownloadDialog.OverLimit(1_400 * MB, 3_500 * MB, 3_100 * MB), "download-over-limit", fontScale = 1.3f)
        focus(hasText("Скачать всё равно")); key(Key.DirectionCenter)
        assertEquals(listOf("agree"), calls)
    }

    @Test fun metered() {
        val calls = dialog(DownloadDialog.Metered(700 * MB), "download-metered")
        key(Key.DirectionCenter)
        assertEquals(listOf("dismiss"), calls)
    }

    // ── «Загружено» ──

    private fun item(ep: EpisodeDto, percent: Int = 100, phase: DownloadPhase = DownloadPhase.Done) = DownloadItem(ep, 1080, state(percent, phase), Samples.timecodes[ep.id])

    private val groups = listOf(
        DownloadGroup(r, listOf(item(r.episodes[3]), item(r.episodes[4]), item(r.episodes[5], 43, DownloadPhase.Loading)), 1_900 * MB),
        DownloadGroup(Samples.others[0].copy(episodes = emptyList()), listOf(item(EpisodeDto(id = "o1", ordinal = 1.0), 0, DownloadPhase.Queued)), 0),
    )

    @Test fun listAndFocusAfterRemoval() {
        var list by mutableStateOf(groups)
        val calls = mutableListOf<String>()
        show(Fake()) {
            val other = remember { FocusRequester() }
            AppScaffold(RailItem.My, {}) { DownloadsContent(list, { calls += "play:${it.episodeId}" }, { calls += "open:$it" }, other) }
        }
        shot("download-list")
        assertTrue(exists("3 эпизода · 1,9 ГБ") || exists("3 серии · 1,9 ГБ"))
        key(Key.DirectionCenter)
        assertEquals("play:${r.episodes[3].id}", calls.last())
        key(Key.DirectionRight)
        // серию под фокусом удалили — фокус на соседней, а не в меню
        list = listOf(groups[0].copy(items = groups[0].items.filterIndexed { i, _ -> i != 1 }), groups[1])
        compose.waitForIdle()
        key(Key.DirectionCenter)
        assertEquals("play:${r.episodes[5].id}", calls.last())
        key(Key.DirectionRight); key(Key.DirectionCenter)
        assertTrue(calls.last(), calls.last().startsWith("open:"))
    }

    /** «Загружено»: начатая серия идёт с её места без вопроса, досмотренная и новая — сначала. */
    @Test fun listStartsWithoutQuestion() {
        val ep = r.episodes[5]
        fun item(tc: com.anilibertytv.shared.progress.LocalTimecode?) = groups.first().let { g -> g.copy(items = listOf(g.items.first().copy(episode = ep, timecode = tc))) }
        val calls = mutableListOf<PlayerRoute>()
        val shown = MutableStateFlow(listOf(item(null)))
        show(Fake()) {
            val g by shown.collectAsState()
            AppScaffold(RailItem.My, {}) { DownloadsContent(g, { calls += it }, {}, remember { FocusRequester() }) }
        }
        val started = Samples.timecodes[r.episodes[4].id]!!.copy(episodeId = ep.id, positionSec = 300, watched = false)
        listOf(null, started, started.copy(watched = true)).forEach { tc ->
            shown.value = listOf(item(tc)); compose.waitForIdle()
            key(Key.DirectionCenter)
        }
        assertEquals(listOf(0, 300, 0), calls.map { it.startSec })
        assertTrue(calls.all { it.episodeId == ep.id && !it.fromBeginning })
    }

    @Config(qualifiers = "ru-w960dp-h540dp-land-television-tvdpi")
    @Test fun list720pFont130() {
        show(Fake(), 1.3f) { AppScaffold(RailItem.My, {}) { DownloadsContent(groups, {}, {}, remember { FocusRequester() }) } }
        shot("download-list-720p-font130")
    }

    /** Без интернета скачанное — первым рядом: OK включает начатую серию с её места. */
    @Test fun homeRowOffline() {
        val calls = mutableListOf<PlayerRoute>()
        show(Fake()) {
            AppScaffold(RailItem.Home, {}) {
                HomeContent(UiState.Content(Samples.home.copy(offline = true)), Samples.continueItems, loginHint = false, onRetry = {}, onPlay = { calls += it }, rows = com.anilibertytv.box.core.datastore.HomeRow.entries, downloads = groups.take(1))
            }
        }
        assertTrue(exists("Загружено"))
        key(Key.DirectionDown)
        shot("download-home")
        key(Key.DirectionCenter)
        assertEquals(r.episodes[4].id, calls.single().episodeId)
        assertEquals(Samples.timecodes[r.episodes[4].id]!!.positionSec, calls.single().startSec)
    }

    @Test fun homeErrorHasDownloads() {
        val calls = mutableListOf<String>()
        show(Fake()) { AppScaffold(RailItem.Home, {}) { HomeContent(UiState.Error("x"), emptyList(), loginHint = false, onRetry = {}, downloads = groups.take(1), onDownloads = { calls += "open" }) } }
        shot("download-home-error")
        focus(hasText("Что загружено")); key(Key.DirectionCenter)
        assertEquals(listOf("open"), calls)
    }

    @Test fun toPlayRules() {
        fun g(vararg watched: Boolean?) = DownloadGroup(r, watched.mapIndexed { i, w ->
            val ep = r.episodes[i]
            DownloadItem(ep, 1080, state(100, DownloadPhase.Done), w?.let { com.anilibertytv.box.core.database.timecodeOf(r, ep, null, if (it) 1400 else 300, 1440, it, i.toLong()) })
        }, 0)
        assertEquals("ничего не смотрели — первая", r.episodes[0].id, g(null, null).toPlay()!!.episode.id)
        assertEquals("после досмотренной", r.episodes[1].id, g(true, null).toPlay()!!.episode.id)
        assertEquals("начатая", r.episodes[2].id, g(true, null, false).toPlay()!!.episode.id)
        assertEquals("всё досмотрено — с первой", r.episodes[0].id, g(true, true).toPlay()!!.episode.id)
    }
}
