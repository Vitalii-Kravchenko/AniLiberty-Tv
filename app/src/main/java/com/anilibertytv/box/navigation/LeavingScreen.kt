package com.anilibertytv.box.navigation

import androidx.compose.animation.AnimatedContentScope
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.navigation.NavBackStackEntry
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import androidx.navigation.NavController
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import com.anilibertytv.box.core.designsystem.LocalScreenReturn
import com.anilibertytv.box.core.designsystem.ScreenReturn

/** Экран, который уже нарисован (а не только открыт в стеке навигации). Его ждёт заставка перехода по ссылке. */
@Stable
internal class ShownScreen {
    val id = MutableStateFlow<String?>(null)

    /** Верхний экран [nav] появился. */
    suspend fun awaitTop(nav: NavController) { id.first { it != null && it == nav.currentBackStackEntry?.id } }
}

internal val LocalShownScreen = staticCompositionLocalOf<ShownScreen?> { null }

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
    val shown = LocalShownScreen.current
    LaunchedEffect(entry.id) {
        withFrameNanos { }
        shown?.id?.value = entry.id
    }
    val leaving = top != null && top?.id != entry.id
    val noFocus = if (leaving) Modifier.focusProperties { onEnter = { cancelFocusChange() } }.focusGroup() else Modifier
    // Второе OK, пока экран гаснет: фокус ещё на прежней карточке, и то же аниме открывалось ещё раз —
    // «Назад» приходилось нажимать дважды, а у серии создавалось два плеера. Стек спрашиваем в момент
    // нажатия: до пересборки экрана проходит кадр, на приставке — длинный
    val once = Modifier.onPreviewKeyEvent { e -> e.key in OpenKeys && nav.currentBackStackEntry?.id != entry.id }
    // «Назад», пока этот экран ещё гаснет: он снова наверху, но заново не собирается. Если следующая страница
    // успела взять фокус, просим экран вернуть его на место
    val back = remember { ScreenReturn() }
    val state = remember { booleanArrayOf(false, false) } // фокус внутри; экран уходил
    LaunchedEffect(leaving) {
        if (leaving) { state[1] = true; return@LaunchedEffect }
        if (!state[1]) return@LaunchedEffect
        state[1] = false
        if (state[0]) withFrameNanos { }
        if (!state[0]) back.times++
    }
    Box(Modifier.fillMaxSize().then(once).onFocusChanged { state[0] = it.hasFocus }.then(noFocus)) {
        CompositionLocalProvider(LocalScreenReturn provides back) { content() }
    }
}

private val OpenKeys = setOf(Key.DirectionCenter, Key.Enter, Key.NumPadEnter)
