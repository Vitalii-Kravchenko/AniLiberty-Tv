package com.anilibertytv.box.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf

/**
 * Кнопки, которые исчезают сами, вместе с фокусом: «Повторить» на экране ошибки, когда вернулась
 * сеть и данные загрузились. Android отдавал фокус первому, что найдёт слева, — меню, и оно
 * раскрывалось (проверка по отчётам, 47.9b). Пока такая кнопка на экране и пока новое содержимое
 * не взяло фокус, меню принимает его только по ← ([AppScaffold]).
 */
@Stable
class VanishingFocus {
    /** Сколько таких мест сейчас на экране. */
    private var shown by mutableIntStateOf(0)

    /** Место исчезло, фокус ещё не встал на новое содержимое. */
    var recovering by mutableStateOf(false)
        internal set

    val active: Boolean get() = shown > 0 || recovering

    internal fun show() { shown++ }

    internal fun hide() {
        shown--
        recovering = true
    }
}

val LocalVanishingFocus = staticCompositionLocalOf<VanishingFocus?> { null }

/** Рядом с этим — кнопка, которая может исчезнуть сама ([VanishingFocus]). */
@Composable
fun MayVanishWithFocus() {
    val guard = LocalVanishingFocus.current ?: return
    DisposableEffect(guard) {
        guard.show()
        onDispose { guard.hide() }
    }
}
