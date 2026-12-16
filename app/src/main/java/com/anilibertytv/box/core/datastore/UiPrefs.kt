package com.anilibertytv.box.core.datastore

import androidx.annotation.StringRes
import com.anilibertytv.box.R
import android.content.Context
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import com.anilibertytv.box.core.designsystem.AnimationMode
import com.anilibertytv.shared.input.SearchHistory
import com.anilibertytv.shared.player.Quality
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

/** «Поля экрана» (PLAN §3.7 п.7, макет 28): отступ интерфейса от краёв в долях экрана. */
enum class Overscan(@StringRes val label: Int, val percent: String, val fraction: Float) {
    None(R.string.overscan_none, "0%", 0f),
    Small(R.string.overscan_small, "2,5%", 0.025f),
    Large(R.string.overscan_large, "5%", 0.05f),
}

/** Пропуск опенингов и эндингов (§5.2, «Настройки → Опенинги и эндинги»). */
enum class SkipMode { Manual, Countdown, Instant }

data class PlayerSettings(
    val quality: Quality? = null,
    val speed: Float = 1f,
    val autoNext: Boolean = true,
    val skipOpening: SkipMode = SkipMode.Manual,
    val skipEnding: SkipMode = SkipMode.Manual,
    val pauseScreensaver: Boolean = true,
)

/** Настройки интерфейса и плеера и состояние первого запуска (§3.8). */
class UiPrefs(private val context: Context) {
    private object K {
        val overscan = stringPreferencesKey("ui_overscan")
        val overscanAsked = booleanPreferencesKey("ui_overscan_asked")
        val animations = stringPreferencesKey("ui_animations")
        val animationsSlow = booleanPreferencesKey("ui_animations_slow")
        val launches = intPreferencesKey("ui_launches")
        val loginHintHidden = booleanPreferencesKey("ui_login_hint_hidden")
        val scheduleMine = booleanPreferencesKey("ui_schedule_mine")
        val watchNext = booleanPreferencesKey("ui_watch_next")
        val watchNextHidden = stringSetPreferencesKey("ui_watch_next_hidden")
        val quality = stringPreferencesKey("pl_quality")
        val speed = floatPreferencesKey("pl_speed")
        val autoNext = booleanPreferencesKey("pl_auto_next")
        val skipOp = stringPreferencesKey("pl_skip_op")
        val skipEd = stringPreferencesKey("pl_skip_ed")
        val pauseSaver = booleanPreferencesKey("pl_pause_saver")
        val searchHistory = stringPreferencesKey("search_history")
        val searchLatin = booleanPreferencesKey("search_latin")
    }

    val overscan: Flow<Overscan> = context.appPrefs.data
        .map { p -> p[K.overscan]?.let { runCatching { Overscan.valueOf(it) }.getOrNull() } ?: Overscan.None }
        .distinctUntilChanged()

    suspend fun setOverscan(v: Overscan) = edit { it[K.overscan] = v.name }

    /** «Анимации» (§3.5 п.10): null — «Авто» (по приставке). */
    val animations: Flow<AnimationMode?> = context.appPrefs.data
        .map { p -> p[K.animations]?.let { runCatching { AnimationMode.valueOf(it) }.getOrNull() } }
        .distinctUntilChanged()

    suspend fun setAnimations(v: AnimationMode?) = edit { if (v == null) it.remove(K.animations) else it[K.animations] = v.name }

    /** Приставка не успевала за «Полными» (JankStats): «Авто» здесь — «Упрощённые». */
    val animationsSlow: Flow<Boolean> = context.appPrefs.data.map { it[K.animationsSlow] == true }.distinctUntilChanged()
    suspend fun setAnimationsSlow(v: Boolean) = edit { it[K.animationsSlow] = v }

    /** Калибровка: ←/→ сразу меняют поля на живом интерфейсе, но сохраняет только OK (макет 28). */
    val overscanPreview = MutableStateFlow<Overscan?>(null)

    suspend fun overscanAsked(): Boolean = context.appPrefs.data.first()[K.overscanAsked] == true
    suspend fun setOverscanAsked() = edit { it[K.overscanAsked] = true }

    /** Счётчик запусков: подсказка о входе — со второго (§3.8). Возвращает номер этого запуска. */
    suspend fun countLaunch(): Int {
        var n = 0
        edit { n = (it[K.launches] ?: 0) + 1; it[K.launches] = n }
        return n
    }

    val loginHintHidden: Flow<Boolean> = context.appPrefs.data.map { it[K.loginHintHidden] == true }
    suspend fun setLoginHintHidden(v: Boolean) = edit { it[K.loginHintHidden] = v }

    /** Чип «Только мои» в расписании (§4.9): состояние запоминается. */
    val scheduleMineOnly: Flow<Boolean> = context.appPrefs.data.map { it[K.scheduleMine] == true }
    suspend fun setScheduleMineOnly(v: Boolean) = edit { it[K.scheduleMine] = v }

    /** «Продолжить просмотр» в Google TV» (§6.6, §7.5): по умолчанию включено. */
    val watchNext: Flow<Boolean> = context.appPrefs.data.map { it[K.watchNext] != false }
    suspend fun setWatchNext(v: Boolean) = edit { it[K.watchNext] = v }

    /**
     * Релизы, чьи карточки зритель убрал с главного экрана Google TV (или вышел из аккаунта):
     * id релиза → когда. Карточка вернётся, только если релиз снова начнут смотреть.
     */
    val watchNextHidden: Flow<Map<Int, Long>> = context.appPrefs.data.map { p ->
        p[K.watchNextHidden].orEmpty().mapNotNull { e ->
            val id = e.substringBefore(':').toIntOrNull() ?: return@mapNotNull null
            val at = e.substringAfter(':').toLongOrNull() ?: return@mapNotNull null
            id to at
        }.toMap()
    }

    suspend fun hideWatchNext(releaseIds: Collection<Int>, atMs: Long) = edit { p ->
        val old = p[K.watchNextHidden].orEmpty().associateBy { it.substringBefore(':') }
        // храним последние 200 релизов: старые записи уже не нужны, а набор не растёт без конца
        val merged = old + releaseIds.associate { it.toString() to "$it:$atMs" }
        p[K.watchNextHidden] = merged.values.sortedByDescending { it.substringAfter(':').toLongOrNull() ?: 0 }.take(200).toSet()
    }

    val player: Flow<PlayerSettings> = context.appPrefs.data.map { p ->
        PlayerSettings(
            quality = p[K.quality]?.let { runCatching { Quality.valueOf(it) }.getOrNull() },
            speed = p[K.speed] ?: 1f,
            autoNext = p[K.autoNext] ?: true,
            skipOpening = p[K.skipOp]?.let { runCatching { SkipMode.valueOf(it) }.getOrNull() } ?: SkipMode.Manual,
            skipEnding = p[K.skipEd]?.let { runCatching { SkipMode.valueOf(it) }.getOrNull() } ?: SkipMode.Manual,
            pauseScreensaver = p[K.pauseSaver] ?: true,
        )
    }.distinctUntilChanged()

    suspend fun playerNow(): PlayerSettings = player.first()

    /** Качество, выбранное в плеере, становится качеством по умолчанию (null — «Авто»). */
    suspend fun setQuality(q: Quality?) = edit { if (q == null) it.remove(K.quality) else it[K.quality] = q.name }

    /** Скорость одна для всех эпизодов, как на сайте. */
    suspend fun setSpeed(v: Float) = edit { it[K.speed] = v }

    /** История поиска (§3.6): до 20 запросов, только на устройстве. */
    val searchHistory: Flow<List<String>> = context.appPrefs.data
        .map { SearchHistory.decode(it[K.searchHistory]) }
        .distinctUntilChanged()

    suspend fun updateSearchHistory(change: (List<String>) -> List<String>) =
        edit { it[K.searchHistory] = SearchHistory.encode(change(SearchHistory.decode(it[K.searchHistory]))) }

    /** Последний язык клавиатуры в поиске: true — QWERTY. */
    suspend fun searchLatin(): Boolean = context.appPrefs.data.first()[K.searchLatin] == true
    suspend fun setSearchLatin(v: Boolean) = edit { it[K.searchLatin] = v }

    private suspend fun edit(block: (MutablePreferences) -> Unit) {
        context.appPrefs.edit { block(it) }
    }
}
