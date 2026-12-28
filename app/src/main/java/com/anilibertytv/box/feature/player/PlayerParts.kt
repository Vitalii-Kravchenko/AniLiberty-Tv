package com.anilibertytv.box.feature.player

import kotlin.math.roundToInt
import kotlin.math.ceil
import androidx.compose.ui.res.stringArrayResource
import com.anilibertytv.shared.schedule.airDay
import com.anilibertytv.box.core.util.isOnline
import androidx.tv.material3.LocalContentColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.draw.alpha
import com.anilibertytv.box.feature.download.PlayerEpisodeMenu
import com.anilibertytv.box.feature.download.LocalDownloads
import com.anilibertytv.box.feature.download.downloadText
import com.anilibertytv.box.feature.download.downloadHint
import com.anilibertytv.box.feature.download.downloadOf
import com.anilibertytv.box.core.designsystem.EpisodeStill
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.ClipOp
import kotlinx.coroutines.withContext
import com.anilibertytv.box.core.designsystem.RealTimeMotion
import com.anilibertytv.box.core.designsystem.rememberImageRequest
import androidx.compose.ui.platform.LocalResources
import com.anilibertytv.box.R
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.ui.platform.testTag
import androidx.compose.runtime.derivedStateOf
import androidx.compose.foundation.focusGroup
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.Layout
import androidx.compose.foundation.Image
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Button
import androidx.tv.material3.ButtonDefaults
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Icon
import androidx.tv.material3.Surface
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import com.anilibertytv.box.core.datastore.SkipMode
import com.anilibertytv.box.core.designsystem.AppButton
import com.anilibertytv.box.core.designsystem.AppColors
import com.anilibertytv.box.core.designsystem.AppDimens
import com.anilibertytv.box.core.designsystem.AppIcons
import com.anilibertytv.box.core.designsystem.AppType
import com.anilibertytv.box.core.designsystem.DeferredImage
import com.anilibertytv.box.core.designsystem.FocusScale
import com.anilibertytv.box.core.designsystem.Motion
import com.anilibertytv.box.core.designsystem.LocalOverscanPadding
import com.anilibertytv.box.core.designsystem.Montserrat
import com.anilibertytv.box.core.designsystem.PosterCard
import com.anilibertytv.box.core.designsystem.ProgressLine
import com.anilibertytv.box.core.designsystem.rememberInteractions
import com.anilibertytv.box.core.qr.QrCode
import com.anilibertytv.box.core.util.Format
import com.anilibertytv.shared.catalog.totalFor
import com.anilibertytv.shared.image.ImageUrlResolver
import com.anilibertytv.shared.model.EpisodeDto
import com.anilibertytv.shared.model.ReleaseDto
import com.anilibertytv.shared.player.PlaybackRules
import com.anilibertytv.shared.player.PlaybackRules.Segment
import com.anilibertytv.shared.player.Quality
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.random.Random

// ---------- общие размеры ----------

/** Отступы оверлея: безопасная зона + «Поля экрана» (видео при этом до краёв). */
@Composable
private fun overlayPadding(): PaddingValues {
    val os = LocalOverscanPadding.current
    return PaddingValues(horizontal = AppDimens.SafeH + os.width, vertical = AppDimens.SafeV + os.height)
}

private fun clock(ms: Long) = PlaybackRules.clock(ms / 1000)

/** Часы ТВ; в скриншот-тестах — остановленные, иначе снимки отличались бы каждую минуту. */
internal var tvClock: java.time.Clock? = null
private fun tvNow(): LocalDateTime = tvClock?.let { LocalDateTime.now(it) } ?: LocalDateTime.now()

/** Время по часам ТВ, когда серия закончится при текущей скорости: «23:41». */
private fun endClock(leftMs: Long, speed: Float): String =
    tvNow().plusSeconds((leftMs / 1000 / speed.coerceAtLeast(0.1f)).toLong())
        .format(java.time.format.DateTimeFormatter.ofPattern("H:mm"))

private val ru = Locale.forLanguageTag("ru")

/** Текущее время, обновляется в начале каждой минуты. */
@Composable
private fun rememberNow(): State<LocalDateTime> = produceState(tvNow()) {
    while (true) {
        val now = tvNow()
        value = now
        delay(((60 - now.second) * 1000L - now.nano / 1_000_000).coerceAtLeast(200))
    }
}

@Composable
private fun ClockText(modifier: Modifier = Modifier) {
    val now by rememberNow()
    Text(
        now.format(DateTimeFormatter.ofPattern("H:mm")),
        style = AppType.BodyL.copy(fontSize = 22.sp, lineHeight = 28.sp, fontWeight = FontWeight.SemiBold),
        modifier = modifier,
        maxLines = 1,
        softWrap = false,
    )
}

// ---------- кнопки ----------

/**
 * Кнопка плеера (макет 10): квадратная 48 dp для значков, круглая 56 dp для Play/Pause,
 * 40 dp высотой с подписью. В фокусе — белая. [active] = false — интерфейс прячется, фокус не принимает.
 */
@Composable
fun PlayerButton(
    onClick: () -> Unit,
    icon: ImageVector?,
    modifier: Modifier = Modifier,
    text: String? = null,
    big: Boolean = false,
    active: Boolean = true,
    description: String? = null,
    padding: Dp = 16.dp,
) {
    val size = if (big) PlayButton else IconButton
    val shape = if (big) CircleShape else RoundedCornerShape(AppDimens.RadiusButton + 2.dp)
    Button(
        interactionSource = rememberInteractions(),
        onClick = onClick,
        modifier = modifier
            .focusProperties { canFocus = active }
            .then(if (text == null) Modifier.size(size) else Modifier.height(40.dp)),
        contentPadding = if (text == null) PaddingValues(0.dp) else PaddingValues(horizontal = padding),
        scale = ButtonDefaults.scale(focusedScale = FocusScale.Button),
        shape = ButtonDefaults.shape(shape),
        colors = ButtonDefaults.colors(
            containerColor = Color(0xFF3A3A3A).copy(alpha = 0.72f),
            contentColor = AppColors.Text,
            focusedContainerColor = AppColors.Text,
            focusedContentColor = AppColors.Bg,
            pressedContainerColor = AppColors.Text,
            pressedContentColor = AppColors.Bg,
        ),
    ) {
        Row(Modifier.fillMaxHeight(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
            if (icon != null) {
                Icon(icon, contentDescription = description ?: text, modifier = Modifier.size(if (big) 26.dp else 22.dp))
            }
            if (text != null) {
                if (icon != null) Spacer(Modifier.width(10.dp))
                Text(text, style = AppType.Label, maxLines = 1, softWrap = false)
            }
        }
    }
}

private val PlayButton = 56.dp
private val IconButton = 48.dp
private val CenterGap = 12.dp
private val GroupGap = 12.dp // меньше — группы сливаются

/** Насколько плотно стоит правая группа: обычно, теснее, без значков у подписей. */
private enum class RightFit(val padding: Dp, val gap: Dp, val icons: Boolean) {
    Full(16.dp, 12.dp, true), Tight(10.dp, 8.dp, true), NoIcons(10.dp, 8.dp, false)
}

/**
 * «Пауза» всегда ровно посередине экрана, поэтому уступает место правая группа: крупный шрифт,
 * «Поля экрана» или длинная подпись («1,25×») делают её плотнее. Ширину считаем заранее, по тексту
 * подписей [labels], — раскладка собирается за один проход.
 */
@Composable
private fun rememberRightFit(labels: List<String>): RightFit {
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    // тот же стиль, что внутри кнопки: у неё основа — labelLarge
    val style = MaterialTheme.typography.labelLarge.merge(AppType.Label)
    val window = LocalWindowInfo.current.containerSize.width
    val side = AppDimens.SafeH + LocalOverscanPadding.current.width
    return remember(labels, density, style, window, side) {
        with(density) {
            val center = PlayButton / 2 + (CenterGap + IconButton) * 2
            val room = window / 2 - (side + center + GroupGap).roundToPx()
            val text = labels.sumOf { measurer.measure(it, style, softWrap = false, maxLines = 1).size.width + 1 }
            RightFit.entries.firstOrNull { f ->
                val button = f.padding * 2 + if (f.icons) 32.dp else 0.dp
                text + ((button + f.gap) * labels.size + IconButton).roundToPx() <= room
            } ?: RightFit.NoIcons
        }
    }
}

/**
 * Три группы в ряд: слева, по центру и справа. Центр стоит ровно посередине; сдвигается, только если
 * иначе группы наехали бы друг на друга ([rememberRightFit] до этого не доводит).
 */
@Composable
private fun ThreeSlotRow(left: @Composable () -> Unit, center: @Composable () -> Unit, right: @Composable () -> Unit, gap: Dp = GroupGap) {
    Layout(contents = listOf(left, center, right), modifier = Modifier.fillMaxWidth()) { (l, c, r), cons ->
        val loose = cons.copy(minWidth = 0)
        val lp = l.map { it.measure(loose) }
        val cp = c.map { it.measure(loose) }
        val rp = r.map { it.measure(loose) }
        val w = cons.maxWidth
        val h = (lp + cp + rp).maxOfOrNull { it.height } ?: 0
        val lw = lp.maxOfOrNull { it.width } ?: 0
        val cw = cp.maxOfOrNull { it.width } ?: 0
        val rw = rp.maxOfOrNull { it.width } ?: 0
        val g = gap.roundToPx()
        val ideal = (w - cw) / 2
        val cx = ideal.coerceAtMost(w - rw - g - cw).coerceAtLeast(lw + g)
        layout(w, h) {
            lp.forEach { it.place(0, (h - it.height) / 2) }
            cp.forEach { it.place(cx, (h - it.height) / 2) }
            rp.forEach { it.place(w - it.width, (h - it.height) / 2) }
        }
    }
}

// ---------- оверлей управления (макет 10) ----------

/** Второстепенный текст поверх видео: серый из темы на светлом кадре сливался с картинкой. */
private val OverVideo = Color.White.copy(alpha = 0.82f)

/**
 * Затемнение под текстом управления — по самому тексту, а не по доле экрана: под временем серии его
 * почти не было, и на белом кадре «Эпизод 3», длительность и остаток пропадали. Место берётся из
 * раскладки, поэтому с крупным текстом затемнение поднимается вместе с ним.
 */
private class Scrim {
    var origin = 0f
    /** Низ верхней строки и верх строки времени, px от верха оверлея; меньше нуля — такой строки нет. */
    var headerBottom by mutableFloatStateOf(-1f)
    var footerTop by mutableFloatStateOf(-1f)

    fun header(c: LayoutCoordinates) { headerBottom = c.positionInRoot().y - origin + c.size.height }
    fun footer(c: LayoutCoordinates) { footerTop = c.positionInRoot().y - origin }
}

private fun Modifier.scrim(s: Scrim) = onPlaced { s.origin = it.positionInRoot().y }.drawWithCache {
    val fade = 72.dp.toPx()
    fun black(a: Float) = Color.Black.copy(alpha = a)
    val headH = s.headerBottom + fade
    val head = if (s.headerBottom <= 0f) null else Brush.verticalGradient(0f to black(0.8f), s.headerBottom / headH to black(0.6f), 1f to Color.Transparent, endY = headH)
    val from = (s.footerTop - fade).coerceAtLeast(0f)
    val foot = if (s.footerTop <= 0f || size.height <= from) null else Brush.verticalGradient(
        0f to Color.Transparent, (s.footerTop - from) / (size.height - from) to black(0.6f), 1f to black(0.9f), startY = from, endY = size.height,
    )
    onDrawBehind {
        head?.let { drawRect(it, size = Size(size.width, headH)) }
        foot?.let { drawRect(it, topLeft = Offset(0f, from), size = Size(size.width, size.height - from)) }
    }
}

@Composable
fun ControlsOverlay(
    ui: PlayerUi,
    tick: State<Tick>,
    focus: PlayerFocus,
    active: Boolean,
    actions: PlayerActions,
    skipVisible: Boolean,
    onPanel: (PlayerPanel) -> Unit,
    onInput: () -> Unit,
    modifier: Modifier = Modifier,
    preview: State<ImageBitmap?> = NoPreview,
    seekFrom: State<Long?> = NoSeek,
) {
    val scrim = remember { Scrim() }
    Box(modifier.scrim(scrim)) {
        Column(Modifier.fillMaxSize().padding(overlayPadding())) {
            Row(Modifier.onPlaced(scrim::header), verticalAlignment = Alignment.Top) {
                Column(Modifier.weight(1f)) {
                    Text(ui.release?.name?.main.orEmpty(), style = AppType.H2, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Spacer(Modifier.height(4.dp))
                    Text(episodeLine(ui.episode), style = AppType.Body, color = OverVideo, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Spacer(Modifier.width(24.dp))
                ClockText()
            }
            Spacer(Modifier.weight(1f))
            SeekThumb(preview, tick)
            TimeRow(tick, ui.settings.showEndTime, ui.speed, Modifier.onPlaced(scrim::footer))
            Spacer(Modifier.height(10.dp))
            SeekBar(tick, ui.episode, focus, active, actions, onInput, skipVisible = skipVisible, stepSec = ui.settings.seekStepSec, from = seekFrom)
            Spacer(Modifier.height(18.dp))
            val up = Modifier.focusProperties { this.up = focus.seek }
            val quality = if (ui.qualities.isEmpty()) null else ui.playing?.label ?: stringResource(R.string.player_auto)
            val speed = speedLabel(ui.speed)
            val fit = rememberRightFit(remember(quality, speed) { listOfNotNull(quality, speed) })
            ThreeSlotRow(
                left = {
                    PlayerButton({ onPanel(PlayerPanel.Episodes) }, AppIcons.List, up.focusRequester(focus.episodes), text = stringResource(R.string.player_episodes), active = active)
                },
                center = {
                    // «Пауза» — середина группы: нет предыдущей или следующей серии — её место остаётся пустым,
                    // и кнопки не переезжают от серии к серии
                    Row(horizontalArrangement = Arrangement.spacedBy(CenterGap), verticalAlignment = Alignment.CenterVertically) {
                        if (ui.previous == null && ui.next != null) Spacer(Modifier.width(IconButton))
                        if (ui.previous != null) PlayerButton(actions::playPrevious, AppIcons.Prev, up, active = active, description = stringResource(R.string.player_prev))
                        PlayerButton({ actions.seekBy(-ui.settings.seekStepSec) }, AppIcons.Rewind, up, active = active, description = stringResource(R.string.player_rewind))
                        val playing by remember { androidx.compose.runtime.derivedStateOf { tick.value.isPlaying } }
                        PlayerButton(
                            actions::togglePlay, if (playing) AppIcons.Pause else AppIcons.Play,
                            up.focusRequester(focus.play), big = true, active = active,
                            description = stringResource(if (playing) R.string.player_pause else R.string.player_play),
                        )
                        PlayerButton({ actions.seekBy(ui.settings.seekStepSec) }, AppIcons.Forward, up, active = active, description = stringResource(R.string.player_forward))
                        if (ui.next != null) PlayerButton(actions::playNext, AppIcons.Next, up, active = active, description = stringResource(R.string.player_next))
                        if (ui.next == null && ui.previous != null) Spacer(Modifier.width(IconButton))
                    }
                },
                right = {
                    Row(horizontalArrangement = Arrangement.spacedBy(fit.gap), verticalAlignment = Alignment.CenterVertically) {
                        if (quality != null) {
                            PlayerButton({ onPanel(PlayerPanel.Quality) }, AppIcons.Quality.takeIf { fit.icons }, up.focusRequester(focus.quality), text = quality, active = active, padding = fit.padding)
                        }
                        PlayerButton({ onPanel(PlayerPanel.Speed) }, AppIcons.Gauge.takeIf { fit.icons }, up.focusRequester(focus.speed), text = speed, active = active, padding = fit.padding)
                        PlayerButton({ onPanel(PlayerPanel.Frame) }, AppIcons.Frame, up.focusRequester(focus.frame), active = active, description = stringResource(R.string.player_frame))
                    }
                },
            )
        }
    }
}

fun speedLabel(v: Float): String =
    (if (v % 1f == 0f) v.toInt().toString() else v.toString().replace('.', ',')) + "×"

/** «1:18 / 25:42» слева и «−24:24» справа; с «Показывать время окончания» — «−24:24 · до 23:41». */
@Composable
private fun TimeRow(tick: State<Tick>, endTime: Boolean = false, speed: Float = 1f, modifier: Modifier = Modifier) {
    val t = tick.value
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
        Text(
            buildAnnotatedString {
                append(clock(t.shownMs))
                if (t.durationMs > 0) withStyle(SpanStyle(color = OverVideo, fontWeight = FontWeight.Normal)) { append(" / " + clock(t.durationMs)) }
            },
            style = AppType.BodyStrong.copy(fontSize = 17.sp),
            maxLines = 1,
            softWrap = false,
        )
        if (t.targetMs != null) {
            Spacer(Modifier.width(14.dp))
            Text(stringResource(R.string.player_seek_commit), style = AppType.Caption, color = OverVideo, maxLines = 1, softWrap = false)
        }
        Spacer(Modifier.weight(1f))
        if (t.durationMs > 0) {
            val left = (t.durationMs - t.shownMs).coerceAtLeast(0)
            val text = "−" + clock(left) + if (endTime) " · " + stringResource(R.string.player_ends_at, endClock(left, speed)) else ""
            Text(text, style = AppType.BodyStrong.copy(fontSize = 17.sp), color = OverVideo, maxLines = 1, softWrap = false)
        }
    }
}

/**
 * Полоса прогресса: буфер, просмотренное (brand), засечки OP/ED (2 dp, rgba(0,0,0,.35), §5.1).
 * В фокусе ←/→ двигают отметку без перехода (скраббинг), OK переходит.
 * Рисуется в фазе рисования: 4 обновления в секунду не перестраивают раскладку.
 */
@Composable
private fun SeekBar(
    tick: State<Tick>,
    ep: EpisodeDto?,
    focus: PlayerFocus,
    active: Boolean,
    actions: PlayerActions,
    onInput: () -> Unit,
    skipVisible: Boolean,
    stepSec: Int = 10,
    from: State<Long?> = NoSeek,
) {
    var focused by remember { mutableStateOf(false) }
    val grow by animateFloatAsState(if (focused) 1f else 0f, tween(150), label = "seek")
    val name = stringResource(R.string.cd_seek_bar)
    Box(
        Modifier
            .fillMaxWidth()
            .height(24.dp)
            .semantics { contentDescription = name }
            .focusRequester(focus.seek)
            .focusProperties {
                canFocus = active
                down = focus.play
                up = if (skipVisible) focus.skip else FocusRequester.Cancel
                left = FocusRequester.Cancel
                right = FocusRequester.Cancel
            }
            .onFocusChanged {
                focused = it.isFocused
                if (!it.isFocused) actions.cancelScrub()
            }
            .onKeyEvent { e ->
                if (e.type != KeyEventType.KeyDown) return@onKeyEvent false
                onInput()
                when (e.key) {
                    Key.DirectionLeft, Key.DirectionRight -> {
                        val step = PlaybackRules.seekStepSec(e.nativeKeyEvent.repeatCount, stepSec)
                        actions.scrubBy(if (e.key == Key.DirectionLeft) -step else step)
                        true
                    }
                    Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> {
                        // OK придержали: повторы не снимают и не ставят паузу раз за разом
                        if (e.nativeKeyEvent.repeatCount == 0) { if (tick.value.targetMs != null) actions.commitSeek() else actions.togglePlay() }
                        true
                    }
                    else -> false
                }
            }
            .focusable()
            .drawBehind {
                val t = tick.value
                val dur = t.durationMs.toFloat().coerceAtLeast(1f)
                val h = (4.dp + 2.dp * grow).toPx()
                val y = size.height / 2
                fun x(ms: Long) = (ms / dur).coerceIn(0f, 1f) * size.width
                drawTrack(y, h, ::x, shown = t.shownMs, from = t.seekStart(from.value), buffered = t.bufferedMs, cached = t.cachedMs)
                drawSegmentMarks(ep, t.durationMs, y, h, ::x)
                if (grow > 0f || t.targetMs != null) {
                    val rad = 8.dp.toPx() * maxOf(grow, if (t.targetMs != null) 1f else 0f)
                    drawCircle(Color.White, rad, Offset(x(t.shownMs), y))
                }
            },
    )
}

/**
 * Полоса прогресса: одна дорожка со скруглёнными внешними краями. Участки внутри — просмотрено,
 * перемотка, буфер плеера, скачанное заранее (§5.5 п.6), остаток — идут друг за другом без
 * наложения: раньше каждый рисовался своей скруглённой полосой от нуля, полупрозрачные слои
 * просвечивали друг через друга, а на стыке красной и белой были видны скругления.
 */
private fun DrawScope.drawTrack(y: Float, h: Float, x: (Long) -> Float, shown: Long, from: Long?, buffered: Long, cached: Long) {
    val top = y - h / 2
    val clip = Path().apply { addRoundRect(RoundRect(0f, top, size.width, top + h, CornerRadius(h / 2))) }
    clipPath(clip) {
        var end = 0f
        fun seg(to: Float, color: Color) {
            if (to > end) {
                drawRect(color, Offset(end, top), Size(to - end, h))
                end = to
            }
        }
        // красное — до ближнего из двух мест, белое — весь путь перемотки, вперёд и назад одинаково:
        // дальний от кружка край белого и есть место, с которого начали
        seg(x(minOf(from ?: shown, shown)), AppColors.Brand)
        if (from != null) seg(x(maxOf(from, shown)), Color.White)
        seg(x(buffered), Color.White.copy(alpha = 0.45f))
        seg(x(cached), Color.White.copy(alpha = 0.35f))
        seg(size.width, Color.White.copy(alpha = 0.25f))
    }
}

/** Перемотка со скрытым интерфейсом: только время и полоса внизу. */
@Composable
fun SeekOnlyOverlay(ui: PlayerUi, tick: State<Tick>, modifier: Modifier = Modifier, preview: State<ImageBitmap?> = NoPreview, from: State<Long?> = NoSeek) {
    val scrim = remember { Scrim() }
    Box(modifier.scrim(scrim)) {
        Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(overlayPadding()).padding(bottom = 58.dp)) {
            SeekThumb(preview, tick)
            TimeRow(tick, ui.settings.showEndTime, ui.speed, Modifier.onPlaced(scrim::footer))
            Spacer(Modifier.height(10.dp))
            Box(
                Modifier.fillMaxWidth().height(24.dp).drawBehind {
                    val t = tick.value
                    val dur = t.durationMs.toFloat().coerceAtLeast(1f)
                    val h = 6.dp.toPx()
                    val y = size.height / 2
                    fun x(ms: Long) = (ms / dur).coerceIn(0f, 1f) * size.width
                    drawTrack(y, h, ::x, shown = t.shownMs, from = t.seekStart(from.value), buffered = t.bufferedMs, cached = t.cachedMs)
                    drawSegmentMarks(ui.episode, t.durationMs, y, h, ::x)
                    drawCircle(Color.White, 8.dp.toPx(), Offset(x(t.shownMs), y))
                },
            )
        }
    }
}

/** Перемотки нет: на полосе нечего отмечать. */
object NoSeek : State<Long?> {
    override val value: Long? get() = null
}

/** Откуда начали перемотку; пока место не запомнено (первый кадр) — текущее. Не мотают — null. */
private fun Tick.seekStart(from: Long?): Long? = from ?: positionMs.takeIf { targetMs != null }

/** Кадра при перемотке нет (выключено или ещё не готов). */
object NoPreview : State<ImageBitmap?> {
    override val value: ImageBitmap? get() = null
}

/**
 * Кадр над полосой при перемотке (§14.1 п.8): 240×135 dp, по центру над отметкой, не выходит
 * за края полосы. Места в колонке не занимает — висит над строкой времени. Положение считается
 * в фазе раскладки: отметка двигается без перестройки экрана.
 */
@Composable
private fun SeekThumb(preview: State<ImageBitmap?>, tick: State<Tick>) {
    val frame = preview.value
    val show = frame != null && tick.value.targetMs != null
    Layout(
        content = {
            if (show && frame != null) {
                Image(
                    frame,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(SEEK_THUMB_W, SEEK_THUMB_W * 9 / 16)
                        .clip(RoundedCornerShape(8.dp))
                        .border(2.dp, Color.White.copy(alpha = 0.85f), RoundedCornerShape(8.dp)),
                )
            }
        },
        modifier = Modifier.fillMaxWidth().height(0.dp),
    ) { measurables, c ->
        val w = c.maxWidth
        val p = measurables.firstOrNull()?.measure(c.copy(minWidth = 0, minHeight = 0, maxHeight = androidx.compose.ui.unit.Constraints.Infinity))
        layout(w, 0) {
            if (p != null) {
                val t = tick.value
                val dur = t.durationMs.toFloat().coerceAtLeast(1f)
                val cx = ((t.shownMs / dur).coerceIn(0f, 1f) * w).toInt()
                val x = (cx - p.width / 2).coerceIn(0, (w - p.width).coerceAtLeast(0))
                p.place(x, -p.height - 14.dp.roundToPx())
            }
        }
    }
}

private val SEEK_THUMB_W = 240.dp

/** Кольцо буферизации по центру. */
@Composable
fun BufferingRing(modifier: Modifier = Modifier) {
    val spin = rememberInfiniteTransition(label = "buffer")
    val angle by spin.animateFloat(0f, 360f, infiniteRepeatable(tween(900, easing = LinearEasing), RepeatMode.Restart), label = "angle")
    Canvas(modifier.size(48.dp).graphicsLayer { rotationZ = angle }) {
        val w = 4.dp.toPx()
        drawArc(Color.White.copy(alpha = 0.2f), 0f, 360f, false, style = Stroke(w))
        drawArc(Color.White, 0f, 90f, false, style = Stroke(w, cap = StrokeCap.Round))
    }
}

// ---------- «Пропустить опенинг» ----------

/**
 * Засечки опенинга и эндинга на полосе — и на полной, и на одиночной (при перемотке без меню).
 * Засечка только между частями: в самом начале и в конце эпизода (эндинг до финала) её нет.
 * Полоса перерисовывается на каждом тике позиции — без временных списков.
 */
private fun DrawScope.drawSegmentMarks(ep: EpisodeDto?, durationMs: Long, y: Float, h: Float, x: (Long) -> Float) {
    if (durationMs <= 0 || ep == null) return
    val notch = 2.dp.toPx()
    fun mark(sec: Int?) {
        if (sec != null && sec * 1000L in 1_000L..(durationMs - 1_000L)) {
            drawRect(Color.Black.copy(alpha = 0.35f), Offset(x(sec * 1000L) - notch / 2, y - h / 2), Size(notch, h))
        }
    }
    ep.opening?.takeIf { it.isValid }?.let { mark(it.start); mark(it.stop) }
    ep.ending?.takeIf { it.isValid }?.let { mark(it.start); mark(it.stop) }
}

/** Сколько кадров кнопка «Пропустить» ждёт фокуса, оставаясь невидимой. */
private const val FOCUS_WAIT_FRAMES = 12

@Composable
fun SkipButton(
    segment: Segment,
    mode: SkipMode,
    lifted: Boolean,
    focus: PlayerFocus,
    onSkip: () -> Unit,
    onHiddenKey: (KeyEvent) -> Boolean,
    modifier: Modifier = Modifier,
    /** Поднять над одиночной полосой перемотки (без меню): кнопка ложилась поверх неё. */
    raised: Boolean = lifted,
    /** Какая часть отсчёта прошла, 0…1: полоска по низу кнопки (§2.2). null — сама не исчезает. */
    passed: (() -> Float)? = null,
    /** false — кнопка гаснет вместе с меню и фокус уже не принимает. */
    active: Boolean = true,
) {
    var left by remember(segment) { mutableIntStateOf(5) }
    if (mode == SkipMode.Countdown) {
        LaunchedEffect(segment) {
            while (left > 0) { delay(1_000); left-- }
            onSkip()
        }
    }
    val lift by animateFloatAsState(if (lifted || raised) 1f else 0f, tween(200), label = "lift")
    val interactions = rememberInteractions()
    val focused by interactions.collectIsFocusedAsState()
    // кнопка появилась сама — фокус приходит к ней через кадр-другой, и всё это время она была чёрной, а потом
    // становилась белой: мигала. Ждём фокуса и показываем сразу белой; не пришёл — показываем как есть
    var arrived by remember(segment) { mutableStateOf(lifted) }
    LaunchedEffect(segment) {
        repeat(FOCUS_WAIT_FRAMES) { if (!focused && !arrived) withFrameNanos { } }
        arrived = true
    }
    // не внутри graphicsLayer: слой узнал бы о фокусе на кадр раньше, чем кнопка сменит цвет
    val visible = arrived || focused || lifted
    val name = stringResource(if (segment == Segment.Opening) R.string.player_opening else R.string.player_ending)
    Box(
        modifier
            .padding(overlayPadding())
            .padding(bottom = 36.dp)
            .graphicsLayer {
                // по целым пикселям и в движении
                translationY = -(112.dp.toPx() * lift).roundToInt().toFloat()
                alpha = if (visible) 1f else 0f
            },
    ) {
        val pressed by interactions.collectIsPressedAsState()
        // кнопку увеличиваем сами, а не масштабом слоя: при масштабе края и стык с полоской попадали между
        // пикселями, и видеочип приставки оставлял там тёмную черту — то снизу, то сверху
        val grown by animateFloatAsState(if (focused && !pressed) 1f else 0f, tween(Motion.Short, easing = Motion.Standard), label = "grown")
        Button(
            interactionSource = interactions,
            onClick = onSkip,
            modifier = Modifier
                .skipPlate(if (focused || pressed) AppColors.Text else Color(0xFF202020), { grown }, passed)
                .heightIn(min = 52.dp)
                .focusRequester(focus.skip)
                .focusProperties {
                    canFocus = active
                    down = if (lifted) focus.seek else FocusRequester.Default
                }
                .onKeyEvent(onHiddenKey),
            contentPadding = PaddingValues(0.dp),
            // размер и фон — в skipPlate
            scale = ButtonDefaults.scale(focusedScale = 1f),
            shape = ButtonDefaults.shape(RoundedCornerShape(12.dp)),
            colors = ButtonDefaults.colors(
                containerColor = Color.Transparent,
                contentColor = AppColors.Text,
                focusedContainerColor = Color.Transparent,
                focusedContentColor = AppColors.Bg,
                pressedContainerColor = Color.Transparent,
                pressedContentColor = AppColors.Bg,
            ),
        ) {
            // строка во всю высоту кнопки: иначе содержимое стояло выше середины
            Row(
                Modifier.heightIn(min = 52.dp)
                    .graphicsLayer { val s = 1f + (FocusScale.Button - 1f) * grown; scaleX = s; scaleY = s }
                    .padding(horizontal = 26.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(AppIcons.Skip, contentDescription = null, modifier = Modifier.size(22.dp))
                Spacer(Modifier.width(14.dp))
                val text = if (mode == SkipMode.Countdown && left > 0) stringResource(R.string.player_skip_countdown, name, left) else stringResource(R.string.player_skip, name)
                Text(text, style = AppType.BodyL.copy(fontWeight = FontWeight.SemiBold), maxLines = 1, softWrap = false)
            }
        }
    }
}

/**
 * Фон кнопки «Пропустить» и полоска отсчёта по её низу: выезжает от левого края и доходит до правого — тогда
 * кнопка исчезает сама, и опенинг идёт дальше. Доли [grown] и [passed] читаются при рисовании, без пересборки экрана.
 *
 * Чужих черт быть не должно ни сверху, ни снизу, ни над полоской (просьбы с приставки), поэтому:
 * - все границы — на целых пикселях, и пока кнопка растёт в фокусе, тоже;
 * - прямые края закрашивает прямоугольник без сглаживания, скругление — только в углах;
 * - фон непрозрачный и заходит под полоску на пиксель: между ними нет щели. Дальше под неё он не идёт —
 *   иначе в скруглённом углу из-под красного проступал бы белый.
 */
private fun Modifier.skipPlate(color: Color, grown: () -> Float, passed: (() -> Float)?) = drawBehind {
    val more = (FocusScale.Button - 1f) / 2 * grown()
    val dx = (size.width * more).roundToInt().toFloat()
    val dy = (size.height * more).roundToInt().toFloat()
    val w = size.width + dx * 2
    val h = size.height + dy * 2
    translate(-dx, -dy) {
        if (passed == null) { plate(color, w, h); return@translate }
        val top = h - 4.dp.toPx().roundToInt()
        val end = (w * passed().coerceIn(0f, 1f)).roundToInt().toFloat()
        if (end <= 0f) { plate(color, w, h); return@translate }
        // запас за краем кнопки: граница областей не проходит по самому краю
        val out = 4.dp.toPx().roundToInt().toFloat()
        val full = end >= w
        clipRect(-out, top + 1f, if (full) w + out else end - 1f, h + out, ClipOp.Difference) { plate(color, w, h) }
        clipRect(-out, top, if (full) w + out else end, h + out) { plate(AppColors.Brand, w, h) }
    }
}

private fun DrawScope.plate(color: Color, w: Float, h: Float) {
    val r = 12.dp.toPx().roundToInt().toFloat()
    drawRoundRect(color, size = Size(w, h), cornerRadius = CornerRadius(r))
    drawRect(color, Offset(r, 0f), Size(w - r * 2, h))
}

// ---------- «Следующий эпизод» (макет 12, справа) ----------

/** Сколько полоса отсчёта стоит полной перед переходом. С запасом на то, что место в серии известно с точностью до 250 мс. */
private const val NEXT_FULL_LINE_MS = 300L
const val NEXT_LINE_TAG = "next-line"

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun NextEpisodeCard(
    release: ReleaseDto?,
    next: EpisodeDto,
    countdown: Boolean,
    running: Boolean,
    lifted: Boolean,
    focus: PlayerFocus,
    onPlay: () -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier,
    total: Int = PlaybackRules.NEXT_COUNTDOWN_SEC,
    /** Следующая серия уже на диске (§5.5 п.6). */
    ready: Boolean = false,
    speed: Float = 1f,
    /** Сколько осталось играть самой серии, мс реального времени. */
    videoLeftMs: () -> Long = { Long.MAX_VALUE },
) {
    // один отсчёт на цифру, полосу и переход: раньше полоса шла вслед за цифрой, на секунду позже, и следующая
    // серия включалась, когда полоса прошла 9/10 (жалоба с приставки)
    val passed = remember(next.id) { Animatable(0f) }
    var lengthMs by remember(next.id) { mutableFloatStateOf(total * 1_000f) }
    if (countdown) {
        LaunchedEffect(next.id, running, speed) {
            if (!running) return@LaunchedEffect
            val rest = 1f - passed.value
            if (rest > 0f) {
                // серия кончится раньше отсчёта (короткие титры, перемотали) — полоса успевает дойти вместе с ней
                val ms = minOf(lengthMs * rest, videoLeftMs().coerceAtLeast(0).toFloat())
                lengthMs = ms / rest
                // отсчёт идёт в реальном времени при любом режиме «Анимации» (§3.5 п.10)
                withContext(RealTimeMotion) { passed.animateTo(1f, tween((ms - NEXT_FULL_LINE_MS).toInt().coerceAtLeast(0), easing = LinearEasing)) }
            }
            // полную полосу успевают увидеть
            delay(NEXT_FULL_LINE_MS)
            onPlay()
        }
    }
    val left by remember(next.id) { derivedStateOf { ceil((1f - passed.value) * lengthMs / 1_000f - 0.01f).toInt() } }
    val lift by animateFloatAsState(if (lifted) 1f else 0f, tween(200), label = "lift")
    val density = LocalDensity.current
    val shape = RoundedCornerShape(AppDimens.RadiusPanel)
    Column(
        modifier
            .padding(overlayPadding())
            .graphicsLayer { translationY = -with(density) { 132.dp.toPx() } * lift }
            .width(360.dp)
            .clip(shape)
            .background(AppColors.Surface.copy(alpha = 0.96f))
            .border(1.dp, AppColors.Border, shape),
    ) {
        Box(Modifier.fillMaxWidth().height(150.dp).background(AppColors.Card)) {
            EpisodeStill(
                ImageUrlResolver.resolve(next.preview?.best()), ImageUrlResolver.resolve(release?.poster?.best()), next.number,
                Modifier.fillMaxSize(), numberSize = 48.sp,
            )
            val chip = if (countdown && left > 0) stringResource(R.string.player_next_in, left) else stringResource(R.string.player_next_chip)
            Text(
                chip,
                style = AppType.BodyStrong,
                maxLines = 1,
                softWrap = false,
                modifier = Modifier.padding(12.dp).clip(RoundedCornerShape(8.dp)).background(Color.Black.copy(alpha = 0.72f)).padding(horizontal = 10.dp, vertical = 5.dp),
            )
            if (countdown) {
                ProgressLine({ passed.value }, Modifier.align(Alignment.BottomCenter).testTag(NEXT_LINE_TAG))
            }
        }
        Column(Modifier.padding(16.dp)) {
            Text(
                if (ready) stringResource(R.string.episode_n, next.number) + " · " + stringResource(R.string.player_next_ready)
                else stringResource(R.string.episode_n, next.number),
                style = AppType.Caption, color = if (ready) AppColors.Success else AppColors.Muted, maxLines = if (ready) 2 else 1, overflow = TextOverflow.Ellipsis,
            )
            next.name?.takeIf { it.isNotBlank() }?.let {
                Spacer(Modifier.height(2.dp))
                Text(it, style = AppType.BodyL.copy(fontWeight = FontWeight.SemiBold), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Spacer(Modifier.height(14.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                AppButton(stringResource(R.string.player_watch_now), onPlay, Modifier.focusRequester(focus.next), icon = AppIcons.Play, primary = true)
                AppButton(stringResource(R.string.action_cancel), onCancel)
            }
        }
    }
}

// ---------- «Продолжить просмотр?» (макет 12, слева) ----------

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ResumeDialog(ui: PlayerUi, positionSec: Int, focus: PlayerFocus, onAnswer: (Boolean) -> Unit, modifier: Modifier = Modifier) {
    val ep = ui.episode
    val duration = ui.timecodes[ep?.id]?.durationSec?.takeIf { it > 0 } ?: ep?.duration ?: 0
    val shape = RoundedCornerShape(AppDimens.RadiusPanel)
    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.35f)))
    Column(
        modifier
            .padding(overlayPadding())
            .widthIn(max = 480.dp)
            .clip(shape)
            .background(AppColors.Surface.copy(alpha = 0.96f))
            .border(1.dp, AppColors.Border, shape)
            .padding(28.dp),
    ) {
        Text(stringResource(R.string.player_resume_title), style = AppType.H2)
        Spacer(Modifier.height(6.dp))
        Text(episodeLine(ep), style = AppType.Body, color = AppColors.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.height(20.dp))
        if (duration > 0) {
            Box(Modifier.fillMaxWidth().height(6.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.2f))) {
                Box(Modifier.fillMaxWidth((positionSec.toFloat() / duration).coerceIn(0f, 1f)).height(6.dp).clip(CircleShape).background(AppColors.Brand))
            }
            Spacer(Modifier.height(8.dp))
            Text(
                stringResource(R.string.player_resume_stopped, PlaybackRules.clock(positionSec.toLong()), PlaybackRules.clock(duration.toLong())),
                style = AppType.Caption, color = AppColors.Muted, maxLines = 1,
            )
            Spacer(Modifier.height(22.dp))
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            AppButton(stringResource(R.string.player_resume_from, PlaybackRules.clock(positionSec.toLong())), { onAnswer(false) }, Modifier.focusRequester(focus.resume), icon = AppIcons.Play)
            AppButton(stringResource(R.string.player_from_start), { onAnswer(true) }, icon = AppIcons.Refresh)
        }
    }
}

// ---------- боковые панели (макет 11) ----------

private val Arrows = setOf(FocusDirection.Left, FocusDirection.Right, FocusDirection.Up, FocusDirection.Down)

@Composable
private fun SidePanel(width: Dp, active: Boolean, shown: () -> Float, modifier: Modifier, content: @Composable () -> Unit) {
    Box(
        modifier
            .fillMaxHeight()
            .width(width + LocalOverscanPadding.current.width)
            .graphicsLayer {
                translationX = (1f - shown()) * size.width
                alpha = shown()
            }
            .background(AppColors.Surface)
            // из открытой панели стрелки не уводят: пока она выезжала, ← ставила фокус на видео под ней, и
            // список больше не отвечал на пульт
            .focusProperties { onExit = { if (active && requestedFocusDirection in Arrows) cancelFocusChange() } }
            .focusGroup()
            .padding(end = LocalOverscanPadding.current.width),
    ) { content() }
}

@Composable
private fun PanelRow(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onLongClick: (() -> Unit)? = null,
    content: @Composable (focused: Boolean) -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    Surface(
        interactionSource = rememberInteractions(),
        onClick = onClick,
        onLongClick = onLongClick,
        modifier = modifier.fillMaxWidth().onFocusChanged { focused = it.isFocused || it.hasFocus },
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(12.dp)),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1f),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = Color.Transparent,
            contentColor = AppColors.Text,
            focusedContainerColor = AppColors.Text,
            focusedContentColor = AppColors.Bg,
            pressedContainerColor = AppColors.Text,
            pressedContentColor = AppColors.Bg,
        ),
    ) { content(focused) }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun EpisodesPanel(
    ui: PlayerUi,
    active: Boolean,
    shown: () -> Float,
    onPick: (EpisodeDto) -> Unit,
    onOpenRelease: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val res = LocalResources.current
    val eps = ui.episodes
    val current = eps.indexOfFirst { it.id == ui.episode?.id }.coerceAtLeast(0)
    val list = rememberLazyListState(initialFirstVisibleItemIndex = (current - 2).coerceAtLeast(0))
    val currentFocus = remember { FocusRequester() }
    LaunchedEffect(active) {
        if (active) {
            kotlinx.coroutines.yield()
            runCatching { currentFocus.requestFocus() }
        }
    }
    val total = totalFor(eps.size, ui.release?.episodesTotal) ?: eps.size
    var menuFor by remember { mutableStateOf<EpisodeDto?>(null) }
    val canDownload = LocalDownloads.current != null
    menuFor?.let { ep ->
        ui.release?.let { r -> PlayerEpisodeMenu(r, ep, onPlay = { onPick(ep) }, onClose = { menuFor = null }) }
    }
    SidePanel(420.dp, active, shown, modifier) {
        Column(Modifier.fillMaxSize().padding(top = AppDimens.SafeV + 16.dp)) {
            Row(Modifier.padding(horizontal = 24.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.player_episodes), style = AppType.H1, maxLines = 1)
                    Spacer(Modifier.height(4.dp))
                    val count = stringResource(R.string.fmt_of, (current + 1).toString(), total.toString())
                    Text(
                        listOfNotNull(ui.release?.name?.main, count).joinToString(" · "),
                        style = AppType.Body, color = AppColors.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                    ui.release?.let { downloadHint(it) }?.let {
                        Text(it.replaceFirstChar(Char::uppercaseChar), style = AppType.Caption, color = AppColors.Faint, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                Spacer(Modifier.width(12.dp))
                AppButton(stringResource(R.string.action_about_release), onOpenRelease, Modifier.focusProperties { canFocus = active })
            }
            Spacer(Modifier.height(16.dp))
            LazyColumn(
                state = list,
                contentPadding = PaddingValues(start = 14.dp, end = 14.dp, bottom = AppDimens.SafeV + 16.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.weight(1f),
            ) {
                itemsIndexed(eps, key = { _, e -> e.id }, contentType = { _, _ -> "episode" }) { i, ep ->
                    val tc = ui.timecodes[ep.id]
                    val isCurrent = i == current
                    val download = downloadOf(ep.id)
                    PanelRow(
                        onClick = { onPick(ep) },
                        onLongClick = if (canDownload) ({ menuFor = ep }) else null,
                        modifier = Modifier
                            .focusProperties { canFocus = active && ep.hasHls }
                            .then(if (isCurrent) Modifier.focusRequester(currentFocus) else Modifier),
                    ) { focused ->
                        Row(Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(88.dp, 50.dp).clip(RoundedCornerShape(8.dp)).background(AppColors.Card)) {
                                val watched = tc?.watched == true || (tc != null && PlaybackRules.isWatched(tc.positionSec, tc.durationSec, ep.ending))
                                // у серии нет кадра — кусок постера с номером, как в карточках релиза (раньше — пустые
                                // прямоугольники, жалоба с приставки); у просмотренной на месте номера ✓
                                EpisodeStill(
                                    ImageUrlResolver.resolve(ep.preview?.best()), ImageUrlResolver.resolve(ui.release?.poster?.best()), ep.number,
                                    Modifier.fillMaxSize(), numberSize = 20.sp, showNumber = !watched,
                                )
                                if (watched) {
                                    Box(Modifier.align(Alignment.Center).size(26.dp).clip(CircleShape).background(AppColors.Success), contentAlignment = Alignment.Center) {
                                        Icon(AppIcons.Check, contentDescription = stringResource(R.string.cd_watched), tint = Color.White, modifier = Modifier.size(16.dp))
                                    }
                                }
                                val p = if (watched) 1f else tc?.let { if (it.durationSec > 0) it.positionSec.toFloat() / it.durationSec else 0f }
                                if (p != null && p > 0f) ProgressLine(p, Modifier.align(Alignment.BottomCenter))
                            }
                            Spacer(Modifier.width(14.dp))
                            Column(Modifier.weight(1f)) {
                                val meta = listOfNotNull(stringResource(R.string.episode_n, ep.number), ep.duration?.takeIf { it > 0 }?.let { Format.minutes(res, it) }, download?.let { downloadText(it) }).joinToString(" · ")
                                Text(
                                    if (isCurrent) stringResource(R.string.player_now, meta) else meta,
                                    style = if (isCurrent) AppType.Caption.copy(fontWeight = FontWeight.SemiBold) else AppType.Caption,
                                    color = when {
                                        isCurrent -> if (focused) AppColors.BrandSolid else AppColors.BrandSoft
                                        focused -> AppColors.Bg.copy(alpha = 0.7f)
                                        else -> AppColors.Muted
                                    },
                                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                                )
                                val name = ep.name?.takeIf { it.isNotBlank() } ?: if (ep.hasHls) stringResource(R.string.episode_n, ep.number) else stringResource(R.string.player_external_only)
                                Text(name, style = AppType.BodyL.copy(fontWeight = FontWeight.SemiBold), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
                if (total > eps.size) {
                    item(key = "upcoming", contentType = "upcoming") { UpcomingRow(eps.size + 1) }
                }
            }
        }
    }
}

/** «Эпизод 6 · Ещё не вышел» — заглушка с часами, как на сайте. */
@Composable
private fun UpcomingRow(number: Int) {
    Row(Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier.size(88.dp, 50.dp).drawBehind {
                drawRoundRect(
                    Color.White.copy(alpha = 0.25f),
                    cornerRadius = CornerRadius(8.dp.toPx()),
                    style = Stroke(1.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 6f))),
                )
            },
            contentAlignment = Alignment.Center,
        ) {
            Icon(AppIcons.Clock, contentDescription = null, tint = AppColors.Faint, modifier = Modifier.size(22.dp))
        }
        Spacer(Modifier.width(14.dp))
        Column {
            Text(stringResource(R.string.episode_n, number), style = AppType.Caption, color = AppColors.Faint, maxLines = 1)
            Text(stringResource(R.string.player_not_released), style = AppType.BodyL.copy(fontWeight = FontWeight.SemiBold), color = AppColors.Faint, maxLines = 1)
        }
    }
}

sealed interface Choice {
    data class Q(val q: Quality?) : Choice
    data class S(val v: Float) : Choice
    data class F(val f: FrameMode) : Choice
}

/** Качество, скорость или формат кадра: список с галочкой у текущего. */
@Composable
fun ChoicePanel(
    kind: PlayerPanel,
    ui: PlayerUi,
    active: Boolean,
    shown: () -> Float,
    onPick: (Choice) -> Unit,
    modifier: Modifier = Modifier,
    /** Сети нет: качества, которых нет на приставке, не включатся. */
    offline: Boolean = LocalContext.current.let { c -> remember(active, kind) { kind == PlayerPanel.Quality && !isOnline(c) } },
) {
    /** [note] — вторая строка, [saved] — качество уже на приставке, [dim] — сейчас не включится. */
    data class Item(val label: String, val choice: Choice, val selected: Boolean, val note: String? = null, val saved: Boolean = false, val dim: Boolean = false)

    val res = LocalResources.current
    val (title, items) = when (kind) {
        PlayerPanel.Quality -> res.getString(R.string.player_quality) to buildList {
            val playing = ui.playing?.label
            val auto = if (ui.quality == null && playing != null) res.getString(R.string.player_auto_with, playing) else res.getString(R.string.player_auto)
            add(Item(auto, Choice.Q(null), ui.quality == null))
            ui.qualities.forEach { q ->
                val saved = q == ui.onDisk
                val dim = offline && !saved && q != ui.playing
                val note = if (saved) R.string.download_done else if (dim) R.string.player_quality_needs_net else null
                add(Item(q.label, Choice.Q(q), ui.quality == q, note?.let(res::getString), saved, dim))
            }
        }
        PlayerPanel.Speed -> res.getString(R.string.player_speed) to Speeds.map { v ->
            Item(if (v == 1f) res.getString(R.string.player_speed_normal, speedLabel(v)) else speedLabel(v), Choice.S(v), ui.speed == v)
        }
        else -> res.getString(R.string.player_frame) to FrameMode.entries.map { Item(res.getString(it.label), Choice.F(it), ui.frame == it) }
    }
    val selectedFocus = remember { FocusRequester() }
    LaunchedEffect(active) {
        if (active) {
            kotlinx.coroutines.yield()
            runCatching { selectedFocus.requestFocus() }
        }
    }
    SidePanel(340.dp, active, shown, modifier) {
        Column(Modifier.fillMaxSize().padding(top = AppDimens.SafeV + 16.dp, start = 14.dp, end = 14.dp)) {
            Text(title, style = AppType.H2, modifier = Modifier.padding(horizontal = 10.dp), maxLines = 1)
            if (kind == PlayerPanel.Speed) {
                Text(stringResource(R.string.player_quality_note), style = AppType.Caption, color = AppColors.Muted, modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp))
            }
            Spacer(Modifier.height(14.dp))
            items.forEach { item ->
                PanelRow(
                    onClick = { onPick(item.choice) },
                    modifier = Modifier
                        .focusProperties { canFocus = active }
                        .then(if (item.selected) Modifier.focusRequester(selectedFocus) else Modifier),
                ) { focused ->
                    Row(Modifier.padding(horizontal = 14.dp, vertical = 12.dp).alpha(if (item.dim && !focused) 0.5f else 1f), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(item.label, style = AppType.BodyL, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            if (item.note != null) Row(verticalAlignment = Alignment.CenterVertically) {
                                if (item.saved) {
                                    Icon(AppIcons.Download, contentDescription = null, tint = AppColors.Success, modifier = Modifier.size(14.dp))
                                    Spacer(Modifier.width(6.dp))
                                }
                                Text(item.note, style = AppType.Caption, color = LocalContentColor.current.copy(alpha = 0.7f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                        if (item.selected) Icon(AppIcons.Check, contentDescription = stringResource(R.string.cd_selected), modifier = Modifier.size(20.dp))
                    }
                }
                Spacer(Modifier.height(4.dp))
            }
        }
    }
}

// ---------- ошибки и конец сезона ----------

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ProblemScreen(ui: PlayerUi, problem: Problem, focus: PlayerFocus, actions: PlayerActions, onBack: () -> Unit) {
    // сеть вернулась или ожил сайт — серия продолжается сама, с того же места
    val siteDown = problem != Problem.ExternalOnly && com.anilibertytv.box.feature.common.retryAndTellSiteDown((problem as? Problem.Load)?.message, actions::retry)
    val (title, text) = when (problem) {
        is Problem.Load -> stringResource(R.string.player_load_title) to stringResource(if (siteDown) R.string.site_down_text else R.string.player_load_text)
        is Problem.Playback ->
            if (problem.offline) stringResource(R.string.player_offline_title) to stringResource(R.string.player_offline_text)
            else stringResource(R.string.player_playback_title) to stringResource(R.string.player_playback_text)
        Problem.ExternalOnly -> stringResource(R.string.player_external_title) to stringResource(R.string.player_external_text)
    }
    val next = ui.next
    Box(Modifier.fillMaxSize().background(AppColors.Bg.copy(alpha = 0.94f)).padding(overlayPadding()), contentAlignment = Alignment.Center) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.widthIn(max = 560.dp)) {
                Icon(AppIcons.Alert, contentDescription = null, tint = AppColors.Warning, modifier = Modifier.size(40.dp))
                Spacer(Modifier.height(16.dp))
                if (ui.release != null) {
                    Text(listOf(ui.release.name.main, episodeLine(ui.episode)).filter { it.isNotEmpty() }.joinToString(" · "), style = AppType.Caption, color = AppColors.Faint, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Spacer(Modifier.height(6.dp))
                }
                Text(title, style = AppType.H1)
                Spacer(Modifier.height(10.dp))
                Text(text, style = AppType.BodyL, color = AppColors.Muted)
                // нет интернета — и так всё понятно: код ошибки зрителю ничего не добавит
                val details = when (problem) {
                    is Problem.Load -> problem.message
                    is Problem.Playback -> problem.message.takeUnless { problem.offline }
                    Problem.ExternalOnly -> null
                }
                if (details != null) {
                    Spacer(Modifier.height(6.dp))
                    Text(details, style = AppType.Caption, color = AppColors.Faint, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                Spacer(Modifier.height(24.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    when (problem) {
                        Problem.ExternalOnly -> {
                            if (next != null) AppButton(stringResource(R.string.player_next), actions::playNext, Modifier.focusRequester(focus.blocking), icon = AppIcons.Next)
                            AppButton(stringResource(R.string.action_back), onBack, if (next == null) Modifier.focusRequester(focus.blocking) else Modifier)
                        }
                        else -> {
                            AppButton(stringResource(R.string.action_retry), actions::retry, Modifier.focusRequester(focus.blocking), icon = AppIcons.Refresh)
                            if (problem is Problem.Playback && !problem.offline) ui.qualities.filter { it != ui.playing }.forEach { q ->
                                AppButton(stringResource(R.string.player_in_quality, q.label), { actions.failedQuality(q) }, icon = AppIcons.Quality)
                            }
                            if (problem is Problem.Playback && next != null) AppButton(stringResource(R.string.player_next), actions::playNext, icon = AppIcons.Next)
                            AppButton(stringResource(R.string.action_back), onBack)
                        }
                    }
                }
            }
            if (problem == Problem.ExternalOnly && ui.release != null) {
                Spacer(Modifier.width(48.dp))
                QrCode("https://aniliberty.top/anime/releases/release/${ui.release.alias}", 180.dp)
            }
        }
    }
}

/** Последний вышедший эпизод досмотрен (§5.2): «Сезон просмотрен» с рекомендациями. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun FinishedScreen(
    ui: PlayerUi,
    focus: PlayerFocus,
    actions: PlayerActions,
    onBack: () -> Unit,
    onOpenRelease: (String) -> Unit,
    onPlayRelease: (String) -> Unit = {},
) {
    val r = ui.release ?: return
    val pad = overlayPadding()
    Box(Modifier.fillMaxSize().background(AppColors.Bg.copy(alpha = 0.94f))) {
        Column(Modifier.fillMaxSize().padding(pad), verticalArrangement = Arrangement.Center) {
            Text(stringResource(if (r.isOngoing || r.airDay != null) R.string.player_all_aired_watched else R.string.player_season_watched), style = AppType.Overline, color = AppColors.BrandSoft, maxLines = 1)
            Spacer(Modifier.height(8.dp))
            Text(r.name.main, style = AppType.H1, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(8.dp))
            Text(
                r.airDay?.let { stringResource(R.string.player_ongoing_day, stringArrayResource(R.array.air_days)[it - 1]) }
                    ?: stringResource(if (r.isOngoing) R.string.player_ongoing_note else R.string.player_thanks),
                style = AppType.BodyL, color = AppColors.Muted, maxLines = 2, overflow = TextOverflow.Ellipsis,
            )
            val next = ui.nextSeason
            if (next != null) {
                // следующая часть франшизы (§5.2): только предлагаем, сами не включаем — это другой релиз
                Spacer(Modifier.height(18.dp))
                Text(stringResource(R.string.player_next_season_over), style = AppType.Overline, color = AppColors.Faint, maxLines = 1)
                Spacer(Modifier.height(4.dp))
                Text(next.name.main, style = AppType.H2, maxLines = 1, overflow = TextOverflow.Ellipsis)
                nextSeasonMeta(next)?.let { Text(it, style = AppType.Body, color = AppColors.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis) }
            }
            Spacer(Modifier.height(22.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (next != null) {
                    AppButton(
                        stringResource(R.string.player_watch_next_season),
                        { onPlayRelease(next.alias.ifEmpty { next.id.toString() }) },
                        Modifier.focusRequester(focus.blocking),
                        primary = true,
                        icon = AppIcons.Play,
                    )
                }
                AppButton(
                    stringResource(R.string.action_about_release),
                    { onOpenRelease(r.alias) },
                    if (next == null) Modifier.focusRequester(focus.blocking) else Modifier,
                )
                AppButton(stringResource(R.string.player_restart), actions::restartRelease, icon = AppIcons.Refresh)
                AppButton(stringResource(R.string.action_back), onBack)
            }
            if (ui.similar.isNotEmpty()) {
                Spacer(Modifier.height(32.dp))
                Text(stringResource(R.string.player_similar), style = AppType.RowTitle, maxLines = 1)
                Spacer(Modifier.height(14.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(AppDimens.CardGap), contentPadding = PaddingValues(vertical = 8.dp)) {
                    items(ui.similar, key = { it.id }) { s ->
                        PosterCard(
                            title = s.name.main,
                            poster = ImageUrlResolver.resolve(s.poster?.best()),
                            rating = s.rating?.average,
                            releaseId = s.id,
                            onClick = { onOpenRelease(s.alias.ifEmpty { s.id.toString() }) },
                        )
                    }
                }
            }
        }
    }
}

/** «2026 · ТВ · 12 эпизодов» под названием следующего сезона. */
@Composable
private fun nextSeasonMeta(r: ReleaseDto): String? {
    val res = LocalResources.current
    val parts = listOfNotNull(
        r.year?.toString(),
        r.type?.description,
        com.anilibertytv.box.feature.home.episodesOf(res, r),
    )
    return parts.joinToString(" · ").ifEmpty { null }
}

@Composable
fun PlayerToast(text: String, modifier: Modifier = Modifier) {
    // под шапкой: вверху она ложилась на название аниме
    val header = with(LocalDensity.current) { (AppType.H2.lineHeight.toPx() + AppType.Body.lineHeight.toPx()).toDp() } + 16.dp
    Box(modifier.padding(overlayPadding()).padding(top = header)) {
        Text(
            text,
            style = AppType.BodyStrong,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .widthIn(max = 560.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(AppColors.Elevated.copy(alpha = 0.96f))
                .border(1.dp, AppColors.Border, RoundedCornerShape(12.dp))
                .padding(horizontal = 20.dp, vertical = 12.dp),
        )
    }
}

// ---------- заставка на паузе (макет 14) ----------

/**
 * Через 5 мин паузы: затемнение, постер, название, место остановки и часы.
 * Блоки медленно смещаются раз в минуту, чтобы не выгорал OLED (§5.2).
 */
@Composable
fun PauseScreensaver(ui: PlayerUi, tick: State<Tick>, modifier: Modifier = Modifier) {
    val t = tick.value
    val dx = remember { Animatable(0f) }
    val dy = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(60_000)
            val nx = Random.nextInt(-40, 41).toFloat()
            val ny = Random.nextInt(-30, 31).toFloat()
            coroutineScope {
                launch { dx.animateTo(nx, tween(3_000)) }
                launch { dy.animateTo(ny, tween(3_000)) }
            }
        }
    }
    val density = LocalDensity.current
    val shift = Modifier.graphicsLayer {
        translationX = with(density) { dx.value.dp.toPx() }
        translationY = with(density) { dy.value.dp.toPx() }
    }
    val now by rememberNow()
    Box(modifier.background(AppColors.Bg.copy(alpha = 0.88f)).padding(overlayPadding())) {
        Column(Modifier.align(Alignment.TopEnd).then(shift), horizontalAlignment = Alignment.End) {
            Text(now.format(DateTimeFormatter.ofPattern("H:mm")), style = AppType.Display.copy(fontFamily = Montserrat, fontSize = 52.sp, lineHeight = 58.sp), maxLines = 1)
            Text(now.format(DateTimeFormatter.ofPattern("EEEE, d MMMM", ru)), style = AppType.Body, color = AppColors.Muted, maxLines = 1)
        }
        Row(Modifier.align(Alignment.Center).padding(horizontal = 72.dp).then(shift), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(200.dp, 286.dp).clip(RoundedCornerShape(12.dp)).background(AppColors.Card)) {
                AsyncImage(
                    model = rememberImageRequest(ImageUrlResolver.resolve(ui.release?.poster?.best())),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            }
            Spacer(Modifier.width(40.dp))
            Column(Modifier.widthIn(max = 520.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(AppIcons.Pause, contentDescription = null, tint = AppColors.Muted, modifier = Modifier.size(14.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.player_paused), style = AppType.Overline, color = AppColors.Muted)
                }
                Spacer(Modifier.height(10.dp))
                Text(ui.release?.name?.main.orEmpty(), style = AppType.Display, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(8.dp))
                Text(episodeLine(ui.episode), style = AppType.BodyL, color = AppColors.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(24.dp))
                if (t.durationMs > 0) {
                    Box(Modifier.width(320.dp).height(6.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.2f))) {
                        Box(Modifier.fillMaxWidth((t.positionMs.toFloat() / t.durationMs).coerceIn(0f, 1f)).height(6.dp).background(AppColors.Brand))
                    }
                    Spacer(Modifier.height(12.dp))
                }
                Text(
                    listOfNotNull(
                        if (t.durationMs > 0) stringResource(R.string.fmt_of, clock(t.positionMs), clock(t.durationMs)) else null,
                        stringResource(R.string.player_saver_hint),
                    ).joinToString(" · "),
                    style = AppType.Body, color = AppColors.Muted,
                )
            }
        }
    }
}
