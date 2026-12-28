package com.anilibertytv.shared.prefetch

import com.anilibertytv.shared.storage.StorageMath
import com.anilibertytv.shared.storage.StorageMath.GB

/** «Загружать заранее» (§5.5, макет 35). */
enum class PrefetchMode { Both, Current, Off }

/** Почему «Серии заранее» выключены совсем (макет 37). */
enum class PrefetchBlock {
    /** Вся память меньше 8 ГБ. */
    SmallDevice,
    /** Android считает устройство слабым (isLowRamDevice). */
    LowRam,
    /** Сверх запаса системы не помещается даже одна серия. */
    NoSpace,
}

/** Итог проверки места: выключено, только текущая серия или текущая и следующая. */
sealed interface PrefetchCapacity {
    data class Off(val reason: PrefetchBlock, val need: Long = 0) : PrefetchCapacity
    data object OnlyCurrent : PrefetchCapacity
    data object Full : PrefetchCapacity
}

/** Место на диске под серии (§5.5 п.4). Чистые функции, покрыты тестами. */
object PrefetchSpace {
    const val HALF_GB = GB / 2
    const val AUTO_MAX = 4 * GB
    const val MIN_DEVICE = 8 * GB

    /** Варианты «Места под серии» (макет 36). */
    val CHOICES = listOf(1, 2, 5, 10, 15, 20, 30, 50).map { it * GB }

    /** До первого замера — верхняя граница серии ~24 мин (§5.5 «Сколько весит серия»). */
    fun upper(height: Int): Long = when {
        height >= 1080 -> 1_400_000_000L
        height >= 720 -> 700_000_000L
        else -> 350_000_000L
    }

    /**
     * Размер серии: среднее по уже скачанным на этом устройстве ([measured]: высота → байты). В этом качестве
     * ещё не скачивали — считаем от другого: иначе 720p выходило почти как 1080p. Ничего не скачивали —
     * верхняя граница.
     */
    fun episode(height: Int, measured: Map<Int, Long>): Long {
        val known = measured.filterValues { it > 0 }
        known[height]?.let { return it }
        val (h, bytes) = known.entries.maxByOrNull { it.key } ?: return upper(height)
        return (upper(height).toDouble() * bytes / upper(h)).toLong()
    }

    /** «Доступно для серий» = свободное + уже скачанные серии − запас системы. */
    fun available(total: Long, free: Long, ours: Long): Long = (free + ours - StorageMath.reserve(total)).coerceAtLeast(0)

    /** «Авто» = 25% доступного, вниз до 0,5 ГБ, не больше 4 ГБ. */
    fun auto(available: Long): Long = minOf(AUTO_MAX, (available / 4) / HALF_GB * HALF_GB)

    /** Лимит: выбранный вручную (не больше доступного) или «Авто». */
    fun limit(manual: Long?, available: Long): Long = manual?.coerceAtMost(available) ?: auto(available)

    /** Какие варианты показать: все, что помещаются, и первый неподходящий — серым. */
    fun choices(available: Long): List<Pair<Long, Boolean>> {
        val fit = CHOICES.filter { it <= available }
        val next = CHOICES.firstOrNull { it > available }
        return fit.map { it to true } + listOfNotNull(next?.let { it to false })
    }

    fun capacity(total: Long, lowRam: Boolean, available: Long, limit: Long, perEpisode: Long): PrefetchCapacity = when {
        total in 1 until MIN_DEVICE -> PrefetchCapacity.Off(PrefetchBlock.SmallDevice)
        lowRam -> PrefetchCapacity.Off(PrefetchBlock.LowRam)
        available < perEpisode -> PrefetchCapacity.Off(PrefetchBlock.NoSpace, StorageMath.reserve(total) + perEpisode)
        minOf(limit, available) >= 2 * perEpisode -> PrefetchCapacity.Full
        else -> PrefetchCapacity.OnlyCurrent
    }

    /** Подсказка к лимиту: сколько аниме по 2 серии (или 1 серия) помещается. */
    fun fits(limit: Long, perEpisode: Long): Fit = when {
        perEpisode <= 0 -> Fit.None
        limit >= 2 * perEpisode -> Fit.Anime((limit / (2 * perEpisode)).toInt())
        limit >= perEpisode -> Fit.OneEpisode
        else -> Fit.None
    }

    sealed interface Fit {
        data class Anime(val count: Int) : Fit
        data object OneEpisode : Fit
        data object None : Fit
    }

    /** Скользящее среднее размера серии одного качества. */
    fun average(old: Long?, count: Int, new: Long): Long = if (old == null || count <= 0) new else (old * count + new) / (count + 1)
}

/** Правила очереди и очистки (§5.5 п.1, 2, 5). */
object PrefetchRules {
    /** Первые 5 мин серию только «пробуют» — заранее не качаем. */
    const val START_AFTER_MS = 5 * 60_000L
    /** Меньше 10 мин просмотра аниме и не досмотрел — при выходе всё скачанное удаляется. */
    const val TRY_MS = 10 * 60_000L
    /** Следующая серия — после половины текущей. */
    const val NEXT_FROM = 0.5
    /** Буфер плеера ниже — загрузка ждёт, пока он снова наберётся. */
    const val PAUSE_BELOW_MS = 20_000L
    /** Не включали 3 дня — серии аниме удаляются. */
    const val STALE_MS = 3 * 24 * 60 * 60_000L

    /** Аниме уже смотрят — после возвращения в плеер ждём меньше. */
    const val RETURN_AFTER_MS = 2 * 60_000L

    /**
     * Пора ли качать. [watchedMs] — сколько смотрят с открытия плеера. Аниме уже смотрели раньше — его серии на
     * диске ([hadBefore], как в [onLeave]) или вместе с местом [startMs], с которого продолжили, набралось 5 мин, —
     * хватает двух минут. Раньше после каждого возвращения 5 минут шли заново, и при просмотре с середины
     * следующая серия не успевала загрузиться (жалоба с приставки).
     */
    fun canStart(watchedMs: Long, startMs: Long = 0, hadBefore: Boolean = false) =
        watchedMs >= START_AFTER_MS || (watchedMs >= RETURN_AFTER_MS && (hadBefore || startMs + watchedMs >= START_AFTER_MS))

    fun wantsNext(mode: PrefetchMode, capacity: PrefetchCapacity, currentComplete: Boolean, positionMs: Long, durationMs: Long, hasNext: Boolean): Boolean =
        mode == PrefetchMode.Both && capacity == PrefetchCapacity.Full && hasNext && currentComplete &&
            durationMs > 0 && positionMs >= durationMs * NEXT_FROM

    /** Что оставить, когда человек ушёл из плеера этого аниме. */
    enum class Keep {
        /** Ничего: попробовал и закрыл. */
        Nothing,
        /** Скачанную часть текущей серии и следующую, только если она целая. */
        CurrentAndCompleteNext,
    }

    /**
     * [hadBefore] — серии этого аниме лежали на диске ещё до того, как его включили: значит, его уже
     * смотрели и прошлый раз не бросили. Вчера следующая скачалась, сегодня её открыли на две минуты —
     * это не «попробовал и закрыл», и стирать её нельзя.
     */
    fun onLeave(watchedMs: Long, finishedEpisode: Boolean, hadBefore: Boolean = false): Keep =
        if (watchedMs < TRY_MS && !finishedEpisode && !hadBefore) Keep.Nothing else Keep.CurrentAndCompleteNext

    fun stale(lastWatchedMs: Long, now: Long) = now - lastWatchedMs > STALE_MS

    /**
     * Кого удалять, когда не хватает [need] байт: аниме, которое смотрели давнее всего
     * (LRU по аниме, не по сериям). Аниме, которое сейчас играет, не трогаем.
     */
    fun evict(items: List<Item>, playing: Int?, need: Long): List<Int> {
        var freed = 0L
        val out = ArrayList<Int>()
        for (i in items.filter { it.releaseId != playing }.sortedBy { it.lastWatchedMs }) {
            if (freed >= need) break
            out += i.releaseId
            freed += i.bytes
        }
        return out
    }

    data class Item(val releaseId: Int, val lastWatchedMs: Long, val bytes: Long)

    /**
     * Какие сегменты качать: от того, где идёт просмотр, до конца, кроме опенинга и эндинга,
     * если их пропускают автоматически (их сегменты придут из сети, если всё-таки отмотать).
     */
    fun wanted(segments: List<HlsSegment>, fromMs: Long, skip: List<LongRange>): List<Int> =
        segments.indices.filter { i ->
            val s = segments[i]
            s.startMs + s.durationMs > fromMs && skip.none { r -> s.startMs >= r.first && s.startMs + s.durationMs <= r.last }
        }

    /**
     * То же по порядку загрузки. Ближайшие [bufferedAheadMs] плеер уже держит в памяти: начинать с места
     * просмотра — качать их второй раз, и на медленном интернете загрузчик не догонял плеер никогда.
     * Плеер сейчас качает сам ([loading]) — его следующий сегмент тоже его. Остальное — в конце: чтобы
     * серия с этого места была на диске вся.
     */
    fun order(segments: List<HlsSegment>, positionMs: Long, bufferedAheadMs: Long, loading: Boolean, skip: List<LongRange>): List<Int> {
        val edge = positionMs + bufferedAheadMs
        val next = segments.indexOfFirst { it.startMs + EDGE_SLACK_MS >= edge }.let { if (it < 0) segments.size else it }
        val from = if (bufferedAheadMs > 0 && loading) next + 1 else next
        val (ahead, behind) = wanted(segments, positionMs, skip).partition { it >= from }
        return ahead + behind
    }

    /**
     * Интернет сейчас нужен плееру: в буфере меньше [below], а серия ещё не вся. [wants] — плеер играет или хочет
     * играть: серия, вставшая на загрузку, — не пауза, и как раз тут загрузчик мешал бы больше всего.
     *
     * Плеер сам не качает (не [loading]) — интернет свободен, пока в буфере есть [PLAYER_LOADS_BELOW_MS]. На
     * приставке с 1 ГБ буфер ограничен 32 МБ: в тяжёлых сериях он до 25 с не дорастал, и загрузчик ждал вечно.
     */
    fun playerFirst(wants: Boolean, loading: Boolean, positionMs: Long, durationMs: Long, bufferedAheadMs: Long, below: Long = PAUSE_BELOW_MS): Boolean {
        if (!wants && !loading) return false
        val enough = if (loading) below else minOf(below, PLAYER_LOADS_BELOW_MS)
        return bufferedAheadMs < enough && (durationMs <= 0 || positionMs + bufferedAheadMs < durationMs - EDGE_SLACK_MS)
    }

    /** Ниже этого плеер снова качает сам — его настройка буфера (§5.2). */
    const val PLAYER_LOADS_BELOW_MS = 15_000L

    /** Граница буфера плеера и сегмента расходятся на доли секунды. */
    private const val EDGE_SLACK_MS = 1_000L
}

/**
 * Успевает ли интернет ещё и за следующей серией: сегменты должны качаться хотя бы в 1,5 раза
 * быстрее, чем играют. Судим по последним [WINDOW] сегментам, а не по одному: один медленный
 * (сервер задумался) раньше останавливал следующую серию до конца текущей. Не успевает — пауза
 * [PAUSE_MS], потом меряем заново: интернет мог ожить.
 */
class PrefetchSpeed {
    private val last = ArrayDeque<Pair<Long, Long>>()
    private var pausedUntil = Long.MIN_VALUE

    /** Сегмент длиной [durationMs] скачался за [tookMs]; true — с этого момента пауза. */
    fun add(tookMs: Long, durationMs: Long, now: Long): Boolean {
        last.addLast(tookMs to durationMs)
        if (last.size > WINDOW) last.removeFirst()
        if (last.size < MIN || last.sumOf { it.second } * 2 >= last.sumOf { it.first } * 3) return false
        last.clear()
        pausedUntil = now + PAUSE_MS
        return true
    }

    fun enough(now: Long) = now >= pausedUntil

    companion object {
        const val WINDOW = 6
        const val MIN = 3
        const val PAUSE_MS = 60_000L
    }
}

data class HlsSegment(val url: String, val startMs: Long, val durationMs: Long)

/** Плейлист серии (одно качество, VOD): адреса сегментов и их длительность. */
object HlsPlaylist {
    fun parse(text: String, playlistUrl: String): List<HlsSegment> {
        val base = playlistUrl.substringBefore('?').substringBeforeLast('/') + "/"
        val out = ArrayList<HlsSegment>()
        var duration = -1L
        var start = 0L
        for (raw in text.lineSequence()) {
            val line = raw.trim()
            when {
                line.startsWith("#EXTINF:") -> duration = (line.removePrefix("#EXTINF:").substringBefore(',').toDoubleOrNull()?.times(1000))?.toLong() ?: 0L
                line.isEmpty() || line.startsWith("#") -> Unit
                duration >= 0 -> {
                    val url = if (line.startsWith("http://") || line.startsWith("https://")) line else base + line
                    out += HlsSegment(url, start, duration)
                    start += duration
                    duration = -1
                }
            }
        }
        return out
    }

    /**
     * Ключ сегмента в кеше — адрес без параметров: сам сегмент отдаётся редиректом с подписью
     * на ~20 с, её не сохраняем (§5.5).
     */
    fun key(url: String): String = url.substringBefore('?')

    /** Папка серии в одном качестве: «…/ts/10338/11/720/» — общая часть ключей её сегментов. */
    fun folder(url: String): String = key(url).substringBeforeLast('/') + "/"
}
