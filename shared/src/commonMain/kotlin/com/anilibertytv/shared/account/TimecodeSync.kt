package com.anilibertytv.shared.account

import com.anilibertytv.shared.player.PlaybackRules
import com.anilibertytv.shared.progress.LocalTimecode

/**
 * Очередь таймкодов на отправку (PLAN §5.3). Плеер пишет в Room каждые 5 с, а сюда —
 * снимок; на сервер уходит пакет раз в 30 с, на паузе, при выходе и при смене эпизода.
 *
 * Ограничения сервера: до 1000 записей за запрос и до 120 записей в минуту (иначе 429).
 * Повторы одного эпизода в пакете сервер схлопывает до последнего — мы делаем это сами,
 * чтобы не тратить лимит.
 */
object TimecodeQueue {
    const val MAX_BATCH = 1000
    const val PER_MINUTE = 120

    /** Пакет не больше этого: укладываемся в минутный лимит с запасом на плеер. */
    const val SAFE_BATCH = 100

    /** Оставляет последнюю запись каждого эпизода; порядок — по последнему появлению. */
    fun collapse(items: List<TimecodeUpload>): List<TimecodeUpload> {
        val last = LinkedHashMap<String, TimecodeUpload>()
        for (t in items) {
            last.remove(t.episodeId)
            last[t.episodeId] = t
        }
        return last.values.toList()
    }

    /** Делит очередь на пакеты; между пакетами приложение ждёт минуту. */
    fun batches(items: List<TimecodeUpload>): List<List<TimecodeUpload>> =
        collapse(items).chunked(SAFE_BATCH)
}

/**
 * Слияние «новее побеждает» (§3.8, §5.3).
 *
 * Если у записи аккаунта есть дата — сравниваем даты. Списки-кортежи приходят без даты; тогда:
 * просмотренный эпизод не превращается обратно в непросмотренный, а из двух недосмотренных
 * побеждает дальняя позиция. Так прогресс не теряется ни в одну сторону.
 */
object TimecodeMerge {
    /** Локальная запись новее или «полнее», чем в аккаунте. */
    fun localWins(local: LocalTimecode, remote: RemoteTimecode?): Boolean {
        if (remote == null) return true
        val localDone = local.watched || PlaybackRules.isWatched(local.positionSec, local.durationSec)
        remote.updatedAtMs?.let { return local.updatedAtMs > it && differs(local, localDone, remote) }
        return when {
            remote.watched -> false
            localDone -> true
            else -> local.positionSec > remote.positionSec + POSITION_SLACK_SEC
        }
    }

    /** Что отправить в аккаунт после входа: прогресс гостя, который новее аккаунта. */
    fun guestUploads(local: List<LocalTimecode>, remote: Map<String, RemoteTimecode>): List<TimecodeUpload> =
        local.sortedBy { it.updatedAtMs }
            .filter { localWins(it, remote[it.episodeId]) }
            .map { it.toUpload() }

    /**
     * Нужно ли заменить локальную запись присланной из аккаунта.
     * Пока локальное изменение ждёт отправки ([pending]), оно новее — его не трогаем, если только
     * с тех пор не досмотрели дальше на другом устройстве.
     */
    fun remoteWins(local: LocalTimecode?, remote: RemoteTimecode, pending: Boolean): Boolean {
        if (pending) return local != null && wentFurther(local, remote)
        if (local == null) return true
        remote.updatedAtMs?.let { return it >= local.updatedAtMs }
        return local.watched != remote.watched || local.positionSec != remote.positionSec
    }

    /**
     * Телевизор был без интернета, место ждало отправки, а серию досмотрели с телефона. Запас по времени —
     * на расхождение часов приставки с сервером; место ближе прежнего не берём: своё не теряется.
     */
    private fun wentFurther(local: LocalTimecode, remote: RemoteTimecode): Boolean {
        val at = remote.updatedAtMs ?: return false
        if (at <= local.updatedAtMs + CLOCK_SLACK_MS) return false
        if (local.watched || PlaybackRules.isWatched(local.positionSec, local.durationSec)) return false
        return remote.watched || remote.positionSec > local.positionSec + POSITION_SLACK_SEC
    }

    /**
     * Запись аккаунта вместо [old]. Место то же самое — это наша же запись, вернувшаяся с сервера: время
     * у неё — когда её получили, а не когда смотрели. После входа оно было бы одним на весь прогресс
     * гостя, и «Продолжить просмотр» перемешивался, а убранные с главного экрана карточки возвращались.
     */
    fun merged(old: LocalTimecode?, new: LocalTimecode): LocalTimecode {
        if (old == null) return new
        val done = old.watched || PlaybackRules.isWatched(old.positionSec, old.durationSec)
        if (differs(old, done, RemoteTimecode(new.episodeId, new.positionSec, new.watched))) return new
        return new.copy(positionSec = old.positionSec, watched = old.watched, updatedAtMs = old.updatedAtMs)
    }

    private fun differs(local: LocalTimecode, localDone: Boolean, remote: RemoteTimecode): Boolean =
        localDone != remote.watched || kotlin.math.abs(local.positionSec - remote.positionSec) > POSITION_SLACK_SEC

    /** Разница меньше этой — та же точка (сервер сам пропускает частые повторы). */
    private const val POSITION_SLACK_SEC = 5

    /** Запись, прождавшая отправки дольше, могла устареть. */
    const val CLOCK_SLACK_MS = 120_000L
}

fun LocalTimecode.toUpload(): TimecodeUpload = TimecodeUpload(
    episodeId = episodeId,
    time = positionSec,
    watched = watched || PlaybackRules.isWatched(positionSec, durationSec),
)

/**
 * «НОВАЯ СЕРИЯ» и «Вышли новые серии» (§4.3, §4.10): у релиза есть эпизод новее
 * последнего просмотренного, и вышел он после того, как зритель смотрел релиз в последний раз.
 * Второе условие нужно, чтобы давно законченный сериал, брошенный на 3-й серии,
 * не горел «новой серией» вечно.
 */
object NewEpisodes {
    data class LastSeen(val ordinal: Double, val atMs: Long)

    fun hasNew(latestOrdinal: Double?, latestAtMs: Long?, seen: LastSeen?): Boolean {
        if (latestOrdinal == null || seen == null) return false
        if (latestOrdinal <= seen.ordinal) return false
        return latestAtMs == null || latestAtMs > seen.atMs
    }

    /** Последний просмотренный эпизод каждого релиза по записям «релиз, номер, время». */
    fun lastSeen(views: List<Triple<Int, Double, Long>>): Map<Int, LastSeen> {
        val out = HashMap<Int, LastSeen>()
        for ((releaseId, ordinal, at) in views) {
            val cur = out[releaseId]
            out[releaseId] = if (cur == null) LastSeen(ordinal, at)
            else LastSeen(maxOf(cur.ordinal, ordinal), maxOf(cur.atMs, at))
        }
        return out
    }
}
