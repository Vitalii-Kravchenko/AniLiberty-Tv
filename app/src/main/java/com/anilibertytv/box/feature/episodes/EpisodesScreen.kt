package com.anilibertytv.box.feature.episodes

import com.anilibertytv.box.feature.seasonal.cardRoom
import com.anilibertytv.box.feature.seasonal.garlandRoom
import com.anilibertytv.box.feature.home.airDayText
import com.anilibertytv.shared.schedule.airDay
import com.anilibertytv.box.feature.download.downloadHint
import com.anilibertytv.box.feature.download.downloadOf
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers
import com.anilibertytv.box.feature.common.returnFocus
import com.anilibertytv.box.feature.common.StartOver
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.anilibertytv.box.core.util.Freshness
import dagger.hilt.android.qualifiers.ApplicationContext
import com.anilibertytv.box.feature.release.ReleaseSnapshot
import com.anilibertytv.box.feature.common.OnNetworkBack
import com.anilibertytv.box.feature.common.OfflineBadge
import com.anilibertytv.box.core.util.isOnline
import com.anilibertytv.box.core.data.DiskCache
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Row
import android.content.Context
import com.anilibertytv.box.feature.common.keepErrorWhileLoading
import com.anilibertytv.box.feature.common.rememberTvGridState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import androidx.tv.material3.Icon
import androidx.tv.material3.Text
import com.anilibertytv.box.R
import com.anilibertytv.box.core.account.SessionRepository
import com.anilibertytv.box.core.account.SyncRepository
import com.anilibertytv.box.feature.common.EpisodeMenu
import com.anilibertytv.box.feature.common.EpisodeMenuActions
import com.anilibertytv.box.core.database.ProgressRepository
import com.anilibertytv.box.core.database.timecodeOf
import com.anilibertytv.box.core.designsystem.EdgeScroll
import com.anilibertytv.box.core.designsystem.AppButton
import com.anilibertytv.box.core.designsystem.rememberFocusMemory
import com.anilibertytv.box.core.designsystem.AppColors
import com.anilibertytv.box.core.designsystem.AppDimens
import com.anilibertytv.box.core.designsystem.AppIcons
import com.anilibertytv.box.core.designsystem.AppType
import com.anilibertytv.box.core.designsystem.EpisodeCard
import com.anilibertytv.box.core.designsystem.EpisodeCardH
import com.anilibertytv.box.core.designsystem.EpisodeCardW
import com.anilibertytv.box.core.designsystem.FilterChip
import com.anilibertytv.box.core.designsystem.Skeleton
import com.anilibertytv.box.core.util.Format
import com.anilibertytv.box.core.util.UiState
import com.anilibertytv.box.feature.common.ErrorState
import com.anilibertytv.box.navigation.EpisodesRoute
import com.anilibertytv.box.navigation.PlayerRoute
import com.anilibertytv.shared.catalog.totalFor
import com.anilibertytv.shared.api.AniLibertyApi
import com.anilibertytv.shared.image.ImageUrlResolver
import com.anilibertytv.shared.model.EpisodeDto
import com.anilibertytv.shared.model.ReleaseDto
import com.anilibertytv.shared.player.PlaybackRules
import com.anilibertytv.shared.progress.LocalTimecode
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/** Полный список эпизодов (§4.5): релиз и прогресс эпизодов на устройстве. */
@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class EpisodesViewModel @Inject constructor(
    savedState: SavedStateHandle,
    private val api: AniLibertyApi,
    private val progress: ProgressRepository,
    private val session: SessionRepository,
    private val sync: SyncRepository,
    private val disk: DiskCache,
    private val downloads: com.anilibertytv.box.core.prefetch.DownloadStore,
    @ApplicationContext private val context: Context,
) : ViewModel() {
    val signedIn: StateFlow<Boolean> = session.session
        .map { it.isUser }
        .stateIn(viewModelScope, SharingStarted.Eagerly, session.session.value.isUser)

    private val idOrAlias = savedState.toRoute<EpisodesRoute>().idOrAlias

    private val _state = MutableStateFlow<UiState<ReleaseDto>>(UiState.Loading)
    val state: StateFlow<UiState<ReleaseDto>> = _state.asStateFlow()

    val timecodes: StateFlow<Map<String, LocalTimecode>> = _state
        .filterIsInstance<UiState.Content<ReleaseDto>>()
        .map { it.data.id }
        .flatMapLatest { id -> if (id > 0) progress.release(id) else emptyFlow() }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())

    /** Без сети показан сохранённый список (§6.4). */
    private val _offline = MutableStateFlow(false)
    val offline: StateFlow<Boolean> = _offline.asStateFlow()

    private val fresh = Freshness(DiskCache.RELEASE_TTL_MS)

    private var loading: Job? = null

    init { load() }

    /** Список снова на экране: показан давно (телевизор выключали) — могла выйти новая серия. */
    fun onShown() {
        if (fresh.stale()) load(force = true)
        // пока телевизор был выключен, серии могли досмотреть с телефона
        if (accountFresh.stale()) pull()
    }

    /** При открытии отметки из аккаунта уже спросила страница аниме. */
    private val accountFresh = Freshness(SyncRepository.PULL_INTERVAL_MS).apply { loaded() }

    private fun pull() {
        val r = (_state.value as? UiState.Content)?.data ?: return
        accountFresh.loaded()
        viewModelScope.launch { runCatching { sync.pullRelease(r) } }
    }

    /**
     * Сюда приходят со страницы аниме, а она уже на диске: список показываем из неё сразу (только что
     * загруженная — в сеть не ходит). Раньше без сети страница открывалась, а «Все эпизоды» из неё —
     * нет, и скачанную серию отсюда было не включить.
     */
    fun load(force: Boolean = false) {
        if (_state.value !is UiState.Content) _state.value = UiState.Loading
        // новый запрос важнее прежнего: тот мог зависнуть без сети и упасть позже — уже после удачного ответа
        loading?.cancel()
        loading = viewModelScope.launch {
            if (_state.value !is UiState.Content) {
                val page = disk.read(DiskCache.RELEASE_PREFIX + idOrAlias, ReleaseSnapshot.serializer())
                val saved = page?.value?.release ?: disk.read(DiskCache.PLAYER_PREFIX + idOrAlias, ReleaseDto.serializer())?.value
                    ?: withContext(Dispatchers.IO) { downloads.page(idOrAlias)?.release }
                if (saved != null) {
                    _state.value = UiState.Content(saved.copy(episodes = PlaybackRules.ordered(saved.episodes)))
                    page?.let { fresh.loaded(it.savedAt) }
                    _offline.value = !isOnline(context)
                    if (!force && !_offline.value && page?.fresh(DiskCache.RELEASE_TTL_MS) == true) return@launch
                }
            }
            try {
                val r = api.release(idOrAlias)
                _state.value = UiState.Content(r.copy(episodes = PlaybackRules.ordered(r.episodes)))
                fresh.loaded()
                _offline.value = false
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (_state.value is UiState.Content) _offline.value = true
                else _state.value = UiState.Error(e.message ?: e::class.simpleName.orEmpty())
            }
        }
    }

    /**
     * «Отметить все просмотренными»: на устройстве сразу, в аккаунт — одним пакетом (§5.3).
     * Время сохранения растёт по порядку, чтобы «Продолжить просмотр» видел последним последний эпизод.
     */
    fun markAllWatched() {
        val r = (_state.value as? UiState.Content)?.data ?: return
        viewModelScope.launch {
            val now = System.currentTimeMillis()
            val eps = r.episodes
            progress.saveAll(
                eps.mapIndexed { i, ep ->
                    val dur = ep.duration ?: 0
                    timecodeOf(r, ep, eps.getOrNull(i + 1), dur, dur, watched = true, atMs = now - (eps.size - i))
                },
            )
        }
    }

    fun setWatched(ep: EpisodeDto, watched: Boolean) {
        val r = (_state.value as? UiState.Content)?.data ?: return
        viewModelScope.launch { progress.setWatched(r, ep, watched) }
    }

    fun removeEpisode(ep: EpisodeDto) {
        viewModelScope.launch { progress.delete(ep.id) }
    }

    /** «Снять отметки»: прогресс релиза сбрасывается целиком — на устройстве и в аккаунте. */
    fun resetProgress() {
        val r = (_state.value as? UiState.Content)?.data ?: return
        viewModelScope.launch { progress.resetRelease(r.id) }
    }
}

@Composable
fun EpisodesScreen(onPlay: (PlayerRoute) -> Unit, viewModel: EpisodesViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val tc by viewModel.timecodes.collectAsStateWithLifecycle()
    val signedIn by viewModel.signedIn.collectAsStateWithLifecycle()
    val menu = remember(viewModel) {
        EpisodeMenuActions(setWatched = viewModel::setWatched, remove = viewModel::removeEpisode, resetRelease = viewModel::resetProgress)
    }
    val offline by viewModel.offline.collectAsStateWithLifecycle()
    LifecycleResumeEffect(Unit) {
        viewModel.onShown()
        onPauseOrDispose { }
    }
    EpisodesContent(state, tc, onPlay, { viewModel.load(force = true) }, viewModel::markAllWatched, viewModel::resetProgress, menu, signedIn, offline)
}

/** Эпизод в сетке: вышедший или ещё не вышедший (номер из `episodes_total`). */
private sealed interface Slot {
    val key: String

    data class Released(val ep: EpisodeDto) : Slot { override val key get() = ep.id }
    data class Future(val number: Int) : Slot { override val key get() = "f$number" }
}

/**
 * Все эпизоды (§4.5): сетка по 4 в ряд, сверху чипы диапазонов по 50, «Сортировка ↑↓» и
 * «Отметить все просмотренными». Ещё не вышедшие эпизоды — заглушки «Ещё не вышел» с часами,
 * как на сайте.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun EpisodesContent(
    state: UiState<ReleaseDto>,
    timecodes: Map<String, LocalTimecode>,
    onPlay: (PlayerRoute) -> Unit,
    onRetry: () -> Unit,
    onMarkAll: () -> Unit,
    onReset: () -> Unit,
    menu: EpisodeMenuActions = EpisodeMenuActions(),
    signedIn: Boolean = false,
    offline: Boolean = false,
) {
    val r = (state as? UiState.Content)?.data
    val failed = state.keepErrorWhileLoading()
    if (failed is UiState.Error) {
        ErrorState(stringResource(R.string.release_error_title), stringResource(R.string.release_error_text), onRetry, details = failed.message)
        return
    }
    // плашка уезжает вместе с шапкой, поэтому сеть слушаем здесь
    if (offline) OnNetworkBack(again = true, action = onRetry)
    val res = LocalResources.current
    val large = LocalDensity.current.fontScale > 1.15f
    var descending by rememberSaveable { mutableStateOf(false) }
    var range by rememberSaveable { mutableIntStateOf(0) }
    val memory = rememberFocusMemory<String>()
    var lastFocus by memory
    val first = remember { FocusRequester() }
    val restore = remember { FocusRequester() }
    val grid = rememberTvGridState()
    var menuFor by remember { mutableStateOf<EpisodeDto?>(null) }

    val released = r?.episodes.orEmpty()
    val future = run {
        val total = r?.episodesTotal ?: 0
        val last = released.maxOfOrNull { it.ordinal.toInt() } ?: 0
        if (r?.isOngoing == true || total > released.size) ((maxOf(last, released.size) + 1)..total).map { Slot.Future(it) } else emptyList()
    }
    val all: List<Slot> = released.map { Slot.Released(it) } + future
    val ordered = if (descending) all.reversed() else all
    val chunks = ordered.chunked(RANGE)
    val shown = chunks.getOrElse(range) { chunks.firstOrNull().orEmpty() }
    val watchedAll = released.isNotEmpty() && released.all { ep ->
        val t = timecodes[ep.id]
        t != null && (t.watched || PlaybackRules.isWatched(t.positionSec, t.durationSec, ep.ending))
    }

    returnFocus(memory, shown.map { it.key }.takeIf { r != null }, grid, restore, otherwise = first, before = 1)
    StartOver(grid, "$descending $range")

    BoxWithConstraints(Modifier.fillMaxSize().padding(top = garlandRoom())) {
        val side = 40.dp
        val gap = 20.dp
        val cols = if (large) 3 else 4
        val inner = maxWidth - side - AppDimens.SafeH
        val cardW = min((inner - gap * (cols - 1)) / cols, 300.dp)
        EdgeScroll(top = cardRoom(), bottom = 48.dp, grid = grid) {
            LazyVerticalGrid(
                columns = GridCells.Fixed(cols),
                state = grid,
                contentPadding = PaddingValues(start = side, end = AppDimens.SafeH, top = AppDimens.SafeV + 8.dp - garlandRoom(), bottom = AppDimens.SafeV + 24.dp),
                horizontalArrangement = Arrangement.spacedBy(gap, Alignment.Start),
                verticalArrangement = Arrangement.spacedBy(22.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                item(key = "header", span = { GridItemSpan(maxLineSpan) }, contentType = "header") {
                    Column {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(stringResource(R.string.release_episodes), style = AppType.H1, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                            if (offline) OfflineBadge({}, edge = false)
                        }
                        if (r != null) {
                            Spacer(Modifier.height(4.dp))
                            val total = totalFor(released.size, r.episodesTotal)
                            val count = if (total != null) stringResource(R.string.fmt_of, released.size.toString(), total.toString()) else Format.episodes(res, released.size)
                            Text(listOfNotNull(r.name.main, count, airDayText(res, r.airDay), downloadHint(r)).joinToString(" · "), style = AppType.BodyL, color = AppColors.Muted, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Spacer(Modifier.height(14.dp))
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                                itemVerticalAlignment = Alignment.CenterVertically,
                            ) {
                                AppButton(
                                    stringResource(if (descending) R.string.episodes_sort_desc else R.string.episodes_sort_asc),
                                    onClick = { descending = !descending; range = 0 },
                                    icon = AppIcons.Sort,
                                )
                                AppButton(
                                    stringResource(if (watchedAll) R.string.episodes_unmark_all else R.string.episodes_mark_all),
                                    onClick = if (watchedAll) onReset else onMarkAll,
                                    icon = if (watchedAll) AppIcons.Close else AppIcons.Check,
                                )
                                if (chunks.size > 1) {
                                    chunks.forEachIndexed { i, c ->
                                        FilterChip("${c.first().number()}–${c.last().number()}", selected = i == range, onClick = { range = i })
                                    }
                                }
                            }
                        }
                        Spacer(Modifier.height(4.dp))
                    }
                }
                if (r == null) {
                    items(cols * 2, key = { "sk$it" }, contentType = { "skeleton" }) {
                        Column {
                            Skeleton(Modifier.size(cardW, cardW * (EpisodeCardH / EpisodeCardW)))
                            Spacer(Modifier.height(8.dp))
                            Skeleton(Modifier.fillMaxWidth(0.6f).height(14.dp))
                        }
                    }
                } else {
                    items(shown, key = { it.key }, contentType = { s -> if (s is Slot.Released) "episode" else "future" }) { s ->
                        when (s) {
                            is Slot.Released -> {
                                val ep = s.ep
                                val tc = timecodes[ep.id]
                                val dur = tc?.durationSec?.takeIf { it > 0 } ?: ep.duration ?: 0
                                val watched = tc != null && (tc.watched || PlaybackRules.isWatched(tc.positionSec, dur, ep.ending))
                                val isFirst = s == shown.firstOrNull()
                                EpisodeCard(
                                    preview = ImageUrlResolver.resolve(ep.preview?.best()),
                                    fallback = ImageUrlResolver.resolve(r.poster?.best()),
                                    number = ep.number,
                                    title = stringResource(R.string.episode_n, ep.number),
                                    subtitle = ep.name?.takeIf { it.isNotBlank() },
                                    chip = Format.episodeChip(res, dur, ep.publishedAt),
                                    progress = tc?.let { if (dur > 0 && !watched) it.positionSec.toFloat() / dur else null },
                                    watched = watched,
                                    downloaded = downloadOf(ep.id)?.percent,
                                    width = cardW,
                                    onClick = { onPlay(PlayerRoute(r.alias.ifEmpty { r.id.toString() }, ep.id)) },
                                    onLongClick = { menuFor = ep },
                                    modifier = Modifier
                                        .then(if (isFirst) Modifier.focusRequester(first) else Modifier)
                                        .then(if (ep.id == lastFocus) Modifier.focusRequester(restore) else Modifier)
                                        .onFocusChanged { if (it.isFocused) lastFocus = ep.id },
                                )
                            }
                            is Slot.Future -> FutureEpisode(s.number, cardW)
                        }
                    }
                }
            }
        }
    }
    if (r != null) {
        menuFor?.let { ep ->
            val tc = timecodes[ep.id]
            val dur = tc?.durationSec?.takeIf { it > 0 } ?: ep.duration ?: 0
            EpisodeMenu(
                r, ep,
                watched = tc != null && (tc.watched || PlaybackRules.isWatched(tc.positionSec, dur, ep.ending)),
                hasProgress = tc != null,
                actions = menu.copy(playFromStart = { onPlay(PlayerRoute(r.alias.ifEmpty { r.id.toString() }, it.id, fromBeginning = true)) }),
                onClose = { menuFor = null },
                synced = signedIn,
            )
        }
    }
}

private const val RANGE = 50

private fun Slot.number(): String = when (this) {
    is Slot.Released -> ep.number
    is Slot.Future -> number.toString()
}

/** Ещё не вышедший эпизод: тусклая плашка с часами, не фокусируется. */
@Composable
private fun FutureEpisode(number: Int, width: Dp) {
    val label = stringResource(R.string.episodes_not_yet)
    val title = stringResource(R.string.episode_n, number.toString())
    Column(Modifier.width(width).semantics { contentDescription = "$title, $label" }) {
        Box(
            Modifier
                .size(width, width * (EpisodeCardH / EpisodeCardW))
                .clip(RoundedCornerShape(AppDimens.RadiusCard))
                .background(AppColors.Surface),
            contentAlignment = Alignment.Center,
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(AppIcons.Clock, contentDescription = null, tint = AppColors.Faint, modifier = Modifier.size(26.dp))
                Spacer(Modifier.height(6.dp))
                Text(label, style = AppType.Caption, color = AppColors.Faint, maxLines = 1)
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(title, style = AppType.Body, color = AppColors.Faint, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
