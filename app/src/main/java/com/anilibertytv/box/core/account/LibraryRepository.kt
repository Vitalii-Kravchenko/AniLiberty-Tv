package com.anilibertytv.box.core.account

import com.anilibertytv.shared.account.AccountApi
import com.anilibertytv.shared.account.CollectionType
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Избранное и коллекции (PLAN §7.3): ID держим в памяти, чтобы на любом постере значок ♥
 * и коллекции появлялся сразу, без запросов (§10.1: один `StateFlow<Set<id>>` на всё приложение).
 *
 * Изменения оптимистичные: значок меняется сразу, запрос идёт следом; при ошибке значение
 * возвращается назад, а экран показывает сообщение.
 */
class LibraryRepository(
    private val api: AccountApi,
    private val session: SessionRepository,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _favorites = MutableStateFlow<Set<Int>>(emptySet())
    val favorites: StateFlow<Set<Int>> = _favorites.asStateFlow()

    private val _collections = MutableStateFlow<Map<Int, CollectionType>>(emptyMap())
    val collections: StateFlow<Map<Int, CollectionType>> = _collections.asStateFlow()

    /** Растёт при каждом изменении: «Моё» перечитывает открытую вкладку. */
    private val _version = MutableStateFlow(0)
    val version: StateFlow<Int> = _version.asStateFlow()

    init {
        scope.launch { session.onSignedIn.collect { runCatching { refresh() } } }
        scope.launch {
            session.session.collect {
                if (it is Session.Guest) {
                    _favorites.value = emptySet()
                    _collections.value = emptyMap()
                }
            }
        }
    }

    suspend fun refresh() {
        if (!session.session.value.isUser) return
        _favorites.value = api.favoriteIds()
        _collections.value = api.collectionIds()
        _version.update { it + 1 }
    }

    /** ♥: добавить или убрать. Возвращает новое состояние. */
    suspend fun toggleFavorite(releaseId: Int): Boolean {
        val add = releaseId !in _favorites.value
        _favorites.update { if (add) it + releaseId else it - releaseId }
        try {
            if (add) api.addFavorite(releaseId) else api.removeFavorite(releaseId)
        } catch (e: Exception) {
            _favorites.update { if (add) it - releaseId else it + releaseId }
            throw e
        }
        _version.update { it + 1 }
        return add
    }

    /** Коллекция релиза; null — убрать из коллекций. */
    suspend fun setCollection(releaseId: Int, type: CollectionType?) {
        val before = _collections.value[releaseId]
        if (before == type) return
        _collections.update { if (type == null) it - releaseId else it + (releaseId to type) }
        try {
            if (type == null) api.removeFromCollection(releaseId) else api.setCollection(releaseId, type)
        } catch (e: Exception) {
            _collections.update { if (before == null) it - releaseId else it + (releaseId to before) }
            throw e
        }
        _version.update { it + 1 }
    }

    /** Не получилось сохранить изменение: корень показывает подсказку (сеть, сервер). */
    private val _failures = kotlinx.coroutines.flow.MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val failures: kotlinx.coroutines.flow.SharedFlow<Unit> = _failures

    /**
     * То же, но в фоне репозитория: запрос не отменяется, если экран закрыли сразу после нажатия.
     * Ошибка откатывает значок и сообщается через [failures].
     */
    fun launch(block: suspend LibraryRepository.() -> Unit) {
        scope.launch {
            try {
                block()
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: Exception) {
                _failures.tryEmit(Unit)
            }
        }
    }

    suspend fun rating(releaseId: Int): Int? = api.rating(releaseId)

    /** Оценка 1..10; null — снять оценку. */
    suspend fun setRating(releaseId: Int, score: Int?): Int? =
        if (score == null) {
            api.removeRating(releaseId)
            null
        } else {
            api.setRating(releaseId, score)
        }
}
