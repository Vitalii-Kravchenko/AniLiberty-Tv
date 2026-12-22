package com.anilibertytv.box.navigation

import androidx.compose.animation.AnimatedContentScope
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusProperties
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavController
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState

/** Экран графа навигации: то же, что `composable<T>`, но, уходя, фокус больше не берёт ([LeavingScreen]). */
internal inline fun <reified T : Any> NavGraphBuilder.screen(nav: NavController, noinline content: @Composable AnimatedContentScope.(NavBackStackEntry) -> Unit) =
    composable<T> { entry -> LeavingScreen(nav, entry) { content(entry) } }

/**
 * Уходящий экран фокус не принимает. «Назад» сразу после OK: релиз уже закрывается, но его данные
 * как раз загрузились, и он ставил фокус на «Смотреть» — забирал его у карточки каталога и через
 * мгновение исчезал вместе с ним. Фокуса не оставалось нигде: следующий OK не срабатывал, а «Назад»
 * уводил на главную (проверка по отчётам, 41.5).
 *
 * Уходящий — тот, кого уже нет наверху стека. По состоянию перехода это не узнать: «Назад» посреди
 * появления NavHost отматывает обратно, и закрываемый экран до конца числится открываемым.
 * Группа фокуса есть только у уходящего экрана: у открытого она поменяла бы поиск соседа по стрелкам
 * (← сначала искала бы внутри экрана и реже попадала бы в меню).
 */
@Composable
internal fun LeavingScreen(nav: NavController, entry: NavBackStackEntry, content: @Composable () -> Unit) {
    val top by nav.currentBackStackEntryAsState()
    val leaving = top != null && top?.id != entry.id
    val noFocus = if (leaving) Modifier.focusProperties { onEnter = { cancelFocusChange() } }.focusGroup() else Modifier
    Box(Modifier.fillMaxSize().then(noFocus)) { content() }
}
