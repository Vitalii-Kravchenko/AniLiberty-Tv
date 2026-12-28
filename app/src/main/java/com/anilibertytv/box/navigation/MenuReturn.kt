package com.anilibertytv.box.navigation

import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusTargetModifierNode
import androidx.compose.ui.focus.Focusability
import androidx.compose.ui.focus.getFocusedRect
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.node.DelegatingNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.requireLayoutCoordinates
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.getOrNull
import kotlin.math.abs

/**
 * Откуда ушли в боковое меню: → возвращает туда же, на всех экранах одинаково (§4.2).
 *
 * Без этого работает правило Android TV — фокус идёт к ближайшему в сторону стрелки, то есть на то, что
 * оказалось на высоте пункта меню. `focusRestorer` из Compose не подходит: он помнит ребёнка по месту в коде, а у
 * кнопок одного ряда оно одно и то же, и вглубь экрана не заглядывает.
 *
 * Поэтому: перед уходом запоминаем, где на экране элемент в фокусе ([note]), а когда меню открылось — находим
 * его самого ([find]) и по → просим взять фокус ([back]). Экран о меню ничего не знает.
 */
internal class MenuReturn(private val root: () -> SemanticsNode?) {
    internal var node: MenuReturnNode? = null
    private var rect: Rect? = null
    private var place: SemanticsNode? = null

    /** Нажали кнопку, фокус ещё на экране. */
    fun note() {
        rect = node?.focusedRect() ?: return
        place = null
    }

    /** Выбрали пункт меню: у новой страницы своё начало. */
    fun forget() {
        rect = null
        place = null
    }

    /** Меню открылось: ищем элемент сразу, пока страница не сдвинулась. */
    fun find() {
        val r = rect ?: return
        val page = node?.coordinates() ?: return
        if (place != null) return
        val all = root() ?: return
        place = search(all, page, r, prune = true) ?: search(all, page, r, prune = false)
    }

    /** false — возвращаться некуда: страница другая или элемента больше нет. */
    fun back(): Boolean {
        find()
        val p = place ?: return false
        if (!p.layoutInfo.isAttached || p.layoutInfo.isDeactivated) return false
        val request = p.config.getOrNull(SemanticsActions.RequestFocus)?.action ?: return false
        if (!request()) return false
        // у ряда может быть своё правило входа (focusRestorer): первый запрос оно уводит на своего ребёнка,
        // а второй идёт уже изнутри ряда и попадает точно. Фокус уже там — второй ничего не меняет
        return request()
    }

    /** [prune] — не заглядывать туда, где нужной точки нет: на странице сотни элементов. */
    private fun search(all: SemanticsNode, page: LayoutCoordinates, r: Rect, prune: Boolean): SemanticsNode? {
        var best: SemanticsNode? = null
        var score = Float.MAX_VALUE
        val queue = ArrayDeque(listOf(all))
        while (queue.isNotEmpty()) {
            val n = queue.removeLast()
            val at = n.layoutInfo.coordinates
            if (!at.isAttached) continue
            val b = page.localBoundingBoxOf(at, clipBounds = false)
            if (prune && !b.contains(r.center)) continue
            queue.addAll(n.children)
            // карточка в фокусе увеличена, но середина у неё та же
            val off = abs(b.center.x - r.center.x) + abs(b.center.y - r.center.y)
            if (off > NEAR * page.size.height) continue
            val s = off + (abs(b.width - r.width) + abs(b.height - r.height)) / 4
            if (s < score && SemanticsActions.RequestFocus in n.config) { best = n; score = s }
        }
        return best
    }

    private companion object {
        /** Страница за кадр успевает чуть проехать: допуск — доля её высоты. */
        const val NEAR = 0.05f
    }
}

/** На содержимое экрана: знает, где на нём элемент в фокусе. */
internal fun Modifier.menuReturn(state: MenuReturn): Modifier = this then MenuReturnElement(state)

private data class MenuReturnElement(val state: MenuReturn) : ModifierNodeElement<MenuReturnNode>() {
    override fun create() = MenuReturnNode(state)

    override fun update(node: MenuReturnNode) = node.set(state)

    override fun InspectorInfo.inspectableProperties() { name = "menuReturn" }
}

internal class MenuReturnNode(private var state: MenuReturn) : DelegatingNode() {
    private val group = delegate(FocusTargetModifierNode(Focusability.Never))

    fun set(s: MenuReturn) {
        if (state.node === this) state.node = null
        state = s
        s.node = this
    }

    override fun onAttach() { state.node = this }

    override fun onDetach() { if (state.node === this) state.node = null }

    fun focusedRect(): Rect? = group.getFocusedRect()

    fun coordinates(): LayoutCoordinates? = if (isAttached) requireLayoutCoordinates() else null
}
