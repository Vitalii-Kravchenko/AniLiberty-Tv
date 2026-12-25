package com.anilibertytv.shared.prefetch

import com.anilibertytv.shared.prefetch.DownloadSpace.Answer
import com.anilibertytv.shared.storage.StorageMath
import com.anilibertytv.shared.storage.StorageMath.GB
import com.anilibertytv.shared.storage.StorageMath.MB
import kotlin.test.Test
import kotlin.test.assertEquals

class DownloadSpaceTest {
    @Test fun needGrowsWithDuration() {
        assertEquals(700 * MB, DownloadSpace.need(700 * MB, 24 * 60))
        assertEquals(2_800 * MB, DownloadSpace.need(700 * MB, 96 * 60))
        // длительности нет — как обычная серия
        assertEquals(700 * MB, DownloadSpace.need(700 * MB, null))
        assertEquals(700 * MB, DownloadSpace.need(700 * MB, 0))
        // уже скачанное заранее второй раз не считается
        assertEquals(300 * MB, DownloadSpace.need(700 * MB, 24 * 60, onDisk = 400 * MB))
        assertEquals(0, DownloadSpace.need(700 * MB, 24 * 60, onDisk = 900 * MB))
    }

    @Test fun reserveIsNeverTouched() {
        val total = 8 * GB
        val reserve = StorageMath.reserve(total)
        assertEquals(1 * GB, DownloadSpace.free(total, reserve + GB, prefetched = 0, queued = 0))
        // «Серии заранее» уступают место, а обещанное очереди занято
        assertEquals(1_500 * MB, DownloadSpace.free(total, reserve + GB, prefetched = GB, queued = 500 * MB))
        assertEquals(0, DownloadSpace.free(total, reserve / 2, prefetched = 0, queued = 0))
    }

    @Test fun answers() {
        assertEquals(Answer.Fits, DownloadSpace.check(need = GB, free = 5 * GB, limit = 3 * GB, used = GB))
        assertEquals(Answer.NoSpace(GB, 600 * MB), DownloadSpace.check(need = GB, free = 600 * MB, limit = 3 * GB, used = 0))
        assertEquals(Answer.OverLimit(GB, 3 * GB, 2_500 * MB), DownloadSpace.check(need = GB, free = 5 * GB, limit = 3 * GB, used = 2_500 * MB))
        // «Скачать всё равно» — о лимите; запас системы так не отдать
        assertEquals(Answer.Fits, DownloadSpace.check(GB, 5 * GB, 3 * GB, 2_500 * MB, limitAgreed = true))
        assertEquals(Answer.NoSpace(GB, 0), DownloadSpace.check(GB, 0, 3 * GB, 2_500 * MB, limitAgreed = true))
        assertEquals(Answer.Fits, DownloadSpace.check(GB, 5 * GB, limit = 0, used = 9 * GB))
    }

    @Test fun retries() = assertEquals(listOf(5L, 10L, 20L, 40L, 60L, 60L), listOf(1, 2, 3, 4, 5, 90).map { DownloadSpace.retryDelayMs(it) / 1000 })

    /** Размер по сериям того же аниме: по весу секунды; без длительности — не по чему. */
    @Test fun sizeLikeOtherEpisodes() {
        assertEquals(null, DownloadSpace.like(emptyList(), 1440))
        assertEquals(null, DownloadSpace.like(listOf(500_000_000L to 0), 1440))
        val known = listOf(500_000_000L to 1400, 600_000_000L to 1500)
        assertEquals((1_100_000_000.0 / 2900 * 1440).toLong(), DownloadSpace.like(known, 1440))
        assertEquals((1_100_000_000.0 / 2900 * 1450).toLong(), DownloadSpace.like(known, null))
    }

    /** Размер серии: своё среднее, иначе — от другого качества, иначе — верхняя граница. */
    @Test fun episodeSizeByQuality() {
        assertEquals(1_400_000_000L, PrefetchSpace.episode(1080, emptyMap()))
        assertEquals(700_000_000L, PrefetchSpace.episode(720, emptyMap()))
        val known = mapOf(1080 to 900_000_000L)
        assertEquals(900_000_000L, PrefetchSpace.episode(1080, known))
        assertEquals(450_000_000L, PrefetchSpace.episode(720, known))
        assertEquals(225_000_000L, PrefetchSpace.episode(480, known))
        assertEquals(380_000_000L, PrefetchSpace.episode(720, known + (720 to 380_000_000L)))
        assertEquals(350_000_000L, PrefetchSpace.episode(480, mapOf(1080 to 0L)))
    }
}
