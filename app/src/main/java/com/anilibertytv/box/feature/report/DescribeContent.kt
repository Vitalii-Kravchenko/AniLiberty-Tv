package com.anilibertytv.box.feature.report

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Icon
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import com.anilibertytv.box.R
import com.anilibertytv.box.core.datastore.KeyboardPref
import com.anilibertytv.box.core.datastore.LocalInputPrefs
import com.anilibertytv.box.core.designsystem.followFocus
import com.anilibertytv.box.core.designsystem.AppButton
import com.anilibertytv.box.core.designsystem.AppColors
import com.anilibertytv.box.core.designsystem.AppDimens
import com.anilibertytv.box.core.designsystem.AppIcons
import com.anilibertytv.box.core.designsystem.AppType
import com.anilibertytv.box.core.designsystem.KeyboardEvent
import com.anilibertytv.box.core.designsystem.TvKeyboard
import com.anilibertytv.box.core.designsystem.requestFocusAfterFrame
import com.anilibertytv.box.core.designsystem.rememberInteractions
import com.anilibertytv.box.feature.common.PhysicalKeys
import com.anilibertytv.shared.diag.DescribeResult
import com.anilibertytv.shared.input.KeyboardTrailing
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * «Написать здесь» (§6.8): описание проблемы с клавиатуры телевизора, если под рукой нет телефона.
 * Как формы аккаунта: слева поле и кнопки, справа своя клавиатура (§3.6); OK на поле или ⌨ —
 * системная клавиатура (и ввод с телефона через Google TV). Назад — обратно к QR-коду.
 */
@Composable
internal fun DescribeContent(form: DescribeForm, actions: ReportDescribeActions) {
    val firstKey = remember { FocusRequester() }
    val systemFirst = LocalInputPrefs.current.keyboard == KeyboardPref.System
    var system by rememberSaveable { mutableStateOf(systemFirst) }
    val large = LocalDensity.current.fontScale > 1.15f
    val scope = rememberCoroutineScope()
    LaunchedEffect(Unit) { if (!system) firstKey.requestFocusAfterFrame() }
    // «парковка» фокуса на время смены поля, как в формах аккаунта: иначе фокус на кадр уходит в никуда
    val park = remember { FocusRequester() }
    var parked by remember { mutableStateOf(false) }
    fun parkFocus() {
        parked = true
        runCatching { park.requestFocus() }
    }
    fun leaveSystem() {
        if (!system) return
        parkFocus()
        system = false
        scope.launch { firstKey.requestFocusAfterFrame() }
    }
    BackHandler(enabled = system) { leaveSystem() }

    val physical = remember { PhysicalKeys() }
    BoxWithConstraints(
        Modifier
            .fillMaxSize()
            .background(AppColors.Bg)
            // USB-клавиатура печатает прямо в поле, Enter — новая строка
            .onPreviewKeyEvent { e -> physical.typed(e.nativeKeyEvent, system, actions::onDescribeKey) { actions.onDescribeKey(KeyboardEvent.Type('\n')) } },
    ) {
        val keyboardW = (maxWidth * if (large) 0.5f else 0.46f).coerceAtMost(480.dp)
        Box(
            Modifier
                .size(1.dp)
                .focusRequester(park)
                .focusProperties { canFocus = parked }
                .onFocusChanged { if (!it.isFocused) parked = false }
                .focusable(),
        )
        Row(
            Modifier.fillMaxSize().padding(start = AppDimens.SafeH, end = AppDimens.SafeH, top = AppDimens.SafeV + 16.dp, bottom = AppDimens.SafeV),
            horizontalArrangement = Arrangement.spacedBy(40.dp),
        ) {
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).followFocus()) {
                Text(stringResource(R.string.report_describe_title), style = AppType.Display, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(6.dp))
                Text(stringResource(R.string.report_describe_text, form.sent.id), style = AppType.Body, color = AppColors.Muted)
                Spacer(Modifier.height(18.dp))
                DescriptionField(
                    text = form.input.text,
                    system = system,
                    onClick = { parkFocus(); system = true },
                    onSystemText = actions::setDescribeText,
                    onSystemDone = ::leaveSystem,
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    stringResource(R.string.report_describe_count, form.input.text.length, form.input.maxLength),
                    style = AppType.Caption,
                    color = AppColors.Faint,
                )
                form.error?.let { err ->
                    Spacer(Modifier.height(8.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(AppIcons.Alert, contentDescription = null, tint = AppColors.BrandSoft, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(errorText(err)), style = AppType.Body, color = AppColors.BrandSoft)
                    }
                }
                Spacer(Modifier.height(18.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    AppButton(
                        stringResource(if (form.sending) R.string.report_describe_sending else R.string.report_send),
                        onClick = actions::submitDescribe,
                        primary = form.canSend,
                    )
                    AppButton(stringResource(R.string.action_back), onClick = actions::closeDescribe)
                }
            }
            Box(Modifier.width(keyboardW).fillMaxSize(), contentAlignment = Alignment.CenterStart) {
                val shape = RoundedCornerShape(AppDimens.RadiusPanel)
                TvKeyboard(
                    layout = form.layout,
                    previous = form.previous,
                    shift = form.input.shift,
                    trailing = KeyboardTrailing.Action(stringResource(R.string.report_send)),
                    firstKey = firstKey,
                    onKey = { e ->
                        when (e) {
                            KeyboardEvent.System -> { parkFocus(); system = true }
                            KeyboardEvent.Action -> actions.submitDescribe()
                            else -> actions.onDescribeKey(e)
                        }
                    },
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
}

@androidx.annotation.StringRes
internal fun errorText(r: DescribeResult): Int = when (r) {
    DescribeResult.Limit -> R.string.report_describe_limit
    DescribeResult.Expired -> R.string.report_describe_expired
    DescribeResult.Failed, DescribeResult.Sent -> R.string.report_describe_failed
}

/** Многострочное поле: последние строки всегда видны, пустое — с подсказкой. */
@Composable
private fun DescriptionField(
    text: String,
    system: Boolean,
    onClick: () -> Unit,
    onSystemText: (String) -> Unit,
    onSystemDone: () -> Unit,
) {
    val shape = RoundedCornerShape(12.dp)
    val style = AppType.BodyL.copy(color = AppColors.Text)
    val boxH = Modifier.fillMaxWidth().heightIn(min = 150.dp)
    if (system) {
        val ime = LocalSoftwareKeyboardController.current
        val edit = remember { FocusRequester() }
        LaunchedEffect(Unit) {
            edit.requestFocusAfterFrame()
            ime?.show()
        }
        BasicTextField(
            value = text,
            onValueChange = onSystemText,
            singleLine = false,
            minLines = 4,
            maxLines = 6,
            textStyle = style,
            cursorBrush = SolidColor(AppColors.Brand),
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, keyboardType = KeyboardType.Text, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { ime?.hide(); onSystemDone() }),
            modifier = boxH
                .background(AppColors.Elevated, shape)
                .border(2.dp, AppColors.Text, shape)
                .padding(16.dp)
                .focusRequester(edit)
                // «Назад» при спрятанной системной клавиатуре — сразу к своей
                .onPreviewKeyEvent { e ->
                    if (e.key != Key.Back) return@onPreviewKeyEvent false
                    if (e.type == KeyEventType.KeyUp) onSystemDone()
                    true
                },
        )
        return
    }
    val hint = stringResource(R.string.report_describe_hint)
    Surface(
        interactionSource = rememberInteractions(),
        onClick = onClick,
        modifier = boxH.semantics { contentDescription = text.ifEmpty { hint } },
        shape = ClickableSurfaceDefaults.shape(shape),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1f),
        border = ClickableSurfaceDefaults.border(
            border = Border(BorderStroke(2.dp, AppColors.Text), shape = shape),
            focusedBorder = Border(BorderStroke(2.dp, AppColors.Brand), shape = shape),
        ),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = AppColors.Surface,
            contentColor = AppColors.Text,
            focusedContainerColor = AppColors.Elevated,
            focusedContentColor = AppColors.Text,
        ),
    ) {
        val scroll = rememberScrollState()
        // набранное в конце всегда на виду
        LaunchedEffect(text) { scroll.scrollTo(scroll.maxValue) }
        var caret by remember { mutableStateOf(true) }
        LaunchedEffect(Unit) {
            while (true) {
                delay(530)
                caret = !caret
            }
        }
        Box(Modifier.fillMaxWidth().height(150.dp).padding(16.dp).verticalScroll(scroll)) {
            if (text.isEmpty()) {
                Text(
                    buildAnnotatedString {
                        withStyle(SpanStyle(color = if (caret) AppColors.Brand else androidx.compose.ui.graphics.Color.Transparent)) { append("│") }
                        withStyle(SpanStyle(color = AppColors.Faint)) { append(hint) }
                    },
                    style = style,
                )
            } else {
                Text(
                    buildAnnotatedString {
                        append(text)
                        withStyle(SpanStyle(color = if (caret) AppColors.Brand else androidx.compose.ui.graphics.Color.Transparent)) { append("│") }
                    },
                    style = style,
                )
            }
        }
    }
}
