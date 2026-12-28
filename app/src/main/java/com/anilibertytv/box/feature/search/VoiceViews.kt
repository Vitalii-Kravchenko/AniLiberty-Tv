package com.anilibertytv.box.feature.search

import android.view.KeyEvent as NativeKeyEvent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Icon
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import com.anilibertytv.box.R
import com.anilibertytv.box.core.designsystem.AppColors
import com.anilibertytv.box.core.designsystem.AppDialog
import com.anilibertytv.box.core.designsystem.AppDimens
import com.anilibertytv.box.core.designsystem.AppIcons
import com.anilibertytv.box.core.designsystem.AppType
import com.anilibertytv.box.core.designsystem.FocusScale
import com.anilibertytv.box.core.designsystem.Motion
import com.anilibertytv.box.core.designsystem.requestFocusAfterFrame
import com.anilibertytv.box.core.designsystem.rememberInteractions

/**
 * Слой «Говорите» (макет 17): экран затемнён снизу, красный микрофон, кольца пульсируют от
 * громкости (только scale и прозрачность), текст появляется по ходу речи. OK — готово, Back — отмена.
 */
@Composable
fun VoiceOverlay(state: VoiceUi.Listening, onDone: () -> Unit, onCancel: () -> Unit) {
    val focus = remember { FocusRequester() }
    AppDialog(onDismissRequest = onCancel) {
        Box(
            Modifier
                .fillMaxSize()
                .background(Brush.verticalGradient(0f to AppColors.Bg.copy(alpha = 0.55f), 0.55f to AppColors.Bg.copy(alpha = 0.85f), 1f to AppColors.Bg.copy(alpha = 0.97f)))
                .focusRequester(focus)
                .onKeyEvent { e ->
                    val n = e.nativeKeyEvent
                    val ok = n.keyCode == NativeKeyEvent.KEYCODE_DPAD_CENTER || n.keyCode == NativeKeyEvent.KEYCODE_ENTER
                    if (ok && n.action == NativeKeyEvent.ACTION_UP) onDone()
                    ok
                }
                .focusable(),
            contentAlignment = Alignment.BottomCenter,
        ) {
            Column(
                Modifier.padding(start = AppDimens.SafeH, end = AppDimens.SafeH, bottom = AppDimens.SafeV + 36.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                MicRings(state.level)
                Spacer(Modifier.height(28.dp))
                val text = when {
                    state.permission -> stringResource(R.string.voice_permission)
                    state.again && state.partial.isEmpty() -> stringResource(R.string.voice_again)
                    state.partial.isNotEmpty() -> if (state.done) state.partial else state.partial + " …"
                    else -> "…"
                }
                Text(
                    text,
                    style = AppType.H1,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.widthIn(max = 760.dp),
                )
                Spacer(Modifier.height(12.dp))
                Text(stringResource(if (state.done) R.string.voice_done else R.string.voice_listening), style = AppType.BodyL, color = AppColors.Muted, textAlign = TextAlign.Center)
            }
        }
    }
    LaunchedEffect(Unit) { focus.requestFocusAfterFrame() }
}

@Composable
private fun MicRings(level: Float) {
    val l by animateFloatAsState(level, tween(Motion.Short), label = "rms")
    Box(contentAlignment = Alignment.Center, modifier = Modifier.size(150.dp)) {
        // кольца: чем громче, тем шире
        Box(
            Modifier
                .size(96.dp)
                .graphicsLayer {
                    val s = 1.15f + 0.4f * l
                    scaleX = s
                    scaleY = s
                    alpha = 0.18f + 0.2f * l
                }
                .clip(CircleShape)
                .background(AppColors.Brand),
        )
        Box(
            Modifier
                .size(96.dp)
                .graphicsLayer {
                    val s = 1.05f + 0.18f * l
                    scaleX = s
                    scaleY = s
                    alpha = 0.35f
                }
                .clip(CircleShape)
                .background(AppColors.Brand),
        )
        Box(Modifier.size(96.dp).clip(CircleShape).background(AppColors.Brand), contentAlignment = Alignment.Center) {
            Icon(AppIcons.Mic, contentDescription = null, tint = AppColors.Text, modifier = Modifier.size(44.dp))
        }
    }
}

/**
 * Панель «Не слышно микрофон» и похожие (макет 18): что случилось и что можно сделать вместо
 * голоса. Фокус на «Повторить». Что бы ни случилось, поиск работает с клавиатуры.
 */
@Composable
fun VoicePanelDialog(
    kind: VoicePanel,
    systemAvailable: Boolean,
    onRetry: () -> Unit,
    onSystem: () -> Unit,
    onPhone: () -> Unit,
    onKeyboard: () -> Unit,
    onDismiss: () -> Unit,
) {
    val first = remember { FocusRequester() }
    val (icon, title, text) = when (kind) {
        VoicePanel.NoSound -> Triple(AppIcons.MicOff, R.string.voice_no_sound_title, R.string.voice_no_sound_text)
        VoicePanel.Unavailable -> Triple(AppIcons.MicOff, R.string.voice_unavailable_title, R.string.voice_unavailable_text)
        VoicePanel.NoMatch -> Triple(AppIcons.Mic, R.string.voice_no_match_title, R.string.voice_no_match_text)
        VoicePanel.NoPermission -> Triple(AppIcons.MicOff, R.string.voice_unavailable_title, R.string.voice_no_permission_text)
    }
    AppDialog(onDismissRequest = onDismiss) {
        Box(Modifier.fillMaxSize().background(AppColors.Bg.copy(alpha = 0.6f)), contentAlignment = Alignment.Center) {
            Column(
                Modifier
                    .padding(horizontal = AppDimens.SafeH, vertical = AppDimens.SafeV)
                    // сначала доля экрана, потом предел (иначе 80% брались от предела)
                    .fillMaxWidth(0.8f)
                    .widthIn(max = 640.dp)
                    .clip(RoundedCornerShape(AppDimens.RadiusPanel))
                    .background(AppColors.Surface)
                    .border(1.dp, AppColors.Border, RoundedCornerShape(AppDimens.RadiusPanel))
                    .padding(28.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(56.dp).clip(CircleShape).background(AppColors.Elevated), contentAlignment = Alignment.Center) {
                        Icon(icon, contentDescription = null, tint = AppColors.Muted, modifier = Modifier.size(28.dp))
                    }
                    Spacer(Modifier.width(18.dp))
                    Column {
                        Text(stringResource(title), style = AppType.H2)
                        Spacer(Modifier.height(4.dp))
                        Text(stringResource(text), style = AppType.Body, color = AppColors.Muted)
                    }
                }
                Spacer(Modifier.height(20.dp))
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    val retry = kind != VoicePanel.NoPermission
                    if (retry) PanelOption(AppIcons.Refresh, stringResource(R.string.voice_retry), null, onRetry, Modifier.focusRequester(first))
                    if (kind == VoicePanel.NoSound && systemAvailable) {
                        PanelOption(AppIcons.Mic, stringResource(R.string.voice_system), stringResource(R.string.voice_system_note), onSystem)
                    }
                    if (kind == VoicePanel.NoSound || kind == VoicePanel.NoPermission) {
                        PanelOption(AppIcons.Phone, stringResource(R.string.voice_phone), stringResource(R.string.voice_phone_note), onPhone, if (!retry) Modifier.focusRequester(first) else Modifier)
                    }
                    PanelOption(AppIcons.Keyboard, stringResource(R.string.voice_keyboard), null, onKeyboard)
                }
            }
        }
    }
    LaunchedEffect(kind) { first.requestFocusAfterFrame() }
}

@Composable
private fun PanelOption(icon: ImageVector, title: String, note: String?, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(12.dp)
    Surface(
        interactionSource = rememberInteractions(),
        onClick = onClick,
        modifier = modifier.fillMaxWidth().heightIn(min = 52.dp),
        shape = ClickableSurfaceDefaults.shape(shape),
        scale = ClickableSurfaceDefaults.scale(focusedScale = FocusScale.Wide),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = androidx.compose.ui.graphics.Color.Transparent,
            contentColor = AppColors.Text,
            focusedContainerColor = AppColors.Text,
            focusedContentColor = AppColors.Bg,
            pressedContainerColor = AppColors.Text,
            pressedContentColor = AppColors.Bg,
        ),
    ) {
        // высота кнопки — и у строки: иначе Surface кладёт её к верху
        Row(Modifier.heightIn(min = 52.dp).padding(horizontal = 18.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(24.dp))
            Spacer(Modifier.width(16.dp))
            Text(title, style = AppType.BodyL, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            if (note != null) {
                Spacer(Modifier.width(12.dp))
                Text(note, style = AppType.Body, maxLines = 1, modifier = Modifier.graphicsLayer { alpha = 0.7f })
            }
        }
    }
}
