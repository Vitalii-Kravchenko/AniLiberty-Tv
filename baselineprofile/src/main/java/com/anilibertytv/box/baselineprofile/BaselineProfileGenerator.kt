package com.anilibertytv.box.baselineprofile

import androidx.benchmark.macro.junit4.BaselineProfileRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Снимает Baseline Profile (§6.6, §8): какой код ART компилирует заранее. Записывает классы и
 * методы, которые выполнились в сценариях. Результат — app/src/main/generated/baselineProfiles/.
 */
@RunWith(AndroidJUnit4::class)
class BaselineProfileGenerator {
    @get:Rule val rule = BaselineProfileRule()

    /**
     * Старт и главная. Только они — и в стартовом профиле: по нему код старта кладётся в первый
     * DEX подряд. Раньше туда попадали все экраны, и старт читал с диска лишнее.
     */
    @Test
    fun startup() = rule.collect(packageName = PACKAGE, maxIterations = 6, includeInStartupProfile = true) {
        startToHome()
    }

    /** Остальные экраны: код библиотек (сетки, поля, плеер), которого нет в ручном baseline-prof.txt. */
    @Test
    fun screens() = rule.collect(packageName = PACKAGE, maxIterations = 3, stableIterations = 2) {
        startToHome()
        browseHome()
        browseScreens()
    }
}
