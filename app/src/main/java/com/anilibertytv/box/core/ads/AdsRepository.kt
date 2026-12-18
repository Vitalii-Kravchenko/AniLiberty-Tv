package com.anilibertytv.box.core.ads

import android.content.Context
import android.webkit.WebSettings
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import com.anilibertytv.box.core.account.SessionRepository
import com.anilibertytv.box.core.datastore.appPrefs
import com.anilibertytv.shared.ads.AdAccount
import com.anilibertytv.shared.ads.AdCreativePlayer
import com.anilibertytv.shared.ads.AdRules
import com.anilibertytv.shared.ads.AdSession
import com.anilibertytv.shared.ads.MacroContext
import com.anilibertytv.shared.ads.Vast
import com.anilibertytv.shared.api.AniLibertyApi
import com.anilibertytv.shared.model.AdMarkingDto
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.net.URI
import java.nio.charset.Charset
import java.time.OffsetDateTime
import java.time.format.DateTimeFormatter
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Реклама перед эпизодом (PLAN §7.6) — как на сайте: правило показа, время последнего показа,
 * маркировка (erid, ИНН, рекламодатель) и сеть для VAST и трекеров.
 */
@Singleton
class AdsRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    private val api: AniLibertyApi,
    okHttp: OkHttpClient,
    private val session: SessionRepository,
) {
    // рекламу не кешируем: каждый запрос сети — новый показ. Куки — как `credentials: "include"`
    // у сайта: сети ставят их в первом ответе и ждут обратно в следующих (обёртки, трекеры).
    private val http = okHttp.newBuilder().cache(null).cookieJar(MemoryCookieJar()).build()
    private val lastKey = longPreferencesKey("ad_last_video_at")
    private val noFillKey = longPreferencesKey("ad_no_fill_at")

    private val markMutex = Mutex()
    private var marks: Map<String, AdMarkingDto> = emptyMap()
    private var marksAtMs = 0L

    @Volatile private var deviceUa: String? = null

    /** Флаги рекламы аккаунта (§7.6, меняются в «Настройки → Реклама»); гостю реклама всегда, как на сайте. */
    fun account(): AdAccount = session.session.value.adAccount()

    suspend fun shouldWatch(nowMs: Long = System.currentTimeMillis()): Boolean {
        val last = context.appPrefs.data.first()[lastKey]
        return AdRules.shouldWatch(account(), last, nowMs, context.appPrefs.data.first()[noFillKey])
    }

    /** Водопад кончился без единого ролика (§7.6): время хранится на диске, перезапуск паузу не сбрасывает. */
    suspend fun markNoFill(nowMs: Long = System.currentTimeMillis()) {
        context.appPrefs.edit { it[noFillKey] = nowMs }
    }

    suspend fun markWatched(nowMs: Long = System.currentTimeMillis()) {
        context.appPrefs.edit { it[lastKey] = nowMs }
    }

    /** Маркировка по id объявления; список кешируется на 5 минут, как на сайте. */
    suspend fun markings(): Map<String, AdMarkingDto> = markMutex.withLock {
        val now = System.currentTimeMillis()
        if (marks.isEmpty() || now - marksAtMs > MARKS_TTL_MS) {
            runCatching { api.adMarkings() }.onSuccess { list ->
                marks = list.associateBy { it.id }
                marksAtMs = now
            }
        }
        marks
    }

    /**
     * Новый показ. [createPlayer] — проигрыватель ролика на стороне экрана;
     * [releaseAlias] — для `[PAGEURL]`: страница релиза на сайте.
     */
    suspend fun newSession(
        scope: CoroutineScope,
        releaseAlias: String?,
        screenWidth: Int,
        screenHeight: Int,
        createPlayer: () -> AdCreativePlayer,
    ): AdSession {
        val ua = userAgent()
        val manifest = api.adManifestUrl()
        val base = manifest.substringBefore("/api/")
        val host = runCatching { URI(base).host }.getOrNull()
        return AdSession(
            scope = scope,
            tagUrl = manifest,
            fetch = { url -> fetchText(url, ua, base) },
            fire = { url -> fire(url, ua, base) },
            createPlayer = createPlayer,
            canPlay = ::canPlay,
            preferredWidth = screenWidth,
            macros = MacroContext(
                deviceUa = ua,
                domain = host,
                pageUrl = releaseAlias?.let { "$base/anime/releases/release/$it" } ?: "$base/",
                playerWidth = screenWidth,
                playerHeight = screenHeight,
            ),
            timestamp = { OffsetDateTime.now().format(DateTimeFormatter.ISO_OFFSET_DATE_TIME) },
        )
    }

    /** User-Agent устройства (как у браузера): сетям нужен настоящий, а не наш служебный. */
    private suspend fun userAgent(): String = deviceUa ?: withContext(Dispatchers.IO) {
        (runCatching { WebSettings.getDefaultUserAgent(context) }.getOrNull() ?: System.getProperty("http.agent") ?: "Android")
            .also { deviceUa = it }
    }

    /**
     * Запрос как у плеера сайта (`fetch` со страницы сайта): Origin и Referer сайта, куки.
     * Без них часть сетей отвечает пустым VAST — и реклама «загружается» и сразу пропускается.
     */
    private suspend fun fetchText(url: String, ua: String, site: String): String {
        val req = Request.Builder().url(url)
            .header("User-Agent", ua)
            .header("Accept", "*/*")
            .header("Origin", site)
            .header("Referer", "$site/")
            .build()
        val call = http.newCall(req)
        return suspendCancellableCoroutine { cont ->
            cont.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) = cont.resumeWithException(e)
                override fun onResponse(call: Call, response: Response) {
                    val text = runCatching {
                        response.use { r ->
                            if (!r.isSuccessful) throw IOException("HTTP ${r.code}")
                            decodeXml(r.body.bytes(), r.body.contentType()?.charset())
                        }
                    }
                    text.onSuccess { cont.resume(it) }.onFailure { cont.resumeWithException(it) }
                }
            })
        }
    }

    /** Трекер: запрос «выстрелил и забыл». */
    private fun fire(url: String, ua: String, site: String) {
        val req = runCatching {
            Request.Builder().url(url).header("User-Agent", ua).header("Referer", "$site/").build()
        }.getOrNull() ?: return
        http.newCall(req).enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) = Unit
            override fun onResponse(call: Call, response: Response) = response.close()
        })
    }

    companion object {
        private const val MARKS_TTL_MS = 5 * 60_000L

        /** Текст VAST: кодировка из заголовка, иначе из `<?xml encoding=…?>`, иначе UTF-8 — как у сайта. */
        fun decodeXml(bytes: ByteArray, header: Charset?): String {
            val declared = header ?: Regex("""<\?xml[^>]*encoding=["']([\w-]+)["']""", RegexOption.IGNORE_CASE)
                .find(String(bytes, 0, minOf(bytes.size, 256), Charsets.ISO_8859_1))
                ?.groupValues?.get(1)?.let { runCatching { Charset.forName(it) }.getOrNull() }
            return String(bytes, declared ?: Charsets.UTF_8).removePrefix("\uFEFF")
        }

        /** Что ExoPlayer играет на любой приставке: MP4, WebM, 3GP и HLS. VPAID отброшен парсером. */
        fun canPlay(mime: String): Boolean =
            Vast.isHls(mime) || mime.lowercase() in setOf("video/mp4", "video/webm", "video/3gpp", "video/quicktime")
    }
}

/** Куки рекламных сетей на время работы приложения (в память, на диск не пишем). */
private class MemoryCookieJar : CookieJar {
    private val store = LinkedHashMap<String, Cookie>()

    @Synchronized
    override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
        for (c in cookies) {
            store["${c.domain}|${c.path}|${c.name}"] = c
        }
        if (store.size > MAX) store.keys.take(store.size - MAX).forEach(store::remove)
    }

    @Synchronized
    override fun loadForRequest(url: HttpUrl): List<Cookie> {
        val now = System.currentTimeMillis()
        store.values.removeAll { it.expiresAt < now }
        return store.values.filter { it.matches(url) }
    }

    private companion object {
        const val MAX = 300
    }
}
