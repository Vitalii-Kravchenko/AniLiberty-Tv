package com.anilibertytv.box.baselineprofile

import androidx.benchmark.macro.BaselineProfileMode
import androidx.benchmark.macro.CompilationMode
import androidx.benchmark.macro.FrameTimingMetric
import androidx.benchmark.macro.MacrobenchmarkScope
import androidx.benchmark.macro.StartupMode
import androidx.benchmark.macro.StartupTimingMetric
import androidx.benchmark.macro.junit4.MacrobenchmarkRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.uiautomator.By
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Проверка перед релизом (этап 7, PLAN §10.1): на каждом эмуляторе из workflow
 * «Проверка перед релизом» (720p, 1080p, 4K, Android TV 9 с 1 ГБ), с профилем запуска, как у
 * пользователя после установки. Падение, зависание или неоткрывшийся экран — провал проверки; числа
 * старта и кадров идут в отчёт workflow (на эмуляторе они медленнее приставки — для сравнения
 * между версиями, а не с целями §8).
 */
@RunWith(AndroidJUnit4::class)
class ReleaseCheck {
    @get:Rule val rule = MacrobenchmarkRule()

    /**
     * Главный экран телевизора берёт у нас картинку карточки «Продолжить» (TvCardProvider) и для этого на
     * миг запускает приложение. Попало между закрытием и замером — библиотека считала это ошибкой («must
     * not be running prior to cold start»; Android TV 9, и на 0.9.4). Ждём, пока он картинку заберёт.
     */
    private fun MacrobenchmarkScope.calmHome() {
        device.pressHome()
        Thread.sleep(4_000)
    }

    /** То же случилось и после ожидания — ещё одна попытка; любая другая ошибка — провал сразу. */
    private fun cold(measure: () -> Unit) = try {
        measure()
    } catch (e: IllegalStateException) {
        if (e.message?.contains("must not be running prior to cold start") != true) throw e
        measure()
    }

    /** Холодный старт и ряды главной — ради чисел, трижды. */
    @Test fun startAndHome() = cold { rule.measureRepeated(
        packageName = PACKAGE,
        metrics = listOf(StartupTimingMetric(), FrameTimingMetric()),
        compilationMode = CompilationMode.Partial(BaselineProfileMode.Require),
        startupMode = StartupMode.COLD,
        iterations = 3,
        setupBlock = { calmHome() },
    ) {
        startToHome()
        browseHome(rows = 6)
        step("сценарий пройден, дальше — разбор замера")
        assertTrue("приложение закрылось посреди сценария", device.hasObject(By.pkg(PACKAGE)))
    } }

    /** Каждый экран, до которого доходит гость: открылся и загрузился ([browseScreens]). */
    @Test fun everyScreen() = cold { rule.measureRepeated(
        packageName = PACKAGE,
        metrics = listOf(FrameTimingMetric()),
        compilationMode = CompilationMode.Partial(BaselineProfileMode.Require),
        startupMode = StartupMode.COLD,
        iterations = 1,
        setupBlock = { calmHome() },
    ) {
        startToHome()
        browseScreens()
        step("сценарий пройден, дальше — разбор замера")
        assertTrue("приложение закрылось посреди сценария", device.hasObject(By.pkg(PACKAGE)))
    } }
}
