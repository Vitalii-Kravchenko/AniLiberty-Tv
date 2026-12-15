package com.anilibertytv.box.core.datastore

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.anilibertytv.shared.mirror.MirrorStore
import kotlinx.coroutines.flow.first

val Context.appPrefs by preferencesDataStore(name = "app")

/** Последнее рабочее зеркало API хранится в DataStore и переживает перезапуск. */
class DataStoreMirrorStore(private val context: Context) : MirrorStore {
    private val key = stringPreferencesKey("last_mirror")

    override suspend fun lastWorking(): String? = context.appPrefs.data.first()[key]

    override suspend fun saveLastWorking(baseUrl: String) {
        context.appPrefs.edit { it[key] = baseUrl }
    }
}
