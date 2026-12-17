package com.anilibertytv.box.core.designsystem

import android.annotation.SuppressLint
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer

/**
 * Вход в горизонтальный ряд стрелкой ↑/↓ (§4.2).
 *
 * Без этого фокус уходит на карточку, которая геометрически ближе к прежней: из кнопки
 * справа («Войти») — на 5-ю–6-ю карточку ряда. Теперь в ряд входим туда, где фокус был
 * в прошлый раз, а в первый раз — на карточку у левого края (у пивота).
 */
@Stable
class RowEntry(val state: LazyListState) {
    val requester = FocusRequester()

    /** Для LazyRow: вернуть фокус на прежнюю карточку, иначе — на карточку у края. */
    val rowModifier: Modifier = Modifier.focusRestorer(requester)

    /** Для карточки с номером [index]. Метод держателя, а не расширение Modifier: ему нужно состояние ряда. */
    @SuppressLint("ModifierFactoryExtensionFunction")
    @Composable
    fun item(index: Int): Modifier {
        val atEdge by remember(index) { derivedStateOf { state.firstVisibleItemIndex == index } }
        return if (atEdge) Modifier.focusRequester(requester) else Modifier
    }
}

@Composable
fun rememberRowEntry(state: LazyListState = rememberLazyListState()): RowEntry = remember(state) { RowEntry(state) }
