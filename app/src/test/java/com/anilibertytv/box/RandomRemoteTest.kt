package com.anilibertytv.box

import androidx.activity.ComponentActivity
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.Density
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.anilibertytv.box.core.designsystem.AniLibertyTheme
import com.anilibertytv.box.core.util.PagedState
import com.anilibertytv.box.core.util.UiState
import com.anilibertytv.box.feature.catalog.*
import com.anilibertytv.box.feature.episodes.EpisodesContent
import com.anilibertytv.box.feature.genres.*
import com.anilibertytv.box.feature.home.HomeContent
import com.anilibertytv.box.feature.my.*
import com.anilibertytv.box.feature.release.ReleaseContent
import com.anilibertytv.box.feature.schedule.ScheduleContent
import com.anilibertytv.box.feature.account.AccountPaneState
import com.anilibertytv.box.feature.profile.ProfileContent
import com.anilibertytv.box.feature.profile.ProfileStats
import com.anilibertytv.box.feature.settings.NetworkState
import com.anilibertytv.box.feature.settings.PrefetchItem
import com.anilibertytv.box.feature.settings.PrefetchUi
import com.anilibertytv.box.feature.settings.StorageState
import com.anilibertytv.shared.mirror.MirrorCheck
import com.anilibertytv.shared.prefetch.PrefetchBlock
import com.anilibertytv.shared.prefetch.PrefetchCapacity
import com.anilibertytv.shared.update.VersionInfo
import java.io.File
import com.anilibertytv.box.feature.settings.SettingsAccount
import com.anilibertytv.box.feature.settings.SettingsContent
import com.anilibertytv.box.feature.settings.SettingsSection
import com.anilibertytv.box.feature.team.TeamContent
import com.anilibertytv.shared.account.ProfileDto
import com.anilibertytv.shared.account.UserSessionDto
import com.anilibertytv.shared.team.TeamDirectory
import com.anilibertytv.box.feature.update.UpdateActions
import com.anilibertytv.box.core.update.*
import com.anilibertytv.box.feature.search.KeyboardState
import com.anilibertytv.box.feature.search.SearchActions
import com.anilibertytv.box.feature.search.SearchContent
import com.anilibertytv.box.feature.search.SearchResults
import com.anilibertytv.box.feature.search.VoiceActions
import com.anilibertytv.box.feature.search.VoiceUi
import com.anilibertytv.shared.account.HistoryEpisodeDto
import com.anilibertytv.shared.account.HistoryItemDto
import com.anilibertytv.box.core.designsystem.KeyboardEvent
import com.anilibertytv.shared.input.TextInput
import com.anilibertytv.shared.catalog.CatalogFilter
import com.anilibertytv.box.core.data.CatalogRefs
import com.anilibertytv.box.navigation.AppScaffold
import com.anilibertytv.box.navigation.RailItem
import com.anilibertytv.shared.model.*
import com.anilibertytv.shared.schedule.groupByDay
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.random.Random
import com.anilibertytv.box.feature.my.MyViewModel.Companion.toMy
import com.anilibertytv.shared.account.FavoriteSort

/**
 * Случайный пульт на компьютере: быстрые стрелки вперемешку с тем, что бывает само — обновились данные,
 * пропал интернет, ушли на другое аниме и вернулись. После каждой очереди экран успокаивается, и карточка
 * в фокусе должна быть видна целиком, а после возврата — быть той же самой. Так нашлись ошибки, которые
 * на приставке бывают раз в несколько вечеров. Другая очередь нажатий: `REMOTE_SEED=5 ./gradlew … --rerun`.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "ru-w960dp-h540dp-land-television-xhdpi")
class RandomRemoteTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private var shown by mutableStateOf(true)
    private var rev by mutableIntStateOf(0)
    private var offline by mutableStateOf(false)

    /** Приложение закрыла система: экран собирается заново и ещё ждёт данные. */
    private var cold by mutableStateOf(false)

    /** Как в приложении: об изменении Compose узнаёт сразу, а не при следующем нажатии. */
    private fun put(block: () -> Unit) { block(); Snapshot.sendApplyNotifications() }

    private fun name(): String {
        val c = compose.onAllNodes(isFocused()).fetchSemanticsNodes().firstOrNull()?.config ?: return "—"
        return (c.getOrNull(SemanticsProperties.ContentDescription).orEmpty() + c.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text }).joinToString(" ").take(34)
    }

    /** Сколько раз сходили в боковое меню и вернулись. */
    private var trips = 0

    private fun quiet(key: Key) { compose.onRoot().performKeyInput { pressKey(key, 10) }; compose.mainClock.advanceTimeBy(1_500) }

    /** Меню стоит у левого края, экран — правее него. */
    private fun inMenu() = compose.onAllNodes(isFocused()).fetchSemanticsNodes().firstOrNull()?.let { it.positionInRoot.x < 72 * it.layoutInfo.density.density - 1 } == true

    /**
     * [changes] — данные и сеть меняются; [before] — нажатия до проверки; [leave] — с чего можно уйти на
     * другой экран (с карточки, а не с вкладки или меню).
     */
    private fun check(scale: Float = 1f, changes: Boolean = true, seed0: Int = 7, before: List<Key> = emptyList(), leave: Regex = Regex("(?!(Главная|Поиск|Каталог|Расписание|Моё|Жанры|Настройки|Войти|Фильтры|Смотрю|Запланировано|Франшизы|Сначала|Просмотрено|Отложено|Брошено|Избранное|История|\\d+–\\d+)( .*)?$).*"), content: @Composable () -> Unit) {
        compose.setContent {
            val holder = rememberSaveableStateHolder()
            val d = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(d.density, scale)) {
                AniLibertyTheme {
                    AppScaffold(RailItem.Home, {}, navKey = shown) { if (shown) holder.SaveableStateProvider("s") { content() }
                    else { val f = remember { FocusRequester() }; Box(Modifier.fillMaxSize().testTag("ЗАГЛУШКА").focusRequester(f).focusable()); LaunchedEffect(Unit) { f.requestFocus() } } }
                }
            }
        }
        compose.waitForIdle()
        before.forEach { k -> compose.onRoot().performKeyInput { pressKey(k) }; compose.waitForIdle() }
        compose.mainClock.advanceTimeBy(5_000)
        if (compose.onAllNodes(isFocused()).fetchSemanticsNodes().isEmpty()) { compose.onRoot().performKeyInput { pressKey(Key.DirectionDown) }; compose.waitForIdle() }
        compose.mainClock.autoAdvance = false
        val seed = seed0 * 100 + (System.getenv("REMOTE_SEED")?.toInt() ?: 0)
        val random = Random(seed)
        val bad = mutableListOf<String>()
        var from = name()
        val places = mutableSetOf<String>()
        repeat(System.getenv("REMOTE_ROUNDS")?.toInt() ?: 80) { round ->
            val path = StringBuilder()
            // уйти на другое аниме можно только с карточки
            if (random.nextInt(3) == 0 && leave.matches(name())) {
                // спокойный уход и возврат: та же карточка
                val was = name()
                val away = random.nextLong(50, 900)
                // пока экрана не было, систему могло не хватить памяти, а данные — смениться
                val killed = random.nextInt(3) == 0
                val fresh = changes && random.nextInt(4) == 0
                val wait = if (killed) random.nextLong(16, 1_500) else 0
                put { shown = false }; compose.mainClock.advanceTimeBy(away)
                if (killed) put { cold = true }
                if (fresh) put { rev += random.nextInt(1, 6) }
                put { shown = true }
                if (killed) { compose.mainClock.advanceTimeBy(wait); put { cold = false } }
                compose.mainClock.advanceTimeBy(2_500)
                val how = (if (killed) "закрыла система, ждали $wait, " else "") + (if (fresh) "данные новые, " else "") + "уход $away"
                val foc = compose.onAllNodes(isFocused()).fetchSemanticsNodes().size
                if (foc != 1) { bad += "№$round после возврата на «$was» фокуса $foc ($how)"; return@repeat }
                if (!fresh && name() != was) bad += "№$round после возврата с «$was» фокус на «${name()}» ($how)"
                val n = compose.onNode(isFocused()).fetchSemanticsNode(); val b = n.boundsInRoot
                if (b.height < n.size.height - 4 || b.width < n.size.width - 4) bad += "№$round после возврата с «$was» карточка «${name()}» видна не вся ($how)"
                from = name()
            }
            // спокойно в боковое меню и обратно: → возвращает туда, откуда ушли, на любом экране (§4.2)
            if (random.nextInt(3) == 0 && !inMenu()) {
                var was = name()
                var left = 0
                while (!inMenu() && left++ < 40) { was = name(); quiet(Key.DirectionLeft) }
                if (inMenu()) {
                    val moves = List(random.nextInt(0, 6)) { if (random.nextBoolean()) Key.DirectionDown else Key.DirectionUp }
                    moves.forEach { quiet(it) }
                    val item = name()
                    quiet(Key.DirectionRight)
                    trips++
                    if (name() != was) bad += "№$round ушли в меню с «$was», → с пункта «$item» — а фокус на «${name()}»"
                    from = name()
                }
            }
            repeat(random.nextInt(2, 10)) {
                val pause = random.nextLong(20, 250)
                when (random.nextInt(24)) {
                    0 -> if (leave.matches(name())) { path.append("[уход] "); put { shown = false }; compose.mainClock.advanceTimeBy(random.nextLong(30, 500)); put { shown = true }; compose.mainClock.advanceTimeBy(pause) }
                    1 -> if (changes) { path.append("[данные] "); put { rev++ }; compose.mainClock.advanceTimeBy(pause) }
                    2 -> if (changes) { path.append("[сеть] "); put { offline = !offline }; compose.mainClock.advanceTimeBy(pause) }
                    else -> {
                        val key = random.nextInt(100).let { if (it < 40) Key.DirectionDown else if (it < 68) Key.DirectionRight else if (it < 90) Key.DirectionUp else Key.DirectionLeft }
                        path.append(mapOf(Key.DirectionDown to "↓", Key.DirectionUp to "↑", Key.DirectionRight to "→", Key.DirectionLeft to "←")[key]).append(pause).append(' ')
                        // раз в десять нажатий — удержание
                        if (random.nextInt(10) == 0) {
                            val ms = random.nextLong(450, 1_800)
                            path.append("(держим $ms) ")
                            compose.onRoot().performKeyInput { keyDown(key); advanceEventTime(ms); keyUp(key) }
                        } else compose.onRoot().performKeyInput { pressKey(key, 10) }
                        compose.mainClock.advanceTimeBy(pause)
                    }
                }
            }
            compose.mainClock.advanceTimeBy(2_500)
            val foc = compose.onAllNodes(isFocused()).fetchSemanticsNodes().size
            if (foc != 1) { bad += "№$round фокуса $foc: «$from» → $path"; return@repeat }
            val n = compose.onNode(isFocused()).fetchSemanticsNode(); val b = n.boundsInRoot
            if (b.height < n.size.height - 4 || b.width < n.size.width - 4) bad += "№$round «$from» → $path → «${name()}» x ${b.left.toInt()}..${b.right.toInt()} из ${n.size.width}, y ${b.top.toInt()}..${b.bottom.toInt()} из ${n.size.height}"
            from = name(); places += from
        }
        assertTrue("плохо ${bad.size}, мест ${places.size}, очередь $seed\n" + bad.take(12).joinToString("\n"), bad.isEmpty())
        assertTrue("фокус почти не ходит: $places", places.size > 10)
        assertTrue("в меню почти не ходили: $trips", trips > 5)
    }

    private val many = (0 until 90).map { i -> Samples.others[i % Samples.others.size].copy(id = 1000 + i, alias = "h$i", name = NameDto(if (i % 5 == 0) "Очень длинное название аниме номер $i для двух строк" else "Аниме $i")) }

    private fun <T> content(data: T): UiState<T> = if (cold) UiState.Loading else UiState.Content(data)
    private fun <T> paged(items: List<T>, total: Int, end: Boolean = false, loading: Boolean = false) =
        if (cold) PagedState() else PagedState(items, total = total, loading = loading, end = end)

    @Composable private fun Home() {
        val r = rev
        val d = remember(r, offline) {
            val a = Samples.homeAll
            a.copy(latest = many.drop(r % 7).take(14), recommended = many.drop(30 + r % 3).take(12), today = a.today.drop(r % 2), offline = offline)
        }
        val c = remember(r) { if (r % 4 == 3) emptyList() else Samples.continueItems.let { it.drop(r % 3) + it.take(r % 3) } }
        HomeContent(content(d), c, r % 5 < 2, {}, newEpisodes = if (r % 2 == 0) many.take(5) else emptyList(), favoriteUpdates = many.drop(50).take(r % 6))
    }
    @Test fun home() = check { Home() }
    @Test fun homeStill() = check(changes = false, seed0 = 8) { Home() }
    @Test fun homeBig() = check(1.3f, seed0 = 9, changes = false) { Home() }

    @Composable private fun Rel() {
        val members = listOf("voicing" to "Озвучка" to 5, "timing" to "Работа со звуком" to 1, "translating" to "Перевод" to 2)
            .flatMap { (role, n) -> (1..n).map { MemberDto("${role.first}:$it", ValueDto(role.first, role.second), "${role.second} $it") } }
        val fr = FranchiseDto(id = "f1", name = "Ночь дурака", totalReleases = 6, releases = (listOf(Samples.release) + many.take(5)).mapIndexed { i, r -> FranchiseReleaseDto(sortOrder = i, releaseId = r.id, release = r) })
        val eps = (1..70 + rev % 3).map { Samples.episodes[0].copy(id = "m$it", name = "Серия $it", ordinal = it.toDouble(), sortOrder = it) }
        val data = Samples.releaseData.copy(release = Samples.release.copy(members = members, episodes = eps, episodesTotal = 80), franchise = fr, similar = many.drop(10 + rev % 5 * 9).take(9 - rev % 2), offline = offline)
        ReleaseContent(content(data), Samples.timecodes, {})
    }
    @Test fun release() = check { Rel() }
    @Test fun releaseBig() = check(1.3f, seed0 = 9) { Rel() }

    @Test fun genre() = check(leave = card) { GenreContent("Драма", paged(many.drop(rev % 4), 150).let { if (offline && !cold) it.copy(error = "нет сети") else it }, {}, {}, {}) }
    @Test fun genreBig() = check(1.3f, seed0 = 4, leave = card) { GenreContent("Драма", paged(many.drop(rev % 4), 150).let { if (offline && !cold) it.copy(error = "нет сети") else it }, {}, {}, {}) }
    @Test fun franchises() = check(before = listOf(Key.DirectionRight)) { GenresContent(UiState.Empty, content((0 until 60).map { FranchiseDto(id = "f$it", name = "Франшиза $it", totalReleases = 2) }), {}, {}, {}) }
    @Test fun schedule() = check(leave = Regex(".*(Ждём|вышел).*")) {
        val w = remember(rev) { groupByDay((rev % 3 until 40).map { i -> ScheduleItemDto(release = many[i].copy(publishDay = PublishDayDto(i % 3 + 1, ""), episodesTotal = 24), nextEpisodeNumber = 11) }) }
        ScheduleContent(content(w), today = 2, onOpen = {}, onRetry = {}, offline = offline)
    }
    @Test fun episodes() = check {
        val r = Samples.release.copy(episodes = (1..120 + rev % 3).map { Samples.episodes[0].copy(id = "m$it", name = "Имя $it", ordinal = it.toDouble(), sortOrder = it) }, episodesTotal = 130)
        EpisodesContent(content(r), emptyMap(), {}, {}, {}, {})
    }
    @Test fun my() = check {
        val page = MyPage(MyTab.Watching, releases = paged(many.drop(rev % 3).take(40).map { it.toMy(null, flagNew = false) }, 40, end = true))
        MyContent(true, page, emptyMap(), FavoriteSort.FreshDesc, null, MyActions(), offline)
    }
    @Test fun settings() = check(leave = Regex("нет")) { SettingsContent(UpdateState.UpToDate(0), UpdateSettings(), true, UpdateActions(), {}, {}, {}) }
    @Test fun settingsBig() = check(1.3f, seed0 = 3, leave = Regex("нет")) { SettingsContent(UpdateState.UpToDate(0), UpdateSettings(), true, UpdateActions(), {}, {}, {}) }

    /** «О приложении»: обновление нашлось, качается, скачалось — карточка наверху меняется сама. */
    @Test fun settingsAbout() = check(leave = Regex("нет")) {
        val info = VersionInfo(versionCode = 500, versionName = "0.5.0", apkUrl = "https://example.test/a.apk", size = 31_457_280, sha256 = "0", notes = listOf("Исправления"))
        val update = listOf(
            UpdateState.UpToDate(0), UpdateState.Checking, UpdateState.Available(info, false), UpdateState.Downloading(info, false, rev * 1_000_000L, info.size),
            UpdateState.Ready(info, false, File("a.apk")), UpdateState.Failed(UpdateState.Reason.Network, info), UpdateState.Idle,
        )[rev % 7]
        SettingsContent(update, UpdateSettings(), true, UpdateActions(), {}, {}, {}, initial = SettingsSection.About)
    }

    /** «Память и кэш»: серии заранее скачались или удалились сами, место кончилось. */
    @Test fun settingsStorage() = check(leave = Regex("нет")) {
        val items = (0 until rev % 9).map { PrefetchItem(it, "Аниме $it", null, listOf("5", "6"), 1080, 900_000_000, System.currentTimeMillis()) }
        val prefetch = PrefetchUi(limit = 5_000_000_000, available = 9_000_000_000, items = items, used = items.size * 900_000_000L,
            capacity = if (rev % 5 == 4) PrefetchCapacity.Off(PrefetchBlock.NoSpace, 1_000_000_000) else PrefetchCapacity.Full)
        SettingsContent(UpdateState.UpToDate(0), UpdateSettings(), true, UpdateActions(), {}, {}, {}, initial = SettingsSection.Storage,
            storage = StorageState(total = 32_000_000_000, free = 9_000_000_000, cache = 200_000_000, episodes = prefetch.used, loaded = !cold, prefetch = prefetch))
    }
    /** «Сеть»: проверка дописывает результаты под строками. */
    @Test fun settingsNetwork() = check(1.3f, seed0 = 5, leave = Regex("нет")) {
        val net = NetworkState().let { n -> n.copy(checks = if (rev % 3 == 0) emptyMap() else n.mirrors.associateWith { if (rev % 3 == 1) MirrorCheck.Checking else MirrorCheck.Ok(120) }) }
        SettingsContent(UpdateState.UpToDate(0), UpdateSettings(), true, UpdateActions(), {}, {}, {}, initial = SettingsSection.Network, network = net)
    }

    // ——— команда и аккаунт: уйти на другой экран здесь некуда, но система закрывает приложение и тут ———

    @Composable private fun Team() {
        val teams = (0 until 9).map { TeamDto("t$it", "Лига номер $it", sortOrder = it) }
        val roles = (0 until 12).map { TeamRoleDto("r$it", "Роль $it", sortOrder = it) }
        val users = (0 until 140 + rev % 4).map { i -> TeamUserDto("u$i", if (i % 7 == 0) "Очень_длинный_ник_участника_$i" else "ник$i", sortOrder = i, team = teams[i * i % 9], roles = listOf(roles[i % 12]) , isVacation = i % 11 == 0) }
        TeamContent(content(TeamDirectory(teams, roles, users))) {}
    }
    @Test fun team() = check(leave = Regex("Лига.*")) { Team() }
    @Test fun teamBig() = check(1.3f, seed0 = 6, leave = Regex("Лига.*")) { Team() }

    private val profile = ProfileDto(id = 1, login = "animeshnik", nickname = "Animeshnik", createdAt = "2019-05-01T00:00:00+00:00")
    @Composable private fun pane() = AccountPaneState(content((0 until 3 + rev % 6).map { UserSessionDto("s$it", isCurrent = it == 0, lastActive = "2026-12-17T10:00:00+00:00") }))
    @Composable private fun Profile() = ProfileContent(profile.takeIf { !cold }, ProfileStats(favorites = 18), onSignOut = {}, account = pane())
    @Test fun profile() = check(leave = Regex("нет")) { Profile() }
    @Test fun profileBig() = check(1.3f, seed0 = 6, leave = Regex("нет")) { Profile() }
    @Test fun settingsAccount() = check(leave = Regex("нет")) {
        SettingsContent(UpdateState.UpToDate(0), UpdateSettings(), true, UpdateActions(), {}, {}, {}, initial = SettingsSection.Account, account = SettingsAccount(true, profile, pane()))
    }

    /** Уйти на другой экран можно только с карточки аниме. */
    private val card = Regex(".*(Аниме \\d|Очень длинное).*")

    @Composable private fun Catalog() {
        val actions = remember {
            object : CatalogActions {
                override fun update(change: (CatalogFilter) -> CatalogFilter) = Unit
                override fun reset() = Unit
                override fun loadMore() = Unit
                override fun retry() = Unit
                override fun lucky() = Unit
                override fun open(key: String) = Unit
            }
        }
        val refs = remember { CatalogRefs(sorting = listOf(SortingDto("FRESH_AT_DESC", "Обновлены недавно")), genres = listOf(GenreDto(1, "Драма")), types = listOf(ValueDto("TV", "ТВ")), seasons = emptyList(), ageRatings = emptyList(), publishStatuses = emptyList(), productionStatuses = emptyList(), years = (1995..2027).toList()) }
        val loaded = 40 + rev * 10 % 50
        // без сети следующая страница не приходит: под сеткой «Повторить»
        val page = paged(many.take(loaded), 1948, loading = rev % 3 == 1)
        CatalogContent(UiState.Content(refs), CatalogFilter(), if (offline && !cold) page.copy(loading = false, error = "нет сети") else page, offline, actions)
    }
    @Test fun catalog() = check(leave = card) { Catalog() }
    @Test fun catalogBig() = check(1.3f, seed0 = 5, leave = card) { Catalog() }

    @Test fun search() = check(leave = card) {
        val actions = remember {
            object : SearchActions {
                override fun onKey(e: KeyboardEvent) = Unit
                override fun setText(text: String) = Unit
                override fun pick(query: String) = Unit
                override fun open(key: String) = Unit
                override fun retry() = Unit
                override fun clearHistory() = Unit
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
        SearchContent(TextInput("аниме"), KeyboardState(), emptyList(), if (cold) SearchResults("аниме", loading = true) else SearchResults("аниме", items = many.drop(rev % 3).take(30)), UiState.Loading, VoiceUi.Idle, voice, actions)
    }

    @Test fun franchise() = check(leave = card) {
        FranchiseContent(content(FranchiseDto(id = "f", name = "Серия", releases = many.take(40).mapIndexed { i, r -> FranchiseReleaseDto(i, r.id, r) })), {}, {})
    }

    @Test fun history() = check(leave = card) {
        val list = many.drop(rev % 3).take(40)
        val items = list.map { HistoryItemDto(id = it.id.toLong(), time = 300.0, isWatched = false, episodeId = "e${it.id}", episode = HistoryEpisodeDto("e${it.id}", ordinal = 1.0, duration = 1420, releaseId = it.id, release = it)) }
        MyContent(true, MyPage(MyTab.History, history = paged(items, 40, end = true)), emptyMap(), FavoriteSort.FreshDesc, null, MyActions(), offline)
    }
}
