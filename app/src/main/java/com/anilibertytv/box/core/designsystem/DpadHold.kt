package com.anilibertytv.box.core.designsystem

import android.view.KeyEvent as AndroidKeyEvent
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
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
fun PivotRow(pivot: Dp, content: @Composable () -> Unit) {
    val hold = LocalDpadHold.current
    val pivotPx = with(LocalDensity.current) { pivot.toPx() }
    val spec = remember(hold, pivotPx) {
        object : BringIntoViewSpec {
            private val smooth: AnimationSpec<Float> = tween(Motion.Medium, easing = Motion.Standard)

            @Suppress("OVERRIDE_DEPRECATION")
            override val scrollAnimationSpec: AnimationSpec<Float>
                get() = if (hold?.holding == true) snap() else smooth

            // размер карточки без увеличения: самый маленький из виденных (карточки ряда одного размера)
            private var base = Float.MAX_VALUE

            // offset — положение карточки от начала ряда; сдвигаем ряд так, чтобы она встала на пивот.
            // Границы приходят с увеличением карточки в фокусе, и пока оно анимируется, левый край
            // «дышит» на несколько пикселей: ряд подёргивался влево-вправо при входе в него (↑/↓ на
            // прежнюю карточку). Центр при увеличении не двигается — по нему и считаем левый край
            // без увеличения. Заметно больший элемент (кнопка в конце ряда) — без увеличения
            override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float {
                if (size < base) base = size
                val plain = if (size <= base * (FocusScale.Poster + 0.02f)) base else size
                val d = offset + (size - plain) / 2 - pivotPx
                return if (kotlin.math.abs(d) < 1f) 0f else d
            }
        }
    }
    CompositionLocalProvider(LocalBringIntoViewSpec provides spec, content = content)
}

/**
 * Сетка целыми рядами: ряд, вышедший за край (сверху или снизу), встаёт к верху со своим
 * запасом [topPx]. Сверху не бывает обрезанной карточки: при «по краю» верхний ряд оставался
 * наполовину виден, а → на нижнем ряду подталкивал сетку ещё выше. Пока ряд стоит у верха,
 * ←/→ сетку не двигают: допуск больше, чем «дыхание» границ увеличенной карточки.
 */
fun rowDistance(offset: Float, size: Float, containerSize: Float, topPx: Float, bottomPx: Float, aligned: Boolean = true): Float {
    val tol = size * (FocusScale.Poster - 1f) + 2f
    val t = offset - topPx
    return when {
        t < -tol -> t
        offset + size + bottomPx - containerSize > tol -> if (t > tol) t else 0f
        // ряд уже виден целиком, но сетка стоит не по краю ряда (сверху обрезан ряд). Так бывает
        // посреди прокрутки: Compose пересчитывает расстояние на каждом кадре анимации, и раньше,
        // как только ряд «влезал», прокрутка останавливалась на полпути — верхний ряд оставался
        // обрезанным, каждый раз по-разному. Теперь доводим до края ряда
        !aligned && t > tol -> t
        else -> 0f
    }
}

/**
 * Прокрутка сетки «по краю»: экран едет, только когда элемент в фокусе выходит за край
 * (с запасом [top] сверху и [bottom] снизу — под название под постером). ←/→ внутри ряда
 * экран не двигают совсем. Без этого на приставке действовало системное правило Android TV
 * (элемент в фокусе — на 30 % высоты) по границам увеличенной карточки, которые меняются,
 * пока она увеличивается, — и в нижних рядах картинка подёргивалась вверх-вниз.
 */
@Composable
fun EdgeScroll(top: Dp, bottom: Dp, alignRows: Boolean = false, aligned: () -> Boolean = { true }, content: @Composable () -> Unit) {
    val hold = LocalDpadHold.current
    val density = LocalDensity.current
    val topPx = with(density) { top.toPx() }
    val bottomPx = with(density) { bottom.toPx() }
    val isAligned by rememberUpdatedState(aligned)
    val spec = remember(hold, topPx, bottomPx, alignRows) {
        object : BringIntoViewSpec {
            private val smooth: AnimationSpec<Float> = tween(Motion.Medium, easing = Motion.Standard)

            @Suppress("OVERRIDE_DEPRECATION")
            override val scrollAnimationSpec: AnimationSpec<Float>
                get() = if (hold?.holding == true) snap() else smooth

            override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float {
                if (alignRows) return rowDistance(offset, size, containerSize, topPx, bottomPx, isAligned())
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
