package com.anilibertytv.box.feature.release

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Icon
import androidx.tv.material3.LocalContentColor
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import com.anilibertytv.box.R
import com.anilibertytv.box.core.designsystem.AppButton
import com.anilibertytv.box.core.designsystem.AppColors
import com.anilibertytv.box.core.designsystem.AppIcons
import com.anilibertytv.box.core.designsystem.AppType
import com.anilibertytv.box.core.designsystem.LocalAnimationMode
import com.anilibertytv.box.core.designsystem.rich
import com.anilibertytv.box.core.designsystem.icon
import com.anilibertytv.box.core.designsystem.requestFocusAfterFrame
import com.anilibertytv.box.core.designsystem.rememberInteractions
import com.anilibertytv.box.core.util.Format
import com.anilibertytv.box.feature.common.SideSheet
import com.anilibertytv.shared.account.CollectionType
import com.anilibertytv.shared.model.ReleaseDto

/** Порядок коллекций как на сайте (макет 06). */
val CollectionOrder = listOf(
    CollectionType.Planned, CollectionType.Watching, CollectionType.Watched, CollectionType.Postponed, CollectionType.Abandoned,
)

/** Название коллекции: «Смотрю», «Запланировано»… */
@Composable
fun collectionName(t: CollectionType): String = stringResource(
    when (t) {
        CollectionType.Watching -> R.string.collection_watching
        CollectionType.Planned -> R.string.collection_planned
        CollectionType.Watched -> R.string.collection_watched
        CollectionType.Postponed -> R.string.collection_postponed
        CollectionType.Abandoned -> R.string.collection_abandoned
    },
)

private fun ReleaseDto.inCollection(t: CollectionType): Int = when (t) {
    CollectionType.Watching -> inWatching
    CollectionType.Planned -> inPlanned
    CollectionType.Watched -> inWatched
    CollectionType.Postponed -> inPostponed
    CollectionType.Abandoned -> inAbandoned
}

/**
 * ♥ со счётчиком сайта. Сердце «выпрыгивает» 1 → 1.25 → 1 только в «Полных» анимациях
 * и только при нажатии, не при открытии страницы (§3.5).
 */
@Composable
fun FavoriteButton(favorite: Boolean, count: Int, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val rich = LocalAnimationMode.current.rich
    val scale = remember { Animatable(1f) }
    val start = remember { booleanArrayOf(favorite) }
    LaunchedEffect(favorite) {
        if (favorite == start[0]) return@LaunchedEffect
        start[0] = favorite
        if (favorite && rich) {
            scale.animateTo(1.25f, tween(120))
            scale.animateTo(1f, spring(dampingRatio = 0.5f, stiffness = Spring.StiffnessMedium))
        }
    }
    AppButton(
        Format.thousands(count),
        onClick = onClick,
        icon = if (favorite) AppIcons.HeartFilled else AppIcons.Heart,
        iconTint = if (favorite) AppColors.Brand else null,
        iconModifier = Modifier.graphicsLayer { scaleX = scale.value; scaleY = scale.value },
        modifier = modifier.semantics {
            selected = favorite
        },
    )
}

/** «В коллекцию ▾» или «▶ Смотрю ▾». */
@Composable
fun CollectionButton(current: CollectionType?, onClick: () -> Unit, modifier: Modifier = Modifier) {
    AppButton(
        if (current == null) stringResource(R.string.release_collection_add) else collectionName(current),
        onClick = onClick,
        icon = current?.icon ?: AppIcons.Bookmark,
        trailingIcon = AppIcons.ChevronDown,
        shrink = true,
        modifier = modifier,
    )
}

/** «☆ Оценить» или «★ 8 — ваша оценка». */
@Composable
fun RateButton(rating: Int?, onClick: () -> Unit, modifier: Modifier = Modifier) {
    AppButton(
        if (rating == null) stringResource(R.string.release_rate) else stringResource(R.string.release_your_rating, rating),
        onClick = onClick,
        icon = if (rating == null) AppIcons.Star else AppIcons.StarFilled,
        iconTint = if (rating == null) null else AppColors.Star,
        modifier = modifier,
    )
}

/** «Добавить в коллекцию» (макет 06): пять коллекций с числом зрителей, ✓ у текущей, «Убрать». */
@Composable
fun CollectionSheet(release: ReleaseDto, current: CollectionType?, onPick: (CollectionType?) -> Unit, onClose: () -> Unit) {
    val focus = remember { FocusRequester() }
    SideSheet(
        title = stringResource(R.string.collection_sheet_title),
        onClose = onClose,
        footer = if (current == null) null else {
            {
                SheetRow(
                    icon = AppIcons.Close,
                    title = stringResource(R.string.collection_remove),
                    tint = AppColors.BrandSoft,
                    onClick = { onPick(null) },
                )
            }
        },
    ) {
        Text(release.name.main, style = AppType.Body, color = AppColors.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.height(14.dp))
        CollectionOrder.forEach { t ->
            SheetRow(
                icon = t.icon,
                title = collectionName(t),
                count = release.inCollection(t),
                checked = t == current,
                onClick = { onPick(t) },
                modifier = if (t == (current ?: CollectionOrder.first())) Modifier.focusRequester(focus) else Modifier,
            )
            Spacer(Modifier.height(4.dp))
        }
        Spacer(Modifier.height(10.dp))
        Text(stringResource(R.string.collection_count_hint), style = AppType.Caption, color = AppColors.Faint, modifier = Modifier.padding(horizontal = 12.dp))
        LaunchedEffect(Unit) { focus.requestFocusAfterFrame() }
    }
}

@Composable
private fun SheetRow(
    icon: ImageVector,
    title: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    count: Int? = null,
    checked: Boolean = false,
    tint: Color? = null,
) {
    Surface(
        interactionSource = rememberInteractions(),
        onClick = onClick,
        modifier = modifier.fillMaxWidth().heightIn(min = 52.dp).semantics(mergeDescendants = true) {
            selected = checked
            contentDescription = title
        },
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(12.dp)),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1f),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = Color.Transparent,
            contentColor = tint ?: AppColors.Text,
            focusedContainerColor = AppColors.Text,
            focusedContentColor = AppColors.Bg,
        ),
    ) {
        Row(Modifier.heightIn(min = 52.dp).padding(horizontal = 14.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(22.dp))
            Spacer(Modifier.width(16.dp))
            Text(title, style = AppType.BodyL, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            if (count != null) {
                Text(Format.thousands(count), style = AppType.Body, color = LocalContentColor.current.copy(alpha = 0.6f), maxLines = 1)
            }
            Spacer(Modifier.width(14.dp))
            // место под ✓ есть всегда: числа стоят ровной колонкой
            Icon(AppIcons.Check, contentDescription = null, tint = if (checked) AppColors.Brand else Color.Transparent, modifier = Modifier.size(22.dp))
        }
    }
}

/** «Ваша оценка»: 10 кнопок в два ряда и «Снять оценку». */
@Composable
fun RatingSheet(current: Int?, onPick: (Int?) -> Unit, onClose: () -> Unit) {
    val focus = remember { FocusRequester() }
    val start = current ?: 10
    SideSheet(
        title = stringResource(R.string.rating_sheet_title),
        onClose = onClose,
        footer = if (current == null) null else {
            { SheetRow(icon = AppIcons.Close, title = stringResource(R.string.rating_remove), tint = AppColors.BrandSoft, onClick = { onPick(null) }) }
        },
    ) {
        Text(stringResource(R.string.rating_hint), style = AppType.Body, color = AppColors.Muted, modifier = Modifier.padding(horizontal = 4.dp))
        Spacer(Modifier.height(22.dp))
        listOf(1..5, 6..10).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.padding(horizontal = 4.dp)) {
                row.forEach { n ->
                    ScoreChip(n, selected = n == current, onClick = { onPick(n) }, modifier = if (n == start) Modifier.focusRequester(focus) else Modifier)
                }
            }
            Spacer(Modifier.height(12.dp))
        }
        LaunchedEffect(Unit) { focus.requestFocusAfterFrame() }
    }
}

@Composable
private fun ScoreChip(n: Int, selected: Boolean, onClick: () -> Unit, modifier: Modifier) {
    Surface(
        interactionSource = rememberInteractions(),
        onClick = onClick,
        modifier = modifier.size(64.dp, 56.dp).semantics { this.selected = selected },
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(12.dp)),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.08f),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = if (selected) AppColors.Brand else Color.White.copy(alpha = 0.08f),
            contentColor = AppColors.Text,
            focusedContainerColor = AppColors.Text,
            focusedContentColor = AppColors.Bg,
        ),
    ) {
        Row(Modifier.fillMaxWidth().height(56.dp), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
            Icon(AppIcons.StarFilled, contentDescription = null, tint = if (selected) LocalContentColor.current else AppColors.Star, modifier = Modifier.size(14.dp))
            Spacer(Modifier.width(4.dp))
            Text("$n", style = AppType.BodyStrong, maxLines = 1)
        }
    }
}
