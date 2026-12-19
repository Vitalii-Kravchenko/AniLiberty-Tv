package com.anilibertytv.box.feature.login

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.anilibertytv.box.R
import com.anilibertytv.box.core.account.SessionRepository
import com.anilibertytv.box.core.designsystem.KeyboardEvent
import com.anilibertytv.shared.account.AccountApi
import com.anilibertytv.shared.account.OtpState
import com.anilibertytv.shared.account.PasswordLoginResult
import com.anilibertytv.shared.account.asOtpClient
import com.anilibertytv.shared.account.otpLoginFlow
import com.anilibertytv.shared.input.KeyboardLayout
import com.anilibertytv.shared.input.TextInput
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

/** Поле формы входа по паролю. */
enum class LoginField { Login, Password }

/** Состояние формы входа по паролю (макет 23). [error] — строка из ресурсов. */
data class PasswordForm(
    val login: TextInput = TextInput(maxLength = 120),
    val password: TextInput = TextInput(maxLength = 120),
    val current: LoginField = LoginField.Login,
    val layout: KeyboardLayout = KeyboardLayout.Latin,
    val previous: KeyboardLayout = KeyboardLayout.Latin,
    val showPassword: Boolean = false,
    val busy: Boolean = false,
    val error: Int? = null,
) {
    val active: TextInput get() = if (current == LoginField.Login) login else password

    private fun edit(block: (TextInput) -> TextInput): PasswordForm =
        if (current == LoginField.Login) copy(login = block(login), error = null)
        else copy(password = block(password), error = null)

    fun focus(f: LoginField): PasswordForm = copy(current = f, error = null)

    /** Текст из системной клавиатуры или с телефона (⌨). */
    fun withText(text: String): PasswordForm = edit { it.copy(text = text.take(it.maxLength)) }

    /** Клавиша экранной клавиатуры (кроме «Далее», ⌨ и 🎤 — их решает экран). */
    fun onKey(e: KeyboardEvent): PasswordForm = when (e) {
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
}

/**
 * Вход (PLAN §7.1): по коду с телефона (основной) и по логину и паролю (запасной).
 * Опрос кода идёт, только пока экран кода виден ([runOtp] вызывает экран), — уход на форму
 * пароля или сворачивание приложения его останавливает.
 */
@HiltViewModel
class LoginViewModel @Inject constructor(
    private val session: SessionRepository,
    private val api: AccountApi,
    @dagger.hilt.android.qualifiers.ApplicationContext private val context: android.content.Context,
) : ViewModel() {

    /** Есть ли сеть с интернетом: без неё «Войти» сразу говорит «Нет соединения», без «Входим…». */
    private fun online(): Boolean {
        val cm = context.getSystemService(android.net.ConnectivityManager::class.java) ?: return true
        val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return false
        return caps.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    private val _otp = MutableStateFlow<OtpState>(OtpState.Loading)
    val otp: StateFlow<OtpState> = _otp.asStateFlow()

    private val _form = MutableStateFlow(PasswordForm())
    val form: StateFlow<PasswordForm> = _form.asStateFlow()

    private val _done = MutableStateFlow(false)
    /** Вход выполнен: экран закрывается. */
    val done: StateFlow<Boolean> = _done.asStateFlow()

    /** Показ кода и опрос сервера; отменяется вместе с вызывающей корутиной экрана. */
    suspend fun runOtp() {
        _otp.value = OtpState.Loading
        otpLoginFlow(api.asOtpClient(), session.deviceId()).collect { st ->
            _otp.value = st
            if (st is OtpState.Success) finish(st.token)
        }
    }

    private suspend fun finish(token: String) {
        session.signIn(token)
        _done.value = true
    }

    // ── Форма пароля ──

    fun focusField(f: LoginField) = _form.update { it.focus(f) }

    fun toggleShowPassword() = _form.update { it.copy(showPassword = !it.showPassword) }

    fun setText(text: String) = _form.update { it.withText(text) }

    fun onKey(e: KeyboardEvent) {
        if (e == KeyboardEvent.Action) next() else _form.update { it.onKey(e) }
    }

    /** «Далее»: с логина на пароль, с пароля — войти. */
    fun next() {
        if (_form.value.current == LoginField.Login) focusField(LoginField.Password) else submit()
    }

    fun submit() {
        val f = _form.value
        if (f.busy) return
        val login = f.login.text.trim()
        val password = f.password.text
        if (login.isEmpty() || password.isEmpty()) {
            _form.update { it.copy(error = R.string.password_empty, current = if (login.isEmpty()) LoginField.Login else LoginField.Password) }
            return
        }
        if (!online()) {
            _form.update { it.copy(error = R.string.password_network) }
            return
        }
        // прежняя ошибка остаётся до ответа: иначе строка под кнопками пропадала и появлялась
        // снова, а подсказка «Удобнее с телефона?» прыгала вверх-вниз
        _form.update { it.copy(busy = true) }
        viewModelScope.launch {
            val error = try {
                when (val r = api.passwordLogin(login, password)) {
                    is PasswordLoginResult.Success -> {
                        finish(r.token)
                        null
                    }
                    PasswordLoginResult.WrongCredentials -> R.string.password_wrong
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                R.string.password_network
            }
            // пароль после неудачи стираем: на ТВ его набирают заново всё равно с начала
            _form.update {
                if (error == R.string.password_wrong) it.copy(busy = false, error = error, password = it.password.clear(), current = LoginField.Password)
                else it.copy(busy = false, error = error)
            }
        }
    }

    override fun onCleared() {
        // пароль не живёт дольше экрана
        _form.value = PasswordForm()
    }
}
