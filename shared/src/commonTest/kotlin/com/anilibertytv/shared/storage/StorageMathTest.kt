package com.anilibertytv.shared.storage

import com.anilibertytv.shared.storage.StorageMath.GB
import com.anilibertytv.shared.storage.StorageMath.MB
import kotlin.test.Test
import kotlin.test.assertEquals

class StorageMathTest {
    @Test fun reserveIsTenPercentButAtLeastTwoGb() {
        assertEquals(3_200 * MB, StorageMath.reserve(32 * GB))
        assertEquals(2 * GB, StorageMath.reserve(8 * GB))
        assertEquals(12_800 * MB, StorageMath.reserve(128 * GB))
    }

    @Test fun barMatchesMockup() {
        // макет 35: 32 ГБ, система 13,2, наше 2,0 (серии 1,7 + картинки 0,3), запас 3,2, свободно 13,6
        val bar = StorageMath.bar(total = 32 * GB, free = 16_800 * MB, ours = 2 * GB)
        assertEquals(StorageMath.Bar(system = 13_200 * MB, reserve = 3_200 * MB, free = 13_600 * MB), bar)
    }

    @Test fun barWhenAlmostFull() {
        // свободно меньше запаса: весь остаток — запас, «свободно» 0
        val bar = StorageMath.bar(total = 8 * GB, free = 1 * GB, ours = 100 * MB)
        assertEquals(StorageMath.Bar(system = 6_900 * MB, reserve = 1 * GB, free = 0), bar)
    }

    @Test fun formats() {
        assertEquals("0 МБ", StorageMath.format(0))
        assertEquals("45 МБ", StorageMath.format(45 * MB))
        assertEquals("0,3 ГБ", StorageMath.format(300 * MB))
        assertEquals("13,2 ГБ", StorageMath.format(13_200 * MB))
        assertEquals("32 ГБ", StorageMath.format(32 * GB))
        assertEquals("1 ГБ", StorageMath.format(999 * MB))
    }
}
