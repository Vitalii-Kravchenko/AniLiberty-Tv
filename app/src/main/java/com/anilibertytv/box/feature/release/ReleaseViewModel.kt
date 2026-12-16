package com.anilibertytv.box.feature.release

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import com.anilibertytv.box.core.database.ProgressRepository
import com.anilibertytv.box.core.util.UiState
import com.anilibertytv.box.navigation.ReleaseRoute
import com.anilibertytv.shared.api.AniLibertyApi
import com.anilibertytv.shared.model.FranchiseDto
import com.anilibertytv.shared.model.ReleaseDto
import com.anilibertytv.shared.player.PlaybackRules
import com.anilibertytv.shared.progress.LocalTimecode
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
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
import com.anilibertytv.box.core.data.ContentRepository
import com.anilibertytv.shared.team.TeamDirectory

data class ReleaseData(
    val release: ReleaseDto,
    val franchise: FranchiseDto?,
    val similar: List<ReleaseDto>,
    /** Команда AniLiberty — для карточки участника; null, если не загрузилась. */
    val team: TeamDirectory? = null,
)

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class ReleaseViewModel @Inject constructor(
    savedState: SavedStateHandle,
    private val api: AniLibertyApi,
    progress: ProgressRepository,
    private val content: ContentRepository,
) : ViewModel() {
    private val idOrAlias = savedState.toRoute<ReleaseRoute>().idOrAlias

    private val _state = MutableStateFlow<UiState<ReleaseData>>(UiState.Loading)
    val state: StateFlow<UiState<ReleaseData>> = _state.asStateFlow()

    /** Прогресс эпизодов этого релиза на устройстве: episodeId → таймкод. */
    val timecodes: StateFlow<Map<String, LocalTimecode>> = _state
        .filterIsInstance<UiState.Content<ReleaseData>>()
        .map { it.data.release.id }
        .flatMapLatest { id -> if (id > 0) progress.release(id) else emptyFlow() }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())

    init { load() }

    fun load() {
        if (_state.value !is UiState.Content) _state.value = UiState.Loading
        viewModelScope.launch {
            _state.value = try {
                val r = api.release(idOrAlias)
                coroutineScope {
                    val fr = async { runCatching { api.franchisesOf(r.id).firstOrNull() }.getOrNull() }
                    val sim = async { runCatching { api.recommended(r.id, 12) }.getOrDefault(emptyList()) }
                    val team = async { runCatching { content.team() }.getOrNull() }
                    // участники обычно приходят с релизом; если нет — отдельным запросом
                    val members = async { r.members.ifEmpty { runCatching { api.releaseMembers(r.id) }.getOrDefault(emptyList()) } }
                    val sorted = r.copy(episodes = PlaybackRules.ordered(r.episodes), members = members.await())
                    UiState.Content(ReleaseData(sorted, fr.await(), sim.await().filter { it.id != r.id }, team.await()))
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                UiState.Error(e.message ?: e::class.simpleName.orEmpty())
            }
        }
    }
}
