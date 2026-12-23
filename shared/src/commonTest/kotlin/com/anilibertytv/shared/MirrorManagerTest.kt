package com.anilibertytv.shared

import com.anilibertytv.shared.api.AniLibertyApi
import com.anilibertytv.shared.api.createHttpClient
import com.anilibertytv.shared.image.ImageUrlResolver
import com.anilibertytv.shared.mirror.AllMirrorsFailedException
import com.anilibertytv.shared.mirror.InMemoryMirrorStore
import com.anilibertytv.shared.mirror.MirrorCheck
import com.anilibertytv.shared.mirror.MirrorManager
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.plugins.ClientRequestException
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import io.ktor.utils.io.errors.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class MirrorManagerTest {
    private val json = headersOf(HttpHeaders.ContentType, "application/json")
    private val statusBody = """{"is_alive":true,"available_api_endpoints":["https://new-mirror.top"],"request":{"iso_code":"UA"}}"""
    private val latestBody = """[{"id":1,"alias":"a","name":{"main":"Ночь дурака"},"year":2026,"poster":{"src":"/storage/p.jpg"}}]"""

    private val failures = mutableListOf<String>()

    private fun api(store: InMemoryMirrorStore = InMemoryMirrorStore(), handler: (String) -> Any): AniLibertyApi {
        val engine = MockEngine { req ->
            when (val r = handler(req.url.host)) {
                is HttpStatusCode -> respond("", r, json)
                is String -> respond(r, HttpStatusCode.OK, json)
                is Throwable -> throw r
                else -> error("bad")
            }
        }
        val mirrors = MirrorManager(listOf("https://aniliberty.top", "https://anilibria.top"), store, onFailed = { failures += it::class.simpleName.orEmpty() })
        return AniLibertyApi(createHttpClient(engine, "test"), mirrors)
    }

    @Test fun usesFirstMirrorWhenHealthy() = runTest {
        val hosts = mutableListOf<String>()
        val api = api { hosts += it; latestBody }
        val list = api.latestReleases()
        assertEquals("Ночь дурака", list.single().name.main)
        assertEquals(listOf("aniliberty.top"), hosts)
    }

    /** Главная грузит ряды разом: упал один — остальные отменены, и это одна ошибка в журнале, а не восемь. */
    @Test fun cancelledRequestsAreNotFailures() = runTest {
        val mirrors = MirrorManager(listOf("https://a.top", "https://b.top"), onFailed = { failures += it.message.orEmpty() })
        assertFailsWith<AllMirrorsFailedException> {
            coroutineScope {
                repeat(5) { async { mirrors.execute { try { awaitCancellation() } catch (e: CancellationException) { throw IOException("Canceled", e) } } } }
                async { mirrors.execute { delay(10); throw IOException("сервер лежит") } }
            }
        }
        assertEquals(listOf("сервер лежит"), failures)
    }

    @Test fun switchesOnServerError() = runTest {
        val store = InMemoryMirrorStore()
        val api = api(store) { if (it == "aniliberty.top") HttpStatusCode.ServiceUnavailable else latestBody }
        api.latestReleases()
        assertEquals("https://anilibria.top", api.mirrors.current.value)
        assertEquals("https://anilibria.top", store.lastWorking())
    }

    @Test fun switchesOnConnectionError() = runTest {
        val api = api { if (it == "aniliberty.top") IOException("нет сети") else latestBody }
        api.latestReleases()
        assertEquals("https://anilibria.top", api.mirrors.current.value)
    }

    @Test fun doesNotSwitchOnClientError() = runTest {
        val hosts = mutableListOf<String>()
        val api = api { hosts += it; HttpStatusCode.NotFound }
        assertFailsWith<ClientRequestException> { api.latestReleases() }
        assertEquals(listOf("aniliberty.top"), hosts)
    }

    @Test fun allMirrorsDown() = runTest {
        val api = api { HttpStatusCode.BadGateway }
        val e = assertFailsWith<AllMirrorsFailedException> { api.latestReleases() }
        assertEquals(2, e.tried.size)
    }

    /** В журнал ошибок — только запрос, который не удался совсем: одна запись, а не по записи на зеркало. */
    @Test fun onlyFinalFailureIsReported() = runTest {
        api { if (it == "aniliberty.top") HttpStatusCode.BadGateway else latestBody }.latestReleases()
        assertFailsWith<ClientRequestException> { api { HttpStatusCode.NotFound }.latestReleases() }
        assertEquals(emptyList(), failures)
        assertFailsWith<AllMirrorsFailedException> { api { HttpStatusCode.BadGateway }.latestReleases() }
        assertEquals(listOf("ServerResponseException"), failures)
        assertFailsWith<Exception> { api { """{"не":"список"}""" }.latestReleases() }
        assertEquals(2, failures.size)
    }

    @Test fun startsFromSavedMirror() = runTest {
        val hosts = mutableListOf<String>()
        val api = api(InMemoryMirrorStore("https://anilibria.top")) { hosts += it; latestBody }
        api.latestReleases()
        assertEquals(listOf("anilibria.top"), hosts)
    }

    @Test fun statusAddsMirrors() = runTest {
        val api = api { statusBody }
        val status = api.appStatus()
        assertTrue(status.isAlive)
        assertTrue("https://new-mirror.top" in api.mirrors.mirrors.value)
    }

    @Test fun pinnedMirrorIsOnlyCandidate() = runTest {
        val hosts = mutableListOf<String>()
        val api = api { hosts += it; HttpStatusCode.BadGateway }
        api.mirrors.choose("https://anilibria.top")
        assertFailsWith<AllMirrorsFailedException> { api.latestReleases() }
        assertEquals(listOf("anilibria.top"), hosts)
    }

    @Test fun pinnedMirrorSurvivesRestartAndAutoReturns() = runTest {
        val store = InMemoryMirrorStore()
        api(store) { latestBody }.mirrors.choose("https://anilibria.top/")
        assertEquals("https://anilibria.top", store.pinned())

        // новый запуск: выбор вручную восстановлен, перебора нет
        val hosts = mutableListOf<String>()
        val again = api(store) { hosts += it; if (it == "anilibria.top") IOException("нет") else latestBody }
        assertFailsWith<AllMirrorsFailedException> { again.latestReleases() }
        assertEquals(listOf("anilibria.top"), hosts)
        assertEquals("https://anilibria.top", again.mirrors.pinned.value)

        // «Авто»: снова перебор, рабочее зеркало находится само
        again.mirrors.choose(null)
        hosts.clear()
        again.latestReleases()
        assertEquals(listOf("anilibria.top", "aniliberty.top"), hosts)
        assertEquals(null, store.pinned())
    }

    @Test fun checkMirrorDoesNotSwitch() = runTest {
        val api = api { if (it == "anilibria.top") HttpStatusCode.BadGateway else statusBody }
        assertTrue(api.checkMirror("https://aniliberty.top") is MirrorCheck.Ok)
        assertEquals(MirrorCheck.Failed, api.checkMirror("https://anilibria.top"))
        // проверка не трогает текущее зеркало и список
        assertEquals("https://aniliberty.top", api.mirrors.current.value)
        assertEquals(false, "https://new-mirror.top" in api.mirrors.mirrors.value)
    }

    @Test fun checkMirrorNotAlive() = runTest {
        val api = api { """{"is_alive":false}""" }
        assertEquals(MirrorCheck.Failed, api.checkMirror("https://aniliberty.top"))
    }

    @Test fun checkHostAcceptsAnyAnswer() = runTest {
        val api = api { when (it) { "cdn.anilibria.top" -> HttpStatusCode.Forbidden; "down.top" -> HttpStatusCode.ServiceUnavailable; else -> IOException("нет") } }
        assertTrue(api.checkHost("https://cdn.anilibria.top") is MirrorCheck.Ok)
        assertEquals(MirrorCheck.Failed, api.checkHost("https://down.top"))
        assertEquals(MirrorCheck.Failed, api.checkHost("https://none.top"))
    }

    @Test fun resolvesImagePaths() {
        assertEquals("https://cdn.anilibria.top/storage/p.jpg", ImageUrlResolver.resolve("/storage/p.jpg"))
        assertEquals("https://x.top/a.jpg", ImageUrlResolver.resolve("https://x.top/a.jpg"))
        assertEquals(null, ImageUrlResolver.resolve(""))
    }
}
