package com.anilibertytv.box.baselineprofile

import androidx.benchmark.macro.BaselineProfileMode
import androidx.benchmark.macro.CompilationMode
import androidx.benchmark.macro.FrameTimingMetric
import androidx.benchmark.macro.StartupMode
import androidx.benchmark.macro.StartupTimingMetric
import androidx.benchmark.macro.junit4.MacrobenchmarkRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Замеры §8 на приставке: холодный старт < 2 с; кадры при прокрутке главной — P90 < 12 мс,
 * P99 < 16 мс. Каждый замер — без профиля и с профилем, чтобы видеть, что он даёт.
 */
@RunWith(AndroidJUnit4::class)
class StartupBenchmark {
    @get:Rule val rule = MacrobenchmarkRule()

    private fun startup(mode: CompilationMode) = rule.measureRepeated(
        packageName = PACKAGE,
        metrics = listOf(StartupTimingMetric()),
        compilationMode = mode,
        startupMode = StartupMode.COLD,
        iterations = 5,
    ) {
        pressHome()
        startActivityAndWait()
    }

    @Test fun startupNoProfile() = startup(CompilationMode.None())

    @Test fun startupWithProfile() = startup(CompilationMode.Partial(BaselineProfileMode.Require))
}

@RunWith(AndroidJUnit4::class)
class HomeScrollBenchmark {
    @get:Rule val rule = MacrobenchmarkRule()

    private fun scroll(mode: CompilationMode) = rule.measureRepeated(
        packageName = PACKAGE,
        metrics = listOf(FrameTimingMetric()),
        compilationMode = mode,
        startupMode = StartupMode.WARM,
        iterations = 5,
        setupBlock = { startToHome() },
    ) {
        browseHome(rows = 8)
    }

    @Test fun homeNoProfile() = scroll(CompilationMode.None())

    @Test fun homeWithProfile() = scroll(CompilationMode.Partial(BaselineProfileMode.Require))
}
