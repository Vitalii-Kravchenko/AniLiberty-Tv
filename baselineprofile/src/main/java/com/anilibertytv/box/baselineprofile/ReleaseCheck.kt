package com.anilibertytv.box.baselineprofile

import androidx.benchmark.macro.BaselineProfileMode
import androidx.benchmark.macro.CompilationMode
import androidx.benchmark.macro.FrameTimingMetric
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

    /** Холодный старт и ряды главной — ради чисел, трижды. */
    @Test fun startAndHome() = rule.measureRepeated(
        packageName = PACKAGE,
        metrics = listOf(StartupTimingMetric(), FrameTimingMetric()),
        compilationMode = CompilationMode.Partial(BaselineProfileMode.Require),
        startupMode = StartupMode.COLD,
        iterations = 3,
    ) {
        startToHome()
        browseHome(rows = 6)
        assertTrue("приложение закрылось посреди сценария", device.hasObject(By.pkg(PACKAGE)))
    }

    /** Каждый экран, до которого доходит гость: открылся и загрузился ([browseScreens]). */
    @Test fun everyScreen() = rule.measureRepeated(
        packageName = PACKAGE,
        metrics = listOf(FrameTimingMetric()),
        compilationMode = CompilationMode.Partial(BaselineProfileMode.Require),
        startupMode = StartupMode.COLD,
        iterations = 1,
    ) {
        startToHome()
        browseScreens()
        assertTrue("приложение закрылось посреди сценария", device.hasObject(By.pkg(PACKAGE)))
    }
}
