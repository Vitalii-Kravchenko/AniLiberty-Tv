package com.anilibertytv.box

import android.app.Application
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.anilibertytv.box.core.account.AccountStore
import com.anilibertytv.box.core.account.LibraryRepository
import com.anilibertytv.box.core.account.SessionRepository
import com.anilibertytv.box.core.account.SyncRepository
import com.anilibertytv.box.core.account.TokenHolder
import com.anilibertytv.box.core.database.PendingTimecodeEntity
import com.anilibertytv.box.core.database.ProgressDatabase
import com.anilibertytv.box.core.database.ProgressRepository
import com.anilibertytv.box.core.data.DiskCache
import com.anilibertytv.box.core.database.Viewer
import com.anilibertytv.box.feature.screensaver.ScreensaverRepository
import com.anilibertytv.shared.account.AccountApi
import com.anilibertytv.shared.api.AniLibertyApi
import com.anilibertytv.shared.mirror.MirrorManager
import com.anilibertytv.shared.api.createHttpClient
import com.anilibertytv.shared.progress.LocalTimecode
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.OutgoingContent
import io.ktor.http.headersOf
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowNetworkCapabilities
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap

/**
 * История просмотра у гостя и у каждого аккаунта своя: на экранах и на сайте. Раньше просмотр гостя
 * после входа уходил в аккаунт, а оттуда — в следующий.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], application = Application::class)
class OwnHistoryTest {
    private val context = ApplicationProvider.getApplicationContext<Application>()
    private val json = headersOf(HttpHeaders.ContentType, "application/json")
    private val store = AccountStore(context, PlainCipher)
    private val db = Room.inMemoryDatabaseBuilder(context, ProgressDatabase::class.java).allowMainThreadQueries().build()

    /** Два аккаунта: токен → id. */
    private val ids = mapOf("anna" to 7, "boris" to 8)

    /** Что лежит в аккаунтах на сайте: токен → серия → секунда. */
    private val site = ConcurrentHashMap(ids.keys.associateWith { ConcurrentHashMap<String, Int>() })

    @Volatile private var online = true
    @Volatile private var closed = false
    @Volatile private var onProfile: suspend () -> Unit = {}
    @Volatile private var onHistory: suspend (String) -> Unit = {}

    @Volatile private var onFavorites: suspend () -> Unit = {}

    private val client = createHttpClient(
        MockEngine { req ->
            if (!online) throw IOException("нет сети")
            val path = req.url.encodedPath
            val who = req.headers[HttpHeaders.Authorization]?.removePrefix("Bearer ")
            val mine = who?.let { site[it] }
            val body = (req.body as? OutgoingContent.ByteArrayContent)?.bytes()?.decodeToString().orEmpty()
            when {
                closed && "/me/" in path -> respond("""{"message":"This action is unauthorized."}""", HttpStatusCode.Forbidden, json)
                path.endsWith("/me/profile") -> { onProfile(); respond("""{"id":${ids[who]},"nickname":"$who"}""", HttpStatusCode.OK, json) }
                path.endsWith("/views/timecodes") && req.method == HttpMethod.Post -> {
                    Regex("\\{[^}]*}").findAll(body).forEach { m ->
                        val ep = Regex("\"release_episode_id\":\"(.+?)\"").find(m.value)!!.groupValues[1]
                        mine!![ep] = Regex("\"time\":(\\d+)").find(m.value)!!.groupValues[1].toInt()
                    }
                    respond("{}", HttpStatusCode.OK, json)
                }
                path.endsWith("/views/history") -> {
                    val data = mine!!.entries.joinToString(",") { (ep, sec) ->
                        """{"release_episode_id":"$ep","time":$sec,"is_watched":false,"updated_at":"2026-12-01T00:00:00+00:00","release_episode":
                            {"id":"$ep","ordinal":1,"duration":1400,"release_id":${ep.hashCode()},"release":{"id":${ep.hashCode()},"alias":"$ep"}}}"""
                    }
                    onHistory(who)
                    respond("""{"data":[$data],"meta":{"pagination":{"total":1,"current_page":1,"total_pages":1}}}""", HttpStatusCode.OK, json)
                }
                path.endsWith("/favorites/ids") -> { onFavorites(); respond("[${ids[who]}]", HttpStatusCode.OK, json) }
                path.endsWith("/me/favorites/releases") -> respond(
                    """{"data":[{"id":${ids[who]},"alias":"$who","poster":{"src":"/$who.jpg"}}],"meta":{"pagination":{"total":1,"current_page":1,"total_pages":1}}}""",
                    HttpStatusCode.OK, json,
                )
                else -> respond("[]", HttpStatusCode.OK, json)
            }
        },
        "test",
    )

    /** Приложение запустили: всё, что живёт в памяти, — новое. */
    private inner class Launch {
        private val tokens = TokenHolder(store)
        private val mirrors = MirrorManager(listOf("https://aniliberty.top"))
        private val api = AccountApi(client, mirrors, tokens)
        private val content = AniLibertyApi(client, mirrors)
        val session = SessionRepository(tokens, store, api)
        val progress = ProgressRepository(db.timecodes(), viewers = session.viewer)
        val sync = SyncRepository(context, progress, db.pending(), api, content, session)
        val library by lazy { LibraryRepository(api, session, DiskCache(context)) }
        val saver by lazy { ScreensaverRepository(content, api, session, progress, DiskCache(context), context) }

        /** «Продолжить просмотр» на экране. */
        suspend fun row() = progress.continueWatching.first().map { it.episodeId }.toSet()

        suspend fun signIn(token: String) {
            session.signIn(token)
            until("вошёл $token") { progress.current.value == ids[token] }
        }

        suspend fun signOut() {
            sync.signOut()
            until("вышли") { progress.current.value == Viewer.GUEST }
        }
    }

    @Before fun guest() = runBlocking { store.setToken(null) }
    @After fun close() { runBlocking { store.setToken(null) }; db.close() }

    private suspend fun until(what: String, block: suspend () -> Boolean) = runCatching { withTimeout(8_000) { while (!block()) delay(20) } }
        .getOrElse { throw AssertionError("не дождались: $what; на сайте $site") }

    private fun code(ep: String, sec: Int = 600) =
        LocalTimecode(ep, ep.hashCode(), ep, "Аниме $ep", null, "1", null, null, sec, 1400, false, System.currentTimeMillis())

    /** Всё, что могло бы уйти, ушло. */
    private suspend fun Launch.settled() { sync.flush(); sync.pullRecent(force = true); delay(300); sync.flush() }

    @Test fun guestHistoryStaysWithGuest() = runBlocking {
        site.getValue("anna")["site"] = 300
        val app = Launch()
        app.progress.save(code("guest"))
        assertEquals(setOf("guest"), app.row())

        app.signIn("anna"); app.settled()
        assertEquals("в аккаунте — только его", setOf("site"), app.row())
        assertEquals(null, app.progress.get("guest"))
        assertEquals("на сайт просмотр гостя не ушёл", setOf("site"), site.getValue("anna").keys.toSet())

        app.progress.save(code("anna")); app.settled()
        assertEquals(setOf("site", "anna"), site.getValue("anna").keys.toSet())
        app.signOut()
        assertEquals("гость снова видит своё", setOf("guest"), app.row())
    }

    /** Вошли в тот же аниме и ту же серию: места не смешиваются. */
    @Test fun sameEpisodeHasTwoPlaces() = runBlocking {
        val app = Launch()
        app.progress.save(code("ep", 900))
        app.signIn("anna")
        assertEquals(null, app.progress.get("ep"))
        app.progress.save(code("ep", 200)); app.settled()
        assertEquals(200, site.getValue("anna")["ep"])
        app.signOut()
        assertEquals(900, app.progress.get("ep")?.positionSec)
        // «Сбросить прогресс» гостя не трогает аккаунт
        app.progress.delete("ep")
        app.signIn("anna")
        assertEquals(200, app.progress.get("ep")?.positionSec)
    }

    @Test fun accountsDoNotShareHistory() = runBlocking {
        val app = Launch()
        app.signIn("anna")
        app.progress.save(code("a")); app.settled()
        app.signOut()
        app.signIn("boris")
        assertEquals(emptySet<String>(), app.row())
        app.progress.save(code("b")); app.settled()
        assertEquals(setOf("b"), app.row())
        assertEquals(setOf("b"), site.getValue("boris").keys.toSet())
        assertEquals(setOf("a"), site.getValue("anna").keys.toSet())
        app.signOut()
        assertEquals("гость не смотрел ничего", emptySet<String>(), app.row())
        app.signIn("anna")
        assertEquals(setOf("a"), app.row())
    }

    /** Смотрели без интернета и вышли: неотправленное ждёт своего аккаунта и в чужой не попадает. */
    @Test fun unsentWaitsForItsAccount() = runBlocking {
        val app = Launch()
        app.signIn("anna")
        online = false
        app.progress.save(code("a"))
        until("в очереди") { db.pending().ids(7) == listOf("a") }
        app.signOut()
        online = true
        app.signIn("boris"); app.settled()
        assertEquals(emptySet<String>(), site.getValue("boris").keys.toSet())
        app.signOut()
        app.signIn("anna")
        until("ушло в свой") { site.getValue("anna")["a"] == 600 }
    }

    /** Запуск без интернета сразу после входа, номер аккаунта ещё неизвестен: гостя не показываем, просмотр не теряем. */
    @Test fun unknownAccountIsNotGuest() = runBlocking {
        val app = Launch()
        app.progress.save(code("guest"))
        val answer = CompletableDeferred<Unit>()
        onProfile = { answer.await() }
        app.session.signIn("anna")
        until("вошли") { app.progress.current.value == Viewer.UNNAMED }
        assertEquals(emptySet<String>(), app.row())
        app.progress.save(code("a"))
        answer.complete(Unit)
        until("номер пришёл") { app.progress.current.value == 7 }
        assertEquals(setOf("a"), app.row())
        app.settled()
        assertEquals(setOf("a"), site.getValue("anna").keys.toSet())
        app.signOut()
        assertEquals(setOf("guest"), app.row())
    }

    /** Сессию закрыли на сайте посреди серии: место остаётся в аккаунте, у гостя серии нет. */
    @Test fun sessionClosedDuringEpisode() = runBlocking {
        val app = Launch()
        app.signIn("anna"); app.settled()
        val viewer = app.progress.viewer()
        closed = true
        app.session.refreshProfile()
        until("гость") { app.progress.current.value == Viewer.GUEST }
        app.progress.save(code("a", 700), viewer)
        assertEquals(emptySet<String>(), app.row())
        closed = false
        app.signIn("anna")
        assertEquals(700, app.progress.get("a")?.positionSec)
        until("и на сайте") { site.getValue("anna")["a"] == 700 }
    }

    /** Ответ прежнего аккаунта пришёл, когда вошли уже в другой. */
    @Test fun lateAnswerIsNotForNewAccount() = runBlocking {
        site.getValue("anna")["a"] = 300
        val asked = CompletableDeferred<Unit>()
        val answer = CompletableDeferred<Unit>()
        onHistory = { if (it == "anna") { asked.complete(Unit); answer.await() } }
        val app = Launch()
        app.signIn("anna")
        withTimeout(8_000) { asked.await() }
        app.signOut()
        app.signIn("boris")
        answer.complete(Unit)
        delay(500)
        assertEquals(emptySet<String>(), app.row())
        assertEquals(emptySet<String>(), site.getValue("boris").keys.toSet())
    }

    /** Список ♥ пришёл, когда уже вышли: у гостя ♥ нет. */
    @Test fun lateFavoritesAreNotForGuest() = runBlocking {
        val asked = CompletableDeferred<Unit>()
        val answer = CompletableDeferred<Unit>()
        val app = Launch()
        app.library
        app.signIn("anna")
        until("♥ аккаунта") { app.library.favorites.value == setOf(7) }
        onFavorites = { onFavorites = {}; asked.complete(Unit); answer.await() }
        app.library.launch { refresh() }
        withTimeout(8_000) { asked.await() }
        app.signOut()
        until("♥ убраны") { app.library.favorites.value.isEmpty() }
        answer.complete(Unit)
        delay(500)
        assertEquals(emptySet<Int>(), app.library.favorites.value)
        app.signIn("boris")
        until("♥ другого") { app.library.favorites.value == setOf(8) }
    }

    /** Заставка держит список час: после смены аккаунта она не показывает «Моё» прежнего. */
    @Test fun saverFollowsAccount() = runBlocking {
        val cm = context.getSystemService(ConnectivityManager::class.java)
        val caps = ShadowNetworkCapabilities.newInstance()
        shadowOf(caps).addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        shadowOf(cm).setNetworkCapabilities(cm.activeNetwork, caps)
        val app = Launch()
        app.signIn("anna")
        assertEquals(listOf(7), app.saver.items(frames = false).map { it.releaseId })
        app.signOut()
        app.signIn("boris")
        assertEquals(listOf(8), app.saver.items(frames = false).map { it.releaseId })
    }

    /** После перезапуска приложения — тот же зритель и та же история, даже без интернета. */
    @Test fun restartKeepsOwner() = runBlocking {
        val first = Launch()
        first.progress.save(code("guest"))
        first.signIn("anna")
        first.progress.save(code("a"))
        until("профиль на диске") { store.profile()?.id == 7 }
        online = false
        val second = Launch()
        until("история") { second.row() == setOf("a") }
    }

    /** Обновление с 0.8.29: общая история остаётся у того, кто вошёл, и второй раз в аккаунт не уходит. */
    @Test fun oldSharedHistory() = runBlocking {
        db.timecodes().upsert(com.anilibertytv.box.core.database.TimecodeEntity.from(code("old"), Viewer.BEFORE))
        db.pending().upsert(listOf(PendingTimecodeEntity(Viewer.BEFORE, "old", 600, false, System.currentTimeMillis())))
        val app = Launch()
        until("гостю") { app.row() == setOf("old") }
        app.signIn("boris"); app.settled()
        assertEquals(emptySet<String>(), app.row())
        assertEquals(emptySet<String>(), site.getValue("boris").keys.toSet())
    }
}
