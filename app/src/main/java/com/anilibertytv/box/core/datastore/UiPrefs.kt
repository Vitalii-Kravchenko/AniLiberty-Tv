package com.anilibertytv.box.core.datastore

import androidx.annotation.StringRes
import com.anilibertytv.box.R
import android.content.Context
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.booleanPreferencesKey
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

/**
 * «Частота экрана как у видео» (§14 п.1): «Как в системе» — по настройке Google TV
 * «Соответствие частоте кадров»; «Всегда» — переключаем сами; «Выключено» — не трогаем.
 */
enum class FrameRateMatch(@StringRes val label: Int) {
    System(R.string.pref_framerate_system), Always(R.string.pref_framerate_always), Off(R.string.pref_framerate_off),
}

/** «Кадры при перемотке» (§14.1 п.8): «Авто» — по памяти приставки и режиму анимаций. */
enum class SeekPreviewPref(@StringRes val label: Int) {
    Auto(R.string.pref_seek_preview_auto), On(R.string.pref_seek_preview_on), Off(R.string.pref_seek_preview_off),
}

data class PlayerSettings(
    val quality: Quality? = null,
    val speed: Float = 1f,
    val autoNext: Boolean = true,
    val skipOpening: SkipMode = SkipMode.Manual,
    val skipEnding: SkipMode = SkipMode.Manual,
    val pauseScreensaver: Boolean = true,
    /** «Заполнить экран»: плеер открывается в режиме «Заполнить» вместо «Вписать». */
    val fillScreen: Boolean = false,
    /** «Шаг перемотки» ← / → в секундах. */
    val seekStepSec: Int = 10,
    /** «Показывать время окончания»: «закончится в 23:41» справа от шкалы. */
    val showEndTime: Boolean = false,
    /** Отсчёт перед следующим эпизодом, секунды. */
    val nextCountdownSec: Int = 10,
    /** «Моментальный автопропуск» — без отсчёта 5 с. */
    val instantSkip: Boolean = false,
    /** Частота экрана под видео (§14 п.1). */
    val frameRate: FrameRateMatch = FrameRateMatch.System,
    /** «Туннельный режим» (эксперимент, §14 п.5): видео из декодера сразу на экран. */
    val tunneling: Boolean = false,
    val seekPreview: SeekPreviewPref = SeekPreviewPref.Auto,
) {
    companion object {
        val SEEK_STEPS = listOf(5, 10, 15, 30)
        val COUNTDOWNS = listOf(5, 10, 15)
    }
}

/** «Клавиатура» (§3.6): своя или системная сразу. */
enum class KeyboardPref(@StringRes val label: Int) { Own(R.string.pref_kb_own), System(R.string.pref_kb_system) }

/** Клавиатура и голос для экранов ввода (поиск, вход, формы аккаунта). */
data class InputPrefs(val keyboard: KeyboardPref = KeyboardPref.Own, val voice: VoicePref = VoicePref.Auto)

val LocalInputPrefs = androidx.compose.runtime.staticCompositionLocalOf { InputPrefs() }

/** «Голосовой ввод» (§3.6). */
enum class VoicePref(@StringRes val label: Int, @StringRes val text: Int) {
    Auto(R.string.pref_voice_auto, R.string.pref_voice_auto_text),
    SystemOnly(R.string.pref_voice_system, R.string.pref_voice_system_text),
    Off(R.string.pref_voice_off, R.string.pref_voice_off_text),
}

/** «Размер текста» (§3.7 п.8): «Крупный» — системный × 1,2, вместе не больше 130%. */
enum class TextSize(@StringRes val label: Int, val factor: Float) {
    Standard(R.string.text_standard, 1f),
    Large(R.string.text_large, 1.2f),
}

/** «Заставка» (§7.5, макет 34): стиль заставки телевизора; «Выключена» — только внутри приложения. */
enum class ScreensaverStyle(@StringRes val label: Int, @StringRes val text: Int) {
    Posters(R.string.saver_posters, R.string.saver_posters_text),
    Wall(R.string.saver_wall, R.string.saver_wall_text),
    Frames(R.string.saver_frames, R.string.saver_frames_text),
    Rotate(R.string.saver_rotate, R.string.saver_rotate_text),
    Off(R.string.saver_off, R.string.saver_off_text),
}

/** Ряды главной (§7.5 «Главная страница»): порядок по умолчанию. */
enum class HomeRow(@StringRes val label: Int) {
    Continue(R.string.home_row_continue),
    Latest(R.string.home_row_latest),
    Today(R.string.home_row_today),
    NewEpisodes(R.string.home_row_new_episodes),
    Videos(R.string.home_row_videos),
    Season(R.string.home_row_season_short),
    FavoriteUpdates(R.string.home_row_favorites),
    Recommended(R.string.home_row_recommended),
    Franchises(R.string.home_row_franchises),
    Genres(R.string.home_row_genres),
    /** Скачанное на приставку: только без интернета и всегда первым, поэтому в настройках его нет (§5.6). */
    Downloads(R.string.download_title),
    ;

    companion object {
        /** «Continue,Latest,-Today,…»: минус — ряд скрыт. Незнакомые пропускаем, новые ряды — в конец. */
        fun decode(raw: String?): List<Pair<HomeRow, Boolean>> {
            val entries = entries - Downloads
            val saved = raw.orEmpty().split(',').mapNotNull { t ->
                val hidden = t.startsWith("-")
                entries.firstOrNull { it.name == t.removePrefix("-") }?.let { it to !hidden }
            }.distinctBy { it.first }
            return saved + entries.filter { r -> saved.none { it.first == r } }.map { it to true }
        }

        fun encode(rows: List<Pair<HomeRow, Boolean>>): String =
            rows.joinToString(",") { (r, shown) -> if (shown) r.name else "-" + r.name }
    }
}

/** «Время года» (§16): по дате приставки или всегда одно. */
enum class SeasonChoice(@StringRes val label: Int, @StringRes val text: Int) {
    Calendar(R.string.season_calendar, R.string.season_calendar_text),
    Winter(R.string.season_winter, R.string.season_winter_text),
    Spring(R.string.season_spring, R.string.season_spring_text),
    Summer(R.string.season_summer, R.string.season_summer_text),
    Autumn(R.string.season_autumn, R.string.season_autumn_text),
}

/** «Главная страница» и «Интерфейс» (§7.5), кроме уже отдельных «Анимаций» и полей экрана. */
data class UiSettings(
    val homeRows: List<Pair<HomeRow, Boolean>> = HomeRow.decode(null),
    /** Объявления проекта в баннере (реклама с «Реклама» и erid — по настройкам «Реклама»). */
    val projectPromos: Boolean = true,
    val keyboard: KeyboardPref = KeyboardPref.Own,
    val voice: VoicePref = VoicePref.Auto,
    val textSize: TextSize = TextSize.Standard,
    val screensaver: ScreensaverStyle = ScreensaverStyle.Posters,
    /** «Сезонное оформление» и «Время года» (§16). */
    val seasonal: Boolean = true,
    val season: SeasonChoice = SeasonChoice.Calendar,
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
        val tvChannel = booleanPreferencesKey("ui_tv_channel")
        val quality = stringPreferencesKey("pl_quality")
        val downloadQuality = stringPreferencesKey("download_quality")
        val speed = floatPreferencesKey("pl_speed")
        val autoNext = booleanPreferencesKey("pl_auto_next")
        val skipOp = stringPreferencesKey("pl_skip_op")
        val skipEd = stringPreferencesKey("pl_skip_ed")
        val pauseSaver = booleanPreferencesKey("pl_pause_saver")
        val searchHistory = stringPreferencesKey("search_history")
        val searchLatin = booleanPreferencesKey("search_latin")
        val fill = booleanPreferencesKey("pl_fill")
        val seekStep = intPreferencesKey("pl_seek_step")
        val endTime = booleanPreferencesKey("pl_end_time")
        val countdown = intPreferencesKey("pl_countdown")
        val skipInstant = booleanPreferencesKey("pl_skip_instant")
        val frameRate = stringPreferencesKey("pl_frame_rate")
        val screenMode = stringPreferencesKey("pl_screen_mode")
        val tunneling = booleanPreferencesKey("pl_tunneling")
        val seekPreview = stringPreferencesKey("pl_seek_preview")
        val homeRows = stringPreferencesKey("home_rows")
        val promos = booleanPreferencesKey("home_promos")
        val keyboard = stringPreferencesKey("ui_keyboard")
        val voice = stringPreferencesKey("ui_voice")
        val textSize = stringPreferencesKey("ui_text_size")
        val saver = stringPreferencesKey("ui_screensaver")
        val seasonal = booleanPreferencesKey("ui_seasonal")
        val season = stringPreferencesKey("ui_season")
        val seasonAsked = booleanPreferencesKey("ui_season_asked")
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

    /** Канал «AniLiberty: новые серии» на главном экране телевизора (§6.6): по умолчанию включён. */
    val tvChannel: Flow<Boolean> = context.appPrefs.data.map { it[K.tvChannel] != false }
    suspend fun setTvChannel(v: Boolean) = edit { it[K.tvChannel] = v }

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

    /** Убрать карточки: releaseId → до какого времени просмотра. */
    suspend fun hideWatchNext(items: Map<Int, Long>) = edit { p ->
        val old = p[K.watchNextHidden].orEmpty().associateBy { it.substringBefore(':') }
        // храним последние 200 релизов: старые записи уже не нужны, а набор не растёт без конца
        val merged = old + items.entries.associate { (id, at) -> id.toString() to "$id:$at" }
        p[K.watchNextHidden] = merged.values.sortedByDescending { it.substringAfter(':').toLongOrNull() ?: 0 }.take(200).toSet()
    }

    val player: Flow<PlayerSettings> = context.appPrefs.data.map { p ->
        val instant = p[K.skipInstant] == true
        fun skip(raw: String?): SkipMode {
            val on = raw?.let { runCatching { SkipMode.valueOf(it) }.getOrNull() }?.let { it != SkipMode.Manual } == true
            return if (!on) SkipMode.Manual else if (instant) SkipMode.Instant else SkipMode.Countdown
        }
        PlayerSettings(
            quality = p[K.quality]?.let { runCatching { Quality.valueOf(it) }.getOrNull() },
            speed = p[K.speed] ?: 1f,
            autoNext = p[K.autoNext] ?: true,
            skipOpening = skip(p[K.skipOp]),
            skipEnding = skip(p[K.skipEd]),
            pauseScreensaver = p[K.pauseSaver] ?: true,
            fillScreen = p[K.fill] == true,
            seekStepSec = p[K.seekStep]?.takeIf { it in PlayerSettings.SEEK_STEPS } ?: 10,
            showEndTime = p[K.endTime] == true,
            nextCountdownSec = p[K.countdown]?.takeIf { it in PlayerSettings.COUNTDOWNS } ?: 10,
            instantSkip = instant,
            frameRate = p[K.frameRate]?.let { runCatching { FrameRateMatch.valueOf(it) }.getOrNull() } ?: FrameRateMatch.System,
            tunneling = p[K.tunneling] == true,
            seekPreview = p[K.seekPreview]?.let { runCatching { SeekPreviewPref.valueOf(it) }.getOrNull() } ?: SeekPreviewPref.Auto,
        )
    }.distinctUntilChanged()

    suspend fun setSkipOpening(on: Boolean) = edit { it[K.skipOp] = (if (on) SkipMode.Countdown else SkipMode.Manual).name }
    suspend fun setSkipEnding(on: Boolean) = edit { it[K.skipEd] = (if (on) SkipMode.Countdown else SkipMode.Manual).name }
    suspend fun setSkipInstant(on: Boolean) = edit { it[K.skipInstant] = on }
    suspend fun setAutoNext(on: Boolean) = edit { it[K.autoNext] = on }
    suspend fun setNextCountdown(sec: Int) = edit { it[K.countdown] = sec }
    suspend fun setFillScreen(on: Boolean) = edit { it[K.fill] = on }
    suspend fun setSeekStep(sec: Int) = edit { it[K.seekStep] = sec }
    suspend fun setShowEndTime(on: Boolean) = edit { it[K.endTime] = on }
    suspend fun setPauseScreensaver(on: Boolean) = edit { it[K.pauseSaver] = on }
    suspend fun setFrameRate(v: FrameRateMatch) = edit { it[K.frameRate] = v.name }

    /** Какой режим экрана выбрали для этого телевизора в прошлый раз (AppScreen). */
    suspend fun screenMode(): String? = context.appPrefs.data.first()[K.screenMode]
    suspend fun setScreenMode(v: String) = edit { it[K.screenMode] = v }

    suspend fun setTunneling(on: Boolean) = edit { it[K.tunneling] = on }
    suspend fun setSeekPreview(v: SeekPreviewPref) = edit { it[K.seekPreview] = v.name }

    val ui: Flow<UiSettings> = context.appPrefs.data.map { p ->
        UiSettings(
            homeRows = HomeRow.decode(p[K.homeRows]),
            projectPromos = p[K.promos] != false,
            keyboard = p[K.keyboard]?.let { runCatching { KeyboardPref.valueOf(it) }.getOrNull() } ?: KeyboardPref.Own,
            voice = p[K.voice]?.let { runCatching { VoicePref.valueOf(it) }.getOrNull() } ?: VoicePref.Auto,
            textSize = p[K.textSize]?.let { runCatching { TextSize.valueOf(it) }.getOrNull() } ?: TextSize.Standard,
            screensaver = p[K.saver]?.let { runCatching { ScreensaverStyle.valueOf(it) }.getOrNull() } ?: ScreensaverStyle.Posters,
            seasonal = p[K.seasonal] ?: true,
            season = p[K.season]?.let { runCatching { SeasonChoice.valueOf(it) }.getOrNull() } ?: SeasonChoice.Calendar,
        )
    }.distinctUntilChanged()

    suspend fun setHomeRows(rows: List<Pair<HomeRow, Boolean>>) = edit { it[K.homeRows] = HomeRow.encode(rows) }
    suspend fun setProjectPromos(on: Boolean) = edit { it[K.promos] = on }
    suspend fun setKeyboard(v: KeyboardPref) = edit { it[K.keyboard] = v.name }
    suspend fun setVoice(v: VoicePref) = edit { it[K.voice] = v.name }
    suspend fun setTextSize(v: TextSize) = edit { it[K.textSize] = v.name }
    suspend fun setScreensaver(v: ScreensaverStyle) = edit { it[K.saver] = v.name }
    suspend fun setSeasonal(on: Boolean) = edit { it[K.seasonal] = on }
    suspend fun setSeason(v: SeasonChoice) = edit { it[K.season] = v.name }

    /** Рассказали ли про сезонное оформление (§3.8): до 1.0 его не было, поэтому после обновления — тоже «нет». */
    suspend fun seasonAsked(): Boolean = context.appPrefs.data.first()[K.seasonAsked] == true

    /** Ответ и отметка о нём — одной записью: выключенное оформление не «забудется», если приложение закроют. */
    suspend fun answerSeason(keep: Boolean) = edit { it[K.seasonAsked] = true; it[K.seasonal] = keep }

    suspend fun playerNow(): PlayerSettings = player.first()

    /** Качество, выбранное в плеере, становится качеством по умолчанию (null — «Авто»). */
    suspend fun setQuality(q: Quality?) = edit { if (q == null) it.remove(K.quality) else it[K.quality] = q.name }

    /** «Качество загрузки» (§5.6): null — «Как в плеере». */
    suspend fun downloadQuality(): Quality? = context.appPrefs.data.first()[K.downloadQuality]?.let { runCatching { Quality.valueOf(it) }.getOrNull() }
    suspend fun setDownloadQuality(q: Quality?) = edit { if (q == null) it.remove(K.downloadQuality) else it[K.downloadQuality] = q.name }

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
        context.appPrefs.save { block(it) }
    }
}
