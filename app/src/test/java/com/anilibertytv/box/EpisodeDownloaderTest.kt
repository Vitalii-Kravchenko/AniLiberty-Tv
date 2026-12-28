package com.anilibertytv.box

import com.anilibertytv.box.core.datastore.UiPrefs
import android.app.Application
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.NetworkInfo
import android.os.Looper
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.ByteArrayDataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.CacheWriter
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.anilibertytv.box.core.data.DiskCache
import com.anilibertytv.box.core.diag.AppLog
import com.anilibertytv.box.core.prefetch.CachedEpisode
import com.anilibertytv.box.core.prefetch.CachedRelease
import com.anilibertytv.box.core.prefetch.DownloadAsk
import com.anilibertytv.box.core.prefetch.DownloadPhase
import com.anilibertytv.box.core.prefetch.DownloadStore
import com.anilibertytv.box.core.prefetch.EpisodePrefetcher
import com.anilibertytv.box.core.prefetch.EpisodeStore
import com.anilibertytv.box.core.prefetch.PlaySession
import com.anilibertytv.shared.api.AniLibertyApi
import com.anilibertytv.shared.mirror.MirrorManager
import com.anilibertytv.shared.api.createHttpClient
import com.anilibertytv.shared.model.EpisodeDto
import com.anilibertytv.shared.model.NameDto
import com.anilibertytv.shared.model.ReleaseDto
import com.anilibertytv.shared.player.Quality
import com.anilibertytv.shared.prefetch.HlsPlaylist
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.headersOf
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowNetworkCapabilities
import org.robolectric.shadows.ShadowNetworkInfo
import org.robolectric.shadows.ShadowStatFs
import java.io.IOException
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** Загрузка серий вручную (§5.6): очередь, перенос из «Серий заранее», обрыв, место, удаление. */
@OptIn(UnstableApi::class)
@RunWith(AndroidJUnit4::class)
@Suppress("DEPRECATION")
@Config(sdk = [35], application = Application::class)
class EpisodeDownloaderTest {
    private val context = ApplicationProvider.getApplicationContext<Application>()
    private val disk = DiskCache(context)
    private val asked: MutableList<String> = Collections.synchronizedList(mutableListOf())
    @Volatile private var fail: (String) -> Boolean = { false }
    @Volatile private var gate: CountDownLatch? = null

    /** Плейлист из трёх кусков по 1000 байт. */
    private val http = OkHttpClient.Builder().addInterceptor { chain ->
        val url = chain.request().url.toString()
        asked += url.substringAfter("/ts/")
        if (url.endsWith("_00001.ts")) gate?.await(8, TimeUnit.SECONDS)
        if (fail(url)) throw IOException("обрыв")
        val body = when {
            url.endsWith(".m3u8") -> "#EXTM3U\n" + (0..2).joinToString("") { "#EXTINF:10.0,\n${url.substringBeforeLast('/')}/s_0000$it.ts\n" } + "#EXT-X-ENDLIST\n"
            url.endsWith(".ts") -> "x".repeat(1000)
            else -> "картинка"
        }
        Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("OK").body(body.toResponseBody()).build()
    }.build()

    private fun playlist(n: Int) = "https://cache.libria.fun/videos/media/ts/1/$n/720/list.m3u8"
    private fun episode(n: Int) = EpisodeDto(id = "e$n", ordinal = n.toDouble(), duration = 1440, hls720 = playlist(n))
    private val release = ReleaseDto(id = 1, alias = "anime", name = NameDto(main = "Аниме"), episodes = (1..3).map(::episode))

    private val api = AniLibertyApi(
        createHttpClient(MockEngine { respond("{}", headers = headersOf(HttpHeaders.ContentType, "application/json")) }, "test"),
        MirrorManager(listOf("https://aniliberty.top")),
    )
    private lateinit var episodes: EpisodeStore
    private lateinit var downloader: com.anilibertytv.box.core.prefetch.EpisodeDownloader
    private lateinit var prefetcher: EpisodePrefetcher
    private val store get() = episodes.downloads

    private fun space(freeGb: Double) = ShadowStatFs.registerStats(context.filesDir.path, (32e9 / 4096).toInt(), (freeGb * 1e9 / 4096).toInt(), (freeGb * 1e9 / 4096).toInt())

    private fun network(metered: Boolean = false) {
        val cm = context.getSystemService(ConnectivityManager::class.java)
        val type = if (metered) ConnectivityManager.TYPE_MOBILE else ConnectivityManager.TYPE_WIFI
        shadowOf(cm).setActiveNetworkInfo(ShadowNetworkInfo.newInstance(NetworkInfo.DetailedState.CONNECTED, type, 0, true, NetworkInfo.State.CONNECTED))
        val caps = ShadowNetworkCapabilities.newInstance()
        shadowOf(caps).addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        shadowOf(cm).setNetworkCapabilities(cm.activeNetwork, caps)
    }

    private fun open() {
        episodes = EpisodeStore(context)
        prefetcher = EpisodePrefetcher(context, episodes, http, AppLog(context))
        downloader = downloaderOf(context, episodes, api, disk, http, AppLog(context), prefetcher)
    }

    @Before fun setUp() {
        space(20.0)
        network()
        open()
    }

    @After fun close() {
        gate?.countDown()
        episodes.cache.release()
        episodes.downloads.cache.release()
    }

    private fun until(what: String, block: () -> Boolean) {
        val end = System.nanoTime() + 10_000_000_000
        while (!block()) {
            if (System.nanoTime() > end) throw AssertionError("не дождались: $what; ${store.load()}; $asked")
            shadowOf(Looper.getMainLooper()).idle(); Thread.sleep(10)
        }
    }

    private fun enqueue(n: Int) = runBlocking { downloader.enqueue(release, episode(n)) }
    private fun done(n: Int) = store.find("e$n")?.complete == true

    @Test fun downloadsOneByOneAndKeepsThePage() {
        enqueue(2); enqueue(1)
        until("обе серии") { done(1) && done(2) }
        val video = asked.filter { it.endsWith(".ts") }
        assertEquals("одна за другой, как поставили", (0..2).map { "1/2/720/s_0000$it.ts" } + (0..2).map { "1/1/720/s_0000$it.ts" }, video)
        // в списке — по номеру
        assertEquals(listOf("1", "2"), store.load().single().episodes.map { it.number })
        assertEquals("Аниме", store.page("anime")!!.release.name.main)
        assertEquals(3, store.page("1")!!.release.episodes.size)
        until("готово") { downloader.states.value["e1"]?.phase == DownloadPhase.Done && downloader.idle.value }
        assertEquals(2, downloader.finished.value.count)
        // плеер возьмёт серию с диска, даже если адрес пришёл с другой подписью
        assertTrue(episodes.isComplete(HlsPlaylist.key(playlist(1).replace("list.m3u8", "s_00000.ts") + "?expires=1")))
        assertEquals(720, episodes.completeHeight("e1"))
        assertNotNull(episodes.savedPlaylist(playlist(1)))
    }

    /** Скачанное «Сериями заранее» переносится: из сети — только то, чего нет, и дважды место не занято. */
    @Test fun prefetchedPiecesAreMoved() {
        val seg = playlist(1).replace("list.m3u8", "s_00000.ts")
        CacheWriter(CacheDataSource(episodes.cache, ByteArrayDataSource(ByteArray(1000))), DataSpec.Builder().setUri(seg).setKey(HlsPlaylist.key(seg)).build(), null, null).cache()
        episodes.update { listOf(CachedRelease(1, "anime", "Аниме", episodes = listOf(CachedEpisode("e1", "1", 720, HlsPlaylist.folder(playlist(1)), 3, complete = false)))) }
        enqueue(1)
        until("серия") { done(1) }
        assertFalse("первый кусок скачан зря: $asked", "1/1/720/s_00000.ts" in asked)
        until("у «Серий заранее» её больше нет") { episodes.load().isEmpty() }
        assertEquals(0L, episodes.totalBytes())
        assertEquals(3, asked.count { it.endsWith(".ts") } + 1)
    }

    /** Приложение закрыли посреди загрузки: после запуска продолжает с того же куска. */
    @Test fun resumesAfterRestart() {
        gate = CountDownLatch(1)
        enqueue(1)
        until("первый кусок") { store.find("e1")?.done == 1 && asked.last().endsWith("_00001.ts") }
        val first = store
        fail = { true }
        gate!!.countDown(); gate = null
        until("обрыв") { downloader.states.value["e1"]?.phase == DownloadPhase.Network }
        assertEquals(33, downloader.states.value["e1"]!!.percent)
        first.cache.release(); episodes.cache.release()

        fail = { false }
        asked.clear()
        open()
        downloader.resumeSoon()
        until("серия") { done(1) }
        assertEquals(listOf("1/1/720/s_00001.ts", "1/1/720/s_00002.ts"), asked.filter { it.endsWith(".ts") })
    }

    /** Серию включили посреди куска: загрузка бросает его сразу, а не занимает интернет, пока не докачает. */
    @Test fun givesWayToThePlayerInTheMiddleOfAPiece() {
        gate = CountDownLatch(1)
        enqueue(1)
        until("качается второй кусок") { asked.lastOrNull()?.endsWith("_00001.ts") == true }
        val other = ReleaseDto(id = 2, alias = "other", name = NameDto(main = "Другое"), episodes = listOf(episode(3)))
        prefetcher.begin(PlaySession(other, episode(3), null, Quality.P720))
        prefetcher.progress(0, 1_440_000, 0, isPlaying = false, wantsPlay = true, isLoading = true)
        Thread.sleep(800)
        gate!!.countDown(); gate = null
        Thread.sleep(800)
        assertEquals("кусок брошен, следующий не начат", 1, asked.count { it.endsWith("_00001.ts") })
        assertEquals(1, store.find("e1")!!.done)
        assertEquals("это не обрыв сети", DownloadPhase.Loading, downloader.states.value["e1"]?.phase)
        prefetcher.progress(1_000, 1_440_000, 40_000, isPlaying = true, wantsPlay = true)
        until("серия докачана") { done(1) }
    }

    /** Места нет совсем: кеш серий не открывается, а видео всё равно идёт из сети. */
    @Test fun playsFromTheNetworkWhenTheCacheDoesNotOpen() {
        val place = java.io.File(context.cacheDir, "episodes")
        place.deleteRecursively(); place.writeText("x")
        val source = episodes.playerSource { ByteArrayDataSource(ByteArray(1000)) }.createDataSource()
        val spec = DataSpec(android.net.Uri.parse(playlist(1).replace("list.m3u8", "s_00000.ts")))
        // первая попытка — ошибка кеша, вторую делает сам плеер
        assertTrue(runCatching { source.open(spec) }.exceptionOrNull() is IOException)
        source.close()
        assertEquals(1000L, source.open(spec))
        source.close()
        place.delete()
    }

    @Test fun removeWhileLoading() {
        gate = CountDownLatch(1)
        enqueue(1); enqueue(2)
        until("качается первая") { downloader.states.value["e1"]?.phase == DownloadPhase.Loading && asked.any { it.endsWith("_00001.ts") } }
        assertEquals(DownloadPhase.Queued, downloader.states.value["e2"]?.phase)
        downloader.remove(listOf("e1"))
        gate!!.countDown(); gate = null
        until("вторая скачана") { done(2) }
        assertNull(store.find("e1"))
        assertEquals("от удалённой ничего не осталось", 0L, store.bytes(HlsPlaylist.folder(playlist(1))))
        downloader.remove(listOf("e2"))
        until("всё удалено") { store.load().isEmpty() && store.totalBytes() == 0L }
        assertNull(store.page("anime"))
    }

    /** Серия целиком загрузилась сама: «Сохранить» обходится без сети, качество — её, миниатюры остаются. */
    @Test fun keepsLoadedEpisodeWithoutNetwork() = runBlocking {
        val prefs = UiPrefs(context)
        val ep = episode(1).copy(hls480 = playlist(1).replace("/720/", "/480/"))
        fun put(url: String, bytes: ByteArray) =
            CacheWriter(CacheDataSource(episodes.cache, ByteArrayDataSource(bytes)), DataSpec.Builder().setUri(url).setKey(HlsPlaylist.key(url)).build(), null, null).cache()
        (0..2).forEach { put(playlist(1).replace("list.m3u8", "s_0000$it.ts"), ByteArray(1000)) }
        put(playlist(1), ("#EXTM3U\n" + (0..2).joinToString("") { "#EXTINF:10.0,\ns_0000$it.ts\n" }).encodeToByteArray())
        assertNull("ещё не целиком", downloader.ready(ep))
        episodes.update { listOf(CachedRelease(1, "anime", "Аниме", episodes = listOf(CachedEpisode("e1", "1", 720, HlsPlaylist.folder(playlist(1)), 3, complete = true, size = 3000)))) }
        episodes.thumbs.add("e1", mapOf(2_500L to ByteArray(10) { 1 }), whole = true)
        assertEquals(listOf("e1"), episodes.onDisk(null).map { it.episodeId })
        assertNotNull(episodes.savedPlaylist(episodes.onDisk(null).single().playlist))
        try {
            prefs.setDownloadQuality(Quality.P480)
            fail = { true }; network(metered = true); asked.clear()
            assertEquals(Quality.P720, downloader.ready(ep))
            assertEquals("ни места, ни трафика не спрашиваем", DownloadAsk.Go, downloader.ask(ep))
            assertEquals("второй раз в другом качестве не качаем", Quality.P720, downloader.enqueue(release.copy(episodes = listOf(ep)), ep))
            until("серия") { done(1) && episodes.load().isEmpty() }
            assertTrue("$asked", asked.none { it.endsWith(".ts") || it.endsWith(".m3u8") })
            assertTrue("миниатюры остались", store.thumbs.load("e1").whole)
            assertEquals("«скачан» не говорим", 0, downloader.finished.value.count)
            assertNull(downloader.ready(ep))
            downloader.remove(listOf("e1"))
            // файлы удаляются сразу после записи в списке
            until("удалена, и миниатюры") { store.load().isEmpty() && store.thumbs.load("e1").frames.isEmpty() }
        } finally {
            prefs.setDownloadQuality(null)
        }
    }

    /** Качество: выбранное для серии → «Качество загрузки» → как в плеере; нет такого — ближайшее. */
    @Test fun qualityOfDownload() = runBlocking {
        val prefs = UiPrefs(context)
        fun url(n: Int, h: Int) = playlist(n).replace("/720/", "/$h/")
        fun all(n: Int) = episode(n).copy(hls1080 = url(n, 1080), hls480 = url(n, 480))
        suspend fun usual(ep: EpisodeDto) = downloader.choices(ep).single { it.usual }.quality
        try {
            prefs.setQuality(Quality.P1080)
            assertEquals("как в плеере", Quality.P1080, usual(all(1)))
            prefs.setDownloadQuality(Quality.P480)
            assertEquals("из настроек", Quality.P480, usual(all(1)))
            assertEquals("в 480p серии нет", Quality.P720, usual(episode(1)))
            val list = downloader.choices(all(1))
            assertEquals(listOf(Quality.P1080, Quality.P720, Quality.P480), list.map { it.quality })
            assertTrue("$list", list.zipWithNext().all { (a, b) -> a.bytes > b.bytes })

            assertEquals(Quality.P480, downloader.enqueue(release, all(1)))
            assertEquals("только эта серия", Quality.P720, downloader.enqueue(release, all(2), chosen = Quality.P720))
            until("обе") { done(1) && done(2) }
            assertEquals(480, store.find("e1")!!.height)
            assertEquals(720, store.find("e2")!!.height)
            assertEquals(720, downloader.states.value["e2"]!!.height)
            assertTrue("идёт с диска", store.plays("e2", 720))
            assertTrue("1080p — из сети", !store.plays("e2", 1080) && !store.plays("e2", null) && !store.plays("e3", null))
            assertTrue("$asked", asked.any { it.startsWith("1/1/480/") } && asked.none { it.startsWith("1/1/720/") || it.startsWith("1/1/1080/") })
            prefs.setDownloadQuality(null)
            assertEquals("снова как в плеере", Quality.P1080, usual(all(3)))
        } finally {
            prefs.setQuality(null); prefs.setDownloadQuality(null)
        }
    }

    @Test fun asksAboutSpaceAndMeteredNetwork() = runBlocking {
        // «Место под серии» (OverLimit) — в DownloadSpaceTest: сколько места даст система, Robolectric не знает
        assertEquals(DownloadAsk.Go, downloader.ask(episode(1)))
        assertEquals("нет своего видео", DownloadAsk.Nothing, downloader.ask(EpisodeDto(id = "x", ordinal = 1.0)))
        network(metered = true)
        assertTrue(downloader.ask(episode(1)) is DownloadAsk.Metered)
        assertEquals(DownloadAsk.Go, downloader.ask(episode(1), meteredAgreed = true))
        space(1.0)
        val no = downloader.ask(episode(1), limitAgreed = true, meteredAgreed = true)
        assertTrue("$no", no is DownloadAsk.NoSpace)
    }

    /** Место кончилось: загрузка ждёт и ничего не качает, а после удаления другой серии продолжает сразу. */
    @Test fun waitsForSpace() {
        enqueue(1)
        until("первая") { done(1) }
        space(0.5)
        asked.clear()
        enqueue(2)
        until("нет места") { downloader.states.value["e2"]?.phase == DownloadPhase.Space }
        assertTrue(asked.none { it.endsWith(".ts") })
        space(20.0)
        downloader.remove(listOf("e1"))
        until("вторая") { done(2) }
    }

    /** Файлы испортились (пропало питание): серия снова докачивается, а не числится скачанной. */
    @Test fun repairFindsLostPieces() {
        enqueue(1)
        until("серия") { done(1) && downloader.idle.value }
        store.cache.removeResource(HlsPlaylist.key(playlist(1).replace("list.m3u8", "s_00002.ts")))
        store.repair()
        assertFalse(done(1))
        assertEquals(2, store.find("e1")!!.done)
        downloader.resumeSoon()
        until("докачана") { done(1) }
    }

    /** Картинки страницы сохраняются рядом, адрес зеркала не важен, а с последней серией они уходят. */
    @Test fun picturesLiveWithTheEpisode() {
        val st: DownloadStore = store
        enqueue(1)
        until("серия") { done(1) }
        st.saveImage(1, "https://aniliberty.top/storage/a.webp?x=1", byteArrayOf(1, 2))
        assertNotNull(st.image("https://anilibria.top/storage/a.webp"))
        assertEquals(2L, st.imageBytes())
        st.removeEpisode("e1")
        assertNull(st.image("https://aniliberty.top/storage/a.webp"))
        assertEquals(0L, st.imageBytes())
    }
}
