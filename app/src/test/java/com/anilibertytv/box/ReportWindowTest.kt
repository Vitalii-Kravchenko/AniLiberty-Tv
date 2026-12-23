package com.anilibertytv.box

import android.app.Application
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.anilibertytv.box.core.diag.AppLog
import com.anilibertytv.box.core.diag.ReportRepository
import com.anilibertytv.box.feature.report.ReportStep
import com.anilibertytv.box.feature.report.ReportViewModel
import com.anilibertytv.shared.api.createHttpClient
import com.anilibertytv.shared.mirror.MirrorManager
import io.ktor.client.engine.mock.MockEngine
import kotlinx.coroutines.CompletableDeferred
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.IOException

/** Окно отчёта закрыли, пока отчёт отправлялся: само оно снова не открывается. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], application = Application::class)
class ReportWindowTest {
    private val context = ApplicationProvider.getApplicationContext<Application>()
    private val answer = CompletableDeferred<Unit>()
    @Volatile private var asked = false
    // настоящего сервера здесь нет: запрос принимает заглушка
    private val client = createHttpClient(MockEngine { asked = true; answer.await(); throw IOException("нет сети") }, "test")
    private val vm by lazy {
        ReportViewModel(context, ReportRepository(context, AppLog(context), MirrorManager(listOf("https://aniliberty.top")), client).apply { serverUrl = "https://reports.test" })
    }

    private fun until(what: String, block: () -> Boolean) {
        val end = System.nanoTime() + 8_000_000_000
        while (!block()) {
            if (System.nanoTime() > end) throw AssertionError("не дождались: $what; ${vm.step.value}")
            shadowOf(Looper.getMainLooper()).idle(); Thread.sleep(10)
        }
    }

    private fun sending() {
        vm.open()
        until("окно") { vm.step.value is ReportStep.Review }
        vm.send()
        until("запрос") { asked }
    }

    @Test fun closedWindowStaysClosed() {
        sending()
        vm.dismiss()
        answer.complete(Unit)
        repeat(50) { shadowOf(Looper.getMainLooper()).idle(); Thread.sleep(10); assertNull(vm.step.value) }
    }

    @Test fun openWindowShowsAnswer() {
        sending()
        answer.complete(Unit)
        until("ответ") { vm.step.value is ReportStep.Done }
    }
}
