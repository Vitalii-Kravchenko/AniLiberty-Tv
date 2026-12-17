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
