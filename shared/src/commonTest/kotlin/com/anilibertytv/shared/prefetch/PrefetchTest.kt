package com.anilibertytv.shared.prefetch

import com.anilibertytv.shared.storage.StorageMath.GB
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PrefetchTest {
    /** Пример из §5.5: Xiaomi TV Box S, 32 ГБ, свободно 16,8, скачано 1,7 → «Авто» 3,5 ГБ. */
    @Test fun autoLimitFromPlan() {
        val available = PrefetchSpace.available(32 * GB, 16_800_000_000L, 1_700_000_000L)
        assertEquals(15_300_000_000L, available)
        assertEquals(3_500_000_000L, PrefetchSpace.auto(available))
        assertEquals(4 * GB, PrefetchSpace.auto(100 * GB))
        assertEquals(0, PrefetchSpace.auto(1 * GB))
    }

    @Test fun manualLimitNeverAboveAvailable() {
        assertEquals(5 * GB, PrefetchSpace.limit(5 * GB, 15 * GB))
        assertEquals(15 * GB, PrefetchSpace.limit(20 * GB, 15 * GB))
        assertEquals(3_500_000_000L, PrefetchSpace.limit(null, 15_300_000_000L))
    }

    @Test fun choicesShowFirstTooBigOneGreyed() {
        val c = PrefetchSpace.choices(18_500_000_000L)
        assertEquals(listOf(1, 2, 5, 10, 15).map { it * GB to true } + (20 * GB to false), c)
    }

    @Test fun capacity() {
        val ep = 700_000_000L
        assertEquals(PrefetchCapacity.Off(PrefetchBlock.SmallDevice), PrefetchSpace.capacity(4 * GB, false, 3 * GB, 3 * GB, ep))
        assertEquals(PrefetchCapacity.Off(PrefetchBlock.LowRam), PrefetchSpace.capacity(32 * GB, true, 10 * GB, 3 * GB, ep))
        // макет 37: 8 ГБ, свободно 0,9 — нужно хотя бы запас 2 ГБ + серия
        assertEquals(PrefetchCapacity.Off(PrefetchBlock.NoSpace, 2 * GB + ep), PrefetchSpace.capacity(8 * GB, false, 0, 0, ep))
        assertEquals(PrefetchCapacity.OnlyCurrent, PrefetchSpace.capacity(32 * GB, false, 1 * GB, 1 * GB, ep))
        assertEquals(PrefetchCapacity.Full, PrefetchSpace.capacity(32 * GB, false, 15 * GB, 3_500_000_000L, ep))
    }

    @Test fun fitsHint() {
        assertEquals(PrefetchSpace.Fit.Anime(2), PrefetchSpace.fits(3_500_000_000L, 700_000_000L))
        assertEquals(PrefetchSpace.Fit.OneEpisode, PrefetchSpace.fits(1 * GB, 700_000_000L))
        assertEquals(PrefetchSpace.Fit.Anime(7), PrefetchSpace.fits(10 * GB, 700_000_000L))
        assertEquals(PrefetchSpace.Fit.None, PrefetchSpace.fits(0, 700_000_000L))
        assertEquals(650L, PrefetchSpace.average(700, 1, 600))
    }

    @Test fun rules() {
        assertFalse(PrefetchRules.canStart(4 * 60_000L))
        assertTrue(PrefetchRules.canStart(5 * 60_000L))
        val full = PrefetchCapacity.Full
        assertFalse(PrefetchRules.wantsNext(PrefetchMode.Both, full, currentComplete = true, positionMs = 600_000, durationMs = 1_440_000, hasNext = true))
        assertTrue(PrefetchRules.wantsNext(PrefetchMode.Both, full, currentComplete = true, positionMs = 720_000, durationMs = 1_440_000, hasNext = true))
        assertFalse(PrefetchRules.wantsNext(PrefetchMode.Both, full, currentComplete = false, positionMs = 900_000, durationMs = 1_440_000, hasNext = true))
        assertFalse(PrefetchRules.wantsNext(PrefetchMode.Current, full, currentComplete = true, positionMs = 900_000, durationMs = 1_440_000, hasNext = true))
        assertFalse(PrefetchRules.wantsNext(PrefetchMode.Both, PrefetchCapacity.OnlyCurrent, true, 900_000, 1_440_000, true))
        assertEquals(PrefetchRules.Keep.Nothing, PrefetchRules.onLeave(8 * 60_000L, finishedEpisode = false))
        assertEquals(PrefetchRules.Keep.CurrentAndCompleteNext, PrefetchRules.onLeave(8 * 60_000L, finishedEpisode = true))
        assertEquals(PrefetchRules.Keep.CurrentAndCompleteNext, PrefetchRules.onLeave(12 * 60_000L, finishedEpisode = false))
        assertEquals(PrefetchRules.Keep.CurrentAndCompleteNext, PrefetchRules.onLeave(2 * 60_000L, finishedEpisode = false, hadBefore = true))
        assertTrue(PrefetchRules.stale(0, PrefetchRules.STALE_MS + 1))
    }

    @Test fun evictOldestAnimeFirstButNotPlaying() {
        val items = listOf(
            PrefetchRules.Item(1, lastWatchedMs = 300, bytes = GB),
            PrefetchRules.Item(2, lastWatchedMs = 100, bytes = GB),
            PrefetchRules.Item(3, lastWatchedMs = 200, bytes = GB),
        )
        assertEquals(listOf(3), PrefetchRules.evict(items, playing = 2, need = GB / 2))
        assertEquals(listOf(2, 3), PrefetchRules.evict(items, playing = null, need = GB + 1))
    }

    @Test fun playlistAndSkippedSegments() {
        val text = """
            #EXTM3U
            #EXT-X-TARGETDURATION:12
            #EXTINF:10.0,
            https://cache.libria.fun/videos/media/ts/10338/11/720/abc_00000.ts
            #EXTINF:10.0,
            abc_00001.ts
            #EXTINF:10.0,
            abc_00002.ts
            #EXTINF:10.0,
            abc_00003.ts
            #EXT-X-ENDLIST
        """.trimIndent()
        val s = HlsPlaylist.parse(text, "https://cache.libria.fun/videos/media/ts/10338/11/720/abc.m3u8?countryIso=US")
        assertEquals(4, s.size)
        assertEquals("https://cache.libria.fun/videos/media/ts/10338/11/720/abc_00001.ts", s[1].url)
        assertEquals(30_000L, s[3].startMs)
        assertEquals("https://cache.libria.fun/videos/media/ts/10338/11/720/", HlsPlaylist.folder(s[0].url))
        // смотрим с 15 с, опенинг 20–30 с пропускается: качаем 1-й (идёт сейчас) и 3-й
        assertEquals(listOf(1, 3), PrefetchRules.wanted(s, 15_000, listOf(20_000L..30_000L)))
        assertEquals("https://h/x.ts", HlsPlaylist.key("https://h/x.ts?expires=1&extra=2"))
    }

    /** Замер на эмуляторе: 16 сегментов по 1–8 с и один за 13 с — интернет успевает, следующую качаем дальше. */
    @Test fun oneSlowSegmentDoesNotStopNext() {
        val speed = PrefetchSpeed()
        listOf(5_500L, 2_800, 2_700, 2_100, 900, 1_000, 3_700, 6_600, 4_200, 2_300, 2_400, 2_500, 3_100, 7_800, 2_000, 13_000).forEachIndexed { i, ms ->
            assertFalse(speed.add(ms, 10_000, now = i * 1_000L), "сегмент $i")
        }
        assertTrue(speed.enough(20_000))
    }

    /** Медленный интернет: следующую не качаем, а через минуту пробуем снова. */
    @Test fun slowInternetPausesNextForAMinute() {
        val speed = PrefetchSpeed()
        assertFalse(speed.add(9_000, 10_000, 0))
        assertFalse(speed.add(9_000, 10_000, 9_000))
        assertTrue(speed.add(9_000, 10_000, 18_000))
        assertFalse(speed.enough(18_000 + 59_000))
        assertTrue(speed.enough(18_000 + 60_000))
        // ожил — качаем дальше
        repeat(8) { assertFalse(speed.add(2_000, 10_000, 80_000)) }
        assertTrue(speed.enough(80_000))
    }
}
