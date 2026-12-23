package com.anilibertytv.box.core.designsystem

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import kotlin.reflect.KProperty

/**
 * Где был фокус на экране — чтобы вернуть его туда после релиза или плеера (§6.5).
 * Обычное поле, а не состояние Compose: карточки читают его при сборке, и раньше каждый шаг
 * фокуса пересобирал все видимые карточки (на приставке ←/→ в каталоге подёргивались). Значение
 * нужно только при следующем показе экрана, а тогда он собирается заново и читает свежее.
 * Переживает смену экрана и пересоздание активности, как rememberSaveable.
 * Исключение — [ScreenReturn]: экран вернулся, не успев закрыться, и карточки читают место ещё раз.
 */
open class FocusMemory<T : Any>(open var value: T?) {
    internal var returned: ScreenReturn? = null

    operator fun getValue(thisRef: Any?, property: KProperty<*>): T? {
        returned?.times
        return value
    }

    operator fun setValue(thisRef: Any?, property: KProperty<*>, v: T?) {
        value = v
    }
}

/** [T] — Int или String: их умеет сохранять Bundle. */
@Composable
fun <T : Any> rememberFocusMemory(): FocusMemory<T> = rememberSaveable(
    saver = listSaver<FocusMemory<T>, T>(save = { listOfNotNull(it.value) }, restore = { FocusMemory(it.firstOrNull()) }),
) { FocusMemory(null) }.also { it.returned = LocalScreenReturn.current }

/**
 * Сколько раз экран снова оказался наверху, не успев закрыться: «Назад» нажали, пока открывалась следующая
 * страница, а та уже взяла фокус. Обычно экран собирается заново и сам ставит фокус на карточку, с которой
 * ушли; здесь он остался собранным, и делать это было некому — фокус вставал на первое, что найдётся
 * (Reports #140).
 */
class ScreenReturn {
    var times by mutableIntStateOf(0)
}

val LocalScreenReturn = staticCompositionLocalOf<ScreenReturn?> { null }

/** [block] возвращает фокус, когда экран вернулся, не успев закрыться ([ScreenReturn]). */
@Composable
fun OnScreenReturn(block: suspend () -> Unit) {
    val screen = LocalScreenReturn.current ?: return
    val before = remember { screen.times }
    LaunchedEffect(screen.times) { if (screen.times != before) block() }
}
