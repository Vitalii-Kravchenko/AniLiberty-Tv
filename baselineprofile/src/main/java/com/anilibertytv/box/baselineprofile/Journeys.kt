package com.anilibertytv.box.baselineprofile

import android.view.KeyEvent
import androidx.benchmark.macro.MacrobenchmarkScope
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Until

/** Пакет приложения: release и сборки для замеров — без суффикса. */
const val PACKAGE = "com.anilibertytv.box"

/**
 * Сценарии пультом, общие для профиля и замеров. Всё — только D-pad, OK и Назад, как у
 * человека с пультом; если сеть медленная и чего-то нет на экране, сценарий не падает,
 * а идёт дальше: профиль всё равно соберётся по тому, что успело выполниться.
 */
internal fun MacrobenchmarkScope.key(code: Int, times: Int = 1, pauseMs: Long = 250) {
    repeat(times) {
        device.pressKeyCode(code)
        device.waitForIdle(1_000)
        Thread.sleep(pauseMs)
    }
}

internal fun MacrobenchmarkScope.down(times: Int = 1) = key(KeyEvent.KEYCODE_DPAD_DOWN, times)
internal fun MacrobenchmarkScope.up(times: Int = 1) = key(KeyEvent.KEYCODE_DPAD_UP, times)
internal fun MacrobenchmarkScope.right(times: Int = 1) = key(KeyEvent.KEYCODE_DPAD_RIGHT, times)
internal fun MacrobenchmarkScope.left(times: Int = 1) = key(KeyEvent.KEYCODE_DPAD_LEFT, times)
internal fun MacrobenchmarkScope.ok() = key(KeyEvent.KEYCODE_DPAD_CENTER, pauseMs = 1_500)
internal fun MacrobenchmarkScope.back() = key(KeyEvent.KEYCODE_BACK, pauseMs = 1_000)

/**
 * Запуск до главной: заставка, при первом запуске — вопрос о краях экрана («Все уголки видны»),
 * затем ждём, пока загрузится hero главной («Смотреть»).
 */
internal fun MacrobenchmarkScope.startToHome() {
    pressHome()
    startActivityAndWait()
    device.wait(Until.findObject(By.text("Все уголки видны")), 8_000)?.let {
        device.pressKeyCode(KeyEvent.KEYCODE_DPAD_CENTER)
        device.waitForIdle()
    }
    device.wait(Until.hasObject(By.textContains("Смотреть")), 20_000)
}

/** Главная: вниз по рядам, в каждом — несколько карточек вправо, затем обратно к hero. */
internal fun MacrobenchmarkScope.browseHome(rows: Int = 6) {
    repeat(rows) {
        down()
        right(4)
    }
    up(rows)
}

/** Карточка → страница релиза → вниз по эпизодам и «Похожим» → Назад. */
internal fun MacrobenchmarkScope.openRelease() {
    down(2)
    ok()
    device.wait(Until.hasObject(By.textContains("Эпизод")), 10_000)
    down(3)
    right(3)
    back()
    up(2)
}

/** Боковое меню: «Каталог» и «Расписание», по сетке вниз, и обратно на главную. */
internal fun MacrobenchmarkScope.browseSections() {
    // ← открывает меню на текущем разделе (главная), ↓ — «Каталог»
    left(2)
    down()
    ok()
    Thread.sleep(2_000)
    right()
    down(4)
    left(3)
    down() // «Расписание»
    ok()
    Thread.sleep(2_000)
    right()
    down(3)
    back()
}
