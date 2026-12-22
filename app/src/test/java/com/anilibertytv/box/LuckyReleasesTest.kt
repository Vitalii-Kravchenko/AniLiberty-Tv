package com.anilibertytv.box

import com.anilibertytv.box.core.data.LuckyReleases
import com.anilibertytv.shared.api.AniLibertyApi
import com.anilibertytv.shared.api.ApiConfig
import com.anilibertytv.shared.api.createHttpClient
import com.anilibertytv.shared.mirror.MirrorManager
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.headersOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** «Мне повезёт»: сервер около 11 с отвечает на один и тот же запрос одним и тем же списком. */
class LuckyReleasesTest {
    private val limits = mutableListOf<Int>()

    /** Как настоящий сервер: ответ зависит только от limit. [total] — сколько аниме всего. */
    private fun lucky(total: Int = 10_000): LuckyReleases {
        val engine = MockEngine { req ->
            val limit = req.url.parameters["limit"]!!.toInt()
            limits += limit
            val ids = (0 until limit).map { (limit * 100 + it) % total }.distinct()
            respond(ids.joinToString(",", "[", "]") { """{"id":$it,"alias":"a$it"}""" }, headers = headersOf(HttpHeaders.ContentType, "application/json"))
        }
        return LuckyReleases(AniLibertyApi(createHttpClient(engine, "test"), MirrorManager(ApiConfig.defaultMirrors)))
    }

    @Test fun quickPressesNeverRepeat(): Unit = runBlocking {
        val l = lucky()
        val got = List(60) { l.next() }
        assertEquals(got.toString(), 60, got.toSet().size)
        assertEquals("одна пачка — один запрос", listOf(20, 21, 22), limits)
    }

    /** Аниме меньше, чем мы помним: круг начинается заново, но не с того же самого. */
    @Test fun smallListStartsOverWithoutRepeatInARow(): Unit = runBlocking {
        val l = lucky(total = 3)
        val got = List(12) { l.next() }
        assertTrue(got.toString(), got.all { it != null })
        got.zipWithNext { a, b -> assertNotEquals(got.toString(), a, b) }
    }
}
