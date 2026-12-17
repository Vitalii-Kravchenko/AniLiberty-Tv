package com.anilibertytv.shared.diag

import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class DiagTest {
    private val device = DeviceInfo("0.6.0 (600)", "Xiaomi MiTV-AFKR0", "12 (API 31)", "1920×1080 (960×540 dp)", 1.0f, "Wi-Fi", "aniliberty.top", "d-1234")

    @Test fun logKeepsLast200() {
        val log = DiagLog()
        repeat(250) { log.add('E', "net", "ошибка $it", it.toLong()) }
        val s = log.snapshot()
        assertEquals(200, s.size)
        assertEquals("ошибка 50", s.first().message)
        assertEquals("ошибка 249", s.last().message)
    }

    @Test fun redactsPrivateData() {
        val r = Redact.text(
            "GET https://aniliberty.top/api/v1/accounts/users/me?token=abc&x=1 от user@mail.ru, " +
                "Authorization: Bearer eyJhbGciOiJIUzI1NiJ9.payload, ip 192.168.1.20, password=secret123",
        )
        assertTrue("token=abc" !in r && "?" !in r.substringBefore(" от"))
        assertTrue("https://aniliberty.top/api/v1/accounts/users/me" in r)
        assertTrue("user@mail.ru" !in r && "<email>" in r)
        assertTrue("eyJhbGciOiJIUzI1NiJ9" !in r)
        assertTrue("192.168.1.20" !in r && "<ip>" in r)
        assertTrue("secret123" !in r)
        // обычный текст не трогаем
        assertEquals("Ночь дурака · эпизод 5: ERROR_CODE_IO_NETWORK_CONNECTION_FAILED", Redact.text("Ночь дурака · эпизод 5: ERROR_CODE_IO_NETWORK_CONNECTION_FAILED"))
    }

    @Test fun ids() {
        val id = Reports.newId(Random(3))
        assertTrue(Regex("^R-[2-9A-HJ-NP-Z]{4}$").matches(id), id)
    }

    @Test fun dailyLimit() {
        val day = 24 * 60 * 60_000L
        val now = 10 * day
        assertTrue(Reports.allowed(List(4) { now - it * 1000L }, now))
        assertFalse(Reports.allowed(List(5) { now - it * 1000L }, now))
        // вчерашние не считаются
        assertTrue(Reports.allowed(List(5) { now - day - it }, now))
    }

    @Test fun crashSignatureIgnoresLineNumbers() {
        val a = """
            java.lang.IllegalStateException: bad state 1
                at com.anilibertytv.box.feature.player.PlayerViewModel.load(PlayerViewModel.kt:120)
                at kotlinx.coroutines.DispatchedTask.run(DispatchedTask.kt:108)
        """.trimIndent()
        val b = a.replace("kt:120", "kt:131").replace("bad state 1", "bad state 2")
        val c = a.replace("load", "save")
        assertEquals(Reports.signature(a), Reports.signature(b))
        assertNotEquals(Reports.signature(a), Reports.signature(c))
        assertEquals(8, Reports.signature(a).length)
    }

    @Test fun bodyHasHeaderCrashAndLog() {
        val body = Reports.body("R-7K3Q", device, listOf("23:41:05 E net: GET aniliberty.top → 503"), "java.lang.RuntimeException: x")
        assertTrue("Отчёт R-7K3Q" in body && "Xiaomi MiTV-AFKR0" in body && "### Падение" in body && "→ 503" in body)
    }

    @Test fun githubUrlFitsQr() {
        val log = List(200) { "23:41:%02d E net: GET aniliberty.top/api/v1/anime/releases/latest → 503 Service Unavailable".format(it % 60) }
        val url = Reports.githubIssueUrl("owner/repo", "R-7K3Q", device, log, crash = "java.lang.RuntimeException: boom\n\tat a.b.C.d(C.kt:1)")
        assertTrue(url.startsWith("https://github.com/owner/repo/issues/new?title="))
        assertTrue(url.length <= 2_000, "длина ${url.length}")
        // последние записи журнала влезли, первые — нет
        assertTrue("Service" in url)
    }

    @Test fun encodesUtf8() {
        assertEquals("%D0%AF%20a-b", Reports.encode("Я a-b"))
    }
}
