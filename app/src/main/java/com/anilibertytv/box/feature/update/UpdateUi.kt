package com.anilibertytv.box.feature.update

import androidx.compose.runtime.getValue
import androidx.compose.animation.core.withInfiniteAnimationFrameNanos
import kotlinx.coroutines.delay
import com.anilibertytv.box.core.designsystem.LocalAnimationMode
import com.anilibertytv.box.core.designsystem.AnimationMode
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.draw.drawBehind
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.runtime.key
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.ui.platform.LocalResources
import com.anilibertytv.box.R
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Icon
import androidx.tv.material3.Text
import com.anilibertytv.box.core.designsystem.AppButton
import com.anilibertytv.box.core.designsystem.AppColors
import com.anilibertytv.box.core.designsystem.AppDimens
import com.anilibertytv.box.core.designsystem.AppIcons
import com.anilibertytv.box.core.designsystem.AppLogoBadge
import com.anilibertytv.box.core.designsystem.AppType
import com.anilibertytv.box.core.update.UpdateState
import com.anilibertytv.box.core.util.Format
import com.anilibertytv.shared.update.UpdateChannel
import com.anilibertytv.shared.update.VersionInfo
import kotlinx.coroutines.launch
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.ScrollState

private val Warn = Color(0xFFFFB74D)

/** Действия карточки обновления — их вызывает UpdateManager. */
class UpdateActions(
    val check: () -> Unit = {},
    val download: () -> Unit = {},
    val cancel: () -> Unit = {},
    val install: () -> Unit = {},
    val showNotes: () -> Unit = {},
    val skip: () -> Unit = {},
)

/**
 * Карточка обновления в «О приложении» (макеты 38 и 40): одно состояние — одна карточка.
 * [installable] = false в отладочной сборке: её нельзя обновить релизом.
 */
/** Кнопка карточки обновления. */
private class CardAction(val text: String, val onClick: () -> Unit, val icon: ImageVector? = null)

@Composable
fun UpdateCard(
    state: UpdateState,
    channel: UpdateChannel,
    installable: Boolean,
    actions: UpdateActions,
    modifier: Modifier = Modifier,
    entry: FocusRequester? = null,
) {
    UpdateCardContent(holdChecking(state), channel, installable, actions, modifier, entry)
}

/** [entry] — на первую кнопку карточки: туда ведёт → из списка разделов настроек. */
@Composable
private fun UpdateCardContent(
    state: UpdateState,
    channel: UpdateChannel,
    installable: Boolean,
    actions: UpdateActions,
    modifier: Modifier,
    entry: FocusRequester?,
) {
    val channelName = stringResource(if (channel == UpdateChannel.Stable) R.string.update_channel_stable else R.string.update_channel_beta)
    val res = LocalResources.current
    val checkNow = CardAction(stringResource(R.string.update_check_now), actions.check, AppIcons.Refresh)
    val whatsNew = CardAction(stringResource(R.string.update_whats_new), actions.showNotes)
    val skip = CardAction(stringResource(R.string.action_skip), actions.skip)

    var icon = AppIcons.Download
    var tint = AppColors.Muted
    var accent: Color? = null
    val title: String
    val subtitle: String
    // null — полосы нет; NaN — неопределённая (идёт проверка)
    var bar: Float? = null
    var bytes: String? = null
    val buttons: List<CardAction>
    var debugNote = false

    when (state) {
        UpdateState.Idle -> {
            icon = AppIcons.Refresh
            title = stringResource(R.string.update_title)
            subtitle = stringResource(R.string.update_never_checked, channelName)
            buttons = listOf(checkNow)
        }
        UpdateState.Checking -> {
            icon = AppIcons.Refresh
            title = stringResource(R.string.update_checking)
            subtitle = stringResource(R.string.update_checking_text)
            bar = Float.NaN
            // кнопка остаётся на месте: фокус не улетает в меню, пока идёт проверка
            buttons = listOf(CardAction(stringResource(R.string.update_checking_button), {}, AppIcons.Refresh))
        }
        is UpdateState.UpToDate -> {
            icon = AppIcons.Check
            tint = AppColors.Success
            title = stringResource(R.string.update_latest)
            subtitle = stringResource(R.string.update_checked, Format.ago(res, state.checkedAt), channelName)
            buttons = listOf(checkNow)
        }
        is UpdateState.Available -> {
            tint = AppColors.Brand
            accent = AppColors.Brand
            title = stringResource(R.string.update_available, state.info.versionName)
            subtitle = stringResource(R.string.update_not_downloaded, Format.megabytes(res, state.info.size))
            debugNote = !installable
            buttons = if (!installable) emptyList() else listOfNotNull(
                CardAction(stringResource(R.string.update_download_install), actions.download, AppIcons.Download),
                whatsNew,
                skip.takeIf { !state.mandatory },
            )
        }
        is UpdateState.Downloading -> {
            title = stringResource(R.string.update_downloading, state.info.versionName)
            subtitle = stringResource(R.string.update_downloading_text)
            bar = if (state.total > 0) state.bytes.toFloat() / state.total else 0f
            bytes = stringResource(R.string.update_progress, Format.megabytesNumber(state.bytes), Format.megabytes(res, state.total))
            buttons = listOf(CardAction(stringResource(R.string.update_cancel), actions.cancel, AppIcons.Close))
        }
        is UpdateState.Ready -> {
            tint = AppColors.Brand
            accent = AppColors.Brand
            title = stringResource(R.string.update_available, state.info.versionName)
            subtitle = stringResource(R.string.update_ready, Format.megabytes(res, state.info.size))
            buttons = listOfNotNull(
                CardAction(stringResource(R.string.action_install), actions.install, AppIcons.Download),
                whatsNew,
                skip.takeIf { !state.mandatory },
            )
        }
        is UpdateState.Installing -> {
            title = stringResource(R.string.update_installing, state.info.versionName)
            subtitle = stringResource(R.string.update_installing_text)
            // если окно системы закрыли случайно, «Установить» открывает его снова
            buttons = listOf(CardAction(stringResource(R.string.action_install), actions.install, AppIcons.Download))
        }
        is UpdateState.Failed -> {
            icon = AppIcons.Alert
            tint = Warn
            accent = Warn
            val (t, d, b) = when (state.reason) {
                UpdateState.Reason.Network -> Triple(R.string.update_err_network, stringResource(R.string.update_err_network_text), R.string.action_retry)
                UpdateState.Reason.BadFile -> Triple(R.string.update_err_file, stringResource(R.string.update_err_file_text), R.string.update_download_again)
                UpdateState.Reason.NoSpace -> Triple(
                    R.string.update_err_space,
                    stringResource(R.string.update_err_space_text, Format.megabytes(res, (state.info?.size ?: 0) * 2)),
                    R.string.action_retry,
                )
                UpdateState.Reason.InstallFailed -> Triple(R.string.update_err_install, stringResource(R.string.update_err_install_text), R.string.action_retry)
            }
            title = stringResource(t)
            subtitle = d
            val retry = if (state.info != null && state.reason != UpdateState.Reason.Network) actions.download else actions.check
            buttons = listOf(CardAction(stringResource(b), retry, AppIcons.Refresh))
        }
    }

    Card(modifier, accent) {
        Title(icon, tint, title, subtitle)
        bar?.let { p ->
            Spacer(Modifier.height(12.dp))
            Bar(p.takeUnless { it.isNaN() })
            bytes?.let {
                Row(Modifier.fillMaxWidth().padding(top = 6.dp)) {
                    Text(it, style = AppType.Caption, color = AppColors.Muted, modifier = Modifier.weight(1f))
                    Text("${(p * 100).toInt()}%", style = AppType.Caption, color = AppColors.Muted)
                }
            }
        }
        if (debugNote) DebugNote()
        // одно место для кнопок во всех состояниях: кнопка в фокусе меняет текст,
        // но остаётся тем же элементом, и фокус не теряется (Проверить → Проверяем… → Скачать)
        Buttons {
            buttons.forEachIndexed { i, b ->
                key(i) {
                    AppButton(b.text, b.onClick, if (i == 0 && entry != null) Modifier.focusRequester(entry) else Modifier, icon = b.icon)
                }
            }
        }
    }
}

@Composable
private fun DebugNote() {
    Text(
        stringResource(R.string.update_debug_build),
        style = AppType.Caption,
        color = AppColors.Muted,
        modifier = Modifier.padding(top = 10.dp),
    )
}

@Composable
private fun Card(modifier: Modifier, accent: Color?, content: @Composable () -> Unit) {
    val shape = RoundedCornerShape(12.dp)
    Column(
        modifier
            .fillMaxWidth()
            .clip(shape)
            .background(accent?.copy(alpha = 0.08f) ?: Color(0xFF161616))
            .border(1.dp, accent?.copy(alpha = 0.45f) ?: Color.White.copy(alpha = 0.06f), shape)
            .padding(horizontal = 16.dp, vertical = 14.dp),
    ) { content() }
}

@Composable
private fun Title(icon: ImageVector, tint: Color, title: String, subtitle: String) {
    Row {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.padding(top = 2.dp).size(20.dp))
        Spacer(Modifier.width(10.dp))
        Column {
            Text(title, style = AppType.BodyStrong.copy(fontWeight = FontWeight.Bold), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(subtitle, style = AppType.Caption, color = AppColors.Muted, modifier = Modifier.padding(top = 2.dp))
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Buttons(content: @Composable () -> Unit) {
    // кнопки переносятся на вторую строку при крупном тексте, а не обрезаются
    FlowRow(
        Modifier.padding(top = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) { content() }
}

/** Один проход бегущего отрезка при проверке. */
private const val RUN_MS = 1500L

/**
 * Полоса прогресса; null — неопределённая (проверка). Края скруглены и у дорожки, и у красного отрезка.
 * Доля читается только при рисовании: на каждом кадре полоса перерисовывается, а карточка не пересобирается.
 */
@Composable
private fun Bar(progress: Float?) {
    val track = Color(0xFF333333)
    val base = Modifier.fillMaxWidth().height(6.dp).clip(CircleShape)
    if (progress != null) {
        // загрузка приходит порциями: доля плавно догоняет новое значение, без скачков
        val shown by animateFloatAsState(progress.coerceIn(0f, 1f), tween(400, easing = LinearEasing), label = "bar")
        Box(
            base.drawBehind {
                val r = CornerRadius(size.height / 2)
                drawRoundRect(track, cornerRadius = r)
                val w = size.width * shown
                if (w > 0f) drawRoundRect(AppColors.Brand, size = Size(maxOf(w, size.height), size.height), cornerRadius = r)
            },
        )
    } else {
        // бегущий отрезок, как на заставке. Время берём из кадров, а не из анимаций Compose:
        // режим «Упрощённые» ускоряет анимации вдвое, и отрезок пролетал рывком
        val phase = remember { mutableFloatStateOf(0.5f) }
        if (LocalAnimationMode.current != AnimationMode.Off) {
            LaunchedEffect(Unit) {
                val start = withInfiniteAnimationFrameNanos { it }
                while (true) withInfiniteAnimationFrameNanos { t -> phase.floatValue = ((t - start) / 1_000_000L % RUN_MS) / RUN_MS.toFloat() }
            }
        }
        Box(
            base.drawBehind {
                val r = CornerRadius(size.height / 2)
                drawRoundRect(track, cornerRadius = r)
                val seg = size.width * 0.35f
                val x = -seg + (size.width + seg) * FastOutSlowInEasing.transform(phase.floatValue)
                drawRoundRect(AppColors.Brand, topLeft = Offset(x, 0f), size = Size(seg, size.height), cornerRadius = r)
            },
        )
    }
}

/**
 * Быстрая проверка (доли секунды) мелькала полосой. «Проверка» держится на экране хотя бы один
 * проход отрезка; остальные состояния показываются сразу.
 */
@Composable
private fun holdChecking(state: UpdateState): UpdateState {
    var shown by remember { mutableStateOf(state) }
    var since by remember { mutableLongStateOf(0L) }
    LaunchedEffect(state) {
        if (state is UpdateState.Checking) {
            since = withFrameNanos { it } / 1_000_000L
        } else if (shown is UpdateState.Checking && since > 0L) {
            val left = RUN_MS - (withFrameNanos { it } / 1_000_000L - since)
            if (left > 0) delay(left)
        }
        shown = state
    }
    return if (state is UpdateState.Checking) state else shown
}

/**
 * Окно «Доступно обновление» поверх главной (макет 39). Фокус сразу на «Установить».
 * Назад = «Позже». Для обязательной версии — только «Установить» и «Выйти».
 */
@Composable
fun UpdateDialog(
    info: VersionInfo,
    currentVersion: String,
    mandatory: Boolean,
    /** Файл уже на приставке и проверен: «Установить» поставит сразу, а не после загрузки. */
    downloaded: Boolean,
    onInstall: () -> Unit,
    onLater: () -> Unit,
    onSkip: () -> Unit,
    onExit: () -> Unit,
) {
    val focus = remember { FocusRequester() }
    val notesScroll = rememberScrollState()
    LaunchedEffect(Unit) { focus.requestFocus() }
    // окно не выходит за безопасную зону; при крупном тексте прокручивается только список изменений
    Box(
        Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.6f)).padding(horizontal = AppDimens.SafeH, vertical = AppDimens.SafeV),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            Modifier
                .widthIn(max = 540.dp)
                .clip(RoundedCornerShape(AppDimens.RadiusPanel))
                .background(AppColors.Surface)
                .border(1.dp, Color.White.copy(alpha = 0.06f), RoundedCornerShape(AppDimens.RadiusPanel))
                .notesKeys(notesScroll)
                .padding(horizontal = 26.dp, vertical = 22.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                AppLogoBadge(size = 42.dp)
                Spacer(Modifier.width(12.dp))
                Column {
                    Text(stringResource(if (mandatory) R.string.update_required else R.string.update_offer), style = AppType.H2, maxLines = 1)
                    Text(stringResource(if (downloaded) R.string.update_offer_ready else R.string.update_offer_text, currentVersion, info.versionName, Format.megabytes(LocalResources.current, info.size)), style = AppType.Caption, color = AppColors.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            if (mandatory) {
                Text(stringResource(R.string.update_required_text), style = AppType.Body, modifier = Modifier.padding(top = 14.dp))
            }
            NotesList(info.notes, Modifier.padding(top = 14.dp).weight(1f, fill = false), notesScroll)
            Buttons {
                AppButton(stringResource(R.string.action_install), onInstall, Modifier.focusRequester(focus), icon = AppIcons.Download)
                if (mandatory) {
                    AppButton(stringResource(R.string.action_exit), onExit)
                } else {
                    AppButton(stringResource(R.string.update_later), onLater)
                    AppButton(stringResource(R.string.update_skip_version), onSkip)
                }
            }
            Text(stringResource(R.string.update_progress_kept), style = AppType.Overline.copy(fontWeight = FontWeight.Normal, letterSpacing = AppType.Caption.letterSpacing), color = AppColors.Faint, modifier = Modifier.padding(top = 12.dp))
        }
    }
}

/** Список изменений («Что нового»), прокручивается, если длинный. */
@Composable
fun NotesList(notes: List<String>, modifier: Modifier = Modifier, scroll: ScrollState = rememberScrollState()) {
    Column(modifier) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.update_notes_overline), style = AppType.Overline, color = AppColors.Faint, modifier = Modifier.weight(1f))
            // список не влез: подсказка, что ↑/↓ его листают (фокус при этом на кнопках)
            if (scroll.maxValue > 0) Text(stringResource(R.string.update_notes_scroll), style = AppType.Overline, color = AppColors.Faint)
        }
        Spacer(Modifier.height(6.dp))
        Column(
            Modifier
                .weight(1f, fill = false)
                .bottomFade(scroll)
                .verticalScroll(scroll),
        ) {
            (notes.ifEmpty { listOf(stringResource(R.string.update_notes_default)) }).forEach {
                Row(Modifier.padding(vertical = 2.dp)) {
                    Text("•", style = AppType.Body, modifier = Modifier.width(16.dp))
                    Text(it, style = AppType.Body, color = Color(0xFFE0E0E0))
                }
            }
        }
    }
}

/** Текст не влез — низ плавно гаснет, а не обрывается на полстроки. Ставится перед прокруткой. */
fun Modifier.bottomFade(scroll: ScrollState): Modifier = this
    .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
    .drawWithCache {
        val h = 28.dp.toPx()
        val fade = Brush.verticalGradient(NotesFade, startY = size.height - h, endY = size.height)
        onDrawWithContent {
            drawContent()
            if (scroll.canScrollForward) drawRect(fade, topLeft = Offset(0f, size.height - h), blendMode = BlendMode.DstIn)
        }
    }

/**
 * «Закрыть» окна с длинным текстом (описание аниме, объявление). Не влез — рядом подсказка, что его
 * листают ↑/↓: самому тексту фокус взять нечем, и до [notesKeys] конец просто нельзя было дочитать.
 */
@Composable
fun CloseRow(scroll: ScrollState, focus: FocusRequester, onClose: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        AppButton(stringResource(R.string.action_close), onClick = onClose, modifier = Modifier.focusRequester(focus))
        if (scroll.maxValue > 0) {
            Spacer(Modifier.width(20.dp))
            Text(stringResource(R.string.update_notes_scroll), style = AppType.Overline, color = AppColors.Faint, maxLines = 1)
        }
    }
}

/**
 * ↑/↓ листают список изменений, где бы ни стоял фокус в окне: кнопки окна стоят в ряд, и ↑/↓
 * им не нужны. Раньше длинный список («Что нового» с десятком пунктов) нельзя было дочитать:
 * он прокручивался, только если фокус внутри, а фокусироваться в нём нечему.
 */
@Composable
fun Modifier.notesKeys(scroll: ScrollState): Modifier {
    val scope = rememberCoroutineScope()
    val step = with(LocalDensity.current) { 72.dp.toPx() }
    return onPreviewKeyEvent { e ->
        if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
        when {
            e.key == Key.DirectionDown && scroll.canScrollForward -> { scope.launch { scroll.animateScrollBy(step) }; true }
            e.key == Key.DirectionUp && scroll.canScrollBackward -> { scope.launch { scroll.animateScrollBy(-step) }; true }
            else -> false
        }
    }
}

/** Экран «Разрешите установку обновлений» (макет 41). */
@Composable
fun UpdatePermissionScreen(versionName: String?, onOpenSettings: () -> Unit, onNotNow: () -> Unit) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    Column(
        Modifier
            .fillMaxSize()
            .background(AppColors.Bg)
            .padding(start = AppDimens.SafeH, end = AppDimens.SafeH, top = 50.dp)
            .widthIn(max = 600.dp),
    ) {
        Icon(AppIcons.Key, contentDescription = null, tint = AppColors.Brand, modifier = Modifier.size(32.dp))
        Spacer(Modifier.height(12.dp))
        Text(stringResource(R.string.update_permission_title), style = AppType.H1)
        Spacer(Modifier.height(8.dp))
        Text(
            stringResource(R.string.update_permission_text, versionName.orEmpty()),
            style = AppType.BodyL,
            color = AppColors.Muted,
            modifier = Modifier.widthIn(max = 560.dp),
        )
        Spacer(Modifier.height(16.dp))
        listOf(stringResource(R.string.update_permission_step1), stringResource(R.string.update_permission_step2), stringResource(R.string.update_permission_step3))
            .forEachIndexed { i, t ->
                Row(Modifier.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(26.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.1f)), contentAlignment = Alignment.Center) {
                        Text("${i + 1}", style = AppType.Label)
                    }
                    Spacer(Modifier.width(12.dp))
                    Text(t, style = AppType.Body)
                }
            }
        Row(Modifier.padding(top = 20.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            AppButton(stringResource(R.string.update_open_settings), onOpenSettings, Modifier.focusRequester(focus), icon = AppIcons.Settings)
            AppButton(stringResource(R.string.update_not_now), onNotNow)
        }
        Text(
            stringResource(R.string.update_permission_fallback),
            style = AppType.Caption,
            color = AppColors.Faint,
            modifier = Modifier.padding(top = 14.dp).widthIn(max = 560.dp),
        )
    }
}

/** Подсказка «Обновлено до X» внизу справа на 6 с, фокус не забирает (макет 40). */
@Composable
fun UpdatedToast(version: String?, onDone: () -> Unit, modifier: Modifier = Modifier) {
    HintToast(
        shown = version != null,
        title = stringResource(R.string.update_done, version.orEmpty()),
        text = stringResource(R.string.update_done_text),
        icon = AppIcons.Check,
        tint = AppColors.Success,
        onDone = onDone,
        modifier = modifier,
    )
}

/** Тост внизу справа на 6 с, фокус не забирает (макет 40). Длинное название аниме переносится, а не растягивает его. */
@Composable
fun HintToast(
    shown: Boolean,
    title: String,
    text: String?,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    tint: Color,
    onDone: () -> Unit,
    modifier: Modifier = Modifier,
) {
    LaunchedEffect(shown) {
        if (shown) {
            kotlinx.coroutines.delay(6000)
            onDone()
        }
    }
    AnimatedVisibility(shown, modifier, enter = fadeIn() + slideInVertically { it / 2 }, exit = fadeOut()) {
        Row(
            Modifier
                .padding(end = AppDimens.SafeH, bottom = AppDimens.SafeV)
                .widthIn(max = 420.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(Color(0xFF1E1E1E))
                .border(1.dp, Color.White.copy(alpha = 0.06f), RoundedCornerShape(10.dp))
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(10.dp))
            Column {
                Text(title, style = AppType.BodyStrong)
                if (!text.isNullOrEmpty()) Text(text, style = AppType.Caption, color = AppColors.Muted, maxLines = 3, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/** Затухание низа списка изменений. */
private val NotesFade = listOf(Color.Black, Color.Transparent)
