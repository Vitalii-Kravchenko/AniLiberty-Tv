package com.anilibertytv.box.feature.report

import com.anilibertytv.box.feature.update.notesKeys
import com.anilibertytv.box.feature.update.bottomFade
import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.tv.material3.Icon
import androidx.tv.material3.Text
import com.anilibertytv.box.R
import com.anilibertytv.box.core.designsystem.AppButton
import com.anilibertytv.box.core.designsystem.AppColors
import com.anilibertytv.box.core.designsystem.AppDialog
import com.anilibertytv.box.core.designsystem.AppDimens
import com.anilibertytv.box.core.designsystem.AppIcons
import com.anilibertytv.box.core.designsystem.AppType
import com.anilibertytv.box.core.designsystem.requestFocusAfterFrame
import com.anilibertytv.box.core.diag.CrashCatcher
import com.anilibertytv.box.core.diag.ReportDraft
import com.anilibertytv.box.core.diag.ReportRepository
import com.anilibertytv.box.core.diag.ReportResult
import com.anilibertytv.box.core.designsystem.KeyboardEvent
import com.anilibertytv.box.core.qr.QrCode
import com.anilibertytv.shared.diag.DescribeResult
import com.anilibertytv.shared.diag.ReportApi
import com.anilibertytv.shared.input.KeyboardLayout
import com.anilibertytv.shared.input.ShiftState
import com.anilibertytv.shared.input.TextInput
import com.anilibertytv.box.feature.common.DialogPanel
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import javax.inject.Inject

/** Шаги окна «Сообщить о проблеме» (§6.8). */
@Immutable
sealed interface ReportStep {
    /** Приложение в прошлый раз упало: «Отправить отчёт разработчику?». */
    data class CrashPrompt(val draft: ReportDraft) : ReportStep
    /** «Что входит в отчёт» перед отправкой. */
    data class Review(val draft: ReportDraft) : ReportStep
    data class Sending(val id: String) : ReportStep
    data class Done(val result: ReportResult) : ReportStep
    /** «Написать здесь»: описание с клавиатуры телевизора к отправленному отчёту. */
    data class Describe(val form: DescribeForm) : ReportStep
    /** Описание прикреплено к отчёту [id]. */
    data class Described(val id: String) : ReportStep
}

/** Поле описания и раскладка своей клавиатуры (§3.6). */
@Immutable
data class DescribeForm(
    val sent: ReportResult.Sent,
    // первая буква — заглавная, как в начале предложения
    val input: TextInput = TextInput(shift = ShiftState.Once, maxLength = ReportApi.MAX_DESCRIPTION),
    val layout: KeyboardLayout = KeyboardLayout.Russian,
    val previous: KeyboardLayout = KeyboardLayout.Russian,
    val sending: Boolean = false,
    val error: DescribeResult? = null,
) {
    val canSend: Boolean get() = input.text.isNotBlank() && !sending

    fun withText(text: String) = copy(input = input.copy(text = text.take(input.maxLength)), error = null)

    fun onKey(e: KeyboardEvent): DescribeForm = when (e) {
        is KeyboardEvent.Type -> copy(input = input.type(e.char), error = null)
        is KeyboardEvent.Backspace -> copy(input = input.backspace(e.count), error = null)
        KeyboardEvent.Clear -> copy(input = input.clear(), error = null)
        KeyboardEvent.Shift -> copy(input = input.toggleShift())
        KeyboardEvent.Lang -> {
            val next = if (layout == KeyboardLayout.Latin) KeyboardLayout.Russian else KeyboardLayout.Latin
            copy(layout = next, previous = next)
        }
        KeyboardEvent.Symbols ->
            if (layout == KeyboardLayout.Symbols) copy(layout = previous) else copy(layout = KeyboardLayout.Symbols, previous = layout)
        KeyboardEvent.Action, KeyboardEvent.System, KeyboardEvent.Mic -> this
    }
}

/** Кнопка «Написать здесь» и поле описания. По умолчанию ничего не делают (превью и тесты). */
interface ReportDescribeActions {
    fun openDescribe() {}
    fun onDescribeKey(e: KeyboardEvent) {}
    fun setDescribeText(text: String) {}
    fun submitDescribe() {}
    fun closeDescribe() {}

    companion object {
        val None = object : ReportDescribeActions {}
    }
}

/** «Сообщить о проблеме» с любого экрана: из «О приложении» и экранов ошибок (§4.15). */
val LocalReportProblem = staticCompositionLocalOf<(() -> Unit)?> { null }

@HiltViewModel
class ReportViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val repo: ReportRepository,
) : ViewModel(), ReportDescribeActions {
    private val _step = MutableStateFlow<ReportStep?>(null)
    val step: StateFlow<ReportStep?> = _step.asStateFlow()
    private var crashChecked = false

    fun open() {
        if (_step.value != null) return
        viewModelScope.launch { _step.value = ReportStep.Review(repo.draft()) }
    }

    /**
     * После заставки: было падение — спрашиваем (или, если пользователь разрешил, отправляем
     * молча). Файл падения удаляется сразу: второй раз про то же падение не спросим.
     */
    fun checkCrash() {
        if (crashChecked) return
        crashChecked = true
        viewModelScope.launch {
            val crash = CrashCatcher.pending(context) ?: return@launch
            CrashCatcher.consume(context)
            val draft = repo.draft(crash)
            if (repo.hasServer && repo.autoCrash.first()) repo.send(draft)
            else _step.value = ReportStep.CrashPrompt(draft)
        }
    }

    fun send() {
        val draft = when (val s = _step.value) {
            is ReportStep.Review -> s.draft
            is ReportStep.CrashPrompt -> s.draft
            else -> return
        }
        _step.value = ReportStep.Sending(draft.id)
        viewModelScope.launch {
            val r = repo.send(draft)
            // окно закрыли, не дождавшись ответа: само оно снова не открывается
            if (_step.value == ReportStep.Sending(draft.id)) _step.value = ReportStep.Done(r)
        }
    }

    fun dismiss() {
        _step.value = null
    }

    override fun openDescribe() {
        val sent = ((_step.value as? ReportStep.Done)?.result as? ReportResult.Sent)?.takeIf { it.url != null } ?: return
        _step.value = ReportStep.Describe(DescribeForm(sent))
    }

    private fun editForm(block: (DescribeForm) -> DescribeForm) {
        val s = _step.value as? ReportStep.Describe ?: return
        if (s.form.sending) return
        _step.value = ReportStep.Describe(block(s.form))
    }

    override fun onDescribeKey(e: KeyboardEvent) = editForm { it.onKey(e) }

    override fun setDescribeText(text: String) = editForm { it.withText(text) }

    override fun submitDescribe() {
        val form = (_step.value as? ReportStep.Describe)?.form ?: return
        if (!form.canSend) return
        _step.value = ReportStep.Describe(form.copy(sending = true, error = null))
        viewModelScope.launch {
            val r = repo.describe(form.sent.id, form.input.text)
            // пока ждали ответа, окно могли закрыть
            if (_step.value !is ReportStep.Describe) return@launch
            _step.value = if (r == DescribeResult.Sent) ReportStep.Described(form.sent.id)
            else ReportStep.Describe(form.copy(sending = false, error = r))
        }
    }

    /** Назад из поля: к QR-коду, набранное не сохраняется. */
    override fun closeDescribe() {
        val form = (_step.value as? ReportStep.Describe)?.form ?: return
        _step.value = ReportStep.Done(form.sent)
    }
}

/** Окно отчёта: все шаги в одной панели по центру, Назад закрывает. */
@Composable
fun ReportDialog(
    step: ReportStep,
    onSend: () -> Unit,
    onDismiss: () -> Unit,
    describe: ReportDescribeActions = ReportDescribeActions.None,
) {
    val focus = remember { FocusRequester() }
    val scroll = rememberScrollState()
    if (step is ReportStep.Describe) {
        // Назад в поле — к QR-коду, а не закрыть отчёт
        AppDialog(onDismissRequest = describe::closeDescribe) { DescribeContent(step.form, describe) }
        return
    }
    AppDialog(onDismissRequest = onDismiss) {
        Box(
            Modifier.fillMaxSize().background(AppColors.Bg.copy(alpha = 0.6f)).padding(vertical = AppDimens.SafeV),
            contentAlignment = Alignment.Center,
        ) {
            DialogPanel {
                // кнопки всегда видны, текст над ними прокручивается, если не влез (720p, крупный шрифт)
                Column(Modifier.widthIn(min = 324.dp).notesKeys(scroll)) {
                    Column(Modifier.weight(1f, fill = false).bottomFade(scroll).verticalScroll(scroll)) {
                        when (step) {
                            is ReportStep.CrashPrompt -> {
                                Title(stringResource(R.string.report_crash_title))
                                Body(stringResource(R.string.report_crash_text))
                                Contents(step.draft)
                            }
                            is ReportStep.Review -> {
                                Title(stringResource(R.string.report_title))
                                Body(stringResource(R.string.report_text, step.draft.id))
                                Contents(step.draft)
                            }
                            is ReportStep.Sending -> {
                                Title(stringResource(R.string.report_sending, step.id))
                                Body(stringResource(R.string.report_sending_text))
                            }
                            is ReportStep.Done -> Result(step.result)
                            is ReportStep.Described -> {
                                Title(stringResource(R.string.report_described, step.id))
                                Body(stringResource(R.string.report_described_text))
                            }
                            is ReportStep.Describe -> Unit
                        }
                    }
                    Buttons {
                        when (step) {
                            is ReportStep.CrashPrompt, is ReportStep.Review -> {
                                AppButton(
                                    stringResource(if (step is ReportStep.CrashPrompt) R.string.report_crash_skip else R.string.action_cancel),
                                    onClick = onDismiss,
                                )
                                AppButton(stringResource(R.string.report_send), onClick = onSend, primary = true, modifier = Modifier.focusRequester(focus))
                            }
                            is ReportStep.Sending -> AppButton(stringResource(R.string.action_cancel), onClick = onDismiss, modifier = Modifier.focusRequester(focus))
                            is ReportStep.Done -> {
                                // с телефона удобнее, но можно и пультом (§6.8)
                                if ((step.result as? ReportResult.Sent)?.url != null) {
                                    AppButton(stringResource(R.string.report_write_here), onClick = describe::openDescribe, icon = AppIcons.Keyboard)
                                }
                                AppButton(stringResource(R.string.report_done), onClick = onDismiss, primary = true, modifier = Modifier.focusRequester(focus))
                            }
                            is ReportStep.Described -> AppButton(stringResource(R.string.report_done), onClick = onDismiss, primary = true, modifier = Modifier.focusRequester(focus))
                            is ReportStep.Describe -> Unit
                        }
                    }
                }
            }
        }
        // фокус — после смены шага: кнопки каждого шага свои
        LaunchedEffect(step::class) { focus.requestFocusAfterFrame() }
    }
}

@Composable
private fun Result(result: ReportResult) {
    when (result) {
        is ReportResult.Sent -> {
            Title(stringResource(R.string.report_sent, result.id))
            if (result.url != null) Qr(result.url, stringResource(R.string.report_sent_qr))
            else Body(stringResource(R.string.report_sent_text))
        }
        is ReportResult.Fallback -> {
            Title(stringResource(R.string.report_ready, result.id))
            // ссылка длинная — код крупнее, чтобы телефон прочёл его с дивана
            Qr(result.url, stringResource(R.string.report_fallback_qr), size = 200.dp)
        }
        ReportResult.Limit -> {
            Title(stringResource(R.string.report_limit_title))
            Body(stringResource(R.string.report_limit_text))
        }
    }
}

@Composable
private fun Qr(url: String, text: String, size: androidx.compose.ui.unit.Dp = 150.dp) {
    Spacer(Modifier.height(16.dp))
    Row(verticalAlignment = Alignment.CenterVertically) {
        QrCode(url, size)
        Spacer(Modifier.width(20.dp))
        Text(text, style = AppType.Body, color = AppColors.Muted, modifier = Modifier.widthIn(max = 300.dp))
    }
}

@Composable
private fun Title(text: String) {
    Row {
        Icon(AppIcons.Alert, contentDescription = null, tint = AppColors.Brand, modifier = Modifier.padding(top = 4.dp).size(26.dp))
        Spacer(Modifier.width(12.dp))
        Text(text, style = AppType.H2)
    }
}

@Composable
private fun Body(text: String) {
    Spacer(Modifier.height(10.dp))
    Text(text, style = AppType.Body, color = AppColors.Muted)
}

/** «Что входит в отчёт»: всё, что уйдёт, без скрытых полей. */
@Composable
private fun Contents(d: ReportDraft) {
    Spacer(Modifier.height(12.dp))
    Text(stringResource(R.string.report_contents).uppercase(), style = AppType.Overline, color = AppColors.Muted)
    Spacer(Modifier.height(6.dp))
    val dev = d.device
    Bullet(stringResource(R.string.report_item_app, dev.app, dev.android))
    Bullet(stringResource(R.string.report_item_device, dev.device, dev.screen, "%.1f".format(dev.fontScale).replace('.', ',')))
    Bullet(stringResource(R.string.report_item_network, dev.network, dev.mirror))
    val logText = if (d.log.isEmpty()) stringResource(R.string.report_item_log_empty) else pluralStringResource(R.plurals.report_item_log, d.log.size, d.log.size)
    Bullet(if (d.crash != null) stringResource(R.string.report_item_with_crash, logText) else logText)
    Spacer(Modifier.height(8.dp))
    Text(stringResource(R.string.report_privacy), style = AppType.Caption, color = AppColors.Faint)
}

@Composable
private fun Bullet(text: String) {
    Row(Modifier.padding(vertical = 2.dp)) {
        Box(Modifier.padding(top = 9.dp).size(5.dp).background(AppColors.Muted, CircleShape))
        Spacer(Modifier.width(10.dp))
        Text(text, style = AppType.Body)
    }
}

@Composable
private fun androidx.compose.foundation.layout.ColumnScope.Buttons(content: @Composable () -> Unit) {
    Spacer(Modifier.height(20.dp))
    FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.End), verticalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.align(Alignment.End)) {
        content()
    }
}
