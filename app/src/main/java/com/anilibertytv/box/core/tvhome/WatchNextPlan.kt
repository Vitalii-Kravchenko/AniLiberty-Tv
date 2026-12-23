package com.anilibertytv.box.core.tvhome

import com.anilibertytv.shared.progress.ContinueItem
import kotlin.math.abs

/**
 * Что должно лежать в ряду «Продолжить просмотр» Google TV (§6.6) и как к этому прийти от того,
 * что там уже есть. Без Android: только данные, чтобы проверять тестами.
 */
object WatchNextPlan {
    /** Сколько наших карточек держим в системном ряду: больше система всё равно не покажет. */
    const val LIMIT = 10

    /** Карточка: один эпизод одного релиза. [next] — следующий после досмотренного (TYPE_NEXT). */
    data class Card(
        val episodeId: String,
        val releaseId: Int,
        val releaseKey: String,
        val title: String,
        val episodeNumber: String,
        val episodeName: String?,
        val image: String?,
        /** Постер 2:3 — для нашего канала (в системном ряду — кадр [image]). */
        val poster: String? = null,
        val positionSec: Int,
        val durationSec: Int,
        val next: Boolean,
        val engagedAtMs: Long,
    )

    /** Карточка, которая уже есть в системе: [browsable] = false — зритель её убрал. */
    data class Existing(
        val programId: Long,
        val episodeId: String,
        val releaseId: Int,
        val positionSec: Int,
        val next: Boolean,
        val engagedAtMs: Long,
        val browsable: Boolean,
    )

    data class Ops(val insert: List<Card>, val update: List<Pair<Long, Card>>, val delete: List<Long>) {
        val isEmpty: Boolean get() = insert.isEmpty() && update.isEmpty() && delete.isEmpty()
    }

    /**
     * Нужные карточки: свежие первыми, не больше [LIMIT]. Релиз, чью карточку убрали, возвращается
     * только после нового просмотра (таймкод новее момента, когда убрали).
     */
    fun desired(items: List<ContinueItem>, hidden: Map<Int, Long>, enabled: Boolean): List<Card> {
        if (!enabled) return emptyList()
        return items.asSequence()
            .filter { c -> hidden[c.releaseId]?.let { at -> c.updatedAtMs > at } ?: true }
            .take(LIMIT)
            .map { c ->
                Card(
                    episodeId = c.episodeId,
                    releaseId = c.releaseId,
                    releaseKey = c.releaseAlias.ifEmpty { c.releaseId.toString() },
                    title = c.releaseName,
                    episodeNumber = c.episodeNumber,
                    episodeName = c.episodeName?.takeIf { it.isNotBlank() },
                    image = c.preview ?: c.poster,
                    poster = c.poster,
                    positionSec = if (c.isNext) 0 else c.positionSec,
                    durationSec = c.durationSec,
                    next = c.isNext,
                    engagedAtMs = c.updatedAtMs,
                )
            }
            .toList()
    }

    /**
     * Ряд, каким он нужен сейчас; [watching] — серия идёт. Плеер пишет место каждые 5 с, а главный экран
     * в это время никто не видит: пока серия идёт, ряд обновляем редко, пауза или выход — сразу.
     */
    data class Row(val cards: List<Card>, val watching: Boolean)

    /** Ряд прежний: те же серии в том же порядке, а место ушло меньше чем на [slackSec]. */
    fun same(old: List<Card>, new: List<Card>, slackSec: Int): Boolean = old.size == new.size &&
        old.zip(new).all { (a, b) -> a.episodeId == b.episodeId && a.next == b.next && abs(a.positionSec - b.positionSec) < slackSec }

    /** Карточки, которые зритель убрал, а с тех пор дальше не смотрел: releaseId → время просмотра. */
    fun removed(existing: List<Existing>, desired: List<Card>): Map<Int, Long> {
        val gone = existing.filterNot { it.browsable }.associateBy { it.episodeId }
        return desired.filter { c -> gone[c.episodeId]?.let { c.engagedAtMs <= it.engagedAtMs } == true }
            .associate { it.releaseId to it.engagedAtMs }
    }

    /**
     * Разница (§10.1: только изменившееся, без полной перезаписи): новые — вставить, изменившиеся —
     * обновить, лишние — удалить. Убранную зрителем карточку обновлять бесполезно (она так и
     * останется скрытой): если её снова нужно показать, удаляем и вставляем заново.
     */
    fun diff(existing: List<Existing>, desired: List<Card>): Ops {
        val byEpisode = existing.groupBy { it.episodeId }
        val insert = mutableListOf<Card>()
        val update = mutableListOf<Pair<Long, Card>>()
        val delete = mutableListOf<Long>()
        val kept = mutableSetOf<Long>()
        desired.forEach { card ->
            val old = byEpisode[card.episodeId].orEmpty()
            val live = old.firstOrNull { it.browsable }
            when {
                live == null -> insert += card
                live.positionSec != card.positionSec || live.next != card.next || live.engagedAtMs != card.engagedAtMs -> {
                    update += live.programId to card
                    kept += live.programId
                }
                else -> kept += live.programId
            }
        }
        existing.forEach { if (it.programId !in kept) delete += it.programId }
        return Ops(insert, update, delete)
    }
}
