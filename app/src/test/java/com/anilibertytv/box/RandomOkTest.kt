package com.anilibertytv.box

import com.anilibertytv.box.feature.download.DownloadsEmpty
import com.anilibertytv.box.feature.download.DownloadsContent
import com.anilibertytv.box.core.prefetch.EpisodeDownload
import com.anilibertytv.box.core.prefetch.DownloadPhase
import com.anilibertytv.box.core.prefetch.DownloadItem
import com.anilibertytv.box.core.prefetch.DownloadGroup
import com.anilibertytv.shared.model.EpisodeDto
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.*
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.Density
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.anilibertytv.box.core.data.*
import com.anilibertytv.box.core.data.CatalogRefs
import com.anilibertytv.box.core.designsystem.AniLibertyTheme
import com.anilibertytv.box.core.designsystem.KeyboardEvent
import com.anilibertytv.box.core.datastore.*
import com.anilibertytv.box.core.update.*
import com.anilibertytv.box.core.util.PagedState
import com.anilibertytv.box.core.util.UiState
import com.anilibertytv.box.feature.account.*
import com.anilibertytv.box.feature.account.AccountPaneState
import com.anilibertytv.box.feature.catalog.*
import com.anilibertytv.box.feature.common.EpisodeMenuActions
import com.anilibertytv.box.feature.episodes.EpisodesContent
import com.anilibertytv.box.feature.genres.*
import com.anilibertytv.box.feature.home.HomeContent
import com.anilibertytv.box.feature.login.*
import com.anilibertytv.box.feature.my.*
import com.anilibertytv.box.feature.my.MyViewModel.Companion.toMy
import com.anilibertytv.box.feature.profile.ProfileContent
import com.anilibertytv.box.feature.profile.ProfileStats
import com.anilibertytv.box.feature.release.*
import com.anilibertytv.box.feature.release.ReleaseContent
import com.anilibertytv.box.feature.schedule.ScheduleContent
import com.anilibertytv.box.feature.search.KeyboardState
import com.anilibertytv.box.feature.search.SearchActions
import com.anilibertytv.box.feature.search.SearchContent
import com.anilibertytv.box.feature.search.SearchResults
import com.anilibertytv.box.feature.search.VoiceActions
import com.anilibertytv.box.feature.search.VoiceUi
import com.anilibertytv.box.feature.settings.*
import com.anilibertytv.box.feature.settings.NetworkState
import com.anilibertytv.box.feature.settings.PrefetchItem
import com.anilibertytv.box.feature.settings.PrefetchUi
import com.anilibertytv.box.feature.settings.SettingsAccount
import com.anilibertytv.box.feature.settings.SettingsContent
import com.anilibertytv.box.feature.settings.SettingsSection
import com.anilibertytv.box.feature.settings.StorageState
import com.anilibertytv.box.feature.team.TeamContent
import com.anilibertytv.box.feature.update.UpdateActions
import com.anilibertytv.box.navigation.AppScaffold
import com.anilibertytv.box.navigation.RailItem
import com.anilibertytv.shared.account.*
import com.anilibertytv.shared.account.FavoriteSort
import com.anilibertytv.shared.account.HistoryEpisodeDto
import com.anilibertytv.shared.account.HistoryItemDto
import com.anilibertytv.shared.account.ProfileDto
import com.anilibertytv.shared.account.UserSessionDto
import com.anilibertytv.shared.catalog.*
import com.anilibertytv.shared.catalog.CatalogFilter
import com.anilibertytv.shared.input.KeyboardLayout
import com.anilibertytv.shared.input.ShiftState
import com.anilibertytv.shared.input.TextInput
import com.anilibertytv.shared.mirror.MirrorCheck
import com.anilibertytv.shared.model.*
import com.anilibertytv.shared.prefetch.*
import com.anilibertytv.shared.prefetch.PrefetchBlock
import com.anilibertytv.shared.prefetch.PrefetchCapacity
import com.anilibertytv.shared.schedule.groupByDay
import com.anilibertytv.shared.team.TeamDirectory
import com.anilibertytv.shared.update.VersionInfo
import java.io.File
import kotlin.random.Random
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Случайный пульт, который ещё и нажимает OK и «Назад»: открывает панели и окна, переключает настройки,
 * фильтры и вкладки — и всё это по-настоящему меняет экран. После каждой очереди в верхнем окне в фокусе
 * ровно одно место, и оно видно целиком; спокойное «OK, потом Назад» возвращает фокус туда, откуда ушли.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "ru-w960dp-h540dp-land-television-xhdpi")
class RandomOkTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private var rev by mutableIntStateOf(0)
    private var offline by mutableStateOf(false)

    private fun put(block: () -> Unit) { block(); Snapshot.sendApplyNotifications() }

    private fun roots() = compose.onAllNodes(isRoot()).fetchSemanticsNodes()

    /** Места в фокусе в верхнем окне. */
    private fun focused(): List<SemanticsNode> {
        val out = mutableListOf<SemanticsNode>()
        fun walk(n: SemanticsNode) { if (n.config.getOrNull(SemanticsProperties.Focused) == true) out += n; n.children.forEach(::walk) }
        roots().lastOrNull()?.let(::walk)
        return out
    }

    private fun name(n: SemanticsNode? = focused().firstOrNull()): String {
        val c = n?.config ?: return "—"
        return (c.getOrNull(SemanticsProperties.ContentDescription).orEmpty() + c.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text }).joinToString(" ").take(40)
    }

    private fun press(key: Key, hold: Long = 0) {
        val all = compose.onAllNodes(isRoot())
        all[all.fetchSemanticsNodes().size - 1].performKeyInput { if (hold > 0) { keyDown(key); advanceEventTime(hold); keyUp(key) } else pressKey(key, 10) }
    }

    private fun back() { compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() } }

    private fun walk(scale: Float = 1f, seed0: Int = 7, places: Int = 10, holdOk: Boolean = false, content: @Composable () -> Unit) {
        compose.setContent {
            val d = LocalDensity.current
            // «Назад» с самого экрана в приложении ведёт в меню — здесь он ничего не делает
            BackHandler {}
            CompositionLocalProvider(LocalDensity provides Density(d.density, scale)) { AniLibertyTheme { AppScaffold(RailItem.Home, {}) { content() } } }
        }
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(5_000)
        if (focused().isEmpty()) { press(Key.DirectionDown); compose.waitForIdle() }
        compose.mainClock.autoAdvance = false
        val seed = seed0 * 100 + (System.getenv("REMOTE_SEED")?.toInt() ?: 0)
        val random = Random(seed)
        val bad = mutableListOf<String>()
        val seen = mutableSetOf<String>()
        var opened = 0
        fun ok(what: String): Boolean {
            val f = focused()
            if (f.size != 1) { bad += "$what: фокуса ${f.size}"; return false }
            val b = f[0].boundsInRoot; val s = f[0].size
            if (b.height < s.height - 4 || b.width < s.width - 4) bad += "$what: «${name(f[0])}» x ${b.left.toInt()}..${b.right.toInt()} из ${s.width}, y ${b.top.toInt()}..${b.bottom.toInt()} из ${s.height}"
            seen += name(f[0])
            return true
        }
        repeat(System.getenv("REMOTE_ROUNDS")?.toInt() ?: 80) { round ->
            val from = name()
            val path = StringBuilder()
            repeat(random.nextInt(2, 10)) {
                val pause = random.nextLong(20, 250)
                when (random.nextInt(24)) {
                    0 -> { path.append("[данные] "); put { rev++ } }
                    1 -> { path.append("[сеть] "); put { offline = !offline } }
                    2 -> { path.append("Назад "); back() }
                    3, 4, 5 -> if (holdOk && random.nextInt(3) == 0) { path.append("OK(держим) "); press(Key.DirectionCenter, 700) } else { path.append("OK "); press(Key.DirectionCenter) }
                    else -> {
                        val key = random.nextInt(100).let { if (it < 40) Key.DirectionDown else if (it < 65) Key.DirectionRight else if (it < 88) Key.DirectionUp else Key.DirectionLeft }
                        path.append(mapOf(Key.DirectionDown to "↓", Key.DirectionUp to "↑", Key.DirectionRight to "→", Key.DirectionLeft to "←")[key])
                        val hold = if (random.nextInt(12) == 0) random.nextLong(450, 1_500) else 0
                        if (hold > 0) path.append("(держим $hold) ")
                        press(key, hold)
                    }
                }
                path.append("$pause ")
                compose.mainClock.advanceTimeBy(pause)
                if (System.getenv("REMOTE_TRACE") != null) path.append("{${name()} ${focused().firstOrNull()?.let { "${it.positionInRoot.y.toInt()} видно ${it.boundsInRoot.height.toInt()}" }}} ")
            }
            compose.mainClock.advanceTimeBy(2_500)
            if (System.getenv("REMOTE_TRACE") != null) println("ТРАССА №$round «$from» → $path → «${name()}» окон ${roots().size}")
            if (!ok("№$round «$from» → $path")) { back(); compose.mainClock.advanceTimeBy(2_500); if (focused().size != 1) press(Key.DirectionDown); compose.mainClock.advanceTimeBy(1_000); return@repeat }
            if (random.nextInt(3) == 0) {
                // спокойно: OK, посмотрели, «Назад» — фокус там, откуда ушли
                val was = name(); val windows = roots().size
                press(Key.DirectionCenter, if (holdOk && random.nextBoolean()) 700 else 0); compose.mainClock.advanceTimeBy(1_500)
                if (roots().size > windows) {
                    opened++
                    val inside = name()
                    ok("№$round OK на «$was»")
                    back(); compose.mainClock.advanceTimeBy(1_500)
                    if (roots().size == windows && name() != was) bad += "№$round «$was» → OK → «$inside» → Назад → «${name()}»"
                }
                ok("№$round OK на «$was» и «Назад»")
            }
        }
        println("$seed: мест ${seen.size}, окон $opened")
        assertTrue("плохо ${bad.size}, мест ${seen.size}, окон $opened, очередь $seed\n" + bad.take(12).joinToString("\n"), bad.isEmpty())
        assertTrue("фокус почти не ходит: $seen", seen.size >= places)
    }

    private val many = (0 until 90).map { i -> Samples.others[i % Samples.others.size].copy(id = 1000 + i, alias = "h$i", name = NameDto(if (i % 5 == 0) "Очень длинное название аниме номер $i для двух строк" else "Аниме $i")) }

    // ——— настройки: переключатели и списки действуют ———

    @Composable private fun Settings(section: SettingsSection) {
        var prefs by remember { mutableStateOf(PrefsState(systemKeyboard = "Gboard")) }
        fun player(f: PlayerSettings.() -> PlayerSettings) { prefs = prefs.copy(player = prefs.player.f()) }
        fun ui(f: UiSettings.() -> UiSettings) { prefs = prefs.copy(ui = prefs.ui.f()) }
        val actions = remember {
            object : PrefsActions {
                override fun setFill(on: Boolean) = player { copy(fillScreen = on) }
                override fun setSeekStep(sec: Int) = player { copy(seekStepSec = sec) }
                override fun setEndTime(on: Boolean) = player { copy(showEndTime = on) }
                override fun setFrameRate(v: FrameRateMatch) = player { copy(frameRate = v) }
                override fun setTunneling(on: Boolean) = player { copy(tunneling = on) }
                override fun setSkipOpening(on: Boolean) = player { copy(skipOpening = if (on) SkipMode.entries.last() else SkipMode.Manual) }
                override fun setSkipEnding(on: Boolean) = player { copy(skipEnding = if (on) SkipMode.entries.last() else SkipMode.Manual) }
                override fun setSkipInstant(on: Boolean) = player { copy(instantSkip = on) }
                override fun setAutoNext(on: Boolean) = player { copy(autoNext = on) }
                override fun setCountdown(sec: Int) = player { copy(nextCountdownSec = sec) }
                override fun setPauseSaver(on: Boolean) = player { copy(pauseScreensaver = on) }
                override fun setLoginHint(on: Boolean) { prefs = prefs.copy(loginHint = on) }
                override fun setPromos(on: Boolean) = ui { copy(projectPromos = on) }
                override fun setHomeRows(rows: List<Pair<HomeRow, Boolean>>) = ui { copy(homeRows = rows) }
                override fun setTextSize(v: TextSize) = ui { copy(textSize = v) }
                override fun setKeyboard(v: KeyboardPref) = ui { copy(keyboard = v) }
                override fun setVoice(v: VoicePref) = ui { copy(voice = v) }
                override fun setScreensaver(v: ScreensaverStyle) = ui { copy(screensaver = v) }
            }
        }
        val gb = 1_000_000_000L
        var prefetch by remember { mutableStateOf(PrefetchUi(limit = 5 * gb, available = 9 * gb, items = (0 until 6).map { PrefetchItem(it, "Аниме $it", null, listOf("5", "6"), 1080, gb, System.currentTimeMillis()) }, used = 6 * gb)) }
        val storage = remember {
            object : StorageActions {
                override fun setPrefetchMode(m: PrefetchMode) { prefetch = prefetch.copy(mode = m) }
                override fun setPrefetchLimit(bytes: Long?) { prefetch = prefetch.copy(manual = bytes, limit = bytes ?: (5 * gb)) }
                override fun removeAnime(id: Int) { prefetch = prefetch.copy(items = prefetch.items.filter { it.id != id }) }
                override fun clearEpisodes() { prefetch = prefetch.copy(items = emptyList()) }
            }
        }
        val info = VersionInfo(versionCode = 500, versionName = "0.5.0", apkUrl = "https://example.test/a.apk", size = 31_457_280, sha256 = "0", notes = (1..14).map { "Исправление номер $it" })
        var update by remember { mutableStateOf<UpdateState>(UpdateState.UpToDate(0)) }
        val updates = remember {
            UpdateActions(
                check = { update = UpdateState.Available(info, false) }, download = { update = UpdateState.Downloading(info, false, 1_000_000, info.size) },
                cancel = { update = UpdateState.Available(info, false) }, install = { update = UpdateState.Failed(UpdateState.Reason.Network, info) }, skip = { update = UpdateState.UpToDate(0) },
            )
        }
        var auto by remember { mutableStateOf(UpdateSettings()) }
        var net by remember { mutableStateOf(NetworkState()) }
        val network = remember {
            object : NetworkActions {
                override fun choose(url: String?) { net = net.copy(pinned = url) }
                override fun check() { net = net.copy(checks = net.mirrors.associateWith { MirrorCheck.Ok(120) }) }
            }
        }
        var watchNext by remember { mutableStateOf(true) }
        var channel by remember { mutableStateOf(true) }
        SettingsContent(
            update, auto, true, updates, { auto = auto.copy(autoCheck = it) }, { auto = auto.copy(autoDownload = it) }, { auto = auto.copy(channel = it) },
            initial = section, watchNext = watchNext, onWatchNext = { watchNext = it }, tvChannel = channel, onTvChannel = { channel = it },
            prefs = prefs, prefsActions = actions, network = net, networkActions = network,
            storage = StorageState(total = 32 * gb, free = 9 * gb, cache = gb / 5, episodes = prefetch.items.size * gb, loaded = true, prefetch = prefetch), storageActions = storage,
        )
    }
    @Test fun settingsPlayer() = walk { Settings(SettingsSection.Player) }
    @Test fun settingsSkips() = walk(1.3f) { Settings(SettingsSection.Skips) }
    @Test fun settingsHome() = walk(seed0 = 5) { Settings(SettingsSection.HomePage) }
    @Test fun settingsInterface() = walk(1.3f, seed0 = 6) { Settings(SettingsSection.Interface) }
    @Test fun settingsStorage() = walk(seed0 = 4) { Settings(SettingsSection.Storage) }
    @Test fun settingsNetwork() = walk { Settings(SettingsSection.Network) }
    @Test fun settingsAbout() = walk(seed0 = 3) { Settings(SettingsSection.About) }

    // ——— каталог, поиск, «Моё» ———

    @Composable private fun Catalog() {
        var filter by remember { mutableStateOf(CatalogFilter()) }
        val actions = remember {
            object : CatalogActions {
                override fun update(change: (CatalogFilter) -> CatalogFilter) { filter = change(filter) }
                override fun reset() { filter = CatalogFilter() }
                override fun loadMore() = Unit
                override fun retry() = Unit
                override fun lucky() = Unit
                override fun open(key: String) = Unit
            }
        }
        val refs = remember {
            CatalogRefs(
                sorting = listOf(SortingDto("FRESH_AT_DESC", "Обновлены недавно"), SortingDto("RATING_DESC", "Самый высокий рейтинг"), SortingDto("YEAR_DESC", "Самые новые")),
                genres = (1..34).map { GenreDto(it, "Жанр $it") }, types = listOf(ValueDto("TV", "ТВ"), ValueDto("OVA", "OVA"), ValueDto("MOVIE", "Фильм")),
                seasons = listOf(ValueDto("winter", "Зима"), ValueDto("spring", "Весна"), ValueDto("summer", "Лето"), ValueDto("autumn", "Осень")),
                ageRatings = emptyList(), publishStatuses = listOf(ValueDto("ON", "Онгоинг"), ValueDto("OFF", "Вышло")), productionStatuses = listOf(ValueDto("IN", "В работе")), years = (1995..2027).toList(),
            )
        }
        // под каждый набор фильтров — свой список, иногда пустой
        val n = filter.hashCode().mod(5) * 13
        CatalogContent(UiState.Content(refs), filter, PagedState(many.drop(rev % 3).take(n), total = n, end = true), false, actions)
    }
    @Test fun catalog() = walk { Catalog() }
    @Test fun catalogBig() = walk(1.3f, seed0 = 5) { Catalog() }

    @Test fun search() = walk(seed0 = 2) {
        var input by remember { mutableStateOf(TextInput("")) }
        var keyboard by remember { mutableStateOf(KeyboardState()) }
        var history by remember { mutableStateOf(listOf("ночь", "дурак", "лилия")) }
        val actions = remember {
            object : SearchActions {
                override fun onKey(e: KeyboardEvent) {
                    when (e) {
                        is KeyboardEvent.Type -> input = input.type(e.char)
                        is KeyboardEvent.Backspace -> input = input.backspace(e.count)
                        KeyboardEvent.Clear -> input = input.clear()
                        KeyboardEvent.Shift -> input = input.toggleShift()
                        KeyboardEvent.Lang -> { val l = if (keyboard.layout == KeyboardLayout.Russian) KeyboardLayout.Latin else KeyboardLayout.Russian; keyboard = KeyboardState(l, l); input = input.copy(shift = ShiftState.Off) }
                        KeyboardEvent.Symbols -> keyboard = if (keyboard.layout == KeyboardLayout.Symbols) keyboard.copy(layout = keyboard.previous) else KeyboardState(KeyboardLayout.Symbols, keyboard.layout)
                        else -> Unit
                    }
                }
                override fun setText(text: String) { input = input.copy(text = text) }
                override fun pick(query: String) { input = input.copy(text = query) }
                override fun open(key: String) = Unit
                override fun retry() = Unit
                override fun clearHistory() { history = emptyList() }
                override fun remember() = Unit
            }
        }
        val voice = remember {
            object : VoiceActions {
                override val available = false
                override val dimmed = false
                override val systemDialogAvailable = false
                override fun start(force: Boolean) = Unit
                override fun finish() = Unit
                override fun cancel() = Unit
                override fun closePanel() = Unit
                override fun openSystemDialog(withLanguage: Boolean) = Unit
            }
        }
        val q = input.text.trim()
        SearchContent(input, keyboard, history, if (q.length < 2) SearchResults() else SearchResults(q, items = many.drop(q.hashCode().mod(7)).take(q.hashCode().mod(4) * 9)), UiState.Content(many.take(12)), VoiceUi.Idle, voice, actions)
    }

    @Composable private fun My() {
        var tab by remember { mutableStateOf(MyTab.Favorites) }
        var sort by remember { mutableStateOf(FavoriteSort.FreshDesc) }
        var filter by remember { mutableStateOf(FavoriteFilter()) }
        var period by remember { mutableStateOf<HistoryPeriod?>(null) }
        var status by remember { mutableStateOf<HistoryStatus?>(null) }
        val actions = remember { MyActions(select = { tab = it }, setSort = { sort = it }, setPeriod = { period = it }, setStatus = { status = it }, setFilter = { filter = it }) }
        val refs = UiState.Content(FavoriteRefs((1..20).map { GenreDto(it, "Жанр $it") }, listOf(ValueDto("TV", "ТВ")), (2010..2026).toList()))
        val n = (tab.ordinal * 7 + sort.ordinal + filter.hashCode().mod(4) + rev % 2) % 24
        val list = many.drop(tab.ordinal).take(n)
        val history = list.map { HistoryItemDto(id = it.id.toLong(), time = 300.0, isWatched = false, episodeId = "e${it.id}", episode = HistoryEpisodeDto("e${it.id}", ordinal = 1.0, duration = 1420, releaseId = it.id, release = it)) }
        MyContent(
            true, MyPage(tab, releases = PagedState(list.map { it.toMy(null, flagNew = false) }, total = n, end = true), history = PagedState(history, total = n, end = true)),
            emptyMap(), sort, period, actions, offline, status, filter, refs,
            downloads = { otherwise, memory ->
                // серии докачиваются и удаляются под фокусом
                val groups = many.take(rev % 4).mapIndexed { g, r ->
                    DownloadGroup(r, (1..(rev + g) % 5 + 1).map { i ->
                        DownloadItem(EpisodeDto(id = "d${r.id}-$i", ordinal = i.toDouble()), 720, EpisodeDownload(r.id, 100, if (i % 2 == 0) DownloadPhase.Loading else DownloadPhase.Done))
                    }, 1_000_000_000L)
                }
                if (groups.isEmpty()) DownloadsEmpty() else DownloadsContent(groups, {}, {}, otherwise, enter = false, memory = memory)
            },
        )
    }
    @Test fun my() = walk { My() }
    @Test fun myBig() = walk(1.3f, seed0 = 8) { My() }

    // ——— страница аниме, эпизоды, аккаунт ———

    @Composable private fun Rel() {
        var account by remember { mutableStateOf(ReleaseAccount(signedIn = true, favorites = 10)) }
        val actions = remember { AccountActions({ account = account.copy(favorite = !account.favorite) }, { account = account.copy(collection = it) }, { account = account.copy(rating = it) }) }
        var codes by remember { mutableStateOf(Samples.timecodes) }
        val eps = (1..30 + rev % 3).map { Samples.episodes[0].copy(id = "m$it", name = "Серия $it", ordinal = it.toDouble(), sortOrder = it) }
        val menu = remember { EpisodeMenuActions(resetRelease = { codes = emptyMap() }) }
        val data = Samples.releaseData.copy(release = Samples.release.copy(episodes = eps, episodesTotal = 40), similar = many.take(9), offline = offline)
        ReleaseContent(UiState.Content(data), codes, {}, account = account, actions = actions, menu = menu)
    }
    @Test fun release() = walk(holdOk = true) { Rel() }
    @Test fun releaseBig() = walk(1.3f, seed0 = 9, holdOk = true) { Rel() }

    @Test fun episodes() = walk(holdOk = true) {
        val r = Samples.release.copy(episodes = (1..120 + rev % 3).map { Samples.episodes[0].copy(id = "m$it", name = "Имя $it", ordinal = it.toDouble(), sortOrder = it) }, episodesTotal = 130)
        var codes by remember { mutableStateOf(Samples.timecodes) }
        EpisodesContent(UiState.Content(r), codes, {}, {}, { codes = Samples.timecodes }, { codes = emptyMap() }, signedIn = true, offline = offline)
    }

    @Test fun profile() = walk(places = 6) {
        val none = object : AccountFormActions {
            override fun onKey(e: KeyboardEvent) = Unit
            override fun focusField(i: Int) = Unit
            override fun setText(text: String) = Unit
            override fun toggleShow() = Unit
            override fun next() = Unit
            override fun submit() = Unit
            override fun close() = Unit
        }
        var closed by remember { mutableStateOf(setOf<String>()) }
        val all = (0 until 5 + rev / 2).map { UserSessionDto("s$it", isCurrent = it == 0, lastActive = "2026-12-17T10:00:00+00:00") }
        val list = all.filter { it.id !in closed }
        AccountHostLayout(
            form = null, pane = AccountPaneState(UiState.Content(list)), notice = null, formActions = none, onEdit = {}, onToggleAd = {}, onRetrySessions = {}, onNoticeDone = {},
            onCloseSession = { id -> closed = closed + if (id == AccountSettingsViewModel.OTHERS) all.filter { !it.isCurrent }.map { it.id } else listOf(id) },
        ) { pane, a -> ProfileContent(ProfileDto(id = 1, login = "animeshnik", nickname = "Animeshnik", createdAt = "2019-05-01T00:00:00+00:00"), ProfileStats(favorites = 18), onSignOut = {}, account = pane, actions = a) }
    }

    @Test fun password() = walk(places = 20) {
        var form by remember { mutableStateOf(PasswordForm()) }
        val actions = remember {
            object : PasswordActions {
                override fun onKey(e: KeyboardEvent) { form = form.onKey(e) }
                override fun focusField(f: LoginField) { form = form.focus(f) }
                override fun setText(text: String) { form = form.withText(text) }
                override fun toggleShow() { form = form.copy(showPassword = !form.showPassword) }
                override fun next() { form = form.focus(LoginField.Password) }
                override fun submit() { form = form.copy(error = R.string.account_error_password_short) }
            }
        }
        PasswordContent(form, actions)
    }

    @Test fun schedule() = walk {
        val w = remember(rev) { groupByDay((rev % 3 until 40).map { i -> ScheduleItemDto(release = many[i].copy(publishDay = PublishDayDto(i % 7 + 1, ""), episodesTotal = 24), nextEpisodeNumber = 11) }) }
        var mine by remember { mutableStateOf(false) }
        ScheduleContent(UiState.Content(w), today = 2, onOpen = {}, onRetry = {}, mine = many.take(9).map { it.id }.toSet(), mineOnly = mine, onToggleMine = { mine = !mine }, offline = offline)
    }

    @Test fun team() = walk {
        val teams = (0 until 9).map { TeamDto("t$it", "Лига номер $it", sortOrder = it) }
        val roles = (0 until 12).map { TeamRoleDto("r$it", "Роль $it", sortOrder = it) }
        val users = (0 until 140 + rev % 4).map { i -> TeamUserDto("u$i", if (i % 7 == 0) "Очень_длинный_ник_участника_$i" else "ник$i", sortOrder = i, team = teams[i * i % 9], roles = listOf(roles[i % 12]), isVacation = i % 11 == 0) }
        TeamContent(UiState.Content(TeamDirectory(teams, roles, users))) {}
    }

    @Test fun home() = walk {
        var hint by remember { mutableStateOf(true) }
        val d = remember(rev, offline) { Samples.homeAll.copy(latest = many.drop(rev % 7).take(14), offline = offline) }
        HomeContent(UiState.Content(d), Samples.continueItems, hint, {}, onHideHint = { hint = false })
    }
}
