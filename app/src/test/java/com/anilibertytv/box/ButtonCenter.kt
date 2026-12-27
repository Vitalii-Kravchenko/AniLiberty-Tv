package com.anilibertytv.box

import android.view.View
import android.view.ViewGroup
import android.view.inspector.WindowInspector
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsNodeInteraction
import com.github.takahirom.roborazzi.captureRoboImage
import com.github.takahirom.roborazzi.captureScreenRoboImage
import kotlin.math.abs
import kotlin.math.max

/**
 * Подпись кнопки стоит посередине по высоте. Кнопка с минимальной высотой кладёт содержимое к верху,
 * если оно ниже, — так текст чипов каталога стоял на 1 dp выше середины, а «Больше фильтров» — на 3 dp.
 * Проверяется на каждом снимке экрана: все кнопки, чипы и строки, которые видны в тестах.
 */
object ButtonCenter {
    /** Выше — это уже карточка с картинкой, а не кнопка. */
    private const val MAX_HEIGHT_DP = 80f

    fun check(where: String) {
        val bad = WindowInspector.getGlobalWindowViews().flatMap(::roots).flatMap(::offCenter)
        if (bad.isNotEmpty()) throw AssertionError("$where: подпись не по центру кнопки\n" + bad.joinToString("\n"))
    }

    private fun roots(v: View): List<RootForTest> =
        (if (v is RootForTest) listOf(v) else emptyList()) +
            (if (v is ViewGroup) (0 until v.childCount).flatMap { roots(v.getChildAt(it)) } else emptyList())

    private fun offCenter(root: RootForTest): List<String> {
        val density = root.density.density
        val out = mutableListOf<String>()
        fun visit(n: SemanticsNode) {
            if (n.config.getOrNull(SemanticsActions.OnClick) != null && n.size.height in 1..(MAX_HEIGHT_DP * density).toInt()) {
                val texts = texts(n)
                if (texts.isNotEmpty()) {
                    // в координатах самой кнопки: увеличение в фокусе не мешает
                    val button = n.layoutInfo.coordinates
                    val spans = texts.map { t ->
                        val c = t.layoutInfo.coordinates
                        val top = button.localPositionOf(c, Offset.Zero).y
                        top to top + c.size.height
                    }
                    val top = spans.minOf { it.first }
                    val bottom = spans.maxOf { it.second }
                    val delta = (top + bottom) / 2 - button.size.height / 2f
                    // округление до пикселя — не сдвиг
                    if (abs(delta) > max(1f, 0.5f * density) + 0.01f) {
                        val label = texts.joinToString(" | ") { t -> t.config.getOrNull(SemanticsProperties.Text).orEmpty().joinToString("") { it.text } }
                        out += "«$label» ${"%.1f".format(delta / density)} dp (кнопка ${"%.1f".format(button.size.height / density)} dp, текст ${"%.1f".format((bottom - top) / density)} dp)"
                    }
                }
            }
            n.children.forEach(::visit)
        }
        visit(root.semanticsOwner.unmergedRootSemanticsNode)
        return out
    }

    private fun texts(n: SemanticsNode): List<SemanticsNode> = n.children.flatMap { c ->
        when {
            c.config.getOrNull(SemanticsActions.OnClick) != null -> emptyList()
            // слово, которому не хватило места (ButtonLine), не нарисовано
            !c.layoutInfo.isPlaced -> emptyList()
            c.config.getOrNull(SemanticsProperties.Text) != null -> listOf(c)
            else -> texts(c)
        }
    }
}

/** Снимок всего экрана с окнами поверх — и заодно [ButtonCenter]. */
fun captureScreen(path: String) {
    ButtonCenter.check(path.substringAfterLast('/').removeSuffix(".png"))
    captureScreenRoboImage(path)
}

/** Снимок одного дерева Compose (без окон поверх) — и заодно [ButtonCenter]. */
fun SemanticsNodeInteraction.captureChecked(path: String) {
    ButtonCenter.check(path.substringAfterLast('/').removeSuffix(".png"))
    captureRoboImage(path)
}
