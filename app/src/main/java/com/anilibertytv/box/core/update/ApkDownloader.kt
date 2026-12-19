package com.anilibertytv.box.core.update

import android.os.StatFs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import kotlin.coroutines.coroutineContext

/**
 * Загрузка APK с докачкой после обрыва (HTTP Range) в cache/updates.
 * Пишет в «.part» и переименовывает только целый файл.
 */
open class ApkDownloader(private val http: OkHttpClient, private val dir: File) {

    class NoSpaceException : IOException("Недостаточно места для обновления")

    fun target(versionCode: Int) = File(dir, "AniLiberty-$versionCode.apk")

    suspend fun download(url: String, versionCode: Int, size: Long, onProgress: (Long) -> Unit): File =
        withContext(Dispatchers.IO) {
            dir.mkdirs()
            val done = target(versionCode)
            if (done.length() == size) return@withContext done
            // от старых версий оставляем только текущую загрузку
            dir.listFiles()?.filter { !it.name.startsWith("AniLiberty-$versionCode.") }?.forEach { it.delete() }
            ensureSpace(size)

            val part = File(dir, "AniLiberty-$versionCode.apk.part")
            var have = part.length().coerceAtMost(size)
            val req = Request.Builder().url(url).apply { if (have > 0) header("Range", "bytes=$have-") }.build()
            http.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) throw IOException("HTTP ${resp.code}")
                // сервер мог проигнорировать Range — тогда начинаем заново
                if (resp.code != 206) have = 0
                val body = resp.body
                FileOutputStream(part, have > 0).use { out ->
                    body.byteStream().use { input ->
                        val buf = ByteArray(64 * 1024)
                        var last = 0L
                        while (true) {
                            coroutineContext.ensureActive()
                            val n = input.read(buf)
                            if (n < 0) break
                            out.write(buf, 0, n)
                            have += n
                            if (have - last >= 256 * 1024) { onProgress(have); last = have }
                        }
                    }
                }
            }
            onProgress(have)
            if (part.length() != size) throw IOException("Загружено ${part.length()} из $size")
            if (!part.renameTo(done)) throw IOException("Не удалось сохранить файл")
            done
        }

    /** Профиль .dm рядом с APK — установщик передаёт его системе как base.dm. */
    fun profile(apk: File): File = File(apk.path.removeSuffix(".apk") + ".dm")

    /**
     * Профиль для установки — маленький файл, без докачки. Не скачался или не сошёлся SHA-256 —
     * null: обновление ставится и без него (просто компилируется позже, в простое).
     */
    suspend fun downloadProfile(url: String, size: Long, sha256: String, apk: File): File? = withContext(Dispatchers.IO) {
        val out = profile(apk)
        runCatching {
            if (size <= 0 || size > 4L shl 20) return@runCatching null
            val bytes = http.newCall(Request.Builder().url(url).build()).execute().use { resp ->
                if (!resp.isSuccessful) return@runCatching null
                resp.body.bytes()
            }
            val hex = java.security.MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
            if (bytes.size.toLong() != size || !hex.equals(sha256, ignoreCase = true)) return@runCatching null
            out.writeBytes(bytes)
            out
        }.getOrNull() ?: run { out.delete(); null }
    }

    fun clear() {
        dir.listFiles()?.forEach { it.delete() }
    }

    /** Свободно должно быть ≥ 2 размера файла сверх запаса системы (10% памяти, не меньше 2 ГБ; §5.5). */
    private fun ensureSpace(size: Long) {
        if (spareBytes() < size * 2) throw NoSpaceException()
    }

    /** Сколько можно занять, не трогая запас системы. */
    protected open fun spareBytes(): Long {
        val st = StatFs(dir.path)
        val reserve = maxOf(st.totalBytes / 10, 2L shl 30)
        return st.availableBytes - reserve
    }
}
