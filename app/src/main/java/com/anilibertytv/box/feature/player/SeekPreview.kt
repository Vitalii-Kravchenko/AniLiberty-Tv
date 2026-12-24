package com.anilibertytv.box.feature.player

import com.anilibertytv.box.core.datastore.SeekPreviewPref
import com.anilibertytv.box.core.designsystem.AnimationMode
import com.anilibertytv.shared.prefetch.HlsSegment
import kotlin.math.abs

/**
 * Кадры при перемотке (§14.1 п.8): когда показывать.
 *
 * «Авто» — только если памяти больше 2 ГБ и анимации «Полные». Кадры достаёт второй, программный
 * декодер рядом с основным: на приставке с 2 ГБ (видно ~1,8–1,9 ГБ) это лишняя нагрузка на память
 * и ядра, а в «Упрощённых» и «Выключенных» анимациях — то же самое на приставке, которая и так
 * не успевает. «Вкл» и «Выкл» — выбор пользователя, без условий.
 */
object SeekPreviewRule {
    /** Больше 2 ГБ: у приставок с 3 ГБ система видит ~2,7–2,9 ГБ, у 2 ГБ — до ~1,95 ГБ. */
    const val MIN_MEM_MB = 2_400L

    fun enabled(pref: SeekPreviewPref, totalMemMb: Long, mode: AnimationMode): Boolean = when (pref) {
        SeekPreviewPref.On -> true
        SeekPreviewPref.Off -> false
        SeekPreviewPref.Auto -> totalMemMb > MIN_MEM_MB && mode == AnimationMode.Full
    }
}

/**
 * Какой кадр готовить следующим. Кадр — это начало сегмента (у AniLiberty ~10 с): там ключевой кадр, и
 * достать его дешевле всего. Чаще, чем раз в сегмент, кадров не бывает.
 */
object SeekPreviewPlan {
    /** Больше на серию заранее не готовим: у фильма кадры идут реже, а точный достаётся по запросу. */
    const val MAX_FRAMES = 240
    private const val MIN_STEP_MS = 8_000L

    /** Готовый кадр дальше этого — уже другая сцена и другое место полосы: лучше без кадра. */
    const val NEAR_MS = 90_000L

    /** Через сколько сегментов брать кадры, когда готовим заранее. */
    fun stride(segments: List<HlsSegment>): Int {
        if (segments.isEmpty()) return 1
        val average = (segments.sumOf { it.durationMs } / segments.size).coerceAtLeast(1)
        return maxOf(1, ceilDiv(segments.size.toLong(), MAX_FRAMES.toLong()), ceilDiv(MIN_STEP_MS, average))
    }

    private fun ceilDiv(a: Long, b: Long) = ((a + b - 1) / b).toInt()

    /** Сегмент, который начинается ближе всего к [ms]. */
    fun at(segments: List<HlsSegment>, ms: Long): Int {
        var i = segments.binarySearchBy(ms) { it.startMs }
        if (i < 0) i = (-i - 2).coerceAtLeast(0)
        val next = segments.getOrNull(i + 1) ?: return i
        return if (next.startMs - ms < ms - segments[i].startMs) i + 1 else i
    }

    /** Ближайший готовый кадр, пока точного нет. */
    fun nearest(segments: List<HlsSegment>, ready: Set<Int>, ms: Long): Int? =
        ready.minByOrNull { abs(segments[it].startMs - ms) }?.takeIf { abs(segments[it].startMs - ms) <= NEAR_MS }

    /**
     * Заранее, пока идёт серия: сначала редко по всей длине, потом всё чаще — и на каждом шаге начиная
     * от места, где смотрят. Вперёд мотают чаще, поэтому сегмент позади считается вдвое дальше.
     */
    fun ahead(segments: List<HlsSegment>, stride: Int, skip: (Int) -> Boolean, atMs: Long): Int? {
        for (level in LEVELS) {
            val step = stride * level
            val i = (segments.indices step step).filterNot(skip).minByOrNull {
                val d = segments[it].startMs - atMs
                if (d >= 0) d else -2 * d
            }
            if (i != null) return i
        }
        return null
    }

    /** Отметка стоит на [ms]: сам кадр, затем соседние — [forward], куда её двигали. */
    fun around(segments: List<HlsSegment>, ms: Long, forward: Boolean): List<Int> {
        val i = at(segments, ms)
        val d = if (forward) 1 else -1
        return listOf(i, i + d, i + 2 * d, i - d).filter { it in segments.indices }
    }

    private val LEVELS = intArrayOf(16, 8, 4, 2, 1)
}
