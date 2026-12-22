package com.anilibertytv.box

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.anilibertytv.box.core.diag.AppLog
import com.anilibertytv.box.core.diag.DiagInterceptor
import com.anilibertytv.box.core.diag.DiagQuiet
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** Журнал сети (§6.8): пишет сбои, но не ожидаемые ответы проверок и рекламы. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class DiagInterceptorTest {
    private val log = AppLog(ApplicationProvider.getApplicationContext()).apply { clear() }
    private val client = OkHttpClient.Builder()
        .addInterceptor(DiagInterceptor(log))
        .addInterceptor { chain ->
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                .code(chain.request().header("X-Code")!!.toInt()).message("x").body("".toResponseBody()).build()
        }
        .build()

    private fun call(method: String, code: Int, quiet: Boolean = false) {
        val b = Request.Builder().url("https://cdn.anilibria.top/x").header("X-Code", "$code").method(method, null)
        if (quiet) b.tag(DiagQuiet::class.java, DiagQuiet)
        client.newCall(b.build()).execute().close()
    }

    @Test fun expectedAnswersAreNotLogged() {
        call("HEAD", 403) // проверка сервера картинок: 403 на корень — «жив»
        call("GET", 400, quiet = true) // рекламная цепочка: итог пишет реклама
        assertEquals(log.lines().toString(), 0, log.lines().size)
        call("GET", 404)
        assertTrue(log.lines().toString(), log.lines().single().contains("GET cdn.anilibria.top/x → 404"))
        // отдельная попытка — техническая запись: зритель видит только итог загрузки
        assertEquals(0, log.entries().size)
    }
}
