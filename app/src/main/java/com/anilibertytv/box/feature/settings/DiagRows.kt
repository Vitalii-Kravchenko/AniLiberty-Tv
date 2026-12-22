package com.anilibertytv.box.feature.settings

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.tv.material3.Text
import com.anilibertytv.box.R
import com.anilibertytv.box.core.designsystem.AppButton
import com.anilibertytv.box.core.designsystem.AppColors
import com.anilibertytv.box.core.designsystem.AppDialog
import com.anilibertytv.box.core.designsystem.AppDimens
import com.anilibertytv.box.core.designsystem.AppIcons
import com.anilibertytv.box.core.designsystem.AppType
import com.anilibertytv.box.core.designsystem.RowTrailing
import com.anilibertytv.box.core.designsystem.SectionHeader
import com.anilibertytv.box.core.designsystem.SettingsRow
import com.anilibertytv.box.core.designsystem.requestFocusAfterFrame
import com.anilibertytv.box.core.diag.AppLog
import com.anilibertytv.box.core.diag.FrameCounter
import com.anilibertytv.box.core.diag.ReportRepository
import com.anilibertytv.box.feature.report.LocalReportProblem
import com.anilibertytv.shared.diag.DiagEntry
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/** «Поддержка» в «О приложении» (§6.8, §7.5): журнал — новые записи сверху. */
@Immutable
data class DiagState(
    val autoCrash: Boolean = false,
    val entries: List<DiagEntry> = emptyList(),
    /** Скрытый счётчик кадров включён (7 нажатий на версию). */
    val frameCounter: Boolean = false,
)

interface DiagActions {
    fun setAutoCrash(on: Boolean) {}
    fun clearLog() {}
    fun toggleFrameCounter() {}
}

object NoDiagActions : DiagActions

@HiltViewModel
class DiagViewModel @Inject constructor(
    private val log: AppLog,
    private val reports: ReportRepository,
    private val frames: FrameCounter,
) : ViewModel(), DiagActions {
    // снимок журнала берём только когда число записей изменилось — без опроса
    val state: StateFlow<DiagState> = combine(log.revision, reports.autoCrash, frames.enabled) { _, auto, counting ->
        DiagState(auto, log.entries().asReversed(), counting)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), DiagState())

    override fun setAutoCrash(on: Boolean) {
        viewModelScope.launch { reports.setAutoCrash(on) }
    }

    override fun clearLog() = log.clear()

    override fun toggleFrameCounter() = frames.toggle()
}

@Composable
internal fun DiagSection(diag: DiagState, actions: DiagActions) {
    var showLog by rememberSaveable { mutableStateOf(false) }
    val logFocus = remember { FocusRequester() }
    val report = LocalReportProblem.current
    SectionHeader(stringResource(R.string.about_support))
    if (report != null) {
        SettingsRow(stringResource(R.string.report_title), stringResource(R.string.about_report_text), RowTrailing.Chevron, report)
    }
    SettingsRow(
        stringResource(R.string.about_auto_crash), stringResource(R.string.about_auto_crash_text),
        RowTrailing.Toggle(diag.autoCrash), { actions.setAutoCrash(!diag.autoCrash) },
    )
    SettingsRow(
        stringResource(R.string.about_log), stringResource(R.string.about_log_text),
        RowTrailing.Value(diag.entries.size.toString()), { showLog = true }, Modifier.focusRequester(logFocus),
    )
    if (showLog) {
        LogSheet(diag.entries, onClear = actions::clearLog, onClose = { showLog = false })
    }
    // после закрытия журнала фокус снова на его строке
    var wasOpen by remember { mutableStateOf(false) }
    LaunchedEffect(showLog) {
        if (showLog) wasOpen = true
        else if (wasOpen) {
            wasOpen = false
            logFocus.requestFocusAfterFrame()
        }
    }
}

/**
 * Журнал ошибок справа, как остальные боковые панели. Записей до 200 — список ленивый (§10.1);
 * строки фокусируемые, чтобы пульт мог листать.
 */
@Composable
internal fun LogSheet(entries: List<DiagEntry>, onClear: () -> Unit, onClose: () -> Unit) {
    val first = remember { FocusRequester() }
    val close = remember { FocusRequester() }
    val clear = remember { FocusRequester() }
    AppDialog(onDismissRequest = onClose) {
        Box(Modifier.fillMaxSize().background(AppColors.Bg.copy(alpha = 0.6f)), contentAlignment = Alignment.CenterEnd) {
            Column(
                Modifier
                    .fillMaxHeight()
                    .fillMaxWidth(0.6f)
                    .widthIn(max = 640.dp)
                    .background(AppColors.Surface)
                    .padding(start = 36.dp, end = AppDimens.SafeH, top = AppDimens.SafeV + 8.dp, bottom = AppDimens.SafeV),
            ) {
                Text(stringResource(R.string.about_log), style = AppType.H2, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(16.dp))
                // кнопки — сверху, под заголовком: раньше «Очистить журнал» была под списком, и после
                // вечера без сети до неё приходилось листать сотни записей (жалоба с приставки).
                // «Закрыть» есть всегда и не пересоздаётся: перед очисткой фокус переходит на неё,
                // поэтому сфокусированная кнопка не исчезает и OK сразу закрывает окно
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (entries.isNotEmpty()) {
                        AppButton(
                            stringResource(R.string.about_log_clear),
                            onClick = {
                                runCatching { close.requestFocus() }
                                onClear()
                            },
                            icon = AppIcons.Trash,
                            modifier = Modifier.focusRequester(clear),
                        )
                    }
                    AppButton(stringResource(R.string.action_close), onClick = onClose, modifier = Modifier.focusRequester(close))
                }
                Spacer(Modifier.height(16.dp))
                if (entries.isEmpty()) {
                    Text(stringResource(R.string.about_log_empty), style = AppType.BodyL)
                    Spacer(Modifier.height(6.dp))
                    Text(stringResource(R.string.about_log_empty_text), style = AppType.Body, color = AppColors.Muted)
                } else {
                    // одинаковые записи подряд (сотни «нет сети») — одной строкой с «×N»
                    val groups = remember(entries) { groupRepeats(entries) }
                    LazyColumn(
                        Modifier.weight(1f, fill = false),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                        contentPadding = PaddingValues(vertical = 6.dp, horizontal = 4.dp),
                    ) {
                        // пока окно открыто, журнал не меняется: номер строки — надёжный ключ
                        items(groups.size, key = { it }, contentType = { 0 }) { i ->
                            val (e, count) = groups[i]
                            val meta = "${AppLog.format(e.timeMs)} · ${source(e.tag)}" + if (count > 1) " · ×$count" else ""
                            SettingsRow(
                                e.message,
                                meta,
                                RowTrailing.None, {},
                                // → с любой записи — к «Очистить журнал», не листая весь список назад
                                modifier = (if (i == 0) Modifier.focusRequester(first) else Modifier)
                                    .focusProperties { right = clear },
                            )
                        }
                    }
                }
            }
        }
        BackHandler(onBack = onClose)
        LaunchedEffect(entries.isEmpty()) { if (entries.isEmpty()) close.requestFocusAfterFrame() else first.requestFocusAfterFrame() }
    }
}

/** Где случился сбой — словами, а не меткой из кода. */
@Composable
private fun source(tag: String) = when (tag) {
    "crash" -> stringResource(R.string.log_source_crash)
    "player" -> stringResource(R.string.log_source_player)
    DiagEntry.TAG_LOAD -> stringResource(R.string.log_source_load)
    "update" -> stringResource(R.string.log_source_update)
    "report" -> stringResource(R.string.log_source_report)
    else -> tag
}

/** Подряд идущие одинаковые записи (уровень, тег, текст) — одной: первая из них и сколько их. */
internal fun groupRepeats(entries: List<DiagEntry>): List<Pair<DiagEntry, Int>> {
    val out = ArrayList<Pair<DiagEntry, Int>>()
    for (e in entries) {
        val last = out.lastOrNull()
        if (last != null && last.first.level == e.level && last.first.tag == e.tag && last.first.message == e.message) {
            out[out.lastIndex] = last.first to last.second + 1
        } else {
            out += e to 1
        }
    }
    return out
}
