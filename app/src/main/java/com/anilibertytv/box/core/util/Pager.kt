package com.anilibertytv.box.core.util

import com.anilibertytv.shared.model.PageDto
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Состояние постраничного списка: что уже загружено, сколько всего и что сейчас происходит. */
data class PagedState<T>(
    val items: List<T> = emptyList(),
    val total: Int? = null,
    val loading: Boolean = true,
    val error: String? = null,
    val end: Boolean = false,
) {
    /** Первая страница ещё не пришла. */
    val firstLoad: Boolean get() = loading && items.isEmpty()
}

/**
 * Бесконечная подгрузка (§4.7): страницы по [pageSize], следующая — когда фокус подходит к концу
 * ([loadMore]). Новый [reset] отменяет загрузку старого запроса, поэтому ответы не перемешиваются.
 * Повторы (релиз переехал между страницами, пока листали) отбрасываются по [key].
 */
class Pager<T>(
    private val scope: CoroutineScope,
    private val key: (T) -> Any,
    private val load: suspend (page: Int) -> PageDto<T>,
) {
    private val _state = MutableStateFlow(PagedState<T>())
    val state: StateFlow<PagedState<T>> = _state.asStateFlow()

    private var page = 0
    private var job: Job? = null
    private var source: (suspend (Int) -> PageDto<T>) = load

    /** Начать заново (новые фильтры). [newLoad] заменяет источник страниц. */
    fun reset(newLoad: (suspend (Int) -> PageDto<T>)? = null) {
        job?.cancel()
        if (newLoad != null) source = newLoad
        page = 0
        _state.value = PagedState()
        next()
    }

    /** Догрузить следующую страницу, если она есть и сейчас ничего не грузится. */
    fun loadMore() {
        val s = _state.value
        if (s.loading || s.end || s.error != null) return
        next()
    }

    /**
     * Тихо перечитать с первой страницы: пока грузится, на экране прежний список — с фокусом на той
     * же карточке. Не вышло — он и остаётся.
     */
    fun refresh() {
        job?.cancel()
        _state.update { it.copy(loading = true, error = null) }
        job = scope.launch {
            try {
                val p = source(1)
                page = 1
                val pg = p.meta.pagination
                _state.value = PagedState(p.data.distinctBy(key), total = pg.total, loading = false, end = p.data.isEmpty() || pg.totalPages <= 1)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(loading = false) }
            }
        }
    }

    /** Повторить после ошибки. */
    fun retry() {
        _state.update { it.copy(error = null) }
        next()
    }

    private fun next() {
        val wanted = page + 1
        _state.update { it.copy(loading = true, error = null) }
        job = scope.launch {
            try {
                val p = source(wanted)
                page = wanted
                _state.update { s ->
                    val seen = s.items.mapTo(HashSet()) { key(it) }
                    val fresh = p.data.filter { seen.add(key(it)) }
                    val pg = p.meta.pagination
                    s.copy(
                        items = s.items + fresh,
                        total = pg.total,
                        loading = false,
                        end = p.data.isEmpty() || wanted >= pg.totalPages,
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(loading = false, error = e.message ?: e::class.simpleName.orEmpty()) }
            }
        }
    }
}
