package com.anilibertytv.box

import org.junit.Assert.assertTrue
import com.anilibertytv.shared.player.Quality
import com.anilibertytv.box.core.prefetch.DownloadedRelease
import com.anilibertytv.box.core.prefetch.DownloadedEpisode
import android.app.Application
import com.anilibertytv.box.core.diag.FrameCounter
import com.anilibertytv.box.core.designsystem.AppMotion
import com.anilibertytv.box.core.prefetch.EpisodePrefetcher
import com.anilibertytv.box.core.prefetch.EpisodeStore
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Looper
import androidx.lifecycle.SavedStateHandle
import androidx.media3.common.Player
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.anilibertytv.box.core.account.AccountStore
import com.anilibertytv.box.core.account.SessionRepository
import com.anilibertytv.box.core.account.SyncRepository
import com.anilibertytv.box.core.account.TokenHolder
import com.anilibertytv.box.core.ads.AdsRepository
import com.anilibertytv.box.core.data.DiskCache
import com.anilibertytv.box.core.database.ProgressDatabase
import com.anilibertytv.box.core.datastore.UiPrefs
import com.anilibertytv.box.core.diag.AppLog
import com.anilibertytv.box.feature.player.PlayerViewModel
import com.anilibertytv.box.feature.player.PreviewMaker
import com.anilibertytv.shared.account.AccountApi
import com.anilibertytv.shared.api.AniLibertyApi
import com.anilibertytv.shared.api.createHttpClient
import com.anilibertytv.shared.mirror.MirrorManager
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.content.OutgoingContent
import io.ktor.http.headersOf
import kotlinx.coroutines.runBlocking
import com.anilibertytv.shared.progress.LocalTimecode
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowNetworkCapabilities
import java.time.Duration
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** Сервер видео сбоит: повтор ждёт 1–4 с, и за это время зритель успевает уйти или сменить серию. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], application = Application::class)
class PlayerRetryTest {
    private val context = ApplicationProvider.getApplicationContext<Application>()
    private val db = Room.inMemoryDatabaseBuilder(context, ProgressDatabase::class.java).allowMainThreadQueries().build()
    private val disk = DiskCache(context)
    private val mirrors = MirrorManager(listOf("https://aniliberty.top"))
    private val account by lazy { AccountApi(client, mirrors, tokens) }
    private val tokens by lazy { TokenHolder(AccountStore(context, PlainCipher)) }
    private val session by lazy { SessionRepository(tokens, AccountStore(context, PlainCipher), account) }
    /** История того, кто вошёл: первое обращение — после входа в самом тесте. */
    private val progress by lazy { progressOf(db, viewers = session.viewer) }
    private val prefs = UiPrefs(context)

    /** Проверка рекламы: началась и чем кончится. */
    private val probe = CountDownLatch(1)
    private val vasts = CountDownLatch(1)
    private var adsAllowed = false
    /** Прогресс серий этого аниме в аккаунте: смотрели с телефона. */
    @Volatile private var phone = "[]"
    /** Прогресс, который ушёл в аккаунт. */
    private val sent = CopyOnWriteArrayList<String>()
    /** Место на карточке «Продолжить» главного экрана ТВ; −1 — открыли из приложения. */
    private var card = -1
    /** Место — с карточки телевизора; false — «Продолжить» в самом приложении. */
    private var fromTv = true
    private val adHttp by lazy { broken.newBuilder().apply { interceptors().add(0) { probe.countDown(); vasts.await(20, TimeUnit.SECONDS); it.proceed(it.request()) } }.build() }

    private fun ep(id: String, n: Int) = """{"id":"$id","ordinal":$n,"duration":1400,"hls_720":"https://video.test/$id.m3u8"}"""
    /** Первая серия и то, что идёт за второй. */
    private var first = ep("a", 1)
    private var more = ""
    private val client = createHttpClient(
        MockEngine { req ->
            if (req.url.encodedPath.endsWith("/views/timecodes") && req.method == HttpMethod.Post) sent += (req.body as OutgoingContent.ByteArrayContent).bytes().decodeToString()
            val body = if (req.url.encodedPath.endsWith("/me/profile")) """{"id":7,"nickname":"Animeshnik"}""" else if (req.url.encodedPath.endsWith("/anime/releases/alias")) """{"id":9,"alias":"alias","episodes":[$first,${ep("b", 2)}$more]}""" else if (req.url.encodedPath.endsWith("/releases/9/episodes/timecodes")) phone else "[]"
            respond(body, headers = headersOf(HttpHeaders.ContentType, "application/json"))
        },
        "test",
    )

    /** Вместо плейлиста — страница ошибки: плеер сразу сообщает о сбое. */
    private val broken = OkHttpClient.Builder().addInterceptor {
        Response.Builder().request(it.request()).protocol(Protocol.HTTP_1_1).code(200).message("OK").body("<html>".toResponseBody()).build()
    }.build()

    private lateinit var ads: AdsRepository
    private val vm by lazy { player(handle) }
    private val handle by lazy { SavedStateHandle(mapOf("release" to "alias", "episodeId" to "a", "startSec" to card, "fromBeginning" to false, "fromTvHome" to (card > 0 && fromTv))) }
    private val episodes by lazy { EpisodeStore(context) }
    private fun player(handle: SavedStateHandle): PlayerViewModel {
        val api = AniLibertyApi(client, mirrors)
        val log = AppLog(context)
        ads = AdsRepository(context, api, adHttp, session, log)
        if (adsAllowed) { ads.probeSoon(); check(probe.await(8, TimeUnit.SECONDS)) { "проверка рекламы не началась" } }
        else runBlocking { ads.markWatched() } // реклама сейчас не положена
        return PlayerViewModel(
            handle, context, api, progress, prefs, ads, SyncRepository(context, progress, db.pending(), account, api, session), broken, log,
            EpisodePrefetcher(context, episodes, broken, log), episodes, disk, AppMotion(context, prefs), FrameCounter(),
            PreviewMaker(context, episodes, prefs, AppMotion(context, prefs), broken, log),
        )
    }

    @Before fun wifi() {
        // другой тест этого процесса мог оставить вход в аккаунт
        runBlocking { disk.clear(); AccountStore(context, PlainCipher).setToken(null) }
        val cm = context.getSystemService(ConnectivityManager::class.java)
        val caps = ShadowNetworkCapabilities.newInstance()
        shadowOf(caps).addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        shadowOf(cm).setNetworkCapabilities(cm.activeNetwork, caps)
    }

    @After fun close() { vm.onStop(); db.finish() }

    private fun run(ms: Long) = repeat((ms / 50).toInt()) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(50)); Thread.sleep(3) }
    private fun until(what: String, block: () -> Boolean) {
        val end = System.nanoTime() + 10_000_000_000
        while (!block()) {
            if (System.nanoTime() > end) throw AssertionError("не дождались: $what; ${vm.ui.value.problem} ${vm.player.value?.playbackState} ${vm.player.value?.playerError}")
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(20)); Thread.sleep(3)
        }
    }

    private val failed get() = vm.player.value?.playerError != null && vm.player.value?.playbackState == Player.STATE_IDLE

    /** На титрах включилась следующая: серия просмотрена (раньше — нет, титры начинаются раньше 95%). */
    @Test fun nextFromCardMarksWatched() {
        first = ep("a", 1).replace("}", ""","ending":{"start":1290,"stop":1380}}"""); more = ",${ep("c", 3)}"
        card = 1300
        until("карточка следующей") { vm.tick.value.nextCard && vm.ui.value.next?.id == "b" }
        vm.playNext(card = "b")
        until("вторая серия") { vm.ui.value.episode?.id == "b" }
        // отсчёт карточки кончился в тот же миг: через серию не перескакиваем
        vm.playNext(card = "b")
        assertEquals("b", vm.ui.value.episode?.id)
        until("первая просмотрена") { runBlocking { progress.get("a") }?.watched == true }
    }

    /** После титров ещё сцена: карточка не появляется, пока она не кончится. */
    @Test fun sceneAfterCreditsIsNotSkipped() {
        first = ep("a", 1).replace("}", ""","ending":{"start":1000,"stop":1090}}""")
        card = 1020
        until("место") { vm.tick.value.positionMs == 1_020_000L }
        run(600)
        assertEquals(false, vm.tick.value.nextCard)
        assertEquals(com.anilibertytv.shared.player.PlaybackRules.Segment.Ending, vm.tick.value.segment)
    }

    /** Перемотка без меню применяется через 1,5 с после последнего нажатия: кадр над полосой успевают рассмотреть. */
    @Test fun seekAppliesAfterPause() {
        until("плеер") { vm.player.value?.currentMediaItem != null }
        vm.seekBy(300); run(1_200)
        vm.seekBy(300); run(1_200)
        assertEquals(600_000L, vm.tick.value.targetMs)
        run(500)
        assertEquals(null, vm.tick.value.targetMs)
        assertEquals(600_000L, vm.player.value!!.currentPosition)
    }

    /** Свернули раньше, чем перемотка применилась: возвращаемся на новое место. */
    @Test fun seekIsKeptWhenAppLeaves() {
        until("плеер") { vm.player.value?.currentMediaItem != null }
        vm.seekBy(600); run(200)
        vm.onStop(); run(3_000); vm.onStart()
        until("плеер снова") { vm.player.value?.currentMediaItem != null }
        assertEquals(600_000L, vm.player.value!!.currentPosition)
    }

    /** Плеер остановила система: сам он не продолжал, и ▶ не помогал. */
    @Test fun stoppedBySystemContinues() {
        until("плеер") { vm.player.value?.currentMediaItem != null }
        vm.player.value!!.stop()
        until("снова грузит") { vm.player.value!!.let { it.playbackState != Player.STATE_IDLE || it.playerError != null } }
    }

    /** А вышли из плеера — не включаем: он уже ушёл с экрана. */
    @Test fun leftPlayerStaysStopped() {
        until("плеер") { vm.player.value?.currentMediaItem != null }
        vm.onLeaving()
        repeat(10) { run(1_000); assertEquals(Player.STATE_IDLE, vm.player.value!!.playbackState) }
    }

    private fun network(on: Boolean) {
        val cm = context.getSystemService(ConnectivityManager::class.java)
        val caps = ShadowNetworkCapabilities.newInstance()
        if (on) shadowOf(caps).addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        shadowOf(cm).setNetworkCapabilities(cm.activeNetwork, caps)
    }

    private fun downloaded(height: Int?) = episodes.downloads.update {
        if (height == null) emptyList()
        else listOf(DownloadedRelease(9, "alias", "Аниме", episodes = listOf(DownloadedEpisode("a", "1", height, "https://video.test/a.m3u8", 1, 1, complete = true))))
    }

    private fun twoQualities() { first = ep("a", 1).replace("}", ""","hls_1080":"https://video.test/a1080.m3u8"}""") }

    /** Без сети другое качество взять неоткуда: серия с приставки идёт дальше, а не экран ошибки. */
    @Test fun offlineKeepsDownloadedQuality() {
        twoQualities(); downloaded(720); network(false)
        try {
            until("серия с приставки") { vm.ui.value.playing == Quality.P720 && vm.player.value?.currentMediaItem != null }
            assertEquals(Quality.P720, vm.ui.value.onDisk)
            vm.setQuality(Quality.P1080)
            assertEquals(Quality.P720, vm.ui.value.playing)
            assertNull("выбор не запомнили", vm.ui.value.quality)
            assertTrue("${vm.ui.value.toast}", vm.ui.value.toast.orEmpty().contains("1080p"))
        } finally { downloaded(null) }
    }

    /** Смотрели в 1080p из сети, видео перестало грузиться: идёт скачанная, экрана ошибки нет. */
    @Test fun failedStreamFallsBackToDownloaded() {
        twoQualities(); downloaded(720)
        runBlocking { prefs.setQuality(Quality.P1080) }
        try {
            until("1080p из сети") { vm.ui.value.playing == Quality.P1080 }
            until("скачанная") { check(vm.ui.value.problem == null); vm.ui.value.playing == Quality.P720 }
            assertTrue("${vm.ui.value.toast}", vm.ui.value.toast.orEmpty().contains("с приставки"))
        } finally { downloaded(null); runBlocking { prefs.setQuality(null) } }
    }

    /** «Авто» со скачанной серией — она, а не 1080p из сети. */
    @Test fun autoPicksDownloaded() {
        twoQualities(); downloaded(720)
        runBlocking { prefs.setQuality(Quality.P1080) }
        try {
            until("1080p") { vm.ui.value.playing == Quality.P1080 }
            vm.setQuality(null)
            assertEquals(Quality.P720, vm.ui.value.playing)
        } finally { downloaded(null); runBlocking { prefs.setQuality(null) } }
    }

    @Test fun retryDoesNotStartInBackground() {
        until("сбой") { failed }
        vm.onStop() // Home
        assertNull(vm.player.value)
        run(6_000)
        assertNull("плеер ожил в фоне", vm.player.value)
    }

    @Test fun retryDoesNotReturnPreviousEpisode() {
        until("сбой") { failed }
        vm.playNext()
        until("вторая серия") { vm.player.value?.currentMediaItem?.mediaId == "b" }
        repeat(40) { run(50); assertEquals("вернулась прежняя серия", "b", vm.player.value?.currentMediaItem?.mediaId) }
        assertEquals("b", vm.ui.value.episode?.id)
    }

    @Test fun retryKeepsPause() {
        until("сбой") { failed }
        vm.pause()
        until("повтор") { vm.player.value?.playbackState == Player.STATE_BUFFERING }
        assertEquals(false, vm.player.value?.playWhenReady)
    }

    /** Вопрос «Продолжить с …» на экране, а нажали ▶ пульта: серия шла под окном, прогресс не писался. */
    @Test fun playKeyAnswersQuestion() {
        runBlocking { progress.save(LocalTimecode("a", 9, "alias", "Аниме", null, "1", null, null, 600, 1400, false, 1, "b", "2")) }
        until("вопрос") { vm.ui.value.resumeAsk == 600 && vm.player.value?.currentMediaItem != null }
        assertEquals(false, vm.player.value?.playWhenReady)
        vm.togglePlay()
        until("ответ") { vm.ui.value.resumeAsk == null }
        assertEquals(true, vm.player.value?.playWhenReady)
        assertEquals(600_000L, vm.player.value?.currentPosition)
    }

    /** Досмотрели до 15:00, Home и сразу карточка, на которой ещё 5:00: серия идёт с 15:00. */
    @Test fun lateCardOpensRealPlace() {
        card = 300
        runBlocking { progress.save(LocalTimecode("a", 9, "alias", "Аниме", null, "1", null, null, 900, 1400, false, 1, "b", "2")) }
        until("серия") { vm.player.value?.currentMediaItem != null }
        assertNull("вопроса нет", vm.ui.value.resumeAsk)
        assertEquals(900_000L, vm.player.value?.currentPosition)
    }

    /** Серию с карточки уже досмотрели (карточка опоздала): идёт следующая, а отметка «просмотрено» остаётся. */
    @Test fun lateCardOfFinishedEpisodeOpensNext() {
        card = 300
        runBlocking { progress.save(LocalTimecode("a", 9, "alias", "Аниме", null, "1", null, null, 1390, 1400, true, 1, "b", "2")) }
        until("серия") { vm.player.value?.currentMediaItem != null }
        assertEquals("b", vm.ui.value.episode?.id)
        assertEquals(0L, vm.player.value?.currentPosition)
        assertEquals(true, runBlocking { progress.get("a")?.watched })
    }

    /** Досмотрели 1-ю, когда 2-й ещё не было, а теперь она вышла: с карточки идёт 2-я, а не снова 1-я. */
    @Test fun finishedBeforeNextWasOut() {
        card = 300
        runBlocking { progress.save(LocalTimecode("a", 9, "alias", "Аниме", null, "1", null, null, 1390, 1400, true, 1)) }
        until("серия") { vm.player.value?.currentMediaItem != null }
        assertEquals("b", vm.ui.value.episode?.id)
    }

    /** Места на приставке нет (данные очистили) — с места на карточке. */
    @Test fun cardPlaceWithoutProgress() {
        card = 300
        until("серия") { vm.player.value?.currentMediaItem != null }
        assertEquals(300_000L, vm.player.value?.currentPosition)
    }

    /**
     * Серию остановили на 10:00 (Home), досмотрели до 20:00 в другом плеере — с карточки на главном
     * экране ТВ, — и прежний плеер на мгновение проснулся: место 20:00 остаётся.
     */
    @Test fun wokenPlayerKeepsNewerPlace() {
        fun at(sec: Int, ms: Long) = LocalTimecode("a", 9, "alias", "Аниме", null, "1", null, null, sec, 1400, false, ms, "b", "2")
        fun place() = runBlocking { progress.get("a")?.positionSec }
        runBlocking { progress.save(at(598, 1)) }
        until("вопрос") { vm.ui.value.resumeAsk == 598 && vm.player.value?.currentMediaItem != null }
        vm.answerResume(fromStart = false)
        vm.player.value!!.seekTo(600_000)
        vm.onStop() // Home
        until("место записано") { place() == 600 }
        runBlocking { progress.save(at(1200, System.currentTimeMillis())) }
        vm.onStart()
        until("проснулся") { vm.player.value?.currentMediaItem != null }
        vm.onStop()
        run(400)
        assertEquals("место откатилось", 1200, place())
    }

    private fun fromPhone(sec: Int, watched: Boolean = false) =
        """[{"release_episode_id":"a","time":$sec,"is_watched":$watched,"updated_at":"2030-01-01T00:00:00+00:00"}]"""

    /** Вошли в аккаунт; после проверки — снова гость: вход общий для тестов этого процесса. */
    private fun signedIn(block: () -> Unit) {
        runBlocking { AccountStore(context, PlainCipher).setToken("t") }
        try { block() } finally { runBlocking { AccountStore(context, PlainCipher).setToken(null) } }
    }

    private fun onBox(sec: Int) = runBlocking { progress.save(LocalTimecode("a", 9, "alias", "Аниме", null, "1", null, null, sec, 1400, false, 1, "b", "2")) }

    /** На приставке 5:00, на телефоне досмотрели до 15:00: с карточки главного экрана ТВ — с 15:00, а не поверх. */
    @Test fun cardTakesPhonePlace() = signedIn {
        card = 300; onBox(300); phone = fromPhone(900)
        until("серия") { vm.player.value?.currentMediaItem != null }
        assertEquals(900_000L, vm.player.value?.currentPosition)
    }

    /** То же из «Продолжить» в приложении; досмотрели до конца — идёт следующая. */
    @Test fun inAppCardTakesPhonePlace() = signedIn {
        card = 300; fromTv = false; onBox(300); phone = fromPhone(1400, watched = true)
        until("серия") { vm.player.value?.currentMediaItem != null }
        assertEquals("b", vm.ui.value.episode?.id)
    }

    /** Плеер остался открытым, телевизор выключили, серию смотрели с телефона, телевизор включили. */
    @Test fun wokenPlayerTakesPhonePlace() = signedIn {
        card = 300
        until("серия") { vm.player.value?.currentMediaItem != null }
        vm.player.value!!.seekTo(600_000)
        vm.onStop()
        // и очередь пуста: пока ответ не пришёл, место на приставке ещё считается новее
        until("прогресс в аккаунте") { sent.any { "\"time\":600" in it } && runBlocking { db.pending().all(7) }.isEmpty() }
        phone = fromPhone(1100)
        com.anilibertytv.box.core.util.Freshness.clock = { System.currentTimeMillis() + 10 * 60_000 }
        try {
            vm.onStart()
            until("серия снова идёт") { vm.player.value?.currentMediaItem != null }
        } finally { com.anilibertytv.box.core.util.Freshness.clock = System::currentTimeMillis }
        assertEquals(1_100_000L, vm.player.value?.currentPosition)
    }

    /** Свернули кнопкой «Домой»: прогресс уходит в аккаунт сразу, а не через 30 с — в фоне приложение замораживают. */
    @Test fun homeSendsProgressAtOnce() {
        runBlocking { AccountStore(context, PlainCipher).setToken("t") }
        try {
            card = 300
            until("серия") { vm.player.value?.currentMediaItem != null }
            vm.player.value!!.seekTo(600_000)
            vm.onStop()
            until("прогресс в аккаунте") { sent.any { "\"time\":600" in it } }
        } finally {
            runBlocking { AccountStore(context, PlainCipher).setToken(null) }
        }
    }

    /** Свернули, система закрыла процесс, вернулись: новый плеер из сохранённого состояния. */
    private fun PlayerViewModel.killedAndBack(check: (PlayerViewModel) -> Unit) {
        onStop()
        run(200)
        val back = player(SavedStateHandle(handle.keys().associateWith { handle.get<Any>(it) }))
        try {
            until("серия после возвращения") { back.player.value?.currentMediaItem != null }
            check(back)
        } finally {
            back.onStop()
        }
    }

    /** Начали с 1-й серии, дошли до 2-й — и вернулись после закрытия системой: идёт 2-я со своего места. */
    @Test fun killedInBackgroundKeepsEpisode() {
        until("сбой") { failed }
        vm.playNext()
        until("вторая серия") { vm.player.value?.currentMediaItem?.mediaId == "b" }
        vm.player.value!!.seekTo(700_000)
        vm.killedAndBack {
            assertEquals("b", it.ui.value.episode?.id)
            assertEquals(700_000L, it.player.value?.currentPosition)
            assertNull("вопроса нет", it.ui.value.resumeAsk)
            assertEquals(true, it.player.value?.playWhenReady)
        }
        assertEquals(700, runBlocking { progress.get("b")?.positionSec })
    }

    /** Открыли с 5:00, досмотрели до 15:00 и поставили на паузу: после возвращения — 15:00 и пауза. */
    @Test fun killedInBackgroundKeepsPlaceAndPause() {
        card = 300
        until("серия") { vm.player.value?.currentMediaItem != null }
        vm.player.value!!.seekTo(900_000)
        vm.pause()
        vm.killedAndBack {
            assertEquals("a", it.ui.value.episode?.id)
            assertEquals(900_000L, it.player.value?.currentPosition)
            assertEquals(false, it.player.value?.playWhenReady)
        }
        assertEquals(900, runBlocking { progress.get("a")?.positionSec })
    }

    /** «Продолжить» в приложении с 5:00, досмотрели до 15:00: раньше шла снова с 5:00 и затирала место. */
    @Test fun killedInBackgroundAfterContinue() {
        card = 300
        fromTv = false
        until("серия") { vm.player.value?.currentMediaItem != null }
        vm.player.value!!.seekTo(900_000)
        vm.killedAndBack { assertEquals(900_000L, it.player.value?.currentPosition) }
        assertEquals(900, runBlocking { progress.get("a")?.positionSec })
    }

    /** Пока приложение было закрыто, серию досмотрели дальше на сайте: место — новое. */
    @Test fun killedInBackgroundTakesNewerPlace() {
        until("серия") { vm.player.value?.currentMediaItem != null }
        vm.player.value!!.seekTo(600_000)
        vm.onStop()
        run(200)
        runBlocking { progress.save(LocalTimecode("a", 9, "alias", "Аниме", null, "1", null, null, 1200, 1400, false, System.currentTimeMillis() + 1_000, "b", "2")) }
        vm.killedAndBack { assertEquals(1_200_000L, it.player.value?.currentPosition) }
    }

    /** На экране был вопрос «Продолжить с …» — он и возвращается. */
    @Test fun killedInBackgroundKeepsQuestion() {
        runBlocking { progress.save(LocalTimecode("a", 9, "alias", "Аниме", null, "1", null, null, 600, 1400, false, 1, "b", "2")) }
        until("вопрос") { vm.ui.value.resumeAsk == 600 && vm.player.value?.currentMediaItem != null }
        vm.killedAndBack { assertEquals(600, it.ui.value.resumeAsk) }
    }

    /** Ещё решаем, нужна ли реклама, а зритель уже ответил «Сначала»: серия играет, и с начала. */
    @Test fun answerBeforePlayerIsKept() {
        adsAllowed = true
        runBlocking {
            progress.save(LocalTimecode("a", 9, "alias", "Аниме", null, "1", null, null, 600, 1400, false, 1, "b", "2"))
        }
        until("вопрос") { vm.ui.value.resumeAsk == 600 }
        assertNull("плеера ещё нет", vm.player.value)
        vm.answerResume(fromStart = true)
        vasts.countDown()
        until("плеер") { vm.player.value?.currentMediaItem != null }
        assertEquals("на паузе", true, vm.player.value?.playWhenReady)
        assertEquals("не с начала", 0L, vm.player.value?.currentPosition)
    }
}
