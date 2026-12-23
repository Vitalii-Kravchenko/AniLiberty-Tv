package com.anilibertytv.box.core.datastore

import android.util.Log
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException

/**
 * Файл настроек испорчен (сбой памяти приставки) — начинаем с настроек по умолчанию. Без этого каждое
 * его чтение кончалось бы ошибкой, и приложение падало бы при каждом запуске, пока не сотрут его данные.
 */
internal val ResetBroken = ReplaceFileCorruptionHandler<Preferences> { emptyPreferences() }

/**
 * Запись настройки, которой не страшен заполненный диск: не сохранилась — останется прежнее значение.
 * Обычный `edit` бросает исключение, а поймать его некому: счётчик запусков пишется при каждом старте,
 * и на приставке без свободного места приложение не открывалось бы вовсе.
 *
 * Новое значение DataStore считает в потоке вызвавшего, а записи идут по одной: пока этот поток занят,
 * ждут и все остальные. Поэтому — в фоновом.
 */
suspend fun DataStore<Preferences>.save(change: suspend (MutablePreferences) -> Unit) {
    try {
        withContext(Dispatchers.IO) { edit { change(it) } }
    } catch (e: IOException) {
        Log.w("Prefs", "не сохранилось: ${e.message}")
    }
}
