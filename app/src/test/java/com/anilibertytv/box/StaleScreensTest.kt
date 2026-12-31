package com.anilibertytv.box

import okhttp3.OkHttpClient
import com.anilibertytv.box.core.diag.AppLog
import com.anilibertytv.box.core.prefetch.EpisodeStore
import com.anilibertytv.box.core.prefetch.DownloadLibrary
import android.app.Application
import android.os.Looper
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.anilibertytv.box.core.account.AccountStore
import com.anilibertytv.box.core.account.LibraryRepository
import com.anilibertytv.box.core.account.SessionRepository
import com.anilibertytv.box.core.account.SyncRepository
import com.anilibertytv.box.core.account.TokenHolder
import com.anilibertytv.box.core.data.CoverStore
import com.anilibertytv.box.core.data.ReleaseText
import com.anilibertytv.box.core.data.ReleaseTexts
import com.anilibertytv.box.core.data.DiskCache
import com.anilibertytv.box.core.data.FranchiseCovers
import com.anilibertytv.box.core.database.ProgressDatabase
import com.anilibertytv.box.core.datastore.UiPrefs
import com.anilibertytv.box.core.util.Freshness
import com.anilibertytv.box.core.util.UiState
import com.anilibertytv.box.feature.home.HomeViewModel
import com.anilibertytv.box.feature.schedule.ScheduleViewModel
import com.anilibertytv.box.feature.search.SearchViewModel
import com.anilibertytv.shared.account.AccountApi
import com.anilibertytv.shared.api.AniLibertyApi
import com.anilibertytv.shared.api.createHttpClient
import com.anilibertytv.shared.mirror.MirrorManager
import com.anilibertytv.shared.progress.LocalTimecode
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.headersOf
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.IOException
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * Приложение живёт в памяти и после выключения телевизора: назавтра главная и расписание должны
 * обновиться сами, а не показывать вчерашнее до перезапуска.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], application = Application::class)
class StaleScreensTest {
    private val context = ApplicationProvider.getApplicationContext<Application>()
    private val disk = DiskCache(context)
    private val prefs = UiPrefs(context)
    private val db = Room.inMemoryDatabaseBuilder(context, ProgressDatabase::class.java).allowMainThreadQueries().build()
    private val json = headersOf(HttpHeaders.ContentType, "application/json")

    /** Среда, 23:50. */
    private var now = at(2026, 12, 23, 23, 50)
    private fun at(y: Int, m: Int, d: Int, h: Int, min: Int) = LocalDateTime.of(y, m, d, h, min).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

    @Volatile private var release = 1
    @Volatile private var franchise = 1
    @Volatile private var online = true
    /** Серии аниме 5, какие есть на сервере. */
    @Volatile private var episodes = """{"id":"e12","ordinal":12,"sort_order":12}"""
    /** Этот запрос не отвечает, остальные в порядке. */
    @Volatile private var failing = ""
    /** Запрос расписания, пойманный здесь, ждёт — и падает, как только позволят. */
    @Volatile private var stuck: kotlinx.coroutines.CompletableDeferred<Unit>? = null
    @Volatile private var onSearch: suspend (String) -> Unit = {}
    private val asked = java.util.concurrent.CopyOnWriteArrayList<String>()

    private val client = createHttpClient(
        MockEngine { req ->
            val path = req.url.encodedPath.substringAfter("/v1")
            asked += path
            if (!online || path == failing) throw IOException("нет сети")
            if (path == "/anime/schedule/week") stuck?.also { stuck = null }?.let { it.await(); throw IOException("не дождались ответа") }
            val r = """{"id":$release,"alias":"a$release","name":{"main":"Аниме $release"},"publish_day":{"value":3},"year":2020,"season":{"value":"spring"}}"""
            when (path) {
                "/anime/releases/latest", "/anime/releases/recommended" -> respond("[$r]", headers = json)
                "/anime/schedule/now" -> respond("""{"today":[{"release":$r}]}""", headers = json)
                "/anime/schedule/week" -> respond("""[{"release":$r}]""", headers = json)
                "/anime/franchises/random" -> respond("""[{"id":"f${franchise++}","name":"Ф"}]""", headers = json)
                "/anime/catalog/releases" -> respond("""{"data":[$r],"meta":{"pagination":{"total":1,"count":1,"per_page":20,"current_page":1,"total_pages":1}}}""", headers = json)
                "/app/status" -> respond("{}", headers = json)
                "/anime/releases/list" -> respond(
                    if ("description" in req.url.parameters["include"].orEmpty()) """{"data":[{"id":7,"publish_day":{"value":3},"is_in_production":true,"episodes_total":12,"episodes":[{"id":"e1","ordinal":1}],"description":"Первая строка.\r\n\r\nВторая.","genres":[{"id":1,"name":"Экшен"},{"id":2,"name":"Драма"}]}]}"""
                    else """{"data":[{"id":5,"episodes":[$episodes]}]}""",
                    headers = json,
                )
                "/anime/releases/7" -> respond("""{"id":7,"alias":"a7","name":{"main":"Без кадра"}}""", headers = json)
                "/app/search/releases" -> {
                    val q = req.url.parameters["query"].orEmpty()
                    onSearch(q)
                    respond("""[{"id":${q.length},"alias":"$q","name":{"main":"$q"}}]""", headers = json)
                }
                else -> respond("[]", headers = json)
            }
        },
        "test",
    )
    private val mirrors = MirrorManager(listOf("https://aniliberty.top"))
    private val api = AniLibertyApi(client, mirrors)
    private val store = AccountStore(context, PlainCipher)
    private val tokens = TokenHolder(store)
    private val account = AccountApi(client, mirrors, tokens)
    private val session = SessionRepository(tokens, store, account)
    private val library = LibraryRepository(account, session, disk)
    private val progress = progressOf(db, viewers = session.viewer)

    @Before fun clean() { runBlocking { disk.clear() }; Freshness.clock = { now } }
    @After fun close() { Freshness.clock = System::currentTimeMillis; db.finish() }

    private fun until(what: String, block: () -> Boolean) {
        val end = System.nanoTime() + 8_000_000_000
        while (!block()) {
            if (System.nanoTime() > end) throw AssertionError("не дождались: $what; запросы: $asked; главная: ${lastHome?.state?.value.toString().take(600)}")
            shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(30)); Thread.sleep(10)
        }
    }

    private fun idle() = repeat(20) { shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(30)); Thread.sleep(10) }

    /** Для сообщения об ошибке: что было на главной, когда ждать перестали. */
    private var lastHome: HomeViewModel? = null

    private fun home() = HomeViewModel(
        api, progress, prefs, session, SyncRepository(context, progress, db.pending(), account, api, session), library, account, disk,
        CoverStore(api, disk), FranchiseCovers(api, disk), com.anilibertytv.box.core.data.ReleaseTexts(api, disk),
        DownloadLibrary(downloaderOf(context, EpisodeStore(context), api, disk, OkHttpClient(), AppLog(context)), progress), context,
    ).also { lastHome = it }
    private val HomeViewModel.data get() = (state.value as? UiState.Content)?.data

    @Test fun homeIsRereadNextDay() {
        val vm = home()
        until("главная") { vm.data?.latest?.map { it.id } == listOf(1) && vm.data?.offline == false }
        val shown = vm.data?.franchises
        release = 2

        // вернулись из плеера через 10 минут, ещё сегодня: лишнего запроса нет
        now += 5 * 60_000
        asked.clear()
        vm.onShown(); idle()
        assertFalse("лишний запрос: $asked", "/anime/releases/latest" in asked)

        // включили телевизор назавтра
        now = at(2026, 12, 24, 19, 0)
        vm.onShown()
        until("новая главная") { vm.data?.latest?.map { it.id } == listOf(2) && vm.data?.today?.map { it.release.id } == listOf(2) }
        assertTrue("другой день — другие франшизы", vm.data?.franchises != shown)
    }

    /** Закрыли без пяти полночь, открыли в пять минут первого: сохранённому 10 минут, но «Сегодня» в нём вчерашнее. */
    @Test fun homeSavedJustBeforeMidnight() {
        val caps = org.robolectric.shadows.ShadowNetworkCapabilities.newInstance()
        shadowOf(caps).addCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET)
        val cm = context.getSystemService(android.net.ConnectivityManager::class.java)
        shadowOf(cm).setNetworkCapabilities(cm.activeNetwork, caps)
        now = System.currentTimeMillis() // сохранение отмечает время по часам приставки
        val before = home()
        until("главная") { before.data?.today?.map { it.release.id } == listOf(1) }; idle()
        release = 2
        now += 24 * 3_600_000L
        val vm = home()
        until("новое «Сегодня»") { vm.data?.today?.map { it.release.id } == listOf(2) }
    }

    /** Подпись ряда сезона — по самим аниме, а не по календарю: в начале сезона показан ещё прошлый. */
    @Test fun seasonRowIsNamedByItsAnime() {
        val vm = home()
        until("главная") { vm.data?.season?.isNotEmpty() == true }
        assertEquals(com.anilibertytv.box.feature.home.SeasonKey(1, 2020), vm.data?.seasonKey)
    }

    /** Тихое обновление в тот же день: случайные ряды под рукой не меняются. */
    @Test fun randomRowsStayTheSameDay() {
        now = at(2026, 12, 23, 12, 0)
        val vm = home()
        until("главная") { vm.data?.franchises?.isNotEmpty() == true }
        val shown = vm.data?.franchises?.map { it.id }
        release = 2
        now += 40 * 60_000
        vm.onShown()
        until("новая главная") { vm.data?.latest?.map { it.id } == listOf(2) }
        assertEquals(shown, vm.data?.franchises?.map { it.id })
        assertEquals("«Рекомендуемые» тоже случайный", listOf(1), vm.data?.recommended?.map { it.id })
    }

    /** Последнюю вышедшую пересматривали и бросили: до новой серии — место пересмотра, вышла новая — она. */
    @Test fun newEpisodeAfterHalfRewatch() {
        val t = LocalTimecode("e12", 5, "a5", "Аниме 5", null, "12", null, null, 1400, 1400, true, System.currentTimeMillis())
        runBlocking { progress.save(t); progress.save(t.copy(positionSec = 300, watched = false, updatedAtMs = t.updatedAtMs + 1)); progress.save(t.copy(positionSec = 305, watched = false, updatedAtMs = t.updatedAtMs + 2)) }
        val vm = home()
        until("место пересмотра") { vm.continueWatching.value.map { it.episodeId to it.positionSec } == listOf("e12" to 305) }
        until("запрос серий") { "/anime/releases/list" in asked }; idle()
        assertEquals(listOf("e12"), vm.continueWatching.value.map { it.episodeId })

        episodes += """,{"id":"e13","ordinal":13,"sort_order":13}"""
        now = at(2026, 12, 30, 19, 0)
        vm.onShown()
        until("новая серия") { vm.continueWatching.value.map { it.episodeId } == listOf("e13") }
        // а теперь 12-ю включили снова, когда 13-я уже есть: продолжаем её
        runBlocking { progress.save(t.copy(positionSec = 400, watched = false, updatedAtMs = t.updatedAtMs + 3, nextEpisodeId = "e13", nextEpisodeNumber = "13")) }
        until("снова пересмотр") { vm.continueWatching.value.map { it.episodeId to it.positionSec } == listOf("e12" to 400) }
    }

    /** Последнюю вышедшую смотрят впервые и не досмотрели: новая её не обгоняет. */
    @Test fun unfinishedStaysWhenNewEpisodeIsOut() {
        val t = LocalTimecode("e12", 5, "a5", "Аниме 5", null, "12", null, null, 300, 1400, false, System.currentTimeMillis())
        runBlocking { progress.save(t) }
        episodes += """,{"id":"e13","ordinal":13,"sort_order":13}"""
        val vm = home()
        until("главная") { vm.data != null }; idle()
        assertEquals(listOf("e12" to 300), vm.continueWatching.value.map { it.episodeId to it.positionSec })
    }

    /** Досмотрели последнюю вышедшую серию — аниме из ряда ушло; через неделю вышла новая — вернулось с ней. */
    @Test fun newEpisodeReturnsToContinue() {
        val t = LocalTimecode("e12", 5, "a5", "Аниме 5", null, "12", null, null, 1400, 1400, true, System.currentTimeMillis())
        runBlocking { progress.save(t) }
        val vm = home()
        until("запрос серий") { "/anime/releases/list" in asked }; idle()
        assertEquals(emptyList<String>(), vm.continueWatching.value.map { it.episodeId })

        episodes += """,{"id":"e13","ordinal":13,"sort_order":13}"""
        now = at(2026, 12, 30, 19, 0)
        vm.onShown()
        until("новая серия") { vm.continueWatching.value.map { it.episodeId } == listOf("e13") }
        assertEquals("13", vm.continueWatching.value.single().episodeNumber)
        assertEquals("досмотренная не тронута", t.copy(nextEpisodeId = "e13", nextEpisodeNumber = "13"), runBlocking { progress.get("e12") })

        // следующая известна — больше не спрашиваем
        asked.clear()
        now = at(2026, 12, 31, 19, 0)
        vm.onShown()
        until("главная") { "/anime/releases/latest" in asked }; idle()
        assertFalse("лишний запрос: $asked", "/anime/releases/list" in asked)
    }

    @Test fun staleHomeWithoutInternetStays() {
        val vm = home()
        until("главная") { vm.data != null }
        online = false
        now = at(2026, 12, 24, 19, 0)
        vm.onShown()
        until("плашка") { vm.data?.offline == true }
        assertEquals(listOf(1), vm.data?.latest?.map { it.id })
        assertEquals("вчерашнее «Сегодня в расписании»", emptyList<Int>(), vm.data?.today?.map { it.release.id })
    }

    /** Главная из вчерашнего кеша без сети: «Сегодня в расписании» в ней — вчерашнее, ряда нет. */
    @Test fun savedYesterdayHasNoTodayRow() {
        now = System.currentTimeMillis()
        val first = home()
        until("главная") { first.data?.today?.isNotEmpty() == true }
        idle()
        online = false
        now += 26 * 60 * 60_000L
        val vm = home()
        until("плашка") { vm.data?.offline == true }
        assertEquals(listOf(1), vm.data?.latest?.map { it.id })
        assertEquals(emptyList<Int>(), vm.data?.today?.map { it.release.id })
    }

    /** Тихое обновление, и один из запросов не ответил: ряд остаётся прежним, а не исчезает. */
    @Test fun rowStaysWhenItsRequestFails() {
        now = at(2026, 12, 23, 12, 0)
        val vm = home()
        until("главная") { vm.data?.recommended?.isNotEmpty() == true }
        release = 2
        failing = "/anime/releases/recommended"
        now += 40 * 60_000
        vm.onShown()
        until("новая главная") { vm.data?.latest?.map { it.id } == listOf(2) }
        assertEquals(listOf(1), vm.data?.recommended?.map { it.id })
        assertEquals(listOf(2), vm.data?.today?.map { it.release.id })
    }

    /** Широкий кадр релиза узнаём раз в неделю — и когда его нет, и когда он прежний; без сети — снова через 5 минут. */
    @Test fun coverIsAskedOnceAWeek() {
        val covers = CoverStore(api, disk)
        fun count() = asked.count { it == "/anime/releases/7" }
        fun ask(times: Int) { covers.request(7); until("запрос $times") { count() == times }; idle() }
        online = false
        ask(1)
        covers.request(7); idle()
        assertEquals("сразу снова", 1, count())
        online = true
        now += 6 * 60_000
        ask(2)
        now += 24 * 60 * 60_000L
        covers.request(7); idle()
        assertEquals("кадра нет — уже знаем", 2, count())
        now += 8 * 24 * 60 * 60_000L
        ask(3)
        now += 24 * 60 * 60_000L
        covers.request(7); idle()
        assertEquals("проверили вчера", 3, count())
    }

    /** Описания «Продолжить просмотр»: один запрос на весь ряд, раз в неделю; без сети и после перезапуска — с диска. */
    @Test fun textsAreAskedOncePerRow() = runBlocking {
        val path = "/anime/releases/list"
        fun count() = asked.count { it == path }
        val texts = ReleaseTexts(api, disk)
        online = false
        texts.learn(listOf(7, 8))
        assertTrue(texts.texts.value.isEmpty())
        online = true
        asked.clear()
        texts.learn(listOf(7, 8))
        assertEquals(1, count())
        assertEquals(ReleaseText(listOf("Экшен", "Драма"), "Первая строка. Вторая.", now, day = 3), texts.texts.value[7])
        assertEquals("релиза в ответе нет — запомнили", ReleaseText(at = now), texts.texts.value[8])
        texts.learn(listOf(8, 7))
        assertEquals("уже знаем", 1, count())
        now += 25 * 60 * 60_000L
        texts.learn(listOf(8, 7))
        assertEquals("серии ещё выходят — день уточняем раз в сутки", 2, count())

        online = false
        now += 8 * 24 * 60 * 60_000L
        val again = ReleaseTexts(api, disk)
        again.learn(listOf(7, 8))
        assertEquals("без сети — прежнее", "Первая строка. Вторая.", again.texts.value[7]?.description)
    }

    @Test fun scheduleMovesToNextDay() {
        val vm = ScheduleViewModel(api, prefs, disk, context, session, library)
        fun ids() = (vm.week.value as? UiState.Content)?.data?.values?.flatten()?.map { it.release.id }
        until("расписание") { ids() == listOf(1) }
        assertEquals("среда", 3, vm.today.value)
        release = 2
        now = at(2026, 12, 24, 0, 10)
        vm.onShown()
        assertEquals("четверг", 4, vm.today.value)
        until("новое расписание") { ids() == listOf(2) }
    }

    /** Wi-Fi пропал посреди запроса и вернулся: новый запрос ответил, а старый потом упал — «Нет соединения» не нужно. */
    @Test fun lateFailureDoesNotShowOffline() {
        val old = kotlinx.coroutines.CompletableDeferred<Unit>()
        stuck = old
        val vm = ScheduleViewModel(api, prefs, disk, context, session, library)
        until("первый запрос ушёл") { stuck == null }
        vm.load(force = true)
        until("расписание") { vm.week.value is UiState.Content }
        old.complete(Unit); idle()
        assertFalse(vm.offline.value)
    }

    /** «Повторить» со старым текстом ответило позже, чем уже набранный новый запрос. */
    @Test fun lateRetryDoesNotReplaceResults() {
        val vm = SearchViewModel(api, prefs, androidx.lifecycle.SavedStateHandle())
        online = false
        vm.setText("ван")
        until("ошибка") { vm.results.value.error != null }
        online = true
        val slow = CompletableDeferred<Unit>()
        onSearch = { if (it == "ван") slow.await() }
        vm.retry()
        until("повтор ушёл") { asked.count { it == "/app/search/releases" } >= 2 }
        vm.setText("ванпис")
        until("новые результаты") { vm.results.value.query == "ванпис" && vm.results.value.items.isNotEmpty() }
        slow.complete(Unit)
        idle()
        assertEquals("ванпис", vm.results.value.query)
    }

    /** Система закрыла приложение в фоне, экран восстановился: набранный запрос и его результаты на месте. */
    @Test fun searchTextSurvivesProcessDeath() {
        val handle = androidx.lifecycle.SavedStateHandle()
        val vm = SearchViewModel(api, prefs, handle)
        vm.setText("ванпис")
        until("результаты") { vm.results.value.items.isNotEmpty() }
        val back = SearchViewModel(api, prefs, androidx.lifecycle.SavedStateHandle(handle.keys().associateWith { handle.get<Any>(it) }))
        assertEquals("ванпис", back.input.value.text)
        until("результаты снова") { back.results.value.query == "ванпис" && back.results.value.items.isNotEmpty() }
    }

    /** То же для фильтров каталога: и чипы, и сам запрос. */
    @Test fun catalogFilterSurvivesProcessDeath() {
        val handle = androidx.lifecycle.SavedStateHandle()
        val content = com.anilibertytv.box.core.data.ContentRepository(api, disk)
        val lucky = com.anilibertytv.box.core.data.LuckyReleases(api)
        val vm = com.anilibertytv.box.feature.catalog.CatalogViewModel(api, content, lucky, handle)
        vm.update { it.copy(genres = setOf(8), yearFrom = 2020) }
        idle()
        val back = com.anilibertytv.box.feature.catalog.CatalogViewModel(api, content, lucky, androidx.lifecycle.SavedStateHandle(handle.keys().associateWith { handle.get<Any>(it) }))
        assertEquals(vm.filter.value, back.filter.value)
        assertEquals(setOf(8), back.filter.value.genres)
    }
}
