package com.anilibertytv.box.core.designsystem

import android.annotation.SuppressLint
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.onFocusChanged

/**
 * Вход в горизонтальный ряд стрелкой ↑/↓ (§4.2).
 *
 * Без этого фокус уходит на карточку, которая геометрически ближе к прежней: из кнопки
 * справа («Войти») — на 5-ю–6-ю карточку ряда. Теперь в ряд входим на первую видимую карточку
 * слева, а если в ряду уже были и прежняя карточка видна — на неё.
 */
@Stable
class RowEntry(val state: LazyListState) {
    val requester = FocusRequester()

    /** Последняя карточка ряда в фокусе (−1 — в ряду ещё не были). */
    private var last by mutableIntStateOf(-1)

    /**
     * Её ключ: ряд мог перестроиться (после просмотра «Продолжить» встаёт первым), и на прежнем
     * номере уже другое аниме. Ищем по ключу, номер — запасной путь для рядов без ключей.
     */
    private var lastKey: Any? = null

    /**
     * Куда входить: на прежнюю карточку, если в ряду уже были и она видна целиком (вернулись тем
     * же ↓/↑), иначе — на первую видимую слева. Раньше без прежней карточки фокус шёл на
     * ближайшую по высоте: из «Команды» вверх попадали на 3-ю серию, вниз в «Похожие» — на 2-ю.
     */
    private val entryIndex by derivedStateOf {
        val info = state.layoutInfo
        val visible = info.visibleItemsInfo
        val key = lastKey
        val back = if (key != null) visible.firstOrNull { it.key == key }?.index ?: -1 else last
        if (back >= 0 && visible.any { it.index == back && it.offset >= info.viewportStartOffset && it.offset + it.size <= info.viewportEndOffset }) back
        else visible.firstOrNull { it.offset >= info.viewportStartOffset }?.index ?: state.firstVisibleItemIndex
    }

    private var inside = false

    /**
     * На сколько карточка в фокусе не доехала до [pivotPx] от края ряда; 0 — стоит на месте, фокус не
     * в ряду или ряд упёрся в конец.
     */
    fun offPivot(pivotPx: Float): Float {
        val info = state.layoutInfo
        val key = lastKey
        val at = info.visibleItemsInfo.firstOrNull { if (key != null) it.key == key else it.index == last }
        if (!inside || at == null) return 0f
        val d = at.offset + info.beforeContentPadding - pivotPx
        return if (kotlin.math.abs(d) < 1f || (d > 0f && !state.canScrollForward) || (d < 0f && !state.canScrollBackward)) 0f else d
    }

    /** Для LazyRow: ↑/↓ в ряд — на [entryIndex], а не на карточку «на той же высоте». */
    val rowModifier: Modifier = Modifier.onFocusChanged { inside = it.hasFocus }.focusProperties {
        onEnter = {
            if (requestedFocusDirection == FocusDirection.Up || requestedFocusDirection == FocusDirection.Down) {
                runCatching { requester.requestFocus() }
            }
        }
    }

    /** Для карточки с номером [index]. Метод держателя, а не расширение Modifier: ему нужно состояние ряда. */
    @SuppressLint("ModifierFactoryExtensionFunction")
    @Composable
    fun item(index: Int): Modifier {
        val entry by remember(index) { derivedStateOf { entryIndex == index } }
        val track = remember(index) {
            Modifier.onFocusChanged {
                if (it.hasFocus) {
                    last = index
                    // ключ ленивого ряда; у элементов без своего ключа он служебный и равен номеру
                    lastKey = state.layoutInfo.visibleItemsInfo.firstOrNull { v -> v.index == index }?.key
                }
            }
        }
        return if (entry) track.focusRequester(requester) else track
    }
}

@Composable
fun rememberRowEntry(state: LazyListState = rememberLazyListState()): RowEntry = remember(state) { RowEntry(state) }

/** Пока ряд на экране, он записан в [rows] под именем [name]: так экран возвращает фокус в ряд, а не на карточку. */
@Composable
fun RowInMap(rows: MutableMap<String, RowEntry>, name: String, entry: RowEntry) {
    DisposableEffect(entry, name) {
        rows[name] = entry
        onDispose { if (rows[name] === entry) rows.remove(name) }
    }
}
