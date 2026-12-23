package com.anilibertytv.shared.player

import com.anilibertytv.shared.model.EpisodeDto
import com.anilibertytv.shared.model.SkipRangeDto

/** Правила плеера из PLAN §5.2, без Android: их проверяют модульные тесты. */
object PlaybackRules {
    /** Меньше этого — смотреть с начала без вопроса. */
    const val RESUME_MIN_SEC = 30

    /** С этой доли длительности эпизод считается просмотренным. */
    const val WATCHED_FRACTION = 0.95

    /** Карточка «Следующий эпизод» появляется за столько секунд до конца, если эндинга нет. */
    const val NEXT_CARD_BEFORE_END_SEC = 20

    /** Отсчёт автоперехода на следующий эпизод. */
    const val NEXT_COUNTDOWN_SEC = 10

    /**
     * Что сделает ⏯: true — пауза. Серия шла и встала на загрузку ([started], [buffering]) — тоже пауза:
     * раньше нажатие терялось, и серия продолжалась сама. Пока она только открывается, нажатие её не остановит.
     */
    fun togglePauses(isPlaying: Boolean, playWhenReady: Boolean, started: Boolean, buffering: Boolean): Boolean =
        isPlaying || (playWhenReady && started && buffering)

    fun isWatched(positionSec: Int, durationSec: Int): Boolean =
        durationSec > 0 && positionSec >= durationSec * WATCHED_FRACTION

    /**
     * Откуда начинать эпизод: [Start.Ask] — показать «Продолжить с 12:31 / Сначала»,
     * [Start.FromBeginning] — сразу с начала (таймкода нет, он маленький или эпизод досмотрен).
     */
    fun start(positionSec: Int?, durationSec: Int, watched: Boolean = false): Start = when {
        positionSec == null || positionSec <= RESUME_MIN_SEC -> Start.FromBeginning
        watched || isWatched(positionSec, durationSec) -> Start.FromBeginning
        else -> Start.Ask(positionSec)
    }

    sealed interface Start {
        data object FromBeginning : Start
        data class Ask(val positionSec: Int) : Start
    }

    enum class Segment { Opening, Ending }

    /** Какой отрезок сейчас идёт (кнопка «Пропустить опенинг/эндинг»), или null. */
    fun segmentAt(positionSec: Double, opening: SkipRangeDto?, ending: SkipRangeDto?): Segment? = when {
        opening.contains(positionSec) -> Segment.Opening
        ending.contains(positionSec) -> Segment.Ending
        else -> null
    }

    /** Куда прыгает «Пропустить»: на конец отрезка. */
    fun skipTarget(segment: Segment, opening: SkipRangeDto?, ending: SkipRangeDto?): Int? = when (segment) {
        Segment.Opening -> opening?.takeIf { it.isValid }?.stop
        Segment.Ending -> ending?.takeIf { it.isValid }?.stop
    }

    private fun SkipRangeDto?.contains(sec: Double): Boolean =
        this != null && isValid && sec >= start!! && sec < stop!!

    /** С какой секунды показывать карточку «Следующий эпизод». */
    fun nextCardFrom(durationSec: Int, ending: SkipRangeDto?): Int {
        val fromEnding = ending?.takeIf { it.isValid }?.start
        return fromEnding ?: (durationSec - NEXT_CARD_BEFORE_END_SEC).coerceAtLeast(0)
    }

    /** Эпизоды по порядку сайта (sort_order, затем номер). */
    fun ordered(episodes: List<EpisodeDto>): List<EpisodeDto> =
        episodes.sortedWith(compareBy<EpisodeDto> { it.sortOrder }.thenBy { it.ordinal })

    fun next(episodes: List<EpisodeDto>, currentId: String): EpisodeDto? {
        val list = ordered(episodes)
        val i = list.indexOfFirst { it.id == currentId }
        return if (i < 0) null else list.getOrNull(i + 1)
    }

    fun previous(episodes: List<EpisodeDto>, currentId: String): EpisodeDto? {
        val list = ordered(episodes)
        val i = list.indexOfFirst { it.id == currentId }
        return if (i <= 0) null else list[i - 1]
    }

    /**
     * Шаг перемотки при удержании ← / → (PLAN §2.2): 10 → 30 → 60 с.
     * [repeats] — сколько шагов уже сделано, не отпуская кнопку; [baseSec] — «Шаг перемотки»
     * из настроек: при удержании шаг не становится меньше него.
     */
    fun seekStepSec(repeats: Int, baseSec: Int = 10): Int = when {
        repeats < 5 -> baseSec
        repeats < 12 -> maxOf(30, baseSec)
        else -> maxOf(60, baseSec)
    }

    /** «1:18», «25:42», «1:02:15». */
    fun clock(totalSec: Long): String {
        val s = totalSec.coerceAtLeast(0)
        val h = s / 3600
        val m = (s % 3600) / 60
        val sec = s % 60
        return if (h > 0) "$h:${m.pad()}:${sec.pad()}" else "$m:${sec.pad()}"
    }

    private fun Long.pad() = toString().padStart(2, '0')
}

/** Качества видео эпизода, от лучшего к худшему; показываем только те, что есть (§5.2). */
enum class Quality(val label: String, val height: Int) {
    P1080("1080p", 1080), P720("720p", 720), P480("480p", 480);

    fun url(e: EpisodeDto): String? = when (this) {
        P1080 -> e.hls1080
        P720 -> e.hls720
        P480 -> e.hls480
    }

    companion object {
        fun available(e: EpisodeDto): List<Quality> = entries.filter { it.url(e) != null }

        /** Ближайшее доступное к желаемому: сначала ниже, потом выше. */
        fun pick(e: EpisodeDto, wanted: Quality): Quality? {
            val list = available(e)
            return list.firstOrNull { it == wanted }
                ?: list.firstOrNull { it.height < wanted.height }
                ?: list.lastOrNull()
        }
    }
}
