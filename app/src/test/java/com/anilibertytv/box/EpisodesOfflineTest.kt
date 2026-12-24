package com.anilibertytv.box

import android.app.Application
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Looper
import androidx.lifecycle.SavedStateHandle
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.anilibertytv.box.core.account.AccountStore
import com.anilibertytv.box.core.account.SessionRepository
import com.anilibertytv.box.core.account.SyncRepository
import com.anilibertytv.box.core.account.TokenHolder
import com.anilibertytv.box.core.data.DiskCache
import com.anilibertytv.box.core.database.ProgressDatabase
import com.anilibertytv.box.core.util.UiState
import com.anilibertytv.box.feature.episodes.EpisodesViewModel
import com.anilibertytv.box.feature.release.ReleaseSnapshot
import com.anilibertytv.shared.account.AccountApi
import com.anilibertytv.shared.api.AniLibertyApi
import com.anilibertytv.shared.api.createHttpClient
import com.anilibertytv.shared.mirror.MirrorManager
import com.anilibertytv.shared.model.EpisodeDto
import com.anilibertytv.shared.model.ReleaseDto
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.headersOf
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowNetworkCapabilities
import java.io.IOException

/** «Все эпизоды» без интернета: список — из сохранённой страницы аниме, с сетью обновляется. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], application = Application::class)
class EpisodesOfflineTest {
    private val context = ApplicationProvider.getApplicationContext<Application>()
    private val disk = DiskCache(context)
    private val db = Room.inMemoryDatabaseBuilder(context, ProgressDatabase::class.java).allowMainThreadQueries().build()
    private val downloads = com.anilibertytv.box.core.prefetch.DownloadStore(context)
    private var calls = 0
    @Volatile private var online = false

    private val client = createHttpClient(
        MockEngine {
            if (it.url.encodedPath.endsWith("/anime/releases/alias")) calls++
            if (!online) throw IOException("нет сети")
            respond("""{"id":9,"alias":"alias","episodes":[{"id":"a","ordinal":1},{"id":"b","ordinal":2},{"id":"c","ordinal":3}]}""", headers = headersOf(HttpHeaders.ContentType, "application/json"))
        },
        "test",
    )

    private fun vm(): EpisodesViewModel {
        val mirrors = MirrorManager(listOf("https://aniliberty.top"))
        val store = AccountStore(context, PlainCipher)
        val tokens = TokenHolder(store)
        val account = AccountApi(client, mirrors, tokens)
        val session = SessionRepository(tokens, store, account)
        val api = AniLibertyApi(client, mirrors)
        val progress = progressOf(db, viewers = session.viewer)
        val sync = SyncRepository(context, progress, db.pending(), account, api, session)
        return EpisodesViewModel(SavedStateHandle(mapOf("idOrAlias" to "alias")), api, progress, session, sync, disk, downloads, context)
    }

    private val saved = ReleaseDto(id = 9, alias = "alias", episodes = listOf(EpisodeDto(id = "a", ordinal = 1.0), EpisodeDto(id = "b", ordinal = 2.0)))

    /** Сеть у системы (без этого Robolectric считает, что её нет): она отвечает за плашку «Нет соединения». */
    private fun wifiOn() {
        val cm = context.getSystemService(ConnectivityManager::class.java)
        val caps = ShadowNetworkCapabilities.newInstance()
        shadowOf(caps).addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        shadowOf(cm).setNetworkCapabilities(cm.activeNetwork, caps)
    }

    @Before fun clean() = runBlocking { disk.clear() }
    @After fun close() { db.finish(); downloads.cache.release() }

    private fun until(what: String, block: () -> Boolean) {
        val end = System.currentTimeMillis() + 8_000
        while (!block()) {
            if (System.currentTimeMillis() > end) throw AssertionError("не дождались: $what")
            shadowOf(Looper.getMainLooper()).idle(); Thread.sleep(10)
        }
    }

    private val EpisodesViewModel.ids get() = (state.value as? UiState.Content)?.data?.episodes?.map { it.id }

    @Test fun listComesFromSavedPage() {
        runBlocking { disk.write(DiskCache.RELEASE_PREFIX + "alias", ReleaseSnapshot.serializer(), ReleaseSnapshot(saved)) }
        val vm = vm()
        until("сохранённый список") { vm.ids == listOf("a", "b") }
        until("плашка") { vm.offline.value }

        online = true
        vm.load(force = true)
        until("свежий список") { vm.ids == listOf("a", "b", "c") }
        assertTrue(!vm.offline.value)
    }

    /** Смотрели только с главного экрана ТВ: страницы на диске нет, но серии сохранил плеер. */
    @Test fun listComesFromPlayer() {
        runBlocking { disk.write(DiskCache.PLAYER_PREFIX + "alias", ReleaseDto.serializer(), saved) }
        val vm = vm()
        until("сохранённый список") { vm.ids == listOf("a", "b") }
    }

    /** «Картинки и данные» очистили, а серия скачана вручную: её страница лежит отдельно (§5.6). */
    @Test fun listComesFromDownloads() {
        downloads.update { listOf(com.anilibertytv.box.core.prefetch.DownloadedRelease(9, "alias", "Аниме", episodes = listOf(com.anilibertytv.box.core.prefetch.DownloadedEpisode("a", "1", 720, "https://x/1/720/a.m3u8")))) }
        downloads.savePage(ReleaseSnapshot(saved))
        val vm = vm()
        until("сохранённый список") { vm.ids == listOf("a", "b") }
        downloads.removeEpisode("a")
        assertEquals(null, downloads.page("alias"))
    }

    @Test fun nothingSavedIsAnError() {
        val vm = vm()
        until("ошибка") { vm.state.value is UiState.Error }
        assertEquals(null, vm.ids)
    }

    /** Страницу только что загрузили: список открывается сразу и без повторного запроса. */
    @Test fun freshPageIsNotAskedTwice() {
        online = true
        wifiOn()
        runBlocking { disk.write(DiskCache.RELEASE_PREFIX + "alias", ReleaseSnapshot.serializer(), ReleaseSnapshot(saved)) }
        val before = calls
        val vm = vm()
        until("список") { vm.ids == listOf("a", "b") }
        repeat(20) { shadowOf(Looper.getMainLooper()).idle(); Thread.sleep(10) }
        assertEquals("лишний запрос", before, calls)
        assertTrue(!vm.offline.value)
    }
}
