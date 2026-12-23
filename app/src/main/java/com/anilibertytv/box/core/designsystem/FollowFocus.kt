package com.anilibertytv.box.core.designsystem

import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusEventModifierNode
import androidx.compose.ui.focus.FocusState
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.node.LayoutAwareModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.requireLayoutCoordinates
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.relocation.BringIntoViewModifierNode
import androidx.compose.ui.relocation.bringIntoView
import androidx.compose.ui.unit.IntSize
import kotlinx.coroutines.launch

/**
 * Содержимое прокручиваемой колонки изменилось само (нашлось обновление, скачалась серия заранее), и строка
 * в фокусе уехала за край: экран едет за ней. Обычно прокрутка смотрит на фокус, только когда он переходит.
 * Ставится сразу после `verticalScroll`.
 */
fun Modifier.followFocus(): Modifier = this then FollowFocusElement

private data object FollowFocusElement : ModifierNodeElement<FollowFocusNode>() {
    override fun create() = FollowFocusNode()

    override fun update(node: FollowFocusNode) = Unit

    override fun InspectorInfo.inspectableProperties() { name = "followFocus" }
}

private class FollowFocusNode : Modifier.Node(), BringIntoViewModifierNode, FocusEventModifierNode, LayoutAwareModifierNode {
    private var focused = false
    private var size = IntSize.Zero

    /** Где строка в фокусе сейчас, в координатах колонки; null — ещё не просила показать себя или ушла. */
    private var row: (() -> Rect?)? = null

    override suspend fun bringIntoView(childCoordinates: LayoutCoordinates, boundsProvider: () -> Rect?) {
        val bounds = {
            if (isAttached && childCoordinates.isAttached) boundsProvider()?.translate(requireLayoutCoordinates().localPositionOf(childCoordinates, Offset.Zero)) else null
        }
        row = bounds
        bringIntoView(bounds)
    }

    override fun onFocusEvent(focusState: FocusState) {
        focused = focusState.hasFocus
        if (!focused) row = null
    }

    override fun onRemeasured(size: IntSize) {
        val was = this.size
        this.size = size
        if (was == IntSize.Zero || was == size || !focused) return
        coroutineScope.launch {
            withFrameNanos { }
            row?.let { bringIntoView(it) }
        }
    }

    override fun onReset() {
        focused = false
        size = IntSize.Zero
        row = null
    }
}
