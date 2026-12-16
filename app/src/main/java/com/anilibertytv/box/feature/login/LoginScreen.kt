package com.anilibertytv.box.feature.login

import android.view.KeyEvent as NativeKeyEvent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Icon
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import com.anilibertytv.box.R
import com.anilibertytv.box.core.designsystem.AppButton
import com.anilibertytv.box.core.designsystem.AppColors
import com.anilibertytv.box.core.designsystem.AppDimens
import com.anilibertytv.box.core.designsystem.AppIcons
import com.anilibertytv.box.core.designsystem.AppLogoBadge
import com.anilibertytv.box.core.designsystem.AppType
import com.anilibertytv.box.core.designsystem.KeyboardEvent
import com.anilibertytv.box.core.designsystem.TvKeyboard
import com.anilibertytv.box.core.designsystem.requestFocusAfterFrame
import com.anilibertytv.box.core.qr.QrCode
import com.anilibertytv.box.feature.common.SideSheet
import com.anilibertytv.box.feature.search.Caret
import com.anilibertytv.shared.account.OtpState
import com.anilibertytv.shared.input.KeyboardTrailing
import kotlinx.coroutines.delay

/** Адрес страницы привязки устройства (§7.1): QR ведёт сюда, код вводится там. */
const val LINK_DEVICE_URL = "https://aniliberty.top/auth/otp/link-device"
const val PASSWORD_FORGET_URL = "https://aniliberty.top/auth/password/forget"

/**
 * Вход (макеты 22, 23): по коду с телефона и по паролю. Код запрашивается и проверяется,
 * только пока его экран открыт и приложение на переднем плане. После входа [onDone].
 */
@Composable
fun LoginScreen(onDone: () -> Unit, onBack: () -> Unit, viewModel: LoginViewModel = hiltViewModel()) {
    val done by viewModel.done.collectAsStateWithLifecycle()
    LaunchedEffect(done) { if (done) onDone() }
    var password by rememberSaveable { mutableStateOf(false) }
    if (password) {
        val form by viewModel.form.collectAsStateWithLifecycle()
        BackHandler { password = false }
        PasswordContent(
            form = form,
            actions = remember(viewModel) {
                object : PasswordActions {
                    override fun onKey(e: KeyboardEvent) = viewModel.onKey(e)
                    override fun focusField(f: LoginField) = viewModel.focusField(f)
                    override fun setText(text: String) = viewModel.setText(text)
                    override fun toggleShow() = viewModel.toggleShowPassword()
                    override fun next() = viewModel.next()
                    override fun submit() = viewModel.submit()
                }
            },
        )
    } else {
        val otp by viewModel.otp.collectAsStateWithLifecycle()
        val lifecycle = LocalLifecycleOwner.current.lifecycle
        LaunchedEffect(Unit) { lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) { viewModel.runOtp() } }
        BackHandler(onBack = onBack)
        LoginCodeContent(otp, onPassword = { password = true })
    }
}

/** Вход по коду (макет 22): слева шаги, справа QR, код и таймер. */
@Composable
fun LoginCodeContent(otp: OtpState, onPassword: () -> Unit) {
    val button = remember { FocusRequester() }
    LaunchedEffect(Unit) { button.requestFocusAfterFrame() }
    BoxWithConstraints(Modifier.fillMaxSize().background(AppColors.Bg)) {
        val narrow = maxWidth < 900.dp
        Row(
            Modifier
                .fillMaxSize()
                .padding(horizontal = if (narrow) 56.dp else 80.dp, vertical = AppDimens.SafeV + 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(48.dp),
        ) {
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                AppLogoBadge(size = 36.dp)
                Spacer(Modifier.height(36.dp))
                Text(stringResource(R.string.login_title), style = AppType.Display, maxLines = 2)
                Spacer(Modifier.height(12.dp))
                Text(stringResource(R.string.login_text), style = AppType.BodyL, color = AppColors.Muted, modifier = Modifier.widthIn(max = 440.dp))
                Spacer(Modifier.height(28.dp))
                Step(1, stringResource(R.string.login_step1))
                Step(2, stringResource(R.string.login_step2))
                Step(3, stringResource(R.string.login_step3))
                Spacer(Modifier.height(14.dp))
                Text(stringResource(R.string.login_no_account), style = AppType.Caption, color = AppColors.Faint, modifier = Modifier.widthIn(max = 440.dp))
            }
            CodeCard(otp, onPassword, button)
        }
    }
}

@Composable
private fun Step(n: Int, text: String) {
    Row(Modifier.padding(vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(28.dp).clip(CircleShape).background(AppColors.Brand), contentAlignment = Alignment.Center) {
            Text(n.toString(), style = AppType.BodyStrong, maxLines = 1)
        }
        Spacer(Modifier.width(14.dp))
        Text(text, style = AppType.BodyL, maxLines = 2)
    }
}

@Composable
private fun CodeCard(otp: OtpState, onPassword: () -> Unit, button: FocusRequester) {
    val shape = RoundedCornerShape(AppDimens.RadiusPanel)
    Column(
        Modifier
            .width(360.dp)
            .clip(shape)
            .background(AppColors.Surface)
            .border(1.dp, AppColors.Border, shape)
            .padding(horizontal = 24.dp, vertical = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        // QR не меняется вместе с кодом: на странице сайта код вводят вручную (§10.1 — рисуем один раз)
        QrCode(LINK_DEVICE_URL, 150.dp)
        Spacer(Modifier.height(10.dp))
        Text(stringResource(R.string.login_link), style = AppType.Caption, color = AppColors.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.height(10.dp))
        when (otp) {
            is OtpState.Code -> {
                val pretty = otp.code.chunked(3).joinToString(" ")
                val cd = stringResource(R.string.cd_login_code, otp.code.toList().joinToString(" "))
                Text(
                    pretty,
                    style = AppType.Display.copy(fontSize = 48.sp, lineHeight = 56.sp, letterSpacing = 0.08.em, fontWeight = FontWeight.ExtraBold),
                    maxLines = 1,
                    modifier = Modifier.semantics { contentDescription = cd },
                )
                Spacer(Modifier.height(6.dp))
                CodeTimer(otp)
                Text(stringResource(R.string.login_waiting), style = AppType.Caption, color = AppColors.Faint, maxLines = 1, textAlign = TextAlign.Center)
            }
            OtpState.Loading, is OtpState.Success -> StatusLine(stringResource(R.string.login_loading))
            is OtpState.Offline -> StatusLine(stringResource(R.string.login_offline))
        }
        Spacer(Modifier.height(18.dp))
        LoginWideButton(stringResource(R.string.login_by_password), onPassword, Modifier.focusRequester(button))
    }
}

@Composable
private fun StatusLine(text: String) {
    Box(Modifier.heightIn(min = 104.dp), contentAlignment = Alignment.Center) {
        Text(text, style = AppType.Body, color = AppColors.Muted, textAlign = TextAlign.Center)
    }
}

/** «Код действует 1:47»: меняется только текст раз в секунду (§10.1). */
@Composable
private fun CodeTimer(code: OtpState.Code) {
    var left by remember(code) { mutableLongStateOf(code.lifetimeMs) }
    LaunchedEffect(code) {
        while (left > 0) {
            delay(1000)
            left = (left - 1000).coerceAtLeast(0)
        }
    }
    val sec = (left / 1000).toInt()
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(AppIcons.Clock, contentDescription = null, tint = AppColors.BrandSoft, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text(stringResource(R.string.login_code_valid, "%d:%02d".format(sec / 60, sec % 60)), style = AppType.Body, color = AppColors.Muted, maxLines = 1)
    }
}

/** Широкая кнопка карточки входа: белая в фокусе, как на макете. */
@Composable
private fun LoginWideButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(AppDimens.RadiusButton)
    Surface(
        onClick = onClick,
        modifier = modifier.fillMaxWidth().heightIn(min = 48.dp),
        shape = ClickableSurfaceDefaults.shape(shape),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.02f),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = AppColors.Elevated,
            contentColor = AppColors.Text,
            focusedContainerColor = AppColors.Text,
            focusedContentColor = AppColors.Bg,
        ),
    ) {
        Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
            Icon(AppIcons.Key, contentDescription = null, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(10.dp))
            Text(text, style = AppType.Label.copy(fontWeight = FontWeight.SemiBold), maxLines = 1)
        }
    }
}

// ── Вход по паролю (макет 23) ──

interface PasswordActions {
    fun onKey(e: KeyboardEvent)
    fun focusField(f: LoginField)
    fun setText(text: String)
    fun toggleShow()
    fun next()
    fun submit()
}

/**
 * Форма пароля: слева поля и кнопки, справа своя клавиатура QWERTY (§3.6). Печатает в активное поле;
 * «Далее» переводит на пароль, там — «Войти». OK на поле или ⌨ открывает системную клавиатуру
 * (и ввод с телефона через Google TV). Физическая клавиатура печатает сразу.
 */
@Composable
fun PasswordContent(form: PasswordForm, actions: PasswordActions) {
    val firstKey = remember { FocusRequester() }
    var system by rememberSaveable { mutableStateOf(false) }
    var forgot by rememberSaveable { mutableStateOf(false) }
    val large = LocalDensity.current.fontScale > 1.15f
    LaunchedEffect(Unit) { firstKey.requestFocusAfterFrame() }
    BackHandler(enabled = system) { system = false }

    BoxWithConstraints(
        Modifier
            .fillMaxSize()
            .background(AppColors.Bg)
            .onPreviewKeyEvent { e -> !system && typePhysical(e.nativeKeyEvent, actions) },
    ) {
        val keyboardW = (maxWidth * if (large) 0.5f else 0.46f).coerceAtMost(480.dp)
        Row(
            Modifier.fillMaxSize().padding(start = 80.dp, end = AppDimens.SafeH, top = AppDimens.SafeV + 24.dp, bottom = AppDimens.SafeV),
            horizontalArrangement = Arrangement.spacedBy(40.dp),
        ) {
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                Text(stringResource(R.string.password_title), style = AppType.Display, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(6.dp))
                Text(stringResource(R.string.password_text), style = AppType.BodyL, color = AppColors.Muted)
                Spacer(Modifier.height(22.dp))
                FieldLabel(stringResource(R.string.password_login_label))
                InputField(
                    text = form.login.text,
                    active = form.current == LoginField.Login,
                    secret = false,
                    system = system && form.current == LoginField.Login,
                    onClick = { actions.focusField(LoginField.Login); system = true },
                    onSystemText = actions::setText,
                    onSystemDone = { system = false; actions.next() },
                )
                Spacer(Modifier.height(16.dp))
                FieldLabel(stringResource(R.string.password_password_label))
                InputField(
                    text = form.password.text,
                    active = form.current == LoginField.Password,
                    secret = !form.showPassword,
                    system = system && form.current == LoginField.Password,
                    onClick = { actions.focusField(LoginField.Password); system = true },
                    onSystemText = actions::setText,
                    onSystemDone = { system = false; actions.submit() },
                    trailing = {
                        ShowToggle(form.showPassword, actions::toggleShow)
                    },
                )
                Spacer(Modifier.height(18.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    AppButton(
                        stringResource(if (form.busy) R.string.password_busy else R.string.password_submit),
                        onClick = actions::submit,
                        primary = true,
                    )
                    AppButton(stringResource(R.string.password_forgot), onClick = { forgot = true })
                }
                val error = form.error
                if (error != null) {
                    Spacer(Modifier.height(10.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(AppIcons.Alert, contentDescription = null, tint = AppColors.BrandSoft, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(error), style = AppType.Body, color = AppColors.BrandSoft)
                    }
                }
                Spacer(Modifier.height(18.dp))
                Row {
                    Icon(AppIcons.Phone, contentDescription = null, tint = AppColors.Faint, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(10.dp))
                    Text(stringResource(R.string.password_phone_hint), style = AppType.Caption, color = AppColors.Faint)
                }
            }
            Box(Modifier.width(keyboardW).fillMaxSize(), contentAlignment = Alignment.CenterStart) {
                val shape = RoundedCornerShape(AppDimens.RadiusPanel)
                TvKeyboard(
                    layout = form.layout,
                    previous = form.previous,
                    shift = form.active.shift,
                    trailing = KeyboardTrailing.Action(
                        stringResource(if (form.current == LoginField.Login) R.string.password_next else R.string.password_submit),
                    ),
                    firstKey = firstKey,
                    onKey = { e -> if (e == KeyboardEvent.System) system = true else actions.onKey(e) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(shape)
                        .background(AppColors.Surface)
                        .border(1.dp, AppColors.Border, shape)
                        .padding(14.dp)
                        .focusGroup(),
                )
            }
        }
    }

    if (forgot) {
        val close = remember { FocusRequester() }
        SideSheet(
            title = stringResource(R.string.forgot_title),
            onClose = { forgot = false },
            footer = { AppButton(stringResource(R.string.action_understood), onClick = { forgot = false }, modifier = Modifier.focusRequester(close)) },
        ) {
            LaunchedEffect(Unit) { close.requestFocusAfterFrame() }
            Text(stringResource(R.string.forgot_text), style = AppType.Body, color = AppColors.Muted)
            Spacer(Modifier.height(18.dp))
            QrCode(PASSWORD_FORGET_URL, 150.dp)
            Spacer(Modifier.height(8.dp))
            Text(stringResource(R.string.forgot_link), style = AppType.Caption, color = AppColors.Muted)
        }
    }
}

@Composable
private fun FieldLabel(text: String) {
    Text(text.uppercase(), style = AppType.Overline, color = AppColors.Muted, modifier = Modifier.padding(bottom = 8.dp))
}

/**
 * Поле формы. Активное (куда печатает клавиатура) — с белой рамкой и курсором; в фокусе пульта —
 * светлее. В режиме [system] это настоящее поле ввода для системной клавиатуры и телефона.
 */
@Composable
private fun InputField(
    text: String,
    active: Boolean,
    secret: Boolean,
    system: Boolean,
    onClick: () -> Unit,
    onSystemText: (String) -> Unit,
    onSystemDone: () -> Unit,
    trailing: (@Composable () -> Unit)? = null,
) {
    val shape = RoundedCornerShape(12.dp)
    val textStyle = AppType.BodyL.copy(fontSize = 22.sp, lineHeight = 28.sp, color = AppColors.Text)
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        if (system) {
            val ime = LocalSoftwareKeyboardController.current
            val edit = remember { FocusRequester() }
            LaunchedEffect(Unit) {
                edit.requestFocusAfterFrame()
                ime?.show()
            }
            Row(
                Modifier.weight(1f).heightIn(min = 56.dp).background(AppColors.Elevated, shape).border(2.dp, AppColors.Text, shape).padding(horizontal = 18.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                BasicTextField(
                    value = text,
                    onValueChange = onSystemText,
                    singleLine = true,
                    textStyle = textStyle,
                    cursorBrush = SolidColor(AppColors.Brand),
                    visualTransformation = if (secret) PasswordVisualTransformation() else VisualTransformation.None,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = if (secret) KeyboardType.Password else KeyboardType.Email,
                        imeAction = if (secret) ImeAction.Done else ImeAction.Next,
                        autoCorrectEnabled = false,
                    ),
                    keyboardActions = KeyboardActions(onNext = { ime?.hide(); onSystemDone() }, onDone = { ime?.hide(); onSystemDone() }),
                    modifier = Modifier.weight(1f).focusRequester(edit),
                )
            }
        } else {
            Surface(
                onClick = onClick,
                modifier = Modifier.weight(1f).heightIn(min = 56.dp),
                shape = ClickableSurfaceDefaults.shape(shape),
                scale = ClickableSurfaceDefaults.scale(focusedScale = 1f),
                border = ClickableSurfaceDefaults.border(
                    border = Border(BorderStroke(if (active) 2.dp else 1.dp, if (active) AppColors.Text else AppColors.Border), shape = shape),
                    focusedBorder = Border(BorderStroke(2.dp, AppColors.Text), shape = shape),
                ),
                colors = ClickableSurfaceDefaults.colors(
                    containerColor = AppColors.Surface,
                    contentColor = AppColors.Text,
                    focusedContainerColor = AppColors.Elevated,
                    focusedContentColor = AppColors.Text,
                ),
            ) {
                Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = 18.dp), verticalAlignment = Alignment.CenterVertically) {
                    val shown = if (secret) "•".repeat(text.length) else text
                    Text(
                        shown,
                        style = textStyle.copy(letterSpacing = if (secret) 0.12.em else textStyle.letterSpacing),
                        maxLines = 1,
                        overflow = TextOverflow.StartEllipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (active) {
                        Spacer(Modifier.width(2.dp))
                        Caret(24.dp)
                    }
                }
            }
        }
        trailing?.invoke()
    }
}

@Composable
private fun ShowToggle(shown: Boolean, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    Surface(
        onClick = onClick,
        modifier = Modifier.heightIn(min = 56.dp).onFocusChanged { focused = it.isFocused },
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(12.dp)),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1f),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = AppColors.Surface,
            contentColor = AppColors.Muted,
            focusedContainerColor = AppColors.Text,
            focusedContentColor = AppColors.Bg,
        ),
    ) {
        Row(Modifier.heightIn(min = 56.dp).padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(AppIcons.Eye, contentDescription = null, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
            Text(stringResource(if (shown) R.string.password_hide else R.string.password_show), style = AppType.Label, maxLines = 1)
        }
    }
}

/** Символы, которые печатает физическая клавиатура в логин и пароль. */
private const val PUNCTUATION = " -._@!?#\$%&*()+=/\\:;,\"'<>[]{}~^|`"

/** USB- или Bluetooth-клавиатура печатает прямо в активное поле; Enter — «Далее». */
private fun typePhysical(n: NativeKeyEvent, actions: PasswordActions): Boolean {
    if (n.action != NativeKeyEvent.ACTION_DOWN) return false
    when (n.keyCode) {
        NativeKeyEvent.KEYCODE_DEL -> {
            actions.onKey(KeyboardEvent.Backspace(1))
            return true
        }
        NativeKeyEvent.KEYCODE_ENTER, NativeKeyEvent.KEYCODE_NUMPAD_ENTER -> {
            actions.next()
            return true
        }
    }
    val code = n.unicodeChar
    if (code == 0) return false
    val c = code.toChar()
    if (!c.isLetterOrDigit() && c !in PUNCTUATION) return false
    actions.onKey(KeyboardEvent.Type(c))
    return true
}
