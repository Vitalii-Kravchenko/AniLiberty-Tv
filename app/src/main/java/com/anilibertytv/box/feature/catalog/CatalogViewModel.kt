package com.anilibertytv.box.feature.catalog

import com.anilibertytv.box.core.util.Freshness
import kotlinx.coroutines.Job
import com.anilibertytv.box.core.data.LuckyReleases
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.anilibertytv.box.core.data.CatalogRefs
import com.anilibertytv.box.core.data.ContentRepository
import com.anilibertytv.box.core.util.PagedState
import com.anilibertytv.box.core.util.Pager
import com.anilibertytv.box.core.util.UiState
import com.anilibertytv.shared.api.AniLibertyApi
import com.anilibertytv.shared.api.ApiJson
import com.anilibertytv.shared.catalog.CatalogFilter
import com.anilibertytv.shared.model.ReleaseDto
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Каталог (§4.7): фильтры меняются сразу, а запрос уходит через 500 мс после последнего изменения —
 * пока перебирают чипы, сеть не дёргается. Страницы по 30, подгрузка по мере листания.
 */
@OptIn(FlowPreview::class)
@HiltViewModel
class CatalogViewModel @Inject constructor(
    private val api: AniLibertyApi,
    private val content: ContentRepository,
    private val luckyReleases: LuckyReleases,
    private val saved: SavedStateHandle,
) : ViewModel() {

    private val _refs = MutableStateFlow<UiState<CatalogRefs>>(UiState.Loading)
    val refs: StateFlow<UiState<CatalogRefs>> = _refs.asStateFlow()

    // переживают закрытие приложения системой в фоне: вернулись — фильтры те же
    private val _filter = MutableStateFlow(
        saved.get<String>(KEY_FILTER)?.let { runCatching { ApiJson.decodeFromString(CatalogFilter.serializer(), it) }.getOrNull() } ?: CatalogFilter(),
    )
    /** Фильтры, как их видит пользователь (чипы подсвечиваются без задержки). */
    val filter: StateFlow<CatalogFilter> = _filter.asStateFlow()

    /** Фильтры, по которым загружена сетка. */
    private var applied = _filter.value

    private val fresh = Freshness(Freshness.SHOWN_TTL_MS)
    private val pager = Pager<ReleaseDto>(viewModelScope, key = { it.id }, saved) { page ->
        api.catalog(applied, page).also { if (page == 1) fresh.loaded() }
    }
    val results: StateFlow<PagedState<ReleaseDto>> = pager.state

    private var luckyJob: Job? = null
    private val _lucky = MutableStateFlow(false)
    /** Идёт запрос «Мне повезёт». */
    val luckyLoading: StateFlow<Boolean> = _lucky.asStateFlow()

    private val _open = Channel<String>(Channel.BUFFERED)
    /** Релиз, который надо открыть («Мне повезёт»). */
    val open: Flow<String> = _open.receiveAsFlow()

    init {
        loadRefs()
        pager.reset()
        viewModelScope.launch { _filter.drop(1).collect { saved[KEY_FILTER] = ApiJson.encodeToString(CatalogFilter.serializer(), it) } }
        viewModelScope.launch {
            _filter.drop(1).debounce(FILTER_DELAY_MS).collect { f ->
                if (f != applied) {
                    applied = f
                    pager.reset()
                }
            }
        }
    }

    fun loadRefs() {
        _refs.value = UiState.Loading
        viewModelScope.launch {
            _refs.value = try {
                UiState.Content(content.catalogRefs())
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                UiState.Error(e.message ?: e::class.simpleName.orEmpty())
            }
        }
    }

    fun update(change: (CatalogFilter) -> CatalogFilter) = _filter.update(change)

    fun reset() = _filter.update { CatalogFilter() }

    fun loadMore() = pager.loadMore()

    /** Каталог снова на экране: показан давно (телевизор выключали) — перечитываем, место остаётся. */
    fun onShown() {
        if (fresh.stale() && results.value.items.isNotEmpty()) pager.refresh()
    }

    fun retry() {
        if (_refs.value is UiState.Error) loadRefs()
        pager.retry()
    }

    /** «Мне повезёт»: случайный релиз (фильтров API не принимает, §4.7). */
    fun lucky() {
        if (_lucky.value) return
        _lucky.value = true
        luckyJob = viewModelScope.launch {
            try {
                luckyReleases.next()?.let { _open.send(it) }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // сеть подвела — кнопка просто снова доступна
            } finally {
                _lucky.value = false
            }
        }
    }

    /** Ушли из каталога, не дождавшись ответа: аниме не должно открыться само при возвращении. */
    fun cancelLucky() {
        luckyJob?.cancel()
        while (_open.tryReceive().isSuccess) Unit
    }

    companion object {
        const val FILTER_DELAY_MS = 500L
        private const val KEY_FILTER = "filter"
    }
}

/** Переключить элемент множества. */
fun <T> Set<T>.toggle(item: T): Set<T> = if (item in this) this - item else this + item
