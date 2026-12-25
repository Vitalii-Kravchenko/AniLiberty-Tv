package com.anilibertytv.box

import com.anilibertytv.shared.player.Quality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.printToString
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.anilibertytv.box.feature.player.tvClock
import com.anilibertytv.box.core.datastore.Overscan
import com.anilibertytv.box.core.designsystem.AniLibertyTheme
import com.anilibertytv.box.core.designsystem.LocalOverscanPadding
import com.anilibertytv.box.core.update.UpdateSettings
import com.anilibertytv.box.core.update.UpdateState
import com.anilibertytv.box.core.util.UiState
import com.anilibertytv.box.feature.home.HomeContent
import com.anilibertytv.box.feature.overscan.OverscanCalibrationContent
import com.anilibertytv.box.feature.overscan.OverscanQuestionContent
import com.anilibertytv.box.feature.player.PlayerActions
import com.anilibertytv.box.feature.player.PlayerContent
import com.anilibertytv.box.feature.player.PlayerPanel
import com.anilibertytv.box.feature.player.PlayerUi
import com.anilibertytv.box.feature.player.Problem
import com.anilibertytv.box.feature.player.Tick
import com.anilibertytv.box.feature.release.ReleaseContent
import com.anilibertytv.box.feature.settings.SettingsContent
import com.anilibertytv.box.feature.settings.SettingsSection
import com.anilibertytv.box.feature.splash.SplashOverlay
import com.anilibertytv.box.feature.update.UpdateActions
import com.anilibertytv.box.navigation.AppScaffold
import com.anilibertytv.box.navigation.RailItem
import com.anilibertytv.shared.player.PlaybackRules
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Экраны этапа 1 на ТВ: главная гостя, релиз, плеер (макеты 10–14), «Поля экрана» (28, 42), заставка (33).
 * Разрешения как в §3.7: 720p (tvdpi), 1080p (xhdpi), 4K (xxxhdpi) — 960×540 dp, 21:9 — 1280×540 dp.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "ru-w960dp-h540dp-land-television-xhdpi")
class StageOneScreenshotTest {

    @get:Rule val compose = createComposeRule()

    // часы на экране плеера стоят: снимки сравниваются между сборками (screenshot_diff.py)
    @Before fun stopClock() { tvClock = Clock.fixed(Instant.parse("2026-12-11T20:41:00Z"), ZoneOffset.UTC) }
    @After fun startClock() { tvClock = null }

    private var current by mutableStateOf<Triple<Int, Float, @Composable () -> Unit>?>(null)
    private var counter = 0

    /** Серия снимков в одном тесте: setContent один раз, дальше меняем содержимое (key — новое состояние каждый раз). */
    private fun shot(name: String, fontScale: Float = 1f, settle: Long = 700, before: (() -> Unit)? = null, content: @Composable () -> Unit) {
        val first = current == null
        current = Triple(++counter, fontScale, content)
        Snapshot.sendApplyNotifications()
        if (first) {
            compose.setContent {
                current?.let { (n, fs, body) ->
                    val d = LocalDensity.current
                    key(n) { CompositionLocalProvider(LocalDensity provides Density(d.density, fs)) { AniLibertyTheme { body() } } }
                }
            }
        }
        // часы вручную: отсчёты и таймеры скрытия идут ровно столько, сколько задано
        compose.mainClock.autoAdvance = false
        compose.mainClock.advanceTimeBy(100)
        if (before != null) {
            runCatching { before() }.onFailure { println("DUMP " + name + "\n" + compose.onRoot(useUnmergedTree = false).printToString(maxDepth = 30)); throw it }
        }
        compose.mainClock.advanceTimeBy(settle)
        compose.onRoot().captureChecked("build/outputs/roborazzi/${name.replaceFirst("s1-", "s1-$res-")}.png")
    }

    private fun scales(block: (Float, String) -> Unit) = listOf(1f, 1.3f).forEach { block(it, if (it > 1f) "-font130" else "") }

    private val playing = Tick(positionMs = 78_000, durationMs = 1_542_000, bufferedMs = 260_000, isPlaying = true, buffering = false, segment = PlaybackRules.Segment.Opening)
    private val paused = playing.copy(positionMs = 751_000, isPlaying = false, segment = null)
    private object NoActions : PlayerActions

    @Composable
    private fun Player(ui: PlayerUi = Samples.player, tick: Tick = playing, controls: Boolean = false, panel: PlayerPanel? = null, saver: Boolean = false, preview: androidx.compose.ui.graphics.ImageBitmap? = null) {
        val t = androidx.compose.runtime.remember(tick) { mutableStateOf(tick) }
        val pv = androidx.compose.runtime.remember(preview) { mutableStateOf(preview) }
        PlayerContent(ui, t, NoActions, onBack = {}, onOpenRelease = {}, initialControls = controls, initialPanel = panel, initialSaver = saver, preview = pv)
    }

    /** Кадр для «Кадров при перемотке»: небо, холм и солнце — видно, что это картинка, а не плашка. */
    private val fakeFrame: androidx.compose.ui.graphics.ImageBitmap by lazy {
        val b = android.graphics.Bitmap.createBitmap(384, 216, android.graphics.Bitmap.Config.ARGB_8888)
        val c = android.graphics.Canvas(b)
        val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
        c.drawColor(0xFF4A78B8.toInt())
        paint.color = 0xFFF2C14E.toInt(); c.drawCircle(290f, 60f, 30f, paint)
        paint.color = 0xFF3C7A4A.toInt(); c.drawOval(-80f, 140f, 300f, 320f, paint)
        paint.color = 0xFF2F5E3A.toInt(); c.drawOval(150f, 160f, 480f, 330f, paint)
        b.asImageBitmap()
    }

    private fun focusByDescription(d: String) = { compose.onNode(hasClickAction() and hasContentDescription(d)).requestFocus(); Unit }
    private fun focusByText(t: String) = { compose.onNode(hasClickAction() and hasText(t, substring = true)).requestFocus(); Unit }

    private var res = ""

    private fun allScreens(resolution: String) {
        res = resolution
        scales { fs, sfx ->
            shot("s1-home-guest$sfx", fs) {
                AppScaffold(RailItem.Home, {}) { HomeContent(UiState.Content(Samples.home), Samples.continueItems, loginHint = true, onRetry = {}) }
            }
            shot("s1-release$sfx", fs) {
                AppScaffold(RailItem.Home, {}) { ReleaseContent(UiState.Content(Samples.releaseData), Samples.timecodes, {}) }
            }
            // без сети — сохранённая версия с плашкой справа сверху (§6.4)
            shot("s1-home-offline$sfx", fs) {
                AppScaffold(RailItem.Home, {}) { HomeContent(UiState.Content(Samples.home.copy(offline = true)), Samples.continueItems, loginHint = true, onRetry = {}) }
            }
            // релиз без эпизодов и недоступный в регионе (§8 «Данные», «Плеер»): плашка, нет «Смотреть»
            shot("s1-release-blocked$sfx", fs) {
                AppScaffold(RailItem.Home, {}) {
                    ReleaseContent(UiState.Content(Samples.releaseData.copy(release = Samples.release.copy(episodes = emptyList(), isBlockedByGeo = true))), emptyMap(), {})
                }
            }
            shot("s1-release-offline$sfx", fs) {
                AppScaffold(RailItem.Home, {}) { ReleaseContent(UiState.Content(Samples.releaseData.copy(offline = true)), Samples.timecodes, {}) }
            }
            shot("s1-player-controls$sfx", fs, before = focusByDescription("Пауза")) { Player(controls = true) }
            shot("s1-player-toast$sfx", fs, before = focusByDescription("Пауза")) { Player(ui = Samples.player.copy(toast = "Нет интернета: в 720p серия не загрузится"), controls = true) }
            shot("s1-player-skip$sfx", fs) { Player() }
            // «Показывать время окончания» (§7.5): «−24:24 · до 23:41»
            // первая серия: «предыдущей» нет, «Пауза» всё равно посередине
            shot("s1-player-first$sfx", fs, before = focusByDescription("Пауза")) { Player(ui = Samples.player.copy(episode = Samples.episodes.first()), controls = true) }
            shot("s1-player-endtime$sfx", fs, before = focusByDescription("Пауза")) {
                Player(ui = Samples.player.copy(settings = Samples.player.settings.copy(showEndTime = true)), controls = true)
            }
            shot("s1-player-episodes$sfx", fs) { Player(controls = true, panel = PlayerPanel.Episodes) }
            // у серий нет кадров (старые релизы, жалоба с приставки): куски постера с номером, у просмотренных ✓
            shot("s1-player-episodes-nostills$sfx", fs) {
                Player(ui = Samples.player.copy(episodes = Samples.player.episodes.map { it.copy(preview = null) }), controls = true, panel = PlayerPanel.Episodes)
            }
            shot("s1-player-next-nostill$sfx", fs, settle = 3_000) {
                val bare = Samples.episodes.map { it.copy(preview = null) }
                Player(ui = Samples.player.copy(episode = bare[3], episodes = bare), tick = playing.copy(positionMs = 1_420_000, segment = null, nextCard = true))
            }
            shot("s1-player-quality$sfx", fs) { Player(controls = true, panel = PlayerPanel.Quality) }
            shot("s1-player-quality-saved$sfx", fs) { Player(ui = Samples.player.copy(playing = Quality.P720, onDisk = Quality.P720), controls = true, panel = PlayerPanel.Quality) }
            shot("s1-player-quality-offline$sfx", fs) {
                com.anilibertytv.box.feature.player.ChoicePanel(PlayerPanel.Quality, Samples.player.copy(playing = Quality.P720, onDisk = Quality.P720), active = true, shown = { 1f }, onPick = {}, offline = true)
            }
            shot("s1-player-resume$sfx", fs) { Player(ui = Samples.player.copy(resumeAsk = 751), tick = paused) }
            shot("s1-player-next$sfx", fs, settle = 3_000) {
                Player(ui = Samples.player.copy(episode = Samples.episodes[3]), tick = playing.copy(positionMs = 1_420_000, segment = null, nextCard = true))
            }
            // «Серии заранее» (§5.5 п.6): следующая уже на диске, светлая полоса — скачанное
            shot("s1-player-next-ready$sfx", fs, settle = 3_000) {
                Player(ui = Samples.player.copy(episode = Samples.episodes[3]), tick = playing.copy(positionMs = 1_420_000, segment = null, nextCard = true, nextReady = true))
            }
            // «Кадры при перемотке» (§14.1 п.8): кадр над отметкой; у края не вылезает за полосу
            shot("s1-player-seek-preview$sfx", fs, before = focusByDescription("Пауза")) {
                Player(controls = true, tick = playing.copy(segment = null, targetMs = 640_000), preview = fakeFrame)
            }
            shot("s1-player-seek-preview-end$sfx", fs, before = focusByDescription("Пауза")) {
                Player(controls = true, tick = playing.copy(segment = null, targetMs = 1_530_000), preview = fakeFrame)
            }
            // перемотка в эндинге: кадр у конца полосы, «Пропустить эндинг» под ним спрятан
            shot("s1-player-seek-preview-ending$sfx", fs, before = focusByDescription("Пауза")) {
                Player(controls = true, tick = playing.copy(segment = com.anilibertytv.shared.player.PlaybackRules.Segment.Ending, targetMs = 1_480_000), preview = fakeFrame)
            }
            shot("s1-player-cached$sfx", fs, before = focusByDescription("Пауза")) {
                Player(controls = true, tick = playing.copy(cachedMs = 1_100_000))
            }
            // заставка поверх меню: название, время и полоса не повторяются под ней
            shot("s1-player-saver$sfx", fs, settle = 1_200) { Player(tick = paused, controls = true, saver = true) }
            shot("s1-player-external$sfx", fs) { Player(ui = Samples.player.copy(problem = Problem.ExternalOnly)) }
            shot("s1-player-error$sfx", fs) { Player(ui = Samples.player.copy(problem = Problem.Playback("ERROR_CODE_IO_NETWORK_CONNECTION_FAILED"))) }
            shot("s1-player-offline$sfx", fs) { Player(ui = Samples.player.copy(problem = Problem.Playback("ERROR_CODE_IO_NETWORK_CONNECTION_FAILED", offline = true))) }
            shot("s1-player-finished$sfx", fs) {
                Player(ui = Samples.player.copy(episode = Samples.episodes.last(), finished = true, similar = Samples.others), tick = paused)
            }
            // досмотрели сезон, а во франшизе есть продолжение: «Смотреть дальше» первой кнопкой
            shot("s1-player-finished-next$sfx", fs) {
                val r = Samples.player.release!!
                val next = r.copy(id = r.id + 1, alias = r.alias + "-2", name = r.name.copy(main = r.name.main + " 2"), year = 2026, episodesTotal = 12)
                Player(ui = Samples.player.copy(episode = Samples.episodes.last(), finished = true, similar = Samples.others, nextSeason = next), tick = paused)
            }
            shot("s1-overscan-question$sfx", fs) {
                AppScaffold(RailItem.Home, {}) { HomeContent(UiState.Content(Samples.home), emptyList(), false, {}) }
                OverscanQuestionContent({}, {})
            }
            shot("s1-overscan-calibration$sfx", fs) {
                AppScaffold(RailItem.Home, {}, overscan = Overscan.Small.fraction) { HomeContent(UiState.Content(Samples.home), emptyList(), false, {}) }
                OverscanCalibrationContent(Overscan.Small, {}, {})
            }
            shot("s1-settings-interface$sfx", fs) {
                AppScaffold(RailItem.Settings, {}) {
                    SettingsContent(UpdateState.Idle, UpdateSettings(), true, UpdateActions(), {}, {}, {}, initial = SettingsSection.Interface, overscan = Overscan.Small, watchNext = true, tvChannel = true)
                }
            }
        }
        // плеер на телевизоре с «Большими» полями: кадр до краёв, кнопки отодвинуты
        shot("s1-player-overscan-large") {
            CompositionLocalProvider(LocalOverscanPadding provides DpSize(48.dp, 27.dp)) { Player(controls = true) }
        }
    }

    @Test fun screens1080p() = allScreens("1080p")

    @Config(qualifiers = "ru-w960dp-h540dp-land-television-tvdpi")
    @Test fun screens720p() = allScreens("720p")

    @Config(qualifiers = "ru-w960dp-h540dp-land-television-xxxhdpi")
    @Test fun screens4k() = allScreens("4k")

    @Config(qualifiers = "ru-w1280dp-h540dp-land-television-xhdpi")
    @Test fun screensUltraWide() = allScreens("21x9")

    @Config(qualifiers = "ru-w1080dp-h540dp-land-television-xhdpi")
    @Test fun screensDci() = allScreens("dci")

    /** Релиз без эпизодов и с блокировкой: понятная плашка, кнопок просмотра нет, ничего не падает. */
    @Test fun releaseBlockedWithoutEpisodes() {
        compose.setContent {
            AniLibertyTheme {
                AppScaffold(RailItem.Home, {}) {
                    ReleaseContent(UiState.Content(Samples.releaseData.copy(release = Samples.release.copy(episodes = emptyList(), isBlockedByCopyrights = true))), emptyMap(), {})
                }
            }
        }
        compose.waitForIdle()
        compose.onNode(hasText("Недоступно по требованию правообладателя")).assertExists()
        compose.onNode(hasText("Смотреть") and hasClickAction()).assertDoesNotExist()
        compose.onNode(hasText("Продолжить") and hasClickAction()).assertDoesNotExist()
    }

    /** Чек-лист §8: самый узкий телевизор из §3.7 — 1024×540 dp (1280×540 — это 21:9 выше). */
    @Config(qualifiers = "ru-w1024dp-h540dp-land-television-xhdpi")
    @Test fun screens1024() = allScreens("1024")

    /**
     * Заставка (§4.1): кадры вступления 0,4 / 0,9 / 1,4 с, конец вступления 1,65 с, середина полёта и конец.
     * В конце красный квадрат логотипа должен лечь на значок меню (±1 px).
     */
    private fun splashFrames(prefix: String) {
        var badge by mutableStateOf<Rect?>(null)
        var done by mutableStateOf(false)
        compose.mainClock.autoAdvance = false
        compose.setContent {
            AniLibertyTheme {
                AppScaffold(RailItem.Home, {}, onLogoPlaced = { badge = it }, logoHidden = !done) {
                    HomeContent(UiState.Content(Samples.home), emptyList(), false, {})
                }
                SplashOverlay(ready = true, target = badge, onFinished = { done = true })
            }
        }
        var t = 0L
        for (ms in listOf(400L, 900L, 1_400L, 1_650L, 2_750L, 3_150L)) {
            compose.mainClock.advanceTimeBy(ms - t)
            t = ms
            compose.onRoot().captureChecked("build/outputs/roborazzi/$prefix-${ms.toString().padStart(4, '0')}.png")
        }
        val b = badge
        assertTrue("значок меню не найден", b != null && b.width > 0f)
    }

    @Test fun splash1080p() = splashFrames("s1-splash-1080p")

    @Config(qualifiers = "ru-w960dp-h540dp-land-television-xxxhdpi")
    @Test fun splash4k() = splashFrames("s1-splash-4k")

    @Config(qualifiers = "ru-w1280dp-h540dp-land-television-xhdpi")
    @Test fun splashUltraWide() = splashFrames("s1-splash-21x9")
}
