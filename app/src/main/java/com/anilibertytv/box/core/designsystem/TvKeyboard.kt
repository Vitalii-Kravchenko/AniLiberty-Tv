package com.anilibertytv.box.core.designsystem

import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.tv.material3.LocalContentColor
import android.view.KeyEvent as NativeKeyEvent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Icon
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import com.anilibertytv.box.R
import com.anilibertytv.shared.input.BackspaceRepeat
import com.anilibertytv.shared.input.KeyDef
import com.anilibertytv.shared.input.KeyboardLayout
import com.anilibertytv.shared.input.KeyboardTrailing
import com.anilibertytv.shared.input.Keyboards
import com.anilibertytv.shared.input.ShiftState

/** Что нажали на экранной клавиатуре. */
sealed interface KeyboardEvent {
    data class Type(val char: Char) : KeyboardEvent
    /** ⌫: стереть [count] символов (при удержании — больше за раз). */
    data class Backspace(val count: Int) : KeyboardEvent
    /** Долгое удержание ⌫ — очистить поле. */
    data object Clear : KeyboardEvent
    data object Shift : KeyboardEvent
    data object Lang : KeyboardEvent
    data object Symbols : KeyboardEvent
    /** ⌨ — системная клавиатура и ввод с телефона. */
    data object System : KeyboardEvent
    data object Mic : KeyboardEvent
    data object Action : KeyboardEvent
}

object KeyboardDimens {
    val Gap = 6.dp
}

/**
 * Экранная клавиатура (§3.6, макет 16): ЙЦУКЕН / QWERTY / символы, сверху ряд цифр, ряды сдвинуты,
 * как на физической клавиатуре. Ширина клавиши — от доступной ширины (12 клавиш в самом длинном
 * ряду), поэтому клавиатура одинаково ложится на 720p, 4K и 21:9. Нижний ряд растянут во всю ширину.
 *
 * Пульт: стрелки между клавишами без перескока на противоположный край; долгое OK на «е» и «ь» даёт
 * «ё» и «ъ»; удержание ⌫ стирает с ускорением, а через 2 с очищает поле.
 * [firstKey] — фокус на первую букву (вход на экран).
 */
@Composable
fun TvKeyboard(
    layout: KeyboardLayout,
    shift: ShiftState,
    trailing: KeyboardTrailing,
    onKey: (KeyboardEvent) -> Unit,
    modifier: Modifier = Modifier,
    previous: KeyboardLayout = KeyboardLayout.Russian,
    micDimmed: Boolean = false,
    firstKey: FocusRequester? = null,
) {
    val rows = Keyboards.rows(layout, trailing, previous)
    BoxWithConstraints(modifier.quietZone()) {
        val gap = KeyboardDimens.Gap
        val unit = (maxWidth - gap * 11) / 12
        // высота клавиши — от ширины, но не меньше строки крупного текста (§3.7 п.8)
        val keyH = keyboardKeyHeight(maxWidth)
        Column(verticalArrangement = Arrangement.spacedBy(gap)) {
            rows.forEachIndexed { ri, row ->
                val bottom = ri == rows.lastIndex
                Row(
                    if (bottom) Modifier.fillMaxWidth() else Modifier,
                    horizontalArrangement = Arrangement.spacedBy(gap),
                ) {
                    if (row.indent > 0f) Spacer(Modifier.width(unit * row.indent - gap / 2))
                    row.keys.forEachIndexed { ki, key ->
                        val w = if (bottom) Modifier.weight(key.weight) else Modifier.width(unit * key.weight + gap * (key.weight - 1f))
                        val first = ri == 1 && ki == 0 && firstKey != null
                        Key(
                            key = key,
                            shift = shift,
                            layout = layout,
                            micDimmed = micDimmed,
                            onKey = onKey,
                            modifier = w.height(keyH).then(if (first) Modifier.focusRequester(firstKey!!) else Modifier),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun Key(
    key: KeyDef,
    shift: ShiftState,
    layout: KeyboardLayout,
    micDimmed: Boolean,
    onKey: (KeyboardEvent) -> Unit,
    modifier: Modifier,
) {
    val shape = RoundedCornerShape(AppDimens.RadiusButton)
    val upper = shift != ShiftState.Off && layout != KeyboardLayout.Symbols
    val mic = key is KeyDef.Mic
    val shiftOn = key is KeyDef.Shift && shift != ShiftState.Off
    val container = when {
        mic && !micDimmed -> AppColors.Brand
        key is KeyDef.Action -> AppColors.Brand
        shiftOn -> AppColors.Brand.copy(alpha = 0.22f)
        else -> AppColors.Card
    }
    val description = when (key) {
        is KeyDef.Backspace -> stringResource(R.string.kb_backspace)
        is KeyDef.System -> stringResource(R.string.kb_system)
        is KeyDef.Mic -> stringResource(R.string.kb_mic)
        is KeyDef.Shift -> stringResource(R.string.kb_shift)
        is KeyDef.Space -> stringResource(R.string.kb_space)
        else -> null
    }
    val click: () -> Unit = {
        when (key) {
            is KeyDef.Char -> onKey(KeyboardEvent.Type(key.char))
            is KeyDef.Space -> onKey(KeyboardEvent.Type(' '))
            is KeyDef.Backspace -> onKey(KeyboardEvent.Backspace(1))
            is KeyDef.Shift -> onKey(KeyboardEvent.Shift)
            is KeyDef.Lang -> onKey(KeyboardEvent.Lang)
            is KeyDef.Symbols -> onKey(KeyboardEvent.Symbols)
            is KeyDef.System -> onKey(KeyboardEvent.System)
            is KeyDef.Mic -> onKey(KeyboardEvent.Mic)
            is KeyDef.Action -> onKey(KeyboardEvent.Action)
        }
    }
    val alt = (key as? KeyDef.Char)?.alt
    Surface(
        interactionSource = rememberInteractions(),
        onClick = click,
        onLongClick = alt?.let { a -> { onKey(KeyboardEvent.Type(a)) } },
        modifier = modifier
            .then(if (key is KeyDef.Backspace) Modifier.backspaceHold(onKey) else Modifier)
            .then(if (description != null) Modifier.semantics { contentDescription = description } else Modifier),
        shape = ClickableSurfaceDefaults.shape(shape),
        scale = ClickableSurfaceDefaults.scale(focusedScale = FocusScale.Key),
        border = ClickableSurfaceDefaults.border(
            border = if (shiftOn) Border(BorderStroke(1.5.dp, AppColors.Brand), shape = shape) else Border.None,
        ),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = container,
            contentColor = if (mic && micDimmed) AppColors.Faint else AppColors.Text,
            focusedContainerColor = Color.White,
            focusedContentColor = AppColors.Bg,
            pressedContainerColor = Color.White,
            pressedContentColor = AppColors.Bg,
        ),
    ) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            when (key) {
                is KeyDef.Char -> KeyLabel((if (upper) key.char.uppercaseChar() else key.char).toString(), wide = false)
                is KeyDef.Lang -> KeyLabel(key.label, wide = true)
                is KeyDef.Symbols -> KeyLabel(key.label, wide = true)
                is KeyDef.Space -> KeyLabel(stringResource(R.string.kb_space), wide = true)
                is KeyDef.Action -> ActionLabel(key.label)
                is KeyDef.Backspace -> KeyIcon(AppIcons.Backspace)
                is KeyDef.System -> KeyIcon(AppIcons.Keyboard)
                is KeyDef.Mic -> KeyIcon(if (micDimmed) AppIcons.MicOff else AppIcons.Mic)
                is KeyDef.Shift -> KeyIcon(if (shift == ShiftState.Locked) AppIcons.ShiftLocked else AppIcons.Shift)
            }
        }
    }
}

@Composable
private fun KeyLabel(text: String, wide: Boolean) {
    // подписи «ABC», «#+=», «пробел» мельче букв: широкие клавиши не должны распирать ряд
    Text(
        text,
        style = if (wide) AppType.Label.copy(fontSize = 14.sp) else AppType.Label.copy(fontSize = 18.sp, lineHeight = 22.sp),
        maxLines = 1,
        softWrap = false,
        textAlign = TextAlign.Center,
    )
}

/** Подпись клавиши действия: «Отправить» длиннее «Далее» — шрифт сам уменьшается до ширины клавиши. */
@Composable
private fun ActionLabel(text: String) {
    val style = AppType.Label.copy(fontSize = 14.sp, color = LocalContentColor.current, textAlign = TextAlign.Center)
    BasicText(
        text,
        modifier = Modifier.padding(horizontal = 4.dp),
        style = style,
        maxLines = 1,
        softWrap = false,
        autoSize = TextAutoSize.StepBased(minFontSize = 10.sp, maxFontSize = 14.sp, stepSize = 0.5.sp),
    )
}

@Composable
private fun KeyIcon(icon: androidx.compose.ui.graphics.vector.ImageVector) {
    Icon(icon, contentDescription = null, modifier = Modifier.size(20.dp))
}

/**
 * Удержание ⌫ (§3.6): клавиша сама разбирает нажатия OK — первое стирает символ, повторы при
 * удержании стирают всё быстрее, через 2 с поле очищается целиком.
 */
private fun Modifier.backspaceHold(onKey: (KeyboardEvent) -> Unit): Modifier = onPreviewKeyEvent { e ->
    val n = e.nativeKeyEvent
    val ok = n.keyCode == NativeKeyEvent.KEYCODE_DPAD_CENTER || n.keyCode == NativeKeyEvent.KEYCODE_ENTER || n.keyCode == NativeKeyEvent.KEYCODE_NUMPAD_ENTER
    if (!ok) return@onPreviewKeyEvent false
    if (n.action == NativeKeyEvent.ACTION_DOWN) {
        val count = BackspaceRepeat.charsFor(n.eventTime - n.downTime, n.repeatCount)
        onKey(if (count == Int.MAX_VALUE) KeyboardEvent.Clear else KeyboardEvent.Backspace(count))
    }
    true
}

/** Высота клавиши для раскладки по ширине [width] — чтобы соседние блоки могли выровняться. */
fun keyboardKeyHeight(width: Dp): Dp = ((width - KeyboardDimens.Gap * 11) / 12 * 1.18f).coerceIn(36.dp, 64.dp)
