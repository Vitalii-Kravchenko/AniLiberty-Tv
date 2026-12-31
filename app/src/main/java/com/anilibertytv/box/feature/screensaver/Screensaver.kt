package com.anilibertytv.box.feature.screensaver

import com.anilibertytv.box.feature.seasonal.SeasonStage
import com.anilibertytv.box.feature.seasonal.SeasonLook
import android.os.SystemClock
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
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
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import coil3.compose.LocalPlatformContext
import coil3.PlatformContext
import coil3.imageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowRgb565
import coil3.request.crossfade
import coil3.size.Size
import com.anilibertytv.box.R
import com.anilibertytv.box.core.datastore.ScreensaverStyle
import com.anilibertytv.box.core.designsystem.AnimationMode
import com.anilibertytv.box.core.designsystem.AppColors
import com.anilibertytv.box.core.designsystem.AppLogoBadge
import com.anilibertytv.box.core.designsystem.AppType
import com.anilibertytv.box.core.designsystem.LocalAnimationMode
import com.anilibertytv.box.core.designsystem.Montserrat
import com.anilibertytv.shared.catalog.totalFor
import com.anilibertytv.shared.screensaver.SaverFrame
import com.anilibertytv.shared.screensaver.SaverItem
import com.anilibertytv.shared.screensaver.SaverPlan
import com.anilibertytv.shared.screensaver.SaverSource
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Что делает кнопка пульта на заставке: OK открывает показанное аниме, остальные — выход. */
enum class SaverKey { Open, Exit }

fun saverKey(isOk: Boolean, style: ScreensaverStyle): SaverKey =
    if (isOk && style != ScreensaverStyle.Wall) SaverKey.Open else SaverKey.Exit

/** Сами заставки, без «По очереди» и «Выключена»: их перебирают и «По очереди», и просмотр из настроек. */
val SaverStyles = listOf(ScreensaverStyle.Posters, ScreensaverStyle.Wall, ScreensaverStyle.Frames)

/** Просмотр из настроек: заставка слева или справа от [this]. */
fun ScreensaverStyle.beside(step: Int): ScreensaverStyle = SaverStyles[Math.floorMod(SaverStyles.indexOf(this) + step, SaverStyles.size)]

/** «По очереди»: чья сейчас очередь. Общая на процесс — следующий показ начинается со следующего стиля. */
private var turn = -1

/** Номер показанного кадра: его читает тот, кто открывает аниме по OK. */
@Stable
class SaverState(start: Int = 0, ready: Boolean = false) {
    var index by mutableIntStateOf(start)
    /** Картинка кадра [index] загружена и показана; пока нет — на экране только часы. */
    var ready by mutableStateOf(ready)
    /** Сдвиг часов и текста (OLED): меняется при каждой смене кадра. */
    var shift by mutableStateOf(0 to 0)
    /** Стиль на экране: у «По очереди» он меняется, а новый появляется, когда его картинка загружена. */
    var shown by mutableStateOf<ScreensaverStyle?>(null)

    /** Новый показ — с начала. */
    fun reset() {
        index = 0
        ready = false
        shown = null
    }
}

/** Кадры «Кадров без спойлеров»: по одному на аниме, с кадром из 1-й или просмотренной серии. */
fun frameSlides(items: List<SaverItem>): List<Pair<SaverItem, SaverFrame>> =
    items.filter { it.frames.isNotEmpty() }.map { it to it.frames.first() }

/** «Постеры» — первые из списка: остальные нужны только «Стене», чтобы на ней ничего не повторялось. */
private fun posterSlides(items: List<SaverItem>): List<SaverItem> = items.take(SaverPlan.MAX_ITEMS)

/** Аниме, которое сейчас на экране (для OK); у «Стены» его нет, у часов без картинки — тоже. */
fun SaverState.current(style: ScreensaverStyle, items: List<SaverItem>): SaverItem? = when {
    !ready || (shown ?: style) == ScreensaverStyle.Wall || style == ScreensaverStyle.Off -> null
    (shown ?: style) == ScreensaverStyle.Frames -> frameSlides(items).takeIf { it.isNotEmpty() }?.let { it[index % it.size].first }
        ?: posterSlides(items).let { it.getOrNull(index % it.size.coerceAtLeast(1)) }
    else -> posterSlides(items).let { it.getOrNull(index % it.size.coerceAtLeast(1)) }
}

/**
 * Заставка телевизора (макет 34): «Постеры», «Стена постеров» или «Кадры без спойлеров».
 * Пульт обрабатывает вызывающий ([saverKey]); здесь только картинка, смена и часы.
 * [ticking] = false — без таймеров (скриншот-тесты). [hint] — своя подсказка внизу (просмотр из настроек).
 */
@Composable
fun Screensaver(
    style: ScreensaverStyle,
    items: List<SaverItem>,
    modifier: Modifier = Modifier,
    state: SaverState = remember { SaverState() },
    clock: () -> LocalDateTime = LocalDateTime::now,
    ticking: Boolean = true,
    hint: String? = null,
) {
    val mode = LocalAnimationMode.current
    val slides = remember(items) { frameSlides(items) }
    val posters = remember(items) { posterSlides(items) }
    val wall = remember(items) { SaverPlan.different(items) }
    val context = LocalPlatformContext.current
    if (ticking && items.isNotEmpty()) {
        LaunchedEffect(items, style, mode) {
            val step = if (mode == AnimationMode.Off) SaverPlan.SWITCH_STILL_MS else SaverPlan.SWITCH_MS
            if (style != ScreensaverStyle.Rotate) {
                state.show(wanted(style, wall, slides), posters, slides, step, null, context)
                return@LaunchedEffect
            }
            // «Кадров» нет ни одного или на «Стену» не хватает аниме — в очереди стилей меньше
            val queue = SaverStyles.filter { wanted(it, wall, slides) == it }
            if (state.shown == null) turn++
            while (true) {
                state.show(queue[Math.floorMod(turn, queue.size)], posters, slides, step, SaverPlan.STYLE_MS, context)
                turn++
            }
        }
    }
    val shown = state.shown ?: wanted(style, wall, slides)
    val waiting = ticking && (state.shown == null || !state.ready && shown != ScreensaverStyle.Wall)
    val now = rememberClock(clock, ticking)
    SeasonStage(SeasonLook.Saver, modifier.fillMaxSize().background(AppColors.Bg)) {
        // часы → первая картинка и стиль → стиль плавно, как и смена картинок
        Slides(shown.takeUnless { items.isEmpty() || waiting }, mode) { layer ->
            // уходящий стиль остаётся на своей картинке: номер уже относится к новому
            val own = remember { intArrayOf(state.index) }
            if (layer == shown && !waiting) own[0] = state.index
            val index = own[0]
            Box(Modifier.fillMaxSize()) {
                when {
                    layer == null || items.isEmpty() || layer == ScreensaverStyle.Frames && slides.isEmpty() -> ClockOnly(now, state, hint)
                    layer == ScreensaverStyle.Wall -> PosterWall(wall, now, state, ticking, hint)
                    layer == ScreensaverStyle.Frames -> {
                        val (item, frame) = slides[index % slides.size]
                        Slides(item to frame, mode) { (i, f) -> FrameSlide(i, f, mode, state) }
                        Chrome(now, state, hint, dots = slides.size, index)
                    }
                    else -> {
                        Slides(posters[index % posters.size], mode) { PosterSlide(it, mode, state) }
                        Chrome(now, state, hint, dots = posters.size, index)
                    }
                }
            }
        }
    }
}

/** Что показать вместо [style]: «Кадры» без единого безопасного кадра, «Стена» из нескольких аниме и «Выключена» — «Постеры». */
private fun wanted(style: ScreensaverStyle, wall: List<SaverItem>, slides: List<Pair<SaverItem, SaverFrame>>): ScreensaverStyle = when (style) {
    ScreensaverStyle.Wall -> if (wall.size < SaverWall.LEAST) ScreensaverStyle.Posters else style
    ScreensaverStyle.Frames -> if (slides.isEmpty()) ScreensaverStyle.Posters else style
    else -> ScreensaverStyle.Posters
}

/**
 * Показывать стиль [to]: [forMs] миллисекунд или пока не отменят. Прежний стиль остаётся на экране, пока не
 * загружена первая картинка нового, иначе между ними мелькнули бы часы.
 */
private suspend fun SaverState.show(
    to: ScreensaverStyle, items: List<SaverItem>, slides: List<Pair<SaverItem, SaverFrame>>,
    step: Long, forMs: Long?, context: PlatformContext,
) {
    if (to == ScreensaverStyle.Wall) {
        shown = to
        if (forMs == null) awaitCancellation()
        delay(forMs)
        return
    }
    val count = if (to == ScreensaverStyle.Frames) slides.size else items.size
    // показываем только то, чья картинка уже загружена и декодирована: без сети кадр пропускаем,
    // а не оставляем вместо него чёрный экран. В памяти не больше двух: текущая и следующая
    suspend fun nextLoaded(from: Int): Int? = (from until from + count).firstOrNull { i ->
        val url = if (to == ScreensaverStyle.Frames) slides[i % count].second.url else items[i % count].poster
        url != null && withTimeoutOrNull(LoadTimeoutMs) {
            context.imageLoader.execute(ImageRequest.Builder(context).data(url).build()) is SuccessResult
        } == true
    }
    var left = forMs?.let { it / step } ?: Long.MAX_VALUE
    if (shown != to || !ready) {
        var first = if (shown == null || shown == to) nextLoaded(index) else withTimeoutOrNull(StyleTimeoutMs) { nextLoaded(index + 1) }
        while (first == null) {
            // ни одной картинки: часы; сеть вернётся — картинки появятся сами
            Snapshot.withMutableSnapshot { ready = false; shown = to }
            delay(step)
            shift = SaverPlan.oledShift()
            if (--left <= 0) return
            first = nextLoaded(index)
        }
        Snapshot.withMutableSnapshot { index = first; shown = to; ready = true }
    }
    while (true) {
        val shownAt = SystemClock.elapsedRealtime()
        val next = if (left > 1) nextLoaded(index + 1) else null
        delay(step - (SystemClock.elapsedRealtime() - shownAt))
        if (--left <= 0) return
        if (next != null) index = next
        shift = SaverPlan.oledShift()
    }
}

@Composable
private fun <T> Slides(target: T, mode: AnimationMode, content: @Composable (T) -> Unit) {
    val spec = when (mode) {
        AnimationMode.Full -> tween<Float>(1200)
        AnimationMode.Reduced -> tween(600)
        AnimationMode.Off -> snap()
    }
    Crossfade(target, animationSpec = spec, label = "saver") { content(it) }
}

@Composable
private fun rememberClock(clock: () -> LocalDateTime, ticking: Boolean): LocalDateTime {
    var now by remember { mutableStateOf(clock()) }
    if (ticking) {
        // часы — раз в минуту, ровно на её границе
        LaunchedEffect(Unit) {
            while (true) {
                delay(60_000 - System.currentTimeMillis() % 60_000)
                now = clock()
            }
        }
    }
    return now
}

private val Ru = Locale.forLanguageTag("ru")
private val TimeFmt = DateTimeFormatter.ofPattern("H:mm", Ru)
private val DateFmt = DateTimeFormatter.ofPattern("EEEE, d MMMM", Ru)

/** Цифры часов в dp: «табло» не растёт с размером текста (§3.4). */
@Composable
private fun dpText(size: Dp): TextStyle = with(LocalDensity.current) {
    TextStyle(fontFamily = AppType.Body.fontFamily, fontWeight = FontWeight.SemiBold, fontSize = size.toSp(), lineHeight = (size * 1.15f).toSp())
}

/** Дольше картинку не ждём: берём следующее аниме. */
private const val LoadTimeoutMs = 10_000L

/** Столько прежний стиль ждёт картинку нового; дольше — часы. */
private const val StyleTimeoutMs = 2_000L

/** Отступ от края: безопасная зона 48 dp + запас под сдвиг OLED (до 24 dp). */
private val EdgeH = 72.dp
private val EdgeV = 51.dp

/**
 * Сдвиг OLED. Значение анимации читается только при размещении ([shifted]), а не в композиции:
 * раньше каждый кадр полуторасекундного сдвига пересобирал весь экран заставки.
 */
@Composable
private fun shiftOf(state: SaverState): Pair<State<Dp>, State<Dp>> {
    val full = LocalAnimationMode.current == AnimationMode.Full
    val x = animateDpAsState(state.shift.first.dp, if (full) tween(1500) else snap(), label = "shiftX")
    val y = animateDpAsState(state.shift.second.dp, if (full) tween(1500) else snap(), label = "shiftY")
    return x to y
}

private fun Modifier.shifted(shift: Pair<State<Dp>, State<Dp>>): Modifier =
    offset { IntOffset(shift.first.value.roundToPx(), shift.second.value.roundToPx()) }

/** Подсказка просмотра — светлая: по ней выбирают, а на «Стене» она лежит на постерах. */
private fun hintColor(preview: String?) = if (preview != null) Color.White.copy(alpha = 0.92f) else AppColors.Faint

/** Логотип слева, часы справа, подсказка и точки внизу. */
@Composable
private fun Chrome(now: LocalDateTime, state: SaverState, hint: String?, dots: Int, index: Int) {
    val shift = shiftOf(state)
    Box(Modifier.fillMaxSize().padding(horizontal = EdgeH, vertical = EdgeV).shifted(shift)) {
        Row(Modifier.align(Alignment.TopStart), verticalAlignment = Alignment.CenterVertically) {
            AppLogoBadge(size = 22.dp)
            Spacer(Modifier.width(8.dp))
            Text("AniLiberty", style = AppType.Label.copy(fontFamily = Montserrat, fontWeight = FontWeight.Bold), maxLines = 1)
        }
        Column(Modifier.align(Alignment.TopEnd), horizontalAlignment = Alignment.End) {
            Text(now.format(TimeFmt), style = dpText(40.dp), maxLines = 1)
            Text(now.format(DateFmt), style = AppType.Caption, color = Color.White.copy(alpha = 0.8f), maxLines = 1)
        }
        Text(hint ?: stringResource(R.string.saver_hint_open), style = AppType.Caption, color = hintColor(hint), maxLines = 1, modifier = Modifier.align(Alignment.BottomStart))
        if (dots > 1) Dots(dots, index, Modifier.align(Alignment.BottomEnd))
    }
}

@Composable
private fun Dots(count: Int, index: Int, modifier: Modifier) {
    val n = count.coerceAtMost(5)
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
        repeat(n) { i ->
            val on = i == index % n
            Box(Modifier.size(if (on) 16.dp else 6.dp, 6.dp).clip(CircleShape).background(if (on) Color.White else Color.White.copy(alpha = 0.35f)))
        }
    }
}

/** Яркость картинок не выше 70% (OLED). */
private fun Modifier.dim(alpha: Float = 0.3f) = drawWithContent {
    drawContent()
    drawRect(Color.Black.copy(alpha = alpha))
}

/**
 * «Медленный наезд» / «дыхание»: масштаб за время показа кадра, только в «Полных» анимациях.
 * Отдаёт состояние: читать его в graphicsLayer, иначе кадр пересобирается каждый кадр анимации.
 */
@Composable
private fun breathing(key: Any, mode: AnimationMode, to: Float): State<Float> {
    val scale = remember(key) { Animatable(1f) }
    if (mode == AnimationMode.Full) {
        LaunchedEffect(key) { scale.animateTo(to, tween(SaverPlan.SWITCH_MS.toInt(), easing = LinearEasing)) }
    }
    return scale.asState()
}

// ── «Постеры» ──

@Composable
private fun PosterSlide(item: SaverItem, mode: AnimationMode, state: SaverState) {
    val context = LocalPlatformContext.current
    Box(Modifier.fillMaxSize()) {
        // размытый фон без RenderEffect: постер 18×25, растянутый на весь экран (§10.1). Файл — тот же,
        // что у большого постера: он уже загружен, и без сети фон не остаётся чёрным. Свой ключ в
        // памяти — иначе взялся бы большой постер, и фон был бы не размытым
        val blur = remember(item.poster) {
            ImageRequest.Builder(context).data(item.poster).memoryCacheKey("saver-blur:${item.poster}").size(Size(18, 25)).crossfade(false).build()
        }
        AsyncImage(blur, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(listOf(Color.Black.copy(alpha = 0.55f), Color.Black.copy(alpha = 0.78f)))))
        val shift = shiftOf(state)
        BoxWithConstraints(Modifier.fillMaxSize().padding(horizontal = EdgeH, vertical = EdgeV + 36.dp), contentAlignment = Alignment.Center) {
            val posterH = (maxHeight * 0.86f).coerceAtMost(320.dp)
            val posterW = posterH / 1.42f
            Row(Modifier.widthIn(max = 840.dp).fillMaxWidth().shifted(shift), verticalAlignment = Alignment.CenterVertically) {
                val scale = breathing(item.releaseId, mode, 1.03f)
                AsyncImage(
                    item.poster, item.title,
                    Modifier.size(posterW, posterH).graphicsLayer { scaleX = scale.value; scaleY = scale.value }
                        .clip(RoundedCornerShape(10.dp)).dim(0.12f),
                    contentScale = ContentScale.Crop,
                )
                Spacer(Modifier.width(36.dp))
                Column(Modifier.weight(1f)) { ItemText(item, showSource = true, maxTextHeight = posterH) }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ItemText(item: SaverItem, showSource: Boolean, maxTextHeight: Dp, frame: SaverFrame? = null) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (frame != null) Pill(stringResource(R.string.saver_frame_episode, frame.episode), filled = false)
        else {
            if (showSource) Pill(stringResource(sourceLabel(item.source)), filled = true)
            item.episode?.let { ep ->
                val total = totalFor(ep.toDoubleOrNull() ?: 0, item.episodesTotal)
                Pill(
                    if (total != null) stringResource(R.string.saver_episode_of, ep, total) else stringResource(R.string.saver_episode, ep),
                    filled = false,
                )
            }
        }
    }
    Spacer(Modifier.height(10.dp))
    SteppedTitle(item.title)
    val meta = listOfNotNull(
        item.year?.toString(), item.type,
        item.episodesTotal?.let { pluralEpisodes(it) }, item.age,
    ).joinToString(" · ")
    if (meta.isNotEmpty()) {
        Spacer(Modifier.height(8.dp))
        Text(meta, style = AppType.Body, color = AppColors.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
    if (item.genres.isNotEmpty() && frame == null) {
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            item.genres.forEach { g ->
                Text(
                    g, style = AppType.Caption, color = AppColors.Muted, maxLines = 1,
                    modifier = Modifier.clip(RoundedCornerShape(50)).background(Color.White.copy(alpha = 0.08f))
                        .border(1.dp, AppColors.Border, RoundedCornerShape(50)).padding(horizontal = 10.dp, vertical = 3.dp),
                )
            }
        }
    }
}

@Composable
private fun pluralEpisodes(n: Int): String = androidx.compose.ui.res.pluralStringResource(R.plurals.saver_episodes, n, n)

private fun sourceLabel(s: SaverSource): Int = when (s) {
    SaverSource.Watching -> R.string.saver_src_watching
    SaverSource.Favorite -> R.string.saver_src_favorite
    SaverSource.Planned -> R.string.saver_src_planned
    SaverSource.Season -> R.string.saver_src_season
    SaverSource.Fresh -> R.string.saver_src_fresh
    SaverSource.Local -> R.string.saver_src_local
}

@Composable
private fun Pill(text: String, filled: Boolean) {
    Text(
        text, style = AppType.Caption.copy(fontWeight = FontWeight.SemiBold), maxLines = 1,
        modifier = Modifier.clip(RoundedCornerShape(50))
            .background(if (filled) AppColors.Brand else Color.White.copy(alpha = 0.14f))
            .padding(horizontal = 10.dp, vertical = 3.dp),
    )
}

/**
 * Длинные названия (макет 34, правило 7): шрифт ступенями 38 → 32 → 27 → 23, пока не влезет
 * в 3 строки; последняя ступень 20 — до 4 строк, дальше «…». Растёт с системным размером текста.
 */
@Composable
private fun SteppedTitle(title: String) {
    val measurer = rememberTextMeasurer()
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val width = constraints.maxWidth
        val base = TextStyle(fontFamily = Montserrat, fontWeight = FontWeight.Bold, localeList = AppType.H1.localeList)
        val style = remember(title, width) {
            TitleSteps.firstNotNullOfOrNull { size ->
                val s = base.copy(fontSize = size.sp, lineHeight = (size * 1.18f).sp)
                val r = measurer.measure(title, s, maxLines = 3, constraints = Constraints(maxWidth = width))
                s.takeIf { !r.hasVisualOverflow }
            } ?: base.copy(fontSize = 20.sp, lineHeight = 24.sp)
        }
        val last = style.fontSize == 20.sp
        Text(title, style = style, maxLines = if (last) 4 else 3, overflow = TextOverflow.Ellipsis)
    }
}

private val TitleSteps = listOf(38, 32, 27, 23)

// ── «Кадры без спойлеров» ──

@Composable
private fun FrameSlide(item: SaverItem, frame: SaverFrame, mode: AnimationMode, state: SaverState) {
    val shift = shiftOf(state)
    Box(Modifier.fillMaxSize()) {
        val scale = breathing(frame.url, mode, 1.06f)
        AsyncImage(
            frame.url, null,
            Modifier.fillMaxSize().graphicsLayer { scaleX = scale.value; scaleY = scale.value }.dim(),
            contentScale = ContentScale.Crop,
        )
        // сверху затемнение тоже: на светлом кадре даты под часами не было видно
        Box(
            Modifier.fillMaxSize().background(
                Brush.verticalGradient(
                    0f to Color.Black.copy(alpha = 0.65f), 0.2f to Color.Black.copy(alpha = 0.5f), 0.42f to Color.Transparent,
                    0.45f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.85f),
                ),
            ),
        )
        // сдвигается вместе с подсказкой под ним: иначе после сдвига они стояли не на одной линии
        Column(Modifier.align(Alignment.BottomStart).padding(start = EdgeH, end = EdgeH, bottom = EdgeV + 34.dp).fillMaxWidth(0.62f).shifted(shift)) {
            ItemText(item, showSource = false, maxTextHeight = 200.dp, frame = frame)
        }
    }
}

// ── «Стена постеров» ──

/**
 * Наклонённые ряды постеров плывут в разные стороны: переезд на один постер раз в 60 с
 * за 2 с, между переездами кадры не рисуются (§10.1). «Упрощённые» и «Выключены» — без движения.
 * Два одинаковых постера на экране не встречаются, и пока ряды едут, — тоже ([SaverWall]).
 */
@Composable
private fun PosterWall(items: List<SaverItem>, now: LocalDateTime, state: SaverState, ticking: Boolean, hint: String?) {
    val mode = LocalAnimationMode.current
    val context = LocalPlatformContext.current
    val density = LocalDensity.current
    // ряд сдвигается на один постер (0 → 1), потом номера постеров переезжают, а сдвиг — обратно в 0
    val move = remember { Animatable(0f) }
    var base by remember { mutableIntStateOf(0) }
    if (ticking) {
        LaunchedEffect(mode) {
            while (true) {
                delay(60_000)
                if (mode == AnimationMode.Full) {
                    move.animateTo(1f, tween(2000))
                    Snapshot.withMutableSnapshot { base++ }
                    move.snapTo(0f)
                }
                state.shift = SaverPlan.oledShift()
            }
        }
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val wall = remember(maxWidth, maxHeight, items.size) { SaverWall.of(maxWidth.value, maxHeight.value, items.size) }
        val stridePx = with(density) { wall.stride.dp.toPx() }
        // затемнение — поверх всей стены, а не на ней самой: вместе с ней оно наклонялось, и два угла экрана
        // оставались светлыми (жалоба с приставки, 1.0.1-beta)
        Box(Modifier.fillMaxSize().dim(0.35f).graphicsLayer { rotationZ = SaverWall.TURN; scaleX = SaverWall.ZOOM; scaleY = SaverWall.ZOOM }) {
            repeat(wall.rows) { row ->
                val dir = SaverWall.dir(row)
                Box(Modifier.fillMaxSize().graphicsLayer { translationX = move.value * stridePx * dir }, contentAlignment = Alignment.Center) {
                    for (cell in wall.cells[row]) {
                        val item = items[wall.item(row, cell, base, items.size) ?: continue]
                        // после переезда постер остаётся тем же, меняется только его клетка: картинка не загружается заново
                        key(item.releaseId) {
                            // маленькой картинки нет (без сети) — берём большую: она могла остаться в кеше
                            var small by remember(item) { mutableStateOf(item.posterSmall != null) }
                            val req = remember(item, small) {
                                ImageRequest.Builder(context).data(if (small) item.posterSmall else item.poster).allowRgb565(true).crossfade(false).build()
                            }
                            AsyncImage(
                                req, null, onError = { small = false }, contentScale = ContentScale.Crop,
                                modifier = Modifier.testTag("wall:${item.releaseId}").offset((cell * wall.stride).dp, wall.rowY(row).dp)
                                    .size(wall.posterW.dp, wall.posterH.dp).clip(RoundedCornerShape(8.dp)).background(AppColors.Card),
                            )
                        }
                    }
                }
            }
        }
        Box(Modifier.fillMaxSize().background(Brush.radialGradient(listOf(Color.Black.copy(alpha = 0.78f), Color.Black.copy(alpha = 0.15f)))))
        CenterClock(now, state)
        Text(
            hint ?: stringResource(R.string.saver_hint_exit), style = AppType.Caption, color = hintColor(hint), maxLines = 1,
            modifier = Modifier.align(Alignment.BottomStart).padding(horizontal = EdgeH, vertical = EdgeV),
        )
    }
}

@Composable
private fun CenterClock(now: LocalDateTime, state: SaverState) {
    val shift = shiftOf(state)
    Column(Modifier.fillMaxSize().shifted(shift), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        AppLogoBadge(size = 44.dp)
        Spacer(Modifier.height(10.dp))
        Text(now.format(TimeFmt), style = dpText(72.dp), maxLines = 1)
        Text(now.format(DateFmt), style = AppType.Body, color = AppColors.Muted, maxLines = 1)
    }
}

/** Ни сети, ни кэша: только логотип и часы, они тоже двигаются. */
@Composable
private fun ClockOnly(now: LocalDateTime, state: SaverState, hint: String?) {
    Box(Modifier.fillMaxSize()) {
        CenterClock(now, state)
        Text(
            hint ?: stringResource(R.string.saver_hint_exit), style = AppType.Caption, color = hintColor(hint), maxLines = 1,
            modifier = Modifier.align(Alignment.BottomStart).padding(horizontal = EdgeH, vertical = EdgeV),
        )
    }
}

