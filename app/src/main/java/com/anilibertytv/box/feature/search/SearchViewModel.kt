package com.anilibertytv.box.feature.search

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.anilibertytv.box.core.datastore.UiPrefs
import com.anilibertytv.box.core.designsystem.KeyboardEvent
import com.anilibertytv.box.core.util.UiState
import com.anilibertytv.shared.api.AniLibertyApi
import com.anilibertytv.shared.catalog.CatalogFilter
import com.anilibertytv.shared.input.KeyboardLayout
import com.anilibertytv.shared.input.SearchHistory
import com.anilibertytv.shared.input.SearchRules
import com.anilibertytv.shared.input.TextInput
import com.anilibertytv.shared.input.VoicePolicy
import com.anilibertytv.shared.model.ReleaseDto
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

/** Раскладка клавиатуры: текущая и та, к которой вернёт «абв» из символов. */
data class KeyboardState(val layout: KeyboardLayout = KeyboardLayout.Russian, val previous: KeyboardLayout = KeyboardLayout.Russian)

/** Результаты живого поиска. [query] — по какому запросу; пустой — показываем «Популярное». */
data class SearchResults(
    val query: String = "",
    val loading: Boolean = false,
    val items: List<ReleaseDto> = emptyList(),
    val error: String? = null,
)

/**
 * Поиск (§4.8): текст набирается своей клавиатурой, запрос уходит через 400 мс после последней
 * буквы, начиная с 2 символов. История — до 20 запросов на устройстве, язык клавиатуры запоминается.
 */
@OptIn(FlowPreview::class)
@HiltViewModel
class SearchViewModel @Inject constructor(
    private val api: AniLibertyApi,
    private val prefs: UiPrefs,
    private val saved: SavedStateHandle,
) : ViewModel() {

    // набранное переживает закрытие приложения системой в фоне
    private val _input = MutableStateFlow(TextInput(saved.get<String>(KEY_TEXT).orEmpty()))
    val input: StateFlow<TextInput> = _input.asStateFlow()

    private val _keyboard = MutableStateFlow(KeyboardState())
    val keyboard: StateFlow<KeyboardState> = _keyboard.asStateFlow()

    private val _results = MutableStateFlow(SearchResults())
    val results: StateFlow<SearchResults> = _results.asStateFlow()

    /** «Повторить» для показанного запроса. */
    private val again = MutableSharedFlow<String>(extraBufferCapacity = 1)

    private val _popular = MutableStateFlow<UiState<List<ReleaseDto>>>(UiState.Loading)
    /** «Популярное» без запроса: онгоинги с самым высоким рейтингом. */
    val popular: StateFlow<UiState<List<ReleaseDto>>> = _popular.asStateFlow()

    val history: StateFlow<List<String>> = prefs.searchHistory.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    /** Правила голоса живут, пока жив процесс: «🎤 серый» сбрасывается при следующем запуске (§3.6). */
    val voicePolicy: VoicePolicy get() = sessionVoicePolicy

    init {
        viewModelScope.launch {
            if (prefs.searchLatin()) _keyboard.value = KeyboardState(KeyboardLayout.Latin, KeyboardLayout.Latin)
        }
        loadPopular()
        viewModelScope.launch { _input.collect { saved[KEY_TEXT] = it.text } }
        viewModelScope.launch {
            val typed = _input
                .map { SearchHistory.normalize(it.text) }
                .distinctUntilChanged()
                .debounce { if (SearchRules.shouldSearch(it)) SearchRules.DELAY_MS else 0L }
            // повтор — в той же очереди, что и набор: отдельный запрос со старым текстом мог ответить
            // позже нового и подменить его результаты
            merge(typed, again).collectLatest { q -> search(q) }
        }
    }

    private suspend fun search(q: String) {
        if (!SearchRules.shouldSearch(q)) {
            _results.value = SearchResults()
            return
        }
        _results.update { it.copy(query = q, loading = true, error = null) }
        _results.value = try {
            SearchResults(query = q, items = api.search(q))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            SearchResults(query = q, error = e.message ?: e::class.simpleName.orEmpty())
        }
    }

    fun loadPopular() {
        _popular.value = UiState.Loading
        viewModelScope.launch {
            _popular.value = try {
                val filter = CatalogFilter(sorting = "RATING_DESC", publishStatuses = setOf("IS_ONGOING"))
                UiState.Content(api.catalog(filter, page = 1, limit = 24).data)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                UiState.Error(e.message ?: e::class.simpleName.orEmpty())
            }
        }
    }

    fun retry() {
        if (_popular.value is UiState.Error) loadPopular()
        val q = _results.value.query
        if (q.isNotEmpty()) again.tryEmit(q)
    }

    fun onKey(e: KeyboardEvent) {
        when (e) {
            is KeyboardEvent.Type -> _input.update { it.type(e.char) }
            is KeyboardEvent.Backspace -> _input.update { it.backspace(e.count) }
            KeyboardEvent.Clear -> _input.update { it.clear() }
            KeyboardEvent.Shift -> _input.update { it.toggleShift() }
            KeyboardEvent.Lang -> {
                val next = when (_keyboard.value.layout) {
                    KeyboardLayout.Russian -> KeyboardLayout.Latin
                    KeyboardLayout.Latin -> KeyboardLayout.Russian
                    KeyboardLayout.Symbols -> if (_keyboard.value.previous == KeyboardLayout.Latin) KeyboardLayout.Latin else KeyboardLayout.Russian
                }
                setLanguage(next)
            }
            KeyboardEvent.Symbols -> _keyboard.update { k ->
                if (k.layout == KeyboardLayout.Symbols) k.copy(layout = k.previous) else KeyboardState(KeyboardLayout.Symbols, k.layout)
            }
            // системная клавиатура и голос — на стороне экрана
            KeyboardEvent.System, KeyboardEvent.Mic, KeyboardEvent.Action -> Unit
        }
    }

    private fun setLanguage(l: KeyboardLayout) {
        _keyboard.value = KeyboardState(l, l)
        // Caps Lock не переносится на другой язык
        _input.update { it.copy(shift = com.anilibertytv.shared.input.ShiftState.Off) }
        viewModelScope.launch { prefs.setSearchLatin(l == KeyboardLayout.Latin) }
    }

    /** Текст целиком: системная клавиатура, голос, запрос из Google Assistant. */
    fun setText(text: String) = _input.update { TextInput(maxLength = it.maxLength).typeAll(text) }

    /** Запрос стоит запомнить: открыли результат, нажали «Поиск» на системной клавиатуре, сказали голосом. */
    fun remember(query: String = _input.value.text) {
        if (!SearchRules.shouldSearch(query)) return
        viewModelScope.launch { prefs.updateSearchHistory { SearchHistory.add(it, query) } }
    }

    fun clearHistory() {
        viewModelScope.launch { prefs.updateSearchHistory { emptyList() } }
    }

    private companion object {
        const val KEY_TEXT = "text"
        val sessionVoicePolicy = VoicePolicy()
    }
}
