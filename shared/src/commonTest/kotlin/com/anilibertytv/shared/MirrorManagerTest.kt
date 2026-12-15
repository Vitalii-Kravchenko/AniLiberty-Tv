package com.anilibertytv.shared

import com.anilibertytv.shared.api.AniLibertyApi
import com.anilibertytv.shared.api.createHttpClient
import com.anilibertytv.shared.image.ImageUrlResolver
import com.anilibertytv.shared.mirror.AllMirrorsFailedException
import com.anilibertytv.shared.mirror.InMemoryMirrorStore
import com.anilibertytv.shared.mirror.MirrorManager
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.plugins.ClientRequestException
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import io.ktor.utils.io.errors.IOException
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class MirrorManagerTest {
    private val json = headersOf(HttpHeaders.ContentType, "application/json")
    private val statusBody = """{"is_alive":true,"available_api_endpoints":["https://new-mirror.top"],"request":{"iso_code":"UA"}}"""
    private val latestBody = """[{"id":1,"alias":"a","name":{"main":"Ночь дурака"},"year":2026,"poster":{"src":"/storage/p.jpg"}}]"""

    private fun api(store: InMemoryMirrorStore = InMemoryMirrorStore(), handler: (String) -> Any): AniLibertyApi {
        val engine = MockEngine { req ->
            when (val r = handler(req.url.host)) {
                is HttpStatusCode -> respond("", r, json)
                is String -> respond(r, HttpStatusCode.OK, json)
                is Throwable -> throw r
                else -> error("bad")
            }
        }
        val mirrors = MirrorManager(listOf("https://aniliberty.top", "https://anilibria.top"), store)
        return AniLibertyApi(createHttpClient(engine, "test"), mirrors)
    }

    @Test fun usesFirstMirrorWhenHealthy() = runTest {
        val hosts = mutableListOf<String>()
        val api = api { hosts += it; latestBody }
        val list = api.latestReleases()
        assertEquals("Ночь дурака", list.single().name.main)
        assertEquals(listOf("aniliberty.top"), hosts)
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
        api.mirrors.pin("https://anilibria.top")
        assertFailsWith<AllMirrorsFailedException> { api.latestReleases() }
        assertEquals(listOf("anilibria.top"), hosts)
    }

    @Test fun resolvesImagePaths() {
        assertEquals("https://cdn.anilibria.top/storage/p.jpg", ImageUrlResolver.resolve("/storage/p.jpg"))
        assertEquals("https://x.top/a.jpg", ImageUrlResolver.resolve("https://x.top/a.jpg"))
        assertEquals(null, ImageUrlResolver.resolve(""))
    }
}
