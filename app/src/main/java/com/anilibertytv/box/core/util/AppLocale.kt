package com.anilibertytv.box.core.util

import android.content.Context
import android.content.res.Configuration
import android.os.LocaleList
import java.util.Locale

/**
 * Приложение только на русском (PLAN.md, §3.4). Язык закреплён, чтобы на приставке
 * с английским или другим языком множественное число («2 эпизода»), даты
 * и тексты библиотек (плеер, системные подсказки) всё равно были русскими.
 */
object AppLocale {
    val RU: Locale = Locale.forLanguageTag("ru")

    fun wrap(base: Context): Context {
        Locale.setDefault(RU)
        val config = Configuration(base.resources.configuration)
        config.setLocales(LocaleList(RU))
        return base.createConfigurationContext(config)
    }
}
