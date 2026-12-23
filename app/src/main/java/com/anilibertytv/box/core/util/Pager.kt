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

    /** Идёт тихое перечитывание; [wanted] — за это время дошли до конца списка и ждут продолжения. */
    private var refreshing = false
    private var wanted = false
    private var source: (suspend (Int) -> PageDto<T>) = load

    /** Начать заново (новые фильтры). [newLoad] заменяет источник страниц. */
    fun reset(newLoad: (suspend (Int) -> PageDto<T>)? = null) {
        job?.cancel()
        if (newLoad != null) source = newLoad
        page = 0
        refreshing = false
        _state.value = PagedState()
        next()
    }

    /** Догрузить следующую страницу, если она есть и сейчас ничего не грузится. */
    fun loadMore() {
        val s = _state.value
        if (refreshing) wanted = true
        if (s.loading || s.end || s.error != null) return
        next()
    }

    /**
     * Тихо перечитать все загруженные страницы: пока грузятся, на экране прежний список — с фокусом
     * на той же карточке. Не вышло — он и остаётся.
     */
    fun refresh() {
        // следующая страница уже ждала или грузилась — после перечитывания запросим её снова
        wanted = if (refreshing) wanted else _state.value.loading && page > 0
        job?.cancel()
        refreshing = true
        _state.update { it.copy(loading = true, error = null) }
        job = scope.launch {
            try {
                val pages = page.coerceAtLeast(1)
                val items = ArrayList<T>()
                var n = 0
                do {
                    val p = source(++n)
                    items += p.data
                    val pg = p.meta.pagination
                    val end = p.data.isEmpty() || n >= pg.totalPages
                    if (end || n == pages) _state.value = PagedState(items.distinctBy(key), total = pg.total, loading = false, end = end)
                } while (!end && n < pages)
                page = n
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(loading = false) }
            }
            refreshing = false
            if (wanted) loadMore()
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
