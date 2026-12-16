package com.anilibertytv.shared.progress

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
     * Для каждого релиза — самый свежий таймкод: недосмотренный эпизод с прогрессом,
     * а если он досмотрен — следующий эпизод с нуля. Если следующего нет, релиз в ряд не попадает.
     * Самые свежие — первыми.
     */
    fun build(timecodes: List<LocalTimecode>, limit: Int = 20): List<ContinueItem> =
        timecodes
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

    /** Последний таймкод релиза — для кнопки «Продолжить · Э5 12:31» на странице релиза. */
    fun forRelease(timecodes: List<LocalTimecode>, releaseId: Int): ContinueItem? =
        timecodes.filter { it.releaseId == releaseId }.maxByOrNull { it.updatedAtMs }?.let(::fromLatest)
}
