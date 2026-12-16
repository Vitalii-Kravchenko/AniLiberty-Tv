package com.anilibertytv.box.feature.release

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import com.anilibertytv.box.core.account.LibraryRepository
import com.anilibertytv.box.core.account.SessionRepository
import com.anilibertytv.box.core.account.SyncRepository
import com.anilibertytv.box.core.database.ProgressRepository
import com.anilibertytv.shared.account.CollectionType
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
import kotlinx.coroutines.flow.combine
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

/** ♥, коллекция и своя оценка; для гостя кнопки ведут ко входу. */
data class ReleaseAccount(
    val signedIn: Boolean = false,
    val favorite: Boolean = false,
    val favorites: Int = 0,
    val collection: CollectionType? = null,
    val rating: Int? = null,
)

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class ReleaseViewModel @Inject constructor(
    savedState: SavedStateHandle,
    private val api: AniLibertyApi,
    private val progress: ProgressRepository,
    private val content: ContentRepository,
    private val library: LibraryRepository,
    private val sync: SyncRepository,
    private val session: SessionRepository,
) : ViewModel() {
    private val idOrAlias = savedState.toRoute<ReleaseRoute>().idOrAlias

    private val _state = MutableStateFlow<UiState<ReleaseData>>(UiState.Loading)
    val state: StateFlow<UiState<ReleaseData>> = _state.asStateFlow()

    private val ownRating = MutableStateFlow<Int?>(null)

    /** Было ли ♥ при открытии: от него считаем, на сколько поправить счётчик сайта. */
    @Volatile private var favAtLoad: Boolean? = null

    /** Прогресс эпизодов этого релиза на устройстве: episodeId → таймкод. */
    val timecodes: StateFlow<Map<String, LocalTimecode>> = _state
        .filterIsInstance<UiState.Content<ReleaseData>>()
        .map { it.data.release.id }
        .flatMapLatest { id -> if (id > 0) progress.release(id) else emptyFlow() }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())

    private val releaseId: Int get() = (_state.value as? UiState.Content)?.data?.release?.id ?: 0

    /** Аккаунт на странице релиза: ♥, коллекция, своя оценка (§4.5, §7.3). */
    val account: StateFlow<ReleaseAccount> = combine(
        session.session, library.favorites, library.collections, _state, ownRating,
    ) { s, favs, cols, st, rating ->
        val r = (st as? UiState.Content)?.data?.release
        val id = r?.id ?: 0
        val fav = id in favs
        // счётчик с сервера уже учитывает зрителя, если ♥ стояло при загрузке
        val base = r?.favorites ?: 0
        val count = when {
            favAtLoad == null || favAtLoad == fav -> base
            fav -> base + 1
            else -> (base - 1).coerceAtLeast(0)
        }
        ReleaseAccount(signedIn = s.isUser, favorite = fav, favorites = count, collection = cols[id], rating = rating)
    }.stateIn(viewModelScope, SharingStarted.Eagerly, ReleaseAccount())

    init {
        load()
        // вошли уже на странице: подтягиваем оценку и прогресс
        viewModelScope.launch { session.onSignedIn.collect { onAccount() } }
    }

    private fun onAccount() {
        val r = (_state.value as? UiState.Content)?.data?.release ?: return
        if (!session.session.value.isUser) return
        favAtLoad = r.id in library.favorites.value
        viewModelScope.launch { runCatching { ownRating.value = library.rating(r.id) } }
        viewModelScope.launch { runCatching { sync.pullRelease(r) } }
    }

    fun toggleFavorite() {
        val id = releaseId.takeIf { it > 0 } ?: return
        if (favAtLoad == null) favAtLoad = id in library.favorites.value
        library.launch { toggleFavorite(id) }
    }

    fun setCollection(type: CollectionType?) {
        val id = releaseId.takeIf { it > 0 } ?: return
        library.launch { setCollection(id, type) }
    }

    fun setRating(score: Int?) {
        val id = releaseId.takeIf { it > 0 } ?: return
        val before = ownRating.value
        ownRating.value = score
        library.launch {
            try {
                // сервер возвращает итоговую оценку; не верим ему, если ответ пустой
                val saved = setRating(id, score)
                if (score != null && saved != null) ownRating.value = saved
            } catch (e: Exception) {
                ownRating.value = before
                throw e
            }
        }
    }

    // ── меню эпизода (§4.4): на устройстве сразу, в аккаунт — через SyncRepository ──

    fun setWatched(ep: com.anilibertytv.shared.model.EpisodeDto, watched: Boolean) {
        val r = (_state.value as? UiState.Content)?.data?.release ?: return
        viewModelScope.launch { progress.setWatched(r, ep, watched) }
    }

    fun removeEpisode(ep: com.anilibertytv.shared.model.EpisodeDto) {
        viewModelScope.launch { progress.delete(ep.id) }
    }

    fun resetProgress() {
        val id = releaseId.takeIf { it > 0 } ?: return
        viewModelScope.launch { progress.resetRelease(id) }
    }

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
                }.also { _state.value = it; onAccount() }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                UiState.Error(e.message ?: e::class.simpleName.orEmpty())
            }
        }
    }
}
