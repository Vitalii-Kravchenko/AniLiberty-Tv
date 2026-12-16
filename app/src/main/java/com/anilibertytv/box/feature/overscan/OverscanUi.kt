package com.anilibertytv.box.feature.overscan

import com.anilibertytv.box.R
import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import com.anilibertytv.box.core.datastore.Overscan
import com.anilibertytv.box.core.designsystem.AppButton
import com.anilibertytv.box.core.designsystem.AppColors
import com.anilibertytv.box.core.designsystem.AppDimens
import com.anilibertytv.box.core.designsystem.AppIcons
import com.anilibertytv.box.core.designsystem.AppType
import com.anilibertytv.box.core.designsystem.FocusScale
import com.anilibertytv.box.core.designsystem.tvFocus

/**
 * Красные уголки по прямоугольнику [inset] от краёв экрана.
 * [hatch] — заштриховать то, что снаружи: зону, которую телевизор может обрезать.
 */
@Composable
fun SafeCorners(insetX: Dp, insetY: Dp, modifier: Modifier = Modifier, hatch: Boolean = false) {
    Canvas(modifier.fillMaxSize()) {
        val x = insetX.toPx()
        val y = insetY.toPx()
        val w = size.width - 2 * x
        val h = size.height - 2 * y
        if (hatch) {
            hatchOutside(x, y, w, h)
            drawRect(
                Color.White.copy(alpha = 0.35f), Offset(x, y), Size(w, h),
                style = Stroke(1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 5.dp.toPx()))),
            )
        }
        val arm = 40.dp.toPx()
        val t = 4.dp.toPx()
        val c = AppColors.Brand
        // левый верхний, правый верхний, левый нижний, правый нижний
        listOf(Offset(x, y) to (1 to 1), Offset(x + w, y) to (-1 to 1), Offset(x, y + h) to (1 to -1), Offset(x + w, y + h) to (-1 to -1))
            .forEach { (p, d) ->
                val (dx, dy) = d
                val hx = if (dx > 0) p.x else p.x - arm
                val vy = if (dy > 0) p.y else p.y - arm
                drawRect(c, Offset(hx, if (dy > 0) p.y else p.y - t), Size(arm, t))
                drawRect(c, Offset(if (dx > 0) p.x else p.x - t, vy), Size(t, arm))
            }
    }
}

private fun DrawScope.hatchOutside(x: Float, y: Float, w: Float, h: Float) {
    if (x <= 0f && y <= 0f) return
    val step = 14.dp.toPx()
    val stroke = 4.dp.toPx()
    val color = Color.White.copy(alpha = 0.07f)
    fun stripes() {
        var s = -size.height
        while (s < size.width) {
            drawLine(color, Offset(s, size.height), Offset(s + size.height, 0f), stroke)
            s += step
        }
    }
    clipRect(0f, 0f, size.width, y) { stripes() }
    clipRect(0f, y + h, size.width, size.height) { stripes() }
    clipRect(0f, y, x, y + h) { stripes() }
    clipRect(x + w, y, size.width, y + h) { stripes() }
}

/**
 * Первый запуск (§3.8, макет 42): «Видны все четыре красных уголка?».
 * Уголки — по краю безопасной зоны 48 × 27 dp. Назад = «Все уголки видны».
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun OverscanQuestion(onAllVisible: () -> Unit, onCropped: () -> Unit) {
    Dialog(onDismissRequest = onAllVisible, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        OverscanQuestionContent(onAllVisible, onCropped)
    }
}

/** Содержимое вопроса без окна диалога (для скриншот-тестов). */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun OverscanQuestionContent(onAllVisible: () -> Unit, onCropped: () -> Unit) {
    val focus = remember { FocusRequester() }
    run {
        Box(Modifier.fillMaxSize().background(AppColors.Bg.copy(alpha = 0.9f)), contentAlignment = Alignment.Center) {
            SafeCorners(AppDimens.SafeH, AppDimens.SafeV)
            Column(
                Modifier
                    .padding(horizontal = AppDimens.SafeH + 48.dp)
                    .widthIn(max = 540.dp)
                    .clip(RoundedCornerShape(AppDimens.RadiusPanel))
                    .background(AppColors.Surface)
                    .border(1.dp, AppColors.Border, RoundedCornerShape(AppDimens.RadiusPanel))
                    .padding(28.dp),
            ) {
                Text(stringResource(R.string.overscan_question), style = AppType.H2)
                Spacer(Modifier.height(10.dp))
                Text(
                    stringResource(R.string.overscan_question_text),
                    style = AppType.Body, color = AppColors.Muted,
                )
                Spacer(Modifier.height(22.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    AppButton(stringResource(R.string.overscan_all_visible), onAllVisible, Modifier.focusRequester(focus), icon = AppIcons.Check)
                    AppButton(stringResource(R.string.overscan_cropped), onCropped)
                }
                Spacer(Modifier.height(18.dp))
                Text(stringResource(R.string.overscan_change_later), style = AppType.Caption, color = AppColors.Faint)
            }
        }
    }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
}

/**
 * Калибровка «Поля экрана» (§3.7 п.7, макет 28): ←/→ сразу меняют поле на живом интерфейсе
 * под окном, OK сохраняет, Назад возвращает прежнее.
 */
@Composable
fun OverscanCalibration(
    current: Overscan,
    onPreview: (Overscan) -> Unit,
    onSave: (Overscan) -> Unit,
    onCancel: () -> Unit,
) {
    Dialog(onDismissRequest = onCancel, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        OverscanCalibrationContent(current, onPreview, onSave)
    }
}

/** Содержимое калибровки без окна диалога (для скриншот-тестов). */
@Composable
fun OverscanCalibrationContent(current: Overscan, onPreview: (Overscan) -> Unit, onSave: (Overscan) -> Unit) {
    var chosen by remember { mutableStateOf(current) }
    val requesters = remember { Overscan.entries.associateWith { FocusRequester() } }
    run {
        BoxWithConstraints(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.55f)), contentAlignment = Alignment.Center) {
            SafeCorners(maxWidth * chosen.fraction, maxHeight * chosen.fraction, hatch = true)
            Column(
                Modifier
                    .padding(horizontal = AppDimens.SafeH + 48.dp)
                    .widthIn(max = 540.dp)
                    .clip(RoundedCornerShape(AppDimens.RadiusPanel))
                    .background(AppColors.Surface)
                    .border(1.dp, AppColors.Border, RoundedCornerShape(AppDimens.RadiusPanel))
                    .padding(28.dp),
            ) {
                Text(stringResource(R.string.overscan_title), style = AppType.H2)
                Spacer(Modifier.height(8.dp))
                Text(stringResource(R.string.overscan_calibration_text), style = AppType.Body, color = AppColors.Muted)
                Spacer(Modifier.height(20.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Overscan.entries.forEachIndexed { i, o ->
                        OverscanTile(
                            option = o,
                            onFocused = { chosen = o; onPreview(o) },
                            onClick = { onSave(o) },
                            modifier = Modifier
                                .weight(1f)
                                .focusRequester(requesters.getValue(o))
                                .focusProperties {
                                    up = FocusRequester.Cancel
                                    down = FocusRequester.Cancel
                                    if (i == 0) left = FocusRequester.Cancel
                                    if (i == Overscan.entries.lastIndex) right = FocusRequester.Cancel
                                },
                        )
                    }
                }
                Spacer(Modifier.height(18.dp))
                Text(stringResource(R.string.overscan_keys), style = AppType.Caption, color = AppColors.Muted)
                Spacer(Modifier.height(6.dp))
                Text(stringResource(R.string.overscan_hatch_note), style = AppType.Caption, color = AppColors.Faint)
            }
        }
    }
    LaunchedEffect(Unit) { runCatching { requesters.getValue(current).requestFocus() } }
}

@Composable
private fun OverscanTile(option: Overscan, onFocused: () -> Unit, onClick: () -> Unit, modifier: Modifier) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(12.dp)
    Surface(
        onClick = onClick,
        modifier = modifier
            .heightIn(min = 92.dp)
            .onFocusChanged { if (it.isFocused) onFocused(); focused = it.isFocused }
            .tvFocus(FocusScale.Button, shape, ring = false),
        shape = ClickableSurfaceDefaults.shape(shape),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1f),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = AppColors.Card,
            contentColor = AppColors.Text,
            focusedContainerColor = AppColors.Text,
            focusedContentColor = AppColors.Bg,
            pressedContainerColor = AppColors.Text,
            pressedContentColor = AppColors.Bg,
        ),
    ) {
        Column(Modifier.fillMaxWidth().padding(vertical = 12.dp, horizontal = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            // маленький экран: чем больше поле, тем меньше рамка внутри
            val frame = if (focused) AppColors.Brand else Color.White.copy(alpha = 0.6f)
            Box(Modifier.size(48.dp, 27.dp).border(1.5.dp, frame.copy(alpha = 0.5f), RoundedCornerShape(3.dp)), contentAlignment = Alignment.Center) {
                val k = 1f - option.fraction * 6f
                Box(Modifier.size(48.dp * k, 27.dp * k).border(2.dp, frame, RoundedCornerShape(2.dp)))
            }
            Spacer(Modifier.height(10.dp))
            Text(stringResource(option.label), style = AppType.BodyL.copy(fontWeight = FontWeight.SemiBold), maxLines = 1)
            Text(option.percent, style = AppType.Caption, color = if (focused) AppColors.Bg.copy(alpha = 0.7f) else AppColors.Muted, maxLines = 1)
        }
    }
}
