package com.anilibertytv.box.feature.genres

import com.anilibertytv.box.feature.seasonal.garlandRoom
import com.anilibertytv.box.core.designsystem.cardDecor
import com.anilibertytv.box.feature.common.returnFocus
import com.anilibertytv.box.feature.common.keepErrorWhileLoading
import com.anilibertytv.box.feature.common.rememberTvGridState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import androidx.tv.material3.Text
import com.anilibertytv.box.R
import com.anilibertytv.box.core.designsystem.AppColors
import com.anilibertytv.box.core.designsystem.rememberFocusMemory
import com.anilibertytv.box.core.designsystem.AppDimens
import com.anilibertytv.box.core.designsystem.AppType
import com.anilibertytv.box.core.designsystem.DeferredImage
import com.anilibertytv.box.core.designsystem.GridPoster
import com.anilibertytv.box.core.designsystem.Skeleton
import com.anilibertytv.box.core.designsystem.yearAndType
import com.anilibertytv.box.core.util.Format
import com.anilibertytv.box.core.util.UiState
import com.anilibertytv.box.feature.common.ErrorState
import com.anilibertytv.box.feature.common.GridSkeleton
import com.anilibertytv.box.feature.common.ReleaseGrid
import com.anilibertytv.box.feature.common.gridMinColumns
import com.anilibertytv.box.feature.common.routeKey
import com.anilibertytv.box.core.data.FranchiseCovers
import com.anilibertytv.box.navigation.FranchiseRoute
import com.anilibertytv.shared.api.AniLibertyApi
import com.anilibertytv.shared.image.ImageUrlResolver
import com.anilibertytv.shared.model.FranchiseDto
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

/** Франшиза со всеми частями (`/anime/franchises/{id}`). */
@HiltViewModel
class FranchiseViewModel @Inject constructor(
    savedState: SavedStateHandle,
    private val api: AniLibertyApi,
    private val covers: FranchiseCovers,
) : ViewModel() {
    private val id = savedState.toRoute<FranchiseRoute>().id
    private val _state = MutableStateFlow<UiState<FranchiseDto>>(UiState.Loading)
    val state: StateFlow<UiState<FranchiseDto>> = _state.asStateFlow()

    private var loading: Job? = null

    init { load() }

    fun load() {
        _state.value = UiState.Loading
        // новый запрос важнее прежнего: тот мог зависнуть без сети и упасть позже — уже после удачного ответа
        loading?.cancel()
        loading = viewModelScope.launch {
            val f = try {
                api.franchise(id)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.value = UiState.Error(e.message ?: e::class.simpleName.orEmpty())
                return@launch
            }
            _state.value = UiState.Content(f)
            // своей картинки нет — кадр одной из частей
            covers.complete(listOf(f)).collect { _state.value = UiState.Content(it.single()) }
        }
    }
}

@Composable
fun FranchiseScreen(onOpenRelease: (String) -> Unit, viewModel: FranchiseViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    FranchiseContent(state, onOpenRelease, viewModel::load)
}

/**
 * Франшиза (§4.11): сверху картинка, название, английское название и «2019–2020 · 2 части ·
 * 24 эпизода · 10 часов», ниже все части по порядку — постер с меткой «Часть N», год, тип
 * и число эпизодов.
 */
@Composable
fun FranchiseContent(state: UiState<FranchiseDto>, onOpen: (String) -> Unit, onRetry: () -> Unit) {
    val memory = rememberFocusMemory<Int>()
    var lastFocus by memory
    val first = remember { FocusRequester() }
    val restore = remember { FocusRequester() }
    val grid = rememberTvGridState()
    val f = (state as? UiState.Content)?.data
    val parts = f?.releases.orEmpty().sortedBy { it.sortOrder }.mapNotNull { it.release }

    returnFocus(memory, parts.map { it.id }, grid, restore, otherwise = first, before = 1)

    val pad = PaddingValues(start = 28.dp, end = AppDimens.SafeH, top = AppDimens.SafeV + 8.dp - garlandRoom(), bottom = AppDimens.SafeV + 24.dp)
    val minCols = gridMinColumns(6)
    when (val state = state.keepErrorWhileLoading()) {
        is UiState.Content -> ReleaseGrid(
            items = parts,
            modifier = Modifier.padding(top = garlandRoom()),
            state = grid,
            minColumns = minCols,
            contentPadding = pad,
            header = { _ ->
                item(key = "header", span = { GridItemSpan(maxLineSpan) }, contentType = "header") { FranchiseHeader(state.data) }
            },
        ) { r, i, w ->
            val eps = r.episodesTotal?.takeIf { it > 0 } ?: r.episodes.size.takeIf { it > 0 }
            val base = r.yearAndType()
            GridPoster(
                title = r.name.main,
                poster = ImageUrlResolver.resolve(r.poster?.best()),
                width = w,
                rating = r.rating?.average,
                releaseId = r.id,
                // в узкой колонке тип уступает место числу эпизодов: «2025 • 12 эп.»
                meta = listOfNotNull(base.ifEmpty { null }, eps?.let { stringResource(R.string.fmt_episodes_short, it) }).joinToString(" • "),
                metaShort = listOfNotNull(r.year?.toString(), eps?.let { stringResource(R.string.fmt_episodes_short, it) }).joinToString(" • ").ifEmpty { null },
                label = listOf(stringResource(R.string.franchise_part, i + 1), "${i + 1}"),
                onClick = { onOpen(r.routeKey) },
                modifier = Modifier
                    .then(if (i == 0) Modifier.focusRequester(first) else Modifier)
                    .then(if (r.id == lastFocus) Modifier.focusRequester(restore) else Modifier)
                    .onFocusChanged { if (it.hasFocus) lastFocus = r.id },
            )
        }
        is UiState.Error -> ErrorState(stringResource(R.string.franchise_error_title), stringResource(R.string.catalog_offline_text), onRetry, details = state.message)
        else -> Column(Modifier.fillMaxSize().padding(top = AppDimens.SafeV + 8.dp)) {
            Row(Modifier.padding(start = 40.dp)) {
                Skeleton(Modifier.size(288.dp, 162.dp))
                Spacer(Modifier.width(24.dp))
                Column {
                    Skeleton(Modifier.size(320.dp, 36.dp))
                    Spacer(Modifier.height(12.dp))
                    Skeleton(Modifier.size(220.dp, 18.dp))
                }
            }
            GridSkeleton(minColumns = minCols, contentPadding = PaddingValues(start = 28.dp, end = AppDimens.SafeH, top = 24.dp))
        }
    }
}

@Composable
private fun FranchiseHeader(f: FranchiseDto) {
    val res = LocalResources.current
    val count = f.releases.size.takeIf { it > 0 } ?: f.totalReleases ?: 0
    val stats = listOfNotNull(
        f.years(),
        count.takeIf { it > 0 }?.let { Format.parts(res, it) },
        f.totalEpisodes?.takeIf { it > 0 }?.let { Format.episodes(res, it) },
        f.totalDuration?.takeIf { it.isNotBlank() },
    ).joinToString(" · ")
    Row(Modifier.padding(start = 12.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(288.dp, 162.dp).cardDecor(f.id.hashCode()).clip(RoundedCornerShape(AppDimens.RadiusCard)).background(AppColors.Card)) {
            DeferredImage(ImageUrlResolver.resolve(f.image?.best()), Modifier.fillMaxSize(), f.imageAlignment())
        }
        Spacer(Modifier.width(24.dp))
        Column(Modifier.weight(1f)) {
            Text(stringResource(R.string.release_franchise), style = AppType.Label, color = AppColors.BrandSoft, maxLines = 1)
            Spacer(Modifier.height(4.dp))
            Text(f.name, style = AppType.H1, maxLines = 2, overflow = TextOverflow.Ellipsis)
            f.nameEnglish?.takeIf { it.isNotBlank() && it != f.name }?.let {
                Spacer(Modifier.height(2.dp))
                Text(it, style = AppType.BodyL, color = AppColors.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (stats.isNotEmpty()) {
                Spacer(Modifier.height(10.dp))
                Text(stats, style = AppType.Body, color = AppColors.Text, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}
