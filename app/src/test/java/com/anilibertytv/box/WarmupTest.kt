package com.anilibertytv.box

import android.app.Application
import android.net.ConnectivityManager
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.anilibertytv.box.core.datastore.UiPrefs
import com.anilibertytv.box.core.diag.AppLog
import com.anilibertytv.box.core.prefetch.EpisodeStore
import com.anilibertytv.box.core.prefetch.PlaybackWarmup
import com.anilibertytv.box.core.prefetch.WarmupRules
import okhttp3.MediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody
import okio.Buffer
import okio.BufferedSource
import okio.Source
import okio.Timeout
import okio.buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.util.concurrent.CopyOnWriteArrayList

/** «Быстрый старт» (§14 п.2): начали смотреть — он уступает плееру, а начатое не копится на диске. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], application = Application::class)
class WarmupTest {
    private val context = ApplicationProvider.getApplicationContext<Application>()
    private val store = EpisodeStore(context)
    private val asked = CopyOnWriteArrayList<String>()

    /** Сегмент идёт по капле и сам не кончается. */
    private class Drip : ResponseBody() {
        private val source = object : Source {
            override fun read(sink: Buffer, byteCount: Long): Long { Thread.sleep(5); sink.write(ByteArray(1_024)); return 1_024 }
            override fun timeout() = Timeout.NONE
            override fun close() = Unit
        }.buffer()
        override fun contentType(): MediaType? = null
        override fun contentLength() = -1L
        override fun source(): BufferedSource = source
    }

    private val http = OkHttpClient.Builder().addInterceptor { chain ->
        val url = chain.request().url
        asked += url.pathSegments.last()
        val body = if (url.encodedPath.endsWith(".m3u8")) ResponseBody.create(null, "#EXTM3U\n#EXT-X-TARGETDURATION:10\n#EXTINF:10.0,\na_00000.ts\n#EXTINF:10.0,\na_00001.ts\n#EXT-X-ENDLIST\n") else Drip()
        Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("-").body(body).build()
    }.build()

    private val warmup by lazy {
        val cm = context.getSystemService(ConnectivityManager::class.java)
        shadowOf(cm).setActiveNetworkInfo(cm.getNetworkInfo(ConnectivityManager.TYPE_WIFI))
        PlaybackWarmup(context, store, UiPrefs(context), AppLog(context), http)
    }

    @After fun close() = store.cache.release()

    private fun episode(n: Int) = Samples.release.episodes.first()
        .copy(id = "e$n", hls480 = null, hls720 = "https://cache.libria.fun/videos/media/ts/$n/1/720/abc.m3u8", hls1080 = null)

    private fun until(what: String, block: () -> Boolean) {
        val end = System.currentTimeMillis() + 10_000
        while (!block()) { if (System.currentTimeMillis() > end) throw AssertionError("не дождались: $what; $asked; ${store.cache.keys}"); Thread.sleep(20) }
    }

    private fun segments() = asked.count { it.endsWith(".ts") }

    @Test fun stopsForPlayerAndStartsAgain() {
        warmup.warm(episode(1), 0)
        until("сегмент пошёл") { segments() == 1 }
        Thread.sleep(200)
        warmup.stop()
        until("начатое — на диске") { store.cache.keys.any { store.cache.getCachedSpans(it).isNotEmpty() } }
        val size = store.cache.cacheSpace
        Thread.sleep(300)
        assertTrue("что-то записано", size > 0)
        assertEquals("после остановки не качает", size, store.cache.cacheSpace)
        // вернулись на страницу с того же места: готовим дальше, а не считаем готовым
        warmup.warm(episode(1), 0)
        until("снова") { segments() == 2 }
        warmup.stop()
    }

    @Test fun unfinishedStartsDoNotPileUp() {
        for (n in 1..WarmupRules.KEEP + 2) {
            warmup.warm(episode(n), 0)
            until("сегмент $n") { segments() == n }
            Thread.sleep(100)
            warmup.stop()
            until("записано $n") { store.cache.keys.any { "/$n/1/720/" in it && store.cache.getCachedSpans(it).isNotEmpty() } }
            Thread.sleep(100)
        }
        until("лишнее удалено") { store.cache.keys.size == WarmupRules.KEEP }
        assertTrue("первые", store.cache.keys.none { "/1/1/720/" in it || "/2/1/720/" in it })
    }
}
