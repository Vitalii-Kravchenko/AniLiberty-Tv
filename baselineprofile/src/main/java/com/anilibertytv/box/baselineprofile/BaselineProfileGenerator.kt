package com.anilibertytv.box.baselineprofile

import androidx.benchmark.macro.junit4.BaselineProfileRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Снимает Baseline Profile (§6.6, §8): какой код ART компилирует заранее. Записывает классы и
 * методы, которые выполнились на старте и в главных сценариях: заставка, главная, страница
 * релиза, каталог, расписание. Результат — app/src/main/generated/baselineProfiles/.
 */
@RunWith(AndroidJUnit4::class)
class BaselineProfileGenerator {
    @get:Rule val rule = BaselineProfileRule()

    @Test
    fun generate() = rule.collect(packageName = PACKAGE, includeInStartupProfile = true) {
        startToHome()
        browseHome()
        openRelease()
        browseSections()
    }
}
