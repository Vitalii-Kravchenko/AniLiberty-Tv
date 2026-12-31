package com.anilibertytv.box.feature.team

import com.anilibertytv.box.feature.common.StartOver
import androidx.compose.ui.draw.alpha
import com.anilibertytv.box.feature.common.rememberTvGridState
import com.anilibertytv.box.feature.common.keepErrorWhileLoading
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Icon
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import com.anilibertytv.box.R
import com.anilibertytv.box.core.data.ContentRepository
import com.anilibertytv.box.core.designsystem.AppButton
import com.anilibertytv.box.core.designsystem.AppColors
import com.anilibertytv.box.core.designsystem.AppDimens
import com.anilibertytv.box.core.designsystem.AppIcons
import com.anilibertytv.box.core.designsystem.AppType
import com.anilibertytv.box.core.designsystem.FilterChip
import com.anilibertytv.box.core.designsystem.FocusScale
import com.anilibertytv.box.core.designsystem.EdgeScroll
import com.anilibertytv.box.core.designsystem.GridDimens
import com.anilibertytv.box.core.designsystem.InitialAvatar
import com.anilibertytv.box.core.designsystem.Skeleton
import com.anilibertytv.box.core.designsystem.edgeFade
import com.anilibertytv.box.core.designsystem.requestFocusAfterFrame
import com.anilibertytv.box.core.designsystem.tvFocus
import com.anilibertytv.box.core.designsystem.rememberInteractions
import com.anilibertytv.box.core.util.UiState
import com.anilibertytv.box.feature.common.ErrorState
import com.anilibertytv.box.feature.common.SideSheet
import com.anilibertytv.box.feature.seasonal.cardRaise
import com.anilibertytv.box.feature.seasonal.cardRoom
import com.anilibertytv.box.feature.seasonal.raised
import com.anilibertytv.shared.model.MemberDto
import com.anilibertytv.shared.model.TeamUserDto
import com.anilibertytv.shared.team.TeamDirectory
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

/** Команда AniLiberty (§4.14): лиги, роли, участники — кеш на сутки в [ContentRepository]. */
@HiltViewModel
class TeamViewModel @Inject constructor(private val content: ContentRepository) : ViewModel() {
    private val _state = MutableStateFlow<UiState<TeamDirectory>>(UiState.Loading)
    val state: StateFlow<UiState<TeamDirectory>> = _state.asStateFlow()

    private var loading: Job? = null

    init { load() }

    fun load() {
        _state.value = UiState.Loading
        // новый запрос важнее прежнего: тот мог зависнуть без сети и упасть позже — уже после удачного ответа
        loading?.cancel()
        loading = viewModelScope.launch {
            _state.value = try {
                UiState.Content(content.team())
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                UiState.Error(e.message ?: e::class.simpleName.orEmpty())
            }
        }
    }
}

@Composable
fun TeamScreen(viewModel: TeamViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    TeamContent(state, viewModel::load)
}

/** Ключ вкладки «Все». */
private const val ALL = "all"

/**
 * Команда AniLiberty (макет 21): вкладки-лиги со счётчиками (вкладка меняется, как только на
 * неё встаёт фокус), справа «Все роли ▾», ниже плитки 6 в ряд: инициал, ник, первая роль «+N»,
 * «Стажёр» и «В отпуске».
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun TeamContent(state: UiState<TeamDirectory>, onRetry: () -> Unit) {
    var team by rememberSaveable { mutableStateOf(ALL) }
    var role by rememberSaveable { mutableStateOf<String?>(null) }
    var rolesOpen by remember { mutableStateOf(false) }
    // открытая вкладка: после закрытия приложения системой экран собирается заново, а вкладка — прежняя
    val openTab = remember { FocusRequester() }
    val tabs = rememberLazyListState()
    val grid = rememberTvGridState()
    val dir = (state as? UiState.Content)?.data

    LaunchedEffect(dir != null) { if (dir != null) openTab.requestFocusAfterFrame() }
    StartOver(grid, "$team $role")

    Column(Modifier.fillMaxSize().padding(top = AppDimens.SafeV + 8.dp)) {
        Row(Modifier.padding(start = 40.dp, end = AppDimens.SafeH), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.team_title), style = AppType.H1, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            if (dir != null && dir.roles.isNotEmpty()) {
                Spacer(Modifier.width(16.dp))
                val roleName = dir.roles.firstOrNull { it.id == role }?.title ?: stringResource(R.string.team_all_roles)
                FilterChip(roleName, selected = role != null, onClick = { rolesOpen = true }, trailing = AppIcons.ChevronDown)
            }
        }
        Spacer(Modifier.height(14.dp))
        when (val state = state.keepErrorWhileLoading()) {
            is UiState.Content -> {
                val d = state.data
                LazyRow(
                    state = tabs,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    contentPadding = PaddingValues(start = 36.dp, end = AppDimens.SafeH, top = 6.dp, bottom = 6.dp),
                    modifier = Modifier.fillMaxWidth().edgeFade(tabs).focusRestorer(openTab).focusGroup(),
                ) {
                    item(key = ALL) {
                        FilterChip(
                            stringResource(R.string.team_all), selected = team == ALL, onClick = { team = ALL },
                            trailingText = d.count(null, role).toString(),
                            modifier = (if (team == ALL) Modifier.focusRequester(openTab) else Modifier).onFocusChanged { if (it.isFocused) team = ALL },
                        )
                    }
                    items(d.teams, key = { it.id }) { t ->
                        FilterChip(
                            t.title, selected = team == t.id, onClick = { team = t.id },
                            trailingText = d.count(t.id, role).toString(),
                            modifier = (if (team == t.id) Modifier.focusRequester(openTab) else Modifier).onFocusChanged { if (it.isFocused) team = t.id },
                        )
                    }
                }
                Spacer(Modifier.height(4.dp))
                val users = d.filter(team.takeIf { it != ALL }, role)
                if (users.isEmpty()) {
                    Text(stringResource(R.string.team_empty), style = AppType.BodyL, color = AppColors.Muted, modifier = Modifier.padding(start = 40.dp, top = 32.dp))
                } else {
                    val large = LocalDensity.current.fontScale > 1.15f
                    // целыми рядами, как все сетки: наверху нет полплитки под вкладками, а над плиткой — место под фигурку
                    EdgeScroll(top = cardRoom(), bottom = GridDimens.FocusRoom, alignRows = true, grid = grid) {
                        LazyVerticalGrid(
                            columns = GridCells.Fixed(if (large) 5 else 6),
                            state = grid,
                            contentPadding = PaddingValues(start = 40.dp, end = AppDimens.SafeH, top = cardRoom(), bottom = AppDimens.SafeV + 24.dp),
                            // фокус увеличивает плитку на 6%: при зазоре 16 dp до соседа остаётся ≥12 dp
                            horizontalArrangement = Arrangement.spacedBy(16.dp),
                            // и фигурке на плитке — место до ряда выше
                            verticalArrangement = Arrangement.spacedBy(maxOf(16.dp, cardRoom())),
                            modifier = Modifier.raised(cardRaise()),
                        ) {
                            items(users, key = { it.id }) { u -> TeamTile(u, onClick = {}) }
                        }
                    }
                }
            }
            is UiState.Error -> ErrorState(stringResource(R.string.team_error_title), stringResource(R.string.catalog_offline_text), onRetry, details = state.message)
            else -> Row(Modifier.padding(start = 40.dp, top = 54.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                repeat(6) { Skeleton(Modifier.size(120.dp, 128.dp)) }
            }
        }
    }

    if (rolesOpen && dir != null) {
        RolesSheet(dir, role, onPick = { role = it; rolesOpen = false }, onClose = { rolesOpen = false })
    }
}

/** «Все роли ▾»: список ролей с числом участников; выбор сразу закрывает панель. */
@Composable
private fun RolesSheet(dir: TeamDirectory, current: String?, onPick: (String?) -> Unit, onClose: () -> Unit) {
    val focus = remember { FocusRequester() }
    SideSheet(stringResource(R.string.team_roles_title), onClose, width = 420.dp) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(
                stringResource(R.string.team_all_roles), selected = current == null, onClick = { onPick(null) }, fill = true,
                trailingText = dir.users.size.toString(),
                modifier = Modifier.fillMaxWidth().then(if (current == null) Modifier.focusRequester(focus) else Modifier),
            )
            dir.roles.forEach { r ->
                FilterChip(
                    r.title, selected = current == r.id, onClick = { onPick(r.id) }, fill = true,
                    trailingText = dir.count(null, r.id).toString(),
                    modifier = Modifier.fillMaxWidth().then(if (current == r.id) Modifier.focusRequester(focus) else Modifier),
                )
            }
        }
        LaunchedEffect(Unit) { focus.requestFocusAfterFrame() }
    }
}

/** «Актёр», «Дизайнер +2». */
@Composable
private fun TeamUserDto.roleLine(): String? {
    val first = roles.firstOrNull()?.title ?: return null
    return if (roles.size > 1) stringResource(R.string.team_more, first, roles.size - 1) else first
}

/** Плитка участника (макет 21). */
@Composable
fun TeamTile(u: TeamUserDto, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(AppDimens.RadiusPanel)
    val interaction = rememberInteractions()
    val roleLine = u.roleLine()
    val badges = listOfNotNull(
        stringResource(R.string.team_intern).takeIf { u.isIntern },
        stringResource(R.string.team_vacation).takeIf { u.isVacation },
    )
    Surface(
        onClick = onClick,
        interactionSource = interaction,
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 128.dp)
            .tvFocus(FocusScale.Poster, shape, interaction = interaction, decor = u.nickname.hashCode())
            .semantics { contentDescription = listOfNotNull(u.nickname, roleLine).plus(badges).joinToString(", ") },
        shape = ClickableSurfaceDefaults.shape(shape),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1f, pressedScale = 1f),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = AppColors.Surface,
            contentColor = AppColors.Text,
            focusedContainerColor = AppColors.Card,
            focusedContentColor = AppColors.Text,
            pressedContainerColor = AppColors.Card,
        ),
        border = androidx.tv.material3.ClickableSurfaceDefaults.border(
            border = androidx.tv.material3.Border(androidx.compose.foundation.BorderStroke(1.dp, AppColors.Hairline), shape = shape),
        ),
    ) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            InitialAvatar(u.nickname, 44.dp)
            Spacer(Modifier.height(8.dp))
            Text(u.nickname, style = AppType.BodyStrong, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
            // все плитки одной высоты (жалоба с приставки: с «Стажёр» / «В отпуске» плитка была выше
            // соседних): строка роли и строка плашек есть всегда, пустые — невидимые; две плашки — в ряд
            Text(roleLine ?: " ", style = AppType.Caption, color = AppColors.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
            Spacer(Modifier.height(4.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally), modifier = Modifier.fillMaxWidth()) {
                if (badges.isEmpty()) {
                    Badge(stringResource(R.string.team_vacation), intern = false, modifier = Modifier.alpha(0f))
                } else {
                    val intern = stringResource(R.string.team_intern)
                    badges.forEach { b -> Badge(b, intern = b == intern, modifier = Modifier.weight(1f, fill = false)) }
                }
            }
        }
    }
}

/** «Стажёр» (золотой) и «В отпуске» (голубой). */
@Composable
private fun Badge(text: String, intern: Boolean, modifier: Modifier = Modifier) {
    val c = if (intern) AppColors.Gold else AppColors.Info
    Text(
        text,
        style = AppType.Caption.copy(fontWeight = FontWeight.SemiBold),
        color = c,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier.clip(RoundedCornerShape(6.dp)).background(c.copy(alpha = 0.16f)).padding(horizontal = 8.dp, vertical = 1.dp),
    )
}

// ——— команда релиза и карточка участника (§4.4, макет 08) ———

/**
 * Блок «Команда» на странице релиза: роль слева, ники-чипы справа. OK на нике — карточка
 * участника. [chipModifier] — для запоминания фокуса страницей.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ReleaseTeam(
    members: List<MemberDto>,
    onMember: (MemberDto) -> Unit,
    chipModifier: (String) -> Modifier,
    modifier: Modifier = Modifier,
) {
    val groups = remember(members) { TeamDirectory.groupMembers(members) }
    if (groups.isEmpty()) return
    // вход в блок ↓ — на первый ник первой роли, ↑ — на первый ник последней роли, а не на ник,
    // ближайший по горизонтали к прежнему фокусу
    val firstChip = remember { FocusRequester() }
    val lastRowChip = remember { FocusRequester() }
    Column(
        modifier
            .focusProperties {
                onEnter = {
                    when (requestedFocusDirection) {
                        FocusDirection.Down -> runCatching { firstChip.requestFocus() }
                        FocusDirection.Up -> runCatching { lastRowChip.requestFocus() }
                        else -> Unit
                    }
                }
            }
            .focusGroup()
            .padding(horizontal = AppDimens.SafeH),
    ) {
        Text(stringResource(R.string.release_team), style = AppType.RowTitle, maxLines = 1)
        Spacer(Modifier.height(10.dp))
        BoxWithConstraints {
            val labelW = (maxWidth * 0.26f).coerceIn(140.dp, 260.dp)
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                groups.forEachIndexed { g, (label, list) ->
                    Row {
                        Text(
                            label, style = AppType.Body, color = AppColors.Muted, maxLines = 2, overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.width(labelW).padding(top = 7.dp, end = 12.dp),
                        )
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            list.forEachIndexed { i, m ->
                                val entry = when {
                                    i != 0 -> Modifier
                                    g == 0 && g == groups.lastIndex -> Modifier.focusRequester(firstChip).focusRequester(lastRowChip)
                                    g == 0 -> Modifier.focusRequester(firstChip)
                                    g == groups.lastIndex -> Modifier.focusRequester(lastRowChip)
                                    else -> Modifier
                                }
                                MemberChip(m.nickname, onClick = { onMember(m) }, modifier = entry.then(chipModifier("m:${label}:${m.nickname}")))
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MemberChip(nickname: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Surface(
        interactionSource = rememberInteractions(),
        onClick = onClick,
        modifier = modifier,
        shape = ClickableSurfaceDefaults.shape(CircleShape),
        scale = ClickableSurfaceDefaults.scale(focusedScale = FocusScale.Button),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = Color.White.copy(alpha = 0.06f),
            contentColor = AppColors.Text,
            focusedContainerColor = AppColors.Text,
            focusedContentColor = AppColors.Bg,
        ),
        border = ClickableSurfaceDefaults.border(
            border = androidx.tv.material3.Border(androidx.compose.foundation.BorderStroke(1.dp, AppColors.Border), shape = CircleShape),
        ),
    ) {
        Text(nickname, style = AppType.Label, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp))
    }
}

/**
 * Карточка участника (макет 08): инициал, ник, лига, роли в команде, отметки, его роли в этом
 * релизе и «Вся команда». Если ник не нашёлся в команде — только роли в релизе.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MemberSheet(member: MemberDto, inRelease: List<String>, team: TeamDirectory?, onTeam: () -> Unit, onClose: () -> Unit) {
    val focus = remember { FocusRequester() }
    val u = team?.find(member.nickname)
    SideSheet(
        title = null,
        onClose = onClose,
        width = 560.dp,
        footer = {
            Surface(
                interactionSource = rememberInteractions(),
                onClick = onTeam,
                modifier = Modifier.fillMaxWidth().focusRequester(focus),
                shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(AppDimens.RadiusPanel)),
                scale = ClickableSurfaceDefaults.scale(focusedScale = FocusScale.Button),
                colors = ClickableSurfaceDefaults.colors(
                    containerColor = AppColors.Card,
                    contentColor = AppColors.Text,
                    focusedContainerColor = AppColors.Text,
                    focusedContentColor = AppColors.Bg,
                ),
            ) {
                Row(Modifier.padding(horizontal = 20.dp, vertical = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(AppIcons.Users, contentDescription = null, modifier = Modifier.size(24.dp))
                    Spacer(Modifier.width(14.dp))
                    Text(stringResource(R.string.member_all_team), style = AppType.BodyL.copy(fontWeight = FontWeight.SemiBold), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                    Icon(AppIcons.ChevronRight, contentDescription = null, modifier = Modifier.size(22.dp))
                }
            }
        },
    ) {
        InitialAvatar(member.nickname, 80.dp)
        Spacer(Modifier.height(16.dp))
        Text(u?.nickname ?: member.nickname, style = AppType.H1, maxLines = 2, overflow = TextOverflow.Ellipsis)
        u?.team?.title?.takeIf { it.isNotBlank() }?.let {
            Spacer(Modifier.height(2.dp))
            Text(it, style = AppType.BodyL, color = AppColors.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        val badges = listOfNotNull(
            stringResource(R.string.team_intern).takeIf { u?.isIntern == true },
            stringResource(R.string.team_vacation).takeIf { u?.isVacation == true },
        )
        if (badges.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { badges.forEach { Badge(it, intern = it == badges.first() && u?.isIntern == true) } }
        }
        if (u != null && u.roles.isNotEmpty()) {
            Spacer(Modifier.height(18.dp))
            Text(stringResource(R.string.member_roles), style = AppType.Overline, color = AppColors.Muted, maxLines = 1)
            Spacer(Modifier.height(8.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                u.roles.forEach { r ->
                    Text(
                        r.title, style = AppType.Label, maxLines = 1,
                        modifier = Modifier.clip(RoundedCornerShape(8.dp)).background(AppColors.Card)
                            .border(1.dp, AppColors.Hairline, RoundedCornerShape(8.dp)).padding(horizontal = 14.dp, vertical = 8.dp),
                    )
                }
            }
        }
        if (inRelease.isNotEmpty()) {
            Spacer(Modifier.height(18.dp))
            Text(stringResource(R.string.member_in_release), style = AppType.Overline, color = AppColors.Muted, maxLines = 1)
            Spacer(Modifier.height(6.dp))
            Text(inRelease.joinToString(", "), style = AppType.BodyL)
        }
        LaunchedEffect(Unit) { focus.requestFocusAfterFrame() }
    }
}
