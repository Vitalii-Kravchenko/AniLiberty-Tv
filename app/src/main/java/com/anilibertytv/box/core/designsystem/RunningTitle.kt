package com.anilibertytv.box.core.designsystem

import androidx.compose.foundation.MarqueeSpacing
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusEventModifierNode
import androidx.compose.ui.focus.FocusState
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.constrainWidth
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Text
import kotlinx.coroutines.delay

/** Сколько карточка стоит в фокусе, прежде чем длинное название побежит: при листании ничего не мелькает. */
private const val RUN_DELAY_MS = 900L

/** Скорость — от размера шрифта, чтобы читать было одинаково удобно: 16 sp — 50 dp в секунду. */
private const val SPEED = 3.1f

/** Место по краям бегущей строки, где буквы плавно гаснут; сама строка начинается там же, где обычная. */
private val Fade = 8.dp

/** Просвет между концом строки и её повтором. */
private val Gap = 40.dp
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
    val speed = (style.fontSize.value * SPEED).dp
    val density = LocalDensity.current
    val measurer = rememberTextMeasurer(cacheSize = 1)
    LaunchedEffect(title) {
        running.value = false
        delay(RUN_DELAY_MS)
        if (!cut[0]) return@LaunchedEffect
        val path = with(density) { measurer.measure(title, style, maxLines = 1, softWrap = false).size.width.toDp() } + Fade + Gap
        running.value = true
        // прошло [runs] раз — снова обычный вид: в две строки видно больше, чем в остановившейся одной
        delay(START_MS + (path / speed * 1000).toLong() * runs + PAUSE_MS * (runs - 1) + 500L)
        running.value = false
    }
    DisposableEffect(Unit) { onDispose { running.value = false } }
    if (!running.value) return
    Text(
        title, style = style, color = color, maxLines = 1, softWrap = false,
        modifier = Modifier
            // то же название есть у карточки: дважды его читать не нужно
            .clearAndSetSemantics { testTag = RUNNING_TITLE_TAG; stateDescription = title }
            .wider()
            .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
            .drawWithContent {
                drawContent()
                val f = Fade.toPx() / size.width
                drawRect(Brush.horizontalGradient(0f to Color.Transparent, f to Color.Black, 1f - f to Color.Black, 1f to Color.Transparent), blendMode = BlendMode.DstIn)
            }
            .basicMarquee(iterations = runs, repeatDelayMillis = PAUSE_MS, initialDelayMillis = START_MS, spacing = MarqueeSpacing(Gap), velocity = speed)
            .padding(start = Fade),
    )
}

/** Шире отведённого места на [Fade] с обеих сторон, но для соседей — прежнего размера. */
private fun Modifier.wider() = layout { m, c ->
    val f = Fade.roundToPx()
    val p = m.measure(c.copy(minWidth = 0, maxWidth = c.maxWidth + 2 * f))
    layout(c.constrainWidth(p.width - 2 * f), p.height) { p.place(-f, 0) }
}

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
