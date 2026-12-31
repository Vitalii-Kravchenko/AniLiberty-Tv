package com.anilibertytv.box.feature.screensaver

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** «Стена постеров»: ничего не повторяется, сколько бы аниме ни было, и на любом экране. */
class SaverWallTest {
    private val screens = listOf(960f to 540f, 1280f to 540f, 1024f to 540f)

    @Test fun neverRepeats() {
        for ((w, h) in screens) for (count in 1..60) {
            val wall = SaverWall.of(w, h, count)
            for (moved in 0..40) {
                val shown = wall.cells.flatMapIndexed { row, cells -> cells.mapNotNull { wall.item(row, it, moved, count) } }
                assertEquals("$w×$h, $count аниме, переезд $moved", shown.size, shown.toSet().size)
                assertTrue(shown.all { it in 0 until count })
            }
        }
    }

    /** Полного списка с сайта (не меньше 44) хватает на обычную стену, короткого — на крупную, и пустых клеток нет. */
    @Test fun noHoles() {
        for ((w, h) in screens) {
            assertEquals("$w×$h", 4, SaverWall.of(w, h, 44).rows)
            for (count in SaverWall.LEAST..60) assertTrue("$w×$h, $count аниме", SaverWall.of(w, h, count).fits(count))
        }
        assertEquals(3, SaverWall.of(960f, 540f, 24).rows)
        assertEquals(2, SaverWall.of(960f, 540f, SaverWall.LEAST).rows)
    }

    /** Переезд: постер из клетки сдвигается в соседнюю, а не меняется на другой. */
    @Test fun movesByOne() {
        val wall = SaverWall.of(960f, 540f, 50)
        for (row in 0 until wall.rows) for (cell in wall.cells[row]) {
            val next = cell + SaverWall.dir(row)
            if (next in wall.cells[row]) assertEquals(wall.item(row, cell, 3, 50), wall.item(row, next, 4, 50))
        }
    }

    @Test fun blankWhenNothing() = assertNull(SaverWall.of(960f, 540f, 1).let { it.item(1, 0, 0, 1) })
}
