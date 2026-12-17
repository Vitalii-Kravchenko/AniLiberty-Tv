package com.anilibertytv.box

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.anilibertytv.box.core.data.Cached
import com.anilibertytv.box.core.data.DiskCache
import com.anilibertytv.box.feature.home.HomeSnapshot
import com.anilibertytv.box.feature.release.ReleaseSnapshot
import com.anilibertytv.shared.account.HistoryItemDto
import com.anilibertytv.shared.account.HistoryPageDto
import com.anilibertytv.shared.api.ApiJson
import com.anilibertytv.shared.model.FranchiseDto
import com.anilibertytv.shared.model.GenreDto
import com.anilibertytv.shared.model.PageDto
import com.anilibertytv.shared.model.PageMetaDto
import com.anilibertytv.shared.model.PromotionDto
import com.anilibertytv.shared.model.ReleaseDto
import com.anilibertytv.shared.model.ScheduleItemDto
import com.anilibertytv.shared.model.VideoDto
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.io.File

/**
 * Кеш ответов сервера на диске (§6.4): настоящие ответы API (образцы из shared) переживают
 * запись и чтение без потерь, сроки свежести и чистка работают, испорченная запись не ломает экран.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class DiskCacheTest {
    private val cache = DiskCache(ApplicationProvider.getApplicationContext<Context>())

    private fun read(name: String): String = File("../shared/src/jvmTest/resources/api/$name").readText()

    @Before fun clean() = runBlocking { cache.clear() }

    @Test fun releaseSnapshotRoundTrip() = runBlocking {
        val snap = ReleaseSnapshot(
            release = ApiJson.decodeFromString<ReleaseDto>(read("release.json")),
            franchise = ApiJson.decodeFromString<List<FranchiseDto>>(read("franchise.json")).single(),
            similar = ApiJson.decodeFromString<List<ReleaseDto>>(read("latest.json")),
        )
        cache.write("release:kanata-kara", ReleaseSnapshot.serializer(), snap, now = 1_000)
        val back = requireNotNull(cache.read("release:kanata-kara", ReleaseSnapshot.serializer()))
        assertEquals(snap, back.value)
        assertEquals(1_000L, back.savedAt)
        // серии, опенинги и команда на месте — релиз без сети откроется целиком
        assertTrue(back.value.release.episodes.isNotEmpty())
        assertTrue(back.value.release.members.isNotEmpty())
    }

    @Test fun homeSnapshotRoundTrip() = runBlocking {
        val latest = ApiJson.decodeFromString<List<ReleaseDto>>(read("latest.json"))
        val snap = HomeSnapshot(
            promos = ApiJson.decodeFromString<List<PromotionDto>>(read("promotions.json")),
            latest = latest,
            today = ApiJson.decodeFromString<List<ScheduleItemDto>>(read("schedule_week.json")).take(5),
            recommended = latest.reversed(),
            videos = ApiJson.decodeFromString<List<VideoDto>>(read("videos.json")),
            season = latest,
            franchises = ApiJson.decodeFromString<List<FranchiseDto>>(read("franchise.json")),
            genres = ApiJson.decodeFromString<List<GenreDto>>(read("genres.json")),
        )
        cache.write("home", HomeSnapshot.serializer(), snap)
        assertEquals(snap, cache.read("home", HomeSnapshot.serializer())?.value)
    }

    @Test fun scheduleAndMyPagesRoundTrip() = runBlocking {
        val week = ApiJson.decodeFromString<List<ScheduleItemDto>>(read("schedule_week.json"))
        val weekSer = ListSerializer(ScheduleItemDto.serializer())
        cache.write("schedule:week", weekSer, week)
        assertEquals(week, cache.read("schedule:week", weekSer)?.value)

        val favs = ApiJson.decodeFromString<PageDto<ReleaseDto>>(read("account_favorites.json"))
        val favSer = PageDto.serializer(ReleaseDto.serializer())
        cache.write("my:Favorites:FreshDesc", favSer, favs)
        assertEquals(favs, cache.read("my:Favorites:FreshDesc", favSer)?.value)

        val h = ApiJson.decodeFromString<HistoryPageDto>(read("account_history.json"))
        val hist = PageDto(h.data, PageMetaDto(h.meta.pagination))
        val histSer = PageDto.serializer(HistoryItemDto.serializer())
        cache.write("my:History:null", histSer, hist)
        assertEquals(hist, cache.read("my:History:null", histSer)?.value)
    }

    @Test fun freshness() {
        val c = Cached(Unit, savedAt = 10_000)
        assertTrue(c.fresh(DiskCache.HOME_TTL_MS, now = 10_000 + DiskCache.HOME_TTL_MS - 1))
        assertFalse(c.fresh(DiskCache.HOME_TTL_MS, now = 10_000 + DiskCache.HOME_TTL_MS))
        // часы приставки ушли назад — не считаем свежим
        assertFalse(c.fresh(DiskCache.HOME_TTL_MS, now = 9_000))
    }

    @Test fun cleanupKeepsRecentReleasesAndDropsOld() = runBlocking {
        val now = 100L * 24 * 60 * 60 * 1000
        val s = Int.serializer()
        repeat(DiskCache.KEEP_RELEASES + 2) { cache.write("release:$it", s, it, now = now - 1_000 + it) }
        cache.write("home", s, 1, now = now - DiskCache.MAX_AGE_MS - 1)
        cache.write("schedule:week", s, 2, now = now - 60_000)
        cache.cleanup(now = now)
        assertNull(cache.read("release:0", s))
        assertNull(cache.read("release:1", s))
        assertNotNull(cache.read("release:2", s))
        assertNotNull(cache.read("release:${DiskCache.KEEP_RELEASES + 1}", s))
        assertNull("старше 14 дней", cache.read("home", s))
        assertNotNull(cache.read("schedule:week", s))
    }

    @Test fun removePrefixAndClear() = runBlocking {
        val s = Int.serializer()
        cache.write("my:Favorites:FreshDesc", s, 1)
        cache.write("my:History:null", s, 2)
        cache.write("home", s, 3)
        cache.remove(DiskCache.MY_PREFIX)
        assertNull(cache.read("my:Favorites:FreshDesc", s))
        assertNull(cache.read("my:History:null", s))
        assertEquals(3, cache.read("home", s)?.value)
        assertTrue(cache.bytes() > 0)
        cache.clear()
        assertNull(cache.read("home", s))
    }

    @Test fun brokenEntryReadsAsMissing() = runBlocking {
        cache.write("home", ListSerializer(Int.serializer()), listOf(1, 2, 3))
        // формат поменялся между версиями — кеш просто пуст, экран идёт в сеть
        assertNull(cache.read("home", HomeSnapshot.serializer()))
    }
}
