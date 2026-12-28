package com.anilibertytv.box.core.designsystem

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusEventModifierNode
import androidx.compose.ui.focus.FocusState
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.takeOrElse
import androidx.compose.ui.layout.layout
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.tv.material3.LocalContentColor
import androidx.tv.material3.Text
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlin.math.ceil

/** Сколько карточка стоит в фокусе, прежде чем длинное название побежит: при листании ничего не мелькает. */
private const val RUN_DELAY_MS = 900L

/** Скорость — от размера шрифта, чтобы читать было одинаково удобно: 16 sp — 50 dp в секунду. */
private const val SPEED = 3.1f

/** Насколько бегущая строка заходит за края карточки; начинается она там же, где обычная. */
private val Edge = 8.dp

/** Ширина мягкого края, где буквы гаснут, — тоже от размера шрифта: 16 sp — 26 dp. */
private const val FADE = 1.6f

/** Просвет между концом строки и её повтором — в ширинах мягкого края. */
private const val GAP = 1.6f
private const val START_MS = 300
private const val PAUSE_MS = 1_500

const val RUNNING_TITLE_TAG = "runningTitle"

/**
 * Название, которое не влезло (просьба автора): обычно [maxLines] строк с «…», а пока [active] (карточка
 * в фокусе) — через [RUN_DELAY_MS] бежит одной строкой влево. Влезло целиком — стоит на месте.
 * Высота остаётся прежней. [runs] проходов — и снова стоит: на экране, оставленном без
 * внимания, ничего не движется. Двигается только рисование, карточка не пересобирается.
 */
@Composable
fun RunningTitle(
    title: String,
    active: () -> Boolean,
    style: TextStyle,
    modifier: Modifier = Modifier,
    color: Color = Color.Unspecified,
    maxLines: Int = 1,
    runs: Int = 3,
    /** Бежит ли сейчас — тем, кому нужно дождаться конца (слайды главной). */
    running: MutableState<Boolean> = remember { mutableStateOf(false) },
) {
    val cut = remember { booleanArrayOf(false) }
    Box(modifier) {
        Text(
            title, style = style, color = color, maxLines = maxLines, overflow = TextOverflow.Ellipsis,
            onTextLayout = { cut[0] = it.hasVisualOverflow },
            modifier = Modifier.drawWithContent { if (!running.value) drawContent() },
        )
        if (active()) Run(title, cut, running, style, color, runs)
    }
}

@Composable
private fun Run(title: String, cut: BooleanArray, running: MutableState<Boolean>, style: TextStyle, color: Color, runs: Int) {
    val density = LocalDensity.current
    val measurer = rememberTextMeasurer(cacheSize = 1)
    val content = LocalContentColor.current
    var line by remember { mutableStateOf<TextLayoutResult?>(null) }
    val offset = remember { mutableFloatStateOf(0f) }
    val fade = with(density) { style.fontSize.toPx() * FADE }
    LaunchedEffect(title) {
        running.value = false
        // анимации замедлены в Android — строка вместе с ними; быстрее обычного не бежит: её читают
        val slow = (currentCoroutineContext()[MotionDurationScale]?.scaleFactor ?: 1f).coerceAtLeast(1f)
        fun time(ms: Number) = (ms.toFloat() * slow).toLong()
        delay(time(RUN_DELAY_MS))
        if (!cut[0]) return@LaunchedEffect
        val measured = measurer.measure(title, style, maxLines = 1, softWrap = false)
        val path = measured.size.width + fade * GAP
        val perMs = with(density) { (style.fontSize.value * SPEED).dp.toPx() } / 1000f / slow
        offset.floatValue = 0f
        line = measured
        running.value = true
        delay(time(START_MS))
        repeat(runs) { i ->
            if (i > 0) delay(time(PAUSE_MS))
            val from = withFrameNanos { it }
            do {
                offset.floatValue = (withFrameNanos { it } - from) / 1_000_000f * perMs
            } while (offset.floatValue < path)
            // повтор встал ровно на место начала
            offset.floatValue = 0f
        }
        // прошло [runs] раз — снова обычный вид: в две строки видно больше, чем в остановившейся одной
        delay(time(500))
        running.value = false
    }
    DisposableEffect(Unit) { onDispose { running.value = false } }
    val text = line
    if (!running.value || text == null) return
    val ink = color.takeOrElse { style.color.takeOrElse { content } }
    Spacer(
        Modifier
            // то же название есть у карточки: дважды его читать не нужно
            .clearAndSetSemantics { testTag = RUNNING_TITLE_TAG; stateDescription = title }
            .layout { m, c ->
                // шире отведённого места на [Edge] с обеих сторон, но для соседей — прежнего размера
                val e = Edge.roundToPx()
                val p = m.measure(Constraints.fixed(c.maxWidth + 2 * e, text.size.height))
                layout(c.maxWidth, p.height) { p.place(-e, 0) }
            }
            .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
            .drawWithCache {
                // целые пиксели: у края картинки не должно быть полупрозрачной полоски
                val soft = IntSize(ceil(fade).toInt(), ceil(size.height).toInt())
                val path = text.size.width + fade * GAP
                onDrawBehind {
                    val x = Edge.toPx() - offset.floatValue
                    drawText(text, ink, Offset(x, 0f))
                    if (x + path < size.width) drawText(text, ink, Offset(x + path, 0f))
                    // слева край мягкий, только пока там есть уехавшие буквы: стоящее начало видно чётко
                    val gone = minOf(offset.floatValue, path - offset.floatValue, fade).coerceAtLeast(0f)
                    translate(left = gone - fade) { drawImage(SoftLeft, dstSize = soft, blendMode = BlendMode.DstIn) }
                    translate(left = size.width - fade) { drawImage(SoftRight, dstSize = soft, blendMode = BlendMode.DstIn) }
                }
            },
    )
}

/** Плавный переход без заметной границы: в начале и в конце прозрачность меняется медленнее (smoothstep). */
private val SoftLeft by lazy { softRamp(SOFT_PX) { t -> t * t * (3 - 2 * t) } }
private val SoftRight by lazy { softRamp(SOFT_PX) { t -> (1 - t) * (1 - t) * (1 + 2 * t) } }
private const val SOFT_PX = 64

/**
 * Название карточки в фокусе — для ряда, где под постерами названий нет («Похожие» и части франшизы на
 * странице аниме): его показывает заголовок ряда. Карточки сообщают о себе через [focusTitle].
 */
@Stable
class FocusTitleState {
    /** null — фокус не на карточке ряда. */
    var title by mutableStateOf<String?>(null)
        private set
    private var owner: Any? = null

    internal fun show(by: Any, text: String) {
        owner = by
        title = text
    }

    // прежняя карточка может сказать «фокус ушёл» позже, чем новая «фокус пришёл»
    internal fun hide(by: Any) {
        if (owner !== by) return
        owner = null
        title = null
    }
}

@Composable
fun rememberFocusTitle(): FocusTitleState = remember { FocusTitleState() }

fun Modifier.focusTitle(state: FocusTitleState, title: String): Modifier = this then FocusTitleElement(state, title)

private data class FocusTitleElement(val state: FocusTitleState, val title: String) : ModifierNodeElement<FocusTitleNode>() {
    override fun create() = FocusTitleNode(state, title)
    override fun update(node: FocusTitleNode) = node.update(state, title)
    override fun InspectorInfo.inspectableProperties() { name = "focusTitle" }
}

private class FocusTitleNode(private var state: FocusTitleState, private var title: String) : Modifier.Node(), FocusEventModifierNode {
    private var focused = false

    fun update(state: FocusTitleState, title: String) {
        if (this.state !== state) this.state.hide(this)
        this.state = state
        this.title = title
        if (focused) state.show(this, title)
    }

    override fun onFocusEvent(focusState: FocusState) {
        if (focusState.hasFocus == focused) return
        focused = focusState.hasFocus
        if (focused) state.show(this, title) else state.hide(this)
    }

    // карточку убрали вместе с фокусом: её названия в заголовке не остаётся
    override fun onDetach() = clear()
    override fun onReset() = clear()

    private fun clear() {
        focused = false
        state.hide(this)
    }
}
