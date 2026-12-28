package com.anilibertytv.box.core.designsystem

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.Hyphens
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Icon
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import com.anilibertytv.shared.model.ReleaseDto

/** Сетка постеров (каталог, поиск, расписание, жанр): зазор, при котором фокус не задевает соседа (§3.2). */
object GridDimens {
    val Gap = 18.dp
    val RowGap = 22.dp
    /** Самая узкая карточка; если влезает больше колонок — их становится больше (21:9). */
    val MinCard = 96.dp
    /** Самая широкая карточка: на узкой сетке колонок меньше, но постеры не разрастаются. */
    val MaxCard = AppDimens.PosterW
    /** Запас вокруг сетки: увеличенная карточка и рамка фокуса не обрезаются. */
    val FocusRoom = 12.dp
}

/** Колонки и ширина карточки для сетки шириной [width]: не меньше [minColumns] колонок (§4.7: «5 в ряд»). */
fun gridLayout(width: Dp, minColumns: Int, gap: Dp = GridDimens.Gap, minCard: Dp = GridDimens.MinCard): Pair<Int, Dp> {
    val fit = ((width + gap) / (minCard + gap)).toInt()
    val cols = maxOf(minColumns, fit, 1)
    val card = ((width - gap * (cols - 1)) / cols).coerceAtMost(GridDimens.MaxCard)
    return cols to card
}

/** «2027 • ТВ» под постером. */
fun ReleaseDto.yearAndType(): String = listOfNotNull(year?.toString(), type?.description).joinToString(" • ")

/**
 * Постер в сетке (макеты 15, 16, 19): картинка 132:190 с рейтингом и плашкой, под ней год и тип
 * и название в две строки. Ширина — от сетки.
 */
@Composable
fun GridPoster(
    title: String,
    poster: String?,
    width: Dp,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    rating: Double? = null,
    meta: String? = null,
    label: List<String> = emptyList(),
    isNew: Boolean = false,
    onFocused: () -> Unit = {},
    metaAccent: Boolean = false,
    metaShort: String? = null,
    metaTiny: String? = null,
    /** Вторая строка под [meta], от длинного к короткому: «вчера в 00:11» → «вчера». */
    metaSub: List<String> = emptyList(),
    releaseId: Int = 0,
    newEpisode: Boolean = false,
    progress: Float? = null,
) {
    val shape = RoundedCornerShape(AppDimens.RadiusCard)
    val interaction = rememberInteractions()
    val height = width * (AppDimens.PosterH / AppDimens.PosterW)
    val focused = remember { mutableStateOf(false) }
    Column(modifier.width(width)) {
        Surface(
            onClick = onClick,
            interactionSource = interaction,
            modifier = Modifier
                .size(width, height)
                .onFocusChanged { focused.value = it.isFocused; if (it.isFocused) onFocused() }
                .tvFocus(FocusScale.Poster, shape, interaction = interaction, decor = title.hashCode())
                .semantics { contentDescription = listOfNotNull(title, meta).joinToString(", ") },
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
                if (isNew) NewBadge(Modifier.align(Alignment.TopStart).padding(6.dp))
                PosterCorner(rating, releaseId, Modifier.align(Alignment.TopEnd).padding(6.dp))
                if (progress != null) ProgressLine(progress, Modifier.align(Alignment.BottomCenter))
                if (newEpisode) NewEpisodeBadge(Modifier.align(Alignment.BottomStart).padding(start = 6.dp, end = 6.dp, bottom = 14.dp), width - 12.dp)
                if (label.isNotEmpty()) {
                    ImageChip(label, Modifier.align(Alignment.BottomStart).padding(6.dp), maxWidth = width - 12.dp)
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        if (!meta.isNullOrEmpty()) {
            // [metaAccent] — новость (в расписании «7 эпизод» вышел), brand-soft и жирнее
            // [metaShort] — короче, если полная подпись не влезает («Ждём 11-й из 24» → «Ждём 11-й»), [metaTiny] — ещё короче
            FitText(
                listOfNotNull(meta, metaShort, metaTiny),
                style = if (metaAccent) AppType.Caption.copy(fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold) else AppType.Caption,
                color = if (metaAccent) AppColors.BrandSoft else AppColors.Faint,
            )
            if (metaSub.isNotEmpty()) FitText(metaSub, style = AppType.Caption, color = AppColors.Faint)
            Spacer(Modifier.height(2.dp))
        }
        // узкая колонка: длинные слова переносим по слогам, а не рвём посреди
        RunningTitle(title, active = { focused.value }, style = AppType.BodyStrong.copy(hyphens = Hyphens.Auto, lineBreak = LineBreak.Paragraph), maxLines = 2)
    }
}

/**
 * Чип фильтра (макет 15): выбранный — тёмно-красный с красной обводкой, как на сайте; в фокусе
 * любой чип белый с тёмным текстом. [trailing] — «×» у активных фильтров, «›» у ссылок на панель.
 */
@Composable
fun FilterChip(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    leading: ImageVector? = null,
    trailing: ImageVector? = null,
    trailingText: String? = null,
    fill: Boolean = false,
) {
    val shape = RoundedCornerShape(50)
    Surface(
        interactionSource = rememberInteractions(),
        onClick = onClick,
        modifier = modifier
            .heightIn(min = 36.dp)
            .semantics { this.selected = selected },
        shape = ClickableSurfaceDefaults.shape(shape),
        scale = ClickableSurfaceDefaults.scale(focusedScale = FocusScale.Button),
        border = ClickableSurfaceDefaults.border(
            border = Border(BorderStroke(1.5.dp, if (selected) AppColors.Brand else AppColors.Border), shape = shape),
            focusedBorder = Border(BorderStroke(1.5.dp, Color.White), shape = shape),
            pressedBorder = Border(BorderStroke(1.5.dp, Color.White), shape = shape),
        ),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = if (selected) AppColors.Brand.copy(alpha = 0.18f) else AppColors.Fill,
            contentColor = AppColors.Text,
            focusedContainerColor = Color.White,
            focusedContentColor = AppColors.Bg,
            pressedContainerColor = Color.White,
            pressedContentColor = AppColors.Bg,
        ),
    ) {
        // текст по центру: растянутый чип (ряд фильтров во всю ширину) не прижимает подпись влево
        Row(
            // высота чипа — и у строки: иначе Surface кладёт её к верху, и текст стоит выше середины
            (if (fill) Modifier.fillMaxWidth() else Modifier).heightIn(min = 36.dp).padding(horizontal = 15.dp, vertical = 7.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (leading != null) {
                Icon(leading, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
            }
            Text(text, style = AppType.Label, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center, modifier = (if (fill) Modifier.weight(1f, fill = false) else Modifier).widthIn(max = 360.dp))
            if (trailingText != null) {
                Spacer(Modifier.width(8.dp))
                Text(trailingText, style = AppType.Label, maxLines = 1)
            }
            if (trailing != null) {
                Spacer(Modifier.width(8.dp))
                Icon(trailing, contentDescription = null, modifier = Modifier.size(16.dp))
            }
        }
    }
}


/**
 * Ряды чипов по ширине (панель фильтров): в ряд входят целые чипы, а оставшееся место поровну
 * делится между ними — ряды ровные с обоих краёв, подписи по центру. Стандартный FlowRow с weight
 * раскладывал по самому длинному слову и сжимал «Боевые искусства» до «Боевые …».
 */
@Composable
fun JustifiedFlow(
    modifier: Modifier = Modifier,
    spacing: Dp = 10.dp,
    rowSpacing: Dp = 10.dp,
    content: @Composable () -> Unit,
) {
    androidx.compose.ui.layout.Layout(content, modifier) { measurables, c ->
        val gap = spacing.roundToPx()
        val rowGap = rowSpacing.roundToPx()
        val maxW = if (c.hasBoundedWidth) c.maxWidth else measurables.sumOf { it.maxIntrinsicWidth(androidx.compose.ui.unit.Constraints.Infinity) + gap }
        val natural = measurables.map { it.maxIntrinsicWidth(androidx.compose.ui.unit.Constraints.Infinity).coerceAtMost(maxW) }
        val rows = mutableListOf<MutableList<Int>>()
        var used = 0
        natural.forEachIndexed { i, w ->
            val row = rows.lastOrNull()
            if (row == null || used + gap + w > maxW) {
                rows += mutableListOf(i)
                used = w
            } else {
                row += i
                used += gap + w
            }
        }
        val placed = rows.map { row ->
            val free = maxW - row.sumOf { natural[it] } - gap * (row.size - 1)
            row.mapIndexed { k, i ->
                val extra = free / row.size + if (k < free % row.size) 1 else 0
                val w = natural[i] + extra.coerceAtLeast(0)
                measurables[i].measure(androidx.compose.ui.unit.Constraints.fixedWidth(w).copy(minHeight = 0, maxHeight = androidx.compose.ui.unit.Constraints.Infinity))
            }
        }
        val heights = placed.map { r -> r.maxOf { it.height } }
        val total = heights.sum() + rowGap * (heights.size - 1).coerceAtLeast(0)
        layout(maxW, total.coerceAtLeast(0)) {
            var y = 0
            placed.forEachIndexed { r, row ->
                var x = 0
                row.forEach { p ->
                    p.place(x, y + (heights[r] - p.height) / 2)
                    x += p.width + gap
                }
                y += heights[r] + rowGap
            }
        }
    }
}

private val EdgeOut = listOf(Color.Black, Color.Transparent)
private val EdgeIn = listOf(Color.Transparent, Color.Black)

/** Плавное затухание краёв горизонтального ряда, если в ту сторону есть ещё элементы. */
fun Modifier.edgeFade(state: androidx.compose.foundation.gestures.ScrollableState, width: androidx.compose.ui.unit.Dp = 40.dp): Modifier =
    this
        .graphicsLayer { compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.Offscreen }
        // градиенты строятся один раз на размер ряда: ряд перерисовывается на каждом кадре прокрутки
        .then(Modifier.drawWithCache {
            val w = width.toPx()
            val end = androidx.compose.ui.graphics.Brush.horizontalGradient(EdgeOut, startX = size.width - w, endX = size.width)
            val start = androidx.compose.ui.graphics.Brush.horizontalGradient(EdgeIn, startX = 0f, endX = w)
            onDrawWithContent {
                drawContent()
                if (state.canScrollForward) drawRect(end, blendMode = androidx.compose.ui.graphics.BlendMode.DstIn)
                if (state.canScrollBackward) drawRect(start, blendMode = androidx.compose.ui.graphics.BlendMode.DstIn)
            }
        })
