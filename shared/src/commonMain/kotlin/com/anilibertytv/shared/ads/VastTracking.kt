package com.anilibertytv.shared.ads

import kotlin.math.floor
import kotlin.math.max
import kotlin.math.roundToLong
import kotlin.random.Random

/** Значения для макросов VAST 4 (`[CACHEBUSTING]`, `[ERRORCODE]`…), §7.6. */
data class MacroContext(
    val deviceUa: String? = null,
    val domain: String? = null,
    val pageUrl: String? = null,
    val transactionId: String? = null,
    val playerWidth: Int? = null,
    val playerHeight: Int? = null,
    val mediaMime: String? = null,
    val adCount: Int? = null,
    val podSequence: Int? = null,
    val adServingId: String? = null,
    val universalAdId: String? = null,
    val code: Int? = null,
    val playheadSec: Double = 0.0,
    val assetUri: String? = null,
    /** Время для [TIMESTAMP] (ISO 8601); подставляет платформа. */
    val timestamp: String? = null,
)

/**
 * Подстановка макросов — по тем же правилам, что у плеера сайта. Известные макросы
 * заменяются значением (или «-1», если значения нет), незнакомые остаются как есть
 * (например `[ENCODED_URL]` у одной из сетей).
 */
object VastMacros {
    /** Что мы умеем и чем являемся: ТВ-плеер во весь экран, без VPAID и без перехода по клику. */
    private val Values: Map<String, (MacroContext, Random) -> String?> = mapOf(
        "CACHEBUSTING" to { _, r -> floor(r.nextDouble() * 1e8).toLong().toString().padStart(8, '0') },
        "TIMESTAMP" to { c, _ -> c.timestamp },
        "BREAKPOSITION" to { _, _ -> "1" },
        "PLACEMENTTYPE" to { _, _ -> "1" },
        "ADTYPE" to { _, _ -> "video" },
        "ADCOUNT" to { c, _ -> c.adCount?.toString() },
        "TRANSACTIONID" to { c, _ -> c.transactionId },
        "UNIVERSALADID" to { c, _ -> c.universalAdId },
        "DEVICEUA" to { c, _ -> c.deviceUa },
        "SERVERSIDE" to { _, _ -> "0" },
        "DOMAIN" to { c, _ -> c.domain },
        "PAGEURL" to { c, _ -> c.pageUrl },
        "VASTVERSIONS" to { _, _ -> "2,3,5,6,7,8,11,12,13,14" },
        // VPAID на ТВ не исполняем — не заявляем его
        "APIFRAMEWORKS" to { _, _ -> null },
        "PLAYERCAPABILITIES" to { _, _ -> "skip,autoplay,fullscreen" },
        "MEDIAMIME" to { c, _ -> c.mediaMime },
        // переход по клику на ТВ не предлагаем (как сайт в режиме ТВ)
        "CLICKTYPE" to { _, _ -> "0" },
        "PLAYERSTATE" to { _, _ -> "fullscreen" },
        "PLAYERSIZE" to { c, _ -> if (c.playerWidth != null && c.playerHeight != null) "${c.playerWidth},${c.playerHeight}" else null },
        "ERRORCODE" to { c, _ -> c.code?.toString() },
        "CONTENTPLAYHEAD" to { _, _ -> playhead(0.0) },
        "ADPLAYHEAD" to { c, _ -> playhead(c.playheadSec) },
        "MEDIAPLAYHEAD" to { c, _ -> playhead(c.playheadSec) },
        "ASSETURI" to { c, _ -> c.assetUri?.ifEmpty { null } },
        "PODSEQUENCE" to { c, _ -> c.podSequence?.toString() },
        "ADSERVINGID" to { c, _ -> c.adServingId },
        "LIMITADTRACKING" to { _, _ -> "0" },
    )

    /** Известные, но не поддерживаемые: «-1». */
    private val Unsupported = setOf(
        "BLOCKEDADCATEGORIES", "ADCATEGORIES", "BREAKMAXDURATION", "BREAKMINDURATION", "BREAKMAXADS",
        "BREAKMINADLENGTH", "BREAKMAXADLENGTH", "CLIENTUA", "SERVERUA", "DEVICEIP", "IFA", "IFATYPE", "LATLONG",
        "APPBUNDLE", "EXTENSIONS", "VERIFICATIONVENDORS", "OMIDPARTNER", "CONTENTID", "CONTENTURI",
        "INVENTORYSTATE", "CLICKPOS", "REASON", "REGULATIONS", "GDPRCONSENT",
    )

    /** Макросы, которые сайт подставляет в адрес самого VAST-запроса; остальные известные — «-1». */
    private val Request = setOf(
        "CACHEBUSTING", "TIMESTAMP", "BREAKPOSITION", "PLACEMENTTYPE", "ADTYPE", "TRANSACTIONID", "DEVICEUA",
        "SERVERSIDE", "DOMAIN", "PAGEURL", "VASTVERSIONS", "APIFRAMEWORKS", "PLAYERCAPABILITIES", "PLAYERSTATE",
        "PLAYERSIZE", "CONTENTPLAYHEAD", "LIMITADTRACKING",
    )

    private val Bracket = Regex("\\[([A-Z_]+)]")
    private val Encoded = Regex("%5B([A-Z_]+)%5D", RegexOption.IGNORE_CASE)

    /** Адрес трекера: все известные макросы. */
    fun forTracker(url: String, c: MacroContext, random: Random = Random.Default) = replace(url) { Values[it]?.invoke(c, random) }

    /** Адрес VAST-документа: только «запросные» макросы. */
    fun forRequest(url: String, c: MacroContext, random: Random = Random.Default) =
        replace(url) { if (it in Request) Values[it]?.invoke(c, random) else null }

    private fun replace(url: String, value: (String) -> String?): String {
        val sub: (MatchResult) -> String = { m ->
            val name = m.groupValues[1].uppercase()
            if (name in Values || name in Unsupported) encode(value(name) ?: "-1") else m.value
        }
        return url.replace(Bracket, sub).replace(Encoded, sub)
    }

    /** Как `encodeURIComponent`. */
    fun encode(s: String): String {
        val keep = "-_.!~*'()"
        val sb = StringBuilder()
        for (b in s.encodeToByteArray()) {
            val ch = (b.toInt() and 0xFF)
            val c = ch.toChar()
            if (ch < 128 && (c.isLetterOrDigit() || c in keep)) sb.append(c)
            else sb.append('%').append("0123456789ABCDEF"[ch shr 4]).append("0123456789ABCDEF"[ch and 15])
        }
        return sb.toString()
    }

    /** «HH:MM:SS.mmm». */
    fun playhead(sec: Double): String {
        val total = (max(if (sec.isFinite()) sec else 0.0, 0.0) * 1000).roundToLong()
        val ms = total % 1000
        val s = total / 1000
        fun two(v: Long) = v.toString().padStart(2, '0')
        return "${two(s / 3600)}:${two(s % 3600 / 60)}:${two(s % 60)}.${ms.toString().padStart(3, '0')}"
    }
}

/** Коды ошибок VAST, которые отправляем в `[ERRORCODE]`. */
object VastError {
    const val PARSE = 100
    const val WRAPPER_GENERAL = 300
    const val WRAPPER_TIMEOUT = 301
    const val WRAPPER_LIMIT = 302
    const val NO_ADS = 303
    const val LINEAR_GENERAL = 400
    const val FILE_NOT_FOUND = 401
    const val MEDIA_TIMEOUT = 402
    const val NO_SUPPORTED_MEDIA = 403
    const val MEDIA_DISPLAY = 405
    const val UNDEFINED = 900
}

/**
 * Трекеры одного объявления: impression, события, прогресс, ошибки — каждый не больше одного
 * раза (кроме pause / resume / mute / unmute). [sentErrors] общий на весь показ: адрес ошибки
 * обёртки не уходит дважды, даже если от неё было несколько роликов.
 */
class AdTracker(
    private val trackers: VastTrackers,
    private val fire: (String) -> Unit,
    private val context: () -> MacroContext,
    private val sentOnce: MutableSet<String> = mutableSetOf(),
    private val sentErrors: MutableSet<String>? = null,
) {
    private val repeatable = setOf("mute", "unmute", "pause", "resume", "playerExpand", "playerCollapse", "fullscreen", "exitFullscreen")

    private fun send(urls: List<String>, code: Int? = null) {
        val c = context().let { if (code != null) it.copy(code = code) else it }
        urls.forEach { fire(VastMacros.forTracker(it, c)) }
    }

    private fun once(key: String, urls: List<String>, code: Int? = null) {
        if (sentOnce.add(key)) send(urls, code)
    }

    fun impression() = once("impression", trackers.impressions)

    fun error(code: Int) {
        val urls = sentErrors?.let { set -> trackers.errors.filter { it !in set } } ?: trackers.errors
        if ("error" !in sentOnce) urls.forEach { sentErrors?.add(it) }
        once("error", urls, code)
    }

    fun event(name: String) {
        val urls = trackers.tracking[name].orEmpty()
        if (name in repeatable) send(urls) else once("event:$name", urls)
    }

    fun progress(timeSec: Double, durationSec: Double) {
        trackers.progress.forEachIndexed { i, p ->
            val at = p.offset.toSeconds(durationSec.takeIf { it > 0 }) ?: return@forEachIndexed
            if (timeSec >= at) once("progress:$i", listOf(p.url))
        }
    }

    fun viewability(verdict: Viewability) = once(
        "viewability",
        when (verdict) {
            Viewability.Viewable -> trackers.viewable
            Viewability.NotViewable -> trackers.notViewable
            Viewability.Undetermined -> trackers.undetermined
        },
    )
}

enum class Viewability { Viewable, NotViewable, Undetermined }
