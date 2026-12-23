package com.anilibertytv.box.core.designsystem

import android.view.KeyEvent
import android.view.Window
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider

/**
 * Диалог во весь экран. У окна диалога своя плотность из системы: без этой обёртки в нём не
 * действовал предел текста 130% (§3.7 п.8) и при крупном системном шрифте диалог мог вылезти
 * за края. Плотность берём у экрана, из которого диалог открыт.
 */
@Composable
fun AppDialog(onDismissRequest: () -> Unit, content: @Composable () -> Unit) {
    val density = LocalDensity.current
    // окно диалога получает кнопки не сразу: «Назад» в этот миг уходило экрану под ним, и диалог
    // оставался открытым (проверка на эмуляторе, пункт 41.5)
    BackHandler(onBack = onDismissRequest)
    Dialog(onDismissRequest = onDismissRequest, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        HalfPress(onDismissRequest)
        CompositionLocalProvider(LocalDensity provides density, content = content)
    }
}

/**
 * Кнопку нажали, когда её ещё получал экран, а отпустили уже в окне диалога.
 * - «Назад»: Android считает его по отпусканию, но только если то же окно видело и нажатие, — и кнопка
 *   пропадала впустую. Закрываем сами.
 * - OK: кнопки срабатывают на отпускание, не спрашивая, где было нажатие. Меню серии открывается, пока
 *   OK держат, и отпускание тут же нажимало в нём «Отметить просмотренным» (проверка на эмуляторе, 54.4b).
 *   Такое нажатие — не этому окну: ждём следующего.
 */
@Composable
private fun HalfPress(onBack: () -> Unit) {
    val window = (LocalView.current.parent as? DialogWindowProvider)?.window ?: return
    val latest by rememberUpdatedState(onBack)
    DisposableEffect(window) {
        val base = window.callback
        window.callback = object : Window.Callback by base {
            private var backDown = false
            private var okDown = false
            override fun dispatchKeyEvent(event: KeyEvent): Boolean {
                val down = event.action == KeyEvent.ACTION_DOWN
                when (event.keyCode) {
                    KeyEvent.KEYCODE_BACK ->
                        if (down) backDown = true
                        else if (!backDown && !event.isCanceled) { latest(); return true }
                        else backDown = false
                    KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> {
                        if (down && event.repeatCount == 0) okDown = true
                        if (!okDown) return true
                        if (!down) okDown = false
                    }
                }
                return base.dispatchKeyEvent(event)
            }
        }
        onDispose { window.callback = base }
    }
}
