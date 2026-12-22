package com.anilibertytv.box

import java.io.IOException
import com.anilibertytv.box.core.diag.LoadFailure
import android.app.Application
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.anilibertytv.box.core.diag.AppLog
import com.anilibertytv.box.core.diag.CrashCatcher
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.io.File

/** Журнал ошибок и файл падения (§6.8): переживают перезапуск, личное вычищается. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class AppLogTest {
    private val context = ApplicationProvider.getApplicationContext<Application>()

    private fun waitFor(check: () -> Boolean) {
        val until = System.currentTimeMillis() + 5_000
        while (!check() && System.currentTimeMillis() < until) Thread.sleep(20)
    }

    @Test fun logSurvivesRestartAndIsRedacted() {
        val log = AppLog(context)
        waitFor { log.revision.value > 0 }
        log.e("net", "https://aniliberty.top/api/v1/accounts/users/me?token=abc: SocketTimeoutException")
        log.w("mirror", "письмо user@example.com")
        log.saveNow()
        val again = AppLog(context)
        waitFor { again.lines().size == 2 }
        assertEquals(2, again.lines().size)
        val lines = again.lines()
        assertTrue(lines[0], lines[0].contains("aniliberty.top/api/v1/accounts/users/me") && !lines[0].contains("abc"))
        assertTrue(lines[1], lines[1].contains("<email>"))
        again.clear()
        assertEquals(0, again.lines().size)
    }

    /** Зрителю — только сбои, которые его касаются; в отчёт уходит всё (просьба с приставки). */
    @Test fun viewerSeesOnlyRealFailures() {
        val log = AppLog(context)
        waitFor { log.revision.value > 0 }
        log.clear()
        log.i("startup", "код скомпилирован по профилю запуска")
        log.w("ads", "реклама не показана (Empty, код 303)")
        log.w("mirror", "aniliberty.top не отвечает, теперь anilibria.top")
        log.w("net", "GET aniliberty.top/api/v1/x: SocketTimeoutException")
        log.e("net", "запись старой версии о попытке запроса")
        LoadFailure.write(log, IOException("Unable to resolve host"), online = false)
        assertEquals(emptyList<String>(), log.entries().map { it.message })
        LoadFailure.write(log, IOException("Connection reset"), online = true)
        log.e("player", "frieren · эпизод 3 · 1080p: ERROR_CODE_DECODING_FAILED")
        assertEquals(listOf("load", "player"), log.entries().map { it.tag })
        assertEquals("сервер AniLiberty недоступен: IOException", log.entries().first().message)
        assertEquals(8, log.lines().size)
        log.clear()
    }

    @Test fun crashFileIsReadOnce() {
        assertNull(CrashCatcher.pending(context))
        File(context.filesDir, "diag").mkdirs()
        File(context.filesDir, "diag/crash.txt").writeText("0.6.0 · 2026-12-17 21:14:03 · main\njava.lang.IllegalStateException: boom")
        assertTrue(CrashCatcher.pending(context)!!.contains("IllegalStateException"))
        CrashCatcher.consume(context)
        assertNull(CrashCatcher.pending(context))
    }
}
