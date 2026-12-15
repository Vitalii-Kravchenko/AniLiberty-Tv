package com.anilibertytv.shared.update

import com.anilibertytv.shared.api.createHttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.respondError
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertTrue

class UpdateCheckerTest {
    private fun json(code: Int, name: String, minSdk: Int = 26, minSupported: Int = 0) = """
        {"versionCode":$code,"versionName":"$name","minSdk":$minSdk,
         "apkUrl":"https://github.com/r/releases/download/v$name/AniLiberty-$name.apk",
         "size":100,"sha256":"ab","notes":["Исправления"],"minSupportedVersionCode":$minSupported,
         "unknownField":true}
    """.trimIndent()

    private fun checker(handler: (String) -> Pair<HttpStatusCode, String>): UpdateChecker {
        val engine = MockEngine { req ->
            val (status, body) = handler(req.url.toString())
            if (status == HttpStatusCode.OK) respond(body, status, headersOf(HttpHeaders.ContentType, "application/json"))
            else respondError(status)
        }
        return UpdateChecker(createHttpClient(engine, "test"), repo = "o/r")
    }

    @Test fun versionCodeFromName() {
        assertEquals(400, VersionMath.codeOf("v0.4.0"))
        assertEquals(10203, VersionMath.codeOf("1.2.3"))
        assertEquals(10000, VersionMath.codeOf("v1.0.0-beta"))
        assertFailsWith<IllegalArgumentException> { VersionMath.codeOf("1.2") }
    }

    @Test fun stableNewerIsAvailable() = runTest {
        val c = checker { url ->
            assertEquals("https://github.com/o/r/releases/latest/download/version.json", url)
            HttpStatusCode.OK to json(400, "0.4.0")
        }
        val r = c.check(UpdateChannel.Stable, currentVersionCode = 300, sdkInt = 31)
        assertIs<CheckResult.Available>(r)
        assertEquals("0.4.0", r.info.versionName)
        assertEquals(false, r.mandatory)
    }

    @Test fun sameOrOlderIsUpToDate() = runTest {
        val c = checker { HttpStatusCode.OK to json(300, "0.3.0") }
        assertEquals(CheckResult.UpToDate, c.check(UpdateChannel.Stable, 300, 31))
    }

    @Test fun noReleasesYetIsNotAnError() = runTest {
        val c = checker { HttpStatusCode.NotFound to "" }
        assertEquals(CheckResult.UpToDate, c.check(UpdateChannel.Stable, 100, 31))
        assertEquals(CheckResult.UpToDate, c.check(UpdateChannel.Beta, 100, 31))
    }

    @Test fun serverErrorIsReported() = runTest {
        val c = checker { HttpStatusCode.InternalServerError to "" }
        assertTrue(runCatching { c.check(UpdateChannel.Stable, 100, 31) }.isFailure)
    }

    @Test fun skippedAndIncompatibleVersionsAreHidden() {
        val info = VersionInfoSample(500, minSdk = 30)
        assertEquals(CheckResult.UpToDate, UpdateChecker.decide(info, 400, sdkInt = 28, skipped = 0))
        assertEquals(CheckResult.UpToDate, UpdateChecker.decide(info, 400, sdkInt = 31, skipped = 500))
        assertIs<CheckResult.Available>(UpdateChecker.decide(info, 400, sdkInt = 31, skipped = 0))
    }

    @Test fun mandatoryIgnoresSkip() {
        val info = VersionInfoSample(500, minSupported = 450)
        val r = UpdateChecker.decide(info, 400, sdkInt = 31, skipped = 500)
        assertIs<CheckResult.Available>(r)
        assertTrue(r.mandatory)
    }

    @Test fun betaTakesNewestReleaseWithVersionJson() = runTest {
        val releases = """[
          {"draft":true,"prerelease":true,"assets":[{"name":"version.json","browser_download_url":"https://x/draft.json"}]},
          {"draft":false,"prerelease":true,"assets":[{"name":"a.apk","browser_download_url":"https://x/a.apk"},
                                                    {"name":"version.json","browser_download_url":"https://x/beta.json"}]},
          {"draft":false,"prerelease":false,"assets":[{"name":"version.json","browser_download_url":"https://x/stable.json"}]}
        ]"""
        val c = checker { url ->
            when {
                url.startsWith("https://api.github.com/repos/o/r/releases") -> HttpStatusCode.OK to releases
                url == "https://x/beta.json" -> HttpStatusCode.OK to json(410, "0.4.10")
                else -> error("не ожидали запрос $url")
            }
        }
        val r = c.check(UpdateChannel.Beta, 400, 31)
        assertIs<CheckResult.Available>(r)
        assertEquals(410, r.info.versionCode)
    }

    @Suppress("TestFunctionName")
    private fun VersionInfoSample(code: Int, minSdk: Int = 26, minSupported: Int = 0) =
        VersionInfo(code, "x", minSdk, "https://x/a.apk", 1, "ab", minSupportedVersionCode = minSupported)
}
