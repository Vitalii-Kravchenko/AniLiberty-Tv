package com.anilibertytv.box.feature.account

import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.anilibertytv.box.core.designsystem.AppColors
import com.anilibertytv.box.core.designsystem.AppIcons
import com.anilibertytv.box.core.designsystem.KeyboardEvent
import com.anilibertytv.box.core.util.UiState
import com.anilibertytv.box.feature.update.HintToast
import com.anilibertytv.shared.account.AdToggle
import com.anilibertytv.shared.account.UserSessionDto

/** Что экранам аккаунта нужно для рисования: сессии, закрываемая сессия, состояние переключателей. */
@Immutable
data class AccountPaneState(
    val sessions: UiState<List<UserSessionDto>> = UiState.Loading,
    val closing: String? = null,
    val ads: AdToggleState = AdToggleState(),
)

interface AccountPaneActions {
    fun edit(kind: AccountEdit)
    fun toggleAd(t: AdToggle)

    /** Спросить про закрытие: id сессии или [AccountSettingsViewModel.OTHERS]. */
    fun askClose(id: String)
    fun retrySessions()

    /** Фокус строки «Сменить …»: на неё он возвращается, когда форма закрывается. */
    fun rowFocus(kind: AccountEdit): FocusRequester? = null
}

object NoAccountActions : AccountPaneActions {
    override fun edit(kind: AccountEdit) = Unit
    override fun toggleAd(t: AdToggle) = Unit
    override fun askClose(id: String) = Unit
    override fun retrySessions() = Unit
}

/**
 * Общая обвязка экранов аккаунта (профиль и «Настройки → Аккаунт / Реклама»): форма смены
 * поверх экрана, подтверждения, короткие сообщения. Экран под формой остаётся на месте: после
 * «Сохранить» или «Назад» фокус возвращается на ту строку, с которой открыли форму, —
 * без провала в боковое меню.
 */
@Composable
fun AccountHost(
    vm: AccountSettingsViewModel,
    formStartPadding: Dp = 40.dp,
    loadSessions: Boolean = true,
    content: @Composable (AccountPaneState, AccountPaneActions) -> Unit,
) {
    val form by vm.form.collectAsStateWithLifecycle()
    val sessions by vm.sessions.collectAsStateWithLifecycle()
    val closing by vm.closing.collectAsStateWithLifecycle()
    val ads by vm.ads.collectAsStateWithLifecycle()
    val notice by vm.notice.collectAsStateWithLifecycle()
    if (loadSessions) LaunchedEffect(Unit) { vm.loadSessions() }
    val formActions = remember(vm) {
        object : AccountFormActions {
            override fun onKey(e: KeyboardEvent) = vm.onKey(e)
            override fun focusField(i: Int) = vm.focusField(i)
            override fun setText(text: String) = vm.setText(text)
            override fun toggleShow() = vm.toggleShowPassword()
            override fun next() = vm.next()
            override fun submit() = vm.submit()
            override fun close() = vm.closeForm()
        }
    }
    AccountHostLayout(
        form = form,
        pane = AccountPaneState(sessions, closing, ads),
        notice = notice,
        formActions = formActions,
        onEdit = vm::openForm,
        onToggleAd = vm::toggleAd,
        onRetrySessions = vm::loadSessions,
        onCloseSession = { id -> if (id == AccountSettingsViewModel.OTHERS) vm.closeOthers() else vm.closeSession(id) },
        onNoticeDone = vm::consumeNotice,
        formStartPadding = formStartPadding,
        content = content,
    )
}

/** Разметка [AccountHost] без ViewModel: форма поверх экрана и возврат фокуса после неё. */
@Composable
internal fun AccountHostLayout(
    form: AccountForm?,
    pane: AccountPaneState,
    notice: AccountNotice?,
    formActions: AccountFormActions,
    onEdit: (AccountEdit) -> Unit,
    onToggleAd: (AdToggle) -> Unit,
    onRetrySessions: () -> Unit,
    onCloseSession: (String) -> Unit,
    onNoticeDone: () -> Unit,
    formStartPadding: Dp = 40.dp,
    content: @Composable (AccountPaneState, AccountPaneActions) -> Unit,
) {
    var ask by rememberSaveable { mutableStateOf<String?>(null) }
    val edit by rememberUpdatedState(onEdit)
    val toggle by rememberUpdatedState(onToggleAd)
    val retry by rememberUpdatedState(onRetrySessions)
    val rows = remember { AccountEdit.entries.associateWith { FocusRequester() } }
    val actions = remember {
        object : AccountPaneActions {
            override fun edit(kind: AccountEdit) = edit(kind)
            override fun toggleAd(t: AdToggle) = toggle(t)
            override fun askClose(id: String) { ask = id }
            override fun retrySessions() = retry()
            override fun rowFocus(kind: AccountEdit) = rows.getValue(kind)
        }
    }
    val contentGroup = remember { FocusRequester() }
    // пока открыта форма, стрелки не уходят в экран под ней
    var locked by remember { mutableStateOf(false) }
    LaunchedEffect(form != null) { if (form != null) locked = true }
    val base by rememberUpdatedState(formActions)
    val openForm by rememberUpdatedState(form)
    val focusActions = remember {
        object : AccountFormActions {
            override fun onKey(e: KeyboardEvent) = base.onKey(e)
            override fun focusField(i: Int) = base.focusField(i)
            override fun setText(text: String) = base.setText(text)
            override fun toggleShow() = base.toggleShow()
            override fun next() = base.next()
            override fun submit() = base.submit()
            override fun close() {
                // сначала фокус на строку под формой, потом форма уходит
                locked = false
                val row = openForm?.kind?.let(rows::getValue)
                if (row == null || runCatching { row.requestFocus() }.isFailure) runCatching { contentGroup.requestFocus() }
                base.close()
            }
        }
    }
    // сохранили: та же последовательность, что и при закрытии
    val done = form?.done == true
    LaunchedEffect(done) { if (done) focusActions.close() }

    Box(Modifier.fillMaxSize()) {
        // две группы: свой onEnter снаружи перекрыл бы onEnter у focusRestorer (запасной путь)
        Box(
            Modifier
                .fillMaxSize()
                .focusProperties { onEnter = { if (locked) cancelFocusChange() } }
                .focusGroup(),
        ) {
            Box(
                Modifier
                    .fillMaxSize()
                    .focusRequester(contentGroup)
                    .focusRestorer()
                    .focusGroup(),
            ) { content(pane, actions) }
        }
        form?.let { AccountFormContent(it, focusActions, formStartPadding) }
        HintToast(
            shown = notice != null,
            title = notice?.let { stringResource(it.res) }.orEmpty(),
            text = null,
            icon = AppIcons.Check,
            tint = AppColors.Success,
            onDone = onNoticeDone,
            modifier = Modifier.align(Alignment.BottomEnd),
        )
    }
    SessionConfirm(
        ask,
        onConfirm = { id ->
            ask = null
            onCloseSession(id)
        },
        onDismiss = { ask = null },
    )
}
