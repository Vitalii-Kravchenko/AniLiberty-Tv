package com.anilibertytv.box.feature.player

/**
 * Серия «грузится», хотя грузить нечего: данные уже есть, а плеер их не показывает (жалоба с приставки: пауза,
 * «Домой» — кольцо, и ▶ не работает, пока не перемотаешь). Декодер не отдал кадр, а без него Media3 ждёт
 * бесконечно, и ▶ этого не меняет. Перемотка сбрасывает декодер — делаем это сами, а не помогло — создаём
 * плеер заново. После этого ждём: лечить по кругу бесполезно.
 */
internal class StuckWatch {
    enum class Step { None, Seek, Restart }

    private var since = NEVER
    private var tries = 0

    /** [stuck] — стоит, хотя данных хватает. [now] — монотонное время, мс. */
    fun check(stuck: Boolean, now: Long): Step {
        if (!stuck) { since = NEVER; return Step.None }
        if (since == NEVER) { since = now; return Step.None }
        if (tries >= Step.entries.size - 1 || now - since < WAIT_MS) return Step.None
        since = now
        return Step.entries[++tries]
    }

    /** Серия готова или её сменили. */
    fun reset() { since = NEVER; tries = 0 }

    companion object {
        /** Обычный старт с готовыми данными — доли секунды; на слабой приставке — до двух. */
        const val WAIT_MS = 3_000L
        private const val NEVER = -1L

        /** Данных хватает: запас больше, чем нужен для старта на этой скорости, или загружено до конца. */
        fun enough(positionMs: Long, bufferedMs: Long, durationMs: Long, speed: Float): Boolean =
            bufferedMs - positionMs >= START_MS * speed.coerceAtLeast(1f) || (durationMs > 0 && bufferedMs >= durationMs - 500)

        /** После остановки плеер ждёт 5 с запаса; ещё секунда — чтобы не вмешаться на границе. */
        private const val START_MS = 6_000L
    }
}
