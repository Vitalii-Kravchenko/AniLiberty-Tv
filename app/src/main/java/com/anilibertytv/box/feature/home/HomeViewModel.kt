package com.anilibertytv.box.feature.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.anilibertytv.box.core.util.UiState
import com.anilibertytv.shared.api.AniLibertyApi
import com.anilibertytv.shared.model.ReleaseShortDto
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

/** Данные главной на этапе 0: статус API (зеркало, страна) и ряд «Новые эпизоды». */
data class HomeData(
    val mirror: String,
    val country: String?,
    val latest: List<ReleaseShortDto>,
)

@HiltViewModel
class HomeViewModel @Inject constructor(private val api: AniLibertyApi) : ViewModel() {

    private val _state = MutableStateFlow<UiState<HomeData>>(UiState.Loading)
    val state: StateFlow<UiState<HomeData>> = _state.asStateFlow()

    init { load() }

    fun load() {
        _state.value = UiState.Loading
        viewModelScope.launch {
            _state.value = try {
                val status = api.appStatus()
                val latest = api.latestReleases()
                if (latest.isEmpty()) UiState.Empty
                else UiState.Content(HomeData(api.mirrors.current.value, status.request?.country, latest))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                UiState.Error(e.message ?: e::class.simpleName.orEmpty())
            }
        }
    }
}
