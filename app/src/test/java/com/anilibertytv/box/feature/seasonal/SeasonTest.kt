package com.anilibertytv.box.feature.seasonal

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.anilibertytv.box.core.datastore.SeasonChoice
import com.anilibertytv.box.core.designsystem.AnimationMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDate

/** Какое оформление в какой день и при каких настройках (§16). */
@RunWith(AndroidJUnit4::class)
class SeasonTest {
    private fun day(m: Int, d: Int, y: Int = 2026) = LocalDate.of(y, m, d)

    @Test fun monthsAndEdges() {
        for ((date, season) in listOf(
            day(12, 1) to Season.Winter, day(12, 14) to Season.Winter, day(12, 15) to Season.NewYear, day(12, 31) to Season.NewYear,
            day(1, 1) to Season.NewYear, day(1, 14) to Season.NewYear, day(1, 15) to Season.Winter, day(2, 28) to Season.Winter, day(2, 29, 2028) to Season.Winter,
            day(3, 1) to Season.Spring, day(5, 31) to Season.Spring, day(6, 1) to Season.Summer, day(8, 31) to Season.Summer,
            day(9, 1) to Season.Autumn, day(11, 30) to Season.Autumn,
        )) assertEquals("$date", season, Season.on(date))
    }

    @Test fun everyDayOfYear() {
        val all = (0L..365).map { Season.on(day(1, 1, 2028).plusDays(it)) }.groupingBy { it }.eachCount()
        assertEquals(mapOf(Season.NewYear to 31, Season.Winter to 60, Season.Spring to 92, Season.Summer to 92, Season.Autumn to 91), all)
    }

    @Test fun switchedOff() {
        for (c in SeasonChoice.entries) for (d in listOf(null, day(7, 1), day(12, 31))) assertNull("$c $d", Season.shown(false, c, d))
    }

    @Test fun calendarNeedsTheClock() {
        assertNull(Season.shown(true, SeasonChoice.Calendar, null))
        assertEquals(Season.NewYear, Season.shown(true, SeasonChoice.Calendar, day(12, 28)))
        assertEquals(Season.Summer, Season.shown(true, SeasonChoice.Calendar, day(7, 1)))
    }

    /** Выбранное вручную не зависит ни от даты, ни от часов; праздничное добавляется только к зиме. */
    @Test fun chosenByHand() {
        for (d in listOf(null, day(1, 1), day(4, 1), day(7, 1), day(10, 1))) {
            assertEquals(Season.Spring, Season.shown(true, SeasonChoice.Spring, d))
            assertEquals(Season.Summer, Season.shown(true, SeasonChoice.Summer, d))
            assertEquals(Season.Autumn, Season.shown(true, SeasonChoice.Autumn, d))
        }
        assertEquals(Season.Winter, Season.shown(true, SeasonChoice.Winter, null))
        assertEquals(Season.Winter, Season.shown(true, SeasonChoice.Winter, day(7, 1)))
        assertEquals(Season.NewYear, Season.shown(true, SeasonChoice.Winter, day(1, 1)))
    }

    @Test fun lessWhenReducedNoneWhenOff() {
        for (s in Season.entries) {
            val full = SeasonAir(s, AnimationMode.Full, 1920f, 1080f).count
            val lite = SeasonAir(s, AnimationMode.Reduced, 1920f, 1080f).count
            assertTrue("$s: $lite из $full", lite in 10..full / 2)
            assertTrue("$s: $full", full <= 130)
            assertEquals(0, SeasonAir(s, AnimationMode.Off, 1920f, 1080f).count)
            // 21:9 — гуще не становится
            val wide = SeasonAir(s, AnimationMode.Full, 2520f, 1080f).count
            assertEquals("$s", full * 2520 / 1920.0, wide.toDouble(), 4.0)
        }
    }

    /** Соседние карточки украшены по-разному и в разных углах, а на слабой приставке хватает шести видов. */
    @Test fun neighboursDiffer() {
        assertEquals((0 until EDGES).toSet(), EDGE_ORDER.toSet())
        for (n in listOf(EDGES, EDGES / 2)) {
            val row = List(n * 6) { EDGE_ORDER[(it + it / n * 2) % n] }
            for ((a, b) in row.zipWithNext()) assertTrue("$n: $a рядом с $b", a % 6 != b % 6)
            // сетки от 4 до 8 столбцов: под карточкой — не такая же
            for (cols in 4..8) for (i in 0 until row.size - cols) if (n == EDGES) assertTrue("$cols столбцов: ${row[i]} над собой", row[i] != row[i + cols])
        }
        for (i in 0 until EDGES - 1) assertTrue("углы: ${EDGE_ORDER[i]}, ${EDGE_ORDER[i + 1]}", Corner(200f, EDGE_ORDER[i]).m != Corner(200f, EDGE_ORDER[i + 1]).m)
    }

}
