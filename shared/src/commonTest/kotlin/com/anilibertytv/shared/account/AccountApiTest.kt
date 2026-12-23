package com.anilibertytv.shared.account

import com.anilibertytv.shared.api.createHttpClient
import com.anilibertytv.shared.mirror.MirrorManager
import com.anilibertytv.shared.progress.LocalTimecode
import io.ktor.client.plugins.ClientRequestException
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.OutgoingContent
import io.ktor.http.decodeURLQueryComponent
import io.ktor.http.headersOf
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Запросы аккаунта: заголовок токена, разбор кортежей, коды ответов входа, закрытая сессия. */
class AccountApiTest {
    private val json = headersOf(HttpHeaders.ContentType, "application/json")

    private class Tokens(var value: String?) : TokenSource {
        var expired = 0
        override fun token() = value
        override fun onSessionExpired() { expired++; value = null }
    }

    private fun api(
        tokens: Tokens = Tokens("tok"),
        handler: suspend MockRequestHandleScope.(HttpRequestData) -> HttpResponseData,
    ): AccountApi {
        val engine = MockEngine { req -> handler(req) }
        return AccountApi(createHttpClient(engine, "test"), MirrorManager(listOf("https://aniliberty.top")), tokens)
    }

    private fun HttpRequestData.bodyText(): String = (body as OutgoingContent.ByteArrayContent).bytes().decodeToString()

    @Test fun sendsBearerAndParsesFavoriteIds() = runTest {
        var auth: String? = null
        val a = api { req ->
            auth = req.headers[HttpHeaders.Authorization]
            assertEquals("/api/v1/accounts/users/me/favorites/ids", req.url.encodedPath)
            respond("[9023,9024,9025]", HttpStatusCode.OK, json)
        }
        assertEquals(setOf(9023, 9024, 9025), a.favoriteIds())
        assertEquals("Bearer tok", auth)
    }

    @Test fun withoutTokenNoRequest() = runTest {
        var calls = 0
        val a = api(Tokens(null)) { calls++; respond("[]", HttpStatusCode.OK, json) }
        assertFailsWith<NotLoggedInException> { a.favoriteIds() }
        assertEquals(0, calls)
    }

    @Test fun unauthorizedForgetsToken() = runTest {
        val tokens = Tokens("old")
        val a = api(tokens) { respond("""{"message":"Unauthenticated"}""", HttpStatusCode.Unauthorized, json) }
        assertFailsWith<SessionExpiredException> { a.profile() }
        assertEquals(1, tokens.expired)
        assertNull(tokens.value)
    }

    private val refused = """{"message": "This action is unauthorized."}"""

    /** Так сервер отвечает на закрытую сессию на самом деле: 403, а профиль по прежнему адресу — ещё из кэша. */
    @Test fun closedSessionForgetsToken() = runTest {
        val tokens = Tokens("old")
        var cached: String? = null
        val a = api(tokens) { req ->
            val address = req.url.toString()
            if (cached == null) cached = address
            if (address == cached) respond("""{"id":42}""", HttpStatusCode.OK, json)
            else respond(refused, HttpStatusCode.Forbidden, json)
        }
        assertEquals(42, a.profile().id)
        assertFailsWith<SessionExpiredException> { a.favoriteIds() }
        assertEquals(1, tokens.expired)
        assertNull(tokens.value)
    }

    /** Закрыто что-то одно или отвечает Cloudflare — сессия жива, из аккаунта не выходим. */
    @Test fun otherForbiddenKeepsSession() = runTest {
        for (body in listOf(refused, "<html>Sorry, you have been blocked</html>")) {
            val tokens = Tokens("tok")
            val a = api(tokens) { req ->
                if (req.url.encodedPath.endsWith("/me/profile")) respond("""{"id":42}""", HttpStatusCode.OK, json)
                else respond(body, HttpStatusCode.Forbidden, json)
            }
            assertFailsWith<ClientRequestException> { a.favoriteIds() }
            assertEquals(0, tokens.expired)
        }
        // Cloudflare закрыл всё подряд: профиль тоже не отвечает, но это не ответ про сессию
        val tokens = Tokens("tok")
        val a = api(tokens) { respond("<html>blocked</html>", HttpStatusCode.Forbidden) }
        assertFailsWith<ClientRequestException> { a.favoriteIds() }
        assertEquals("tok", tokens.value)
    }

    /** Ответ на старый токен пришёл, когда уже вошли заново: новый вход остаётся. */
    @Test fun lateAnswerKeepsNewSession() = runTest {
        for (code in listOf(HttpStatusCode.Unauthorized, HttpStatusCode.Forbidden)) {
            val tokens = Tokens("old")
            val a = api(tokens) { tokens.value = "new"; respond(refused, code, json) }
            assertFailsWith<SessionExpiredException> { a.favoriteIds() }
            assertEquals("new", tokens.value)
            assertEquals(0, tokens.expired)
        }
    }

    @Test fun collectionTuples() = runTest {
        val a = api { respond("""[[8345,"WATCHING"],[9000,"PLANNED"],[1,"UNKNOWN"],[2]]""", HttpStatusCode.OK, json) }
        assertEquals(mapOf(8345 to CollectionType.Watching, 9000 to CollectionType.Planned), a.collectionIds())
    }

    @Test fun timecodeTuplesWithSince() = runTest {
        var since: String? = null
        val a = api { req ->
            since = req.url.parameters["since"]
            respond("""[["e1",743.6,true],["e2",12,false],[5,1,true]]""", HttpStatusCode.OK, json)
        }
        val list = a.timecodes("2026-12-16T10:00:00Z")
        assertEquals("2026-12-16T10:00:00Z", since)
        assertEquals(listOf(RemoteTimecode("e1", 743, true), RemoteTimecode("e2", 12, false)), list)
    }

    @Test fun profileParsesSiteFields() = runTest {
        val a = api {
            respond(
                """{"id":42,"login":"animeshnik","email":"a@b.c","nickname":"Animeshnik",
                   "avatar":{"preview":"/a.jpg","optimized":{"preview":"/a.webp"}},
                   "torrents":{"passkey":"x","uploaded":1,"downloaded":2},
                   "is_banned":false,"is_new":true,"is_admin":false,"permissions":[],
                   "created_at":"2025-01-01T00:00:00+00:00","is_with_ads":true}""",
                HttpStatusCode.OK, json,
            )
        }
        val p = a.profile()
        assertEquals("Animeshnik", p.displayName)
        assertEquals("/a.webp", p.avatar?.best())
        assertEquals(true, p.isWithAds)
        assertNull(p.isWithVideoAds)
    }

    @Test fun collectionAndFavoriteBodies() = runTest {
        val sent = mutableListOf<Triple<HttpMethod, String, String>>()
        val a = api { req ->
            sent += Triple(req.method, req.url.encodedPath.substringAfter("/api/v1"), req.bodyText())
            respond("[]", HttpStatusCode.OK, json)
        }
        a.addFavorite(7)
        a.removeFavorite(7)
        a.setCollection(7, CollectionType.Watched)
        a.removeFromCollection(7)
        a.saveTimecodes(listOf(TimecodeUpload("e1", 30, false)))
        a.deleteTimecodes(listOf("e1"))
        assertEquals(
            listOf(
                Triple(HttpMethod.Post, "/accounts/users/me/favorites", """[{"release_id":7}]"""),
                Triple(HttpMethod.Delete, "/accounts/users/me/favorites", """[{"release_id":7}]"""),
                Triple(HttpMethod.Post, "/accounts/users/me/collections", """[{"release_id":7,"type_of_collection":"WATCHED"}]"""),
                Triple(HttpMethod.Delete, "/accounts/users/me/collections", """[{"release_id":7}]"""),
                Triple(HttpMethod.Post, "/accounts/users/me/views/timecodes", """[{"release_episode_id":"e1","time":30,"is_watched":false}]"""),
                Triple(HttpMethod.Delete, "/accounts/users/me/views/timecodes", """[{"release_episode_id":"e1"}]"""),
            ),
            sent,
        )
    }

    @Test fun readsAfterWriteBypassServerCache() = runTest {
        val versions = mutableListOf<String?>()
        val a = api { req ->
            if (req.method == HttpMethod.Get) versions += req.url.parameters["_v"]
            respond("[1]", HttpStatusCode.OK, json)
        }
        a.favoriteIds()
        a.addFavorite(1)
        a.favoriteIds()
        a.favoriteIds()
        a.removeFavorite(1)
        a.favoriteIds()
        assertTrue(versions.none { it == null })
        assertTrue(versions[1] != versions[0] && versions[1] == versions[2])
        assertTrue(versions[3] != versions[1])
    }

    /** Приложение перезапустили в ту же минуту: ответ прошлого запуска из кэша сервера не нужен. */
    @Test fun restartBypassesServerCache() = runTest {
        val versions = mutableListOf<String?>()
        fun launch() = api { req -> versions += req.url.parameters["_v"]; respond("[1]", HttpStatusCode.OK, json) }
        launch().favoriteIds()
        launch().favoriteIds()
        assertTrue(versions[0] != null && versions[1] != null && versions[0] != versions[1], versions.toString())
    }

    @Test fun ratingRoundTrip() = runTest {
        val a = api { req ->
            when (req.method) {
                HttpMethod.Get -> respond("""{"release_id":9000,"score":null}""", HttpStatusCode.OK, json)
                else -> {
                    assertEquals("""{"score":8}""", req.bodyText())
                    respond("""{"release_id":9000,"score":8}""", HttpStatusCode.OK, json)
                }
            }
        }
        assertNull(a.rating(9000))
        assertEquals(8, a.setRating(9000, 8))
        assertFailsWith<IllegalArgumentException> { a.setRating(9000, 11) }
    }

    @Test fun favoriteFilterParams() = runTest {
        var query = ""
        val a = api { req ->
            query = req.url.encodedQuery
            respond("""{"data":[],"meta":{"pagination":{"total":0}}}""", HttpStatusCode.OK, json)
        }
        a.favorites(1, filter = FavoriteFilter(genres = setOf(8, 5), types = setOf("TV", "MOVIE"), years = setOf(2023, 2020), ageRatings = setOf("R16_PLUS")))
        // жанры — через запятую по возрастанию, как на сайте и в каталоге
        assertTrue("f%5Bgenres%5D=5%2C8" in query, query)
        assertTrue("f%5Btypes%5D=MOVIE%2CTV" in query, query)
        assertTrue("f%5Byears%5D=2020%2C2023" in query, query)
        assertTrue("f%5Bage_ratings%5D=R16_PLUS" in query, query)
        a.favorites(1)
        assertTrue("genres" !in query && "types" !in query && "years" !in query, query)
        assertEquals(6, FavoriteFilter(setOf(1, 2), setOf("TV"), setOf(2020, 2021), setOf("R0_PLUS")).count)
        assertTrue(FavoriteFilter().isEmpty)
    }

    @Test fun favoriteRefsFourRequests() = runTest {
        val paths = mutableListOf<String>()
        val a = api { req ->
            val p = req.url.encodedPath.removePrefix("/api/v1/accounts/users/me/favorites/references/")
            paths += p
            // ответы как у настоящего сервера (17.12.2026)
            val body = when (p) {
                "genres" -> """[{"id":8,"name":"Драма"},{"id":5,"name":"Сейнен"},{"id":1,"name":"Боевик"}]"""
                "types" -> """[{"value":"TV","description":"ТВ"}]"""
                "years" -> "[2020,2023,2019]"
                "age-ratings" -> """[{"value":"R16_PLUS","label":"16+","description":"Для людей, достигших возраста шестнадцати лет (16+)"}]"""
                else -> error(p)
            }
            respond(body, HttpStatusCode.OK, json)
        }
        val r = a.favoriteRefs()
        assertEquals(setOf("genres", "types", "years", "age-ratings"), paths.toSet())
        assertEquals(listOf("Боевик", "Драма", "Сейнен"), r.genres.map { it.name })
        assertEquals(listOf(2023, 2020, 2019), r.years)
        assertEquals("ТВ", r.types.single().description)
        assertEquals("16+", r.ageRatings.single().label)
    }

    @Test fun collectionFiltersAndRefs() = runTest {
        val urls = mutableListOf<String>()
        val a = api { req ->
            urls += req.url.encodedPath + "?" + req.url.encodedQuery
            val p = req.url.encodedPath
            val body = when {
                p.endsWith("/collections/releases") -> """{"data":[],"meta":{"pagination":{"total":0,"count":0,"per_page":30,"current_page":1,"total_pages":1}}}"""
                p.endsWith("/genres") -> """[{"id":8,"name":"Драма"}]"""
                p.endsWith("/types") -> """[{"value":"TV","description":"ТВ"}]"""
                p.endsWith("/years") -> "[2020,2023]"
                p.endsWith("/age-ratings") -> "[]"
                else -> error(p)
            }
            respond(body, HttpStatusCode.OK, json)
        }
        a.collection(CollectionType.Watching, 1, filter = FavoriteFilter(genres = setOf(8, 5), years = setOf(2023)))
        val q = urls.single().decodeURLQueryComponent()
        assertTrue("type_of_collection=WATCHING" in q, q)
        assertTrue("f[genres]=5,8" in q, q)
        assertTrue("f[years]=2023" in q, q)
        urls.clear()
        val r = a.collectionRefs()
        assertTrue(urls.all { it.startsWith("/api/v1/accounts/users/me/collections/references/") }, urls.toString())
        assertEquals(4, urls.size)
        assertEquals(listOf(2023, 2020), r.years)
    }

    @Test fun historyPage() = runTest {
        var query = ""
        val a = api { req ->
            query = req.url.encodedQuery
            respond(
                """{"data":[{"id":1,"time":127.45,"user_id":42,"is_watched":false,"updated_at":"2025-06-23T14:00:00+00:00",
                   "release_episode_id":"e5","release_episode":{"id":"e5","ordinal":5,"duration":1420,"release_id":9000,
                   "release":{"id":9000,"alias":"x","name":{"main":"Тест"}}}}],
                   "meta":{"pagination":{"total":1,"count":1,"per_page":30,"current_page":1,"total_pages":1},
                   "counts":{"today":1,"yesterday":0,"week":1,"month":1,"unwatched":1,"watched":0}}}""",
                HttpStatusCode.OK, json,
            )
        }
        val h = a.history(1, period = HistoryPeriod.Week, status = HistoryStatus.Unwatched)
        assertTrue("f%5Bperiod%5D=week" in query && "f%5Bstatus%5D=unwatched" in query, query)
        val item = h.data.single()
        assertEquals("5", item.episode?.number)
        assertEquals("Тест", item.episode?.release?.name?.main)
        assertEquals(1, h.meta.counts?.unwatched)
    }

    @Test fun otpCodes() = runTest {
        val a = api(Tokens(null)) { req ->
            val body = req.bodyText()
            when {
                req.url.encodedPath.endsWith("/otp/get") ->
                    respond("""{"otp":{"code":"780780","user_id":null,"device_id":"d","expired_at":"x"},"remaining_time":299.4}""", HttpStatusCode.OK, json)
                "\"code\":111111" in body -> respond("{}", HttpStatusCode.Unauthorized, json)
                "\"code\":222222" in body -> respond("{}", HttpStatusCode.NotFound, json)
                else -> respond("""{"token":"T"}""", HttpStatusCode.OK, json)
            }
        }
        val otp = a.otpGet("d")
        assertEquals("780780", otp.otp.code)
        assertEquals(OtpLoginResult.Pending, a.otpLogin("111111", "d"))
        assertEquals(OtpLoginResult.Expired, a.otpLogin("222222", "d"))
        assertEquals(OtpLoginResult.Success("T"), a.otpLogin("780780", "d"))
    }

    @Test fun passwordLogin() = runTest {
        val a = api(Tokens(null)) { req ->
            if ("\"password\":\"bad\"" in req.bodyText()) respond("{}", HttpStatusCode.Unauthorized, json)
            else respond("""{"token":"T"}""", HttpStatusCode.OK, json)
        }
        assertEquals(PasswordLoginResult.WrongCredentials, a.passwordLogin("u", "bad"))
        assertEquals(PasswordLoginResult.Success("T"), a.passwordLogin("u", "good"))
    }

    // ── Настройки аккаунта (§7.4) ──

    private val profileJson = """{"id":42,"login":"animeshnik","nickname":"Новый","is_with_video_ads":true,"is_with_video_ads_always":false,"is_with_content_ads":false}"""

    @Test fun updateNicknameSendsBodyAndReturnsProfile() = runTest {
        var path = ""
        var body = ""
        val a = api { req ->
            path = req.url.encodedPath
            body = req.bodyText()
            assertEquals(HttpMethod.Post, req.method)
            respond(profileJson, HttpStatusCode.OK, json)
        }
        assertEquals("Новый", a.updateNickname("Новый").nickname)
        assertEquals("/api/v1/accounts/users/me/settings/account/updateNickname", path)
        assertEquals("""{"new_nickname":"Новый"}""", body)
    }

    @Test fun passwordErrorsPickFieldLikeSite() = runTest {
        val a = api {
            respond(
                """{"errors":{"new_password":["Не совпадает"],"current_password":["Текущий пароль указан не верно"]}}""",
                HttpStatusCode.UnprocessableEntity, json,
            )
        }
        val e = assertFailsWith<AccountFormException> { a.updatePassword("x", "123456", "1234567") }
        assertEquals("current_password", e.field)
        assertEquals("Текущий пароль указан не верно", e.message)
    }

    @Test fun formErrorWithoutFields() {
        val e = parseFormError("""{"message":"Слишком много попыток"}""", listOf("new_login"))
        assertNull(e.field)
        assertEquals("Слишком много попыток", e.message)
    }

    @Test fun sessionsCloseAndToggle() = runTest {
        val calls = mutableListOf<String>()
        val a = api { req ->
            calls += "${req.method.value} ${req.url.encodedPath}"
            if (req.url.encodedPath.contains("/site/")) respond(profileJson, HttpStatusCode.OK, json)
            else respond("", HttpStatusCode.NoContent)
        }
        a.closeSession("abc")
        a.closeOtherSessions()
        val p = a.toggleAd(AdToggle.ContentAds)
        assertFalse(AdToggle.ContentAds.valueIn(p))
        assertTrue(AdToggle.VideoAds.valueIn(p))
        assertEquals(
            listOf(
                "DELETE /api/v1/accounts/users/me/settings/sessions/deleteUserSession/abc",
                "DELETE /api/v1/accounts/users/me/settings/sessions/deleteAllOtherSessions",
                "POST /api/v1/accounts/users/me/settings/site/toggleIsWithContentAds",
            ),
            calls,
        )
    }

    @Test fun accountRules() {
        assertEquals(AccountRules.Problem.Empty, AccountRules.nickname("  ", "a"))
        assertEquals(AccountRules.Problem.Same, AccountRules.nickname("Animeshnik ", "Animeshnik"))
        assertEquals(AccountRules.Problem.TooLong, AccountRules.nickname("x".repeat(33), null))
        assertNull(AccountRules.nickname("Аниме-фан", "Animeshnik"))
        // сервер такой логин принимает, мы — нет
        assertEquals(AccountRules.Problem.BadChars, AccountRules.login("a b!", "old"))
        assertEquals(AccountRules.Problem.TooShort, AccountRules.login("ab", "old"))
        assertNull(AccountRules.login("anime_fan.2", "old"))
        assertEquals(AccountRules.Problem.Mismatch, AccountRules.password("123456", "123457"))
        assertEquals(AccountRules.Problem.TooShort, AccountRules.password("12345", "12345"))
        assertNull(AccountRules.password("123456", "123456"))
    }
}

/** Опрос кода входа на виртуальном времени. */
class OtpFlowTest {
    private class Fake(val answers: MutableList<Any>) : OtpClient {
        var codes = 0
        override suspend fun otpGet(deviceId: String): OtpGetDto {
            codes++
            return OtpGetDto(OtpDto("00000$codes"), remainingTime = 9.0)
        }
        override suspend fun otpLogin(code: String, deviceId: String): OtpLoginResult =
            when (val a = answers.removeAt(0)) {
                is Throwable -> throw a
                else -> a as OtpLoginResult
            }
    }

    @Test fun pollsUntilConfirmed() = runTest {
        val fake = Fake(mutableListOf(OtpLoginResult.Pending, RuntimeException("сеть"), OtpLoginResult.Success("T")))
        val states = otpLoginFlow(fake, "d").toList()
        assertEquals(listOf(OtpState.Loading, OtpState.Code("000001", 9_000), OtpState.Success("T")), states)
        assertEquals(9_000, currentTime)
    }

    @Test fun newCodeOnExpiredOrTimeout() = runTest {
        // 404 на первом опросе → новый код; второй код живёт 9 с = 3 опроса → третий код.
        val fake = Fake(
            mutableListOf(
                OtpLoginResult.Expired,
                OtpLoginResult.Pending, OtpLoginResult.Pending, OtpLoginResult.Pending,
                OtpLoginResult.Success("T"),
            ),
        )
        val codes = otpLoginFlow(fake, "d").toList().filterIsInstance<OtpState.Code>().map { it.code }
        assertEquals(listOf("000001", "000002", "000003"), codes)
    }
}

/** Слияние прогресса и очередь отправки. */
class TimecodeMergeTest {
    private fun local(ep: String, pos: Int, dur: Int = 1400, watched: Boolean = false, at: Long = 1000) =
        LocalTimecode(ep, 1, "a", "A", null, "1", null, null, pos, dur, watched, at)

    @Test fun guestUploadsOnlyWhatIsNewer() {
        val remote = mapOf(
            "same" to RemoteTimecode("same", 300, false),
            "remoteDone" to RemoteTimecode("remoteDone", 1400, true),
            "behind" to RemoteTimecode("behind", 100, false),
            "dated" to RemoteTimecode("dated", 900, false, updatedAtMs = 5000),
        )
        val ups = TimecodeMerge.guestUploads(
            listOf(
                local("same", 302),
                local("remoteDone", 600),
                local("behind", 700),
                local("new", 50),
                local("doneHere", 1350),
                local("dated", 1000, at = 4000),
            ),
            remote,
        )
        assertEquals(
            listOf(TimecodeUpload("behind", 700, false), TimecodeUpload("new", 50, false), TimecodeUpload("doneHere", 1350, true)),
            ups,
        )
    }

    @Test fun remoteDoesNotOverwritePending() {
        val r = RemoteTimecode("e", 10, false)
        assertFalse(TimecodeMerge.remoteWins(local("e", 500), r, pending = true))
        assertTrue(TimecodeMerge.remoteWins(local("e", 500), r, pending = false))
        assertTrue(TimecodeMerge.remoteWins(null, r, pending = false))
        assertFalse(TimecodeMerge.remoteWins(local("e", 10), r, pending = false))
    }

    /** Место ждало интернета на телевизоре, а с телефона ушли дальше: побеждает телефон — но только если дальше. */
    @Test fun phoneWinsOverOldPending() {
        val day = 86_400_000L
        fun wins(local: LocalTimecode, sec: Int, watched: Boolean = false, at: Long? = day) =
            TimecodeMerge.remoteWins(local, RemoteTimecode("e", sec, watched, updatedAtMs = at), pending = true)
        assertTrue(wins(local("e", 600, at = 1000), 1100))
        assertTrue(wins(local("e", 600, at = 1000), 1400, watched = true), "досмотрели")
        assertFalse(wins(local("e", 600, at = 1000), 300), "ближе, чем у нас")
        assertFalse(wins(local("e", 600, at = day - 60_000), 1100), "та же минута: ответ ещё старый")
        assertFalse(wins(local("e", 600, at = 1000), 1100, at = null), "без даты")
        assertFalse(wins(local("e", 1395, at = 1000), 1100), "у нас досмотрена")
    }

    /** Своя же запись вернулась с сервера: время просмотра остаётся, другое место — берём целиком. */
    @Test fun ownRecordKeepsWatchTime() {
        val old = local("e", 500, at = 1000)
        assertEquals(old, TimecodeMerge.merged(old, old.copy(positionSec = 502, updatedAtMs = 9000)))
        val moved = old.copy(positionSec = 900, updatedAtMs = 9000)
        assertEquals(moved, TimecodeMerge.merged(old, moved))
        val done = old.copy(positionSec = 1400, watched = true, updatedAtMs = 9000)
        assertEquals(done, TimecodeMerge.merged(old, done))
        assertEquals(moved, TimecodeMerge.merged(null, moved))
        // узнали следующую серию — её дописываем
        assertEquals("n", TimecodeMerge.merged(old, old.copy(updatedAtMs = 9000, nextEpisodeId = "n")).nextEpisodeId)
    }

    @Test fun queueCollapsesAndChunks() {
        val items = (0 until 250).map { TimecodeUpload("e${it % 150}", it, false) }
        val batches = TimecodeQueue.batches(items)
        assertEquals(listOf(100, 50), batches.map { it.size })
        assertEquals(249, batches.flatten().first { it.episodeId == "e99" }.time)
        assertTrue(batches.flatten().map { it.episodeId }.toSet().size == 150)
    }

    @Test fun newEpisodeBadge() {
        val seen = NewEpisodes.lastSeen(listOf(Triple(1, 3.0, 100L), Triple(1, 5.0, 200L), Triple(2, 12.0, 50L)))
        assertEquals(NewEpisodes.LastSeen(5.0, 200), seen[1])
        assertTrue(NewEpisodes.hasNew(6.0, 300, seen[1]))
        // Серия вышла давно, а зритель просто бросил на 5-й — не «новая».
        assertFalse(NewEpisodes.hasNew(6.0, 150, seen[1]))
        assertFalse(NewEpisodes.hasNew(12.0, 999, seen[2]))
        assertFalse(NewEpisodes.hasNew(3.0, 999, null))
    }
}
