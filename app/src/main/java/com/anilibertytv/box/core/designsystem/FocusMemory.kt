package com.anilibertytv.box.core.designsystem

import androidx.compose.runtime.Composable
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import kotlin.reflect.KProperty

/**
 * Где был фокус на экране — чтобы вернуть его туда после релиза или плеера (§6.5).
 * Обычное поле, а не состояние Compose: карточки читают его при сборке, и раньше каждый шаг
 * фокуса пересобирал все видимые карточки (на приставке ←/→ в каталоге подёргивались). Значение
 * нужно только при следующем показе экрана, а тогда он собирается заново и читает свежее.
 * Переживает смену экрана и пересоздание активности, как rememberSaveable.
 */
open class FocusMemory<T : Any>(open var value: T?) {
    operator fun getValue(thisRef: Any?, property: KProperty<*>): T? = value

    operator fun setValue(thisRef: Any?, property: KProperty<*>, v: T?) {
        value = v
    }
}

/** [T] — Int или String: их умеет сохранять Bundle. */
@Composable
fun <T : Any> rememberFocusMemory(): FocusMemory<T> = rememberSaveable(
    saver = listSaver<FocusMemory<T>, T>(save = { listOfNotNull(it.value) }, restore = { FocusMemory(it.firstOrNull()) }),
) { FocusMemory(null) }
