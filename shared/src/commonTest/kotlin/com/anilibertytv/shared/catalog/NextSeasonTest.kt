package com.anilibertytv.shared.catalog

import com.anilibertytv.shared.model.FranchiseDto
import com.anilibertytv.shared.model.FranchiseReleaseDto
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class NextSeasonTest {
    private fun franchise(vararg ids: Pair<Int, Int>) = FranchiseDto("f", releases = ids.map { (order, id) -> FranchiseReleaseDto(order, id) })

    @Test fun nextBySortOrderNotByListPosition() {
        val f = franchise(3 to 30, 1 to 10, 2 to 20)
        assertEquals(20, NextSeason.after(listOf(f), 10))
        assertEquals(30, NextSeason.after(listOf(f), 20))
        assertNull(NextSeason.after(listOf(f), 30))
    }

    @Test fun noFranchiseOrUnknownRelease() {
        assertNull(NextSeason.after(emptyList(), 10))
        assertNull(NextSeason.after(listOf(franchise(1 to 10, 2 to 20)), 99))
    }

    @Test fun secondFranchiseWhenFirstEndsHere() {
        val a = franchise(1 to 5, 2 to 10)
        val b = franchise(1 to 10, 2 to 11)
        assertEquals(11, NextSeason.after(listOf(a, b), 10))
    }
}
