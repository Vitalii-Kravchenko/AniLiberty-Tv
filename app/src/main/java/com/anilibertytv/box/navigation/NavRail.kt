package com.anilibertytv.box.navigation

import androidx.annotation.StringRes
import com.anilibertytv.box.R
import androidx.compose.ui.res.stringResource
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.tv.material3.Icon
import androidx.tv.material3.Surface
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Text
import com.anilibertytv.box.core.designsystem.AppColors
import com.anilibertytv.box.core.designsystem.AppDimens
import com.anilibertytv.box.core.designsystem.AppIcons
import com.anilibertytv.box.core.designsystem.AppLogoBadge
import com.anilibertytv.box.core.designsystem.AppType
import com.anilibertytv.box.core.designsystem.Motion
import com.anilibertytv.box.core.designsystem.NewDot

/** Пункты бокового меню — как на сайте и в макетах. */
enum class RailItem(@StringRes val label: Int, val icon: ImageVector, val route: Any) {
    Search(R.string.rail_search, AppIcons.Search, SearchRoute),
    Home(R.string.rail_home, AppIcons.Home, HomeRoute),
    Catalog(R.string.rail_catalog, AppIcons.Catalog, CatalogRoute),
    Schedule(R.string.rail_schedule, AppIcons.Schedule, ScheduleRoute),
    My(R.string.rail_my, AppIcons.Heart, MyRoute),
    Genres(R.string.rail_genres, AppIcons.Genres, GenresRoute),
    Settings(R.string.rail_settings, AppIcons.Settings, SettingsRoute),
}

/**
 * Боковое меню (PLAN §3.3): свёрнуто — 72 dp с иконками; когда фокус в меню, панель 240 dp
 * с подписями появляется поверх контента. Ширина не анимируется, проявляются только фон и подписи
 * (PLAN §3.5). Когда меню свёрнуто, пункты занимают ровно 72 dp, чтобы не мешать поиску фокуса.
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun NavRail(
    selected: RailItem?,
    onSelect: (RailItem) -> Unit,
    modifier: Modifier = Modifier,
    forceExpanded: Boolean = false,
    dotOn: RailItem? = null,
    onLogoPlaced: (Rect) -> Unit = {},
    logoHidden: Boolean = false,
) {
    var hasFocus by remember { mutableStateOf(false) }
    val expanded = hasFocus || forceExpanded
    val reveal by animateFloatAsState(if (expanded) 1f else 0f, tween(Motion.Short, easing = Motion.Standard), label = "railReveal")
    val selectedRequester = remember { FocusRequester() }

    Box(modifier.fillMaxHeight().zIndex(10f)) {
        // фон: узкая полоса всегда, широкая панель проявляется при фокусе
        Box(Modifier.fillMaxHeight().width(AppDimens.RailCollapsed).background(AppColors.Bg))
        Box(
            Modifier
                .fillMaxHeight()
                .width(AppDimens.RailExpanded + 96.dp)
                .alpha(reveal)
                .background(
                    Brush.horizontalGradient(
                        0f to AppColors.Surface,
                        0.7f to AppColors.Surface,
                        1f to Color.Transparent,
                    ),
                ),
        )

        Column(
            Modifier
                .fillMaxHeight()
                .padding(vertical = AppDimens.SafeV),
        ) {
            // границы значка нужны заставке: логотип приземляется точно на него (§4.1 п.9)
            AppLogoBadge(size = 36.dp, modifier = Modifier.padding(start = 18.dp).onGloballyPositioned { onLogoPlaced(it.boundsInRoot()) }.alpha(if (logoHidden) 0f else 1f))
            Spacer(Modifier.height(40.dp))
            Column(
                Modifier
                    .onFocusChanged { hasFocus = it.hasFocus }
                    .focusRestorer(selectedRequester)
                    .focusGroup(),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                RailItem.entries.forEach { item ->
                    RailButton(
                        item = item,
                        isSelected = item == selected,
                        dot = item == dotOn,
                        expanded = expanded,
                        labelAlpha = reveal,
                        onClick = { onSelect(item) },
                        modifier = if (item == (selected ?: RailItem.Home)) Modifier.focusRequester(selectedRequester) else Modifier,
                    )
                }
            }
        }
    }
}

@Composable
private fun RailButton(
    item: RailItem,
    isSelected: Boolean,
    dot: Boolean,
    expanded: Boolean,
    labelAlpha: Float,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(modifier.height(48.dp)) {
        // красная метка текущего раздела у левого края
        if (isSelected) {
            Box(
                Modifier
                    .offset(x = 0.dp)
                    .width(4.dp)
                    .height(32.dp)
                    .align(Alignment.CenterStart)
                    .clip(RoundedCornerShape(topEnd = 2.dp, bottomEnd = 2.dp))
                    .background(AppColors.Brand),
            )
        }
        Surface(
            onClick = onClick,
            modifier = Modifier
                .padding(start = 12.dp)
                .width(if (expanded) AppDimens.RailExpanded - 24.dp else 48.dp)
                .height(48.dp),
            shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(12.dp)),
            colors = ClickableSurfaceDefaults.colors(
                containerColor = Color.Transparent,
                contentColor = if (isSelected) AppColors.Text else AppColors.Faint,
                focusedContainerColor = Color.White,
                focusedContentColor = AppColors.Bg,
            ),
            scale = ClickableSurfaceDefaults.scale(focusedScale = 1f),
        ) {
            Row(Modifier.padding(start = 12.dp).fillMaxHeight(), verticalAlignment = Alignment.CenterVertically) {
                Box {
                    Icon(item.icon, contentDescription = stringResource(item.label), modifier = Modifier.size(24.dp))
                    // красная точка: есть обновление приложения (§6.9)
                    if (dot) NewDot(Modifier.align(Alignment.TopEnd).offset(x = 4.dp, y = (-3).dp))
                }
                if (expanded) {
                    Text(
                        stringResource(item.label),
                        style = AppType.Label.copy(fontSize = AppType.BodyL.fontSize),
                        maxLines = 1,
                        modifier = Modifier.padding(start = 20.dp).alpha(labelAlpha),
                    )
                }
            }
        }
    }
}
