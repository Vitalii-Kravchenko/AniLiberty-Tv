package com.anilibertytv.box.core.designsystem

import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.animation.core.withInfiniteAnimationFrameNanos
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.draw.drawBehind
import kotlinx.coroutines.flow.collectLatest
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
import androidx.compose.foundation.layout.widthIn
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
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.layout.IntrinsicMeasurable
import androidx.compose.ui.layout.IntrinsicMeasureScope
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasurePolicy
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Button
import androidx.tv.material3.ButtonDefaults
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Icon
import androidx.tv.material3.IconButton
import androidx.tv.material3.IconButtonDefaults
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
    iconTint: Color? = null,
    iconModifier: Modifier = Modifier,
    trailingIcon: ImageVector? = null,
    contentDescription: String? = null,
    extra: String? = null,
    shrink: Boolean = false,
) {
    val desc = if (contentDescription != null) Modifier.semantics { this.contentDescription = contentDescription } else Modifier
    if (text.isEmpty() && icon != null) {
        // кнопка-значок («Эпизоды» на релизе): у Button минимальная ширина 58 dp, у IconButton — нет
        IconButton(
            interactionSource = rememberInteractions(),
            onClick = onClick,
            modifier = modifier.size(44.dp, 40.dp).then(desc),
            scale = IconButtonDefaults.scale(focusedScale = FocusScale.Button),
            shape = IconButtonDefaults.shape(RoundedCornerShape(AppDimens.RadiusButton)),
            colors = IconButtonDefaults.colors(
                containerColor = Color.White.copy(alpha = 0.1f),
                contentColor = AppColors.Text,
                focusedContainerColor = AppColors.Text,
                focusedContentColor = AppColors.Bg,
                pressedContainerColor = AppColors.Text,
                pressedContentColor = AppColors.Bg,
            ),
        ) { Icon(icon, contentDescription = null, tint = iconTint ?: LocalContentColor.current, modifier = iconModifier.size(20.dp)) }
        return
    }
    Button(
        interactionSource = rememberInteractions(),
        onClick = onClick,
        modifier = modifier.heightIn(min = 40.dp).then(desc),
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
        if (shrink && icon != null && trailingIcon != null) {
            ShrinkingLabel(text, icon, iconTint, trailingIcon)
            return@Button
        }
        // своя строка во всю минимальную высоту (40 − 2×8 dp): Button кладёт содержимое к верху,
        // если оно ниже кнопки, и текст с значком стояли выше середины
        Row(Modifier.heightIn(min = 24.dp), verticalAlignment = Alignment.CenterVertically) {
            if (icon != null) {
                Icon(icon, contentDescription = null, tint = iconTint ?: LocalContentColor.current, modifier = iconModifier.size(20.dp))
                if (text.isNotEmpty()) Spacer(Modifier.width(10.dp))
            }
            if (text.isNotEmpty()) Text(text, style = AppType.Label, maxLines = 1)
            // приглушённое дополнение: «Продолжить  Э5 · 12:31» (макет 05)
            if (extra != null) {
                Spacer(Modifier.width(8.dp))
                Text(extra, style = AppType.Label.copy(fontWeight = androidx.compose.ui.text.font.FontWeight.Normal), color = LocalContentColor.current.copy(alpha = 0.6f), maxLines = 1)
            }
            if (trailingIcon != null) {
                Spacer(Modifier.width(4.dp))
                Icon(trailingIcon, contentDescription = null, modifier = Modifier.size(16.dp))
            }
        }
    }
}

/** «🔖 В коллекцию ▾»: места мало — сначала уходит стрелка, потом слово (стрелка возвращается). */
@Composable
private fun ShrinkingLabel(text: String, icon: ImageVector, iconTint: Color?, trailingIcon: ImageVector) {
    Layout(
        content = {
            Icon(icon, contentDescription = null, tint = iconTint ?: LocalContentColor.current, modifier = Modifier.size(20.dp))
            Text(text, style = AppType.Label, maxLines = 1, softWrap = false)
            Icon(trailingIcon, contentDescription = null, modifier = Modifier.size(16.dp))
        },
        // слово может не поместиться — вслух кнопка называется всё равно
        modifier = Modifier.heightIn(min = 24.dp).semantics { contentDescription = text },
        measurePolicy = ShrinkingLabelPolicy,
    )
}

private object ShrinkingLabelPolicy : MeasurePolicy {
    override fun MeasureScope.measure(measurables: List<Measurable>, constraints: Constraints): MeasureResult {
        val (icon, word, arrow) = measurables.map { it.measure(Constraints()) }
        val gap = 10.dp.roundToPx()
        val small = 4.dp.roundToPx()
        val shown = when {
            icon.width + gap + word.width + small + arrow.width <= constraints.maxWidth -> listOf(icon to 0, word to gap, arrow to small)
            icon.width + gap + word.width <= constraints.maxWidth -> listOf(icon to 0, word to gap)
            else -> listOf(icon to 0, arrow to small)
        }
        val height = maxOf(constraints.minHeight, shown.maxOf { it.first.height })
        return layout(maxOf(constraints.minWidth, shown.sumOf { (p, before) -> before + p.width }), height) {
            var x = 0
            for ((p, before) in shown) {
                x += before
                p.placeRelative(x, (height - p.height) / 2)
                x += p.width
            }
        }
    }

    /** Меньше — некуда: значок и стрелка. */
    override fun IntrinsicMeasureScope.minIntrinsicWidth(measurables: List<IntrinsicMeasurable>, height: Int): Int =
        measurables.first().minIntrinsicWidth(height) + 4.dp.roundToPx() + measurables.last().minIntrinsicWidth(height)
}

/**
 * Кнопки в одну строку (макет 05). Не помещаются — сжимается последняя ([AppButton] с `shrink`), и только если
 * и этого мало, переносятся.
 */
@Composable
fun ButtonLine(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Layout(content, modifier) { measurables, constraints ->
        val gap = 8.dp.roundToPx()
        val lineGap = 10.dp.roundToPx()
        val max = constraints.maxWidth
        var x = 0
        var y = 0
        var lineHeight = 0
        var width = 0
        val placed = measurables.mapIndexed { i, m ->
            val last = i == measurables.lastIndex
            val before = if (x == 0) 0 else gap
            val wanted = if (last) m.minIntrinsicWidth(Constraints.Infinity) else m.maxIntrinsicWidth(Constraints.Infinity)
            if (x > 0 && x + before + wanted > max) {
                y += lineHeight + lineGap
                x = 0
                lineHeight = 0
            }
            val at = if (x == 0) 0 else x + gap
            val p = m.measure(Constraints(maxWidth = max - at))
            x = at + p.width
            width = maxOf(width, x)
            lineHeight = maxOf(lineHeight, p.height)
            Triple(p, at, y)
        }
        layout(width.coerceIn(constraints.minWidth, max), y + lineHeight) { placed.forEach { (p, px, py) -> p.placeRelative(px, py) } }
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
            .drawBehind { drawRect(track) }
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
    /** Выбранный вариант в списке (✓). */
    data class Check(val checked: Boolean) : RowTrailing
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
        interactionSource = rememberInteractions(),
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
            // строка без подписи тоже 48 dp: текст по центру, а не прижат к верху
            Modifier.heightIn(min = 48.dp).padding(horizontal = 16.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(Modifier.weight(1f)) {
                // длинный заголовок (крупный текст) переносится на вторую строку
                Text(title, style = AppType.BodyStrong, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (subtitle != null) {
                    Text(
                        subtitle,
                        style = AppType.Overline.copy(fontWeight = AppType.Caption.fontWeight, letterSpacing = AppType.Caption.letterSpacing),
                        color = LocalContentColor.current.copy(alpha = 0.65f),
                        // две строки: длинная подпись переносится, а не обрезается многоточием
                        maxLines = 2,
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
                is RowTrailing.Check -> if (trailing.checked) Icon(AppIcons.Check, contentDescription = null, modifier = Modifier.size(20.dp))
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
    val pulse = LocalSkeletonPulse.current
    if (pulse != null) {
        DisposableEffect(pulse) {
            pulse.users++
            onDispose { pulse.users-- }
        }
    }
    // прозрачность читается в фазе рисования: пульс перерисовывает плашки, но не пересобирает экран
    Box(
        modifier
            .clip(RoundedCornerShape(AppDimens.RadiusCard))
            .drawBehind { drawRect(Color.White, alpha = pulse?.alpha?.floatValue ?: SkeletonPulse.REST) },
    )
}

/**
 * Общий пульс всех скелетов (§3.5 п.7): одна анимация на всё приложение и только пока хоть
 * один скелет на экране. Раньше у каждой плашки была своя бесконечная анимация, и экран
 * загрузки из 30 плашек пересобирался 60 раз в секунду — на слабой приставке это заметно.
 * В «Упрощённых» и «Выключенных» анимациях скелет стоит без пульса.
 */
@Stable
class SkeletonPulse {
    internal var users by mutableIntStateOf(0)
    internal val alpha = mutableFloatStateOf(REST)

    companion object {
        const val REST = 0.08f
        private const val FROM = 0.05f
        private const val TO = 0.12f
        private const val HALF_MS = 900L
    }

    internal suspend fun run(rich: Boolean) {
        alpha.floatValue = REST
        if (!rich) return
        snapshotFlow { users > 0 }.collectLatest { active ->
            alpha.floatValue = REST
            if (!active) return@collectLatest
            var start = -1L
            while (true) {
                withInfiniteAnimationFrameNanos { t ->
                    if (start < 0) start = t
                    val ms = (t - start) / 1_000_000L % (2 * HALF_MS)
                    val x = (if (ms < HALF_MS) ms else 2 * HALF_MS - ms).toFloat() / HALF_MS
                    alpha.floatValue = FROM + (TO - FROM) * Motion.Standard.transform(x)
                }
            }
        }
    }
}

val LocalSkeletonPulse = staticCompositionLocalOf<SkeletonPulse?> { null }

/** Источник пульса для скелетов (ставит [AniLibertyTheme]). */
@Composable
fun ProvideSkeletonPulse(content: @Composable () -> Unit) {
    val pulse = remember { SkeletonPulse() }
    val rich = LocalAnimationMode.current.rich
    LaunchedEffect(pulse, rich) { pulse.run(rich) }
    CompositionLocalProvider(LocalSkeletonPulse provides pulse, content = content)
}
