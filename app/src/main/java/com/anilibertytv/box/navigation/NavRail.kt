package com.anilibertytv.box.navigation

import androidx.compose.ui.focus.focusProperties
import androidx.annotation.StringRes
import com.anilibertytv.box.R
import androidx.compose.ui.res.stringResource
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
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
import com.anilibertytv.box.core.designsystem.rememberInteractions
import kotlin.math.roundToInt

/** Пункты бокового меню — как на сайте и в макетах. */
enum class RailItem(@StringRes val label: Int, val icon: ImageVector, val route: Any) {
    Search(R.string.rail_search, AppIcons.Search, SearchRoute),
    Home(R.string.rail_home, AppIcons.Home, HomeRoute),
    Catalog(R.string.rail_catalog, AppIcons.Catalog, CatalogRoute),
    Schedule(R.string.rail_schedule, AppIcons.Schedule, ScheduleRoute),
    My(R.string.rail_my, AppIcons.Heart, MyRoute),
    Genres(R.string.rail_genres, AppIcons.Genres, GenresRoute),
    Settings(R.string.rail_settings, AppIcons.Settings, SettingsRoute),

    /** Внизу меню: у гостя «Войти», у вошедшего — аватар и профиль (§4.2). Маршрут выбирает AppRoot. */
    Account(R.string.screen_profile, AppIcons.User, ProfileRoute),
}

/** Что показать внизу меню: «Войти» или аватар с ником. */
@androidx.compose.runtime.Immutable
data class RailAccount(val signedIn: Boolean, val name: String = "", val avatar: (@Composable (androidx.compose.ui.unit.Dp) -> Unit)? = null)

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
    account: RailAccount = RailAccount(signedIn = false),
    focusable: Boolean = true,
    /** Проверяется в момент, когда фокус идёт в меню, — без пересборки. */
    takesFocus: () -> Boolean = { true },
) {
    var hasFocus by remember { mutableStateOf(false) }
    val lock = Modifier.focusProperties { canFocus = focusable && takesFocus() }
    val expanded = hasFocus || forceExpanded
    // проявление читается только при рисовании: в композиции оно пересобирало меню на каждом кадре
    val revealState = animateFloatAsState(if (expanded) 1f else 0f, tween(Motion.Short, easing = Motion.Standard), label = "railReveal")
    val reveal = remember(revealState) { { revealState.value } }
    val selectedRequester = remember { FocusRequester() }

    Box(modifier.fillMaxHeight().zIndex(10f)) {
        // фон: узкая полоса всегда, широкая панель проявляется при фокусе
        Box(Modifier.fillMaxHeight().width(AppDimens.RailCollapsed).background(AppColors.Bg))
        Box(
            Modifier
                .fillMaxHeight()
                .width(RailFadeEnd)
                // прозрачность — сразу в кисти, без отдельного слоя в пол-экрана
                .graphicsLayer { alpha = reveal(); compositingStrategy = CompositingStrategy.ModulateAlpha }
                .railFade(),
        )

        BoxWithConstraints(Modifier.fillMaxHeight()) {
        // семь пунктов, логотип и аватар внизу должны поместиться и при «Полях экрана» 5%:
        // если высоты мало, отступы и высота пунктов уменьшаются (не меньше 40 dp)
        val free = maxHeight - AppDimens.SafeV * 2 - 36.dp - AccountH - 8.dp
        val compact = free < 40.dp + 48.dp * 7 + 6.dp * 6
        val topGap = if (compact) 16.dp else 40.dp
        val gap = if (compact) 4.dp else 6.dp
        val itemH = if (compact) ((free - topGap - gap * 6) / 7).coerceIn(40.dp, 48.dp) else 48.dp
        Column(
            Modifier
                .fillMaxHeight()
                .padding(vertical = AppDimens.SafeV),
        ) {
            // границы значка нужны заставке: логотип приземляется точно на него (§4.1 п.9)
            AppLogoBadge(size = 36.dp, modifier = Modifier.padding(start = 18.dp).onGloballyPositioned { onLogoPlaced(it.boundsInRoot()) }.alpha(if (logoHidden) 0f else 1f))
            Spacer(Modifier.height(topGap))
            Column(
                Modifier
                    .weight(1f)
                    .onFocusChanged { hasFocus = it.hasFocus }
                    .focusRestorer(selectedRequester)
                    .focusGroup(),
                verticalArrangement = Arrangement.spacedBy(gap),
            ) {
                RailItem.entries.filter { it != RailItem.Account }.forEach { item ->
                    RailButton(
                        item = item,
                        isSelected = item == selected,
                        dot = item == dotOn,
                        expanded = expanded,
                        labelAlpha = reveal,
                        onClick = { onSelect(item) },
                        height = itemH,
                        modifier = if (item == (selected ?: RailItem.Home)) Modifier.focusRequester(selectedRequester) else Modifier,
                        lock = lock,
                    )
                }
                Spacer(Modifier.weight(1f))
                AccountButton(
                    account = account,
                    isSelected = selected == RailItem.Account,
                    expanded = expanded,
                    labelAlpha = reveal,
                    onClick = { onSelect(RailItem.Account) },
                    modifier = if (selected == RailItem.Account) Modifier.focusRequester(selectedRequester) else Modifier,
                    lock = lock,
                )
            }
        }
        }
    }
}

/** Под пунктами меню фон сплошной, дальше растворяется до [RailFadeEnd]. */
private val RailSolid = 200.dp
internal val RailFadeEnd = 560.dp

/**
 * Фон раскрытого меню. Цвет — как у страницы: светлее её меню читалось полосой с краем. Растворяется плавно с обоих
 * концов: у прямого градиента глаз видит линию там, где цвет начинает меняться.
 *
 * Растворение — два градиента встык, а не один длинный: когда отрезков больше восьми, Android рисует градиент другой
 * программой видеокарты, с выбором цвета по номеру из таблицы. Видеодрайвер эмулятора на ней падал целиком, и на
 * дешёвых приставках драйверы не лучше. Прямоугольники не перекрываются: меню проявляется прозрачностью каждого из них.
 */
internal fun Modifier.railFade(): Modifier = drawWithCache {
    val solid = RailSolid.toPx().roundToInt().toFloat()
    val middle = ((solid + size.width) / 2).roundToInt().toFloat()
    fun part(first: Int, from: Float, to: Float) = Brush.horizontalGradient(
        *Array(FADE_HALF + 1) { i ->
            val t = (first + i) / (2f * FADE_HALF)
            i.toFloat() / FADE_HALF to AppColors.Bg.copy(alpha = 1f - t * t * t * (t * (6f * t - 15f) + 10f))
        },
        startX = from, endX = to,
    )
    val near = part(0, solid, middle)
    val far = part(FADE_HALF, middle, size.width)
    onDrawBehind {
        drawRect(AppColors.Bg, size = Size(solid, size.height))
        drawRect(near, Offset(solid, 0f), Size(middle - solid, size.height))
        drawRect(far, Offset(middle, 0f), Size(size.width - middle, size.height))
    }
}

/** Отрезков в половине растворения: не больше восьми, см. [railFade]. */
private const val FADE_HALF = 8

/** Высота нижнего пункта «Войти» / аватар. */
private val AccountH = 48.dp

@Composable
private fun RailButton(
    item: RailItem,
    isSelected: Boolean,
    dot: Boolean,
    expanded: Boolean,
    labelAlpha: () -> Float,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    height: androidx.compose.ui.unit.Dp = 48.dp,
    lock: Modifier = Modifier,
) {
    Box(modifier.height(height)) {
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
            interactionSource = rememberInteractions(),
            onClick = onClick,
            modifier = lock
                .padding(start = 12.dp)
                .width(if (expanded) AppDimens.RailExpanded - 24.dp else 48.dp)
                .height(height),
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
                        modifier = Modifier.padding(start = 20.dp).graphicsLayer { alpha = labelAlpha() },
                    )
                }
            }
        }
    }
}

/**
 * Нижний пункт меню (макеты 01, 25, 43): у гостя круглый значок профиля и «Войти · код с телефона
 * или пароль», у вошедшего — аватар и ник. Размер не меняется при фокусе — только подсветка.
 */
@Composable
private fun AccountButton(
    account: RailAccount,
    isSelected: Boolean,
    expanded: Boolean,
    labelAlpha: () -> Float,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    lock: Modifier = Modifier,
) {
    val title = if (account.signedIn) account.name.ifEmpty { stringResource(R.string.screen_profile) } else stringResource(R.string.rail_login)
    Box(modifier.height(AccountH)) {
        if (isSelected) {
            Box(
                Modifier
                    .width(4.dp)
                    .height(32.dp)
                    .align(Alignment.CenterStart)
                    .clip(RoundedCornerShape(topEnd = 2.dp, bottomEnd = 2.dp))
                    .background(AppColors.Brand),
            )
        }
        Surface(
            interactionSource = rememberInteractions(),
            onClick = onClick,
            modifier = lock
                .padding(start = 8.dp)
                .width(if (expanded) AppDimens.RailExpanded - 16.dp else 56.dp)
                .height(AccountH),
            shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(24.dp)),
            colors = ClickableSurfaceDefaults.colors(
                containerColor = Color.Transparent,
                contentColor = if (isSelected) AppColors.Text else AppColors.Faint,
                focusedContainerColor = Color.White,
                focusedContentColor = AppColors.Bg,
            ),
            scale = ClickableSurfaceDefaults.scale(focusedScale = 1f),
        ) {
            Row(Modifier.padding(start = 6.dp).fillMaxHeight(), verticalAlignment = Alignment.CenterVertically) {
                val avatar = account.avatar
                if (account.signedIn && avatar != null) {
                    avatar(40.dp)
                } else {
                    Box(
                        Modifier.size(40.dp).clip(CircleShape).background(AppColors.Elevated),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(AppIcons.User, contentDescription = title, tint = AppColors.Text, modifier = Modifier.size(22.dp))
                    }
                }
                if (expanded) {
                    Column(Modifier.padding(start = 12.dp, end = 12.dp).graphicsLayer { alpha = labelAlpha() }) {
                        Text(title, style = AppType.Label.copy(fontSize = AppType.BodyL.fontSize), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (!account.signedIn) {
                            Text(
                                stringResource(R.string.rail_login_sub),
                                style = AppType.Caption,
                                color = androidx.tv.material3.LocalContentColor.current.copy(alpha = 0.7f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }
    }
}
