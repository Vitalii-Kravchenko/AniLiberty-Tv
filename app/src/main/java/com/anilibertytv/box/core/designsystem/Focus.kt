package com.anilibertytv.box.core.designsystem

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.interaction.Interaction
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.FocusState
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.node.CompositionLocalConsumerModifierNode
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.LayoutModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.currentValueOf
import androidx.compose.ui.focus.FocusEventModifierNode
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.unit.Constraints
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.launch

/**
 * Источник событий кнопки, который помнит последнее. Кнопка из tv-material узнаёт о фокусе из
 * потока событий, а обычный источник прошлых не отдаёт: если фокус пришёл в том же кадре, в
 * котором кнопка появилась (Android отдаёт его дальше, когда исчезает «Повторить»), она рисовалась
 * без фокуса, хотя он на ней (проверка по отчётам, 47.9b). Все кнопки, чипы и пункты берут его.
 */
@Composable
fun rememberInteractions(): MutableInteractionSource = remember { LastInteractionSource() }

private class LastInteractionSource : MutableInteractionSource {
    override val interactions = MutableSharedFlow<Interaction>(replay = 1, extraBufferCapacity = 16, onBufferOverflow = BufferOverflow.DROP_OLDEST)

    override suspend fun emit(interaction: Interaction) = interactions.emit(interaction)

    override fun tryEmit(interaction: Interaction): Boolean = interactions.tryEmit(interaction)
}

/**
 * Фокус элемента на ТВ (PLAN §3.2, §3.5): увеличение и белая рамка 3 dp.
 * Анимируются только scale и прозрачность рамки в фазе рисования — без перерасчёта раскладки.
 * При удержании стрелки (быстрая прокрутка) фокус перескакивает без анимации.
 * [interaction] — источник нажатий: при OK элемент «вдавливается» до 0.96.
 *
 * Сделано на Modifier.Node, а не на `composed`: модификатор стоит на каждой карточке, и так
 * у карточки нет своей рекомпозиции, состояний и эффектов — фокус не трогает композицию вовсе,
 * меняются только параметры слоя и рамка (на слабых приставках это заметно при прокрутке).
 */
fun Modifier.tvFocus(
    scale: Float,
    shape: Shape,
    ring: Boolean = true,
    interaction: MutableInteractionSource? = null,
    /** Карточка: сезонное украшение на её кромке, поверх рамки и вместе с увеличением ([CardDecor]). */
    decor: Int? = null,
): Modifier = this then TvFocusElement(scale, shape, ring, interaction, decor)

private data class TvFocusElement(
    val scale: Float,
    val shape: Shape,
    val ring: Boolean,
    val interaction: MutableInteractionSource?,
    val decor: Int?,
) : ModifierNodeElement<TvFocusNode>() {
    override fun create() = TvFocusNode(scale, shape, ring, interaction, decor)

    override fun update(node: TvFocusNode) = node.update(scale, shape, ring, interaction, decor)

    override fun InspectorInfo.inspectableProperties() {
        name = "tvFocus"
        properties["scale"] = scale
        properties["ring"] = ring
    }
}

private class TvFocusNode(
    var scale: Float,
    var shape: Shape,
    var ring: Boolean,
    var interaction: MutableInteractionSource?,
    var decor: Int?,
) : Modifier.Node(), FocusEventModifierNode, LayoutModifierNode, DrawModifierNode, CompositionLocalConsumerModifierNode {

    private var progress = Animatable(0f)
    private var press = Animatable(1f)
    private var focused = false
    private var pressed = false
    private var focusJob: Job? = null
    private var pressJob: Job? = null
    private var interactionJob: Job? = null

    // рамка: контур считаем один раз на размер, а не на каждый кадр
    private var ringOutline: Outline? = null
    private var ringSize = Size.Unspecified
    private var ringShape: Shape? = null
    private var ringStroke: Stroke? = null

    private val layerBlock: GraphicsLayerScope.() -> Unit = {
        val s = currentScale()
        scaleX = s
        scaleY = s
    }

    private fun currentScale(): Float = (1f + (scale - 1f) * progress.value) * press.value

    fun update(scale: Float, shape: Shape, ring: Boolean, interaction: MutableInteractionSource?, decor: Int?) {
        this.scale = scale
        this.decor = decor
        this.shape = shape
        this.ring = ring
        if (this.interaction != interaction) {
            this.interaction = interaction
            if (isAttached) collectPresses()
        }
    }

    override fun onAttach() = collectPresses()

    // ушёл с экрана посреди анимации (или переиспользован ленивым списком для другой карточки):
    // начинаем с чистого состояния, а не с «застрявшего» промежуточного scale
    override fun onDetach() = clear()

    override fun onReset() = clear()

    private fun clear() {
        focused = false
        pressed = false
        progress = Animatable(0f)
        press = Animatable(1f)
    }

    override fun onFocusEvent(focusState: FocusState) {
        val f = focusState.isFocused || focusState.hasFocus
        if (f == focused) return
        focused = f
        val target = if (f) 1f else 0f
        val holding = currentValueOf(LocalDpadHold)?.holding == true
        focusJob?.cancel()
        focusJob = coroutineScope.launch {
            if (holding) progress.snapTo(target) else progress.animateTo(target, tween(Motion.Short, easing = Motion.Standard))
        }
    }

    /** Как collectIsPressedAsState, но без композиции. */
    private fun collectPresses() {
        interactionJob?.cancel()
        val source = interaction ?: return
        interactionJob = coroutineScope.launch {
            val presses = mutableListOf<PressInteraction.Press>()
            source.interactions.collect { i ->
                when (i) {
                    is PressInteraction.Press -> presses += i
                    is PressInteraction.Release -> presses -= i.press
                    is PressInteraction.Cancel -> presses -= i.press
                }
                animatePress(presses.isNotEmpty())
            }
        }
    }

    private fun animatePress(p: Boolean) {
        if (p == pressed) return
        pressed = p
        pressJob?.cancel()
        pressJob = coroutineScope.launch {
            if (p) press.animateTo(0.96f, tween(50)) else press.animateTo(1f, tween(100))
        }
    }

    override fun MeasureScope.measure(measurable: Measurable, constraints: Constraints): MeasureResult {
        val placeable = measurable.measure(constraints)
        return layout(placeable.width, placeable.height) { placeable.placeWithLayer(0, 0, layerBlock = layerBlock) }
    }

    override fun ContentDrawScope.draw() {
        drawContent()
        drawRing()
        decor?.let { seed -> currentValueOf(LocalCardDecor)?.decor?.run { draw(seed) } }
    }

    private fun DrawScope.drawRing() {
        if (!ring) return
        val a = progress.value
        if (a <= 0f) return
        // рамка поверх краёв картинки: обводка внутрь на свою толщину
        val w = AppDimens.FocusRing.toPx()
        if (ringOutline == null || ringSize != size || ringShape != shape) {
            ringOutline = shape.createOutline(Size(size.width - w, size.height - w), layoutDirection, this)
            ringSize = size
            ringShape = shape
        }
        val outline = ringOutline ?: return
        val stroke = ringStroke?.takeIf { it.width == w } ?: Stroke(width = w).also { ringStroke = it }
        // рисование этого узла уже внутри его слоя: рамка увеличивается вместе с карточкой сама
        translate(w / 2, w / 2) {
            drawOutline(outline, Color.White, alpha = a, style = stroke)
        }
    }
}


/**
 * Запрос фокуса после ближайшего кадра. Элементы ленивых списков (LazyColumn/LazyRow) появляются
 * только при размещении, и запрос до первого кадра молча не срабатывает. true — фокус встал.
 */
suspend fun FocusRequester.requestFocusAfterFrame(): Boolean {
    withFrameNanos { }
    return runCatching { requestFocus() }.getOrDefault(false)
}

/**
 * false в первом кадре и true со следующего: тяжёлую часть экрана (сетку постеров) строим кадром
 * позже остального. Экран в это время ещё прозрачный — появление начинается с задержкой
 * ([Motion.ScreenOverlap]) — и вместо одного длинного кадра выходят два коротких.
 * [enabled] = false — сразу true (например, когда фокус возвращается на карточку сетки).
 */
@androidx.compose.runtime.Composable
fun rememberAfterFirstFrame(enabled: Boolean = true): Boolean {
    // remember, а не rememberSaveable: при возврате на вкладку экран строится заново — и снова в два кадра
    val ready = androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(!enabled) }
    if (!ready.value) {
        androidx.compose.runtime.LaunchedEffect(Unit) {
            withFrameNanos { }
            ready.value = true
        }
    }
    return ready.value
}

