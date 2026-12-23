package com.anilibertytv.shared.catalog

import com.anilibertytv.shared.model.FranchiseDto
import com.anilibertytv.shared.model.FranchiseReleaseDto
import com.anilibertytv.shared.model.ReleaseDto
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame

class FranchisePartsTest {
    private fun part(id: Int, year: Int?, episodes: Int?) =
        FranchiseReleaseDto(id, id, ReleaseDto(id = id, year = year, episodesTotal = episodes))

    private fun franchise(total: Int?, vararg parts: FranchiseReleaseDto) = FranchiseDto(
        "f", "Семья шпиона", firstYear = 2023, lastYear = 2023, totalEpisodes = 1, totalReleases = total,
        totalDuration = "1 час 49 минут", releases = parts.toList(),
    )

    /** Как на сайте 23.12.2026: пять частей, а счётчики — от одного фильма. */
    @Test
    fun countsComeFromParts() {
        val f = franchise(1, part(1, 2022, 12), part(2, 2022, 13), part(3, 2023, 12), part(4, 2023, 1), part(5, 2025, 13)).tidy()
        assertEquals(listOf(2022, 2025, 5, 51), listOf(f.firstYear, f.lastYear, f.totalReleases, f.totalEpisodes))
        assertEquals(null, f.totalDuration)
    }

    @Test
    fun unknownEpisodesAreNotCounted() {
        val f = franchise(null, part(1, 2022, 12), part(2, null, null)).tidy()
        assertEquals(listOf(2022, 2022, 2, null), listOf(f.firstYear, f.lastYear, f.totalReleases, f.totalEpisodes))
    }

    @Test
    fun matchingCountsStay() {
        val f = franchise(2, part(1, 2022, 12), part(2, 2023, 12))
        assertSame(f, f.tidy())
        val short = franchise(5)
        assertSame(short, short.tidy())
    }

    @Test
    fun repeatedPartIsDropped() {
        val f = franchise(2, part(1, 2022, 12), part(2, 2023, 12), part(1, 2022, 12)).tidy()
        assertEquals(listOf(1, 2), f.releases.map { it.releaseId })
        assertEquals("1 час 49 минут", f.totalDuration)
    }
}
