package com.anilibertytv.box.feature.common

import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.Key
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
import com.anilibertytv.box.core.designsystem.rememberInteractions
import com.anilibertytv.box.core.qr.QrCode
import com.anilibertytv.box.feature.search.Caret
import com.anilibertytv.shared.account.OtpState
import com.anilibertytv.shared.input.KeyboardTrailing
import kotlinx.coroutines.delay

// Поля форм с экранной клавиатурой: вход по паролю (макет 23) и настройки аккаунта (§7.4)

@Composable
internal fun FieldLabel(text: String) {
    Text(text.uppercase(), style = AppType.Overline, color = AppColors.Muted, modifier = Modifier.padding(bottom = 8.dp))
}

/**
 * Поле формы. Активное (куда печатает клавиатура) — с белой рамкой и курсором; в фокусе пульта —
 * светлее. В режиме [system] это настоящее поле ввода для системной клавиатуры и телефона.
 */
@Composable
internal fun InputField(
    text: String,
    active: Boolean,
    secret: Boolean,
    system: Boolean,
    onClick: () -> Unit,
    onSystemText: (String) -> Unit,
    onSystemDone: () -> Unit,
    trailing: (@Composable () -> Unit)? = null,
    onSystemBack: (() -> Unit)? = null,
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
                    modifier = Modifier
                        .weight(1f)
                        .focusRequester(edit)
                        // «Назад» при спрятанной системной клавиатуре — сразу к своей, а не снятие выделения
                        .onPreviewKeyEvent { e ->
                            if (onSystemBack == null || e.key != Key.Back) return@onPreviewKeyEvent false
                            if (e.type == KeyEventType.KeyUp) onSystemBack()
                            true
                        },
                )
            }
        } else {
            Surface(
                interactionSource = rememberInteractions(),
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

/** «Показать / скрыть пароль»: квадратная кнопка со значком глаза (перечёркнутый — пароль виден). */
@Composable
internal fun ShowToggle(shown: Boolean, onClick: () -> Unit) {
    Surface(
        interactionSource = rememberInteractions(),
        onClick = onClick,
        modifier = Modifier.size(56.dp),
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(12.dp)),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1f),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = AppColors.Surface,
            contentColor = AppColors.Muted,
            focusedContainerColor = AppColors.Text,
            focusedContentColor = AppColors.Bg,
        ),
    ) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Icon(
                if (shown) AppIcons.EyeOff else AppIcons.Eye,
                contentDescription = stringResource(if (shown) R.string.password_hide else R.string.password_show),
                modifier = Modifier.size(24.dp),
            )
        }
    }
}

/** Символы, которые печатает физическая клавиатура в логин и пароль. */
private const val PUNCTUATION = " -._@!?#\$%&*()+=/\\:;,\"'<>[]{}~^|`"

/**
 * USB- или Bluetooth-клавиатура печатает прямо в активное поле. Enter после набранного — «Далее»
 * ([typed]), и отпускание его экрану не достаётся: оно ещё и нажимало клавишу в фокусе, и в пароле
 * появлялась лишняя буква. Пошли стрелками — Enter снова обычное OK: так его шлют и некоторые пульты.
 */
internal class PhysicalKeys {
    private var typing = false
    private var enterDown = false

    /** [system] — печатает системная клавиатура: её «Готово» по Enter тоже кончается отпусканием уже на нашей. */
    fun typed(n: NativeKeyEvent, system: Boolean, onKey: (KeyboardEvent) -> Unit, onEnter: () -> Unit): Boolean {
        val enter = n.keyCode == NativeKeyEvent.KEYCODE_ENTER || n.keyCode == NativeKeyEvent.KEYCODE_NUMPAD_ENTER
        val down = n.action == NativeKeyEvent.ACTION_DOWN
        if (system) {
            if (enter) enterDown = down
            return false
        }
        if (enter) {
            if (!down) return enterDown.also { enterDown = false }
            // удержание — одно «Далее», а не по одному на каждый повтор
            if (n.repeatCount > 0) return enterDown
            enterDown = typing
            if (typing) onEnter()
            return enterDown
        }
        if (!down) return false
        if (n.keyCode == NativeKeyEvent.KEYCODE_DEL) {
            typing = true
            onKey(KeyboardEvent.Backspace(1))
            return true
        }
        val c = n.unicodeChar.toChar()
        if (!c.isLetterOrDigit() && c !in PUNCTUATION) {
            if (!NativeKeyEvent.isModifierKey(n.keyCode)) typing = false
            return false
        }
        typing = true
        onKey(KeyboardEvent.Type(c))
        return true
    }

    /** Ввод закончен: следующий Enter — уже OK. */
    fun done() { typing = false }
}
