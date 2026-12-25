package com.anilibertytv.box

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.anilibertytv.box.core.diag.AppLog
import com.anilibertytv.box.core.diag.CrashCatcher
import com.anilibertytv.box.core.diag.ReportRepository
import com.anilibertytv.box.core.diag.ReportResult
import com.anilibertytv.box.core.network.NetworkModule
import com.anilibertytv.shared.api.ApiConfig
import com.anilibertytv.shared.mirror.MirrorManager
import io.ktor.client.request.forms.submitForm
import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsText
import io.ktor.http.parameters
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * Отчёты на живом сервере (§6.8): тот же код, что в приложении (журнал, перехват падений,
 * ReportRepository, OkHttp + Ktor), и настоящий Cloudflare Worker. Создаёт задачи в приватном
 * репозитории отчётов, поэтому запускается только вручную:
 * `REPORTS_LIVE_URL=https://… ./gradlew :app:testDebugUnitTest --tests '*ReportLiveTest*'`.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class ReportLiveTest {
    private val url = System.getenv("REPORTS_LIVE_URL")?.trimEnd('/')

    @Test
    fun manualAndCrashReportsReachServer() = runBlocking {
        assumeTrue("REPORTS_LIVE_URL не задан", !url.isNullOrBlank())
        val context = ApplicationProvider.getApplicationContext<Context>()
        val log = AppLog(context)
        val okHttp = NetworkModule.okHttp(context, log, com.anilibertytv.box.core.network.DeadConnections(okhttp3.ConnectionPool()))
        val client = NetworkModule.httpClient(okHttp)
        val mirrors = MirrorManager(ApiConfig.defaultMirrors, onSwitch = { from, to -> log.w("mirror", "$from не отвечает, теперь $to") })

        // настоящие записи журнала: сбой API (404) пишет сам DiagInterceptor
        runCatching { client.get("https://anilibria.top/api/v1/anime/releases/net-takogo-relisa-42?token=secret") }
        log.i("live-test", "проверка сервера отчётов")
        assertTrue("в журнале нет сбоя сети: ${log.lines()}", log.lines().any { "anilibria.top/api/v1/anime/releases/net-takogo-relisa-42 → 404" in it })
        assertTrue("параметры запроса попали в журнал", log.lines().none { "secret" in it })

        val repo = ReportRepository(context, log, mirrors, client).apply { serverUrl = url!! }
        assertTrue(repo.hasServer)

        // 1. «Сообщить о проблеме»
        val manual = repo.send(repo.draft())
        println("ручной отчёт: $manual")
        assertTrue("ручной отчёт не ушёл на сервер: $manual", manual is ReportResult.Sent)
        manual as ReportResult.Sent
        assertEquals("$url/r/${manual.id}", manual.url)

        // описание с телефона: страница открывается, комментарий уходит в ту же задачу
        val pageText = client.get(manual.url!!).bodyAsText()
        assertTrue("страница описания: $pageText", "Отчёт ${manual.id}" in pageText && "Что случилось" in pageText)
        val thanks = client.submitForm(manual.url!!, parameters {
            append("text", "Проверка из теста: при переходе к следующей серии чёрный экран.\nВторая строка.")
            append("contact", "@tester")
        }).bodyAsText()
        assertTrue("описание не прикрепилось: $thanks", "Описание прикреплено к отчёту ${manual.id}" in thanks)

        // 2. падение: настоящий обработчик пишет стек, при «следующем запуске» он уходит в отчёт
        val original = Thread.getDefaultUncaughtExceptionHandler()
        try {
            Thread.setDefaultUncaughtExceptionHandler(null)
            CrashCatcher.install(context, log)
            val error = runCatching { failDeep() }.exceptionOrNull()!!
            Thread.getDefaultUncaughtExceptionHandler()!!.uncaughtException(Thread.currentThread(), error)
        } finally {
            Thread.setDefaultUncaughtExceptionHandler(original)
        }
        val stack = CrashCatcher.pending(context)
        assertTrue("стек не сохранён", stack != null && "ReportLiveTest.failDeep" in stack)
        val crash = repo.send(repo.draft(stack))
        println("отчёт о падении: $crash")
        assertTrue("отчёт о падении не ушёл на сервер: $crash", crash is ReportResult.Sent)

        // то же падение ещё раз: сервер добавляет комментарий в ту же задачу ([×2]), а не новую
        val again = repo.send(repo.draft(stack))
        println("повтор падения: $again")
        assertTrue("повтор падения не ушёл: $again", again is ReportResult.Sent)
        CrashCatcher.consume(context)
    }

    private fun failDeep(): Nothing = parse("серия-без-номера")

    private fun parse(s: String): Nothing = throw IllegalStateException("Тестовое падение для проверки отчётов: $s")
}
