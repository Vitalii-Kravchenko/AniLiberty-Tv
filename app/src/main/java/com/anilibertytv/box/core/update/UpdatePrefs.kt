package com.anilibertytv.box.core.update

import android.content.Context
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import com.anilibertytv.box.core.datastore.appPrefs
import com.anilibertytv.box.core.datastore.save
import com.anilibertytv.shared.update.UpdateChannel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

/** Настройки обновлений (раздел «О приложении»). */
data class UpdateSettings(
    val autoCheck: Boolean = true,
    val autoDownload: Boolean = true,
    val channel: UpdateChannel = UpdateChannel.Stable,
)

class UpdatePrefs(private val context: Context) {
    private object K {
        val autoCheck = booleanPreferencesKey("upd_auto_check")
        val autoDownload = booleanPreferencesKey("upd_auto_download")
        val channel = stringPreferencesKey("upd_channel")
        val skipped = intPreferencesKey("upd_skipped")
        val lastCheck = longPreferencesKey("upd_last_check")
        val snoozeUntil = longPreferencesKey("upd_snooze_until")
        val snoozedVersion = intPreferencesKey("upd_snoozed_version")
        val known = intPreferencesKey("upd_known_version")
        val lastRunVersion = intPreferencesKey("upd_last_run_version")
    }

    val settings: Flow<UpdateSettings> = context.appPrefs.data.map { p ->
        UpdateSettings(
            autoCheck = p[K.autoCheck] ?: true,
            autoDownload = p[K.autoDownload] ?: true,
            channel = p[K.channel]?.let { runCatching { UpdateChannel.valueOf(it) }.getOrNull() } ?: UpdateChannel.Stable,
        )
    }

    suspend fun settingsNow(): UpdateSettings = settings.first()
    suspend fun setAutoCheck(v: Boolean) = edit { it[K.autoCheck] = v }
    suspend fun setAutoDownload(v: Boolean) = edit { it[K.autoDownload] = v }
    suspend fun setChannel(v: UpdateChannel) = edit { it[K.channel] = v.name }

    suspend fun skipped(): Int = get(K.skipped) ?: 0
    suspend fun setSkipped(code: Int) = edit { it[K.skipped] = code }
    suspend fun lastCheck(): Long = get(K.lastCheck) ?: 0L
    suspend fun setLastCheck(t: Long) = edit { it[K.lastCheck] = t }
    suspend fun snoozeUntil(): Long = get(K.snoozeUntil) ?: 0L
    suspend fun setSnoozeUntil(t: Long) = edit { it[K.snoozeUntil] = t }

    /** «Позже» нажали для этой версии; более новую покажем, не дожидаясь конца суток. */
    suspend fun snoozedVersion(): Int = get(K.snoozedVersion) ?: 0
    suspend fun snooze(until: Long, version: Int) = edit { it[K.snoozeUntil] = until; it[K.snoozedVersion] = version }

    /** Последняя версия, которую нашла проверка (в том числе фоновая); 0 — новее не было. */
    suspend fun knownVersion(): Int = get(K.known) ?: 0
    suspend fun setKnownVersion(code: Int) = edit { it[K.known] = code }

    /** Возвращает версию прошлого запуска и запоминает текущую. */
    suspend fun swapLastRunVersion(current: Int): Int {
        var previous = 0
        edit { previous = it[K.lastRunVersion] ?: 0; it[K.lastRunVersion] = current }
        return previous
    }

    private suspend fun <T> get(key: Preferences.Key<T>): T? = context.appPrefs.data.first()[key]
    private suspend fun edit(block: (androidx.datastore.preferences.core.MutablePreferences) -> Unit) {
        context.appPrefs.save { block(it) }
    }
}
