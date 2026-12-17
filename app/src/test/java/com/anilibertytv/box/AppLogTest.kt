package com.anilibertytv.box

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
        waitFor { log.count.value == 0 }
        log.e("net", "https://aniliberty.top/api/v1/accounts/users/me?token=abc: SocketTimeoutException")
        log.w("mirror", "письмо user@example.com")
        log.saveNow()
        val again = AppLog(context)
        waitFor { again.count.value == 2 }
        assertEquals(2, again.count.value)
        val lines = again.lines()
        assertTrue(lines[0], lines[0].contains("aniliberty.top/api/v1/accounts/users/me") && !lines[0].contains("abc"))
        assertTrue(lines[1], lines[1].contains("<email>"))
        again.clear()
        assertEquals(0, again.count.value)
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
