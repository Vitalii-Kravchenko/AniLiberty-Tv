package com.anilibertytv.box.core.designsystem

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.anilibertytv.box.R
import androidx.tv.material3.Icon
import com.anilibertytv.shared.account.CollectionType

/**
 * Избранное и коллекции зрителя для значков на постерах (PLAN §4.3, §10.1): корень кладёт сюда
 * состояние из LibraryRepository. Гость и тесты без аккаунта — `null`, значков нет.
 */
@Stable
class LibraryMarks(
    val favorites: State<Set<Int>>,
    val collections: State<Map<Int, CollectionType>>,
)

val LocalLibraryMarks = staticCompositionLocalOf<LibraryMarks?> { null }

/** Значок коллекции: ▶ смотрю, 🔖 запланировано, 👁 просмотрено, 🕓 отложено, ✕ брошено. */
val CollectionType.icon: ImageVector
    get() = when (this) {
        CollectionType.Watching -> AppIcons.Play
        CollectionType.Planned -> AppIcons.Bookmark
        CollectionType.Watched -> AppIcons.Eye
        CollectionType.Postponed -> AppIcons.Clock
        CollectionType.Abandoned -> AppIcons.Close
    }

/**
 * Рейтинг и под ним значки ♥ и коллекции в правом верхнем углу постера. Значки читают состояние
 * через derivedStateOf: при изменении избранного перерисовываются только карточки, у которых
 * значок действительно поменялся, а не весь ряд. Без анимации — их десятки на экране (§3.5).
 */
@Composable
fun PosterCorner(rating: Double?, releaseId: Int, modifier: Modifier = Modifier) {
    Column(modifier, horizontalAlignment = Alignment.End) {
        if (rating != null && rating > 0) RatingBadge(rating)
        if (releaseId > 0) PosterMarks(releaseId, top = if (rating != null && rating > 0) 6.dp else 0.dp)
    }
}

@Composable
private fun PosterMarks(releaseId: Int, top: Dp) {
    val marks = LocalLibraryMarks.current ?: return
    val fav by remember(marks, releaseId) { derivedStateOf { releaseId in marks.favorites.value } }
    val col by remember(marks, releaseId) { derivedStateOf { marks.collections.value[releaseId] } }
    if (!fav && col == null) return
    Spacer(Modifier.height(top))
    Column(verticalArrangement = Arrangement.spacedBy(6.dp), horizontalAlignment = Alignment.End) {
        if (fav) MarkCircle(AppIcons.HeartFilled, AppColors.Brand)
        col?.let { MarkCircle(it.icon, Color.White) }
    }
}

@Composable
private fun MarkCircle(icon: ImageVector, tint: Color) {
    Box(
        Modifier.size(24.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.72f)),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(13.dp)) }
}

/**
 * Зелёный бейдж «НОВАЯ СЕРИЯ» внизу постера («Моё», «Вышли новые серии»): вышла серия новее
 * последней просмотренной. Если не влезает в ширину постера — «НОВАЯ» (§3.7 п.8).
 */
@Composable
fun NewEpisodeBadge(modifier: Modifier = Modifier, maxWidth: Dp) {
    Box(
        modifier
            .widthIn(max = maxWidth)
            .clip(RoundedCornerShape(6.dp))
            .background(AppColors.Success)
            .padding(horizontal = 6.dp, vertical = 3.dp),
    ) {
        FitText(
            listOf(
                stringResource(R.string.badge_new_episode),
                stringResource(R.string.badge_new_episode_short),
            ),
            AppType.Overline.copy(fontSize = badgeSp(11f, 1f), lineHeight = badgeSp(14f, 1f)),
            Color.White,
            maxWidth = maxWidth - 12.dp,
        )
    }
}
