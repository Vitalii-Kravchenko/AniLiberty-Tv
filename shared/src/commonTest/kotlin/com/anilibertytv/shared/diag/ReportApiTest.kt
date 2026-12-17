package com.anilibertytv.shared.diag

import com.anilibertytv.shared.api.createHttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.OutgoingContent
import io.ktor.http.parseUrlEncodedParameters
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

/** Описание с клавиатуры телевизора уходит туда же, куда страница по QR-коду. */
class ReportApiTest {
    private fun api(status: HttpStatusCode, seen: MutableList<Pair<String, Map<String, String>>> = mutableListOf()) =
        ReportApi(
            createHttpClient(
                MockEngine { req ->
                    assertEquals(HttpMethod.Post, req.method)
                    val form = (req.body as OutgoingContent.ByteArrayContent).bytes().decodeToString()
                        // в форме пробел — «+», как его и читает formData() в Worker
                        .replace("+", "%20").parseUrlEncodedParameters()
                    seen += req.url.toString() to form.names().associateWith { form[it]!! }
                    respond("<html></html>", status)
                },
                "test",
            ),
            "https://reports.example.workers.dev",
        )

    @Test fun describePostsFormToReportPage() = runTest {
        val seen = mutableListOf<Pair<String, Map<String, String>>>()
        assertEquals(DescribeResult.Sent, api(HttpStatusCode.OK, seen).describe("R-7K3Q", "Чёрный экран после 3 серии"))
        val (url, form) = seen.single()
        assertEquals("https://reports.example.workers.dev/r/R-7K3Q", url)
        assertEquals("Чёрный экран после 3 серии", form["text"])
        assertEquals("tv", form["source"])
    }

    @Test fun describeTrimsToFormLimit() = runTest {
        val seen = mutableListOf<Pair<String, Map<String, String>>>()
        api(HttpStatusCode.OK, seen).describe("R-7K3Q", "а".repeat(5_000))
        assertEquals(ReportApi.MAX_DESCRIPTION, seen.single().second["text"]!!.length)
    }

    @Test fun describeMapsServerAnswers() = runTest {
        assertEquals(DescribeResult.Limit, api(HttpStatusCode.TooManyRequests).describe("R-7K3Q", "x"))
        assertEquals(DescribeResult.Expired, api(HttpStatusCode.NotFound).describe("R-7K3Q", "x"))
        assertEquals(DescribeResult.Failed, api(HttpStatusCode.InternalServerError).describe("R-7K3Q", "x"))
    }
}
