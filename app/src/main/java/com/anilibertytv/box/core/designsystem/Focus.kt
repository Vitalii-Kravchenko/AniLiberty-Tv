package com.anilibertytv.box.core.designsystem

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.border
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer

/**
 * Фокус элемента на ТВ: увеличение и белая рамка 3 dp (PLAN §3.2, §3.5).
 * Анимируются только scale и рамка — без перерасчёта раскладки.
 */
fun Modifier.tvFocus(scale: Float, shape: Shape, ring: Boolean = true): Modifier = composed {
    var focused by remember { mutableStateOf(false) }
    val s by animateFloatAsState(if (focused) scale else 1f, tween(Motion.Short, easing = Motion.Standard), label = "focusScale")
    this
        .onFocusChanged { focused = it.isFocused || it.hasFocus }
        .graphicsLayer { scaleX = s; scaleY = s }
        .then(if (ring && focused) Modifier.border(AppDimens.FocusRing, Color.White, shape) else Modifier)
}
