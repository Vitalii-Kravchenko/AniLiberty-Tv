package com.anilibertytv.box.update

import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.anilibertytv.box.core.update.hasNewVersion
import com.anilibertytv.box.core.update.ApkDownloader
import com.anilibertytv.box.core.update.UpdateInstaller
import com.anilibertytv.box.core.update.UpdateManager
import com.anilibertytv.box.core.update.UpdatePrefs
import com.anilibertytv.box.core.update.UpdateState
import com.anilibertytv.box.core.update.UpdateOffer
import com.anilibertytv.box.core.update.offer
import com.anilibertytv.shared.api.createHttpClient
import com.anilibertytv.shared.update.UpdateChecker
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.respondError
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** Сценарии обновления (PLAN §6.9) без сети и без настоящей установки. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class UpdateManagerTest {
    private val ctx get() = ApplicationProvider.getApplicationContext<android.app.Application>()
    private val apkBytes = ByteArray(300_000) { (it % 251).toByte() }
    private val sha = MessageDigest.getInstance("SHA-256").digest(apkBytes).joinToString("") { "%02x".format(it) }

    private var versionJsonStatus = HttpStatusCode.OK
    private var advertisedSha = sha
    private var apkRequests = 0
    private var spare = 1L shl 40
    /** Сеть для файла: обрыв и «загрузка ещё идёт». */
    @Volatile private var apkOffline = false
    @Volatile private var apkGate: CountDownLatch? = null

    private class FakeInstaller : UpdateInstaller {
        var allowed = false
        val installed = mutableListOf<File>()
        override fun canInstall() = allowed
        override fun permissionIntent() = Intent("test")
        override fun install(apk: File) { installed += apk }
    }

    private val installer = FakeInstaller()
    private val networkBack = kotlinx.coroutines.channels.Channel<Unit>()
    private lateinit var dir: File
    @Volatile private var uptime = 1_000_000L

    @Before fun setUp() {
        dir = File(ctx.cacheDir, "updates-test").apply { deleteRecursively() }
        // настройки общие на все тесты класса: «пропущена» и «Позже» из прошлого теста мешают
        runBlocking { UpdatePrefs(ctx).run { setSkipped(0); snooze(0, 0); setKnownVersion(0); setLastCheck(0) } }
    }

    private fun manager(current: Int = 300, installable: Boolean = true): UpdateManager {
        val engine = MockEngine { _ ->
            if (versionJsonStatus != HttpStatusCode.OK) return@MockEngine respondError(versionJsonStatus)
            respond(
                """{"versionCode":400,"versionName":"0.4.0","apkUrl":"https://example.test/a.apk",
                   "size":${apkBytes.size},"sha256":"$advertisedSha","notes":["Новое"]}""",
                HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"),
            )
        }
        // OkHttp без сети: отдаём «APK» из памяти
        val ok = OkHttpClient.Builder().addInterceptor { chain ->
            apkRequests++
            apkGate?.await(10, TimeUnit.SECONDS)
            if (apkOffline) throw IOException("нет сети")
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                .body(apkBytes.toResponseBody("application/vnd.android.package-archive".toMediaType())).build()
        }.build()
        return UpdateManager(
            checker = UpdateChecker(createHttpClient(engine, "test"), repo = "o/r"),
            downloader = object : ApkDownloader(ok, dir) { override fun spareBytes() = spare },
            verifier = { f, size, s -> f.length() == size && s == sha },
            installer = installer,
            prefs = UpdatePrefs(ctx),
            scope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
            currentVersionCode = current,
            sdkInt = 31,
            installable = installable,
            networkBack = { networkBack.receive() },
            uptime = { uptime },
        )
    }

    private fun UpdateManager.awaitSettled(): UpdateState = runBlocking {
        withTimeout(10_000) {
            state.first { it !is UpdateState.Checking && it !is UpdateState.Downloading && it !is UpdateState.Idle }
        }
    }

    @Test fun findsDownloadsVerifiesAndAsksPermissionThenInstalls() = runBlocking {
        val m = manager()
        m.check(manual = true)
        val ready = m.awaitSettled()
        assertTrue("ожидали Ready, а было $ready", ready is UpdateState.Ready)
        assertEquals(1, apkRequests)

        // окно на главной — один раз за запуск
        assertTrue(m.shouldShowDialog())
        assertFalse(m.shouldShowDialog())

        // нет разрешения — экран 41, установка не начинается
        m.install()
        assertTrue(m.needsPermission.value)
        assertTrue(installer.installed.isEmpty())

        // разрешили в системных настройках и вернулись — установка продолжается сама
        installer.allowed = true
        m.onPermissionScreenResumed()
        withTimeout(5_000) { while (installer.installed.isEmpty()) kotlinx.coroutines.delay(20) }
        assertFalse(m.needsPermission.value)
        assertTrue(m.state.value is UpdateState.Installing)
    }

    private fun until(what: String, block: () -> Boolean) = runBlocking {
        val ok = withTimeoutOrNull(5_000) { while (!block()) delay(20); true }
        assertTrue("не дождались: $what", ok == true)
    }

    /** «Установить», загрузка сорвалась; через часы файл докачала фоновая проверка — сама она ничего не ставит. */
    @Test fun failedDownloadForgetsInstallRequest() {
        installer.allowed = true
        apkOffline = true
        val m = manager()
        runBlocking { m.check(manual = false) }
        assertTrue(m.awaitSettled() is UpdateState.Failed)
        m.installOrDownload()
        assertTrue(m.awaitSettled() is UpdateState.Failed)
        apkOffline = false
        runBlocking { m.check(manual = false) }
        assertTrue(m.awaitSettled() is UpdateState.Ready)
        Thread.sleep(200)
        assertTrue("установка началась сама", installer.installed.isEmpty())
    }

    /** Файл ещё загружается, нажали «Установить» — ставится сразу после загрузки. */
    @Test fun installWaitsForDownload() {
        installer.allowed = true
        val gate = CountDownLatch(1).also { apkGate = it }
        val m = manager()
        runBlocking { m.check(manual = false) }
        m.installOrDownload()
        assertTrue(installer.installed.isEmpty())
        gate.countDown()
        until("установка") { installer.installed.size == 1 }
    }

    /** Из окна системы ушли кнопкой «Домой»: «Установить» открывает его снова, новый запуск снова предлагает версию. */
    @Test fun abandonedInstallCanBeRepeated() {
        installer.allowed = true
        val m = manager()
        runBlocking { m.check(manual = true) }
        m.awaitSettled()
        m.install()
        until("первое окно") { installer.installed.size == 1 }
        m.install()
        until("второе окно") { installer.installed.size == 2 }
        m.onLaunch()
        assertTrue("${m.state.value}", m.state.value !is UpdateState.Installing)
        until("окно о версии") { runBlocking { m.shouldShowDialog() } }
    }

    /** «Пропустить версию», пока её файл ещё загружается: отменённая загрузка не возвращает её. */
    @Test fun skipWhileDownloadingStays() {
        val gate = CountDownLatch(1).also { apkGate = it }
        val m = manager()
        runBlocking { m.check(manual = false) }
        until("загрузка") { apkRequests == 1 }
        runBlocking { m.skipCurrent().join() }
        gate.countDown()
        repeat(20) { Thread.sleep(25) }
        assertTrue("${m.state.value}", m.state.value is UpdateState.UpToDate)
    }

    @Test fun badChecksumDeletesFile() {
        advertisedSha = "0".repeat(64)
        val m = manager()
        runBlocking { m.check(manual = true) }
        val s = m.awaitSettled()
        assertTrue("ожидали BadFile, а было $s", s is UpdateState.Failed && s.reason == UpdateState.Reason.BadFile)
        assertTrue(dir.listFiles().orEmpty().none { it.name.endsWith(".apk") })
        // файла нет, но версия есть: окно всё равно предлагает её («Установить» загрузит заново)
        assertTrue("сбой загрузки не должен прятать окно", runBlocking { m.shouldShowDialog() })
    }

    @Test fun noReleasesIsUpToDateAndServerErrorIsNetworkFailure() {
        versionJsonStatus = HttpStatusCode.NotFound
        val m = manager()
        runBlocking { m.check(manual = true) }
        assertTrue(m.state.value is UpdateState.UpToDate)
        versionJsonStatus = HttpStatusCode.BadGateway
        runBlocking { m.check(manual = true) }
        val s = m.state.value
        assertTrue(s is UpdateState.Failed && s.reason == UpdateState.Reason.Network)
    }

    @Test fun sameVersionIsUpToDate() {
        val m = manager(current = 400)
        runBlocking { m.check(manual = true) }
        assertTrue(m.state.value is UpdateState.UpToDate)
        assertEquals(0, apkRequests)
    }

    @Test fun skippedVersionIsNotOfferedAutomaticallyButManualCheckShowsIt() = runBlocking {
        val m = manager()
        m.check(manual = true)
        m.awaitSettled()
        m.skipCurrent().join()
        assertTrue(m.state.value is UpdateState.UpToDate)
        m.check(manual = false)
        assertTrue("автопроверка не предлагает пропущенную", m.state.value is UpdateState.UpToDate)
        m.check(manual = true)
        assertTrue("ручная проверка показывает её снова", m.awaitSettled() is UpdateState.Ready)
    }

    @Test fun startupChecksAgainWhenBackgroundCheckAlreadyFoundUpdate() = runBlocking {
        // фоновая проверка только что нашла 0.4.0 и сдвинула время проверки
        val background = manager()
        background.check(manual = false)
        background.awaitSettled()
        // новый запуск приложения (новый процесс): 6 часов не прошло, но версия новее известна — проверяем
        val m = manager()
        m.checkOnStart().join()
        assertTrue("при запуске окно должно стать возможным", m.awaitSettled() is UpdateState.Ready)
        assertTrue(m.shouldShowDialog())
    }

    /** Приставка проснулась раньше, чем Wi-Fi: проверка не удалась — и повторяется, когда сеть вернулась. */
    @Test fun checksAgainWhenNetworkIsBack() = runBlocking {
        versionJsonStatus = HttpStatusCode.ServiceUnavailable
        val m = manager()
        m.checkOnStart().join()
        assertTrue(m.state.value is UpdateState.Failed)
        assertFalse(m.shouldShowDialog())
        // сеть мигнула, но сервер ещё не отвечает — ждём дальше
        withTimeout(5_000) { networkBack.send(Unit) }
        versionJsonStatus = HttpStatusCode.OK
        withTimeout(5_000) { networkBack.send(Unit) }
        withTimeout(10_000) { m.state.first { it is UpdateState.Ready } }
        assertTrue(m.shouldShowDialog())
    }

    @Test fun returnAfterLongAbsenceShowsDialogAgain() = runBlocking {
        // приложение не закрывали: окно уже было показано в этом процессе
        val m = manager()
        m.check(manual = false)
        m.awaitSettled()
        assertTrue(m.shouldShowDialog())
        assertFalse(m.shouldShowDialog())
        // ушли на 5 минут — это не новый запуск
        assertTrue(m.onReturn(5 * 60_000L) == null)
        assertFalse(m.shouldShowDialog())
        // вернулись через 10 часов — как новый запуск: проверка и окно ещё раз
        m.onReturn(10 * 60 * 60_000L)?.join()
        assertTrue(m.awaitSettled() is UpdateState.Ready)
        assertTrue("после долгого отсутствия окно должно появиться снова", m.shouldShowDialog())
    }

    /** Версия вышла, пока смотрят или листают каталог: окно не всплывает само, а ждёт следующего входа. */
    @Test fun foundWhileInUseWaitsForNextEntry() = runBlocking {
        // приложение открыто 3 часа, и фоновая проверка находит новую версию
        val used = manager()
        uptime += 3 * 60 * 60_000L
        used.check(manual = false)
        assertTrue(used.awaitSettled() is UpdateState.Ready)
        assertTrue("красная точка на «Настройках» — сразу", used.state.value.hasNewVersion)
        assertFalse("окно всплыло посреди сеанса", used.shouldShowDialog())
        // короткая отлучка — ещё тот же сеанс, долгая — новый вход
        used.onReturn(5 * 60_000L)?.join()
        assertFalse(used.shouldShowDialog())
        used.onReturn(60 * 60_000L)?.join()
        used.awaitSettled()
        assertTrue("при следующем входе окна нет", used.shouldShowDialog())
    }

    /** При входе версию нашли, но сразу открыта серия (карточка главного экрана ТВ): окно — и после неё. */
    @Test fun foundAtEntryIsShownAfterEpisode() = runBlocking {
        val m = manager()
        m.onLaunch().join()
        m.awaitSettled()
        uptime += 25 * 60_000L
        assertTrue(m.shouldShowDialog())
    }

    @Test fun launchAfterExitChecksAndShowsDialogAgain() = runBlocking {
        // «Выйти» закрывает окно, но процесс на Google TV живёт: тот же UpdateManager
        val m = manager()
        m.check(manual = false)
        m.awaitSettled()
        assertTrue(m.shouldShowDialog())
        assertFalse(m.shouldShowDialog())
        // новое окно (запуск с иконки или карточки главного экрана) — проверка и окно ещё раз
        m.onLaunch().join()
        assertTrue(m.awaitSettled() is UpdateState.Ready)
        assertTrue("при новом запуске окна окно обновления должно появиться снова", m.shouldShowDialog())
    }

    @Test fun dialogOffersVersionWhileFileIsStillDownloading() {
        val info = com.anilibertytv.shared.update.VersionInfo(versionCode = 400, versionName = "0.4.0", apkUrl = "https://example.test/a.apk", size = 10, sha256 = "ab")
        // окно — сразу, как нашли версию, а не после загрузки файла
        assertEquals(UpdateOffer(info, false), UpdateState.Downloading(info, false, 0, 10).offer)
        assertEquals(UpdateOffer(info, false), UpdateState.Failed(UpdateState.Reason.Network, info).offer)
        assertEquals(null, UpdateState.Failed(UpdateState.Reason.Network).offer)
    }

    @Test fun startupSkipsRecentCheckWhenNothingNew() = runBlocking {
        val first = manager(current = 400)
        first.check(manual = false)
        assertTrue(first.state.value is UpdateState.UpToDate)
        val m = manager(current = 400)
        m.checkOnStart().join()
        assertTrue("недавно проверяли и новее не было — сеть не трогаем", m.state.value is UpdateState.Idle)
    }

    @Test fun laterHidesThisVersionButNotANewerOne() = runBlocking {
        val m = manager()
        m.check(manual = true)
        m.awaitSettled()
        assertTrue(m.shouldShowDialog())
        m.snooze().join()
        // следующий запуск, та же версия — сутки не показываем
        val again = manager()
        again.check(manual = false)
        again.awaitSettled()
        assertFalse(again.shouldShowDialog())
        // вышла версия новее отложенной — показываем сразу
        UpdatePrefs(ctx).snooze(System.currentTimeMillis() + UpdateManager.SNOOZE_MS, 399)
        val newer = manager()
        newer.check(manual = false)
        newer.awaitSettled()
        assertTrue(newer.shouldShowDialog())
    }

    @Test fun noSpaceStopsBeforeDownload() {
        spare = 100_000
        val m = manager()
        runBlocking { m.check(manual = true) }
        val s = m.awaitSettled()
        assertTrue("ожидали NoSpace, а было $s", s is UpdateState.Failed && s.reason == UpdateState.Reason.NoSpace)
        assertEquals(0, apkRequests)
    }

    @Test fun debugBuildOnlyShowsAvailability() {
        val m = manager(installable = false)
        runBlocking { m.check(manual = true) }
        assertTrue(m.state.value is UpdateState.Available)
        assertEquals("отладочная сборка ничего не качает", 0, apkRequests)
    }
}
