package com.anilibertytv.box.update

import com.anilibertytv.box.core.update.ApkDownloader
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.security.MessageDigest

/** Профиль .dm к обновлению: качается рядом с APK, а при любой ошибке просто не используется. */
class ProfileDownloadTest {
    private val dm = ByteArray(2048) { (it % 251).toByte() }
    private val sha = MessageDigest.getInstance("SHA-256").digest(dm).joinToString("") { "%02x".format(it) }

    private fun downloader(dir: File, code: Int = 200) = ApkDownloader(
        OkHttpClient.Builder().addInterceptor { chain ->
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(code).message("x")
                .body(dm.toResponseBody("application/octet-stream".toMediaType())).build()
        }.build(),
        dir,
    )

    @Test fun savesProfileNextToApk() = runBlocking {
        val dir = Files.createTempDirectory("upd").toFile()
        val apk = File(dir, "AniLiberty-812.apk").apply { writeText("apk") }
        val out = downloader(dir).downloadProfile("https://example.test/a.dm", dm.size.toLong(), sha, apk)
        assertEquals(File(dir, "AniLiberty-812.dm"), out)
        assertArrayEquals(dm, out!!.readBytes())
    }

    @Test fun wrongShaOrHttpErrorMeansNoProfile() = runBlocking {
        val dir = Files.createTempDirectory("upd").toFile()
        val apk = File(dir, "AniLiberty-812.apk").apply { writeText("apk") }
        assertNull(downloader(dir).downloadProfile("https://example.test/a.dm", dm.size.toLong(), "00$sha".take(64), apk))
        assertNull(downloader(dir, code = 404).downloadProfile("https://example.test/a.dm", dm.size.toLong(), sha, apk))
        assertNull(downloader(dir).downloadProfile("https://example.test/a.dm", dm.size + 1L, sha, apk))
        assertFalse(File(dir, "AniLiberty-812.dm").exists())
    }
}
