package com.anilibertytv.box.core.designsystem

import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer

/**
 * Фокус элемента на ТВ (PLAN §3.2, §3.5): увеличение и белая рамка 3 dp.
 * Анимируются только scale и прозрачность рамки в фазе рисования — без перерасчёта раскладки.
 * При удержании стрелки (быстрая прокрутка) фокус перескакивает без анимации.
 * [interaction] — источник нажатий: при OK элемент «вдавливается» до 0.96.
 */
fun Modifier.tvFocus(
    scale: Float,
    shape: Shape,
    ring: Boolean = true,
    interaction: MutableInteractionSource? = null,
): Modifier = composed {
    var focused by remember { mutableStateOf(false) }
    val hold = LocalDpadHold.current
    val progress = remember { Animatable(0f) }
    val pressed = interaction?.collectIsPressedAsState()?.value == true
    val press = remember { Animatable(1f) }

    LaunchedEffect(focused) {
        val target = if (focused) 1f else 0f
        if (hold?.holding == true) progress.snapTo(target)
        else progress.animateTo(target, tween(Motion.Short, easing = Motion.Standard))
    }
    LaunchedEffect(pressed) {
        if (pressed) press.animateTo(0.96f, tween(50)) else press.animateTo(1f, tween(100))
    }

    this
        .onFocusChanged { focused = it.isFocused || it.hasFocus }
        .graphicsLayer {
            val s = (1f + (scale - 1f) * progress.value) * press.value
            scaleX = s
            scaleY = s
        }
        .then(
            if (!ring) Modifier
            else Modifier.drawWithContent {
                drawContent()
                val a = progress.value
                if (a > 0f) {
                    // рамка поверх краёв картинки: обводка внутрь на свою толщину
                    val w = AppDimens.FocusRing.toPx()
                    val inner: Outline = shape.createOutline(Size(size.width - w, size.height - w), layoutDirection, this)
                    translate(w / 2, w / 2) {
                        drawOutline(inner, Color.White, alpha = a, style = Stroke(width = w))
                    }
                }
            },
        )
}


/**
 * Запрос фокуса после ближайшего кадра. Элементы ленивых списков (LazyColumn/LazyRow) появляются
 * только при размещении, и запрос до первого кадра молча не срабатывает. true — фокус встал.
 */
suspend fun FocusRequester.requestFocusAfterFrame(): Boolean {
    withFrameNanos { }
    return runCatching { requestFocus() }.getOrDefault(false)
}
