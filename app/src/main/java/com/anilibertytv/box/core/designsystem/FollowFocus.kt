package com.anilibertytv.box.core.designsystem

import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusEventModifierNode
import androidx.compose.ui.focus.FocusState
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.node.LayoutAwareModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.requireLayoutCoordinates
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.relocation.BringIntoViewModifierNode
import androidx.compose.ui.relocation.bringIntoView
import androidx.compose.ui.unit.IntSize
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.abs

/**
 * Экран едет за строкой в фокусе и тогда, когда фокус не переходил, а сдвинулась сама строка: нашлось
 * обновление, удалили серию, появилась плашка «Нет соединения». Обычная прокрутка смотрит на фокус, только
 * когда он переходит. И второе: просьба показать строку теряется, если экран в этот миг ещё едет или панель
 * только открылась («Все роли» с выбранной ролью внизу списка), — поэтому, когда всё остановилось, просим ещё раз.
 *
 * Ставится на содержимое прокрутки: сразу после `verticalScroll` или на элемент ленивого списка.
 */
fun Modifier.followFocus(): Modifier = this then FollowFocusElement

private data object FollowFocusElement : ModifierNodeElement<FollowFocusNode>() {
    override fun create() = FollowFocusNode()

    override fun update(node: FollowFocusNode) = Unit

    override fun InspectorInfo.inspectableProperties() { name = "followFocus" }
}

private class FollowFocusNode : Modifier.Node(), BringIntoViewModifierNode, FocusEventModifierNode, LayoutAwareModifierNode {
    private class Row(val coordinates: LayoutCoordinates, val bounds: () -> Rect?)

    private var row: Row? = null
    private var job: Job? = null

    /** Середина строки внутри содержимого: от прокрутки и увеличения карточки в фокусе она не меняется. */
    private var center = Offset.Unspecified

    private fun Row.rect(): Rect? =
        if (isAttached && coordinates.isAttached) bounds()?.translate(requireLayoutCoordinates().localPositionOf(coordinates, Offset.Zero)) else null

    private fun Row.center(): Offset? =
        if (isAttached && coordinates.isAttached) bounds()?.let { requireLayoutCoordinates().localPositionOf(coordinates, it.center) } else null

    override suspend fun bringIntoView(childCoordinates: LayoutCoordinates, boundsProvider: () -> Rect?) {
        val now = Row(childCoordinates, boundsProvider)
        row = now
        center = now.center() ?: Offset.Unspecified
        follow()
        bringIntoView { now.rect() }
    }

    override fun onFocusEvent(focusState: FocusState) {
        if (!focusState.hasFocus) row = null
    }

    override fun onRemeasured(size: IntSize) = moved()

    override fun onPlaced(coordinates: LayoutCoordinates) = moved()

    /** Раскладка изменилась; если строка в фокусе осталась на месте (просто прокрутка) — ничего не делаем. */
    private fun moved() {
        if (row == null || job?.isActive == true) return
        coroutineScope.launch {
            withFrameNanos { }
            val now = row?.center() ?: return@launch
            if (center != Offset.Unspecified && abs(now.y - center.y) <= 1f && abs(now.x - center.x) <= 1f) return@launch
            follow()
        }
    }

    private fun follow() {
        if (job?.isActive == true) return
        job = coroutineScope.launch {
            repeat(TRIES) {
                var last = Float.NaN
                var still = 0
                while (still < STILL_FRAMES) {
                    withFrameNanos { }
                    val r = row ?: return@launch
                    if (!r.coordinates.isAttached) return@launch
                    val y = r.coordinates.positionInRoot().y
                    if (y == last) still++ else still = 0
                    last = y
                }
                val r = row ?: return@launch
                center = r.center() ?: return@launch
                bringIntoView { r.rect() }
            }
        }
    }

    override fun onReset() {
        row = null
        job = null
        center = Offset.Unspecified
    }

    private companion object {
        /** Столько кадров подряд строка на месте — экран остановился. */
        const val STILL_FRAMES = 2
        /** Второй раз — для просьбы, которая пришлась на конец чужой прокрутки. */
        const val TRIES = 2
    }
}
