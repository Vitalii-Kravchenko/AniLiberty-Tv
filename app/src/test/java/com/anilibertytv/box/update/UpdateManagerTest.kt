package com.anilibertytv.box.update

import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.anilibertytv.box.core.update.ApkDownloader
import com.anilibertytv.box.core.update.UpdateInstaller
import com.anilibertytv.box.core.update.UpdateManager
import com.anilibertytv.box.core.update.UpdatePrefs
import com.anilibertytv.box.core.update.UpdateState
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
import kotlinx.coroutines.withTimeout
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
import java.security.MessageDigest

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

    private class FakeInstaller : UpdateInstaller {
        var allowed = false
        val installed = mutableListOf<File>()
        override fun canInstall() = allowed
        override fun permissionIntent() = Intent("test")
        override fun install(apk: File) { installed += apk }
    }

    private val installer = FakeInstaller()
    private lateinit var dir: File

    @Before fun setUp() {
        dir = File(ctx.cacheDir, "updates-test").apply { deleteRecursively() }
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

    @Test fun badChecksumDeletesFile() {
        advertisedSha = "0".repeat(64)
        val m = manager()
        runBlocking { m.check(manual = true) }
        val s = m.awaitSettled()
        assertTrue("ожидали BadFile, а было $s", s is UpdateState.Failed && s.reason == UpdateState.Reason.BadFile)
        assertTrue(dir.listFiles().orEmpty().none { it.name.endsWith(".apk") })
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
