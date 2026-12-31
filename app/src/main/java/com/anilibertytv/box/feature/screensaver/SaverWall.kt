package com.anilibertytv.box.feature.screensaver

import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Раскладка «Стены постеров»: сколько рядов, какого размера постеры и какие клетки ряда бывают на экране.
 *
 * Одно и то же аниме два раза на экране не показываем (просьба с приставки, 1.0.1-beta). Поэтому у каждого ряда свои
 * аниме, и их не меньше, чем клеток в [cells]: ряд едет по кругу, и постер возвращается, только когда уже ушёл за
 * другой край. Аниме мало — рядов меньше, а постеры крупнее.
 */
internal class SaverWall private constructor(
    val rows: Int,
    val posterW: Float,
    val posterH: Float,
    /** Клетки каждого ряда, которые видны хотя бы краем, пока ряд стоит или едет; 0 — посередине экрана. */
    val cells: List<IntRange>,
) {
    val stride get() = posterW + GAP

    /** Середина ряда от середины экрана. */
    fun rowY(row: Int) = (row - (rows - 1) / 2f) * (posterH + GAP)

    /** Чьё место — клетка [cell] ряда [row] после [moved] переездов, из [count] аниме; null — оставить пустой. */
    fun item(row: Int, cell: Int, moved: Int, count: Int): Int? {
        val own = (count - row + rows - 1) / rows
        // не хватает даже так: лучше пустая клетка, чем второй такой же постер
        if (own == 0 || cell - cells[row].first >= own) return null
        return row + rows * Math.floorMod(cell - moved * dir(row), own)
    }

    companion object {
        const val GAP = 12f
        const val TURN = -10f
        const val ZOOM = 1.2f

        /** Меньше аниме — на стену не хватит: вместо неё «Постеры». */
        const val LEAST = 14

        /** Ряды и высота постера в долях экрана: каждый набор закрывает экран целиком и при наклоне. */
        private val LAYOUTS = listOf(4 to .3f, 3 to .4f, 2 to .6f)

        /** Ряды едут в разные стороны. */
        fun dir(row: Int) = if (row % 2 == 0) 1 else -1

        /** Стена для экрана [w]×[h] (dp) из [count] аниме. */
        fun of(w: Float, h: Float, count: Int): SaverWall {
            val all = LAYOUTS.map { (rows, part) -> make(w, h, rows, h * part) }
            return all.firstOrNull { it.fits(count) } ?: all.last()
        }

        private fun make(w: Float, h: Float, rows: Int, posterH: Float): SaverWall {
            val posterW = posterH / 1.42f
            val stride = posterW + GAP
            val screen = screen(w, h)
            val cells = List(rows) { row ->
                val y = (row - (rows - 1) / 2f) * (posterH + GAP)
                val (from, to) = across(screen, y - posterH / 2, y + posterH / 2) ?: return@List IntRange.EMPTY
                // пока ряд едет, клетка сдвинута в свою сторону на 0…1 постер
                val left = from - posterW / 2 - if (dir(row) > 0) stride else 0f
                val right = to + posterW / 2 + if (dir(row) < 0) stride else 0f
                ceil(left / stride).toInt()..floor(right / stride).toInt()
            }
            return SaverWall(rows, posterW, posterH, cells)
        }

        /** Углы экрана в координатах стены: она повёрнута и увеличена, а для неё повёрнут экран. */
        private fun screen(w: Float, h: Float): List<Pair<Float, Float>> {
            val a = -TURN * PI.toFloat() / 180
            return listOf(-w / 2 to -h / 2, w / 2 to -h / 2, w / 2 to h / 2, -w / 2 to h / 2).map { (x, y) ->
                (x * cos(a) - y * sin(a)) / ZOOM to (x * sin(a) + y * cos(a)) / ZOOM
            }
        }

        /** Какая часть полосы от [top] до [bottom] видна на экране: от и до по горизонтали. */
        private fun across(screen: List<Pair<Float, Float>>, top: Float, bottom: Float): Pair<Float, Float>? {
            var from = Float.MAX_VALUE
            var to = -Float.MAX_VALUE
            fun see(x: Float) { from = min(from, x); to = max(to, x) }
            for (i in screen.indices) {
                val (x0, y0) = screen[i]
                val (x1, y1) = screen[(i + 1) % screen.size]
                if (y0 in top..bottom) see(x0)
                for (edge in floatArrayOf(top, bottom)) if ((y0 - edge) * (y1 - edge) < 0) see(x0 + (x1 - x0) * (edge - y0) / (y1 - y0))
            }
            return if (from > to) null else from to to
        }
    }

    /** Хватит ли [count] аниме, чтобы ни одно не повторилось и не осталось пустых клеток. */
    fun fits(count: Int) = cells.withIndex().all { (row, c) -> (count - row + rows - 1) / rows >= c.count() }
}
