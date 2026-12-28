package com.anilibertytv.box.feature.seasonal

import kotlin.math.max
import kotlin.math.min

/**
 * Как часто двигать летящее (§16). Каждый его шаг — это перерисовка всего экрана, и приставке она может быть не по
 * силам. Успевает — движение идёт с каждым кадром; кадры опаздывают две секунды подряд — реже, и остальному интерфейсу
 * достаётся не меньше половины времени. Стало легко — снова чаще; не вышло — следующая проба позже.
 */
internal class SeasonPace(private val period: Long, private val least: Long = 0L) {
    /** 1 — каждый кадр, 2 — через один и так далее. */
    var level = 1
        private set

    private var before = 0L
    private var drawn = 0L
    private var justDrawn = false
    private var cost = period
    private var frames = 0
    private var steps = 0
    private var late = 0
    private var bad = 0
    private var good = 0
    private var patience = PATIENCE

    /** Зовётся на каждом кадре; true — пора сделать шаг. */
    fun due(now: Long): Boolean {
        if (before == 0L) { before = now; drawn = now; justDrawn = true; return true }
        val gap = now - before
        before = now
        // после перерыва (приложение было не на экране) прежние замеры ни о чём не говорят
        if (gap > PAUSE) { frames = 0; steps = 0; late = 0; drawn = now; justDrawn = true; cost = period; return true }
        if (justDrawn) {
            cost = max(period, gap)
            steps++
            if (gap > period * 3 / 2) late++
        }
        justDrawn = false
        count()
        // запас в четверть кадра: время кадров приходит с дрожанием
        val wait = max(least, if (level == 1) 0L else min(LONGEST, level * cost)) - period / 4
        if (now - drawn < wait) return false
        drawn = now
        justDrawn = true
        return true
    }

    /** Судим по кадрам сразу после шага: пустые приходят вовремя и на самой слабой приставке. */
    private fun count() {
        if (++frames < WINDOW) return
        val hard = late > 0 && late * 3 >= steps
        frames = 0
        steps = 0
        late = 0
        if (hard) {
            good = 0
            if (++bad < 2 || level == SLOWEST) return
            bad = 0
            // пробовали чаще и снова не успели
            if (level < tried) patience = min(patience * 2, PATIENCE * 16)
            level++
            tried = max(tried, level)
        } else {
            bad = 0
            if (level > 1 && ++good >= patience) { good = 0; level-- }
        }
    }

    /** Самое редкое движение, до которого доходило. */
    private var tried = 1

    companion object {
        const val SLOWEST = 3
        const val WINDOW = 60
        /** Столько спокойных окон подряд — и пробуем двигать чаще. */
        const val PATIENCE = 10
        private const val PAUSE = 1_000_000_000L
        private const val LONGEST = 250_000_000L
    }
}
