package com.anilibertytv.box.core.util

import android.content.ComponentCallbacks2

/**
 * Сигналы системы о памяти (§14 п.3). Картинки Coil чистит сам (свой onTrimMemory и урезанный
 * кеш в фоне, см. AniLibertyApp); здесь — что держим мы: справочники в памяти, плейлисты
 * «Серий заранее» и открытые соединения.
 */
enum class TrimAction {
    /** Ничего: памяти хватает. */
    None,
    /** Сбросить свои кеши в памяти — всё нужное снова прочитается с диска. */
    Caches,
    /** Ещё и закрыть простаивающие соединения: приложение в фоне и может быть выгружено. */
    All,
}

object MemoryTrim {
    @Suppress("DEPRECATION") // RUNNING_* приходят только до Android 14, но там они и нужны
    fun action(level: Int): TrimAction = when {
        level >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND -> TrimAction.All
        level >= ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN -> TrimAction.Caches
        level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW -> TrimAction.Caches
        else -> TrimAction.None
    }
}
