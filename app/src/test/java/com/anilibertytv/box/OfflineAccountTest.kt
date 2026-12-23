package com.anilibertytv.box

import android.app.Application
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.anilibertytv.box.core.account.AccountStore
import com.anilibertytv.box.core.account.LibraryRepository
import com.anilibertytv.box.core.account.Session
import com.anilibertytv.box.core.account.SessionRepository
import com.anilibertytv.box.core.account.SyncRepository
import com.anilibertytv.box.core.account.TokenCipher
import com.anilibertytv.box.core.account.TokenHolder
import com.anilibertytv.box.core.data.DiskCache
import com.anilibertytv.box.core.database.PendingTimecodeEntity
import com.anilibertytv.box.core.database.ProgressDatabase
import com.anilibertytv.box.core.database.ProgressRepository
import com.anilibertytv.shared.account.ProfileDto
import com.anilibertytv.shared.account.AccountApi
import com.anilibertytv.shared.account.CollectionType
import com.anilibertytv.shared.api.AniLibertyApi
import com.anilibertytv.shared.api.createHttpClient
import com.anilibertytv.shared.mirror.MirrorManager
import com.anilibertytv.shared.progress.LocalTimecode
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.OutgoingContent
import io.ktor.http.headersOf
import java.io.IOException
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** Вошедший зритель без интернета: избранное видно, сброс прогресса не теряется, очередь не застревает. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], application = Application::class)
class OfflineAccountTest {
    private val context = ApplicationProvider.getApplicationContext<Application>()
    private val json = headersOf(HttpHeaders.ContentType, "application/json")
    private val store = AccountStore(context, PlainCipher)
    private val disk = DiskCache(context)
    private val db = Room.inMemoryDatabaseBuilder(context, ProgressDatabase::class.java).allowMainThreadQueries().build()
    /** История аккаунта 7 мимо приложения: что было на приставке до запуска и что стало. */
    private val progress = ProgressRepository(db.timecodes(), viewers = flowOf(7))

    @Volatile private var online = true
    /** Сессию закрыли на сайте. */
    @Volatile private var closed = false
    @Volatile private var favorites = "[1,2]"
    @Volatile private var history = "[]"
    @Volatile private var onHistory: suspend () -> Unit = {}
    @Volatile private var onFavorites: suspend () -> Unit = {}
    /** ♥ ставят (true) или снимают (false): сервер ещё не ответил. */
    @Volatile private var onHeart: suspend (Boolean) -> Unit = {}
    @Volatile private var onLogout: suspend () -> Unit = {}
    @Volatile private var onProfile: suspend () -> Unit = {}
    /** Отправленное в аккаунт: «DELETE a b», «POST c». */
    private val sent = CopyOnWriteArrayList<String>()

    private val client = createHttpClient(
        MockEngine { req ->
            if (!online) throw IOException("нет сети")
            val path = req.url.encodedPath
            val body = (req.body as? OutgoingContent.ByteArrayContent)?.bytes()?.decodeToString().orEmpty()
            when {
                closed && "/me/" in path -> respond("""{"message":"This action is unauthorized."}""", HttpStatusCode.Forbidden, json)
                path.endsWith("/auth/logout") -> { onLogout(); respond("{}", HttpStatusCode.OK, json) }
                path.endsWith("/me/profile") -> { onProfile(); respond("""{"id":7,"nickname":"Animeshnik"}""", HttpStatusCode.OK, json) }
                path.endsWith("/favorites/ids") -> { val answer = favorites; onFavorites(); respond(answer, HttpStatusCode.OK, json) }
                path.endsWith("/me/favorites") -> {
                    val add = req.method == HttpMethod.Post
                    onHeart(add)
                    favorites = if (add) "[1,2,5]" else "[1,2]"
                    respond("{}", HttpStatusCode.OK, json)
                }
                path.endsWith("/collections/ids") -> respond("""[[2,"WATCHING"],[7,"PLANNED"]]""", HttpStatusCode.OK, json)
                path.endsWith("/views/timecodes") && req.method != HttpMethod.Get -> {
                    if ("\"gone\"" in body) return@MockEngine respond("{}", HttpStatusCode.UnprocessableEntity, json)
                    sent += req.method.value + Regex("\"release_episode_id\":\"(.+?)\"").findAll(body).joinToString("") { " " + it.groupValues[1] }
                    respond("{}", HttpStatusCode.OK, json)
                }
                path.endsWith("/views/history") -> {
                    // ответ собран до того, как дошло удаление: он ещё старый
                    val answer = if ("DELETE a" in sent) "[]" else history
                    onHistory()
                    respond("""{"data":$answer,"meta":{"pagination":{"total":1,"count":1,"per_page":40,"current_page":1,"total_pages":1}}}""", HttpStatusCode.OK, json)
                }
                else -> respond("[]", HttpStatusCode.OK, json)
            }
        },
        "test",
    )

    /** Приложение запустили: всё, что живёт в памяти, — новое. */
    private inner class Launch(cipher: TokenCipher = PlainCipher) {
        val back = MutableSharedFlow<Unit>()
        val tokens = TokenHolder(AccountStore(context, cipher))
        private val api = AccountApi(client, MirrorManager(listOf("https://aniliberty.top")), tokens)
        val session = SessionRepository(tokens, store, api)
        val library by lazy { LibraryRepository(api, session, disk, back) }
        val progress = ProgressRepository(db.timecodes(), viewers = session.viewer)
        val sync by lazy { SyncRepository(context, progress, db.pending(), api, AniLibertyApi(client, MirrorManager(listOf("https://aniliberty.top"))), session) }
    }

    @Before fun signedIn() = runBlocking { disk.clear(); store.setToken("t"); Unit }
    @After fun close() = db.close()

    private suspend fun until(what: String, block: suspend () -> Boolean) = runCatching { withTimeout(8_000) { while (!block()) delay(20) } }
        .getOrElse { throw AssertionError("не дождались: $what; ушло $sent, в очереди ${db.pending().all(7)}") }

    private fun code(id: String, at: Long = System.currentTimeMillis()) =
        LocalTimecode(id, 9, "alias", "Аниме", null, "1", null, null, 600, 1400, false, at)

    @Test fun favoritesAreShownWithoutInternet() = runBlocking {
        val first = Launch()
        until("избранное с сервера") { first.library.favorites.value == setOf(1, 2) && first.library.collections.value.size == 2 }
        until("оно на диске") { disk.read("my:ids", kotlinx.serialization.json.JsonElement.serializer()) != null }

        online = false
        val second = Launch()
        until("избранное с диска") { second.library.favorites.value == setOf(1, 2) }
        until("коллекции с диска") { second.library.collections.value == mapOf(2 to CollectionType.Watching, 7 to CollectionType.Planned) }

        // за это время на сайте добавили ещё одно: сеть вернулась — оно появляется без перезапуска
        favorites = "[1,2,3]"; online = true
        until("подписка на сеть") { second.back.subscriptionCount.value > 0 }
        until("избранное после возвращения сети") { second.back.emit(Unit); delay(100); second.library.favorites.value == setOf(1, 2, 3) }
    }

    /** Сняли ♥, а сессия уже закрыта на сайте: гость без чужих ♥ и без «Проверьте интернет». */
    @Test fun heartOfClosedSessionIsGone() = runBlocking {
        val app = Launch()
        until("избранное с сервера") { app.library.favorites.value == setOf(1, 2) && app.library.collections.value.size == 2 }
        var failures = 0
        val watch = launch(kotlinx.coroutines.Dispatchers.Default) { app.library.failures.collect { failures++ } }
        until("подписка") { (app.library.failures as MutableSharedFlow).subscriptionCount.value > 0 }
        closed = true
        app.library.launch { toggleFavorite(1) }
        until("гость") { app.session.session.value is com.anilibertytv.box.core.account.Session.Guest && app.library.collections.value.isEmpty() }
        delay(300)
        assertEquals(emptySet<Int>(), app.library.favorites.value)
        assertEquals(0, failures)
        watch.cancel()
    }

    /** ♥ нажали, пока ответ со старым списком был в пути: сердечко не должно погаснуть. */
    @Test fun heartPressedDuringRefreshStays() = runBlocking {
        val app = Launch()
        until("избранное с сервера") { app.library.favorites.value == setOf(1, 2) }
        onFavorites = { onFavorites = {}; app.library.toggleFavorite(5) }
        app.library.refresh()
        assertEquals(setOf(1, 2, 5), app.library.favorites.value)
    }

    /** ♥ поставили и сразу сняли, а первый запрос шёл дольше: на сервере — то же, что на экране. */
    @Test fun quickHeartsArriveInOrder() = runBlocking {
        val app = Launch()
        until("избранное с сервера") { app.library.favorites.value == setOf(1, 2) }
        val done = CopyOnWriteArrayList<Boolean>()
        onHeart = { add -> if (add) delay(500); done += add }
        app.library.launch { toggleFavorite(5) }
        until("♥ стоит") { 5 in app.library.favorites.value }
        app.library.launch { toggleFavorite(5) }
        until("оба запроса дошли") { done.size == 2 }
        assertEquals(listOf(true, false), done.toList())
        assertEquals(setOf(1, 2), app.library.favorites.value)
    }

    /** Оба нажатия не дошли: на экране остаётся то, что на сервере. */
    @Test fun failedHeartsReturnToServerState() = runBlocking {
        val app = Launch()
        until("избранное с сервера") { app.library.favorites.value == setOf(1, 2) }
        var failed = 0
        onHeart = { delay(200); failed++; throw IOException("нет сети") }
        app.library.launch { toggleFavorite(5) }
        until("♥ стоит") { 5 in app.library.favorites.value }
        app.library.launch { toggleFavorite(5) }
        until("оба не дошли") { failed >= 2 }
        delay(300)
        assertEquals(setOf(1, 2), app.library.favorites.value)
    }

    private val com.anilibertytv.box.core.account.SessionRepository.nick get() = (session.value as? com.anilibertytv.box.core.account.Session.User)?.profile?.nickname

    /** Ник сменили в настройках, пока шёл старый ответ о профиле: новый не возвращается к прежнему. */
    @Test fun lateProfileDoesNotReplaceChanged() = runBlocking {
        val app = Launch()
        until("профиль") { app.session.nick == "Animeshnik" }
        onProfile = { delay(400) }
        val late = launch(kotlinx.coroutines.Dispatchers.Default) { app.session.refreshProfile() }
        delay(100)
        app.session.applyProfile(com.anilibertytv.shared.account.ProfileDto(id = 7, nickname = "Новый"))
        late.join()
        until("ник") { app.session.nick != null }
        delay(200)
        assertEquals("Новый", app.session.nick)
    }

    /** Без интернета при запуске и через полчаса работы профиль спрашивается снова. */
    @Test fun oldProfileIsAskedAgain() = runBlocking {
        val asked = java.util.concurrent.atomic.AtomicInteger()
        onProfile = { asked.incrementAndGet() }
        val app = Launch()
        until("профиль") { app.session.nick == "Animeshnik" && asked.get() == 1 }
        app.session.refreshIfOld()
        assertEquals("лишний запрос", 1, asked.get())
        com.anilibertytv.box.core.util.Freshness.clock = { System.currentTimeMillis() + 40 * 60_000 }
        try { app.session.refreshIfOld() } finally { com.anilibertytv.box.core.util.Freshness.clock = System::currentTimeMillis }
        assertEquals(2, asked.get())
        online = false; app.session.refreshProfile(); online = true
        app.session.refreshIfOld()
        assertEquals("после неудачи", 3, asked.get())
    }

    /** Вчера смотрели без интернета до 10:00, сегодня с телефона — до 18:20: наше старое место поверх не ложится. */
    @Test fun oldQueueDoesNotOverwritePhone() = runBlocking {
        val yesterday = System.currentTimeMillis() - 20 * 60 * 60_000L
        fun item(id: String, sec: Int, hoursAgo: Long) = """{"release_episode_id":"$id","time":$sec,"is_watched":false,"updated_at":"${
            java.time.Instant.ofEpochMilli(System.currentTimeMillis() - hoursAgo * 60 * 60_000)}","release_episode":{"id":"$id","ordinal":1,"duration":1400,"release_id":9,"release":{"id":9,"alias":"alias","name":{"main":"Аниме"}}}}"""
        for (id in listOf("a", "b")) {
            db.timecodes().upsert(com.anilibertytv.box.core.database.TimecodeEntity.from(code(id, yesterday), 7))
            db.pending().upsert(listOf(com.anilibertytv.box.core.database.PendingTimecodeEntity(7, id, 600, false, yesterday)))
        }
        // «a» с телефона ушла дальше, «b» смотрели ещё до телевизора
        history = "[${item("a", 1100, 2)},${item("b", 300, 40)}]"
        Launch().sync.flush()
        until("очередь пуста") { db.pending().all(7).isEmpty() }
        assertEquals(1100, progress.get("a")?.positionSec)
        assertEquals(600, progress.get("b")?.positionSec)
        assertEquals("ушло только своё", listOf("POST b"), sent.toList())
    }

    /** ♥ поставили с телефона, а приложение живёт в памяти со вчера. */
    @Test fun heartFromPhoneAppearsWithoutRestart() = runBlocking {
        val app = Launch()
        until("избранное с сервера") { app.library.favorites.value == setOf(1, 2) }
        favorites = "[1,2,3]"
        app.library.refreshIfNeeded()
        assertEquals("только что получали — лишнего запроса нет", setOf(1, 2), app.library.favorites.value)
        com.anilibertytv.box.core.util.Freshness.clock = { System.currentTimeMillis() + 40 * 60_000 }
        try { app.library.refreshIfNeeded() } finally { com.anilibertytv.box.core.util.Freshness.clock = System::currentTimeMillis }
        assertEquals(setOf(1, 2, 3), app.library.favorites.value)
    }

    @Test fun resetWithoutInternetIsNotLost() = runBlocking {
        store.setProfile(ProfileDto(7))
        online = false
        val app = Launch(); app.sync
        delay(300)
        app.progress.save(code("a")); app.progress.save(code("b"))
        until("прогресс в очереди") { db.pending().ids(7).toSet() == setOf("a", "b") }
        app.progress.delete("a")
        until("удаление в очереди") { db.pending().all(7).any { it.episodeId == "a" && it.deleted } }

        // в аккаунте «a» ещё есть: пока удаление ждёт сети, оно не возвращается
        history = """[{"release_episode_id":"a","time":600,"is_watched":false,"updated_at":"2030-01-01T00:00:00+00:00",
            "release_episode":{"id":"a","ordinal":1,"release_id":9,"duration":1400,"release":{"id":9,"alias":"alias","name":{"main":"Аниме"}}}}]"""
        // худший случай: очередь уходит, пока идёт ответ
        onHistory = { onHistory = {}; app.sync.flush() }
        online = true
        app.sync.pullRecent()
        assertNull("сброшенное вернулось", progress.get("a"))
        assertTrue(app.sync.flush())
        assertEquals(listOf("DELETE a", "POST b"), sent.toList())
        assertEquals(emptyList<String>(), db.pending().ids(7))
    }

    /** Наш же прогресс, вернувшийся с сервера: там он весь «сейчас», а порядок «Продолжить» остаётся прежним. */
    @Test fun ownRecordsKeepContinueOrder() = runBlocking {
        val now = System.currentTimeMillis()
        progress.save(code("a", now - 86_400_000)); progress.save(code("b", now - 60_000).copy(releaseId = 10))
        fun row(ep: String, rel: Int, sec: Int) = """{"release_episode_id":"$ep","time":600,"is_watched":false,"updated_at":"2030-01-01T00:00:0$sec+00:00",
            "release_episode":{"id":"$ep","ordinal":1,"release_id":$rel,"duration":1400,"release":{"id":$rel,"alias":"alias","name":{"main":"Аниме"}}}}"""
        history = "[${row("a", 9, 2)},${row("b", 10, 1)}]"
        val app = Launch()
        until("вход") { app.session.session.value.isUser }
        app.sync.pullRecent()
        assertEquals(listOf("b", "a"), progress.continueWatching.first().map { it.episodeId })
        assertEquals(now - 60_000, progress.get("b")!!.updatedAtMs)
    }

    /** С телефона остановились на последних титрах — серия досмотрена, предлагаем следующую. */
    @Test fun creditsOnPhoneMeanWatched() = runBlocking {
        history = """[{"release_episode_id":"a","time":1300,"is_watched":false,"updated_at":"2030-01-01T00:00:00+00:00",
            "release_episode":{"id":"a","ordinal":1,"release_id":9,"duration":1400,"ending":{"start":1290,"stop":1380},"release":{"id":9,"alias":"alias","name":{"main":"Аниме"}}}},
            {"release_episode_id":"b","time":1300,"is_watched":false,"updated_at":"2030-01-01T00:00:00+00:00",
            "release_episode":{"id":"b","ordinal":1,"release_id":10,"duration":1400,"ending":{"start":null,"stop":null},"release":{"id":10,"alias":"other","name":{"main":"Аниме"}}}}]"""
        val app = Launch()
        until("вход") { app.session.session.value.isUser }
        app.sync.pullRecent()
        assertEquals(true, progress.get("a")!!.watched)
        assertEquals(false, progress.get("b")!!.watched)
    }

    /** Приложение подняли только ради отправки: токен ещё читается, а очередь уже спрашивают. */
    @Test fun queueWaitsForToken() = runBlocking {
        db.pending().upsert(listOf(PendingTimecodeEntity(7, "c", 10, false, 1)))
        val slow = object : TokenCipher by PlainCipher {
            override fun decrypt(stored: String): String { Thread.sleep(700); return stored }
        }
        assertTrue(Launch(slow).sync.flush())
        assertEquals(emptyList<String>(), db.pending().ids(7))
        assertTrue("POST c" in sent)
    }

    /** «Выйти» и сразу ушли с экрана: выход доводится до конца, а не отменяется вместе с экраном. */
    @Test fun signOutFinishesAfterLeavingScreen() = runBlocking {
        val app = Launch()
        until("вошли") { app.session.session.value.isUser }
        val asked = CompletableDeferred<Unit>()
        val answer = CompletableDeferred<Unit>()
        onLogout = { asked.complete(Unit); answer.await() }
        val screen = launch(Dispatchers.Default) { app.sync.signOut() }
        withTimeout(8_000) { asked.await() }
        screen.cancelAndJoin()
        answer.complete(Unit)
        until("вышли") { app.session.session.value is Session.Guest && store.token() == null }
    }

    /** Профиль ответил уже после выхода: прежний ник не остаётся на приставке. */
    @Test fun lateProfileIsNotSavedAfterSignOut() = runBlocking {
        val asked = CompletableDeferred<Unit>()
        val answer = CompletableDeferred<Unit>()
        onProfile = { asked.complete(Unit); answer.await() }
        val app = Launch()
        withTimeout(8_000) { asked.await() }
        app.sync.signOut()
        val late = launch(Dispatchers.Default) { app.session.refreshProfile() }
        answer.complete(Unit)
        late.join()
        delay(500)
        assertNull("ник прежнего аккаунта", store.profile())
    }

    /** Вход не ждёт ник: сервер может отвечать долго. */
    @Test fun signInDoesNotWaitForProfile() = runBlocking {
        store.setToken(null)
        val app = Launch()
        until("гость") { app.session.session.value is Session.Guest }
        val answer = CompletableDeferred<Unit>()
        onProfile = { answer.await() }
        withTimeout(4_000) { app.session.signIn("new") }
        assertTrue(app.session.session.value.isUser)
        assertEquals("new", store.token())
        answer.complete(Unit)
        until("ник") { (app.session.session.value as? Session.User)?.profile?.nickname == "Animeshnik" }
    }

    @Test fun refusedRecordDoesNotHoldOthers() = runBlocking {
        db.pending().upsert(listOf("d", "e", "gone", "f", "g").mapIndexed { i, id -> PendingTimecodeEntity(7, id, 10, false, i + 1L) })
        assertTrue(Launch().sync.flush())
        assertEquals(setOf("d", "e", "f", "g"), sent.flatMap { it.split(" ").drop(1) }.toSet())
        assertEquals(emptyList<String>(), db.pending().ids(7))
    }

    @Test fun withoutInternetQueueStays() = runBlocking {
        store.setProfile(ProfileDto(7))
        online = false
        db.pending().upsert(listOf(PendingTimecodeEntity(7, "h", 10, false, 1)))
        assertEquals(false, Launch().sync.flush())
        assertEquals(listOf("h"), db.pending().ids(7))
    }
}
