package com.anilibertytv.box.feature.common

import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.focus.FocusRequester
import com.anilibertytv.box.core.designsystem.FocusMemory
import com.anilibertytv.box.core.designsystem.LocalDpadHold
import com.anilibertytv.box.core.designsystem.OnScreenReturn
import com.anilibertytv.box.core.designsystem.requestFocusAfterFrame
import kotlinx.coroutines.delay

/** Список после возвращения грузится дольше — пока ставим фокус на вкладку: пульт не должен молчать. */
private const val MEANWHILE_MS = 700L

/**
 * Возвращение на экран с сеткой (§6.5): фокус — на карточку, с которой ушли, сетка — на прежнем месте.
 *
 * Пока смотрели серию, система могла закрыть приложение (на приставке с 2 ГБ обычное дело). Тогда экран
 * собирается заново, и список ещё грузится: фокус просили один раз, сразу, а карточки ещё не было, — каталог
 * открывался с начала, и рамки фокуса не было нигде. Теперь ждём список. Карточки в нём больше нет —
 * встаём на ту, что теперь на её месте.
 *
 * [memory] — ключ карточки, с которой ушли. [keys] — ключи карточек по порядку; null или пусто — ещё грузятся.
 * [before] — сколько ячеек сетки до карточек (шапка). [otherwise] — куда встать, если вернуться некуда;
 * [first] — и при первом открытии тоже (false — фокус ставит сам экран: вход с вкладки меню).
 *
 * Возвращает true, пока возвращение не закончилось.
 */
@Composable
fun <T : Any> returnFocus(
    memory: FocusMemory<T>,
    keys: List<T>?,
    grid: LazyGridState,
    restore: FocusRequester,
    otherwise: FocusRequester,
    before: Int = 0,
    first: Boolean = true,
): Boolean {
    val hold = LocalDpadHold.current
    var returning by remember { mutableStateOf(memory.value != null) }
    var placed by remember { mutableStateOf(false) }
    // место сетки — до первой раскладки: без карточек она встанет в начало
    val at = remember { grid.firstVisibleItemIndex to grid.firstVisibleItemScrollOffset }
    val moves = remember { hold?.moves ?: 0 }
    val ready = !keys.isNullOrEmpty()
    // при сборке, а не после: метку для фокуса карточки берут, когда собираются сами
    val left = memory.value
    if (returning && ready && left != null && left !in keys) memory.value = keys[(at.first - before).coerceIn(keys.indices)]
    LaunchedEffect(ready) {
        if (placed) return@LaunchedEffect
        if (!returning) {
            placed = !first || otherwise.requestFocusAfterFrame()
            return@LaunchedEffect
        }
        if (!ready) {
            delay(MEANWHILE_MS)
            if (hold?.focused != true) otherwise.requestFocusAfterFrame()
            return@LaunchedEffect
        }
        placed = true
        // пока грузилось, зритель сам куда-то перешёл — не отбираем
        val gone = hold != null && hold.focused && hold.moves != moves
        if (!gone) {
            val i = keys.orEmpty().indexOf(memory.value)
            var ok = i >= 0 && restore.requestFocusAfterFrame()
            if (!ok && i >= 0) {
                grid.scrollToItem(at.first, at.second)
                ok = restore.requestFocusAfterFrame()
            }
            if (!ok && i >= 0) {
                grid.scrollToItem(before + i)
                ok = restore.requestFocusAfterFrame()
            }
            if (!ok) otherwise.requestFocusAfterFrame()
        }
        returning = false
    }
    OnScreenReturn { if (memory.value == null || !restore.requestFocusAfterFrame()) otherwise.requestFocusAfterFrame() }
    return returning
}
