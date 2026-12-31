package com.anilibertytv.box.core.designsystem

import android.view.KeyEvent as AndroidKeyEvent
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Режим быстрой прокрутки (PLAN §3.5, правило 4).
 * Пока стрелка пульта удерживается (repeatCount > 0):
 * - повторы ограничены ~12 шагами в секунду, чтобы список успевал;
 * - фокус и прокрутка перескакивают без анимации;
 * - новые картинки не грузятся, hero и фон не обновляются.
 * Через 150 мс после отпускания всё «догоняет».
 */
@Stable
class DpadHoldState internal constructor(private val scope: CoroutineScope) {
    /** true, пока кнопка удерживается (и ещё 150 мс после отпускания). */
    var holding by mutableStateOf(false)
        private set

    /** Сколько раз нажимали стрелки: «зритель уже сам ведёт фокус». */
    var moves = 0
        private set

    /** Фокус есть на экране или в меню (не на экране — рамки нет нигде, и пульт молчит). */
    var focused = false

    private var lastStepAt = Long.MIN_VALUE / 2
    private var releaseJob: Job? = null

    /** Возвращает true, если событие нужно поглотить (лишний повтор). */
    fun onKey(keyCode: Int, down: Boolean, repeatCount: Int, eventTime: Long): Boolean {
        if (keyCode !in Directions) return false
        if (!down) {
            releaseJob?.cancel()
            releaseJob = scope.launch {
                delay(CATCH_UP_MS)
                holding = false
            }
            return false
        }
        if (repeatCount == 0) {
            // первое нажатие проходит всегда и сразу
            moves++
            lastStepAt = eventTime
            return false
        }
        releaseJob?.cancel()
        holding = true
        if (eventTime - lastStepAt < MIN_STEP_MS) return true
        lastStepAt = eventTime
        return false
    }

    companion object {
        /** Для модульных тестов. */
        fun forTest(scope: CoroutineScope) = DpadHoldState(scope)

        /**
         * Не чаще ~12 шагов в секунду. Автоповтор Android приходит раз в 50 мс,
         * поэтому на деле проходит каждый второй повтор — 10 шагов в секунду.
         */
        const val MIN_STEP_MS = 83L
        const val CATCH_UP_MS = 150L
        private val Directions = setOf(
            AndroidKeyEvent.KEYCODE_DPAD_LEFT,
            AndroidKeyEvent.KEYCODE_DPAD_RIGHT,
            AndroidKeyEvent.KEYCODE_DPAD_UP,
            AndroidKeyEvent.KEYCODE_DPAD_DOWN,
        )
    }
}

val LocalDpadHold = staticCompositionLocalOf<DpadHoldState?> { null }

@Composable
fun rememberDpadHoldState(): DpadHoldState {
    val scope = rememberCoroutineScope()
    return remember(scope) { DpadHoldState(scope) }
}

/** Ставится на корень экрана: видит стрелки раньше списков и отсекает лишние повторы. */
fun Modifier.dpadHold(state: DpadHoldState): Modifier = onPreviewKeyEvent { e ->
    val native = e.nativeKeyEvent
    when (e.type) {
        KeyEventType.KeyDown -> state.onKey(native.keyCode, true, native.repeatCount, native.eventTime)
        KeyEventType.KeyUp -> state.onKey(native.keyCode, false, 0, native.eventTime)
        else -> false
    }
}

/**
 * Прокрутка ряда с «пивотом» (PLAN §3.5): карточка в фокусе встаёт на одно и то же место —
 * к левому краю безопасной зоны, ряд едет под ней. В начале и в конце ряда список
 * сам не даёт прокрутить дальше края. При удержании кнопки — без анимации.
 */
@Composable
fun PivotRow(pivot: Dp, entry: RowEntry, content: @Composable () -> Unit) {
    val state = entry.state
    val hold = LocalDpadHold.current
    val pivotPx = with(LocalDensity.current) { pivot.toPx() }
    // быстрые → и ←: прежняя карточка ещё не сдвинулась, её просьбу показать себя Compose пропускал,
    // а ряд доезжал до соседней — и карточка в фокусе оставалась наполовину за левым краем
    LaunchedEffect(entry, pivotPx) {
        snapshotFlow { state.isScrollInProgress || hold?.holding == true }.collect { moving ->
            if (moving) return@collect
            val d = entry.offPivot(pivotPx)
            if (d != 0f) launch { state.animateScrollBy(d, tween(Motion.Medium, easing = Motion.Standard)) }
        }
    }
    val spec = remember(hold, pivotPx, state) {
        object : BringIntoViewSpec {
            private val smooth: AnimationSpec<Float> = tween(Motion.Medium, easing = Motion.Standard)

            @Suppress("OVERRIDE_DEPRECATION")
            override val scrollAnimationSpec: AnimationSpec<Float>
                get() = if (hold?.holding == true) snap() else smooth

            // размер элемента без увеличения — свой для каждого вида: в ряду «Сезоны и части» в конце
            // плитка «Вся франшиза» другого размера. С одним общим «самым маленьким» после неё
            // постеры считались по увеличенным границам и ряд снова подёргивался (#27)
            private val plainSize = PlainSize()

            // offset — положение карточки от начала ряда; сдвигаем ряд так, чтобы она встала на пивот.
            // Границы приходят с увеличением карточки в фокусе, и пока оно анимируется, левый край
            // «дышит» на несколько пикселей: ряд подёргивался влево-вправо при входе в него (↑/↓ на
            // прежнюю карточку). Центр при увеличении не двигается — по нему и считаем левый край
            // без увеличения ([PlainSize])
            override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float {
                val plain = plainSize.of(size)
                // положение по раскладке ряда — без увеличения и рамки фокуса (они рисуются поверх
                // и соседей не двигают, а границы для прокрутки приходят уже увеличенными). Элемент
                // узнаём по центру: при увеличении он не смещается. Без состояния ряда — по [plain]
                val left = exactStart(state, offset + size / 2) ?: (offset + (size - plain) / 2)
                val d = left - pivotPx
                return if (kotlin.math.abs(d) < 1f) 0f else d
            }
        }
    }
    CompositionLocalProvider(LocalBringIntoViewSpec provides spec, content = content)
}

/** Верх и высота элемента сетки, в который попадает [center] (от края сетки с отступом). */
internal fun exactCell(state: LazyGridState, center: Float): Pair<Float, Float>? {
    val info = state.layoutInfo
    val before = info.beforeContentPadding
    val hit = info.visibleItemsInfo.firstOrNull {
        val top = it.offset.y + before
        center >= top && center <= top + it.size.height
    } ?: return null
    // высота ряда — по самой высокой карточке в нём (название в две строки): иначе ←/→ на
    // соседнюю карточку с длинным названием подталкивали бы сетку
    val row = info.visibleItemsInfo.filter { it.offset.y == hit.offset.y }.maxOf { it.size.height }
    return (hit.offset.y + before).toFloat() to row.toFloat()
}

/** Левый край элемента ряда, в который попадает [center], по раскладке (от края ряда с отступом). */
internal fun exactStart(state: LazyListState, center: Float): Float? {
    val info = state.layoutInfo
    val before = info.beforeContentPadding
    for (item in info.visibleItemsInfo) {
        val start = (item.offset + before).toFloat()
        if (center >= start && center <= start + item.size) return start
    }
    return null
}

/**
 * Размер элемента без увеличения в фокусе (×[FocusScale.Poster]). Границы для прокрутки приходят
 * уже увеличенными и, пока увеличение анимируется, «дышат». Запоминаем самый маленький размер
 * каждого вида элементов (карточки, кнопки): размер не больше него ×1,08 — это он же, увеличенный.
 */
class PlainSize {
    private val bases = ArrayList<Float>(4)

    fun of(size: Float): Float {
        val limit = FocusScale.Poster + 0.02f
        for (i in bases.indices) {
            val b = bases[i]
            if (size >= b && size <= b * limit) return b
            if (size < b && b <= size * limit) { bases[i] = size; return size }
        }
        if (bases.size >= 8) bases.removeAt(0)
        bases += size
        return size
    }
}

/**
 * Сетка целыми рядами: ряд, вышедший за край (сверху или снизу), встаёт к верху со своим
 * запасом [topPx]. Сверху не бывает обрезанной карточки: при «по краю» верхний ряд оставался
 * наполовину виден, а → на нижнем ряду подталкивал сетку ещё выше.
 *
 * Положение считаем по карточке без увеличения ([plain] — её размер, центр при увеличении не
 * двигается), поэтому точно, до пикселя. Раньше вместо этого был допуск в размер увеличения
 * (до 25 px), и ряд мог остановиться на десяток пикселей ниже края: сверху были видны хвосты
 * подписей прежнего ряда, снизу обрезан текст нижнего (#9). ←/→ внутри ряда сетку не двигают:
 * у карточек одного ряда верх один и тот же.
 */
fun rowDistance(offset: Float, size: Float, containerSize: Float, topPx: Float, bottomPx: Float, aligned: Boolean = true, plain: Float = size): Float {
    val top = offset + (size - plain) / 2
    val t = top - topPx
    return when {
        t < -1f -> t
        top + plain + bottomPx - containerSize > 1f -> if (t > 1f) t else 0f
        // ряд уже виден целиком, но сетка стоит не по краю ряда (сверху обрезан ряд). Так бывает
        // посреди прокрутки: Compose пересчитывает расстояние на каждом кадре анимации, и раньше,
        // как только ряд «влезал», прокрутка останавливалась на полпути — верхний ряд оставался
        // обрезанным, каждый раз по-разному. Теперь доводим до края ряда
        !aligned && t > 1f -> t
        else -> 0f
    }
}

/**
 * Прокрутка сетки «по краю»: экран едет, только когда элемент в фокусе выходит за край
 * (с запасом [top] сверху и [bottom] снизу — под название под постером). ←/→ внутри ряда
 * экран не двигают совсем. Без этого на приставке действовало системное правило Android TV
 * (элемент в фокусе — на 30 % высоты) по границам увеличенной карточки, которые меняются,
 * пока она увеличивается, — и в нижних рядах картинка подёргивалась вверх-вниз.
 *
 * С [grid] положение берём из раскладки, до пикселя; [bottom] тогда — запас под всей карточкой, вместе с названием.
 */
@Composable
fun EdgeScroll(
    top: Dp,
    bottom: Dp,
    alignRows: Boolean = false,
    aligned: () -> Boolean = { true },
    grid: LazyGridState? = null,
    content: @Composable () -> Unit,
) {
    val hold = LocalDpadHold.current
    val density = LocalDensity.current
    val topPx = with(density) { top.toPx() }
    val bottomPx = with(density) { bottom.toPx() }
    val lowPx = with(density) { GridDimens.FocusRoom.toPx() }
    val isAligned by rememberUpdatedState(aligned)
    val spec = remember(hold, topPx, bottomPx, alignRows, grid) {
        object : BringIntoViewSpec {
            private val smooth: AnimationSpec<Float> = tween(Motion.Medium, easing = Motion.Standard)
            private val plain = PlainSize()

            @Suppress("OVERRIDE_DEPRECATION")
            override val scrollAnimationSpec: AnimationSpec<Float>
                get() = if (hold?.holding == true) snap() else smooth

            override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float {
                if (alignRows) {
                    // по раскладке сетки: весь элемент целиком (постер, год и название), без
                    // увеличения и рамки фокуса. Снизу — обычный запас, как сверху без фигурок: название
                    // больше не обрезается, сколько бы строк оно ни заняло (#9)
                    val cell = grid?.let { exactCell(it, offset + size / 2) }
                    if (cell != null) return rowDistance(cell.first, cell.second, containerSize, topPx, minOf(topPx, lowPx), isAligned())
                    return rowDistance(offset, size, containerSize, topPx, bottomPx, isAligned(), plain.of(size))
                }
                // есть раскладка сетки — считаем по ней, без допуска: из-за него ↓ останавливалась, чуть не
                // доехав до места, а → на том же ряду дотягивала оставшееся — все карточки подскакивали
                grid?.let { exactCell(it, offset + size / 2) }?.let { (y, height) ->
                    val before = grid.layoutInfo.beforeContentPadding.toFloat()
                    // шапка страницы — первый элемент: к ней возвращаемся до самого начала
                    val atStart = grid.layoutInfo.visibleItemsInfo.firstOrNull()?.let { it.index == 0 && it.offset.y + before == y } == true
                    val above = y - if (atStart) maxOf(topPx, before) else topPx
                    val below = y + height + bottomPx - containerSize
                    return when {
                        above < -1f -> above
                        below > 1f && above > 1f -> minOf(below, above)
                        else -> 0f
                    }
                }
                // границы приходят с увеличением карточки в фокусе (до ×1,06), и пока оно анимируется,
                // они «дышат» на несколько пикселей. Мелкий выход за край не считаем — иначе ←/→
                // подталкивали сетку; запас у краёв больше этого допуска, и карточку не обрезает
                val tol = size * (FocusScale.Poster - 1f) + 2f
                val upper = offset - topPx - tol
                val lower = offset + size + bottomPx + tol
                return when {
                    upper < -tol -> upper
                    lower - containerSize > tol -> minOf(lower - containerSize, upper.coerceAtLeast(0f))
                    else -> 0f
                }
            }
        }
    }
    CompositionLocalProvider(LocalBringIntoViewSpec provides spec, content = content)
}
