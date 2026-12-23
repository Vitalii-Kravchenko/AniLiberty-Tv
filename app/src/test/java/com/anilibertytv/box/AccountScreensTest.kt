package com.anilibertytv.box

import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import com.anilibertytv.box.core.util.UiState
import com.anilibertytv.box.feature.account.AccountEdit
import com.anilibertytv.box.feature.account.AccountForm
import com.anilibertytv.box.feature.account.AccountFormActions
import com.anilibertytv.box.feature.account.AccountFormContent
import com.anilibertytv.box.feature.account.AccountHostLayout
import com.anilibertytv.box.feature.account.AccountPaneActions
import com.anilibertytv.box.feature.account.AccountPaneState
import com.anilibertytv.box.feature.account.AccountSettingsViewModel
import com.anilibertytv.box.feature.account.AdToggleState
import com.anilibertytv.box.feature.account.NoAccountActions
import com.anilibertytv.box.feature.settings.SettingsAccount
import com.anilibertytv.box.feature.settings.SettingsContent
import com.anilibertytv.box.feature.settings.SettingsSection
import com.anilibertytv.box.feature.update.UpdateActions
import com.anilibertytv.shared.account.AdToggle
import com.anilibertytv.shared.account.SessionLocationDto
import com.anilibertytv.shared.account.UserSessionDto
import com.anilibertytv.box.core.update.UpdateSettings
import com.anilibertytv.box.core.update.UpdateState
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.unit.Density
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.anilibertytv.box.core.designsystem.AniLibertyTheme
import com.anilibertytv.box.core.designsystem.KeyboardEvent
import com.anilibertytv.box.feature.login.LoginCodeContent
import com.anilibertytv.box.feature.login.LoginField
import com.anilibertytv.box.feature.login.PasswordActions
import com.anilibertytv.box.feature.login.PasswordContent
import com.anilibertytv.box.feature.login.PasswordForm
import com.anilibertytv.box.feature.profile.ProfileAvatar
import com.anilibertytv.box.feature.profile.ProfileContent
import com.anilibertytv.box.feature.profile.ProfileStats
import com.anilibertytv.box.navigation.AppScaffold
import com.anilibertytv.box.navigation.RailAccount
import com.anilibertytv.box.navigation.RailItem
import com.anilibertytv.shared.account.OtpState
import com.anilibertytv.shared.account.ProfileDto
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Вход по коду и паролю, профиль и «Войти» в меню (этап 3, макеты 22, 23, 25). */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "ru-w960dp-h540dp-land-television-xhdpi")
class AccountScreensTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val profile = ProfileDto(id = 1, login = "animeshnik_488", nickname = "Animeshnik", createdAt = "2021-03-01T10:00:00+00:00")

    private fun focused(): String {
        val c = compose.onAllNodes(isFocused()).onLast().fetchSemanticsNode().config
        return (c.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text } + c.getOrNull(SemanticsProperties.ContentDescription).orEmpty()).joinToString(" ")
    }

    private fun key(k: Key) {
        compose.onAllNodes(isRoot()).onLast().performKeyInput { pressKey(k) }
        compose.waitForIdle()
    }

    private fun shot(name: String) = captureScreen("build/outputs/roborazzi/$name.png")

    private fun code(state: OtpState = OtpState.Code("482915", 107_000), fontScale: Float = 1f) {
        compose.setContent {
            val d = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(d.density, fontScale)) {
                AniLibertyTheme { LoginCodeContent(state, onPassword = {}) }
            }
        }
        compose.waitForIdle()
    }

    @Test fun codeScreen() {
        code()
        compose.onNode(hasText("482 915")).assertExists()
        compose.onNode(hasText("Код действует 1:47")).assertExists()
        // стартовый фокус — «Войти по паролю»: код вводят на телефоне, на ТВ нажимать нечего
        assertTrue(focused().contains("Войти по паролю"))
        shot("login-code")
    }

    @Test fun codeTimerTicks() {
        code(OtpState.Code("482915", 5_000))
        compose.mainClock.advanceTimeBy(3_100)
        compose.waitForIdle()
        compose.onNode(hasText("Код действует 0:02")).assertExists()
    }

    @Test fun codeLoadingAndOffline() {
        var st by mutableStateOf<OtpState>(OtpState.Loading)
        compose.setContent { AniLibertyTheme { LoginCodeContent(st, onPassword = {}) } }
        compose.onNode(hasText("Получаем код…")).assertExists()
        st = OtpState.Offline(5_000)
        compose.waitForIdle()
        compose.onNode(hasText("Нет соединения с сайтом — пробуем снова…")).assertExists()
        shot("login-code-offline")
    }

    @Test fun codeFont130() {
        code(fontScale = 1.3f)
        shot("login-code-font130")
    }

    @Config(qualifiers = "ru-w960dp-h540dp-land-television-tvdpi")
    @Test fun code720p() { code(); shot("login-code-720p") }

    @Config(qualifiers = "ru-w960dp-h540dp-land-television-xxxhdpi")
    @Test fun code4k() { code(); shot("login-code-4k") }

    @Config(qualifiers = "ru-w1260dp-h540dp-land-television-xhdpi")
    @Test fun code21x9() { code(); shot("login-code-21x9") }

    // ── пароль ──

    private class FormHolder(start: PasswordForm) : PasswordActions {
        var form by mutableStateOf(start)
        var submitted = 0
        override fun onKey(e: KeyboardEvent) { form = if (e == KeyboardEvent.Action) { next(); form } else form.onKey(e) }
        override fun focusField(f: LoginField) { form = form.focus(f) }
        override fun setText(text: String) { form = form.withText(text) }
        override fun toggleShow() { form = form.copy(showPassword = !form.showPassword) }
        override fun next() { if (form.current == LoginField.Login) focusField(LoginField.Password) else submit() }
        override fun submit() { submitted++ }
    }

    private fun password(start: PasswordForm = PasswordForm(), fontScale: Float = 1f): FormHolder {
        val h = FormHolder(start)
        compose.setContent {
            val d = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(d.density, fontScale)) {
                AniLibertyTheme { PasswordContent(h.form, h) }
            }
        }
        compose.waitForIdle()
        return h
    }

    private fun filled() = PasswordForm()
        .let { f -> "animeshnik_488".fold(f) { a, c -> a.onKey(KeyboardEvent.Type(c)) } }
        .focus(LoginField.Password)
        .let { f -> "secret12".fold(f) { a, c -> a.onKey(KeyboardEvent.Type(c)) } }

    /** USB-клавиатура: Enter — «Далее» один раз, и его отпускание не печатает букву, что в фокусе. */
    @Test fun usbKeyboardEnterIsNext() {
        val h = password()
        fun type(k: List<Key>) = k.forEach(::key)
        type(listOf(Key.A, Key.B, Key.Enter))
        assertEquals("ab" to "", h.form.login.text to h.form.password.text)
        assertEquals(LoginField.Password, h.form.current)
        type(listOf(Key.C, Key.D, Key.Enter))
        assertEquals("cd" to 1, h.form.password.text to h.submitted)
        // пульт, который шлёт Enter вместо OK: пошли стрелками — Enter нажимает клавишу экрана
        type(listOf(Key.DirectionRight, Key.Enter))
        assertEquals("cdw", h.form.password.text)
    }

    @Test fun passwordTypingAndNext() {
        val h = password()
        // стартовый фокус — первая буква клавиатуры, печатает в «Логин»
        assertEquals("q", focused().lowercase())
        key(Key.DirectionCenter)
        assertEquals("q", h.form.login.text)
        // «Далее» переводит на пароль, второе — «Войти»
        compose.onAllNodes(hasText("Далее")).onFirst().requestFocus()
        key(Key.DirectionCenter)
        assertEquals(LoginField.Password, h.form.current)
        compose.onAllNodes(hasText("Войти")).onLast().assertExists()
        compose.onAllNodes(hasText("w")).onFirst().requestFocus()
        key(Key.DirectionCenter)
        assertEquals("w", h.form.password.text)
        // пароль скрыт точками
        compose.onNode(hasText("•")).assertExists()
        assertEquals(0, h.submitted)
    }

    @Test fun passwordScreen() {
        password(filled())
        compose.onAllNodes(hasText("k")).onFirst().requestFocus()
        compose.waitForIdle()
        shot("login-password")
    }

    @Test fun passwordError() {
        password(filled().copy(error = R.string.password_wrong, showPassword = true))
        compose.onNode(hasText("Неверный логин или пароль")).assertExists()
        compose.onNode(hasText("secret12")).assertExists()
        shot("login-password-error")
    }

    @Test fun passwordFont130() {
        password(filled(), fontScale = 1.3f)
        shot("login-password-font130")
    }

    @Config(qualifiers = "ru-w960dp-h540dp-land-television-tvdpi")
    @Test fun password720p() { password(filled()); shot("login-password-720p") }

    @Config(qualifiers = "ru-w1260dp-h540dp-land-television-xhdpi")
    @Test fun password21x9() { password(filled()); shot("login-password-21x9") }

    @Test fun forgotPasswordSheet() {
        password()
        compose.onNode(hasText("Забыли пароль?")).requestFocus()
        compose.waitForIdle()
        key(Key.DirectionCenter)
        compose.onNode(hasText("Восстановление пароля")).assertExists()
        assertTrue(focused().contains("Понятно"))
        shot("login-forgot")
    }

    // ── профиль и меню ──

    private val sessions = listOf(
        UserSessionDto("tv", isCurrent = true, location = SessionLocationDto("Ukraine", "UA"), lastActive = "2026-12-17T10:00:00+00:00"),
        UserSessionDto(
            "pc",
            browser = JsonObject(mapOf("name" to JsonPrimitive("Chrome"), "version" to JsonPrimitive(143))),
            device = JsonObject(mapOf("name" to JsonPrimitive(false), "platform" to JsonPrimitive("Windows"))),
            location = SessionLocationDto("Ukraine", "UA"),
            isDesktop = true,
            lastActive = "2026-12-16T21:40:00+00:00",
        ),
        UserSessionDto(
            "phone",
            browser = JsonObject(mapOf("name" to JsonPrimitive("Safari"), "version" to JsonPrimitive(27.2))),
            device = JsonObject(mapOf("name" to JsonPrimitive("iPhone"), "platform" to JsonPrimitive("iOS"))),
            location = SessionLocationDto("Ukraine", "UA"),
            isMobile = true,
            lastActive = "2026-12-15T08:05:00+00:00",
        ),
    )
    private val adsProfile = profile.copy(isWithVideoAds = true, isWithVideoAdsAlways = false, isWithContentAds = true)

    private class RecordingActions : AccountPaneActions {
        val log = mutableListOf<String>()
        override fun edit(kind: AccountEdit) { log += "edit:$kind" }
        override fun toggleAd(t: AdToggle) { log += "ad:$t" }
        override fun askClose(id: String) { log += "close:$id" }
        override fun retrySessions() { log += "retry" }
    }

    private fun profileScreen(
        p: ProfileDto? = adsProfile,
        fontScale: Float = 1f,
        pane: AccountPaneState = AccountPaneState(UiState.Content(sessions)),
        actions: AccountPaneActions = NoAccountActions,
    ) {
        compose.setContent {
            val d = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(d.density, fontScale)) {
                AniLibertyTheme {
                    AppScaffold(
                        RailItem.Account, {},
                        account = RailAccount(true, p?.displayName.orEmpty(), avatar = { s -> ProfileAvatar(p, s) }),
                    ) {
                        ProfileContent(p, ProfileStats(favorites = 18, watching = 7, watched = 64, planned = 23), onSignOut = {}, account = pane, actions = actions)
                    }
                }
            }
        }
        compose.waitForIdle()
    }

    @Test fun profile() {
        profileScreen()
        compose.onAllNodes(hasText("Animeshnik")).onFirst().assertExists()
        compose.onNode(hasText("@animeshnik_488 · с 2021 года")).assertExists()
        assertTrue(focused().contains("Сменить никнейм"))
        // макет 25: справа реклама и сессии, своя — «Текущая», остальные закрываются
        compose.onNode(hasText("СЕССИИ · 3 УСТРОЙСТВА")).assertExists()
        compose.onNode(hasText("Текущая")).assertExists()
        compose.onNode(hasText("Chrome 143 · Windows")).assertExists()
        compose.onNode(hasText("Safari 27.2 · iPhone")).assertExists()
        compose.onNode(hasText("Этот телевизор · AniLiberty")).assertExists()
        compose.onNode(hasText("Украина · сейчас")).assertExists()
        shot("profile")
    }

    @Test fun profileLogoutConfirm() {
        profileScreen()
        compose.onNode(hasText("Выйти из аккаунта")).requestFocus()
        compose.waitForIdle()
        key(Key.DirectionCenter)
        compose.onNode(hasText("Выйти из аккаунта?")).assertExists()
        compose.onNode(hasText("Остаться")).assertExists()
        shot("profile-logout")
    }

    @Test fun profileFont130() {
        profileScreen(fontScale = 1.3f)
        shot("profile-font130")
    }

    @Config(qualifiers = "ru-w960dp-h540dp-land-television-tvdpi")
    @Test fun profile720p() { profileScreen(); shot("profile-720p") }

    @Test fun railGuestLogin() {
        compose.setContent { AniLibertyTheme { AppScaffold(RailItem.Home, {}, forceExpanded = true) {} } }
        compose.onNode(hasText("Войти")).assertExists()
        compose.onNode(hasText("код с телефона или пароль")).assertExists()
        shot("rail-guest")
    }

    @Test fun railSignedIn() {
        compose.setContent {
            AniLibertyTheme {
                AppScaffold(RailItem.Home, {}, forceExpanded = true, account = RailAccount(true, "Animeshnik", avatar = { s -> ProfileAvatar(profile, s) })) {}
            }
        }
        compose.onNode(hasText("Animeshnik")).assertExists()
        shot("rail-user")
    }

    @Config(qualifiers = "ru-w1260dp-h540dp-land-television-xhdpi")
    @Test fun profile21x9() { profileScreen(); shot("profile-21x9") }

    @Test fun profileActions() {
        val a = RecordingActions()
        profileScreen(actions = a)
        key(Key.DirectionCenter)
        compose.onNode(hasText("Показывать контентную рекламу")).requestFocus()
        compose.waitForIdle()
        key(Key.DirectionCenter)
        // своя сессия не в фокусе: вниз с последнего переключателя — сразу на чужую
        compose.onNode(hasText("Chrome 143 · Windows")).requestFocus()
        compose.waitForIdle()
        key(Key.DirectionCenter)
        compose.onNode(hasText("Выйти на других устройствах")).requestFocus()
        compose.waitForIdle()
        key(Key.DirectionCenter)
        assertEquals(listOf("edit:Nickname", "ad:ContentAds", "close:pc", "close:*"), a.log)
    }

    @Test fun profileSessionsLoading() {
        profileScreen(pane = AccountPaneState(UiState.Loading))
        compose.onNode(hasText("СЕССИИ")).assertExists()
        shot("profile-sessions-loading")
    }

    @Test fun profileSessionsError() {
        val a = RecordingActions()
        profileScreen(pane = AccountPaneState(UiState.Error("boom")), actions = a)
        compose.onNode(hasText("Не удалось загрузить список сессий")).assertExists()
        compose.onNode(hasText("Повторить")).requestFocus()
        compose.waitForIdle()
        key(Key.DirectionCenter)
        assertEquals(listOf("retry"), a.log)
    }

    @Test fun profileOnlyThisDevice() {
        profileScreen(pane = AccountPaneState(UiState.Content(sessions.take(1))))
        compose.onNode(hasText("Других активных сессий нет")).assertExists()
        compose.onNode(hasText("Выйти на других устройствах")).assertDoesNotExist()
    }

    // ── формы смены никнейма, логина и пароля (§7.4) ──

    /** Форма с той же логикой, что у ViewModel (клавиши, «Далее», проверки), без сервера. */
    /** Профиль внутри [AccountHostLayout]: форма открывается по OK, закрывается Назад или сохранением. */
    private fun hostedProfile(): () -> AccountForm? {
        var current: AccountForm? = null
        compose.setContent {
            var f by remember { mutableStateOf<AccountForm?>(null) }
            val actions = remember {
                object : AccountFormActions {
                    fun set(n: AccountForm?) { f = n; current = n }
                    override fun onKey(e: KeyboardEvent) = set(f?.onKey(e))
                    override fun focusField(i: Int) = set(f?.focus(i))
                    override fun setText(text: String) = set(f?.withText(text))
                    override fun toggleShow() = Unit
                    override fun next() = Unit
                    override fun submit() = set(f?.copy(done = true))
                    override fun close() = set(null)
                }
            }
            AniLibertyTheme {
                AppScaffold(RailItem.Account, {}, account = RailAccount(true, "Animeshnik")) {
                    AccountHostLayout(
                        form = f,
                        pane = AccountPaneState(UiState.Content(sessions)),
                        notice = null,
                        formActions = actions,
                        onEdit = { k -> actions.set(AccountForm.of(k, profile.nickname, profile.login)) },
                        onToggleAd = {}, onRetrySessions = {}, onCloseSession = {}, onNoticeDone = {},
                    ) { pane, a ->
                        ProfileContent(adsProfile, ProfileStats(favorites = 18), onSignOut = {}, account = pane, actions = a)
                    }
                }
            }
        }
        compose.waitForIdle()
        return { current }
    }

    @Test fun formBackReturnsFocusToRow() {
        val f = hostedProfile()
        compose.onNode(hasText("Сменить логин")).requestFocus()
        compose.waitForIdle()
        key(Key.DirectionCenter)
        compose.onNode(hasText("Ваш логин", ignoreCase = true)).assertExists()
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.waitForIdle()
        assertEquals(null, f())
        compose.onNode(hasText("Сменить логин") and isFocused()).assertExists()
        // стрелки снова ходят по экрану
        key(Key.DirectionDown)
        compose.onNode(hasText("Сменить пароль") and isFocused()).assertExists()
    }

    @Test fun formSaveReturnsFocusToRow() {
        val f = hostedProfile()
        compose.onNode(hasText("Сменить пароль")).requestFocus()
        compose.waitForIdle()
        key(Key.DirectionCenter)
        compose.onAllNodes(hasText("Обновить пароль")).onFirst().requestFocus()
        compose.waitForIdle()
        key(Key.DirectionCenter)
        compose.waitForIdle()
        assertEquals(null, f())
        compose.onNode(hasText("Сменить пароль") and isFocused()).assertExists()
    }

    /** Профиль со списком входов [list]: закрытые входы из него уходят, как после ответа сервера. */
    private fun liveSessions(list: MutableState<UiState<List<UserSessionDto>>>) {
        val none = object : AccountFormActions {
            override fun onKey(e: KeyboardEvent) = Unit
            override fun focusField(i: Int) = Unit
            override fun setText(text: String) = Unit
            override fun toggleShow() = Unit
            override fun next() = Unit
            override fun submit() = Unit
            override fun close() = Unit
        }
        compose.setContent {
            AniLibertyTheme {
                AppScaffold(RailItem.Account, {}, account = RailAccount(true, "Animeshnik")) {
                    AccountHostLayout(
                        form = null, pane = AccountPaneState(list.value), notice = null, formActions = none,
                        onEdit = {}, onToggleAd = {}, onRetrySessions = {}, onNoticeDone = {},
                        onCloseSession = { id ->
                            val now = (list.value as UiState.Content).data
                            list.value = UiState.Content(now.filter { it.isCurrent || (id != AccountSettingsViewModel.OTHERS && it.id != id) })
                        },
                    ) { pane, a -> ProfileContent(adsProfile, ProfileStats(favorites = 18), onSignOut = {}, account = pane, actions = a) }
                }
            }
        }
        compose.waitForIdle()
    }

    private fun focusLeft(): Float {
        val f = compose.onAllNodes(isFocused()).fetchSemanticsNodes()
        assertEquals("в фокусе ровно одно", 1, f.size)
        assertTrue("фокус виден целиком: ${f[0].boundsInRoot}", f[0].boundsInRoot.height >= f[0].size.height - 1)
        return f[0].boundsInRoot.left
    }

    /** Закрыли чужой вход — строка ушла, а фокус остался в списке входов, а не в меню. */
    @Test fun closedSessionKeepsFocusInList() {
        liveSessions(mutableStateOf(UiState.Content(sessions)))
        val row = compose.onNode(hasText("Закрыть", substring = true) and hasText("Windows", substring = true))
        row.requestFocus()
        compose.waitForIdle()
        val left = focusLeft()
        key(Key.DirectionCenter)
        compose.mainClock.advanceTimeBy(600)
        compose.onNode(hasText("Да, закрыть")).requestFocus()
        key(Key.DirectionCenter)
        compose.mainClock.advanceTimeBy(1_000)
        compose.waitForIdle()
        assertEquals(left, focusLeft(), 1f)
        compose.onNode(hasText("iPhone", substring = true) and isFocused()).assertExists()
    }

    @Test fun closedOthersKeepsFocus() {
        liveSessions(mutableStateOf(UiState.Content(sessions)))
        compose.onNode(hasText("Выйти на других устройствах")).requestFocus()
        compose.waitForIdle()
        key(Key.DirectionCenter)
        compose.mainClock.advanceTimeBy(600)
        compose.onNode(hasText("Да, закрыть")).requestFocus()
        key(Key.DirectionCenter)
        compose.mainClock.advanceTimeBy(1_000)
        compose.waitForIdle()
        focusLeft()
    }

    /** Список обновился сам, пока фокус на кнопке под ним. */
    @Test fun grownListKeepsButtonVisible() {
        val list = mutableStateOf<UiState<List<UserSessionDto>>>(UiState.Content(sessions))
        liveSessions(list)
        compose.onNode(hasText("Выйти на других устройствах")).requestFocus()
        compose.waitForIdle()
        list.value = UiState.Content(sessions + (0 until 5).map { sessions[1].copy(id = "x$it") })
        compose.mainClock.advanceTimeBy(1_000)
        compose.waitForIdle()
        focusLeft()
    }

    private fun form(kind: AccountEdit, fontScale: Float = 1f, prepare: (AccountForm) -> AccountForm = { it }): () -> AccountForm {
        var current = prepare(AccountForm.of(kind, profile.nickname, profile.login))
        compose.setContent {
            var f by remember { mutableStateOf(current) }
            val actions = remember {
                object : AccountFormActions {
                    fun set(n: AccountForm) { f = n; current = n }
                    override fun onKey(e: KeyboardEvent) = set(f.onKey(e))
                    override fun focusField(i: Int) = set(f.focus(i))
                    override fun setText(text: String) = set(f.withText(text))
                    override fun toggleShow() = set(f.copy(showPassword = !f.showPassword))
                    override fun next() = if (f.isLast) submit() else set(f.focus(f.current + 1))
                    override fun submit() {
                        val e = AccountSettingsViewModel.validate(f, profile.nickname, profile.login)
                        set(if (e != null) f.copy(error = e, current = e.field) else f.copy(done = true))
                    }
                    override fun close() = Unit
                }
            }
            val d = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(d.density, fontScale)) {
                AniLibertyTheme { AppScaffold(RailItem.Settings, {}) { AccountFormContent(f, actions) } }
            }
        }
        compose.waitForIdle()
        return { current }
    }

    @Test fun nicknameForm() {
        val f = form(AccountEdit.Nickname)
        compose.onAllNodes(hasText("Animeshnik")).onFirst().assertExists()
        // фокус сразу на клавиатуре (первая буква): OK дописывает её к нику
        key(Key.DirectionCenter)
        assertTrue(f().fields[0].text.startsWith("Animeshnik"))
        assertEquals(11, f().fields[0].text.length)
        shot("account-nickname")
    }

    @Test fun nicknameSameIsError() {
        val f = form(AccountEdit.Nickname)
        compose.onAllNodes(hasText("Сохранить")).onFirst().requestFocus()
        compose.waitForIdle()
        key(Key.DirectionCenter)
        compose.onNode(hasText("Так уже и есть — введите новое значение")).assertExists()
        assertEquals(false, f().done)
    }

    @Test fun loginFormRejectsSpaces() {
        val f = form(AccountEdit.Login) { it.withText("a b!") }
        compose.onAllNodes(hasText("Сохранить")).onFirst().requestFocus()
        compose.waitForIdle()
        key(Key.DirectionCenter)
        compose.onNode(hasText("Только латинские буквы, цифры, точка, дефис и подчёркивание")).assertExists()
        assertEquals(false, f().done)
        shot("account-login-error")
    }

    @Test fun loginFormSaves() {
        val f = form(AccountEdit.Login) { it.withText("anime_fan.2") }
        compose.onAllNodes(hasText("Сохранить")).onFirst().requestFocus()
        compose.waitForIdle()
        key(Key.DirectionCenter)
        assertEquals(true, f().done)
    }

    @Test fun passwordFormMismatch() {
        val f = form(AccountEdit.Password) { it.focus(1).withText("secret1").focus(2).withText("secret2").focus(0) }
        compose.onNode(hasText("Текущий пароль".uppercase())).assertExists()
        compose.onAllNodes(hasText("Обновить пароль")).onFirst().requestFocus()
        compose.waitForIdle()
        key(Key.DirectionCenter)
        compose.onNode(hasText("Пароли не совпадают")).assertExists()
        assertEquals(2, f().current)
        // пароли скрыты точками
        compose.onNode(hasText("secret1")).assertDoesNotExist()
        shot("account-password-error")
    }

    @Test fun passwordFormFont130() {
        form(AccountEdit.Password, 1.3f) { it.focus(1).withText("secret1") }
        shot("account-password-font130")
    }

    @Config(qualifiers = "ru-w960dp-h540dp-land-television-tvdpi")
    @Test fun passwordForm720p() {
        form(AccountEdit.Password) { it.focus(1).withText("secret1") }
        shot("account-password-720p")
    }

    // ── «Настройки → Аккаунт / Реклама» ──

    private fun settings(section: SettingsSection, account: SettingsAccount, actions: AccountPaneActions = NoAccountActions, fontScale: Float = 1f, onLogin: () -> Unit = {}) {
        compose.setContent {
            val d = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(d.density, fontScale)) {
                AniLibertyTheme {
                    AppScaffold(RailItem.Settings, {}) {
                        SettingsContent(
                            UpdateState.Idle, UpdateSettings(), true, UpdateActions(), {}, {}, {},
                            initial = section, account = account, accountActions = actions, onLogin = onLogin,
                        )
                    }
                }
            }
        }
        compose.waitForIdle()
    }

    private val signedIn = SettingsAccount(true, adsProfile, AccountPaneState(UiState.Content(sessions)))

    @Test fun settingsAccount() {
        val a = RecordingActions()
        settings(SettingsSection.Account, signedIn, a)
        compose.onNode(hasText("Сменить логин")).assertExists()
        compose.onNode(hasText("СЕССИИ · 3 УСТРОЙСТВА")).assertExists()
        // раздел сам загружает сессии
        assertTrue(a.log.contains("retry"))
        shot("settings-account")
    }

    @Test fun settingsAccountFont130() { settings(SettingsSection.Account, signedIn, fontScale = 1.3f); shot("settings-account-font130") }

    @Config(qualifiers = "ru-w960dp-h540dp-land-television-tvdpi")
    @Test fun settingsAccount720p() { settings(SettingsSection.Account, signedIn); shot("settings-account-720p") }

    @Test fun settingsAccountGuest() {
        var login = 0
        settings(SettingsSection.Account, SettingsAccount(), onLogin = { login++ })
        compose.onNode(hasText("Войдите, чтобы изменить профиль")).assertExists()
        compose.onAllNodes(hasText("Войти")).onLast().requestFocus()
        compose.waitForIdle()
        key(Key.DirectionCenter)
        assertEquals(1, login)
        shot("settings-account-guest")
    }

    @Test fun settingsAds() {
        val a = RecordingActions()
        settings(SettingsSection.Ads, signedIn, a)
        compose.onNode(hasText("Показывать видео рекламу")).assertExists()
        compose.onNode(hasText("Показывать рекламу перед каждым эпизодом")).requestFocus()
        compose.waitForIdle()
        key(Key.DirectionCenter)
        assertEquals(listOf("ad:VideoAdsAlways"), a.log)
        shot("settings-ads")
    }

    @Test fun settingsAdsFailed() {
        settings(SettingsSection.Ads, signedIn.copy(pane = signedIn.pane.copy(ads = AdToggleState(failed = AdToggle.VideoAds))))
        compose.onNode(hasText("Не удалось изменить настройку. Попробуйте ещё раз")).assertExists()
    }

    @Test fun settingsAdsFont130() { settings(SettingsSection.Ads, signedIn, fontScale = 1.3f); shot("settings-ads-font130") }

    @Test fun settingsAdsGuest() {
        settings(SettingsSection.Ads, SettingsAccount())
        compose.onNode(hasText("Гостям реклама показывается всегда")).assertExists()
        shot("settings-ads-guest")
    }
}
