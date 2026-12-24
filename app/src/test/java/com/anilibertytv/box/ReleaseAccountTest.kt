package com.anilibertytv.box

import android.app.Application
import android.os.Looper
import androidx.lifecycle.SavedStateHandle
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.anilibertytv.box.core.account.AccountStore
import com.anilibertytv.box.core.account.LibraryRepository
import com.anilibertytv.box.core.account.SessionRepository
import com.anilibertytv.box.core.account.SyncRepository
import com.anilibertytv.box.core.account.TokenHolder
import com.anilibertytv.box.core.ads.AdsRepository
import com.anilibertytv.box.core.data.ContentRepository
import com.anilibertytv.box.core.data.CoverStore
import com.anilibertytv.box.core.data.DiskCache
import com.anilibertytv.box.core.database.ProgressDatabase
import com.anilibertytv.box.core.database.ProgressRepository
import com.anilibertytv.box.core.datastore.UiPrefs
import com.anilibertytv.box.core.util.UiState
import com.anilibertytv.box.core.diag.AppLog
import com.anilibertytv.box.core.prefetch.EpisodeStore
import com.anilibertytv.box.core.prefetch.PlaybackWarmup
import com.anilibertytv.box.feature.release.ReleaseViewModel
import com.anilibertytv.shared.account.AccountApi
import com.anilibertytv.shared.api.AniLibertyApi
import com.anilibertytv.shared.api.createHttpClient
import com.anilibertytv.shared.mirror.MirrorManager
import com.anilibertytv.shared.progress.LocalTimecode
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.IOException

/** Аккаунт на странице аниме: счётчик ♥ и своя оценка, когда ответы приходят не по порядку или не сразу. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], application = Application::class)
class ReleaseAccountTest {
    private val context = ApplicationProvider.getApplicationContext<Application>()
    private val json = headersOf(HttpHeaders.ContentType, "application/json")
    private val store = AccountStore(context, PlainCipher)
    private val disk = DiskCache(context)
    private val db = Room.inMemoryDatabaseBuilder(context, ProgressDatabase::class.java).allowMainThreadQueries().build()

    @Volatile private var accountOnline = true
    /** Отвечают ли «Похожие» и франшиза; [added] — счётчик сайта, по нему видно, что страница новая. */
    @Volatile private var restOnline = true
    @Volatile private var added = 100
    @Volatile private var score = 8
    @Volatile private var onRating: suspend () -> Unit = {}
    @Volatile private var seen = "[]"
    /** Запрос страницы аниме, пойманный здесь, ждёт — и падает, как только позволят. */
    @Volatile private var stuck: CompletableDeferred<Unit>? = null
    private val favorites = CompletableDeferred<String>()
    /** Сколько раз «быстрый старт» брал список серии. */
    private val warmed = java.util.concurrent.atomic.AtomicInteger(0)

    private val client = createHttpClient(
        MockEngine { req ->
            val path = req.url.encodedPath
            if (path.endsWith("/anime/releases/9")) stuck?.also { stuck = null }?.let { it.await(); throw IOException("не дождались ответа") }
            if (!accountOnline && ("/users/me/" in path || path.endsWith("/rating"))) throw IOException("нет сети")
            val rest = path.endsWith("/recommended") || "/franchises/release/" in path
            if (!restOnline && rest) throw IOException("не ответил")
            when {
                path.endsWith("/recommended") -> respond("""[{"id":11,"alias":"a11"}]""", HttpStatusCode.OK, json)
                "/franchises/release/" in path -> respond("""[{"id":"f1","name":"Франшиза"}]""", HttpStatusCode.OK, json)
                path.endsWith("/me/profile") -> respond("""{"id":7,"nickname":"Animeshnik"}""", HttpStatusCode.OK, json)
                path.endsWith("/favorites/ids") -> respond(favorites.await(), HttpStatusCode.OK, json)
                path.endsWith("/anime/releases/9") -> respond("""{"id":9,"alias":"alias","added_in_users_favorites":$added,"episodes":[{"id":"e1","ordinal":1,"duration":1400,"hls_720":"https://cache.libria.fun/videos/media/ts/9/1/720/abc.m3u8"}]}""", HttpStatusCode.OK, json)
                path.endsWith("/releases/9/rating") -> { val s = score; onRating(); respond("""{"release_id":9,"score":$s}""", HttpStatusCode.OK, json) }
                path.endsWith("/releases/9/episodes/timecodes") -> respond(seen, HttpStatusCode.OK, json)
                else -> respond("[]", HttpStatusCode.OK, json)
            }
        },
        "test",
    )

    private lateinit var progress: ProgressRepository
    private val vm by lazy {
        val mirrors = MirrorManager(listOf("https://aniliberty.top"))
        val api = AniLibertyApi(client, mirrors)
        val tokens = TokenHolder(store)
        val account = AccountApi(client, mirrors, tokens)
        val session = SessionRepository(tokens, store, account)
        progress = progressOf(db, viewers = session.viewer)
        val log = AppLog(context)
        val noNet = OkHttpClient.Builder().addInterceptor {
            if (it.request().url.encodedPath.endsWith(".m3u8")) warmed.incrementAndGet()
            throw IOException("нет сети")
        }.build()
        val episodes = EpisodeStore(context)
        ReleaseViewModel(
            SavedStateHandle(mapOf("idOrAlias" to "9")), api, progress, ContentRepository(api, disk),
            LibraryRepository(account, session, disk), SyncRepository(context, progress, db.pending(), account, api, session), session,
            disk, PlaybackWarmup(context, episodes, UiPrefs(context), log, noNet), CoverStore(api, disk),
            AdsRepository(context, api, noNet, session, log), downloaderOf(context, episodes, api, disk, noNet, log), context,
        )
    }

    @Before fun signedIn() = runBlocking { disk.clear(); store.setToken("t"); Unit }
    @After fun close() = db.finish()

    private fun until(what: String, block: () -> Boolean) {
        val end = System.currentTimeMillis() + 8_000
        while (!block()) {
            if (System.currentTimeMillis() > end) throw AssertionError("не дождались: $what; ${vm.account.value}")
            shadowOf(Looper.getMainLooper()).idle(); Thread.sleep(20)
        }
    }

    /** С главного экрана ТВ страница открывается раньше, чем приходит список избранного. */
    @Test fun counterDoesNotCountViewerTwice() {
        until("страница") { vm.state.value is UiState.Content && vm.account.value.signedIn }
        until("счётчик сайта") { vm.account.value.favorites == 100 }
        favorites.complete("[9]")
        until("♥ стоит") { vm.account.value.favorite }
        assertEquals("зритель уже учтён сайтом", 100, vm.account.value.favorites)

        vm.toggleFavorite()
        until("♥ снято") { !vm.account.value.favorite }
        assertEquals(99, vm.account.value.favorites)
    }

    /** Wi-Fi пропал посреди запроса и вернулся: новый запрос ответил, а старый потом упал — «Нет соединения» не нужно. */
    @Test fun lateFailureDoesNotShowOffline() {
        fun page() = (vm.state.value as? UiState.Content)?.data
        until("страница") { page() != null }
        val old = CompletableDeferred<Unit>()
        stuck = old
        vm.load(force = true)
        until("первый запрос ушёл") { stuck == null }
        added = 200
        vm.load(force = true)
        until("второй ответил") { page()?.release?.favorites == 200 }
        old.complete(Unit)
        repeat(20) { shadowOf(Looper.getMainLooper()).idle(); Thread.sleep(20) }
        assertEquals(false, page()?.offline)
    }

    /** Страницу перечитали, а «Похожие» и франшиза не ответили: ряды остаются, как были. */
    @Test fun rowsStayWhenOnlyPartIsRefreshed() {
        fun page() = (vm.state.value as? UiState.Content)?.data
        until("страница") { page() != null }
        restOnline = false
        added = 200
        vm.load(force = true)
        until("страница перечитана") { page()?.release?.favorites == 200 }
        assertEquals(listOf(11), page()?.similar?.map { it.id })
        assertEquals("f1", page()?.franchise?.id)
    }

    /** Телевизор проснулся на странице аниме, а серию за это время смотрели с телефона. */
    @Test fun phoneProgressAppearsWhenPageIsShownAgain() {
        until("оценка") { vm.account.value.rating == 8 }
        score = 5
        seen = """[{"release_episode_id":"e1","time":700,"is_watched":false,"updated_at":"2030-01-01T00:00:00+00:00"}]"""
        com.anilibertytv.box.core.util.Freshness.clock = { System.currentTimeMillis() + 5 * 60_000 }
        try { vm.onShown() } finally { com.anilibertytv.box.core.util.Freshness.clock = System::currentTimeMillis }
        until("прогресс с телефона") { vm.timecodes.value["e1"]?.positionSec == 700 }
        until("оценка с телефона") { vm.account.value.rating == 5 }
    }

    /** Плеер пишет место каждые 5 с, а страница осталась под ним: «быстрый старт» качал всю серию второй раз. */
    @Test fun nothingIsPreparedUnderPlayer() {
        fun watchedTo(sec: Int) {
            runBlocking { progress.save(LocalTimecode("e1", 9, "alias", "Аниме", null, "1", null, null, sec, 1400, false, System.currentTimeMillis())) }
            until("место $sec") { vm.timecodes.value["e1"]?.positionSec == sec }
            repeat(10) { shadowOf(Looper.getMainLooper()).idle(); Thread.sleep(20) }
        }
        until("страница") { vm.state.value is UiState.Content }
        vm.onShown()
        until("старт готовится") { warmed.get() == 1 }
        vm.onHidden()
        listOf(100, 105, 110, 115).forEach(::watchedTo)
        assertEquals("под плеером", 1, warmed.get())
        // вернулись: главная кнопка — уже с нового места
        vm.onShown()
        until("старт с нового места") { warmed.get() == 2 }
    }

    /** Оценку поставили раньше, чем пришла прежняя: новая остаётся. */
    @Test fun lateRatingDoesNotReplacePressed() {
        val answer = CompletableDeferred<Unit>()
        val asked = CompletableDeferred<Unit>()
        onRating = { onRating = {}; asked.complete(Unit); answer.await() }
        until("оценку спросили") { vm.state.value is UiState.Content && asked.isCompleted }
        score = 10
        vm.setRating(10)
        until("новая оценка") { vm.account.value.rating == 10 }
        answer.complete(Unit)
        repeat(20) { shadowOf(Looper.getMainLooper()).idle(); Thread.sleep(20) }
        assertEquals(10, vm.account.value.rating)
    }

    /** Аккаунт не ответил при открытии: со следующей загрузкой страницы оценка появляется. */
    @Test fun ratingComesAfterFailure() {
        accountOnline = false
        until("страница") { vm.state.value is UiState.Content && vm.account.value.signedIn }
        repeat(20) { shadowOf(Looper.getMainLooper()).idle(); Thread.sleep(20) }
        assertEquals(null, vm.account.value.rating)

        accountOnline = true
        vm.load(force = true)
        until("своя оценка") { vm.account.value.rating == 8 }
    }
}
