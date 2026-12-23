package com.anilibertytv.box.feature.player.ads

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Button
import androidx.tv.material3.ButtonDefaults
import androidx.tv.material3.Icon
import androidx.tv.material3.Text
import com.anilibertytv.box.R
import com.anilibertytv.box.core.designsystem.AppColors
import com.anilibertytv.box.core.designsystem.AppDimens
import com.anilibertytv.box.core.designsystem.AppIcons
import com.anilibertytv.box.core.designsystem.AppType
import com.anilibertytv.box.core.designsystem.FocusScale
import com.anilibertytv.box.core.designsystem.LocalOverscanPadding
import com.anilibertytv.box.core.designsystem.requestFocusAfterFrame
import com.anilibertytv.box.core.designsystem.rememberInteractions
import com.anilibertytv.box.feature.player.AdUi
import com.anilibertytv.shared.ads.AdState
import kotlinx.coroutines.delay

/** Действия пульта на экране рекламы. */
interface AdActions {
    fun skip() {}
    fun dismiss() {}
    fun pause() {}
    fun resume() {}
    fun togglePause() {}
}

/** Через сколько «Эпизод начнётся сразу после рекламы» меняется на «Дольше обычного» (как на сайте). */
const val AD_TAKING_LONG_MS = 4_000L

/**
 * Реклама перед эпизодом (PLAN §7.6) — тексты плеера сайта в режиме ТВ: внизу справа кнопка
 * пропуска, заголовок «Реклама N из M» с рекламодателем, маркировка, оставшееся время, золотая шкала
 * с отметкой пропуска и благодарность. Переход по клику на ТВ не предлагается — как на сайте.
 *
 * Пульт: OK — кнопка в фокусе (без кнопок — пауза), Play/Pause — пауза, Back — выход из плеера,
 * стрелки не перематывают.
 */
@Composable
fun AdScreen(
    ad: AdUi,
    actions: AdActions,
    onBack: () -> Unit,
    video: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    /** Для скриншот-тестов: сразу «дольше обычного». */
    initialTakingLong: Boolean = false,
) {
    val s = ad.state
    val root = remember { FocusRequester() }
    val skipFocus = remember { FocusRequester() }
    val escapeFocus = remember { FocusRequester() }
    val resumeFocus = remember { FocusRequester() }

    // «Дольше обычного» — через 4 с ожидания каждого ролика
    var takingLong by remember { mutableStateOf(initialTakingLong) }
    LaunchedEffect(s.loading, s.pod) {
        if (!s.loading) { takingLong = false; return@LaunchedEffect }
        if (initialTakingLong) return@LaunchedEffect
        takingLong = false
        delay(AD_TAKING_LONG_MS)
        takingLong = true
    }
    val showEscape = s.loading && takingLong
    val showSkip = !s.loading && s.skippable
    val showResume = !s.loading && s.paused

    // на ТВ кнопка, которая появилась, сразу получает фокус (как на сайте)
    LaunchedEffect(showEscape, showSkip, showResume) {
        when {
            showResume -> resumeFocus.requestFocusAfterFrame()
            showEscape -> escapeFocus.requestFocusAfterFrame()
            showSkip -> skipFocus.requestFocusAfterFrame()
            else -> root.requestFocusAfterFrame()
        }
    }

    BackHandler(onBack = onBack)

    // кнопка сменилась, пока OK держат («Продолжить» после паузы, «Пропустить» по времени): отпускание
    // нажало бы уже новую — пауза тут же снималась. Такое нажатие новой кнопке не достаётся
    val buttons = Triple(showEscape, showSkip, showResume)
    val pressedAt = remember { arrayOfNulls<Any>(1) }

    Box(
        modifier
            .fillMaxSize()
            .background(Color.Black)
            .focusRequester(root)
            .onPreviewKeyEvent { e ->
                if (e.key != Key.DirectionCenter && e.key != Key.Enter && e.key != Key.NumPadEnter) return@onPreviewKeyEvent false
                if (e.type == KeyEventType.KeyDown && e.nativeKeyEvent.repeatCount == 0) pressedAt[0] = buttons
                pressedAt[0] != buttons
            }
            .onKeyEvent { e ->
                if (e.type != KeyEventType.KeyDown) {
                    // отпускания тоже не отдаём плееру под нами
                    return@onKeyEvent e.key != Key.Back
                }
                val repeat = e.nativeKeyEvent.repeatCount > 0
                when (e.key) {
                    Key.MediaPlayPause if repeat -> true
                    Key.MediaPlayPause -> { actions.togglePause(); true }
                    Key.MediaPlay -> { actions.resume(); true }
                    Key.MediaPause -> { actions.pause(); true }
                    // OK без кнопки в фокусе — пауза / продолжение
                    Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> { if (!s.loading && !repeat) actions.togglePause(); true }
                    Key.Back -> false
                    // перемотки и прочих клавиш у рекламы нет
                    else -> true
                }
            }
            .focusable(),
    ) {
        video()
        Box(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().fillMaxHeight(0.42f)
                .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.85f)))),
        )
        Toolbar(
            s = s,
            ad = ad,
            takingLong = takingLong,
            showEscape = showEscape,
            showSkip = showSkip,
            skipFocus = skipFocus,
            escapeFocus = escapeFocus,
            actions = actions,
            modifier = Modifier.align(Alignment.BottomCenter),
        )
        if (showResume) {
            AdButton(
                text = stringResource(R.string.ad_resume),
                onClick = actions::resume,
                leading = true,
                icon = AppIcons.Play,
                modifier = Modifier.align(Alignment.Center).focusRequester(resumeFocus),
            )
        }
    }
}

@Composable
private fun Toolbar(
    s: AdState,
    ad: AdUi,
    takingLong: Boolean,
    showEscape: Boolean,
    showSkip: Boolean,
    skipFocus: FocusRequester,
    escapeFocus: FocusRequester,
    actions: AdActions,
    modifier: Modifier,
) {
    val os = LocalOverscanPadding.current
    Column(
        modifier
            .fillMaxWidth()
            .padding(horizontal = AppDimens.SafeH + os.width)
            .padding(bottom = AppDimens.SafeV + os.height),
    ) {
        // место кнопки занято всегда — строки ниже не прыгают, когда кнопка появляется;
        // кнопка справа, над временем: на ТВ её ищут там, и она не сливается с текстом рекламы
        Box(Modifier.fillMaxWidth().heightIn(min = 44.dp), contentAlignment = Alignment.CenterEnd) {
            when {
                showEscape -> AdButton(
                    text = stringResource(R.string.ad_continue_without),
                    onClick = actions::dismiss,
                    modifier = Modifier.focusRequester(escapeFocus),
                )
                showSkip -> AdButton(
                    text = stringResource(R.string.ad_skip),
                    onClick = actions::skip,
                    modifier = Modifier.focusRequester(skipFocus),
                )
                !s.loading && s.secondsUntilSkippable != null -> SkipWait(s)
            }
        }
        Spacer(Modifier.height(14.dp))
        TitleLine(s, ad, takingLong)
        Timeline(s)
        Thanks()
    }
}

@Composable
private fun TitleLine(s: AdState, ad: AdUi, takingLong: Boolean) {
    val pod = s.pod?.takeIf { it.size > 1 }
    val title = when {
        s.loading && pod != null -> stringResource(R.string.ad_loading_n, pod.position, pod.size)
        s.loading -> stringResource(R.string.ad_loading)
        pod != null -> stringResource(R.string.ad_title_n, pod.position, pod.size)
        else -> stringResource(R.string.ad_title)
    }
    val company = if (s.loading) null else ad.marking?.companyName?.takeIf { it.isNotBlank() }
    val marking = ad.marking?.let { m ->
        listOfNotNull(
            m.erid?.takeIf { it.isNotBlank() }?.let { stringResource(R.string.ad_erid, it) },
            m.companyItn?.takeIf { it.isNotBlank() }?.let { stringResource(R.string.ad_itn, it) },
        ).joinToString(" · ").takeIf { it.isNotEmpty() }
    }
    val sub = when {
        s.loading && takingLong -> stringResource(R.string.ad_taking_long)
        s.loading -> stringResource(R.string.ad_episode_after)
        else -> marking
    }
    Row(Modifier.fillMaxWidth().padding(bottom = 6.dp), verticalAlignment = Alignment.Bottom) {
        Column(Modifier.weight(1f)) {
            Text(
                buildAnnotatedString {
                    append(title)
                    if (company != null) {
                        append("  ")
                        withStyle(SpanStyle(fontFamily = AppType.Body.fontFamily, fontWeight = FontWeight.Medium, color = AppColors.Muted, fontSize = 16.sp)) {
                            append(company)
                        }
                    }
                },
                style = AppType.RowTitle.copy(fontSize = 20.sp, lineHeight = 26.sp),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (sub != null) {
                Spacer(Modifier.height(2.dp))
                Text(sub, style = AppType.Caption, color = AppColors.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        val dur = s.durationSec
        if (!s.loading && dur != null && dur > 0) {
            Spacer(Modifier.width(16.dp))
            val left = kotlin.math.ceil((Math.round(dur) - s.currentSec).coerceAtLeast(0.0)).toLong()
            Text(
                "%02d:%02d".format(left / 60, left % 60),
                style = AppType.Caption.copy(fontFeatureSettings = "tnum"),
                color = AppColors.Muted,
                maxLines = 1,
            )
        }
    }
}

/** Золотая шкала ролика, белая отметка — с какого места можно пропустить; при загрузке пульсирует. */
@Composable
private fun Timeline(s: AdState) {
    // пульс читается только в graphicsLayer: в композиции шкала пересобиралась бы каждый кадр загрузки
    val pulse: State<Float> = if (s.loading) {
        val t = rememberInfiniteTransition(label = "adPulse")
        t.animateFloat(1f, 0.45f, infiniteRepeatable(tween(1_000), RepeatMode.Reverse), label = "adPulseA")
    } else Opaque
    val dur = s.durationSec ?: 0.0
    val progress = if (dur > 0) (s.currentSec / dur).coerceIn(0.0, 1.0).toFloat() else 0f
    val mark = s.skipAfterSec?.takeIf { !s.skippable && dur > 0 && it < dur }?.let { (it / dur).toFloat() }
    Box(
        Modifier
            .fillMaxWidth()
            .height(28.dp)
            .graphicsLayer { alpha = pulse.value }
            .drawBehind {
                val h = 4.dp.toPx()
                val y = size.height / 2 - h / 2
                val r = CornerRadius(h / 2)
                drawRoundRect(Color.White.copy(alpha = 0.24f), Offset(0f, y), Size(size.width, h), r)
                if (progress > 0f) drawRoundRect(AppColors.Gold, Offset(0f, y), Size(size.width * progress, h), r)
                if (mark != null) {
                    val w = 2.dp.toPx()
                    drawRect(Color.White, Offset(size.width * mark - w / 2, y), Size(w, h))
                }
            },
    )
}

@Composable
private fun Thanks() {
    var short by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().heightIn(min = 44.dp).padding(top = 4.dp), verticalArrangement = Arrangement.Center) {
        Text(
            stringResource(R.string.ad_thanks),
            style = AppType.Caption.copy(fontWeight = FontWeight.Medium),
            color = AppColors.Muted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        // длинный текст не влез (крупный шрифт) — короткий вариант сайта
        Text(
            stringResource(if (short) R.string.ad_thanks_short else R.string.ad_thanks_text),
            style = AppType.Caption,
            color = AppColors.Faint,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            onTextLayout = { if (!short && it.hasVisualOverflow) short = true },
        )
    }
}

/** «Пропустить через N»: не кнопка, снизу красная полоска — сколько осталось ждать. */
@Composable
private fun SkipWait(s: AdState) {
    val after = s.skipAfterSec ?: return
    val p = if (after > 0) (s.currentSec / after).coerceIn(0.0, 1.0).toFloat() else 1f
    Row(
        Modifier
            .height(40.dp)
            .widthIn(min = 120.dp)
            .clip(RoundedCornerShape(AppDimens.RadiusButton + 2.dp))
            .background(Color(0xFF3A3A3A).copy(alpha = 0.72f))
            .drawBehind {
                val h = 2.dp.toPx()
                drawRect(AppColors.Brand, Offset(0f, size.height - h), Size(size.width * p, h))
            }
            .padding(start = 16.dp, end = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(stringResource(R.string.ad_skip_in, s.secondsUntilSkippable ?: 0), style = AppType.Label, color = AppColors.Muted, maxLines = 1, softWrap = false)
        Spacer(Modifier.width(10.dp))
        Icon(AppIcons.Skip, contentDescription = null, tint = AppColors.Muted.copy(alpha = 0.5f), modifier = Modifier.size(18.dp))
    }
}

/** Кнопка рекламы: как кнопки плеера, в фокусе — белая. */
@Composable
private fun AdButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: androidx.compose.ui.graphics.vector.ImageVector = AppIcons.Skip,
    leading: Boolean = false,
) {
    Button(
        interactionSource = rememberInteractions(),
        onClick = onClick,
        modifier = modifier.height(40.dp),
        contentPadding = PaddingValues(start = if (leading) 14.dp else 16.dp, end = if (leading) 16.dp else 14.dp),
        scale = ButtonDefaults.scale(focusedScale = FocusScale.Button),
        shape = ButtonDefaults.shape(RoundedCornerShape(AppDimens.RadiusButton + 2.dp)),
        colors = ButtonDefaults.colors(
            containerColor = Color(0xFF3A3A3A).copy(alpha = 0.72f),
            contentColor = AppColors.Text,
            focusedContainerColor = AppColors.Text,
            focusedContentColor = AppColors.Bg,
            pressedContainerColor = AppColors.Text,
            pressedContentColor = AppColors.Bg,
        ),
    ) {
        Row(Modifier.fillMaxHeight(), verticalAlignment = Alignment.CenterVertically) {
            if (leading) {
                Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(10.dp))
            }
            Text(text, style = AppType.Label, maxLines = 1, softWrap = false)
            if (!leading) {
                Spacer(Modifier.width(10.dp))
                Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp))
            }
        }
    }
}

private val Opaque: State<Float> = androidx.compose.runtime.mutableFloatStateOf(1f)
