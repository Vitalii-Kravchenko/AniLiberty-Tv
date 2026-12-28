package com.anilibertytv.box

import android.app.Application
import android.net.Uri
import android.os.Looper
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.ByteArrayDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSourceUtil
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.PlaceholderDataSource
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.CacheWriter
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.anilibertytv.box.core.data.DiskCache
import com.anilibertytv.box.core.datastore.UiPrefs
import com.anilibertytv.box.core.diag.AppLog
import com.anilibertytv.box.core.prefetch.CachedEpisode
import com.anilibertytv.box.core.prefetch.CachedRelease
import com.anilibertytv.box.core.prefetch.EpisodePrefetcher
import com.anilibertytv.box.core.prefetch.EpisodeStore
import com.anilibertytv.box.core.prefetch.PlaySession
import com.anilibertytv.box.core.player.PlaybackQuality
import com.anilibertytv.box.feature.settings.StorageViewModel
import com.anilibertytv.shared.model.EpisodeDto
import com.anilibertytv.shared.model.ReleaseDto
import com.anilibertytv.shared.player.Quality
import com.anilibertytv.shared.prefetch.HlsPlaylist
import com.anilibertytv.shared.prefetch.PrefetchRules
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.IOException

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

    /** Часы отстали на год, серии смотрят без интернета: когда время верное, они не «давно не нужные». */
    @Test fun watchedWhileClockIsBehindIsNotStale() {
        val now = System.currentTimeMillis()
        val yesterday = now - 86_400_000L
        assertTrue(store.now(emptyList()) >= now)
        shadowOf(context.packageManager).getInternalMutablePackageInfo(context.packageName).lastUpdateTime = now + 365 * 86_400_000L
        val behind = EpisodeStore(context).now(listOf(CachedRelease(1, "a", "Аниме", lastWatchedMs = now + 400 * 86_400_000L)))
        assertEquals(now + 400 * 86_400_000L + 1, behind)
        assertTrue(EpisodeStore(context).now(listOf(CachedRelease(1, "a", "Аниме", lastWatchedMs = yesterday))) >= now + 365 * 86_400_000L)
    }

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

    /** «Картинки и данные» очистили: страница аниме со скачанной серией остаётся — без неё серию без интернета не открыть. */
    @Test fun clearingDataKeepsPagesOfDownloaded() {
        val disk = DiskCache(context)
        put(folder(1, 5) + "a_00000.ts", 1_000)
        store.update { listOf(CachedRelease(1, "a", "Скачано", episodes = listOf(CachedEpisode("e5", "5", 720, folder(1, 5), 1, complete = true, size = 1_000)))) }
        fun saved(key: String) = runBlocking { disk.read(key, ReleaseDto.serializer()) } != null
        val keys = listOf("player:a", "player:1", "player:b", "release:b", "home")
        runBlocking { keys.forEach { disk.write(it, ReleaseDto.serializer(), ReleaseDto(1, alias = "a")) } }
        assertTrue(keys.all(::saved))

        val vm = StorageViewModel(context, OkHttpClient(), store, UiPrefs(context), disk)
        vm.clearCache()
        val end = System.nanoTime() + 8_000_000_000
        while (vm.state.value.clearing || !vm.state.value.loaded) {
            check(System.nanoTime() < end) { "не дождались очистки" }
            shadowOf(Looper.getMainLooper()).idle(); Thread.sleep(10)
        }
        assertEquals(listOf("player:a", "player:1"), keys.filter(::saved))
        assertEquals(listOf(1), vm.state.value.prefetch.items.map { it.id })
    }

    /** Вчера следующая серия скачалась, сегодня её открыли на пару минут и вышли: она остаётся. А новое аниме — «попробовал и закрыл». */
    @Test fun downloadedYesterdaySurvivesShortVisit() {
        val prefetcher = EpisodePrefetcher(context, store, OkHttpClient(), AppLog(context))
        fun open(id: Int) = prefetcher.begin(
            PlaySession(ReleaseDto(id, alias = "a$id"), EpisodeDto("e$id-6"), EpisodeDto("e$id-7"), Quality.P720),
        )
        fun downloaded(id: Int, complete: Boolean = true) = store.update {
            it + CachedRelease(id, "a$id", "Аниме", lastWatchedMs = 1, episodes = listOf(CachedEpisode("e$id-6", "6", 720, folder(id, 6), 1, complete, 1_000)))
        }
        fun until(what: String, block: () -> Boolean) {
            val end = System.nanoTime() + 8_000_000_000
            while (!block()) { check(System.nanoTime() < end) { "не дождались: $what" }; Thread.sleep(10) }
        }
        put(folder(1, 6) + "a_00000.ts", 1_000)
        downloaded(1)
        open(1)
        prefetcher.leave()
        // уборка после выхода отмечает время просмотра — значит, она уже прошла
        until("уборка") { store.load().none { it.id == 1 && it.lastWatchedMs == 1L } }
        open(2)
        until("просмотр") { prefetcher.progress.value.episodeId == "e2-6" }
        Thread.sleep(200)
        put(folder(2, 6) + "b_00000.ts", 1_000)
        downloaded(2, complete = false)
        prefetcher.leave()
        until("новое удалено") { store.load().none { it.id == 2 } }
        assertEquals("скачанное вчера", listOf(1), store.load().map { it.id })
        assertTrue(store.isComplete(folder(1, 6) + "a_00000.ts"))
    }

    /**
     * Следующая серия скачалась в прошлый раз, приложение закрыли и вернулись за минуту до конца: на
     * карточке «Далее» — «Загружено» сразу, хотя сам загрузчик ещё ждёт свои две минуты.
     */
    @Test fun nextFromLastTimeIsReadyAtOnce() {
        put(folder(1, 6) + "a_00000.ts", 1_000)
        put(folder(1, 7) + "a_00000.ts", 1_000)
        store.update {
            listOf(CachedRelease(1, "a1", "Аниме", lastWatchedMs = 1, episodes = listOf(
                CachedEpisode("e6", "6", 720, folder(1, 6), 1, complete = true, size = 1_000),
                CachedEpisode("e7", "7", 720, folder(1, 7), 1, complete = true, size = 1_000),
            )))
        }
        val prefetcher = EpisodePrefetcher(context, store, OkHttpClient(), AppLog(context))
        fun ready(next: String?, quality: Quality): Boolean {
            prefetcher.begin(PlaySession(ReleaseDto(1, alias = "a1"), EpisodeDto("e6"), next?.let { EpisodeDto(it) }, quality, startMs = 1_380_000))
            val until = System.currentTimeMillis() + 1_000
            while (!prefetcher.progress.value.nextReady && System.currentTimeMillis() < until) Thread.sleep(20)
            return prefetcher.progress.value.nextReady
        }
        assertTrue("серия на диске", ready("e7", Quality.P720))
        assertFalse("включится в другом качестве — из сети", ready("e7", Quality.P1080))
        assertFalse("следующей нет", ready(null, Quality.P720))
        prefetcher.leave()
    }

    /** «Следующий сезон»: новый плеер уже начал серию, и только потом закрылся прежний — загрузка нового идёт дальше. */
    @Test fun closingPreviousPlayerKeepsNewSession() {
        val prefetcher = EpisodePrefetcher(context, store, OkHttpClient(), AppLog(context))
        fun begin(id: Int, player: Any) = prefetcher.begin(PlaySession(ReleaseDto(id, alias = "a$id"), EpisodeDto("e$id-1"), null, Quality.P720, owner = player))
        val first = Any(); val second = Any()
        begin(1, first)
        begin(2, second)
        prefetcher.pause(first)
        prefetcher.leave(first)
        assertEquals("e2-1", prefetcher.progress.value.episodeId)
        prefetcher.leave(second)
        assertEquals(null, prefetcher.progress.value.episodeId)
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

    /** Плейлист лежит вместе с серией: плеер берёт его, когда сеть не отвечает, а удаляется он вместе с ней. */
    @Test fun playlistIsKeptWithEpisode() {
        val url = folder(1, 5) + "abc.m3u8?countryIso=PL"
        val text = "#EXTM3U\n#EXTINF:10,\na_00000.ts\n#EXT-X-ENDLIST"
        put(folder(1, 5) + "a_00000.ts", 1_000)
        store.update { listOf(CachedRelease(1, "a", "Аниме", lastWatchedMs = System.currentTimeMillis(), episodes = listOf(CachedEpisode("e5", "5", 720, folder(1, 5), 1)))) }
        assertTrue(store.has(url))
        assertFalse(store.has(folder(1, 6) + "abc.m3u8"))
        store.savePlaylist(url, text)
        assertEquals(text, store.savedPlaylist(url))
        assertEquals("размер серии — только видео", 1_000L, store.bytes(folder(1, 5)))
        assertEquals(1, store.completeSegments(folder(1, 5)))
        store.cleanup()
        assertEquals("уборка плейлист не трогает", text, store.savedPlaylist(url))

        fun read(net: DataSource, from: String = url) = store.playlistSource(net).let { s ->
            s.open(DataSpec(Uri.parse(from)))
            assertEquals(Uri.parse(from), s.uri)
            DataSourceUtil.readToEnd(s).decodeToString().also { s.close() }
        }
        assertEquals("сети нет — сохранённый", text, read(PlaceholderDataSource.INSTANCE))
        assertEquals("сеть есть — из неё", "новый", read(ByteArrayDataSource("новый".encodeToByteArray())))
        assertThrows(IOException::class.java) { read(PlaceholderDataSource.INSTANCE, folder(2, 1) + "x.m3u8") }

        store.removeRelease(1)
        assertEquals(null, store.savedPlaylist(url))
        assertEquals(0L, store.totalBytes())
    }

    /** Долго стояли на паузе, подпись адресов вышла: загрузка берёт свежий плейлист и продолжается. */
    @Test fun expiredLinksAreRefreshed() {
        org.robolectric.shadows.ShadowStatFs.registerStats(context.filesDir.path, 8_000_000, 6_000_000, 6_000_000)
        val cm = context.getSystemService(android.net.ConnectivityManager::class.java)
        shadowOf(cm).setActiveNetworkInfo(cm.getNetworkInfo(android.net.ConnectivityManager.TYPE_WIFI))
        val valid = java.util.concurrent.atomic.AtomicInteger(2)
        val issued = java.util.concurrent.atomic.AtomicInteger(0)
        val http = OkHttpClient.Builder().addInterceptor { chain ->
            val url = chain.request().url
            val (code, body) = if (url.encodedPath.endsWith(".m3u8")) {
                val n = issued.incrementAndGet()
                200 to "#EXTM3U\n#EXT-X-TARGETDURATION:10\n#EXTINF:10.0,\na_00000.ts?expires=$n\n#EXTINF:10.0,\na_00001.ts?expires=$n\n#EXT-X-ENDLIST\n"
            } else if (url.queryParameter("expires")!!.toInt() >= valid.get()) 200 to "видео" else 403 to ""
            okhttp3.Response.Builder().request(chain.request()).protocol(okhttp3.Protocol.HTTP_1_1).code(code).message("-")
                .body(okhttp3.ResponseBody.create(null, body)).build()
        }.build()
        val ep = Samples.release.episodes.first().copy(id = "e5", hls480 = null, hls720 = folder(1, 5) + "abc.m3u8", hls1080 = null)
        val prefetcher = EpisodePrefetcher(context, store, http, AppLog(context))
        prefetcher.begin(PlaySession(Samples.release, ep, null, Quality.P720, emptyList(), emptyList(), nextQuality = { null }))
        EpisodePrefetcher::class.java.getDeclaredField("watchedMs").apply { isAccessible = true }.setLong(prefetcher, PrefetchRules.STALE_MS)
        val until = System.currentTimeMillis() + 30_000
        while (store.completeSegments(folder(1, 5)) < 2 && System.currentTimeMillis() < until) Thread.sleep(100)
        prefetcher.leave()
        assertEquals("списков взято: ${issued.get()}", 2, store.completeSegments(folder(1, 5)))
    }

    /**
     * Досмотрели до середины, вышли, перезапустили приложение и продолжили (жалоба с приставки): 5 минут «пробуют
     * аниме» не идут заново — через 2 минуты загружаются остаток серии и следующая. Новое аниме ждёт 5, как и раньше.
     */
    @Test fun continuedFromTheMiddleDownloadsSooner() {
        org.robolectric.shadows.ShadowStatFs.registerStats(context.filesDir.path, 8_000_000, 6_000_000, 6_000_000)
        val cm = context.getSystemService(android.net.ConnectivityManager::class.java)
        shadowOf(cm).setActiveNetworkInfo(cm.getNetworkInfo(android.net.ConnectivityManager.TYPE_WIFI))
        val http = OkHttpClient.Builder().addInterceptor { chain ->
            val name = chain.request().url.pathSegments.last()
            val body = if (name.endsWith(".m3u8")) "#EXTM3U\n#EXT-X-TARGETDURATION:60\n" + (0..9).joinToString("") { "#EXTINF:60.0,\na_0000$it.ts\n" } + "#EXT-X-ENDLIST\n" else "видео"
            okhttp3.Response.Builder().request(chain.request()).protocol(okhttp3.Protocol.HTTP_1_1).code(200).message("-")
                .body(okhttp3.ResponseBody.create(null, body)).build()
        }.build()
        fun ep(release: Int, n: Int) = Samples.release.episodes.first().copy(id = "r$release-$n", hls480 = null, hls720 = folder(release, n) + "abc.m3u8", hls1080 = null)
        val prefetcher = EpisodePrefetcher(context, store, http, AppLog(context))
        fun watch(release: Int, from: Long, watched: Long, waitMs: Long) {
            prefetcher.begin(PlaySession(Samples.release.copy(id = release, alias = "a$release"), ep(release, 5), ep(release, 6), Quality.P720, startMs = from))
            EpisodePrefetcher::class.java.getDeclaredField("watchedMs").apply { isAccessible = true }.setLong(prefetcher, watched)
            val until = System.currentTimeMillis() + waitMs
            while (store.completeSegments(folder(release, 6)) < 10 && System.currentTimeMillis() < until) {
                prefetcher.progress(from, 600_000, 30_000, isPlaying = true)
                Thread.sleep(50)
            }
        }
        watch(1, 330_000, 60_000, 4_000)
        assertEquals("вернулись минуту назад", 0, store.completeSegments(folder(1, 5)))
        prefetcher.leave()
        watch(1, 330_000, 120_000, 20_000)
        assertEquals("остаток текущей: с 5-й минуты", 5, store.completeSegments(folder(1, 5)))
        assertEquals("следующая целиком", 10, store.completeSegments(folder(1, 6)))
        prefetcher.leave()
        watch(2, 0, 120_000, 4_000)
        assertEquals("новое аниме, две минуты", 0, store.completeSegments(folder(2, 5)))
        prefetcher.leave()
    }

    /** Пауза, свёрнутое приложение, другое качество: отсчёт «первых 5 минут» стоит на месте и потом идёт дальше, а не с нуля. */
    @Test fun pauseKeepsWatchedTime() {
        val prefetcher = EpisodePrefetcher(context, store, OkHttpClient(), AppLog(context))
        val watched = EpisodePrefetcher::class.java.getDeclaredField("watchedMs").apply { isAccessible = true }
        fun begin(q: Quality = Quality.P720, from: Long = 0) = prefetcher.begin(PlaySession(ReleaseDto(1, alias = "a1"), EpisodeDto("e1"), null, q, owner = this, startMs = from))
        fun ticks(isPlaying: Boolean) = repeat(8) { prefetcher.progress(60_000, 600_000, 30_000, isPlaying); Thread.sleep(50) }
        begin()
        watched.setLong(prefetcher, 200_000)
        ticks(true)
        val a = watched.getLong(prefetcher)
        assertTrue("идёт: $a", a > 200_200)
        ticks(false)
        val b = watched.getLong(prefetcher)
        assertTrue("на паузе стоит: $a → $b", b - a < 150)
        ticks(true)
        val c = watched.getLong(prefetcher)
        assertTrue("после паузы идёт дальше: $b → $c", c - b > 200)
        prefetcher.pause(this)
        prefetcher.resume()
        begin(from = 60_000)
        begin(Quality.P1080, 60_000)
        assertEquals("свернули и сменили качество", c, watched.getLong(prefetcher))
        ticks(true)
        assertTrue(watched.getLong(prefetcher) - c in 200..2_000)
        prefetcher.leave(this)
    }

    /** Серия встала на загрузку: интернет нужен плееру, загрузчик ждёт. Буфер набрался — качает с его края. */
    @Test fun waitsWhilePlayerIsStarving() {
        org.robolectric.shadows.ShadowStatFs.registerStats(context.filesDir.path, 8_000_000, 6_000_000, 6_000_000)
        val cm = context.getSystemService(android.net.ConnectivityManager::class.java)
        shadowOf(cm).setActiveNetworkInfo(cm.getNetworkInfo(android.net.ConnectivityManager.TYPE_WIFI))
        val asked = java.util.concurrent.CopyOnWriteArrayList<String>()
        val http = OkHttpClient.Builder().addInterceptor { chain ->
            val name = chain.request().url.pathSegments.last()
            val body = if (name.endsWith(".m3u8")) "#EXTM3U\n#EXT-X-TARGETDURATION:10\n" + (0..9).joinToString("") { "#EXTINF:10.0,\na_0000$it.ts\n" } + "#EXT-X-ENDLIST\n"
            else "видео".also { asked += name }
            okhttp3.Response.Builder().request(chain.request()).protocol(okhttp3.Protocol.HTTP_1_1).code(200).message("-")
                .body(okhttp3.ResponseBody.create(null, body)).build()
        }.build()
        val ep = Samples.release.episodes.first().copy(id = "e5", hls480 = null, hls720 = folder(1, 5) + "abc.m3u8", hls1080 = null)
        val prefetcher = EpisodePrefetcher(context, store, http, AppLog(context))
        fun tick(ahead: Long, isPlaying: Boolean) = prefetcher.progress(12_000, 100_000, ahead, isPlaying, wantsPlay = true, isLoading = !isPlaying)
        tick(0, isPlaying = false)
        prefetcher.begin(PlaySession(Samples.release, ep, null, Quality.P720, emptyList(), emptyList(), nextQuality = { null }))
        tick(0, isPlaying = false)
        EpisodePrefetcher::class.java.getDeclaredField("watchedMs").apply { isAccessible = true }.setLong(prefetcher, PrefetchRules.STALE_MS)
        Thread.sleep(4_000)
        assertEquals("плееру не хватает интернета", emptyList<String>(), asked.toList())
        tick(28_000, isPlaying = true)
        val until = System.currentTimeMillis() + 20_000
        while (asked.size < 9 && System.currentTimeMillis() < until) Thread.sleep(50)
        prefetcher.leave()
        assertEquals((listOf(4, 5, 6, 7, 8, 9, 1, 2, 3)).map { "a_0000$it.ts" }, asked.toList())
    }

    /** Без сети играет то, что на диске: и скачанное не целиком, и не в том качестве, что выбрал человек. */
    @Test fun offlinePlaysWhatIsOnDisk() {
        val ep = Samples.release.episodes.first().copy(id = "e4", hls480 = "https://x/480.m3u8", hls720 = "https://x/720.m3u8", hls1080 = "https://x/1080.m3u8")
        put(folder(7, 4) + "a_00000.ts", 1_000)
        store.update { listOf(CachedRelease(7, "x", "Аниме", episodes = listOf(CachedEpisode("e4", "4", 1080, folder(7, 4), 142)))) }
        assertEquals(null, store.completeHeight("e4"))
        assertEquals(1080, store.offlineHeight("e4"))
        fun pick(chosen: Quality?) = PlaybackQuality.pick(ep, chosen, store.offlineHeight("e4"), offline = true) { Quality.P720 }
        assertEquals(Quality.P1080, pick(null))
        assertEquals(Quality.P1080, pick(Quality.P480))
        assertEquals("на диске ничего нет", null, store.offlineHeight("e9"))
    }

    /** Питание пропало посреди загрузки: файл есть, а записано не всё — такой кусок скачанным не считается. */
    @Test fun cutFilesAreForgotten() {
        put(folder(1, 5) + "a_00000.ts", 1_000)
        put(folder(1, 5) + "a_00001.ts", 2_000)
        put(folder(1, 5) + "a_00002.ts", 3_000)
        store.update { listOf(CachedRelease(1, "a", "Аниме", lastWatchedMs = System.currentTimeMillis(), episodes = listOf(CachedEpisode("e5", "5", 720, folder(1, 5), 3, complete = true, size = 6_000)))) }
        fun cut(name: String, to: Long) = store.cache.getCachedSpans(folder(1, 5) + name).forEach { s ->
            java.io.RandomAccessFile(s.file!!, "rw").use { it.setLength(to) }
        }
        cut("a_00001.ts", 0)
        cut("a_00002.ts", 1_500)
        assertEquals("кеш Media3 сам об обрезанном не знает", 3, store.completeSegments(folder(1, 5)))

        store.cleanup()
        assertEquals(1, store.completeSegments(folder(1, 5)))
        assertEquals("серия уже не «целиком»", null, store.completeHeight("e5"))
        assertEquals(1_000L, store.totalBytes())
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
