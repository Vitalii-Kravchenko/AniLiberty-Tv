package com.anilibertytv.box.core.designsystem

import androidx.compose.ui.graphics.CompositingStrategy
import coil3.size.Scale
import coil3.request.ImageRequest
import coil3.imageLoader
import androidx.compose.ui.unit.IntSize
import android.content.Context
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import coil3.request.crossfade
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalWindowInfo
import com.anilibertytv.box.core.util.DeviceProfile
import com.anilibertytv.shared.image.ImageUrlResolver

/** Отключает стандартную вертикальную прокрутку к фокусу: экран двигает список сам. */
@OptIn(ExperimentalFoundationApi::class)
object NoAutoScroll : BringIntoViewSpec {
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float = 0f
}

/**
 * Показать элемент списка целиком, сдвинув минимально: если низ за краем — поднять,
 * если верх за краем — опустить. Верх элемента всегда остаётся видимым.
 */
suspend fun LazyListState.reveal(key: Any, instant: Boolean, marginPx: Float = 0f) {
    val info = layoutInfo
    val item = info.visibleItemsInfo.firstOrNull { it.key == key } ?: return
    val end = info.viewportEndOffset - info.afterContentPadding
    val distance = when {
        item.offset < 0 -> item.offset.toFloat()
        item.offset + item.size + marginPx > end -> minOf(item.offset + item.size + marginPx - end, item.offset.toFloat())
        else -> 0f
    }
    if (distance == 0f) return
    if (instant) scrollBy(distance) else animateScrollBy(distance, tween(Motion.Medium, easing = Motion.Standard))
}

/**
 * Прокрутить так, чтобы ряд с границами [top]..[bottom] (в координатах видимой области списка)
 * был виден целиком с запасом [marginPx]. В отличие от [reveal] работает по самому ряду, а не по
 * элементу списка: элемент может быть выше экрана (франшиза + похожие) или уже целиком уйти за край.
 */
suspend fun LazyListState.revealSpan(top: Float, bottom: Float, height: Float, instant: Boolean, marginPx: Float, topExtraPx: Float = 0f) {
    val upper = top - marginPx - topExtraPx
    val distance = when {
        upper < 0f -> upper
        bottom + marginPx > height -> minOf(bottom + marginPx - height, upper)
        else -> 0f
    }
    if (kotlin.math.abs(distance) < 1f) return
    if (instant) scrollBy(distance) else animateScrollBy(distance, tween(Motion.Medium, easing = Motion.Standard))
}

/** Поставить элемент [key] в начало видимой области (под hero). */
suspend fun LazyListState.toTop(key: Any, instant: Boolean) {
    val item = layoutInfo.visibleItemsInfo.firstOrNull { it.key == key } ?: return
    val distance = item.offset.toFloat()
    if (distance == 0f) return
    if (instant) scrollBy(distance) else animateScrollBy(distance, tween(Motion.Medium, easing = Motion.Standard))
}

/**
 * Загрузить и декодировать фон hero заранее (§3.5 п.8), пока фокус ещё не остановился:
 * crossfade фона потом берёт картинку из кэша памяти, не ожидая сети и декодера.
 */
fun prefetchBackdrop(context: Context, url: String?, window: IntSize) {
    val size = backdropSize(window, DeviceProfile.of(context).weak)
    if (url == null || size.width <= 0 || size.height <= 0) return
    context.imageLoader.enqueue(
        ImageRequest.Builder(context)
            .data(ImageUrlResolver.resolve(url))
            .size(size.width, size.height)
            .scale(Scale.FILL)
            .build(),
    )
}

/**
 * Размер, до которого декодируем фон hero: по окну, но не шире 1920 px (на слабой приставке —
 * 1280). Под затемнением и градиентами фон 1080p на 4K-окне не отличить, а в памяти он
 * вчетверо меньше (8 МБ вместо 33) и декодируется быстрее. Тот же размер у prefetch и у
 * [HeroBackdrop] — иначе фон не нашёлся бы в кэше памяти и декодировался заново.
 */
fun backdropSize(window: IntSize, weak: Boolean): IntSize {
    val max = if (weak) 1280 else 1920
    if (window.width <= max) return window
    return IntSize(max, (window.height.toLong() * max / window.width).toInt())
}

/**
 * Фон hero (главная, релиз): кадр справа, слева и снизу уходит в цвет фона (§3.3).
 * [placeholder] — крошечная миниатюра широкого кадра (32×18): растянутая, она выглядит размытым
 * кадром и видна, пока большой ещё грузится.
 */
@Composable
fun HeroBackdrop(url: String?, modifier: Modifier = Modifier, dim: Float = 0f, placeholder: String? = null) {
    val context = LocalContext.current
    val window = LocalWindowInfo.current.containerSize
    // crossfade фона — только в «Полных» анимациях (§3.5 п.10)
    val fade = LocalAnimationMode.current.rich
    val request = remember(url, window, fade) {
        url?.let {
            val size = backdropSize(window, DeviceProfile.of(context).weak)
            ImageRequest.Builder(context)
                .data(ImageUrlResolver.resolve(it))
                .apply { if (size.width > 0 && size.height > 0) size(size.width, size.height) }
                .scale(Scale.FILL)
                .crossfade(fade)
                .build()
        }
    }
    val under = remember(placeholder) {
        placeholder?.let { ImageRequest.Builder(context).data(ImageUrlResolver.resolve(it)).crossfade(false).build() }
    }
    val layer = Modifier.fillMaxSize().graphicsLayer { alpha = 0.9f - dim; compositingStrategy = CompositingStrategy.ModulateAlpha }
    Box(modifier.fillMaxSize()) {
        if (under != null) {
            AsyncImage(model = under, contentDescription = null, contentScale = ContentScale.Crop, alignment = Alignment.TopEnd, modifier = layer)
        }
        if (request != null) {
            AsyncImage(
                model = request,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                alignment = Alignment.TopEnd,
                // ModulateAlpha: прозрачность прямо в отрисовке картинки, без отдельного слоя во весь экран
                modifier = layer,
            )
        }
        Box(Modifier.fillMaxSize().background(HeroFadeLeft))
        Box(Modifier.fillMaxSize().background(HeroFadeBottom))
    }
}

// градиенты hero — одни на всё приложение: фон пересобирается при каждой смене слайда
private val HeroFadeLeft = Brush.horizontalGradient(
    0f to AppColors.Bg,
    0.35f to AppColors.Bg.copy(alpha = 0.85f),
    0.65f to AppColors.Bg.copy(alpha = 0.35f),
    1f to Color.Transparent,
)
private val HeroFadeBottom = Brush.verticalGradient(
    0f to Color.Transparent,
    0.45f to AppColors.Bg.copy(alpha = 0.55f),
    0.8f to AppColors.Bg,
)

/**
 * «Поля экрана» (§3.7 п.7): отступ от краёв, который AppScaffold добавляет ко всему интерфейсу.
 * Полноэкранные экраны (плеер) рисуют видео до краёв и сами отступают только оверлеем.
 */
val LocalOverscanPadding = staticCompositionLocalOf { DpSize(0.dp, 0.dp) }
