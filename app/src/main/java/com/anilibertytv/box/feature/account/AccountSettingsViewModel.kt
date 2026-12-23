package com.anilibertytv.box.feature.account

import androidx.annotation.StringRes
import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.anilibertytv.box.R
import com.anilibertytv.box.core.account.Session
import com.anilibertytv.box.core.account.SessionRepository
import com.anilibertytv.box.core.account.SyncRepository
import com.anilibertytv.box.core.designsystem.KeyboardEvent
import com.anilibertytv.box.core.util.UiState
import com.anilibertytv.shared.account.AccountApi
import com.anilibertytv.shared.account.AccountFormException
import com.anilibertytv.shared.account.AccountRules
import com.anilibertytv.shared.account.AdToggle
import com.anilibertytv.shared.account.SessionExpiredException
import com.anilibertytv.shared.account.UserSessionDto
import com.anilibertytv.shared.input.KeyboardLayout
import com.anilibertytv.shared.input.TextInput
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

/** Что меняем в форме (§7.4). */
enum class AccountEdit { Nickname, Login, Password }

/** Ошибка формы: строка из ресурсов или текст сервера как есть; [field] — поле, где показать. */
@Immutable
data class FormError(@StringRes val res: Int? = null, val text: String? = null, val field: Int = 0)

/**
 * Форма смены никнейма, логина или пароля: поля, активное поле, раскладка своей клавиатуры.
 * Логику клавиш берёт у формы входа (§3.6): печать, ⌫, «Очистить», ⇧, язык, символы.
 */
@Immutable
data class AccountForm(
    val kind: AccountEdit,
    val fields: List<TextInput>,
    val current: Int = 0,
    val layout: KeyboardLayout,
    val previous: KeyboardLayout = layout,
    val showPassword: Boolean = false,
    val busy: Boolean = false,
    val error: FormError? = null,
    /** Сохранено: экран возвращает фокус и закрывает форму ([AccountSettingsViewModel.closeForm]). */
    val done: Boolean = false,
) {
    val active: TextInput get() = fields[current]
    val isLast: Boolean get() = current == fields.lastIndex

    private fun edit(block: (TextInput) -> TextInput) =
        copy(fields = fields.mapIndexed { i, f -> if (i == current) block(f) else f }, error = null)

    fun focus(i: Int) = copy(current = i.coerceIn(0, fields.lastIndex))
    fun withText(text: String) = edit { it.copy(text = text.take(it.maxLength)) }

    fun onKey(e: KeyboardEvent): AccountForm = when (e) {
        is KeyboardEvent.Type -> edit { it.type(e.char) }
        is KeyboardEvent.Backspace -> edit { it.backspace(e.count) }
        KeyboardEvent.Clear -> edit { it.clear() }
        KeyboardEvent.Shift -> edit { it.toggleShift() }
        KeyboardEvent.Lang -> {
            val next = if (layout == KeyboardLayout.Latin) KeyboardLayout.Russian else KeyboardLayout.Latin
            copy(layout = next, previous = next)
        }
        KeyboardEvent.Symbols ->
            if (layout == KeyboardLayout.Symbols) copy(layout = previous) else copy(layout = KeyboardLayout.Symbols, previous = layout)
        KeyboardEvent.Action, KeyboardEvent.System, KeyboardEvent.Mic -> this
    }

    companion object {
        fun of(kind: AccountEdit, nickname: String?, login: String?): AccountForm = when (kind) {
            AccountEdit.Nickname -> AccountForm(
                kind, listOf(TextInput(maxLength = AccountRules.NICKNAME_MAX).copy(text = nickname.orEmpty())),
                layout = KeyboardLayout.Russian,
            )
            AccountEdit.Login -> AccountForm(
                kind, listOf(TextInput(maxLength = AccountRules.LOGIN_MAX).copy(text = login.orEmpty())),
                layout = KeyboardLayout.Latin,
            )
            AccountEdit.Password -> AccountForm(
                kind, List(3) { TextInput(maxLength = AccountRules.PASSWORD_MAX) },
                layout = KeyboardLayout.Latin,
            )
        }
    }
}

/** Рекламный переключатель: идёт запрос или ещё остывает (сервер не принимает частые нажатия). */
@Immutable
data class AdToggleState(val busy: Set<AdToggle> = emptySet(), val failed: AdToggle? = null)

/** Что показать коротким сообщением после действия. */
enum class AccountNotice(@StringRes val res: Int) {
    Nickname(R.string.account_done_nickname),
    Login(R.string.account_done_login),
    Password(R.string.account_done_password),
    SessionClosed(R.string.account_done_session),
    OthersClosed(R.string.account_done_others),
}

/**
 * Настройки аккаунта (PLAN §7.4, §7.5 «Аккаунт» и «Реклама»): никнейм, логин, пароль, сессии,
 * три рекламных флага. Один запрос на действие, сервер не опрашиваем (§10.1); ответ сервера —
 * единственный источник правды (профиль из ответа сразу уходит в [SessionRepository]).
 */
@HiltViewModel
class AccountSettingsViewModel @Inject constructor(
    private val session: SessionRepository,
    private val api: AccountApi,
    private val sync: SyncRepository,
) : ViewModel() {
    val state: StateFlow<Session> = session.session

    private val _form = MutableStateFlow<AccountForm?>(null)
    val form: StateFlow<AccountForm?> = _form.asStateFlow()

    private val _sessions = MutableStateFlow<UiState<List<UserSessionDto>>>(UiState.Loading)
    val sessions: StateFlow<UiState<List<UserSessionDto>>> = _sessions.asStateFlow()

    /** Сессия, которую сейчас закрываем (кнопка показывает загрузку). */
    private val _closing = MutableStateFlow<String?>(null)
    val closing: StateFlow<String?> = _closing.asStateFlow()

    private val _ads = MutableStateFlow(AdToggleState())
    val ads: StateFlow<AdToggleState> = _ads.asStateFlow()

    private val _notice = MutableStateFlow<AccountNotice?>(null)
    val notice: StateFlow<AccountNotice?> = _notice.asStateFlow()

    private var sessionsJob: Job? = null

    init {
        // флаги рекламы и имена могли поменять на сайте; гостю запрашивать нечего
        if (session.session.value is Session.User) viewModelScope.launch { session.refreshProfile() }
    }

    fun consumeNotice() { _notice.value = null }

    // ── Формы ──

    fun openForm(kind: AccountEdit) {
        val p = (state.value as? Session.User)?.profile
        _form.value = AccountForm.of(kind, p?.nickname, p?.login)
    }

    fun closeForm() { _form.value = null }
    fun onKey(e: KeyboardEvent) = _form.update { it?.onKey(e) }
    fun setText(text: String) = _form.update { it?.withText(text) }
    fun focusField(i: Int) = _form.update { it?.focus(i) }
    fun toggleShowPassword() = _form.update { it?.copy(showPassword = !it.showPassword) }

    /** «Далее» на клавиатуре: следующее поле, а на последнем — сохранить. */
    fun next() {
        val f = _form.value ?: return
        if (f.isLast) submit() else _form.value = f.focus(f.current + 1)
    }

    fun submit() {
        val f = _form.value ?: return
        if (f.busy || f.done) return
        val profile = (state.value as? Session.User)?.profile
        val local = validate(f, profile?.nickname, profile?.login)
        if (local != null) {
            _form.value = f.copy(error = local, current = local.field)
            return
        }
        _form.value = f.copy(busy = true, error = null)
        viewModelScope.launch {
            val error: FormError? = try {
                when (f.kind) {
                    AccountEdit.Nickname -> session.applyProfile(api.updateNickname(f.fields[0].text.trim()))
                    AccountEdit.Login -> session.applyProfile(api.updateLogin(f.fields[0].text))
                    AccountEdit.Password -> api.updatePassword(f.fields[0].text, f.fields[1].text, f.fields[2].text)
                }
                null
            } catch (e: CancellationException) {
                throw e
            } catch (e: AccountFormException) {
                FormError(text = e.message?.takeIf { it.isNotBlank() }, res = R.string.account_error_generic.takeIf { e.message.isNullOrBlank() }, field = fieldIndex(f.kind, e.field))
            } catch (_: SessionExpiredException) {
                // сервер закрыл сессию: приложение само покажет «войдите снова»
                _form.value = null
                return@launch
            } catch (_: Exception) {
                FormError(res = R.string.account_error_network)
            }
            if (error == null) {
                // форму закрыли, пока шёл запрос, или уже открыли другую — её ответ не трогает
                _form.update { cur -> if (cur?.busy == true) cur.copy(busy = false, done = true) else cur }
                _notice.value = when (f.kind) {
                    AccountEdit.Nickname -> AccountNotice.Nickname
                    AccountEdit.Login -> AccountNotice.Login
                    AccountEdit.Password -> AccountNotice.Password
                }
            } else {
                _form.update { cur ->
                    val base = cur?.takeIf { it.busy } ?: return@update cur
                    // неверный текущий пароль — стираем его, как в форме входа
                    val cleared = if (f.kind == AccountEdit.Password && error.field == 0 && error.text != null) {
                        base.copy(fields = base.fields.mapIndexed { i, t -> if (i == 0) t.clear() else t })
                    } else base
                    cleared.copy(busy = false, error = error, current = error.field)
                }
            }
        }
    }

    // ── Сессии ──

    fun loadSessions() {
        if (state.value !is Session.User) return
        sessionsJob?.cancel()
        if (_sessions.value !is UiState.Content) _sessions.value = UiState.Loading
        sessionsJob = viewModelScope.launch {
            _sessions.value = try {
                val list = api.sessions().sortedWith(compareByDescending<UserSessionDto> { it.isCurrent }.thenByDescending { it.lastActive.orEmpty() })
                UiState.Content(list)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                UiState.Error(e.message.orEmpty())
            }
        }
    }

    fun closeSession(id: String) {
        if (_closing.value != null) return
        _closing.value = id
        viewModelScope.launch {
            val ok = runCatching { api.closeSession(id) }.isSuccess
            if (ok) {
                _sessions.update { s -> (s as? UiState.Content)?.let { c -> UiState.Content(c.data.filterNot { it.id == id }) } ?: s }
                _notice.value = AccountNotice.SessionClosed
            }
            _closing.value = null
            loadSessions()
        }
    }

    fun closeOthers() {
        if (_closing.value != null) return
        _closing.value = OTHERS
        viewModelScope.launch {
            val ok = runCatching { api.closeOtherSessions() }.isSuccess
            if (ok) {
                _sessions.update { s -> (s as? UiState.Content)?.let { c -> UiState.Content(c.data.filter { it.isCurrent }) } ?: s }
                _notice.value = AccountNotice.OthersClosed
            }
            _closing.value = null
            loadSessions()
        }
    }

    // ── Реклама ──

    fun toggleAd(t: AdToggle) {
        if (state.value !is Session.User || t in _ads.value.busy) return
        _ads.update { it.copy(busy = it.busy + t, failed = null) }
        viewModelScope.launch {
            val p = runCatching { api.toggleAd(t) }.getOrNull()
            if (p != null) session.applyProfile(p) else _ads.update { it.copy(failed = t) }
            // повторное нажатие сразу после первого сервер пропускает (§7.4): даём ему остыть
            delay(TOGGLE_COOLDOWN_MS)
            _ads.update { it.copy(busy = it.busy - t) }
        }
    }

    /** Выход из настроек: сначала отправляем несохранённый прогресс (как в профиле). */
    fun signOut() {
        viewModelScope.launch { sync.signOut() }
    }

    companion object {
        const val OTHERS = "*"
        const val TOGGLE_COOLDOWN_MS = 2_500L

        fun validate(f: AccountForm, nickname: String?, login: String?): FormError? {
            val p = when (f.kind) {
                AccountEdit.Nickname -> AccountRules.nickname(f.fields[0].text, nickname)
                AccountEdit.Login -> AccountRules.login(f.fields[0].text, login)
                AccountEdit.Password -> AccountRules.password(f.fields[1].text, f.fields[2].text)
            } ?: return null
            val field = if (f.kind == AccountEdit.Password) (if (p == AccountRules.Problem.Mismatch) 2 else 1) else 0
            val res = when (p) {
                AccountRules.Problem.Empty -> R.string.account_error_empty
                AccountRules.Problem.TooLong -> if (f.kind == AccountEdit.Nickname) R.string.account_error_nickname_long else if (f.kind == AccountEdit.Login) R.string.account_error_login_long else R.string.account_error_password_long
                AccountRules.Problem.TooShort -> if (f.kind == AccountEdit.Login) R.string.account_error_login_short else R.string.account_error_password_short
                AccountRules.Problem.BadChars -> R.string.account_error_login_chars
                AccountRules.Problem.Same -> R.string.account_error_same
                AccountRules.Problem.Mismatch -> R.string.account_error_mismatch
            }
            return FormError(res = res, field = field)
        }

        fun fieldIndex(kind: AccountEdit, field: String?): Int = when (kind) {
            AccountEdit.Password -> when (field) {
                "new_password" -> 1
                "new_password_confirmation" -> 2
                else -> 0
            }
            else -> 0
        }
    }
}
