package com.anilibertytv.box.core.designsystem

import android.view.KeyEvent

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

    /** true — кнопку нажали не здесь: событие никому не отдаём. */
    fun isStray(event: KeyEvent): Boolean {
        if (event.keyCode !in keys) return false
        val pressed = event.action == KeyEvent.ACTION_DOWN
        if (pressed && event.repeatCount == 0) down = true
        val stray = !down
        if (!pressed) down = false
        return stray
    }

    private companion object {
        val keys = setOf(KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER)
    }
}
