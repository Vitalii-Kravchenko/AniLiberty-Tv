package com.anilibertytv.shared.ads

/**
 * Модель и разбор VAST (2.0–4.1) — так же, как это делает плеер сайта (рекламный модуль
 * anilibria.top, §7.6): Wrapper и InLine, трекеры, расширения skipTime / isClickable,
 * медиафайлы с шириной. VPAID на ТВ не исполняется (нет JS), поэтому такие файлы не берём.
 */

/** Смещение: секунды или проценты длительности (`skipoffset`, `offset` у progress). */
sealed interface VastOffset {
    data class Seconds(val value: Double) : VastOffset
    data class Percents(val value: Double) : VastOffset

    /** В секундах для ролика длиной [duration]; проценты без длительности — null. */
    fun toSeconds(duration: Double?): Double? = when (this) {
        is Seconds -> value
        is Percents -> if (duration != null && duration > 0) duration * value / 100 else null
    }
}

data class ProgressTracker(val offset: VastOffset, val url: String)

/** Трекеры одного объявления; у обёрток они складываются с вложенными. */
data class VastTrackers(
    val impressions: List<String> = emptyList(),
    val errors: List<String> = emptyList(),
    val tracking: Map<String, List<String>> = emptyMap(),
    val clickTracking: List<String> = emptyList(),
    val progress: List<ProgressTracker> = emptyList(),
    val viewable: List<String> = emptyList(),
    val notViewable: List<String> = emptyList(),
    val undetermined: List<String> = emptyList(),
) {
    operator fun plus(o: VastTrackers): VastTrackers {
        val t = tracking.toMutableMap()
        o.tracking.forEach { (k, v) -> t[k] = t[k].orEmpty() + v }
        return VastTrackers(
            impressions = impressions + o.impressions,
            errors = errors + o.errors,
            tracking = t,
            clickTracking = clickTracking + o.clickTracking,
            progress = progress + o.progress,
            viewable = viewable + o.viewable,
            notViewable = notViewable + o.notViewable,
            undetermined = undetermined + o.undetermined,
        )
    }
}

/** Расширения AniLiberty/сетей: своё время пропуска и запрет перехода по клику. */
data class VastExtensions(val skipOffset: VastOffset? = null, val isClickable: Boolean? = null)

data class MediaFile(val url: String, val mimeType: String, val width: Int?)

sealed interface VastAd {
    val id: String?
    val sequence: Int?
    val extensions: VastExtensions
    val adServingId: String?
    val trackers: VastTrackers

    data class Wrapper(
        override val id: String?,
        override val sequence: Int?,
        val adTagUri: String?,
        override val extensions: VastExtensions,
        override val adServingId: String?,
        val allowsMultipleAds: Boolean,
        val followsAdditionalWrappers: Boolean,
        override val trackers: VastTrackers,
    ) : VastAd

    data class InLine(
        override val id: String?,
        override val sequence: Int?,
        val mediaFiles: List<MediaFile>,
        val durationSec: Double?,
        val skipOffset: VastOffset?,
        val clickThrough: String?,
        override val extensions: VastExtensions,
        override val adServingId: String?,
        val universalAdId: String?,
        override val trackers: VastTrackers,
    ) : VastAd
}

data class VastDocument(val ads: List<VastAd>, val errors: List<String>)

class VastParseException(cause: Throwable? = null) : Exception("Документ VAST не разобран", cause)

object Vast {
    private val Hls = setOf("application/x-mpegurl", "application/vnd.apple.mpegurl", "audio/mpegurl", "video/mpegurl")
    private val ByExtension = mapOf(
        "mp4" to "video/mp4", "m4v" to "video/mp4", "webm" to "video/webm", "ogv" to "video/ogg",
        "mov" to "video/quicktime", "m3u8" to "application/x-mpegurl", "js" to "application/javascript",
    )

    fun isHls(mime: String) = mime.lowercase() in Hls

    /** Тип по расширению файла в ссылке (без `?` и `#`). */
    fun mimeByUrl(url: String): String? {
        val path = url.replace(Regex("[?#][\\s\\S]*$"), "")
        if ('.' !in path) return null
        return ByExtension[path.substringAfterLast('.').lowercase()]
    }

    /** «HH:MM:SS(.mmm)», «MM:SS», «SS» → секунды. */
    fun parseTime(v: String?): Double? {
        val m = Regex("^(?:(?:(\\d+):)?(\\d{1,2}):)?(\\d{1,5})(?:\\.(\\d{1,3}))?$").find(v?.trim() ?: return null) ?: return null
        val (h, mm, ss, ms) = m.destructured
        return 3600.0 * (h.toIntOrNull() ?: 0) + 60.0 * (mm.toIntOrNull() ?: 0) + ss.toInt() +
            (if (ms.isNotEmpty()) ms.padEnd(3, '0').toInt() / 1000.0 else 0.0)
    }

    /** «25%» или время. */
    fun parseOffset(v: String?): VastOffset? {
        val t = v?.trim().orEmpty()
        if (t.isEmpty()) return null
        Regex("^(\\d+(?:\\.\\d+)?)%$").find(t)?.let { return VastOffset.Percents(it.groupValues[1].toDouble()) }
        return parseTime(t)?.let { VastOffset.Seconds(it) }
    }

    /** «1»/«true» → true, «0»/«false» → false, иначе null. */
    fun parseBool(v: String?): Boolean? = when (v?.trim()?.lowercase()) {
        "1", "true" -> true
        "0", "false" -> false
        else -> null
    }

    /** Положительное целое, иначе null. */
    fun parsePositive(v: String?): Int? {
        val t = v?.trim() ?: return null
        if (t.isEmpty() || !t.all { it.isDigit() }) return null
        return t.toIntOrNull()?.takeIf { it > 0 }
    }

    /** Ссылка перехода — только http(s). */
    fun safeUrl(v: String?): String? = v?.trim()?.takeIf { it.startsWith("http://") || it.startsWith("https://") }

    fun parse(xml: String): VastDocument {
        if (xml.isBlank()) return VastDocument(emptyList(), emptyList())
        val root = try { Xml.parse(xml) } catch (e: XmlParseException) { throw VastParseException(e) }
        if (root.localName != "VAST") throw VastParseException()
        return VastDocument(
            ads = root.kids("Ad").mapNotNull(::ad),
            errors = root.kids("Error").mapNotNull { it.text },
        )
    }

    private fun texts(nodes: List<XmlNode>) = nodes.mapNotNull { it.text }

    private fun trackers(e: XmlNode): VastTrackers {
        val tracking = LinkedHashMap<String, List<String>>()
        val progress = mutableListOf<ProgressTracker>()
        e.select("Creatives > Creative > Linear > TrackingEvents > Tracking").forEach { t ->
            val event = t.attr("event") ?: return@forEach
            val url = t.text ?: return@forEach
            if (event == "progress") {
                parseOffset(t.attr("offset"))?.let { progress += ProgressTracker(it, url) }
            } else {
                tracking[event] = tracking[event].orEmpty() + url
            }
        }
        val viewable = e.kids("ViewableImpression")
        return VastTrackers(
            impressions = texts(e.all("Impression")),
            errors = texts(e.all("Error")),
            tracking = tracking,
            clickTracking = texts(e.select("Creatives > Creative > Linear > VideoClicks > ClickTracking")),
            progress = progress,
            viewable = texts(viewable.flatMap { it.kids("Viewable") }),
            notViewable = texts(viewable.flatMap { it.kids("NotViewable") }),
            undetermined = texts(viewable.flatMap { it.kids("ViewUndetermined") }),
        )
    }

    private fun extensions(e: XmlNode): VastExtensions {
        val ext = e.kids("Extensions").flatMap { it.kids("Extension") }
        fun value(type: String) = ext.firstOrNull { it.attr("type") == type }?.text
        return VastExtensions(skipOffset = parseOffset(value("skipTime")), isClickable = parseBool(value("isClickable")))
    }

    private fun universalAdId(e: XmlNode): String? {
        val ids = e.select("Creatives > Creative > UniversalAdId").mapNotNull { u ->
            val v = u.text ?: u.attr("idValue")?.trim()
            val reg = u.attr("idRegistry")?.trim()
            if (v.isNullOrEmpty() || v == "unknown") null else if (!reg.isNullOrEmpty()) "$reg $v" else v
        }
        return ids.takeIf { it.isNotEmpty() }?.joinToString(",")
    }

    private fun media(f: XmlNode): MediaFile? {
        if (f.localName != "MediaFile") return null
        val url = f.text ?: return null
        // VPAID — это JS: на ТВ его негде исполнить
        if (f.attr("apiFramework")?.uppercase() == "VPAID") return null
        val type = f.attr("type")?.trim()?.lowercase()?.ifEmpty { null } ?: mimeByUrl(url) ?: ""
        if (!(type.startsWith("video/") || isHls(type))) return null
        return MediaFile(url, type, parsePositive(f.attr("width")))
    }

    private fun ad(e: XmlNode): VastAd? {
        val id = e.attr("id")?.trim()?.ifEmpty { null }
        val sequence = parsePositive(e.attr("sequence"))
        val w = e.first("Wrapper")
        if (w != null) {
            return VastAd.Wrapper(
                id = id, sequence = sequence,
                adTagUri = w.first("VASTAdTagURI")?.text,
                extensions = extensions(w),
                adServingId = w.first("AdServingId")?.text,
                allowsMultipleAds = parseBool(w.attr("allowMultipleAds")) ?: false,
                followsAdditionalWrappers = parseBool(w.attr("followAdditionalWrappers")) ?: true,
                trackers = trackers(w),
            )
        }
        val inl = e.first("InLine") ?: return null
        val files = inl.select("Creatives > Creative").flatMap { c ->
            c.kids("Linear").flatMap { it.kids("MediaFiles") }.firstOrNull()?.children.orEmpty().mapNotNull(::media)
        }
        return VastAd.InLine(
            id = id, sequence = sequence,
            mediaFiles = files,
            durationSec = parseTime(inl.first("Creatives > Creative > Linear > Duration")?.text)?.takeIf { it > 0 },
            skipOffset = parseOffset(inl.first("Creatives > Creative > Linear")?.attr("skipoffset")),
            clickThrough = safeUrl(inl.first("Creatives > Creative > Linear > VideoClicks > ClickThrough")?.text),
            extensions = extensions(inl),
            adServingId = inl.first("AdServingId")?.text,
            universalAdId = universalAdId(inl),
            trackers = trackers(inl),
        )
    }

    /**
     * Порядок файлов, как на сайте: сначала обычные видео, потом HLS; внутри — самый узкий из
     * тех, что не уже экрана [preferredWidth], затем следующий и т. д. Неподдерживаемые — убираем.
     */
    fun orderMedia(files: List<MediaFile>, canPlay: (String) -> Boolean, preferredWidth: Int): List<MediaFile> {
        val ok = files.filter { canPlay(it.mimeType) }
        return byWidth(ok.filterNot { isHls(it.mimeType) }, preferredWidth) + byWidth(ok.filter { isHls(it.mimeType) }, preferredWidth)
    }

    private fun byWidth(files: List<MediaFile>, target: Int): List<MediaFile> {
        val left = files.toMutableList()
        val out = mutableListOf<MediaFile>()
        while (left.isNotEmpty()) {
            val pick = best(left, target)
            out += pick
            left.remove(pick)
        }
        return out
    }

    private fun best(files: List<MediaFile>, target: Int): MediaFile {
        val sized = files.filter { it.width != null }
        if (target <= 0 || sized.isEmpty()) return files.first()
        val wide = sized.filter { it.width!! >= target }
        return if (wide.isNotEmpty()) wide.minBy { it.width!! } else sized.maxBy { it.width!! }
    }
}
