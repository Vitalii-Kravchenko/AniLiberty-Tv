package com.anilibertytv.box.feature.seasonal

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SeasonPaceTest {
    private val period = 16_666_667L
    private var now = 1_000_000_000L

    /** [seconds] работы: шаг задерживает следующий кадр до [cost] нс, пустой кадр приходит вовремя. Возвращает шагов в секунду. */
    private fun SeasonPace.run(seconds: Int, cost: Long): Float {
        val until = now + seconds * 1_000_000_000L
        val from = now
        var steps = 0
        while (now < until) now += if (due(now)) { steps++; maxOf(period, cost) } else period
        return steps * 1e9f / (now - from)
    }

    @Test fun strongBoxMovesEveryFrame() {
        val p = SeasonPace(period)
        assertEquals(60f, p.run(60, period), 1f)
        assertEquals(1, p.level)
    }

    @Test fun oneSlowMomentChangesNothing() {
        val p = SeasonPace(period)
        p.run(5, period); p.run(1, 60_000_000L); p.run(5, period)
        assertEquals(1, p.level)
    }

    @Test fun slowBoxRests() {
        val p = SeasonPace(period)
        p.run(20, 90_000_000L)
        assertTrue("шаг ${p.level}", p.level >= 2)
        // занято летящим — не больше половины времени
        val steps = p.run(30, 90_000_000L)
        assertTrue("$steps шагов в секунду", steps * .09f <= .55f)
    }

    @Test fun comesBackWhenItIsEasyAgain() {
        val p = SeasonPace(period)
        p.run(20, 90_000_000L)
        p.run(60, period)
        assertEquals(1, p.level)
    }

    @Test fun reducedIsHalf() = assertEquals(30f, SeasonPace(period, 32_000_000L).run(20, period), 1f)

    @Test fun backFromBackground() {
        val p = SeasonPace(period)
        p.run(5, period)
        repeat(300) { now += 5_000_000_000L; assertTrue(p.due(now)); now += period; p.due(now) }
        assertEquals(1, p.level)
    }
}
