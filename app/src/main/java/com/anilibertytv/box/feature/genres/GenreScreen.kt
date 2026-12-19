package com.anilibertytv.box.feature.genres

import com.anilibertytv.box.feature.common.keepErrorWhileLoading
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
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
import com.anilibertytv.box.core.designsystem.GridDimens
import com.anilibertytv.box.core.designsystem.requestFocusAfterFrame
import com.anilibertytv.box.core.util.Format
import com.anilibertytv.box.core.util.PagedState
import com.anilibertytv.box.core.util.Pager
import com.anilibertytv.box.feature.common.ErrorState
import com.anilibertytv.box.feature.common.GridSkeleton
import com.anilibertytv.box.feature.common.ReleaseGrid
import com.anilibertytv.box.feature.common.ReleaseGridCard
import com.anilibertytv.box.feature.common.gridMinColumns
import com.anilibertytv.box.navigation.GenreRoute
import com.anilibertytv.shared.api.AniLibertyApi
import com.anilibertytv.shared.model.ReleaseDto
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.StateFlow
import javax.inject.Inject

/** Релизы жанра (`/anime/genres/{id}/releases`) страницами по 30. */
@HiltViewModel
class GenreViewModel @Inject constructor(savedState: SavedStateHandle, private val api: AniLibertyApi) : ViewModel() {
    private val route = savedState.toRoute<GenreRoute>()
    val name: String = route.name
    private val pager = Pager<ReleaseDto>(viewModelScope, key = { it.id }) { page -> api.genreReleases(route.id, page) }
    val results: StateFlow<PagedState<ReleaseDto>> = pager.state

    init { pager.reset() }

    fun loadMore() = pager.loadMore()
    fun retry() = pager.retry()
}

@Composable
fun GenreScreen(onOpenRelease: (String) -> Unit, viewModel: GenreViewModel = hiltViewModel()) {
    val results by viewModel.results.collectAsStateWithLifecycle()
    GenreContent(viewModel.name, results, onOpenRelease, viewModel::loadMore, viewModel::retry)
}

/** Жанр: заголовок с числом релизов и сетка постеров с подгрузкой, как в каталоге. */
@Composable
fun GenreContent(name: String, results: PagedState<ReleaseDto>, onOpen: (String) -> Unit, onMore: () -> Unit, onRetry: () -> Unit) {
    var lastFocus by rememberFocusMemory<Int>()
    val first = remember { FocusRequester() }
    val restore = remember { FocusRequester() }
    val grid = rememberLazyGridState()
    val ready = results.items.isNotEmpty()

    LaunchedEffect(ready) {
        if (!ready) return@LaunchedEffect
        val ok = lastFocus != null && restore.requestFocusAfterFrame()
        if (!ok) first.requestFocusAfterFrame()
    }

    Column(Modifier.fillMaxSize().padding(top = AppDimens.SafeV + 8.dp)) {
        Column(Modifier.padding(start = 40.dp, end = AppDimens.SafeH)) {
            Text(name, style = AppType.H1, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(4.dp))
            val total = results.total
            Text(
                if (total != null) Format.releases(LocalResources.current, total) else " ",
                style = AppType.Body, color = AppColors.Muted, maxLines = 1,
            )
        }
        Spacer(Modifier.height(6.dp))
        val pad = PaddingValues(start = 28.dp, end = AppDimens.SafeH, top = GridDimens.FocusRoom, bottom = AppDimens.SafeV + 24.dp)
        val minCols = gridMinColumns(6)
        val failed = keepErrorWhileLoading(results.error, results.loading)
        when {
            ready -> ReleaseGrid(
                items = results.items,
                state = grid,
                minColumns = minCols,
                contentPadding = pad,
                loadingMore = results.loading,
                moreError = results.error != null,
                onRetryMore = onRetry,
                onNearEnd = onMore,
            ) { r, i, w ->
                ReleaseGridCard(
                    r, w, onOpen,
                    modifier = Modifier
                        .then(if (i == 0) Modifier.focusRequester(first) else Modifier)
                        .then(if (r.id == lastFocus) Modifier.focusRequester(restore) else Modifier)
                        .onFocusChanged { if (it.hasFocus) lastFocus = r.id },
                )
            }
            failed != null -> ErrorState(stringResource(R.string.genres_error_title), stringResource(R.string.catalog_offline_text), onRetry, details = failed)
            results.loading -> GridSkeleton(minColumns = minCols, contentPadding = pad)
            else -> Text(stringResource(R.string.genres_empty), style = AppType.BodyL, color = AppColors.Muted, modifier = Modifier.padding(start = 40.dp, top = 32.dp))
        }
    }
}
