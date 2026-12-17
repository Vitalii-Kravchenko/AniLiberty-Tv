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
 * «Проверка перед релизом» (720p, 1080p, 4K, Android TV 9 с 1 ГБ) — холодный старт до главной
 * и весь путь пультом: ряды главной, релиз, «Каталог», «Расписание». С профилем запуска, как у
 * пользователя после установки. Падение или зависание приложения — провал проверки; числа
 * старта и кадров идут в отчёт workflow (на эмуляторе они медленнее приставки — для сравнения
 * между версиями, а не с целями §8).
 */
@RunWith(AndroidJUnit4::class)
class ReleaseCheck {
    @get:Rule val rule = MacrobenchmarkRule()

    @Test fun fullJourney() = rule.measureRepeated(
        packageName = PACKAGE,
        metrics = listOf(StartupTimingMetric(), FrameTimingMetric()),
        compilationMode = CompilationMode.Partial(BaselineProfileMode.Require),
        startupMode = StartupMode.COLD,
        iterations = 3,
    ) {
        startToHome()
        assertTrue("главная не открылась", device.hasObject(By.textContains("Смотреть")))
        browseHome(rows = 6)
        openRelease()
        browseSections()
        assertTrue("приложение закрылось посреди сценария", device.hasObject(By.pkg(PACKAGE)))
    }
}
