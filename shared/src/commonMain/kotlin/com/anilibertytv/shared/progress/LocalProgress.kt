package com.anilibertytv.shared.progress

import com.anilibertytv.shared.model.ReleaseDto
import com.anilibertytv.shared.model.EpisodeDto
import com.anilibertytv.shared.player.PlaybackRules

/**
 * Таймкод эпизода на этом устройстве (гость и офлайн-очередь, PLAN §3.8, §5.3).
 * Хранит снимок данных релиза, чтобы ряд «Продолжить просмотр» рисовался без сети.
 */
data class LocalTimecode(
    val episodeId: String,
    val releaseId: Int,
    val releaseAlias: String,
    val releaseName: String,
    val poster: String?,
    val episodeNumber: String,
    val episodeName: String?,
    val preview: String?,
    val positionSec: Int,
    val durationSec: Int,
    val watched: Boolean,
    val updatedAtMs: Long,
    /** Следующий эпизод на момент сохранения (если уже вышел). */
    val nextEpisodeId: String? = null,
    val nextEpisodeNumber: String? = null,
    /** Серию уже досматривали, а сейчас смотрят заново: место — от пересмотра, [watched] — нет. */
    val again: Boolean = false,
)

/** Карточка ряда «Продолжить просмотр». */
data class ContinueItem(
    val releaseId: Int,
    val releaseAlias: String,
    val releaseName: String,
    val poster: String?,
    val episodeId: String,
    val episodeNumber: String,
    val episodeName: String?,
    val preview: String?,
    val positionSec: Int,
    val durationSec: Int,
    /** true — эпизод ещё не начат: это следующий после досмотренного. */
    val isNext: Boolean,
    val updatedAtMs: Long,
) {
    val progress: Float get() = if (durationSec > 0) (positionSec.toFloat() / durationSec).coerceIn(0f, 1f) else 0f
    val remainingSec: Int get() = (durationSec - positionSec).coerceAtLeast(0)
}

object ContinueWatching {
    /**
     * Серию смотрели. «Не просмотрено» из меню эпизода оставляет запись с местом 0: раньше она
     * становилась последней, и «Продолжить» перескакивало на серию, с которой просто сняли отметку.
     */
    private val LocalTimecode.seen: Boolean get() = watched || positionSec > 0

    /**
     * Для каждого релиза — самый свежий таймкод: недосмотренный эпизод с прогрессом,
     * а если он досмотрен — следующий эпизод с нуля. Если следующего нет, релиз в ряд не попадает.
     * Самые свежие — первыми.
     */
    fun build(timecodes: List<LocalTimecode>, limit: Int = 20): List<ContinueItem> =
        timecodes
            .filter { it.seen }
            .groupBy { it.releaseId }
            .mapNotNull { (_, list) -> fromLatest(list.maxBy { it.updatedAtMs }) }
            .sortedByDescending { it.updatedAtMs }
            .take(limit)

    private fun fromLatest(t: LocalTimecode): ContinueItem? {
        val done = t.watched || PlaybackRules.isWatched(t.positionSec, t.durationSec)
        if (!done) {
            return ContinueItem(
                t.releaseId, t.releaseAlias, t.releaseName, t.poster, t.episodeId, t.episodeNumber,
                t.episodeName, t.preview, t.positionSec, t.durationSec, isNext = false, updatedAtMs = t.updatedAtMs,
            )
        }
        val nextId = t.nextEpisodeId ?: return null
        return ContinueItem(
            t.releaseId, t.releaseAlias, t.releaseName, t.poster, nextId, t.nextEpisodeNumber ?: "",
            null, null, 0, 0, isNext = true, updatedAtMs = t.updatedAtMs,
        )
    }

    /**
     * Последний таймкод релиза — для кнопки «Продолжить · Э5 12:31» на странице релиза.
     * [episodes] — серии, какие есть сейчас: см. [withNext].
     */
    fun forRelease(timecodes: List<LocalTimecode>, releaseId: Int, episodes: List<EpisodeDto> = emptyList()): ContinueItem? =
        timecodes.filter { it.releaseId == releaseId && it.seen }.maxByOrNull { it.updatedAtMs }?.let { fromLatest(onCredits(withNext(it, episodes), episodes)) }

    /**
     * Досмотрели последнюю вышедшую серию, а следующая ещё будет: последняя просмотренная. «Смотреть» на странице
     * включало первую серию, будто аниме не начинали. Аниме вышло целиком — null: его смотрят заново с первой.
     */
    fun upToDate(timecodes: List<LocalTimecode>, release: ReleaseDto): EpisodeDto? {
        if (!release.moreEpisodesComing) return null
        val last = timecodes.filter { it.releaseId == release.id && it.seen }.maxByOrNull { it.updatedAtMs } ?: return null
        if (forRelease(timecodes, release.id, release.episodes) != null) return null
        return release.episodes.firstOrNull { it.id == last.episodeId }
    }

    /** Вышли не все серии. Сколько их будет, сайт не знает — судим по тому, выходит ли аниме. */
    private val ReleaseDto.moreEpisodesComing: Boolean
        get() = episodesTotal?.takeIf { it > 0 }?.let { episodes.size < it } ?: (isOngoing || isInProduction)

    /** Остановили на последних титрах (так до 0.8.25 оставалась серия, за которой следующая включилась сама) — досмотрена. */
    private fun onCredits(t: LocalTimecode, episodes: List<EpisodeDto>): LocalTimecode {
        val ending = episodes.firstOrNull { it.id == t.episodeId }?.ending ?: return t
        return if (!t.watched && PlaybackRules.isWatched(t.positionSec, t.durationSec, ending)) t.copy(watched = true) else t
    }

    /**
     * Следующая серия — по списку, какой он сейчас. В записи она такая, какой была при просмотре: досмотрели
     * последнюю вышедшую, через неделю вышла новая — кнопка предлагала смотреть с первой, а в «Продолжить
     * просмотр» аниме не возвращалось. Последнюю вышедшую пересматривали и бросили посередине — вышла новая,
     * и предлагаем её: ту-то уже видели.
     */
    fun withNext(t: LocalTimecode, episodes: List<EpisodeDto>): LocalTimecode {
        val next = PlaybackRules.next(episodes, t.episodeId) ?: return t
        return if (next.id == t.nextEpisodeId) t
        else t.copy(nextEpisodeId = next.id, nextEpisodeNumber = next.number, watched = t.watched || t.again && t.nextEpisodeId == null)
    }

    /** Досмотрено, а следующей серии тогда не было: стоит спросить, не вышла ли она. */
    fun waitsNext(t: LocalTimecode): Boolean =
        t.nextEpisodeId == null && (t.watched || t.again || PlaybackRules.isWatched(t.positionSec, t.durationSec))
}
