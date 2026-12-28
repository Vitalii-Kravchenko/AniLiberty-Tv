package com.anilibertytv.box.feature.download

import com.anilibertytv.box.core.designsystem.FocusMemory
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Icon
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import com.anilibertytv.box.R
import com.anilibertytv.box.core.account.SessionRepository
import com.anilibertytv.box.core.database.ProgressRepository
import com.anilibertytv.box.core.designsystem.AppButton
import com.anilibertytv.box.core.designsystem.AppColors
import com.anilibertytv.box.core.designsystem.AppDimens
import com.anilibertytv.box.core.designsystem.AppIcons
import com.anilibertytv.box.core.designsystem.AppType
import com.anilibertytv.box.core.designsystem.EdgeScroll
import com.anilibertytv.box.core.designsystem.EpisodeCard
import com.anilibertytv.box.core.designsystem.EpisodeCardH
import com.anilibertytv.box.core.designsystem.EpisodeCardW
import com.anilibertytv.box.core.designsystem.FocusScale
import com.anilibertytv.box.core.designsystem.rememberFocusMemory
import com.anilibertytv.box.core.designsystem.rememberInteractions
import com.anilibertytv.box.core.designsystem.requestFocusAfterFrame
import com.anilibertytv.box.core.designsystem.tvFocus
import com.anilibertytv.box.core.prefetch.DownloadGroup
import com.anilibertytv.box.core.prefetch.DownloadItem
import com.anilibertytv.box.core.prefetch.DownloadLibrary
import com.anilibertytv.box.core.util.Format
import com.anilibertytv.box.feature.common.EpisodeMenu
import com.anilibertytv.box.feature.common.EpisodeMenuActions
import com.anilibertytv.box.feature.common.rememberTvGridState
import com.anilibertytv.box.feature.common.returnFocus
import com.anilibertytv.box.feature.common.routeKey
import com.anilibertytv.box.navigation.PlayerRoute
import com.anilibertytv.shared.image.ImageUrlResolver
import com.anilibertytv.shared.model.EpisodeDto
import com.anilibertytv.shared.model.ReleaseDto
import com.anilibertytv.shared.player.PlaybackRules
import com.anilibertytv.shared.storage.StorageMath
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/** «Загружено» (§5.6): серии, скачанные вручную, по аниме. Работает и без интернета, и без входа. */
@HiltViewModel
class DownloadListViewModel @Inject constructor(
    library: DownloadLibrary,
    private val progress: ProgressRepository,
    session: SessionRepository,
) : ViewModel() {
    /** null — ещё читаем с диска. */
    val groups: StateFlow<List<DownloadGroup>?> = library.groups.map { it }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    val signedIn: StateFlow<Boolean> = session.session.map { it.isUser }.stateIn(viewModelScope, SharingStarted.Eagerly, session.session.value.isUser)

    fun setWatched(r: ReleaseDto, ep: EpisodeDto, watched: Boolean) { viewModelScope.launch { progress.setWatched(r, ep, watched) } }
    fun forget(ep: EpisodeDto) { viewModelScope.launch { progress.delete(ep.id) } }
    fun reset(r: ReleaseDto) { viewModelScope.launch { progress.resetRelease(r.id) } }
}

/** Отдельный экран — из окна «Не хватает места», «Памяти и кэша» и с главной без интернета. */
@Composable
fun DownloadsScreen(onPlay: (PlayerRoute) -> Unit, onOpenRelease: (String) -> Unit, onBack: () -> Unit) {
    val entry = remember { FocusRequester() }
    Column(Modifier.fillMaxSize().padding(top = AppDimens.SafeV + 8.dp)) {
        Text(stringResource(R.string.download_title), style = AppType.H1, maxLines = 1, modifier = Modifier.padding(start = 40.dp, end = AppDimens.SafeH))
        Spacer(Modifier.height(4.dp))
        DownloadsList(onPlay, onOpenRelease, otherwise = entry) {
            Column(Modifier.padding(start = 40.dp, top = 24.dp, end = AppDimens.SafeH)) {
                DownloadsEmpty()
                Spacer(Modifier.height(18.dp))
                AppButton(stringResource(R.string.action_back), onClick = onBack, modifier = Modifier.focusRequester(entry))
                LaunchedEffect(Unit) { entry.requestFocusAfterFrame() }
            }
        }
    }
}

@Composable
fun DownloadsEmpty() {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(AppIcons.Download, contentDescription = null, tint = AppColors.Faint, modifier = Modifier.size(28.dp))
        Spacer(Modifier.width(12.dp))
        Text(stringResource(R.string.download_empty), style = AppType.BodyL, color = AppColors.Muted, maxLines = 4, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 640.dp))
    }
}

/**
 * Список скачанного: свой экран, вкладка «Моё» и страница гостя. [otherwise] — куда поставить фокус, если
 * карточек не осталось; [enter] — при открытии поставить его на первую карточку ([first]). [memory] — серия,
 * с которой ушли в плеер или на страницу аниме.
 */
@Composable
fun DownloadsList(
    onPlay: (PlayerRoute) -> Unit,
    onOpenRelease: (String) -> Unit,
    otherwise: FocusRequester,
    enter: Boolean = true,
    first: FocusRequester = remember { FocusRequester() },
    memory: FocusMemory<String> = rememberFocusMemory(),
    vm: DownloadListViewModel = hiltViewModel(),
    empty: @Composable () -> Unit,
) {
    val groups by vm.groups.collectAsStateWithLifecycle()
    val signedIn by vm.signedIn.collectAsStateWithLifecycle()
    val list = groups ?: return
    // удалили последнюю серию — фокус туда, где он останется
    var had by remember { mutableStateOf(false) }
    LaunchedEffect(list.isEmpty()) {
        if (list.isEmpty() && (had || memory.value != null)) otherwise.requestFocusAfterFrame()
        had = list.isNotEmpty()
    }
    if (list.isEmpty()) empty()
    else DownloadsContent(
        list, onPlay, onOpenRelease, otherwise, enter, first, memory, signedIn,
        menu = { r -> EpisodeMenuActions(setWatched = { ep, w -> vm.setWatched(r, ep, w) }, remove = vm::forget, resetRelease = { vm.reset(r) }) },
    )
}

/** Ячейка сетки: заголовок аниме, его серия или плитка «Страница аниме». */
private sealed interface Cell {
    val key: String

    data class Title(val g: DownloadGroup) : Cell { override val key get() = "h:${g.release.id}" }
    data class Episode(val g: DownloadGroup, val item: DownloadItem) : Cell { override val key get() = item.episode.id }
    data class Page(val g: DownloadGroup) : Cell { override val key get() = "r:${g.release.id}" }
}

@Composable
fun DownloadsContent(
    groups: List<DownloadGroup>,
    onPlay: (PlayerRoute) -> Unit,
    onOpenRelease: (String) -> Unit,
    otherwise: FocusRequester,
    enter: Boolean = true,
    first: FocusRequester = remember { FocusRequester() },
    memory: FocusMemory<String> = rememberFocusMemory(),
    signedIn: Boolean = false,
    menu: (ReleaseDto) -> EpisodeMenuActions = { EpisodeMenuActions() },
) {
    val res = LocalResources.current
    val large = LocalDensity.current.fontScale > 1.15f
    val cells = groups.flatMap { g -> listOf(Cell.Title(g)) + g.items.map { Cell.Episode(g, it) } + Cell.Page(g) }
    val keys = cells.map { it.key }
    var lastFocus by memory
    val restore = remember { FocusRequester() }
    val grid = rememberTvGridState()
    var menuFor by remember { mutableStateOf<String?>(null) }
    returnFocus(memory, keys, grid, restore, otherwise = if (enter) first else otherwise, first = enter)

    // серию удалили из меню: фокус — на соседнюю карточку, а не в боковое меню
    val focused = remember { booleanArrayOf(false) }
    val before = remember { arrayOf(keys) }
    val moved = remember(keys) {
        val old = before[0]
        before[0] = keys
        val at = lastFocus?.takeIf { it !in keys }?.let(old::indexOf)?.takeIf { it >= 0 }
        at?.let { i -> cells.indices.filter { cells[it] !is Cell.Title }.minByOrNull { kotlin.math.abs(it - i) } }
            ?.let { keys[it] to (focused[0] || menuFor != null) }
    }
    if (moved != null && lastFocus !in keys) lastFocus = moved.first
    LaunchedEffect(moved) { if (moved?.second == true) restore.requestFocusAfterFrame() }

    BoxWithConstraints(Modifier.fillMaxSize().onFocusChanged { focused[0] = it.hasFocus }) {
        val side = 40.dp
        val gap = 20.dp
        val cols = if (large) 3 else 4
        val cardW = min((maxWidth - side - AppDimens.SafeH - gap * (cols - 1)) / cols, 300.dp)
        EdgeScroll(top = 64.dp, bottom = 48.dp, grid = grid) {
            LazyVerticalGrid(
                columns = GridCells.Fixed(cols),
                state = grid,
                contentPadding = PaddingValues(start = side, end = AppDimens.SafeH, top = 12.dp, bottom = AppDimens.SafeV + 24.dp),
                horizontalArrangement = Arrangement.spacedBy(gap, Alignment.Start),
                verticalArrangement = Arrangement.spacedBy(18.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                items(cells, key = { it.key }, span = { if (it is Cell.Title) GridItemSpan(maxLineSpan) else GridItemSpan(1) }, contentType = { it::class }) { c ->
                    val mod = Modifier
                        .then(if (c.key == keys.getOrNull(1)) Modifier.focusRequester(first) else Modifier)
                        .then(if (c.key == lastFocus) Modifier.focusRequester(restore) else Modifier)
                        .onFocusChanged { if (it.hasFocus) lastFocus = c.key }
                    when (c) {
                        is Cell.Title -> GroupTitle(c.g)
                        is Cell.Page -> PageTile(cardW, { onOpenRelease(c.g.release.routeKey) }, mod)
                        is Cell.Episode -> {
                            val ep = c.item.episode
                            val tc = c.item.timecode
                            val dur = tc?.durationSec?.takeIf { it > 0 } ?: ep.duration ?: 0
                            val watched = tc != null && (tc.watched || PlaybackRules.isWatched(tc.positionSec, dur, ep.ending))
                            EpisodeCard(
                                preview = ImageUrlResolver.resolve(ep.preview?.best()),
                                fallback = ImageUrlResolver.resolve(c.g.release.poster?.best()),
                                number = ep.number,
                                title = stringResource(R.string.episode_n, ep.number),
                                subtitle = ep.name?.takeIf { it.isNotBlank() },
                                chip = if (c.item.done) listOf(listOfNotNull(dur.takeIf { it > 0 }?.let { Format.minutes(res, it) }, "${c.item.height}p").joinToString(" · ")) else listOf(downloadText(c.item.state)),
                                progress = tc?.let { if (dur > 0 && !watched) it.positionSec.toFloat() / dur else null },
                                watched = watched,
                                width = cardW,
                                // без вопроса «Продолжить просмотр?», как в «Истории»; сначала — в меню серии
                                onClick = { onPlay(PlayerRoute(c.g.release.routeKey, ep.id, startSec = if (watched) 0 else tc?.positionSec ?: 0)) },
                                onLongClick = { menuFor = ep.id },
                                modifier = mod,
                            )
                        }
                    }
                }
            }
        }
    }
    val chosen = cells.filterIsInstance<Cell.Episode>().firstOrNull { it.key == menuFor }
    if (chosen != null) {
        val ep = chosen.item.episode
        val r = chosen.g.release
        val tc = chosen.item.timecode
        EpisodeMenu(
            r, ep,
            watched = tc != null && (tc.watched || PlaybackRules.isWatched(tc.positionSec, tc.durationSec, ep.ending)),
            hasProgress = tc != null,
            actions = menu(r).copy(playFromStart = { onPlay(PlayerRoute(r.routeKey, it.id, fromBeginning = true)) }),
            onClose = { menuFor = null },
            synced = signedIn,
        )
    }
}

@Composable
private fun GroupTitle(g: DownloadGroup) {
    val res = LocalResources.current
    Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.Bottom) {
        Text(g.release.name.main, style = AppType.RowTitle, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
        Spacer(Modifier.width(12.dp))
        Text(listOfNotNull(Format.episodes(res, g.items.size), g.bytes.takeIf { it > 0 }?.let(StorageMath::format)).joinToString(" · "), style = AppType.Body, color = AppColors.Faint, maxLines = 1, modifier = Modifier.padding(bottom = 2.dp))
    }
}

/** Плитка в конце серий аниме: его страница — описание и остальные серии. */
@Composable
private fun PageTile(width: Dp, onClick: () -> Unit, modifier: Modifier) {
    val shape = RoundedCornerShape(AppDimens.RadiusCard)
    val interaction = rememberInteractions()
    Surface(
        onClick = onClick,
        interactionSource = interaction,
        modifier = modifier.size(width, width * (EpisodeCardH / EpisodeCardW)).tvFocus(FocusScale.Wide, shape, interaction = interaction, decor = 1),
        shape = ClickableSurfaceDefaults.shape(shape),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1f, pressedScale = 1f),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = AppColors.Card, contentColor = AppColors.Text,
            focusedContainerColor = AppColors.Card, focusedContentColor = AppColors.Text, pressedContainerColor = AppColors.Card,
        ),
    ) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(AppIcons.Info, contentDescription = null, tint = AppColors.Muted, modifier = Modifier.size(26.dp))
                Spacer(Modifier.height(8.dp))
                Text(stringResource(R.string.download_page), style = AppType.BodyStrong, maxLines = 1)
            }
        }
    }
}
