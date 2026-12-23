package com.anilibertytv.box.core.designsystem

import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

/**
 * ↑/↓ на крайней строке прокручивают то, на что встать нельзя. Экран едет за фокусом, поэтому полоса
 * памяти над первой строкой «Памяти и кэша», спустившись вниз, больше не возвращалась, а пояснение
 * под последней кнопкой не показывалось совсем. Ставится на прокручиваемую колонку или снаружи неё.
 */
@Composable
fun Modifier.edgeKeys(scroll: ScrollableState): Modifier {
    val focus = LocalFocusManager.current
    val scope = rememberCoroutineScope()
    val step = with(LocalDensity.current) { 220.dp.toPx() }
    return onKeyEvent { e ->
        val down = when (e.key) {
            Key.DirectionDown -> true
            Key.DirectionUp -> false
            else -> return@onKeyEvent false
        }
        if (e.type != KeyEventType.KeyDown) return@onKeyEvent false
        if (focus.moveFocus(if (down) FocusDirection.Down else FocusDirection.Up)) return@onKeyEvent true
        if (if (down) scroll.canScrollForward else scroll.canScrollBackward) scope.launch { scroll.animateScrollBy(if (down) step else -step) }
        true
    }
}
