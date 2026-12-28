package com.anilibertytv.box.feature.settings

import com.anilibertytv.box.feature.seasonal.LocalSeason
import com.anilibertytv.box.core.datastore.SeasonChoice
import androidx.compose.ui.platform.LocalContext
import com.anilibertytv.box.core.datastore.SeekPreviewPref
import android.content.Context
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.tv.material3.Text
import com.anilibertytv.box.R
import com.anilibertytv.box.core.datastore.HomeRow
import com.anilibertytv.box.core.datastore.KeyboardPref
import com.anilibertytv.box.core.datastore.FrameRateMatch
import com.anilibertytv.box.core.datastore.PlayerSettings
import com.anilibertytv.box.core.datastore.TextSize
import com.anilibertytv.box.core.datastore.ScreensaverStyle
import com.anilibertytv.box.BuildConfig
import com.anilibertytv.box.feature.screensaver.ScreensaverDream
import com.anilibertytv.box.core.datastore.UiPrefs
import com.anilibertytv.box.core.datastore.UiSettings
import com.anilibertytv.box.core.datastore.VoicePref
import com.anilibertytv.box.core.designsystem.followFocus
import com.anilibertytv.box.core.designsystem.AppColors
import com.anilibertytv.box.core.designsystem.AppDimens
import com.anilibertytv.box.core.designsystem.AppType
import com.anilibertytv.box.core.designsystem.edgeKeys
import com.anilibertytv.box.core.designsystem.RowTrailing
import com.anilibertytv.box.core.designsystem.SectionHeader
import com.anilibertytv.box.core.designsystem.SettingsRow
import com.anilibertytv.box.core.designsystem.requestFocusAfterFrame
import com.anilibertytv.box.feature.common.SideSheet
import com.anilibertytv.box.feature.player.Speeds
import com.anilibertytv.box.feature.player.speedLabel
import com.anilibertytv.shared.player.Quality
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/** Что разделам «Плеер», «Опенинги», «Автовоспроизведение», «Главная» и «Интерфейс» нужно знать. */
@Immutable
data class PrefsState(
    val player: PlayerSettings = PlayerSettings(),
    val ui: UiSettings = UiSettings(),
    /** Подсказка о входе на главной не скрыта. */
    val loginHint: Boolean = true,
    /** Название системной клавиатуры («Gboard»), если удалось узнать. */
    val systemKeyboard: String? = null,
)

interface PrefsActions {
    fun setQuality(q: Quality?) {}
    fun setSpeed(v: Float) {}
    fun setFill(on: Boolean) {}
    fun setSeekStep(sec: Int) {}
    fun setEndTime(on: Boolean) {}
    fun setFrameRate(v: FrameRateMatch) {}
    fun setTunneling(on: Boolean) {}
    fun setSeekPreview(v: SeekPreviewPref) {}
    fun setSkipOpening(on: Boolean) {}
    fun setSkipEnding(on: Boolean) {}
    fun setSkipInstant(on: Boolean) {}
    fun setAutoNext(on: Boolean) {}
    fun setCountdown(sec: Int) {}
    fun setLoginHint(on: Boolean) {}
    fun setPromos(on: Boolean) {}
    fun setHomeRows(rows: List<Pair<HomeRow, Boolean>>) {}
    fun setTextSize(v: TextSize) {}
    fun setKeyboard(v: KeyboardPref) {}
    fun setVoice(v: VoicePref) {}
    fun setPauseSaver(on: Boolean) {}
    fun setScreensaver(v: ScreensaverStyle) {}
    fun setSeasonal(on: Boolean) {}
    fun setSeason(v: SeasonChoice) {}
}

object NoPrefsActions : PrefsActions

@HiltViewModel
class AppPrefsViewModel @Inject constructor(
    private val prefs: UiPrefs,
    @ApplicationContext context: Context,
) : ViewModel(), PrefsActions {
    private val ime = systemKeyboardName(context)

    val state: StateFlow<PrefsState> = combine(prefs.player, prefs.ui, prefs.loginHintHidden) { p, u, hidden ->
        PrefsState(p, u, !hidden, ime)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), PrefsState(systemKeyboard = ime))

    private fun save(block: suspend UiPrefs.() -> Unit) {
        viewModelScope.launch { prefs.block() }
    }

    override fun setQuality(q: Quality?) = save { setQuality(q) }
    override fun setSpeed(v: Float) = save { setSpeed(v) }
    override fun setFill(on: Boolean) = save { setFillScreen(on) }
    override fun setSeekStep(sec: Int) = save { setSeekStep(sec) }
    override fun setEndTime(on: Boolean) = save { setShowEndTime(on) }
    override fun setFrameRate(v: FrameRateMatch) = save { setFrameRate(v) }
    override fun setTunneling(on: Boolean) = save { setTunneling(on) }
    override fun setSeekPreview(v: SeekPreviewPref) = save { setSeekPreview(v) }
    override fun setSkipOpening(on: Boolean) = save { setSkipOpening(on) }
    override fun setSkipEnding(on: Boolean) = save { setSkipEnding(on) }
    override fun setSkipInstant(on: Boolean) = save { setSkipInstant(on) }
    override fun setAutoNext(on: Boolean) = save { setAutoNext(on) }
    override fun setCountdown(sec: Int) = save { setNextCountdown(sec) }
    override fun setLoginHint(on: Boolean) = save { setLoginHintHidden(!on) }
    override fun setPromos(on: Boolean) = save { setProjectPromos(on) }
    override fun setHomeRows(rows: List<Pair<HomeRow, Boolean>>) = save { setHomeRows(rows) }
    override fun setTextSize(v: TextSize) = save { setTextSize(v) }
    override fun setKeyboard(v: KeyboardPref) = save { setKeyboard(v) }
    override fun setVoice(v: VoicePref) = save { setVoice(v) }
    override fun setPauseSaver(on: Boolean) = save { setPauseScreensaver(on) }
    override fun setScreensaver(v: ScreensaverStyle) = save { setScreensaver(v) }
    override fun setSeasonal(on: Boolean) = save { setSeasonal(on) }
    override fun setSeason(v: SeasonChoice) = save { setSeason(v) }

    private companion object {
        /** Подпись системной клавиатуры по умолчанию: «Gboard», «Leanback Keyboard»… */
        fun systemKeyboardName(context: Context): String? = runCatching {
            val id = Settings.Secure.getString(context.contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD) ?: return null
            val pkg = id.substringBefore('/')
            val pm = context.packageManager
            @Suppress("DEPRECATION") val info = pm.getApplicationInfo(pkg, 0)
            pm.getApplicationLabel(info).toString()
        }.getOrNull()
    }
}

// ── Разделы ──

@Composable
internal fun PrefsColumn(title: Int, content: @Composable () -> Unit) {
    val scroll = rememberScrollState()
    Column(Modifier.fillMaxSize().edgeKeys(scroll).verticalScroll(scroll).followFocus().padding(bottom = AppDimens.SafeV)) {
        Text(stringResource(title), style = AppType.H2)
        Spacer(Modifier.height(8.dp))
        content()
    }
}

/** «Плеер» (макет 24): качество, скорость, «Заполнить экран», шаг перемотки, время окончания. */
@Composable
internal fun PlayerPane(state: PrefsState, actions: PrefsActions) {
    val p = state.player
    var pick by rememberSaveable { mutableStateOf<String?>(null) }
    PrefsColumn(R.string.settings_player) {
        SettingsRow(
            stringResource(R.string.pref_quality), stringResource(R.string.pref_quality_text),
            RowTrailing.Value(p.quality?.label ?: stringResource(R.string.player_auto)), { pick = "quality" },
        )
        SettingsRow(
            stringResource(R.string.pref_speed), stringResource(R.string.pref_speed_text),
            RowTrailing.Value(speedName(p.speed)), { pick = "speed" },
        )
        SettingsRow(stringResource(R.string.pref_fill), stringResource(R.string.pref_fill_text), RowTrailing.Toggle(p.fillScreen), { actions.setFill(!p.fillScreen) })
        SettingsRow(
            stringResource(R.string.pref_seek), stringResource(R.string.pref_seek_text),
            RowTrailing.Value(stringResource(R.string.pref_seconds, p.seekStepSec)), { pick = "seek" },
        )
        SettingsRow(stringResource(R.string.pref_end_time), stringResource(R.string.pref_end_time_text), RowTrailing.Toggle(p.showEndTime), { actions.setEndTime(!p.showEndTime) })
        SettingsRow(
            stringResource(R.string.pref_framerate), stringResource(R.string.pref_framerate_text),
            RowTrailing.Value(stringResource(p.frameRate.label)), { pick = "framerate" },
        )
        SettingsRow(
            stringResource(R.string.pref_seek_preview), stringResource(R.string.pref_seek_preview_text),
            RowTrailing.Value(stringResource(p.seekPreview.label)), { pick = "seekpreview" },
        )
        SettingsRow(
            stringResource(R.string.pref_tunneling), stringResource(R.string.pref_tunneling_text),
            RowTrailing.Toggle(p.tunneling), { actions.setTunneling(!p.tunneling) },
        )
    }
    val close = { pick = null }
    // что значит «Авто» именно здесь (§14.1 п.8)
    val previewAuto = com.anilibertytv.box.feature.player.SeekPreviewRule.enabled(
        SeekPreviewPref.Auto,
        com.anilibertytv.box.core.util.DeviceProfile.of(LocalContext.current).totalMemMb,
        com.anilibertytv.box.core.designsystem.LocalAnimationMode.current,
    )
    when (pick) {
        "seekpreview" -> OptionsSheet(
            stringResource(R.string.pref_seek_preview), SeekPreviewPref.entries, p.seekPreview,
            label = { stringResource(it.label) },
            text = {
                when (it) {
                    SeekPreviewPref.Auto -> stringResource(
                        R.string.pref_seek_preview_auto_text,
                        stringResource(if (previewAuto) R.string.pref_seek_preview_auto_on else R.string.pref_seek_preview_auto_off),
                    )
                    SeekPreviewPref.On -> stringResource(R.string.pref_seek_preview_on_text)
                    SeekPreviewPref.Off -> stringResource(R.string.pref_seek_preview_off_text)
                }
            },
            onPick = { actions.setSeekPreview(it); close() }, onClose = close,
        )
        "quality" -> OptionsSheet(
            stringResource(R.string.pref_quality), listOf<Quality?>(null) + Quality.entries, p.quality,
            label = { it?.label ?: stringResource(R.string.player_auto) },
            text = { if (it == null) stringResource(R.string.pref_quality_text) else null },
            onPick = { actions.setQuality(it); close() }, onClose = close,
        )
        "speed" -> OptionsSheet(
            stringResource(R.string.pref_speed), Speeds, p.speed,
            label = { speedName(it) }, onPick = { actions.setSpeed(it); close() }, onClose = close,
        )
        "seek" -> OptionsSheet(
            stringResource(R.string.pref_seek), PlayerSettings.SEEK_STEPS, p.seekStepSec,
            label = { stringResource(R.string.pref_seconds, it) }, onPick = { actions.setSeekStep(it); close() }, onClose = close,
        )
        "framerate" -> OptionsSheet(
            stringResource(R.string.pref_framerate), FrameRateMatch.entries, p.frameRate,
            label = { stringResource(it.label) },
            text = {
                stringResource(
                    when (it) {
                        FrameRateMatch.System -> R.string.pref_framerate_system_text
                        FrameRateMatch.Always -> R.string.pref_framerate_always_text
                        FrameRateMatch.Off -> R.string.pref_framerate_off_text
                    },
                )
            },
            onPick = { actions.setFrameRate(it); close() }, onClose = close,
        )
    }
}

@Composable
private fun speedName(v: Float): String = if (v == 1f) stringResource(R.string.pref_speed_normal) else speedLabel(v)

/** «Опенинги и эндинги» (§5.2). */
@Composable
internal fun SkipsPane(state: PrefsState, actions: PrefsActions) {
    val p = state.player
    val op = p.skipOpening != com.anilibertytv.box.core.datastore.SkipMode.Manual
    val ed = p.skipEnding != com.anilibertytv.box.core.datastore.SkipMode.Manual
    PrefsColumn(R.string.settings_skips) {
        SettingsRow(stringResource(R.string.pref_skip_op), stringResource(R.string.pref_skip_text), RowTrailing.Toggle(op), { actions.setSkipOpening(!op) })
        SettingsRow(stringResource(R.string.pref_skip_ed), stringResource(R.string.pref_skip_text), RowTrailing.Toggle(ed), { actions.setSkipEnding(!ed) })
        // без автопропуска моментальному нечего делать — строка серая
        SettingsRow(
            stringResource(R.string.pref_skip_instant), stringResource(R.string.pref_skip_instant_text),
            RowTrailing.Toggle(p.instantSkip), { actions.setSkipInstant(!p.instantSkip) }, enabled = op || ed,
        )
        Spacer(Modifier.height(12.dp))
        Text(stringResource(R.string.pref_skip_note), style = AppType.Body, color = AppColors.Muted)
    }
}

/** «Автовоспроизведение»: следующий эпизод и длительность отсчёта. */
@Composable
internal fun AutoplayPane(state: PrefsState, actions: PrefsActions) {
    val p = state.player
    var pick by rememberSaveable { mutableStateOf(false) }
    PrefsColumn(R.string.settings_autoplay) {
        SettingsRow(
            stringResource(R.string.pref_auto_next),
            if (p.autoNext) stringResource(R.string.pref_auto_next_text, p.nextCountdownSec) else stringResource(R.string.pref_auto_next_off),
            RowTrailing.Toggle(p.autoNext), { actions.setAutoNext(!p.autoNext) },
        )
        SettingsRow(
            stringResource(R.string.pref_countdown), stringResource(R.string.pref_countdown_text),
            RowTrailing.Value(stringResource(R.string.pref_seconds, p.nextCountdownSec)), { pick = true }, enabled = p.autoNext,
        )
    }
    if (pick) {
        OptionsSheet(
            stringResource(R.string.pref_countdown), PlayerSettings.COUNTDOWNS, p.nextCountdownSec,
            label = { stringResource(R.string.pref_seconds, it) },
            onPick = { actions.setCountdown(it); pick = false }, onClose = { pick = false },
        )
    }
}

/** «Главная страница»: подсказка о входе, объявления в баннере, ряды и их порядок. */
@Composable
internal fun HomePane(state: PrefsState, actions: PrefsActions, signedIn: Boolean) {
    val u = state.ui
    var order by rememberSaveable { mutableStateOf(false) }
    PrefsColumn(R.string.settings_home) {
        if (!signedIn) {
            SettingsRow(stringResource(R.string.pref_home_hint), stringResource(R.string.pref_home_hint_text), RowTrailing.Toggle(state.loginHint), { actions.setLoginHint(!state.loginHint) })
        }
        SettingsRow(stringResource(R.string.pref_home_promos), stringResource(R.string.pref_home_promos_text), RowTrailing.Toggle(u.projectPromos), { actions.setPromos(!u.projectPromos) })
        SectionHeader(stringResource(R.string.pref_home_rows))
        u.homeRows.forEach { (row, shown) ->
            SettingsRow(stringResource(row.label), null, RowTrailing.Toggle(shown), {
                actions.setHomeRows(u.homeRows.map { if (it.first == row) row to !shown else it })
            })
        }
        SettingsRow(stringResource(R.string.pref_home_order), stringResource(R.string.pref_home_order_text), RowTrailing.Chevron, { order = true })
    }
    if (order) HomeOrderSheet(u.homeRows, onDone = { actions.setHomeRows(it); order = false })
}

/**
 * Порядок рядов: OK берёт ряд, ↑ / ↓ двигают его, OK ставит. Назад сохраняет порядок
 * (если ряд в руках — сначала ставит его).
 */
@Composable
private fun HomeOrderSheet(initial: List<Pair<HomeRow, Boolean>>, onDone: (List<Pair<HomeRow, Boolean>>) -> Unit) {
    val rows = remember { mutableStateListOf(*initial.toTypedArray()) }
    var moving by remember { mutableStateOf<HomeRow?>(null) }
    val focus = remember { HomeRow.entries.associateWith { FocusRequester() } }
    SideSheet(stringResource(R.string.pref_home_order), onClose = { onDone(rows.toList()) }, width = 560.dp) {
        // фокус — когда строки уже в окне (как в OptionsSheet)
        LaunchedEffect(Unit) { focus.getValue(rows.first().first).requestFocusAfterFrame() }
        // внутри окна: этот обработчик Назад главнее, чем закрытие окна
        BackHandler(enabled = moving != null) { moving = null }
        // ряд в руках уезжает вниз — панель едет за ним
        Column(Modifier.followFocus(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            rows.forEach { (row, shown) ->
              // key: строка переезжает вместе со своим фокусом, а не остаётся на старом месте
              key(row) {
                val held = moving == row
                SettingsRow(
                    stringResource(row.label),
                    if (held) stringResource(R.string.pref_home_order_moving) else if (!shown) stringResource(R.string.pref_home_hidden) else null,
                    RowTrailing.None,
                    { moving = if (held) null else row },
                    modifier = Modifier
                        .focusRequester(focus.getValue(row))
                        .onPreviewKeyEvent { e ->
                            if (!held || e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                            // место — по списку, а не из кадра: ↓ держат, и второе нажатие приходит раньше,
                            // чем строка перерисуется, — по старому номеру двигался бы сосед
                            val at = rows.indexOfFirst { it.first == row }
                            val to = when (e.key) {
                                Key.DirectionUp -> at - 1
                                Key.DirectionDown -> at + 1
                                // в сторону ряд не уходит, пока его держат
                                Key.DirectionLeft, Key.DirectionRight -> return@onPreviewKeyEvent true
                                else -> return@onPreviewKeyEvent false
                            }
                            if (to in rows.indices) {
                                rows.add(to, rows.removeAt(at))
                                runCatching { focus.getValue(row).requestFocus() }
                            }
                            true
                        },
                )
              }
            }
            Spacer(Modifier.height(8.dp))
            SettingsRow(stringResource(R.string.pref_home_reset), null, RowTrailing.None, {
                moving = null
                rows.clear()
                rows.addAll(HomeRow.decode(null))
            })
        }
    }
}

// ── «Интерфейс»: строки, которых не было на этапе 1 ──

@Composable
internal fun TextSizeRow(state: PrefsState, onPick: () -> Unit) =
    SettingsRow(stringResource(R.string.pref_text_size), stringResource(R.string.pref_text_size_text), RowTrailing.Value(stringResource(state.ui.textSize.label)), onPick)

@Composable
internal fun InputRows(state: PrefsState, onKeyboard: () -> Unit, onVoice: () -> Unit) {
    SettingsRow(
        stringResource(R.string.pref_keyboard),
        state.systemKeyboard?.let { stringResource(R.string.pref_keyboard_text, it) } ?: stringResource(R.string.pref_keyboard_text_plain),
        RowTrailing.Value(stringResource(state.ui.keyboard.label)), onKeyboard,
    )
    SettingsRow(stringResource(R.string.pref_voice), stringResource(state.ui.voice.text), RowTrailing.Value(stringResource(state.ui.voice.label)), onVoice)
}

@Composable
internal fun PauseSaverRow(state: PrefsState, actions: PrefsActions) {
    val on = state.player.pauseScreensaver
    SettingsRow(stringResource(R.string.pref_pause_saver), stringResource(R.string.pref_pause_saver_text), RowTrailing.Toggle(on), { actions.setPauseSaver(!on) })
}

/** «Сезонное оформление» и «Время года» (§16): вторая строка — только при включённом. */
@Composable
internal fun SeasonRows(state: PrefsState, actions: PrefsActions, onPick: () -> Unit) {
    val on = state.ui.seasonal
    SettingsRow(stringResource(R.string.pref_seasonal), stringResource(if (LocalSeason.current?.still == true) R.string.pref_seasonal_still else R.string.pref_seasonal_text), RowTrailing.Toggle(on), { actions.setSeasonal(!on) })
    if (!on) return
    val now = LocalSeason.current?.calendar
    val value = stringResource(state.ui.season.label)
    SettingsRow(
        stringResource(R.string.pref_season), stringResource(R.string.pref_season_text),
        RowTrailing.Value(if (state.ui.season == SeasonChoice.Calendar && now != null) "$value · ${stringResource(now.label)}" else value), onPick,
    )
}

/** «Заставка» (макет 34): стиль заставки телевизора. */
@Composable
internal fun ScreensaverRow(state: PrefsState, onPick: () -> Unit) =
    SettingsRow(stringResource(R.string.pref_saver), stringResource(R.string.pref_saver_text), RowTrailing.Value(stringResource(state.ui.screensaver.label)), onPick)

@Composable
internal fun InterfaceSheets(which: String?, state: PrefsState, actions: PrefsActions, onClose: () -> Unit) {
    when (which) {
        "text" -> OptionsSheet(
            stringResource(R.string.pref_text_size), TextSize.entries, state.ui.textSize,
            label = { stringResource(it.label) },
            text = { stringResource(if (it == TextSize.Standard) R.string.text_standard_text else R.string.text_large_text) },
            onPick = { actions.setTextSize(it); onClose() }, onClose = onClose,
        )
        "keyboard" -> OptionsSheet(
            stringResource(R.string.pref_keyboard), KeyboardPref.entries, state.ui.keyboard,
            label = { stringResource(it.label) },
            text = { stringResource(if (it == KeyboardPref.Own) R.string.pref_kb_own_text else R.string.pref_kb_system_text) },
            onPick = { actions.setKeyboard(it); onClose() }, onClose = onClose,
        )
        "voice" -> OptionsSheet(
            stringResource(R.string.pref_voice), VoicePref.entries, state.ui.voice,
            label = { stringResource(it.label) }, text = { stringResource(it.text) },
            onPick = { actions.setVoice(it); onClose() }, onClose = onClose,
        )
        "season" -> OptionsSheet(
            stringResource(R.string.pref_season), SeasonChoice.entries, state.ui.season,
            label = { stringResource(it.label) },
            text = {
                val now = LocalSeason.current?.calendar
                if (it == SeasonChoice.Calendar && now != null) stringResource(R.string.season_calendar_now, stringResource(now.label).lowercase()) else stringResource(it.text)
            },
            onPick = { actions.setSeason(it); onClose() }, onClose = onClose,
        )
        "saver" -> OptionsSheet(
            stringResource(R.string.pref_saver), ScreensaverStyle.entries, state.ui.screensaver,
            label = { stringResource(it.label) }, text = { stringResource(it.text) },
            onPick = { actions.setScreensaver(it); onClose() }, onClose = onClose,
            // Google TV: в списке заставок бывает только «Фоновый режим» — подсказка с командой adb
            footer = stringResource(R.string.pref_saver_note, "${BuildConfig.APPLICATION_ID}/${ScreensaverDream::class.java.name}"),
        )
    }
}

/** Выбор одного варианта справа (как «Анимации»): ✓ у текущего, фокус сразу на нём. */
@Composable
internal fun <T> OptionsSheet(
    title: String,
    options: List<T>,
    selected: T,
    label: @Composable (T) -> String,
    text: @Composable (T) -> String? = { null },
    onPick: (T) -> Unit,
    onClose: () -> Unit,
    footer: String? = null,
) {
    val focus = remember { FocusRequester() }
    SideSheet(title, onClose, width = 560.dp) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            options.forEach { o ->
                val isSelected = o == selected
                SettingsRow(
                    label(o), text(o), RowTrailing.Check(isSelected), { onPick(o) },
                    modifier = if (isSelected) Modifier.focusRequester(focus) else Modifier,
                )
            }
            if (footer != null) {
                Spacer(Modifier.height(12.dp))
                Text(footer, style = AppType.Caption, color = AppColors.Faint, modifier = Modifier.padding(horizontal = 16.dp))
            }
        }
        LaunchedEffect(Unit) { focus.requestFocusAfterFrame() }
    }
}
