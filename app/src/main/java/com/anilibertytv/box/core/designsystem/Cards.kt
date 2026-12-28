package com.anilibertytv.box.core.designsystem

import androidx.compose.ui.unit.TextUnit
import coil3.request.ImageRequest
import coil3.request.crossfade
import coil3.compose.LocalPlatformContext
import com.anilibertytv.box.R
import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Icon
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import coil3.compose.AsyncImage

/** Ширина и высота широкой карточки эпизода 16:9 (ряд «Продолжить просмотр», эпизоды релиза). */
val EpisodeCardW = 180.dp
val EpisodeCardH = 101.dp

/**
 * Текст, который никогда не выходит за свою ширину (PLAN §3.7 п.8): из вариантов
 * от длинного к короткому берётся первый, что помещается в одну строку; последний — с «…».
 */
@Composable
fun FitText(variants: List<String>, style: TextStyle, color: Color, modifier: Modifier = Modifier, maxWidth: Dp? = null) {
    if (variants.isEmpty()) return
    // один вариант — обычный текст с «…»: без BoxWithConstraints. Он строит содержимое заново при
    // каждой раскладке (подкомпозиция), а на каждой карточке сетки их один-два — при открытии
    // каталога это два-три десятка лишних подкомпозиций в одном кадре
    if (variants.size == 1 && maxWidth == null) {
        Text(variants[0], style = style, color = color, maxLines = 1, overflow = TextOverflow.Ellipsis, softWrap = false, modifier = modifier)
        return
    }
    BoxWithConstraints(modifier) {
        val measurer = rememberTextMeasurer()
        val limit = with(LocalDensity.current) { (maxWidth?.toPx() ?: constraints.maxWidth.toFloat()) }
        val text = variants.firstOrNull { measurer.measure(it, style, maxLines = 1, softWrap = false).size.width <= limit }
            ?: variants.last()
        Text(text, style = style, color = color, maxLines = 1, overflow = TextOverflow.Ellipsis, softWrap = false)
    }
}

/** Тёмная плашка на картинке: «5 эпизод · сегодня», «2 мин осталось». */
@Composable
fun ImageChip(variants: List<String>, modifier: Modifier = Modifier, maxWidth: Dp) {
    Box(
        modifier
            .widthIn(max = maxWidth)
            .clip(RoundedCornerShape(6.dp))
            .background(Color.Black.copy(alpha = 0.72f))
            .padding(horizontal = 8.dp, vertical = 3.dp),
    ) {
        FitText(variants, AppType.Caption.copy(fontWeight = FontWeight.SemiBold), AppColors.Text, maxWidth = maxWidth - 16.dp)
    }
}

/**
 * Размер текста в бейдже: постер крупнее не становится, поэтому бейджи растут вместе с текстом только
 * до [maxScale]. С текстом 130% «НОВОЕ» налезало на оценку в том же ряду (проверка по отчётам, 44).
 */
@Composable
internal fun badgeSp(size: Float, maxScale: Float): TextUnit {
    val scale = LocalDensity.current.fontScale
    return (if (scale > maxScale) size * maxScale / scale else size).sp
}

/** Оценка в бейдже: «8.8»; десятка — без дробной части, иначе бейдж шире и достаёт до «НОВОЕ». */
internal fun ratingText(value: Double): String =
    if (value >= 9.95) "10" else String.format(java.util.Locale.US, "%.1f", value)

/** Бейдж рейтинга «★ 9.4»: красный для 9 и выше, иначе тёмный — как в макетах. */
@Composable
fun RatingBadge(value: Double, modifier: Modifier = Modifier) {
    val high = value >= 9.0
    Row(
        modifier
            .clip(RoundedCornerShape(6.dp))
            .background(if (high) AppColors.Brand else Color.Black.copy(alpha = 0.72f))
            .padding(horizontal = 6.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(AppIcons.StarFilled, contentDescription = null, tint = if (high) AppColors.Text else AppColors.Star, modifier = Modifier.size(12.dp))
        Spacer(Modifier.width(3.dp))
        Text(ratingText(value), style = AppType.Caption.copy(fontWeight = FontWeight.Bold, fontSize = badgeSp(14f, 1.15f), lineHeight = badgeSp(19f, 1.15f)), color = AppColors.Text, maxLines = 1, softWrap = false)
    }
}

/** Красный бейдж «НОВОЕ» в углу постера. */
@Composable
fun NewBadge(modifier: Modifier = Modifier) {
    Box(
        modifier
            .clip(RoundedCornerShape(6.dp))
            .background(AppColors.Brand)
            .padding(horizontal = 6.dp, vertical = 2.dp),
    ) {
        Text(stringResource(R.string.badge_new), style = AppType.Overline.copy(fontSize = badgeSp(11f, 1f), lineHeight = badgeSp(14f, 1f)), color = AppColors.Text, maxLines = 1, softWrap = false)
    }
}

/**
 * Картинка, которая не начинает грузиться во время быстрой прокрутки (PLAN §3.5, правило 4):
 * карточки, пролетевшие под удерживаемой стрелкой, не забивают сеть и декодер.
 */
@Composable
fun DeferredImage(url: String?, modifier: Modifier = Modifier, alignment: Alignment = Alignment.Center) {
    val hold = LocalDpadHold.current
    var allowed by remember { mutableStateOf(hold?.holding != true) }
    LaunchedEffect(hold?.holding) { if (hold?.holding != true) allowed = true }
    if (allowed && url != null) {
        AsyncImage(model = rememberImageRequest(url), contentDescription = null, contentScale = ContentScale.Crop, alignment = alignment, modifier = modifier)
    }
}

/**
 * Запрос картинки: crossfade с плейсхолдера только в «Полных» анимациях (§3.5, «Картинки»).
 * Из кэша памяти Coil показывает сразу, без crossfade, в любом режиме.
 */
@Composable
fun rememberImageRequest(url: String?): ImageRequest? {
    val context = LocalPlatformContext.current
    val fade = LocalAnimationMode.current.rich
    return remember(url, fade) { url?.let { ImageRequest.Builder(context).data(it).crossfade(fade).build() } }
}

/**
 * Постер 132×190 (PLAN §3.3): рейтинг справа вверху, «НОВОЕ» слева, плашка эпизода внизу.
 * Текста под карточкой нет — название показывает hero при фокусе (§4.3).
 */
@Composable
fun PosterCard(
    title: String,
    poster: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    rating: Double? = null,
    isNew: Boolean = false,
    label: List<String> = emptyList(),
    progress: Float? = null,
    onFocused: () -> Unit = {},
    releaseId: Int = 0,
    newEpisode: Boolean = false,
) {
    val shape = RoundedCornerShape(AppDimens.RadiusCard)
    val interaction = rememberInteractions()
    // Surface из tv-material фокусируется в любом режиме ввода; своё увеличение и рамку
    // рисует tvFocus (без анимации при быстрой прокрутке), поэтому у Surface они выключены
    Surface(
        onClick = onClick,
        interactionSource = interaction,
        modifier = modifier
            .size(AppDimens.PosterW, AppDimens.PosterH)
            .onFocusChanged { if (it.isFocused) onFocused() }
            .tvFocus(FocusScale.Poster, shape, interaction = interaction, decor = title.hashCode())
            .semantics { contentDescription = title },
        shape = ClickableSurfaceDefaults.shape(shape),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1f, pressedScale = 1f),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = AppColors.Card,
            focusedContainerColor = AppColors.Card,
            pressedContainerColor = AppColors.Card,
        ),
    ) {
        Box(Modifier.fillMaxSize()) {
            DeferredImage(poster, Modifier.fillMaxSize())
            if (isNew) NewBadge(Modifier.align(Alignment.TopStart).padding(8.dp))
            // «НОВАЯ СЕРИЯ» слева сверху; справа — оценка и значки, им остаётся место
            if (newEpisode) NewEpisodeBadge(Modifier.align(Alignment.TopStart).padding(8.dp), AppDimens.PosterW - 60.dp)
            PosterCorner(rating, releaseId, Modifier.align(Alignment.TopEnd).padding(8.dp))
            if (label.isNotEmpty()) {
                ImageChip(label, Modifier.align(Alignment.BottomStart).padding(8.dp), maxWidth = AppDimens.PosterW - 16.dp)
            }
            if (progress != null) ProgressLine(progress, Modifier.align(Alignment.BottomCenter))
        }
    }
}

/** Полоса прогресса 4 dp внизу картинки (brand по серой дорожке). */
@Composable
fun ProgressLine(progress: Float, modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().height(4.dp).background(Color.White.copy(alpha = 0.25f))) {
        Box(Modifier.fillMaxWidth(progress.coerceIn(0f, 1f)).height(4.dp).background(AppColors.Brand))
    }
}

/** То же для анимации: доля читается при рисовании, и экран не пересобирается на каждом кадре. */
@Composable
fun ProgressLine(progress: () -> Float, modifier: Modifier = Modifier) {
    Box(
        modifier.fillMaxWidth().height(4.dp).drawBehind {
            drawRect(Color.White.copy(alpha = 0.25f))
            drawRect(AppColors.Brand, size = androidx.compose.ui.geometry.Size(size.width * progress().coerceIn(0f, 1f), size.height))
        },
    )
}

/**
 * Картинка серии 16:9: кадр, а если его нет (бывает у старых релизов, API отдаёт пустое превью) —
 * постер в полном размере (уменьшенный растянутый был мыльным — жалоба с приставки), мягкое
 * затемнение и крупный номер серии. У каждой серии свой кусок постера (верх, середина, низ,
 * крупнее слева или справа): плитки подряд не одинаковые, а одна и та же серия выглядит всегда
 * одинаково. [showNumber] = false — номер не рисуем (на его месте ✓ «просмотрено»).
 */
@Composable
fun EpisodeStill(
    preview: String?,
    fallback: String?,
    number: String?,
    modifier: Modifier = Modifier,
    numberSize: TextUnit = 28.sp,
    showNumber: Boolean = true,
) {
    if (preview != null || number == null) {
        DeferredImage(preview, modifier)
        return
    }
    val look = fallbackLook(number)
    Box(modifier.clipToBounds(), contentAlignment = Alignment.Center) {
        DeferredImage(
            fallback,
            Modifier.fillMaxSize().graphicsLayer {
                scaleX = look.zoom
                scaleY = look.zoom
                transformOrigin = TransformOrigin(look.originX, 0.5f)
            },
            alignment = BiasAlignment(0f, look.biasY),
        )
        Box(
            Modifier.fillMaxSize().background(
                Brush.verticalGradient(0f to Color.Black.copy(alpha = 0.15f), 0.55f to Color.Black.copy(alpha = 0.45f), 1f to Color.Black.copy(alpha = 0.8f)),
            ),
        )
        if (showNumber) {
            Text(
                number,
                style = AppType.Display.copy(fontSize = numberSize, shadow = Shadow(Color.Black.copy(alpha = 0.6f), blurRadius = 12f)),
                color = Color.White,
                maxLines = 1,
                softWrap = false,
            )
        }
    }
}

/**
 * Карточка эпизода 16:9 (ряд «Продолжить просмотр», эпизоды релиза): превью, плашка
 * («2 мин осталось», «26 мин»), ✓ для просмотренных, полоса прогресса и подпись под карточкой.
 */
@Composable
fun EpisodeCard(
    preview: String?,
    title: String,
    subtitle: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    chip: List<String> = emptyList(),
    progress: Float? = null,
    watched: Boolean = false,
    onFocused: () -> Unit = {},
    onLongClick: (() -> Unit)? = null,
    width: Dp = EpisodeCardW,
    fallback: String? = null,
    number: String? = null,
    /** Серия скачана или скачивается (§5.6): null — нет, 100 — целиком на приставке. */
    downloaded: Int? = null,
) {
    val shape = RoundedCornerShape(AppDimens.RadiusCard)
    val interaction = rememberInteractions()
    val height = width * (EpisodeCardH / EpisodeCardW)
    Column(modifier.width(width)) {
        Surface(
            onClick = onClick,
            onLongClick = onLongClick,
            interactionSource = interaction,
            modifier = Modifier
                .size(width, height)
                .onFocusChanged { if (it.isFocused) onFocused() }
                .tvFocus(FocusScale.Wide, shape, interaction = interaction, decor = listOf(title, subtitle, number).hashCode())
                .semantics { contentDescription = listOfNotNull(title, subtitle).joinToString(", ") },
            shape = ClickableSurfaceDefaults.shape(shape),
            scale = ClickableSurfaceDefaults.scale(focusedScale = 1f, pressedScale = 1f),
            colors = ClickableSurfaceDefaults.colors(
                containerColor = AppColors.Card,
                focusedContainerColor = AppColors.Card,
                pressedContainerColor = AppColors.Card,
            ),
        ) {
            Box(Modifier.fillMaxSize()) {
                EpisodeStill(preview, fallback, number, Modifier.fillMaxSize(), numberSize = (width.value * 0.18f).coerceIn(28f, 56f).sp)
                if (watched) {
                    Box(
                        Modifier.align(Alignment.TopStart).padding(8.dp).size(22.dp).clip(CircleShape).background(AppColors.Success),
                        contentAlignment = Alignment.Center,
                    ) { Icon(AppIcons.Check, contentDescription = stringResource(R.string.cd_watched), modifier = Modifier.size(14.dp)) }
                }
                if (chip.isNotEmpty()) {
                    ImageChip(chip, Modifier.align(Alignment.BottomEnd).padding(start = 8.dp, end = 8.dp, bottom = 10.dp), maxWidth = width - 16.dp)
                }
                if (downloaded != null) DownloadBadge(downloaded, Modifier.align(Alignment.TopEnd).padding(8.dp))
                if (progress != null) ProgressLine(progress, Modifier.align(Alignment.BottomCenter))
            }
        }
        Spacer(Modifier.height(8.dp))
        // название и подпись одной строкой: подпись тусклая, всё вместе не шире карточки
        Text(
            androidx.compose.ui.text.buildAnnotatedString {
                append(title)
                if (subtitle != null) {
                    pushStyle(androidx.compose.ui.text.SpanStyle(color = AppColors.Faint, fontWeight = FontWeight.Normal))
                    append(" · ")
                    append(subtitle)
                    pop()
                }
            },
            style = AppType.Body.copy(fontWeight = FontWeight.SemiBold),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** Значок «на приставке»: у недокачанной серии рядом — сколько процентов уже есть. */
@Composable
fun DownloadBadge(percent: Int, modifier: Modifier = Modifier) {
    val label = stringResource(if (percent >= 100) R.string.download_done else R.string.download_loading)
    Row(
        modifier.height(22.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.72f)).padding(horizontal = if (percent >= 100) 4.dp else 8.dp)
            .semantics { contentDescription = label },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(AppIcons.Download, contentDescription = null, tint = if (percent >= 100) AppColors.Success else AppColors.Text, modifier = Modifier.size(14.dp))
        if (percent < 100) {
            Spacer(Modifier.width(5.dp))
            Text("$percent%", style = AppType.Caption.copy(fontWeight = FontWeight.SemiBold, fontSize = badgeSp(12f, 1.15f)), color = AppColors.Text, maxLines = 1, softWrap = false)
        }
    }
}

/**
 * Плитка «Вся франшиза» / «Все …» в конце ряда постеров: того же размера, что постер,
 * со значком и подписью по центру.
 */
@Composable
fun AllTile(title: String, subtitle: String?, icon: androidx.compose.ui.graphics.vector.ImageVector, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(AppDimens.RadiusCard)
    val interaction = rememberInteractions()
    Surface(
        onClick = onClick,
        interactionSource = interaction,
        modifier = modifier
            .size(AppDimens.PosterW, AppDimens.PosterH)
            .tvFocus(FocusScale.Poster, shape, interaction = interaction, decor = title.hashCode()),
        shape = ClickableSurfaceDefaults.shape(shape),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1f, pressedScale = 1f),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = AppColors.Card,
            contentColor = AppColors.Text,
            focusedContainerColor = AppColors.Card,
            focusedContentColor = AppColors.Text,
            pressedContainerColor = AppColors.Card,
        ),
    ) {
        Column(
            Modifier.fillMaxSize().padding(12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = androidx.compose.foundation.layout.Arrangement.Center,
        ) {
            Box(Modifier.size(48.dp).clip(CircleShape).background(AppColors.Brand), contentAlignment = Alignment.Center) {
                Icon(icon, contentDescription = null, tint = Color.White, modifier = Modifier.size(24.dp))
            }
            Spacer(Modifier.height(12.dp))
            Text(title, style = AppType.BodyStrong, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            if (subtitle != null) {
                Spacer(Modifier.height(4.dp))
                Text(subtitle, style = AppType.Caption, color = AppColors.Muted, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            }
        }
    }
}

val VideoCardW = 200.dp
val VideoCardH = 112.dp

/**
 * Ролик «Видео AniLiberty» (макет 04): кадр 16:9, «АНОНС» слева вверху, «▶ YouTube» справа внизу,
 * под карточкой название и просмотры.
 */
@Composable
fun VideoCard(
    title: String,
    preview: String?,
    views: String,
    announce: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(AppDimens.RadiusCard)
    val interaction = rememberInteractions()
    Column(modifier.width(VideoCardW)) {
        Surface(
            onClick = onClick,
            interactionSource = interaction,
            modifier = Modifier
                .size(VideoCardW, VideoCardH)
                .tvFocus(FocusScale.Poster, shape, interaction = interaction, decor = title.hashCode())
                .semantics { contentDescription = "$title, $views" },
            shape = ClickableSurfaceDefaults.shape(shape),
            scale = ClickableSurfaceDefaults.scale(focusedScale = 1f, pressedScale = 1f),
            colors = ClickableSurfaceDefaults.colors(
                containerColor = AppColors.Card,
                focusedContainerColor = AppColors.Card,
                pressedContainerColor = AppColors.Card,
            ),
        ) {
            Box(Modifier.fillMaxSize()) {
                DeferredImage(preview, Modifier.fillMaxSize())
                if (announce) {
                    Text(
                        stringResource(R.string.video_announce),
                        style = AppType.Label.copy(fontWeight = FontWeight.Bold),
                        color = Color.White,
                        maxLines = 1,
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(6.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .background(AppColors.Warning)
                            .padding(horizontal = 8.dp, vertical = 2.dp),
                    )
                }
                Row(
                    Modifier
                        .align(Alignment.BottomEnd)
                        .padding(6.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(Color.Black.copy(alpha = 0.72f))
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(AppIcons.Video, contentDescription = null, tint = Color.White, modifier = Modifier.size(14.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("YouTube", style = AppType.Caption, color = Color.White, maxLines = 1)
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(title, style = AppType.BodyStrong, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(views, style = AppType.Caption, color = AppColors.Faint, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** Какой кусок постера показать на плитке серии без кадра. */
internal class FallbackLook(val biasY: Float, val zoom: Float, val originX: Float)

private val FallbackLooks = listOf(
    FallbackLook(-0.8f, 1f, 0.5f),
    FallbackLook(0f, 1.35f, 0.15f),
    FallbackLook(0.45f, 1f, 0.5f),
    FallbackLook(-0.35f, 1.35f, 0.85f),
    FallbackLook(0.9f, 1.2f, 0.5f),
    FallbackLook(-0.1f, 1f, 0.5f),
)

internal fun fallbackLook(number: String): FallbackLook {
    val n = number.filter { it.isDigit() }.take(6).toIntOrNull() ?: number.hashCode()
    return FallbackLooks[Math.floorMod(n - 1, FallbackLooks.size)]
}
