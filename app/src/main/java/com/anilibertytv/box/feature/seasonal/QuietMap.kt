package com.anilibertytv.box.feature.seasonal

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.isSpecified
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.text.TextLayoutResult
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/**
 * Где летящему быть тише (§16): у строк текста — вполовину, у тёмных букв на светлой кнопке — почти гаснет.
 *
 * Экраны ничего не размечают: строки берём из дерева доступности Compose — где буквы и какого они цвета. Экран
 * спокоен — пересчитываем редко, а не на каждом кадре. Новая карта проступает плавно.
 */
internal class QuietMap(w: Float, private val h: Float) {
    private val cols = (w / CELL).toInt() + 2
    private val rows = (h / CELL).toInt() + 2
    private val now = FloatArray(cols * rows) { 1f }
    private var goal = FloatArray(cols * rows) { 1f }
    private var next = FloatArray(cols * rows) { 1f }
    private var moving = false
    private val lines = ArrayList<TextLayoutResult>(1)
    private val queue = ArrayDeque<SemanticsNode>()
    private var budget = 0
    private var found = Float.MAX_VALUE

    /** Верх самого верхнего текста или кнопки страницы: украшение приподнимается, чтобы не касаться их. */
    var firstLine = Float.MAX_VALUE
        private set

    /** Начинает новую карту; дальше — [work], пока не вернёт true. [text] — строки, которых в дереве нет: их рисует холст. */
    fun begin(root: SemanticsNode?, text: List<Rect>) {
        next.fill(1f)
        found = Float.MAX_VALUE
        queue.clear()
        if (root != null) queue.addLast(root)
        for (r in text) shade(r, TEXT)
        budget = BUDGET
    }

    /**
     * Кусок работы не дольше [ns]: дерево большого экрана целиком — это пара пропущенных кадров.
     * [left] — правый край бокового меню: его строки украшение сверху не двигают. true — карта готова.
     */
    fun work(origin: Offset, unit: Float, left: Float, ns: Long): Boolean {
        val until = System.nanoTime() + ns
        while (queue.isNotEmpty() && budget-- > 0) {
            visit(queue.removeLast(), origin, unit, left)
            if (System.nanoTime() > until && queue.isNotEmpty()) return false
        }
        queue.clear()
        firstLine = found
        next = goal.also { goal = next }
        moving = true
        return true
    }

    private fun visit(n: SemanticsNode, origin: Offset, unit: Float, left: Float) {
        // экран успел смениться, пока считали
        if (!n.layoutInfo.isAttached || !n.layoutInfo.isPlaced) return
        val b = n.boundsInRoot.toUnits(origin, unit)
        // место узла пустое, а у детей бывает своё — вглубь идём всегда
        queue.addAll(n.children)
        if (b.width <= 0 || b.height <= 0 || b.bottom < 0 || b.top > h) return
        val c = n.config
        val text = SemanticsProperties.Text in c || SemanticsProperties.EditableText in c
        // карточки не в счёт: у них своё украшение на той же кромке
        val button = SemanticsActions.OnClick in c && b.height < BUTTON
        if (b.left >= left && (text || button)) found = min(found, max(0f, b.top))
        if (text) mark(n, b, origin, unit)
    }

    private fun mark(n: SemanticsNode, visible: Rect, origin: Offset, unit: Float) {
        lines.clear()
        val ok = runCatching { n.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(lines) == true }.getOrDefault(false)
        val layout = lines.firstOrNull()
        if (!ok || layout == null) { shade(visible, TEXT); return }
        val color = layout.layoutInput.style.color
        val dark = color.isSpecified && color.luminance() < .2f
        val at = (n.positionInRoot - origin) / unit
        for (i in 0 until layout.lineCount) {
            val r = Rect(at.x + layout.getLineLeft(i) / unit, at.y + layout.getLineTop(i) / unit, at.x + layout.getLineRight(i) / unit, at.y + layout.getLineBottom(i) / unit)
            if (r.width <= 1) continue
            // тёмные буквы — значит, под ними светлая кнопка: её поля и значок тоже
            if (dark) shade(Rect(r.left - PLATE_X, r.top - PLATE_Y, r.right + PLATE_X, r.bottom + PLATE_Y), ON_LIGHT) else shade(r.intersect(visible), TEXT)
        }
    }

    private fun shade(r: Rect, level: Float) {
        if (r.width <= 0 || r.height <= 0) return
        for (j in cell(r.top - REACH, rows)..cell(r.bottom + REACH, rows)) for (i in cell(r.left - REACH, cols)..cell(r.right + REACH, cols)) {
            val x = i * CELL
            val y = j * CELL
            val d = hypot(max(0f, max(r.left - x, x - r.right)), max(0f, max(r.top - y, y - r.bottom)))
            val v = level + (1 - level) * smooth((d - NEAR) / (REACH - NEAR))
            val k = j * cols + i
            if (v < next[k]) next[k] = v
        }
    }

    private fun cell(v: Float, n: Int) = (v / CELL).toInt().coerceIn(0, n - 1)

    /** Приближает карту к новой; зовётся с каждым кадром летящего. */
    fun step(dt: Float) {
        if (!moving) return
        val d = dt / FADE_S
        moving = false
        for (i in now.indices) {
            val left = goal[i] - now[i]
            if (left == 0f) continue
            if (abs(left) <= d) now[i] = goal[i] else { now[i] += if (left > 0) d else -d; moving = true }
        }
    }

    fun at(x: Float, y: Float): Float {
        val u = (x / CELL).coerceIn(0f, cols - 1.001f)
        val v = (y / CELL).coerceIn(0f, rows - 1.001f)
        val i = u.toInt()
        val j = v.toInt()
        val fx = u - i
        val fy = v - j
        val k = j * cols + i
        return (now[k] * (1 - fx) + now[k + 1] * fx) * (1 - fy) + (now[k + cols] * (1 - fx) + now[k + cols + 1] * fx) * fy
    }

    private fun Rect.toUnits(o: Offset, unit: Float) = Rect((left - o.x) / unit, (top - o.y) / unit, (right - o.x) / unit, (bottom - o.y) / unit)

    companion object {
        const val CELL = 16f
        const val TEXT = .5f
        const val ON_LIGHT = .04f
        private const val NEAR = 10f
        private const val REACH = 38f
        private const val FADE_S = .3f
        /** Предохранитель: столько узлов за раз. На самых больших экранах их несколько сотен. */
        private const val BUDGET = 3_000
        private const val BUTTON = 130f
        private const val PLATE_X = 90f
        private const val PLATE_Y = 16f

        fun smooth(v: Float): Float { val c = v.coerceIn(0f, 1f); return c * c * (3 - 2 * c) }
    }
}
