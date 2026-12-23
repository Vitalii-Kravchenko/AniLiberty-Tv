package com.anilibertytv.shared.api

import com.anilibertytv.shared.catalog.CatalogFilter
import com.anilibertytv.shared.mirror.MirrorManager
import com.anilibertytv.shared.model.ReleaseDto
import com.anilibertytv.shared.model.plainText
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals

/** Ответы сайта, какими они бывают: разметка в текстах и повторы в списках. */
class SiteAnswerTest {
    @Test
    fun markupBecomesText() {
        assertEquals(
            "Так стоит ли покидать этот мирок?\n\n© Werebeast",
            plainText("Так стоит ли покидать этот мирок?\r\n<br>\r\n© Werebeast"),
        )
        assertEquals("Первая часть — здесь", plainText("<b>Первая часть</b> &mdash; <a href=\"https://x.test/?a=1&b=2\" target=\"_blank\">здесь</a>"))
        assertEquals("Vivy: Fluorite Eye's Song", plainText("Vivy: Fluorite Eye&#039;s Song"))
        assertEquals("Carole & Tuesday", plainText("Carole &amp; Tuesday"))
        assertEquals("Строка 1\nСтрока 2", plainText("Строка 1</br>Строка 2<br />\n<br>\n<br>\n"))
        assertEquals("<OP>", plainText("&lt;OP&gt;"))
    }

    @Test
    fun plainStaysTheSame() {
        for (s in listOf("Я <3 тебя", "a < b > c", "Tom & Jerry; продолжение", "&unknown; &#0;", "  абзац\r\n\r\n\r\nещё ", "")) assertEquals(s, plainText(s))
    }

    @Test
    fun releaseIsReadClean() {
        val r = Json { ignoreUnknownKeys = true }.decodeFromString(
            ReleaseDto.serializer(),
            """{"id":1,"name":{"main":"Зам&#039;д","english":null},"description":"Раз<br>два","notification":null,"members":[{"id":"m","nickname":"Doran &amp; Rika"}]}""",
        )
        assertEquals("Зам'д", r.name.main)
        assertEquals(null, r.name.english)
        assertEquals("Раз\nдва", r.description)
        assertEquals("Doran & Rika", r.members.single().nickname)
        // сохранённое на диск читается тем же
        assertEquals(r, Json.decodeFromString(ReleaseDto.serializer(), Json.encodeToString(ReleaseDto.serializer(), r)))
    }

    /** «re:zero» сайт не находит, «re zero» — находит. */
    @Test
    fun signsDoNotHideResults() = runTest {
        val asked = mutableListOf<String>()
        val engine = MockEngine { req ->
            val q = req.url.parameters["query"].orEmpty(); asked += q
            respond(if (q == "re zero" || q == "ван-пис") """[{"id":1}]""" else "[]", headers = headersOf(HttpHeaders.ContentType, "application/json"))
        }
        val api = AniLibertyApi(createHttpClient(engine, "test"), MirrorManager(listOf("https://a.test")))
        assertEquals(1, api.search("re:zero").size)
        assertEquals(1, api.search("ван-пис").size)
        assertEquals(0, api.search("нет такого").size)
        assertEquals(0, api.search("!!!").size)
        assertEquals(listOf("re:zero", "re zero", "ван-пис", "нет такого", "!!!"), asked)
    }

    /** Две карточки с одним id закрывали бы приложение. */
    @Test
    fun repeatsAreDropped() = runTest {
        val engine = MockEngine { req ->
            val r = """{"id":7,"episodes":[{"id":"a"},{"id":"b"},{"id":"a"}]}"""
            val body = when (req.url.encodedPath.substringAfterLast('/')) {
                "latest" -> "[$r,{\"id\":8},$r]"
                "now" -> """{"today":[{"release":$r},{"release":$r}],"tomorrow":[{"release":$r}]}"""
                "releases" -> """{"data":[$r,$r],"meta":{"pagination":{"current_page":2,"total_pages":5}}}"""
                "years" -> "[2026,2025,2026]"
                else -> r
            }
            respond(body, headers = headersOf(HttpHeaders.ContentType, "application/json"))
        }
        val api = AniLibertyApi(createHttpClient(engine, "test"), MirrorManager(listOf("https://a.test")))
        assertEquals(listOf(7, 8), api.latestReleases().map { it.id })
        assertEquals(listOf("a", "b"), api.release("7").episodes.map { it.id })
        assertEquals(listOf(1, 1, 0), api.scheduleNow().let { listOf(it.today.size, it.tomorrow.size, it.yesterday.size) })
        val page = api.catalog(CatalogFilter(), 2)
        assertEquals(1, page.data.size)
        assertEquals(5, page.meta.pagination.totalPages)
        assertEquals(listOf(2026, 2025), api.catalogYears())
    }
}
