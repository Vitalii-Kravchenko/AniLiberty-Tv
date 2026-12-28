package com.anilibertytv.box.feature.genres

import com.anilibertytv.box.feature.common.returnFocus
import com.anilibertytv.box.feature.common.keepErrorWhileLoading
import com.anilibertytv.box.feature.common.rememberTvGridState
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.Hyphens
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import com.anilibertytv.box.R
import com.anilibertytv.box.core.data.ContentRepository
import com.anilibertytv.box.core.data.FranchiseCovers
import com.anilibertytv.box.core.designsystem.AppColors
import com.anilibertytv.box.core.designsystem.rememberFocusMemory
import com.anilibertytv.box.core.designsystem.AppDimens
import com.anilibertytv.box.core.designsystem.AppType
import com.anilibertytv.box.core.designsystem.DeferredImage
import com.anilibertytv.box.core.designsystem.FilterChip
import com.anilibertytv.box.core.designsystem.FitText
import com.anilibertytv.box.core.designsystem.FocusScale
import com.anilibertytv.box.core.designsystem.GridDimens
import com.anilibertytv.box.core.designsystem.Skeleton
import com.anilibertytv.box.core.designsystem.gridLayout
import com.anilibertytv.box.core.designsystem.requestFocusAfterFrame
import com.anilibertytv.box.core.designsystem.tvFocus
import com.anilibertytv.box.core.designsystem.rememberInteractions
import com.anilibertytv.box.core.util.Format
import com.anilibertytv.box.core.util.UiState
import com.anilibertytv.box.feature.common.EdgeGrid
import com.anilibertytv.box.feature.common.ErrorState
import com.anilibertytv.box.navigation.OnPageStart
import com.anilibertytv.box.navigation.RailItem
import com.anilibertytv.shared.api.AniLibertyApi
import com.anilibertytv.shared.image.ImageUrlResolver
import com.anilibertytv.shared.model.FranchiseDto
import com.anilibertytv.shared.model.GenreDto
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.Job
import javax.inject.Inject

/** Справочник жанров и список франшиз — грузятся одновременно, у каждого своя ошибка. */
@HiltViewModel
class GenresViewModel @Inject constructor(
    private val content: ContentRepository,
    private val api: AniLibertyApi,
    private val covers: FranchiseCovers,
) : ViewModel() {
    private val _genres = MutableStateFlow<UiState<List<GenreDto>>>(UiState.Loading)
    val genres: StateFlow<UiState<List<GenreDto>>> = _genres.asStateFlow()

    private val _franchises = MutableStateFlow<UiState<List<FranchiseDto>>>(UiState.Loading)
    val franchises: StateFlow<UiState<List<FranchiseDto>>> = _franchises.asStateFlow()

    init { load() }

    fun load() {
        if (_genres.value !is UiState.Content) {
            _genres.value = UiState.Loading
            viewModelScope.launch { _genres.value = attempt { content.genres().sortedBy { it.name } } }
        }
        if (_franchises.value !is UiState.Content) {
            _franchises.value = UiState.Loading
            viewModelScope.launch { _franchises.value = attempt { api.franchises() } }
        }
    }

    private var covering: Job? = null

    /** Вкладка «Франшизы» открыта: у франшиз без своей картинки показать кадр одной из частей. */
    fun completeFranchises() {
        val list = (_franchises.value as? UiState.Content)?.data ?: return
        if (covering?.isActive == true) return
        covering = viewModelScope.launch { covers.complete(list).collect { _franchises.value = UiState.Content(it) } }
    }
}

/** Ответ сети в [UiState]: пустой список — Empty, исключение — Error. */
internal suspend fun <T> attempt(block: suspend () -> List<T>): UiState<List<T>> = try {
    val list = block()
    if (list.isEmpty()) UiState.Empty else UiState.Content(list)
} catch (e: CancellationException) {
    throw e
} catch (e: Exception) {
    UiState.Error(e.message ?: e::class.simpleName.orEmpty())
}

enum class GenresTab { Genres, Franchises }

@Composable
fun GenresScreen(
    onOpenGenre: (GenreDto) -> Unit,
    onOpenFranchise: (String) -> Unit,
    viewModel: GenresViewModel = hiltViewModel(),
) {
    val genres by viewModel.genres.collectAsStateWithLifecycle()
    val franchises by viewModel.franchises.collectAsStateWithLifecycle()
    GenresContent(genres, franchises, onOpenGenre, onOpenFranchise, viewModel::load, onFranchises = viewModel::completeFranchises)
}

/**
 * Жанры (§4.11): вкладки «Жанры» и «Франшизы» со счётчиками; вкладка меняется, как только на неё
 * встаёт фокус. Жанры — плитки 3:4 с картинкой жанра, франшизы — широкие карточки с годами и
 * числом частей.
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun GenresContent(
    genres: UiState<List<GenreDto>>,
    franchises: UiState<List<FranchiseDto>>,
    onOpenGenre: (GenreDto) -> Unit,
    onOpenFranchise: (String) -> Unit,
    onRetry: () -> Unit,
    onFranchises: () -> Unit = {},
) {
    val large = LocalDensity.current.fontScale > 1.15f
    var tab by rememberSaveable { mutableStateOf(GenresTab.Genres) }
    val memory = rememberFocusMemory<String>()
    var lastFocus by memory
    val firstTab = remember { FocusRequester() }
    // открытая вкладка: на неё ведёт ↑ после возврата с карточки. С первой вкладкой «Франшизы»
    // сами переключались на «Жанры»
    val openTab = remember { FocusRequester() }
    val restore = remember { FocusRequester() }
    val genreGrid = rememberTvGridState()
    val franchiseGrid = rememberTvGridState()

    val shownKeys = when (tab) {
        GenresTab.Genres -> (genres as? UiState.Content)?.data?.map { "g${it.id}" }
        GenresTab.Franchises -> (franchises as? UiState.Content)?.data?.map { "f${it.id}" }
    }
    returnFocus(memory, shownKeys, if (tab == GenresTab.Genres) genreGrid else franchiseGrid, restore, otherwise = openTab)
    OnPageStart(RailItem.Genres) {
        lastFocus = null
        tab = GenresTab.Genres
        genreGrid.requestScrollToItem(0)
        franchiseGrid.requestScrollToItem(0)
        firstTab.requestFocusAfterFrame()
    }

    val franchisesShown = tab == GenresTab.Franchises && franchises is UiState.Content
    LaunchedEffect(franchisesShown) { if (franchisesShown) onFranchises() }

    fun focusMod(key: String): Modifier =
        (if (key == lastFocus) Modifier.focusRequester(restore) else Modifier)
            .onFocusChanged { if (it.isFocused) lastFocus = key }

    Column(Modifier.fillMaxSize().padding(top = AppDimens.SafeV + 8.dp)) {
        Text(
            stringResource(R.string.rail_genres), style = AppType.H1, maxLines = 1,
            modifier = Modifier.padding(start = 40.dp, end = AppDimens.SafeH),
        )
        Spacer(Modifier.height(14.dp))
        Row(
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.padding(start = 36.dp, top = 6.dp, bottom = 6.dp).focusRestorer(openTab).focusGroup(),
        ) {
            FilterChip(
                text = stringResource(R.string.genres_tab_genres),
                selected = tab == GenresTab.Genres,
                onClick = { tab = GenresTab.Genres },
                trailingText = (genres as? UiState.Content)?.data?.size?.toString(),
                modifier = Modifier.focusRequester(firstTab)
                    .then(if (tab == GenresTab.Genres) Modifier.focusRequester(openTab) else Modifier)
                    .onFocusChanged { if (it.isFocused) tab = GenresTab.Genres },
            )
            FilterChip(
                text = stringResource(R.string.genres_tab_franchises),
                selected = tab == GenresTab.Franchises,
                onClick = { tab = GenresTab.Franchises },
                trailingText = (franchises as? UiState.Content)?.data?.size?.toString(),
                modifier = Modifier
                    .then(if (tab == GenresTab.Franchises) Modifier.focusRequester(openTab) else Modifier)
                    .onFocusChanged { if (it.isFocused) tab = GenresTab.Franchises },
            )
        }
        Spacer(Modifier.height(4.dp))
        val pad = PaddingValues(start = 28.dp, end = AppDimens.SafeH, top = GridDimens.FocusRoom, bottom = AppDimens.SafeV + 24.dp)
        when (tab) {
            GenresTab.Genres -> TabBody(genres, onRetry) { list ->
                TileGrid(list, genreGrid, pad, minColumns = if (large) 5 else 6, minCard = 120.dp, maxCard = 150.dp, key = { it.id }) { g, w ->
                    GenreTile(g, w, onClick = { onOpenGenre(g) }, modifier = focusMod("g${g.id}"))
                }
            }
            GenresTab.Franchises -> TabBody(franchises, onRetry) { list ->
                TileGrid(list, franchiseGrid, pad, minColumns = 4, minCard = 180.dp, maxCard = 288.dp, key = { it.id }) { f, w ->
                    FranchiseCard(f, w, onClick = { onOpenFranchise(f.id) }, modifier = focusMod("f${f.id}"))
                }
            }
        }
    }
}

@Composable
private fun <T> TabBody(state: UiState<List<T>>, onRetry: () -> Unit, content: @Composable (List<T>) -> Unit) {
    when (val state = state.keepErrorWhileLoading()) {
        is UiState.Content -> content(state.data)
        is UiState.Error -> ErrorState(stringResource(R.string.genres_error_title), stringResource(R.string.catalog_offline_text), onRetry, details = state.message)
        UiState.Empty -> Text(stringResource(R.string.genres_empty), style = AppType.BodyL, color = AppColors.Muted, modifier = Modifier.padding(start = 40.dp, top = 32.dp))
        UiState.Loading -> BoxWithConstraints(Modifier.fillMaxSize()) {
            val (cols, w) = gridLayout(maxWidth - 28.dp - AppDimens.SafeH, 6)
            Row(Modifier.padding(start = 40.dp, top = GridDimens.FocusRoom), horizontalArrangement = Arrangement.spacedBy(GridDimens.Gap)) {
                repeat(cols) { Skeleton(Modifier.size(w, w * 4f / 3f)) }
            }
        }
    }
}

/**
 * Сетка плиток одной ширины: колонок не меньше [minColumns], плитка от [minCard] до [maxCard].
 * Едет целыми рядами, как каталог ([EdgeGrid]): раньше → во «Франшизах» подталкивал её вверх.
 */
@Composable
private fun <T> TileGrid(
    items: List<T>,
    state: LazyGridState,
    pad: PaddingValues,
    minColumns: Int,
    minCard: Dp,
    maxCard: Dp,
    key: (T) -> Any,
    tile: @Composable (T, Dp) -> Unit,
) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val inner = maxWidth - 28.dp - AppDimens.SafeH
        val fit = ((inner + GridDimens.Gap) / (minCard + GridDimens.Gap)).toInt()
        val cols = maxOf(minColumns, fit, 1)
        val w = ((inner - GridDimens.Gap * (cols - 1)) / cols).coerceAtMost(maxCard)
        EdgeGrid(state, cols, remember(items) { items.map(key) }, pad) { cell ->
            itemsIndexed(items, key = { _, t -> key(t) }) { i, t -> Box(cell(i)) { tile(t, w) } }
        }
    }
}

/** Плитка жанра 3:4 (§3.3 GenreTile): картинка жанра, внизу затемнение с названием и числом релизов. */
@Composable
fun GenreTile(g: GenreDto, width: Dp, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(AppDimens.RadiusCard)
    val interaction = rememberInteractions()
    val res = LocalResources.current
    val count = g.totalReleases?.let { Format.releases(res, it) }
    Surface(
        onClick = onClick,
        interactionSource = interaction,
        modifier = modifier
            .size(width, width * 4f / 3f)
            .tvFocus(FocusScale.Poster, shape, interaction = interaction, decor = g.id)
            .semantics { contentDescription = listOfNotNull(g.name, count).joinToString(", ") },
        shape = ClickableSurfaceDefaults.shape(shape),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1f, pressedScale = 1f),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = AppColors.Card,
            focusedContainerColor = AppColors.Card,
            pressedContainerColor = AppColors.Card,
        ),
    ) {
        Box(Modifier.fillMaxSize()) {
            DeferredImage(ImageUrlResolver.resolve(g.image?.best()), Modifier.fillMaxSize())
            Box(
                Modifier
                    .fillMaxSize()
                    .background(Brush.verticalGradient(0.4f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.88f))),
            )
            Column(Modifier.align(Alignment.BottomStart).padding(10.dp)) {
                Text(
                    g.name,
                    style = AppType.BodyStrong.copy(hyphens = Hyphens.Auto, lineBreak = LineBreak.Paragraph),
                    color = Color.White, maxLines = 3, overflow = TextOverflow.Ellipsis,
                )
                // узкая плитка: «512 релизов» не влезает — тогда только число
                if (count != null) FitText(listOf(count, g.totalReleases.toString()), style = AppType.Caption, color = Color.White.copy(alpha = 0.72f))
            }
        }
    }
}

/** «2019–2020» или «2019». */
fun FranchiseDto.years(): String? {
    val a = firstYear
    val b = lastYear
    return when {
        a != null && b != null && b != a -> "$a–$b"
        a != null -> "$a"
        b != null -> "$b"
        else -> null
    }
}

/** Вместо широкой картинки — вертикальный постер части: показываем его верх, где лица, а не середину. */
fun FranchiseDto.imageAlignment(): Alignment =
    if (image?.best()?.contains("/posters/") == true) BiasAlignment(0f, -0.6f) else Alignment.Center

/** Карточка франшизы 16:9 (§3.3 WideCard): под картинкой название и «2019–2020 · 2 части». */
@Composable
fun FranchiseCard(f: FranchiseDto, width: Dp, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(AppDimens.RadiusCard)
    val interaction = rememberInteractions()
    val res = LocalResources.current
    val parts = f.totalReleases?.takeIf { it > 0 }?.let { Format.parts(res, it) }
    val meta = listOfNotNull(f.years(), parts).joinToString(" · ")
    val short = listOfNotNull(f.years()).joinToString()
    Column(modifier.width(width)) {
        Surface(
            onClick = onClick,
            interactionSource = interaction,
            modifier = Modifier
                .size(width, width * 9f / 16f)
                .tvFocus(FocusScale.Poster, shape, interaction = interaction, decor = f.id.hashCode())
                .semantics { contentDescription = listOf(f.name, meta).filter { it.isNotEmpty() }.joinToString(", ") },
            shape = ClickableSurfaceDefaults.shape(shape),
            scale = ClickableSurfaceDefaults.scale(focusedScale = 1f, pressedScale = 1f),
            colors = ClickableSurfaceDefaults.colors(
                containerColor = AppColors.Card,
                focusedContainerColor = AppColors.Card,
                pressedContainerColor = AppColors.Card,
            ),
        ) {
            DeferredImage(ImageUrlResolver.resolve(f.image?.best()), Modifier.fillMaxSize(), f.imageAlignment())
        }
        Spacer(Modifier.height(10.dp))
        if (meta.isNotEmpty()) {
            FitText(listOf(meta, short).filter { it.isNotEmpty() }.distinct(), style = AppType.Caption, color = AppColors.Faint)
            Spacer(Modifier.height(2.dp))
        }
        Text(f.name, style = AppType.BodyStrong, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}
