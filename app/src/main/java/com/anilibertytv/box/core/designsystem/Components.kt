package com.anilibertytv.box.core.designsystem

import androidx.compose.ui.unit.IntOffset
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.animateFloat
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Button
import androidx.tv.material3.ButtonDefaults
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Icon
import androidx.tv.material3.LocalContentColor
import androidx.tv.material3.Surface
import androidx.tv.material3.Text

/**
 * Кнопка как на сайте и в макетах: полупрозрачная, в фокусе — белая с тёмным текстом, scale 1.03.
 * [primary] — красная (главное действие, когда кнопка не в фокусе).
 */
@Composable
fun AppButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    primary: Boolean = false,
) {
    Button(
        onClick = onClick,
        modifier = modifier.heightIn(min = 40.dp),
        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 8.dp),
        scale = ButtonDefaults.scale(focusedScale = FocusScale.Button),
        shape = ButtonDefaults.shape(RoundedCornerShape(AppDimens.RadiusButton)),
        colors = ButtonDefaults.colors(
            containerColor = if (primary) AppColors.Brand else Color.White.copy(alpha = 0.1f),
            contentColor = AppColors.Text,
            focusedContainerColor = AppColors.Text,
            focusedContentColor = AppColors.Bg,
            pressedContainerColor = AppColors.Text,
            pressedContentColor = AppColors.Bg,
        ),
    ) {
        if (icon != null) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(10.dp))
        }
        Text(text, style = AppType.Label, maxLines = 1)
    }
}

/** Переключатель в стиле сайта: красный — включено. */
@Composable
fun AppToggle(checked: Boolean, modifier: Modifier = Modifier) {
    val track by animateColorAsState(if (checked) AppColors.Brand else Color(0xFF3A3A3A), tween(Motion.Short), label = "track")
    val knob by animateDpAsState(if (checked) 20.dp else 0.dp, tween(Motion.Short, easing = Motion.Standard), label = "knob")
    Box(
        modifier
            .size(44.dp, 24.dp)
            .clip(CircleShape)
            .background(track)
            .padding(3.dp),
    ) {
        Box(
            Modifier
                .offset { IntOffset(knob.roundToPx(), 0) }
                .size(18.dp)
                .clip(CircleShape)
                .background(if (checked) Color.White else Color(0xFFBBBBBB)),
        )
    }
}

/** Что показать справа в строке настроек. */
sealed interface RowTrailing {
    data class Toggle(val checked: Boolean) : RowTrailing
    data class Value(val text: String) : RowTrailing
    data object Chevron : RowTrailing
    data object None : RowTrailing
}

/**
 * Строка настроек (макеты 24, 35, 38): заголовок, подпись и справа переключатель или значение.
 * В фокусе — белый фон и тёмный текст; размер строки при фокусе не меняется.
 */
@Composable
fun SettingsRow(
    title: String,
    subtitle: String?,
    trailing: RowTrailing,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    Surface(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.fillMaxWidth().heightIn(min = 48.dp),
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(9.dp)),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1f),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = Color.Transparent,
            contentColor = AppColors.Text,
            focusedContainerColor = AppColors.Text,
            focusedContentColor = AppColors.Bg,
            disabledContainerColor = Color.Transparent,
            disabledContentColor = AppColors.Text.copy(alpha = 0.45f),
        ),
    ) {
        Row(
            Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(Modifier.weight(1f)) {
                Text(title, style = AppType.BodyStrong, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (subtitle != null) {
                    Text(
                        subtitle,
                        style = AppType.Overline.copy(fontWeight = AppType.Caption.fontWeight, letterSpacing = AppType.Caption.letterSpacing),
                        color = LocalContentColor.current.copy(alpha = 0.65f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            when (trailing) {
                is RowTrailing.Toggle -> AppToggle(trailing.checked)
                is RowTrailing.Value -> Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(trailing.text, style = AppType.Caption, maxLines = 1, color = LocalContentColor.current.copy(alpha = 0.85f))
                    Icon(AppIcons.ChevronRight, contentDescription = null, modifier = Modifier.size(16.dp))
                }
                RowTrailing.Chevron -> Icon(AppIcons.ChevronRight, contentDescription = null, modifier = Modifier.size(16.dp))
                RowTrailing.None -> Unit
            }
        }
    }
}

/** Подзаголовок группы («ОБНОВЛЕНИЯ»). */
@Composable
fun SectionHeader(text: String, modifier: Modifier = Modifier) {
    Text(
        text.uppercase(),
        style = AppType.Overline,
        color = AppColors.Faint,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier.padding(top = 14.dp, bottom = 6.dp),
    )
}

/** Красная точка «есть новое» (обновление приложения). */
@Composable
fun NewDot(modifier: Modifier = Modifier, ring: Color = AppColors.Bg) {
    Box(modifier.size(10.dp).clip(CircleShape).background(ring).padding(2.dp)) {
        Box(Modifier.size(6.dp).clip(CircleShape).background(AppColors.Brand))
    }
}

/** Плашка-скелет: пульсирует прозрачностью, как на сайте (§4.15). */
@Composable
fun Skeleton(modifier: Modifier = Modifier) {
    val pulse = androidx.compose.animation.core.rememberInfiniteTransition(label = "skeleton")
    val a by pulse.animateFloat(
        initialValue = 0.05f,
        targetValue = 0.12f,
        animationSpec = androidx.compose.animation.core.infiniteRepeatable(
            tween(900, easing = Motion.Standard),
            androidx.compose.animation.core.RepeatMode.Reverse,
        ),
        label = "skeletonAlpha",
    )
    Box(modifier.clip(RoundedCornerShape(AppDimens.RadiusCard)).background(Color.White.copy(alpha = a)))
}
