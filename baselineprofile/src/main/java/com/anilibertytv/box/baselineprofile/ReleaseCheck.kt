package com.anilibertytv.box.baselineprofile

import android.app.ActivityManager
import androidx.benchmark.macro.BaselineProfileMode
import androidx.benchmark.macro.CompilationMode
import androidx.benchmark.macro.FrameTimingMetric
import androidx.benchmark.macro.MacrobenchmarkScope
import androidx.benchmark.macro.StartupMode
import androidx.benchmark.macro.StartupTimingMetric
import androidx.benchmark.macro.junit4.MacrobenchmarkRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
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

    /**
     * Android TV 9 с 1 ГБ: Macrobenchmark узнаёт о запуске из `dumpsys gfxinfo`, а с летящим снегом ответ туда
     * приходит слишком поздно — приложение давно работает, а сценарий не начинается. Проходим его без замера.
     */
    private val small = (InstrumentationRegistry.getInstrumentation().context.getSystemService(ActivityManager::class.java)).let { am ->
        ActivityManager.MemoryInfo().also(am::getMemoryInfo).totalMem < 1_500_000_000L
    }

    private fun unmeasured(name: String, scenario: MacrobenchmarkScope.() -> Unit) = MacrobenchmarkScope(PACKAGE, true).run {
        calmHome()
        killProcess()
        scenario()
        val frames = device.executeShellCommand("dumpsys -t 5 gfxinfo $PACKAGE").lines().map { it.trim() }
        fun of(key: String) = frames.firstOrNull { it.startsWith(key) }?.substringAfter(": ") ?: "?"
        step("| $name (gfxinfo) | — | ${of("50th percentile")} / ${of("90th percentile")} / ${of("99th percentile")} | ${of("Janky frames")} |")
        killProcess()
    }

    /** Холодный старт и ряды главной — ради чисел, трижды. */
    @Test fun startAndHome() = if (small) repeat(3) { unmeasured("startAndHome") { homeRows(::launchPlain) } } else cold { rule.measureRepeated(
        packageName = PACKAGE,
        metrics = listOf(StartupTimingMetric(), FrameTimingMetric()),
        compilationMode = CompilationMode.Partial(BaselineProfileMode.Require),
        startupMode = StartupMode.COLD,
        iterations = 3,
        setupBlock = { calmHome() },
    ) {
        homeRows()
    } }

    private fun launchPlain() { InstrumentationRegistry.getInstrumentation().let { UiDevice.getInstance(it) }.executeShellCommand("am start -W -n $PACKAGE/.MainActivity") }

    private fun MacrobenchmarkScope.homeRows(launch: () -> Unit = { startActivityAndWait() }) {
        startToHome(launch)
        browseHome(rows = 6)
        finished()
    }

    private fun MacrobenchmarkScope.everything(launch: () -> Unit = { startActivityAndWait() }) {
        startToHome(launch)
        browseScreens()
        finished()
    }

    private fun MacrobenchmarkScope.finished() {
        step("сценарий пройден")
        assertTrue("приложение закрылось посреди сценария", device.hasObject(By.pkg(PACKAGE)))
    }

    /** Каждый экран, до которого доходит гость: открылся и загрузился ([browseScreens]). */
    @Test fun everyScreen() = if (small) unmeasured("everyScreen") { everything(::launchPlain) } else cold { rule.measureRepeated(
        packageName = PACKAGE,
        metrics = listOf(FrameTimingMetric()),
        compilationMode = CompilationMode.Partial(BaselineProfileMode.Require),
        startupMode = StartupMode.COLD,
        iterations = 1,
        setupBlock = { calmHome() },
    ) {
        everything()
    } }
}
