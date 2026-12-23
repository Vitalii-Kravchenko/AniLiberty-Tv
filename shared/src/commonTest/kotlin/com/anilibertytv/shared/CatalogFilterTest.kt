package com.anilibertytv.shared

import com.anilibertytv.shared.catalog.AnimeSeason
import com.anilibertytv.shared.catalog.CatalogFilter
import com.anilibertytv.shared.api.AniLibertyApi
import com.anilibertytv.shared.api.createHttpClient
import com.anilibertytv.shared.catalog.seasonOngoing
import com.anilibertytv.shared.catalog.seasonOngoingFilter
import com.anilibertytv.shared.mirror.MirrorManager
import com.anilibertytv.shared.model.MemberDto
import com.anilibertytv.shared.model.ValueDto
import com.anilibertytv.shared.schedule.isoDay
import com.anilibertytv.shared.team.TeamDirectory
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class CatalogFilterTest {
    @Test
    fun defaultSendsOnlySorting() {
        val f = CatalogFilter()
        assertTrue(f.isDefault)
        assertEquals(listOf("f[sorting]" to "FRESH_AT_DESC"), f.queryParams())
        assertEquals(0, f.activeCount)
    }

    @Test
    fun allFilters() {
        val f = CatalogFilter(
            sorting = "RATING_DESC",
            genres = setOf(15, 8),
            types = setOf("TV", "ONA"),
            seasons = setOf("autumn"),
            yearFrom = 2021,
            yearTo = 2019,
            ageRatings = setOf("R16_PLUS"),
            publishStatuses = setOf("IS_ONGOING"),
            productionStatuses = setOf("IS_IN_PRODUCTION"),
        )
        val p = f.queryParams().toMap()
        assertEquals("8,15", p["f[genres]"])
        assertEquals("ONA,TV", p["f[types]"])
        // перепутанные годы меняются местами
        assertEquals("2019", p["f[years][from_year]"])
        assertEquals("2021", p["f[years][to_year]"])
        assertEquals("IS_IN_PRODUCTION", p["f[production_statuses]"])
        assertEquals(9, f.activeCount)
    }

    @Test
    fun seasons() {
        assertEquals(AnimeSeason.Winter, AnimeSeason.ofMonth(1))
        assertEquals(AnimeSeason.Spring, AnimeSeason.ofMonth(6))
        assertEquals(AnimeSeason.Summer, AnimeSeason.ofMonth(7))
        assertEquals(AnimeSeason.Autumn, AnimeSeason.ofMonth(12))
        val p = seasonOngoingFilter(2026, 12).queryParams().toMap()
        assertEquals("autumn", p["f[seasons]"])
        assertEquals("2026", p["f[years][from_year]"])
        assertEquals("IS_ONGOING", p["f[publish_statuses]"])
        assertEquals("RATING_DESC", p["f[sorting]"])
    }

    /** 1 января новый сезон почти пуст — в ряду прошлый; набралось шесть — новый. */
    @Test
    fun previousSeasonUntilNewOneFills() = runTest {
        var fresh = 1
        val asked = mutableListOf<String>()
        val client = createHttpClient(MockEngine { req ->
            val p = req.url.parameters
            val key = "${p["f[seasons]"]} ${p["f[years][from_year]"]}"
            asked += key
            val n = if (key in listOf("winter 2027", "spring 2026")) fresh else 9
            respond("""{"data":[${(1..n).joinToString { """{"id":$it,"alias":"$key"}""" }}],"meta":{"pagination":{"total":$n}}}""", headers = headersOf(HttpHeaders.ContentType, "application/json"))
        }, "test")
        val api = AniLibertyApi(client, MirrorManager(listOf("https://aniliberty.top")))
        assertEquals("autumn 2026", api.seasonOngoing(2027, 1, 20).first().alias)
        assertEquals("winter 2026", api.seasonOngoing(2026, 4, 20).first().alias)
        fresh = 6
        assertEquals("winter 2027", api.seasonOngoing(2027, 2, 20).first().alias)
        assertEquals(listOf("winter 2027", "autumn 2026", "spring 2026", "winter 2026", "winter 2027"), asked)
    }

    @Test
    fun isoDays() {
        assertEquals(1, isoDay(1))
        assertEquals(7, isoDay(7))
        assertEquals(1, isoDay(8))
    }

    @Test
    fun membersGroupedWithoutDuplicates() {
        val m = listOf(
            MemberDto("1", ValueDto("translating", "Перевод и адаптация"), "A"),
            MemberDto("2", ValueDto("voicing", "Озвучка"), "B"),
            MemberDto("3", ValueDto("voicing", "Озвучка"), "b"),
            MemberDto("4", ValueDto("custom", "Что-то новое"), "C"),
            MemberDto("5", null, "D"),
        )
        val g = TeamDirectory.groupMembers(m)
        assertEquals(listOf("Озвучка", "Перевод и адаптация", "Что-то новое"), g.map { it.first })
        assertEquals(1, g.first().second.size)
        assertEquals("К", TeamDirectory.initial("_кот"))
        assertEquals("?", TeamDirectory.initial("__"))
    }
}
