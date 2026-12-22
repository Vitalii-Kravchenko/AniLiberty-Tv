package com.anilibertytv.box

import android.app.Application
import androidx.test.platform.app.InstrumentationRegistry
import org.robolectric.TestLifecycleApplication
import java.lang.reflect.Method

/**
 * Приложение для тестов (`robolectric.properties`): простое, без Hilt, и как на телевизоре — не в
 * режиме касаний. Robolectric по умолчанию считает, что экран сенсорный, а с пультом Android ведёт
 * себя иначе: исчезла кнопка в фокусе — он сам отдаёт фокус первой, что найдёт. Так на приставке
 * раскрывалось меню, а в тестах этого не было видно (проверка по отчётам, 47.9b).
 */
class RemoteApp : Application(), TestLifecycleApplication {
    override fun beforeTest(method: Method?) = InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
    override fun prepareTest(test: Any?) = Unit
    override fun afterTest(method: Method?) = Unit
}
