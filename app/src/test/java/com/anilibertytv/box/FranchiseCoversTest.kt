package com.anilibertytv.box

import androidx.test.core.app.ApplicationProvider
import com.anilibertytv.box.core.data.DiskCache
import com.anilibertytv.box.core.data.FranchiseCoverRules
import com.anilibertytv.box.core.data.FranchiseCovers
import com.anilibertytv.shared.api.AniLibertyApi
import com.anilibertytv.shared.api.ApiConfig
import com.anilibertytv.shared.api.createHttpClient
import com.anilibertytv.shared.mirror.MirrorManager
import com.anilibertytv.shared.model.EpisodeDto
import com.anilibertytv.shared.model.FranchiseDto
import com.anilibertytv.shared.model.ImageSetDto
import com.anilibertytv.shared.model.ReleaseDto
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.respondError
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Франшизы, для которых сайт не загрузил картинку: «Ангел по соседству», «Фрирен» и ещё 12. */
@RunWith(RobolectricTestRunner::class)
class FranchiseCoversTest {
    private val calls = mutableListOf<String>()
    private var online = true

    /** Ответы сервера в том виде, в каком их отдаёт API. */
    private val answers = mapOf(
        "/anime/franchises/angel" to """{"id":"angel","name":"Ангел","franchise_releases":[{"sort_order":1,"release_id":1,"release":{"id":1}},{"sort_order":2,"release_id":2,"release":{"id":2}}]}""",
        "/anime/releases/2" to """{"id":2,"background_covers":[{"preview":"/covers/2.jpg","thumbnail":"/covers/2s.jpg"}],"poster":{"preview":"/posters/2.jpg"},"episodes":[]}""",
        "/anime/releases/1" to """{"id":1,"background_covers":[],"poster":{"preview":"/posters/1.jpg"},"episodes":[]}""",
        "/anime/franchises/wolf" to """{"id":"wolf","name":"Волчица","franchise_releases":[{"sort_order":1,"release_id":3},{"sort_order":2,"release_id":4}]}""",
        "/anime/releases/4" to """{"id":4,"background_covers":[],"poster":{"preview":"/posters/4.jpg"},"episodes":[]}""",
        "/anime/releases/3" to """{"id":3,"background_covers":[],"poster":{"preview":"/posters/3.jpg"},"episodes":[
            {"id":"b","sort_order":2,"preview":{"preview":"/episodes/2.webp"}},{"id":"a","sort_order":1,"preview":{"preview":"/episodes/1.webp"}}]}""",
    )
    private val list = listOf(
        FranchiseDto("angel", "Ангел", image = ImageSetDto()),
        FranchiseDto("own", "Своя", image = ImageSetDto(preview = "/franchises/own.jpg")),
        FranchiseDto("wolf", "Волчица"),
    )

    private fun api(): AniLibertyApi {
        val engine = MockEngine { req ->
            val path = req.url.encodedPath.substringAfter("/api/v1")
            calls += path
            val body = answers[path]
            if (!online || body == null) respondError(HttpStatusCode.ServiceUnavailable)
            else respond(body, headers = headersOf(HttpHeaders.ContentType, "application/json"))
        }
        return AniLibertyApi(createHttpClient(engine, "test"), MirrorManager(ApiConfig.defaultMirrors))
    }

    private val disk get() = DiskCache(ApplicationProvider.getApplicationContext())
    private fun covers() = FranchiseCovers(api(), disk)
    private fun List<FranchiseDto>.images() = map { it.image?.best() }

    @Before fun clean() = runBlocking { disk.clear() }

    @Test fun takesPictureFromParts() = runBlocking {
        val shown = covers().complete(list).toList().map { it.images() }
        assertEquals("список виден сразу, до ответов", listOf(null, "/franchises/own.jpg", null), shown.first())
        // у «Ангела» широкий кадр второй части; у «Волчицы» его нет — кадр первой серии первой части
        assertEquals(listOf("/covers/2.jpg", "/franchises/own.jpg", "/episodes/1.webp"), shown.last())
        assertTrue("широкий кадр нашёлся — первую часть не спрашиваем: $calls", "/anime/releases/1" !in calls)
        assertTrue("у франшизы своя картинка — не спрашиваем: $calls", calls.none { "own" in it })
    }

    @Test fun remembersOnDisk() = runBlocking {
        covers().complete(list).toList()
        calls.clear()
        val again = covers().complete(list).toList()
        assertEquals("после перезапуска картинки сразу", listOf("/covers/2.jpg", "/franchises/own.jpg", "/episodes/1.webp"), again.single().images())
        assertEquals("второй раз сеть не нужна", emptyList<String>(), calls)
    }

    @Test fun offlineKeepsListAndAsksLater() = runBlocking {
        online = false
        val covers = covers()
        assertEquals(listOf(null, "/franchises/own.jpg", null), covers.complete(list).toList().last().images())
        online = true
        assertEquals("/covers/2.jpg", covers.complete(list).toList().last().images().first())
    }

    @Test fun posterOnlyWhenNothingWide() {
        val old = ReleaseDto(1, poster = ImageSetDto(preview = "/posters/1.jpg"), episodes = listOf(EpisodeDto("a")))
        val new = ReleaseDto(2, poster = ImageSetDto(preview = "/posters/2.jpg"))
        assertEquals("/posters/1.jpg", FranchiseCoverRules.fallback(listOf(new, old)))
        assertNull(FranchiseCoverRules.fallback(emptyList()))
    }
}
