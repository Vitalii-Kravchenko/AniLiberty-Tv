package com.anilibertytv.box.core.account

import com.anilibertytv.shared.account.AccountApi
import com.anilibertytv.shared.account.ProfileDto
import com.anilibertytv.shared.account.TokenSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** Кто смотрит: ещё не знаем (читаем диск), гость или вошедший зритель. */
sealed interface Session {
    data object Unknown : Session
    data object Guest : Session

    /** [profile] — null, пока профиль не загружен (сразу после входа без сети). */
    data class User(val profile: ProfileDto?) : Session

    val isUser: Boolean get() = this is User
}

/**
 * Токен в памяти. Отдельно от [SessionRepository], потому что его читает [AccountApi],
 * а сессии сам [AccountApi] нужен — так нет круговой зависимости.
 */
class TokenHolder(private val store: AccountStore) : TokenSource {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _token = MutableStateFlow<String?>(null)
    val token: StateFlow<String?> = _token.asStateFlow()

    /** Токен прочитан с диска (до этого сессия — [Session.Unknown]). */
    val loaded = MutableStateFlow(false)

    private val _expired = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    /** Сервер закрыл сессию (401): показать «Сессия закончилась, войдите снова». */
    val expired: SharedFlow<Unit> = _expired.asSharedFlow()

    init {
        scope.launch {
            _token.value = runCatching { store.token() }.getOrNull()
            loaded.value = true
        }
    }

    override fun token(): String? = _token.value

    suspend fun set(token: String?) {
        _token.value = token
        store.setToken(token)
    }

    override fun onSessionExpired() {
        if (_token.value == null) return
        _token.value = null
        _expired.tryEmit(Unit)
        scope.launch { store.setToken(null) }
    }
}

/**
 * Вход и выход (PLAN §7.1, §7.2). Экранам нужна только [session]: меню показывает «Войти»
 * или ник, «Моё» — заглушку или списки. После входа и при каждом запуске [onSignedIn]
 * сообщает синхронизации и избранному, что пора загрузиться.
 */
class SessionRepository(
    private val tokens: TokenHolder,
    private val store: AccountStore,
    private val api: AccountApi,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val profile = MutableStateFlow<ProfileDto?>(null)

    val session: StateFlow<Session> = combine(tokens.loaded, tokens.token, profile) { loaded, token, p ->
        when {
            !loaded -> Session.Unknown
            token == null -> Session.Guest
            else -> Session.User(p)
        }
    }.stateIn(scope, SharingStarted.Eagerly, Session.Unknown)

    val expired: SharedFlow<Unit> get() = tokens.expired

    private val _signedIn = MutableSharedFlow<Boolean>(replay = 1, extraBufferCapacity = 1)
    /** true — только что вошли (перенести прогресс гостя), false — сессия восстановлена при запуске. */
    val onSignedIn: SharedFlow<Boolean> = _signedIn.asSharedFlow()

    init {
        scope.launch {
            tokens.loaded.first { it }
            if (tokens.token() != null) {
                profile.value = store.profile()
                _signedIn.tryEmit(false)
                refreshProfile()
            }
        }
    }

    suspend fun deviceId(): String = store.deviceId()

    /** Токен получен (код подтвердили или пароль верный). */
    suspend fun signIn(token: String) {
        profile.value = null
        tokens.set(token)
        _signedIn.tryEmit(true)
        refreshProfile()
    }

    suspend fun refreshProfile() {
        val p = runCatching { api.profile() }.getOrNull() ?: return
        profile.value = p
        store.setProfile(p)
    }

    /** Профиль из ответа настроек (никнейм, логин, реклама): сразу на экраны, без лишнего запроса. */
    suspend fun applyProfile(p: ProfileDto) {
        if (tokens.token() == null) return
        profile.value = p
        store.setProfile(p)
    }

    /** Выход: сессия на сервере закрывается, токен забывается; прогресс на устройстве остаётся. */
    suspend fun signOut() {
        api.logout()
        tokens.set(null)
        profile.value = null
    }
}
