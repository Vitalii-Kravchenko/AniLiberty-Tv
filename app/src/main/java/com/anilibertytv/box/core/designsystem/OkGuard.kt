package com.anilibertytv.box.core.designsystem

import android.os.SystemClock
import android.view.KeyCharacterMap
import android.view.KeyEvent
import androidx.compose.runtime.staticCompositionLocalOf

/**
 * OK нажали в одном окне, а отпустили уже в другом. Кнопки Compose срабатывают на отпускание, не
 * спрашивая, где было нажатие, и второе окно «нажимало» то, что у него в фокусе:
 * - меню серии открывается, пока OK держат, и тут же отмечало её просмотренной (эмулятор, пункт 54.4b);
 * - «Готово» системной клавиатуры прячет её по нажатию, а отпускание печатало букву на нашей.
 *
 * Такое нажатие — не этому окну: пропускаем его целиком и ждём следующего. Один на окно.
 */
class OkGuard {
    private var down = false
    private var code = KeyEvent.KEYCODE_DPAD_CENTER

    /** true — кнопку нажали не здесь: событие никому не отдаём. */
    fun isStray(event: KeyEvent): Boolean {
        if (event.keyCode !in keys) return false
        val pressed = event.action == KeyEvent.ACTION_DOWN
        if (pressed && event.repeatCount == 0) { down = true; code = event.keyCode }
        val stray = !down
        if (!pressed) down = false
        return stray
    }

    /**
     * Долгое OK открывает другой экран в том же окне, а кнопку ещё держат. Карточке — отпускание сейчас
     * ([dispatch]): иначе она ждала бы его и пропустила следующее OK. Настоящее отпускание и повторы уже ничьи —
     * без этого они нажали бы то, что в фокусе на новом экране.
     */
    fun endPress(dispatch: (KeyEvent) -> Unit) {
        if (!down) return
        val now = SystemClock.uptimeMillis()
        dispatch(KeyEvent(now, now, KeyEvent.ACTION_UP, code, 0, 0, KeyCharacterMap.VIRTUAL_KEYBOARD, 0, KeyEvent.FLAG_CANCELED))
        down = false
    }

    private companion object {
        val keys = setOf(KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER)
    }
}

/** «Это нажатие OK закончено» — перед переходом по долгому OK ([OkGuard.endPress]). */
val LocalEndPress = staticCompositionLocalOf<() -> Unit> { {} }
