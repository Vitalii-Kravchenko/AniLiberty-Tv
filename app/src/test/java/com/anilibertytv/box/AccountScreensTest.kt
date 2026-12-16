package com.anilibertytv.box

import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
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
import com.github.takahirom.roborazzi.captureScreenRoboImage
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

    private fun shot(name: String) = captureScreenRoboImage("build/outputs/roborazzi/$name.png")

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

    private fun profileScreen(p: ProfileDto? = profile, fontScale: Float = 1f) {
        compose.setContent {
            val d = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(d.density, fontScale)) {
                AniLibertyTheme {
                    AppScaffold(
                        RailItem.Account, {},
                        account = RailAccount(true, p?.displayName.orEmpty(), avatar = { s -> ProfileAvatar(p, s) }),
                    ) {
                        ProfileContent(p, ProfileStats(favorites = 18, watching = 7, watched = 64, planned = 23), onSignOut = {})
                    }
                }
            }
        }
        compose.waitForIdle()
    }

    @Test fun profile() {
        profileScreen()
        compose.onNode(hasText("Animeshnik")).assertExists()
        compose.onNode(hasText("@animeshnik_488 · с 2021 года")).assertExists()
        assertTrue(focused().contains("Выйти из аккаунта"))
        shot("profile")
    }

    @Test fun profileLogoutConfirm() {
        profileScreen()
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
}
