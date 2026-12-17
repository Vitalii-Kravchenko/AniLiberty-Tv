package com.anilibertytv.shared

import com.anilibertytv.shared.api.ApiJson
import com.anilibertytv.shared.model.FranchiseDto
import com.anilibertytv.shared.model.PromotionDto
import com.anilibertytv.shared.model.ReleaseDto
import com.anilibertytv.shared.model.ScheduleNowDto
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Разбор настоящих ответов API (образцы сохранены 16.12.2026 и обрезаны). */
class DtoParsingTest {
    private fun read(name: String): String =
        requireNotNull(javaClass.getResource("/api/$name")) { name }.readText()

    @Test
    fun release() {
        val r = ApiJson.decodeFromString<ReleaseDto>(read("release.json"))
        assertEquals("kanata-kara", r.alias)
        assertEquals("16+", r.ageRating?.label)
        assertEquals("Четверг", r.publishDay?.description)
        assertEquals(10, r.rating?.distribution?.size)
        assertTrue(r.genres.isNotEmpty())
        assertTrue(r.members.isNotEmpty())
        val e = r.episodes.first()
        assertEquals("1", e.number)
        assertTrue(e.hasHls)
        assertNull(e.opening?.start)
        assertEquals(false, e.opening?.isValid)
        assertEquals(1420, e.duration)
    }

    @Test
    fun backgroundCovers() {
        // поле не описано в документации API: кадр 1920×1080 и миниатюра 32×18
        val json = """{"id": 1, "background_covers": [
            {"preview": "/storage/releases/background-covers/1/a.jpg", "thumbnail": "/storage/releases/background-covers/1/b.jpg"}]}"""
        val r = ApiJson.decodeFromString<ReleaseDto>(json)
        assertEquals("/storage/releases/background-covers/1/a.jpg", r.backgroundCovers.single().preview)
        assertEquals("/storage/releases/background-covers/1/b.jpg", r.backgroundCovers.single().thumbnail)
        assertTrue(ApiJson.decodeFromString<ReleaseDto>(read("release.json")).backgroundCovers.isEmpty())
        assertNotNull(ApiJson.decodeFromString<ReleaseDto>(read("release.json")).episodes.first().publishedAt)
    }

    @Test
    fun latestHasLatestEpisode() {
        val list = ApiJson.decodeFromString<List<ReleaseDto>>(read("latest.json"))
        assertEquals(2, list.size)
        val ep = assertNotNull(list.first().latestEpisode)
        assertTrue(ep.opening!!.isValid)
        assertNotNull(list.first().freshAt)
    }

    @Test
    fun scheduleNow() {
        val s = ApiJson.decodeFromString<ScheduleNowDto>(read("schedule_now.json"))
        assertTrue(s.today.isNotEmpty())
        assertTrue(s.today.first().release.name.main.isNotEmpty())
    }

    @Test
    fun promotionsAdsAreMarked() {
        val p = ApiJson.decodeFromString<List<PromotionDto>>(read("promotions.json"))
        assertTrue(p.first().isAd)
        assertNull(p.first().release)
        assertTrue(p.any { !it.isAd && it.release != null })
    }

    @Test
    fun franchise() {
        val f = ApiJson.decodeFromString<List<FranchiseDto>>(read("franchise.json")).single()
        assertEquals("Истории монстров", f.name)
        assertEquals(2, f.releases.size)
        assertNotNull(f.releases.first().release)
    }
}
