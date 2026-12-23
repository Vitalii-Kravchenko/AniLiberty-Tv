package com.anilibertytv.shared.catalog

import kotlin.test.Test
import kotlin.test.assertEquals

class EpisodeTotalTest {
    @Test
    fun totalIsNotLessThanShown() {
        assertEquals(12, totalFor(12, 12))
        assertEquals(24, totalFor(12.5, 24))
        assertEquals(null, totalFor(13, 12))
        assertEquals(null, totalFor(12.5, 12))
        assertEquals(null, totalFor(1, null))
        assertEquals(null, totalFor(0, 0))
    }
}
