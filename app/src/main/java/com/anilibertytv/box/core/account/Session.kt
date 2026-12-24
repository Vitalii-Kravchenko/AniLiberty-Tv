package com.anilibertytv.box.core.account

import com.anilibertytv.box.core.database.Viewer
import com.anilibertytv.box.core.util.Freshness
import java.util.concurrent.atomic.AtomicInteger
import com.anilibertytv.shared.account.AccountApi
import com.anilibertytv.shared.account.ProfileDto
import com.anilibertytv.shared.account.TokenSource
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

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

    /**
     * [loaded] — токен прочитан с диска (до этого сессия — [Session.Unknown]). Одним значением: двумя
     * отдельными «прочитан» иногда приходило раньше самого токена, вошедший зритель на миг становился
     * гостем, и вместе с этим стиралась очередь неотправленного прогресса.
     */
    data class State(val loaded: Boolean, val token: String?)

    private val _state = MutableStateFlow(State(loaded = false, token = null))
    val state: StateFlow<State> = _state.asStateFlow()

    private val _expired = Channel<Unit>(Channel.CONFLATED)
    /**
     * Сервер закрыл сессию: показать «Сессия закончилась, войдите снова». Ждёт, пока подсказку заберут:
     * чаще всего это выясняется сразу при запуске, когда экрана ещё нет, и сообщение терялось.
     */
    val expired: Flow<Unit> = _expired.receiveAsFlow()

    init {
        scope.launch {
            val saved = runCatching { store.token() }.getOrNull()
            _state.update { if (it.loaded) it else State(loaded = true, token = saved) }
        }
    }

    override fun token(): String? = _state.value.token

    suspend fun set(token: String?) {
        _state.value = State(loaded = true, token = token)
        store.setToken(token)
    }

    override fun onSessionExpired() {
        if (token() == null) return
        _state.value = State(loaded = true, token = null)
        _expired.trySend(Unit)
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

    /** Профиль вместе с токеном, к которому он относится: ник и история прежнего аккаунта новому не достаются. */
    private class Named(val token: String, val profile: ProfileDto)

    private val profile = MutableStateFlow<Named?>(null)

    val session: StateFlow<Session> = combine(tokens.state, profile, ::sessionOf)
        .stateIn(scope, SharingStarted.Eagerly, Session.Unknown)

    private fun sessionOf(t: TokenHolder.State, p: Named?): Session = when {
        !t.loaded -> Session.Unknown
        t.token == null -> Session.Guest
        else -> Session.User(p?.takeIf { it.token == t.token }?.profile)
    }

    /** Токен и сохранённый профиль прочитаны с диска. */
    private val restored = CompletableDeferred<Unit>()

    /**
     * Чья сейчас история просмотра ([Viewer]): гость, id аккаунта или вошли, но профиль ещё не пришёл.
     * null — токен и профиль ещё читаются с диска.
     */
    val viewer: StateFlow<Int?> = flow {
        restored.await()
        emitAll(
            combine(tokens.state, profile) { t, p ->
                when (val s = sessionOf(t, p)) {
                    Session.Unknown -> null
                    Session.Guest -> Viewer.GUEST
                    is Session.User -> s.profile?.id ?: Viewer.UNNAMED
                }
            },
        )
    }.stateIn(scope, SharingStarted.Eagerly, null)

    /** Ответ аккаунта, спрошенный при [before], ещё нужен: за это время не вышли и не вошли в другой. */
    fun still(before: Int?): Boolean = when (val now = viewer.value) {
        null -> true
        Viewer.GUEST -> false
        else -> before == null || before == Viewer.UNNAMED || before == now
    }

    /**
     * Кто сейчас у телевизора — с ожиданием диска (обычно доли секунды). Для разовых решений сразу
     * после запуска: карточка серии на главном экране ТВ и системная заставка поднимают приложение с
     * нуля, [session] ещё «не знаем», и вошедший зритель получал рекламу, выключенную в аккаунте, и
     * заставку гостя вместо своего «Моё».
     */
    suspend fun known(): Session {
        withTimeoutOrNull(SESSION_WAIT_MS) { restored.await() }
        return sessionOf(tokens.state.value, profile.value)
    }

    val expired: Flow<Unit> get() = tokens.expired

    private val _signedIn = MutableSharedFlow<Boolean>(replay = 1, extraBufferCapacity = 1)
    /** true — только что вошли, false — сессия восстановлена при запуске. */
    val onSignedIn: SharedFlow<Boolean> = _signedIn.asSharedFlow()

    private val fresh = Freshness(Freshness.SHOWN_TTL_MS)
    @Volatile private var missed = false

    /** Растёт, когда профиль поменяли здесь. */
    private val applied = AtomicInteger()

    init {
        scope.launch {
            tokens.state.first { it.loaded }
            val token = tokens.token()
            if (token != null) {
                try {
                    profile.value = store.profile()?.let { Named(token, it) }
                } finally {
                    restored.complete(Unit)
                }
                announce(fresh = false)
                refreshProfile()
            } else {
                restored.complete(Unit)
            }
        }
    }

    suspend fun deviceId(): String = store.deviceId()

    /**
     * Токен получен (код подтвердили или пароль верный). Не в корутине экрана: код уже потрачен, и
     * если зритель в этот миг ушёл с экрана входа, вход всё равно должен сохраниться. Ник
     * подгружается следом — раньше экран входа ждал и его.
     */
    suspend fun signIn(token: String) {
        scope.async {
            profile.value = null
            tokens.set(token)
            announce(fresh = true)
        }.await()
        scope.launch { refreshProfile() }
    }

    /**
     * «Вошли» — только когда это уже видно в [session]: она собирается из токена чуть позже, а
     * избранное и синхронизация первым делом смотрят на неё. Раньше сигнала она почти всегда не
     * успевала, и на занятой приставке ♥ и «Моё» могли остаться пустыми до перезапуска.
     */
    private suspend fun announce(fresh: Boolean) {
        withTimeoutOrNull(SESSION_WAIT_MS) { session.first { it.isUser } }
        _signedIn.tryEmit(fresh)
    }

    suspend fun refreshProfile() {
        val asked = tokens.token() ?: return
        val before = applied.get()
        val p = runCatching { api.profile() }.getOrNull()
        missed = p == null
        // пока шёл ответ, вышли или вошли в другой аккаунт — это уже чужой ник; или сменили ник и
        // рекламу в настройках — тогда этот ответ старше и вернул бы переключатель назад
        if (p == null || tokens.token() != asked || applied.get() != before) return
        // отметка — раньше самого профиля: кто его увидел, уже не спросит второй раз
        fresh.loaded()
        profile.value = Named(asked, p)
        store.setProfile(p)
    }

    /** Профиль не пришёл при запуске или получен давно: рекламу и ник могли поменять на сайте. */
    suspend fun refreshIfOld() { if (missed || fresh.stale()) refreshProfile() }

    /** Профиль из ответа настроек (никнейм, логин, реклама): сразу на экраны, без лишнего запроса. */
    suspend fun applyProfile(p: ProfileDto) {
        val token = tokens.token() ?: return
        applied.incrementAndGet()
        profile.value = Named(token, p)
        store.setProfile(p)
    }

    /** Выход: сессия на сервере закрывается, токен забывается; история аккаунта ждёт на устройстве, но видна только в нём. */
    suspend fun signOut() {
        // сервер не отвечает — выходим всё равно: на этом устройстве токен забыт
        withTimeoutOrNull(LOGOUT_WAIT_MS) { api.logout() }
        tokens.set(null)
        profile.value = null
    }

    private companion object {
        const val LOGOUT_WAIT_MS = 5_000L
        const val SESSION_WAIT_MS = 5_000L
    }
}
