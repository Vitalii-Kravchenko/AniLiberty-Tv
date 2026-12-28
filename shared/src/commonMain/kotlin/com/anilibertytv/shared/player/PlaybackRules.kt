package com.anilibertytv.shared.player

import com.anilibertytv.shared.model.EpisodeDto
import com.anilibertytv.shared.model.SkipRangeDto

/** Правила плеера из PLAN §5.2, без Android: их проверяют модульные тесты. */
object PlaybackRules {
    /** Меньше этого — смотреть с начала без вопроса. */
    const val RESUME_MIN_SEC = 30

    /** С этой доли длительности эпизод считается просмотренным. */
    const val WATCHED_FRACTION = 0.95

    /**
     * То же, если эндинг на сайте не отмечен (это 78 % серий): столько проходит до него в среднем. Посчитано по
     * 5 тысячам отмеченных серий: у обычной (18–30 мин) титры начинаются на 93 %, с 95 % почти в половине серий они
     * уже шли полминуты и дольше, а серия ещё числилась непросмотренной. У коротких титры раньше, у фильмов — позже.
     */
    private fun unmarkedFraction(durationSec: Int): Double = when {
        durationSec < 18 * 60 -> 0.90
        durationSec < 60 * 60 -> 0.93
        else -> WATCHED_FRACTION
    }

    /** Карточка «Следующий эпизод» без отсчёта появляется за столько секунд до конца, если эндинга нет. */
    const val NEXT_CARD_BEFORE_END_SEC = 20

    /** После эндинга осталось не больше этого — там анонс следующей серии. Больше — сцена после титров. */
    const val AFTER_ENDING_SEC = 40

    /** Отсчёт автоперехода на следующий эпизод. */
    const val NEXT_COUNTDOWN_SEC = 10

    /**
     * Что сделает ⏯: true — пауза. Серия шла и встала на загрузку ([started], [buffering]) — тоже пауза:
     * раньше нажатие терялось, и серия продолжалась сама. Пока она только открывается, нажатие её не остановит.
     */
    fun togglePauses(isPlaying: Boolean, playWhenReady: Boolean, started: Boolean, buffering: Boolean): Boolean =
        isPlaying || (playWhenReady && started && buffering)

    /**
     * Досмотрено: 95% или пошли последние титры. С одними 95% серия оставалась непросмотренной, если
     * следующая включилась сама: карточка появляется на титрах, а это обычно 91–94%.
     * [ending] null — отметок не знаем (в записи прогресса их нет), пустой — на сайте не отмечен: [unmarkedFraction].
     */
    fun isWatched(positionSec: Int, durationSec: Int, ending: SkipRangeDto? = null): Boolean =
        durationSec > 0 && (positionSec >= durationSec * (if (ending != null && ending.start == null) unmarkedFraction(durationSec) else WATCHED_FRACTION) || lastCredits(durationSec, ending)?.let { positionSec >= it } == true)

    /** Начало эндинга, после которого смотреть уже нечего; null — его нет или дальше ещё сцена. */
    private fun lastCredits(durationSec: Int, ending: SkipRangeDto?): Int? =
        ending?.takeIf { it.isValid && it.start!! >= durationSec / 2 && it.stop!! >= durationSec - AFTER_ENDING_SEC }?.start

    /**
     * Откуда начинать эпизод: [Start.Ask] — показать «Продолжить с 12:31 / Сначала»,
     * [Start.FromBeginning] — сразу с начала (таймкода нет, он маленький или эпизод досмотрен).
     */
    fun start(positionSec: Int?, durationSec: Int, watched: Boolean = false, ending: SkipRangeDto? = null): Start = when {
        positionSec == null || positionSec <= RESUME_MIN_SEC -> Start.FromBeginning
        watched || isWatched(positionSec, durationSec, ending) -> Start.FromBeginning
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

    /**
     * С какой секунды показывать карточку «Следующий эпизод»: на последних титрах, а если их нет или
     * после них ещё сцена — за [beforeEndSec] до конца. С отсчётом это сам отсчёт: он кончается вместе
     * с серией, а не за 10 с до её конца. Титры короче отсчёта — карточка раньше них: отсчёт всегда полный.
     */
    fun nextCardFrom(durationSec: Int, ending: SkipRangeDto?, beforeEndSec: Int = NEXT_CARD_BEFORE_END_SEC): Int =
        minOf(lastCredits(durationSec, ending) ?: durationSec, (durationSec - beforeEndSec).coerceAtLeast(0))

    /** Эпизоды по порядку сайта (sort_order, затем номер), отметки опенинга и эндинга — без опечаток. */
    fun ordered(episodes: List<EpisodeDto>): List<EpisodeDto> =
        episodes.sortedWith(compareBy<EpisodeDto> { it.sortOrder }.thenBy { it.ordinal }).map(::cleaned)

    /**
     * Отметки ставят на сайте руками: у эндинга бывает только начало (титры идут до конца), конец
     * дальше конца серии (80606 с у серии на 1422 с — «Пропустить» уводило туда) или начало за ним.
     */
    fun cleaned(e: EpisodeDto): EpisodeDto {
        val dur = e.duration?.takeIf { it > 0 } ?: return e
        fun SkipRangeDto.inside() = if (start != null && start >= dur) SkipRangeDto() else if (stop != null && stop > dur) copy(stop = dur) else this
        val op = e.opening?.let { if (it.start == null && it.stop in 1..OPENING_MAX_SEC) it.copy(start = 0) else it }?.inside()
        val ed = e.ending?.let { if (!it.isValid && it.start != null && dur - it.start in 1..CREDITS_MAX_SEC) it.copy(stop = dur) else it }?.inside()
        return if (op == e.opening && ed == e.ending) e else e.copy(opening = op, ending = ed)
    }

    /** Опенинг без начала: конец не дальше — значит, он с первой секунды. */
    private const val OPENING_MAX_SEC = 120

    /** Эндинг без конца: до конца серии осталось не больше — титры идут до него. */
    private const val CREDITS_MAX_SEC = 120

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
