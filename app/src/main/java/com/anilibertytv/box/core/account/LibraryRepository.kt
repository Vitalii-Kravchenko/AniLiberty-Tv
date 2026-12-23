package com.anilibertytv.box.core.account

import com.anilibertytv.box.core.data.DiskCache
import com.anilibertytv.shared.account.AccountApi
import com.anilibertytv.shared.account.CollectionType
import com.anilibertytv.shared.account.SessionExpiredException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import java.util.concurrent.atomic.AtomicInteger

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
    private val disk: DiskCache,
    /** Сеть вернулась: дочитываем то, что без неё не получили. */
    networkBack: Flow<Unit> = emptyFlow(),
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _favorites = MutableStateFlow<Set<Int>>(emptySet())
    val favorites: StateFlow<Set<Int>> = _favorites.asStateFlow()

    private val _collections = MutableStateFlow<Map<Int, CollectionType>>(emptyMap())
    val collections: StateFlow<Map<Int, CollectionType>> = _collections.asStateFlow()

    /** Растёт при каждом изменении: «Моё» перечитывает открытую вкладку. */
    private val _version = MutableStateFlow(0)
    val version: StateFlow<Int> = _version.asStateFlow()

    /** Список получен с сервера в этом запуске, а не взят с диска. */
    @Volatile private var loaded = false
    private val refreshLock = Mutex()

    /** Растёт в начале и в конце каждого нажатия ♥ и смены коллекции. */
    private val edits = AtomicInteger()

    /** Не получилось сохранить изменение: корень показывает подсказку (сеть, сервер). */
    private val _failures = kotlinx.coroutines.flow.MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val failures: kotlinx.coroutines.flow.SharedFlow<Unit> = _failures

    init {
        scope.launch {
            session.onSignedIn.collect { fresh ->
                loaded = false
                if (!fresh) restore()
                runCatching { refresh() }
            }
        }
        scope.launch { networkBack.collect { runCatching { refreshIfNeeded() } } }
        scope.launch {
            session.session.collect {
                if (it is Session.Guest) {
                    loaded = false
                    _favorites.value = emptySet()
                    _collections.value = emptyMap()
                    // вышли — сохранённые страницы «Моё» больше ничьи
                    disk.remove(DiskCache.MY_PREFIX)
                }
            }
        }
    }

    /**
     * Без интернета приложение запускалось с пустым избранным: ♥ на постерах не было, а «Моё»
     * оставалось пустым, хотя его страницы лежат на диске. Поэтому ID лежат рядом с ними.
     */
    private suspend fun restore() {
        val ids = disk.read(IDS_KEY, LibraryIds.serializer())?.value ?: return
        _favorites.value = ids.favorites
        _collections.value = ids.collections.mapNotNull { (id, type) -> CollectionType.of(type)?.let { id to it } }.toMap()
    }

    private suspend fun save() =
        disk.write(IDS_KEY, LibraryIds.serializer(), LibraryIds(_favorites.value, _collections.value.mapValues { it.value.apiValue }))

    suspend fun refresh() = refreshLock.withLock { fetch() }

    /** Список ещё с диска (запустились без сети, сервер не ответил) — получаем свежий. */
    suspend fun refreshIfNeeded() = refreshLock.withLock { if (!loaded) fetch() }

    private suspend fun fetch() {
        repeat(REFRESH_TRIES) {
            if (!session.session.value.isUser) return
            val before = edits.get()
            val favorites = api.favoriteIds()
            val collections = api.collectionIds()
            // пока шёл ответ, нажали ♥: он уже старый и вернул бы всё назад — спрашиваем ещё раз
            if (edits.get() != before) return@repeat
            _favorites.value = favorites
            _collections.value = collections
            loaded = true
            save()
            _version.update { it + 1 }
            return
        }
    }

    /** ♥: добавить или убрать. Возвращает новое состояние. */
    suspend fun toggleFavorite(releaseId: Int): Boolean {
        val add = releaseId !in _favorites.value
        edits.incrementAndGet()
        _favorites.update { if (add) it + releaseId else it - releaseId }
        try {
            if (add) api.addFavorite(releaseId) else api.removeFavorite(releaseId)
        } catch (e: Exception) {
            undo(e) { _favorites.update { if (add) it - releaseId else it + releaseId } }
            throw e
        } finally {
            edits.incrementAndGet()
        }
        save()
        _version.update { it + 1 }
        return add
    }

    /**
     * Не сохранилось — значок возвращается. Кроме закрытой сессии: зритель уже гость, список очищен,
     * и ♥, который он снимал, вернулся бы к нему один.
     */
    private inline fun undo(e: Exception, block: () -> Unit) { if (e !is SessionExpiredException) block() }

    /** Коллекция релиза; null — убрать из коллекций. */
    suspend fun setCollection(releaseId: Int, type: CollectionType?) {
        val before = _collections.value[releaseId]
        if (before == type) return
        edits.incrementAndGet()
        _collections.update { if (type == null) it - releaseId else it + (releaseId to type) }
        try {
            if (type == null) api.removeFromCollection(releaseId) else api.setCollection(releaseId, type)
        } catch (e: Exception) {
            undo(e) { _collections.update { if (before == null) it - releaseId else it + (releaseId to before) } }
            throw e
        } finally {
            edits.incrementAndGet()
        }
        save()
        _version.update { it + 1 }
    }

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
            } catch (_: SessionExpiredException) {
                // «Сессия закончилась» приложение покажет само — «Проверьте интернет» поверх неё ни к чему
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

    private companion object {
        const val IDS_KEY = DiskCache.MY_PREFIX + "ids"
        const val REFRESH_TRIES = 3
    }
}

/** ID избранного и коллекций на диске: значения коллекций — как в API. */
@Serializable
internal data class LibraryIds(val favorites: Set<Int> = emptySet(), val collections: Map<Int, String> = emptyMap())
