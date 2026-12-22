package com.anilibertytv.box

import android.app.Application
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.ByteArrayDataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.CacheWriter
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.anilibertytv.box.core.prefetch.CachedEpisode
import com.anilibertytv.box.core.prefetch.CachedRelease
import com.anilibertytv.box.core.prefetch.EpisodeStore
import com.anilibertytv.box.core.player.PlaybackQuality
import com.anilibertytv.shared.player.Quality
import com.anilibertytv.shared.prefetch.HlsPlaylist
import com.anilibertytv.shared.prefetch.PrefetchRules
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** Серии на диске (§5.5): ключи без подписи, удаление по аниме, уборка давно не смотренного и обрывков. */
@OptIn(UnstableApi::class)
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class EpisodeStoreTest {
    private val context = ApplicationProvider.getApplicationContext<Application>()
    private val store = EpisodeStore(context)

    // release() повторно ничего не делает — тест перезапуска освобождает кеш сам
    @After fun close() = store.cache.release()

    private fun put(url: String, size: Int) {
        val ds = CacheDataSource(store.cache, ByteArrayDataSource(ByteArray(size)))
        CacheWriter(ds, DataSpec.Builder().setUri(url).setKey(HlsPlaylist.key(url)).build(), null, null).cache()
    }

    private fun folder(release: Int, ep: Int) = "https://cache.libria.fun/videos/media/ts/$release/$ep/720/"

    @Test fun storeRemoveAndCleanup() {
        val now = System.currentTimeMillis()
        put(folder(1, 5) + "a_00000.ts?expires=1&extra=x", 1_000)
        put(folder(1, 5) + "a_00001.ts", 2_000)
        put(folder(2, 3) + "b_00000.ts", 500)
        put(folder(9, 1) + "orphan_00000.ts", 700)
        assertTrue(store.isComplete(folder(1, 5) + "a_00000.ts"))
        assertEquals(3_000L, store.bytes(folder(1, 5)))

        store.update {
            listOf(
                CachedRelease(1, "a", "Ночь дурака", lastWatchedMs = now, episodes = listOf(CachedEpisode("e5", "5", 720, folder(1, 5), 2, complete = true))),
                CachedRelease(2, "b", "Старое", lastWatchedMs = now - PrefetchRules.STALE_MS - 1, episodes = listOf(CachedEpisode("e3", "3", 720, folder(2, 3), 1))),
            )
        }
        // давно не смотренное аниме и кусок, которого нет в списке, уходят; свежее остаётся
        store.cleanup(now)
        assertEquals(listOf(1), store.releases.value.map { it.id })
        assertEquals(0L, store.bytes(folder(2, 3)))
        assertEquals(0L, store.bytes(folder(9, 1)))
        assertEquals(3_000L, store.totalBytes())

        store.removeRelease(1)
        assertTrue(store.releases.value.isEmpty())
        assertFalse(store.isComplete(folder(1, 5) + "a_00000.ts"))
        assertEquals(0L, store.totalBytes())
    }

    /** Память кончилась, и Android сам стёр кеш приложения: стёртое больше не числится скачанным. */
    @Test fun systemWipedCacheIsForgotten() {
        put(folder(1, 5) + "a_00000.ts", 1_000)
        put(folder(1, 5) + "a_00001.ts", 2_000)
        put(folder(2, 3) + "b_00000.ts", 500)
        put(folder(3, 1) + "c_00000.ts", 700)
        store.update {
            listOf(
                CachedRelease(1, "a", "Стёрто частью", episodes = listOf(CachedEpisode("e5", "5", 720, folder(1, 5), 2, complete = true, size = 3_000))),
                CachedRelease(2, "b", "Стёрто всё", episodes = listOf(CachedEpisode("e3", "3", 720, folder(2, 3), 1, complete = true, size = 500))),
                CachedRelease(3, "c", "Цело", episodes = listOf(CachedEpisode("e1", "1", 720, folder(3, 1), 1, complete = true, size = 700))),
            )
        }
        val gone = listOf(folder(1, 5) + "a_00001.ts", folder(2, 3) + "b_00000.ts")
        gone.forEach { key -> store.cache.getCachedSpans(key).forEach { assertTrue(it.file!!.delete()) } }
        assertTrue("кеш Media3 сам о стёртом не знает", store.isComplete(gone[0]))

        store.dropLost()
        assertEquals(listOf(1, 3), store.releases.value.map { it.id })
        assertEquals(null, store.completeHeight("e5"))
        assertEquals(720, store.completeHeight("e1"))
        assertFalse(store.isComplete(gone[0]))
        assertTrue(store.isComplete(folder(1, 5) + "a_00000.ts"))
        assertEquals(1_700L, store.totalBytes())
    }

    /** Скачанная целиком серия играет в своём качестве в «Авто», но не вопреки выбору человека. */
    @Test fun autoPlaysDownloadedQuality() {
        val ep = Samples.release.episodes.first().copy(id = "e4", hls480 = "https://x/480.m3u8", hls720 = "https://x/720.m3u8", hls1080 = "https://x/1080.m3u8")
        fun copies(vararg c: CachedEpisode) = store.update { listOf(CachedRelease(7, "x", "Аниме", episodes = c.toList())) }
        fun pick(chosen: Quality?, auto: Quality) = PlaybackQuality.pick(ep, chosen, store.completeHeight(ep.id)) { auto }

        copies(CachedEpisode("e4", "4", 1080, folder(7, 4), 142))
        assertEquals("скачана не вся — качество обычное", Quality.P720, pick(null, Quality.P720))
        copies(CachedEpisode("e4", "4", 1080, folder(7, 4), 142, complete = true))
        assertEquals("без сети «Авто» — 720p, а на диске 1080p", Quality.P1080, pick(null, Quality.P720))
        copies(CachedEpisode("e4", "4", 720, folder(7, 4), 142, complete = true))
        assertEquals(Quality.P720, pick(null, Quality.P1080))
        assertEquals("выбор человека важнее", Quality.P1080, pick(Quality.P1080, Quality.P1080))
        copies(CachedEpisode("e5", "5", 720, folder(7, 5), 142, complete = true))
        assertEquals("скачана другая серия", Quality.P1080, pick(null, Quality.P1080))
    }

    @Test fun indexSurvivesRestart() {
        store.update { listOf(CachedRelease(7, "x", "Аниме", episodes = listOf(CachedEpisode("e1", "1", 1080, folder(7, 1))))) }
        store.cache.release()
        val again = EpisodeStore(context)
        try {
            assertEquals("Аниме", again.load().single().name)
        } finally {
            again.cache.release()
        }
    }
}
