package com.anilibertytv.box.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf

/**
 * Выбор вкладки в боковом меню (§4.2): OK на пункте меню прячет меню, экран прокручивается
 * наверх и ставит фокус на свой первый элемент. То же при повторном выборе открытой вкладки.
 * Возврат кнопкой «Назад» сюда не относится: там фокус возвращается туда, где был.
 */
@Stable
class PageStart {
    private var requests by mutableStateOf(emptyMap<RailItem, Int>())

    /** Сколько раз вкладку выбирали в меню. */
    fun count(item: RailItem): Int = requests[item] ?: 0

    fun request(item: RailItem) {
        requests = requests + (item to count(item) + 1)
    }
}

val LocalPageStart = staticCompositionLocalOf { PageStart() }

/**
 * Экран вкладки [item] выполняет [action] (наверх + фокус на первый элемент), когда вкладку
 * выбрали в меню. Счётчик обработанных запросов переживает уход на другую вкладку и обратно,
 * поэтому «Назад» и пересоздание экрана действие не повторяют.
 *
 * Сетку, которой может не быть на экране (грузится, пустая, другая вкладка), прокручиваем
 * `requestScrollToItem`: `scrollToItem` ждёт её появления, и фокус вставал уже поверх того, куда
 * человек успел уйти.
 */
@Composable
fun OnPageStart(item: RailItem, action: suspend () -> Unit) {
    val wanted = LocalPageStart.current.count(item)
    var handled by rememberSaveable(item) { mutableIntStateOf(0) }
    LaunchedEffect(wanted) {
        if (wanted > handled) {
            handled = wanted
            action()
        }
    }
}
