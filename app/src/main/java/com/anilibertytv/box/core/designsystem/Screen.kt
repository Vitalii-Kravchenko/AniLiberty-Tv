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
fun prefetchBackdrop(context: Context, url: String?, size: IntSize) {
    if (url == null || size.width <= 0 || size.height <= 0) return
    context.imageLoader.enqueue(
        ImageRequest.Builder(context)
            .data(ImageUrlResolver.resolve(url))
            .size(size.width, size.height)
            .scale(Scale.FILL)
            .build(),
    )
}

/** Фон hero (главная, релиз): кадр справа, слева и снизу уходит в цвет фона (§3.3). */
@Composable
fun HeroBackdrop(url: String?, modifier: Modifier = Modifier, dim: Float = 0f) {
    Box(modifier.fillMaxSize()) {
        if (url != null) {
            AsyncImage(
                model = ImageUrlResolver.resolve(url),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                alignment = Alignment.TopEnd,
                // ModulateAlpha: прозрачность прямо в отрисовке картинки, без отдельного слоя во весь экран
                modifier = Modifier.fillMaxSize().graphicsLayer { alpha = 0.9f - dim; compositingStrategy = CompositingStrategy.ModulateAlpha },
            )
        }
        Box(
            Modifier.fillMaxSize().background(
                Brush.horizontalGradient(
                    0f to AppColors.Bg,
                    0.35f to AppColors.Bg.copy(alpha = 0.85f),
                    0.65f to AppColors.Bg.copy(alpha = 0.35f),
                    1f to Color.Transparent,
                ),
            ),
        )
        Box(
            Modifier.fillMaxSize().background(
                Brush.verticalGradient(
                    0f to Color.Transparent,
                    0.45f to AppColors.Bg.copy(alpha = 0.55f),
                    0.8f to AppColors.Bg,
                ),
            ),
        )
    }
}

/**
 * «Поля экрана» (§3.7 п.7): отступ от краёв, который AppScaffold добавляет ко всему интерфейсу.
 * Полноэкранные экраны (плеер) рисуют видео до краёв и сами отступают только оверлеем.
 */
val LocalOverscanPadding = staticCompositionLocalOf { DpSize(0.dp, 0.dp) }
