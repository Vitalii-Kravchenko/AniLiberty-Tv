package com.anilibertytv.shared.mirror

import io.ktor.client.plugins.ClientRequestException
import io.ktor.client.plugins.HttpRequestTimeoutException
import io.ktor.client.plugins.ServerResponseException
import io.ktor.utils.io.errors.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Список зеркал API и автоматическое переключение между ними.
 *
 * Правило (PLAN §6.3): при ошибке соединения, таймауте или ответе 5xx запрос
 * повторяется на следующем зеркале; последнее рабочее запоминается и при
 * следующем запуске используется первым. Ответ 4xx — это ошибка самого запроса,
 * другое зеркало её не исправит, поэтому он пробрасывается сразу.
 */
class MirrorManager(
    defaults: List<String>,
    private val store: MirrorStore = InMemoryMirrorStore(),
) {
    private val mutex = Mutex()
    private val _mirrors = MutableStateFlow(defaults.map(::normalize).distinct())
    private val _current = MutableStateFlow(_mirrors.value.first())
    private var restored = false

    /** Все известные зеркала в порядке перебора. */
    val mirrors: StateFlow<List<String>> = _mirrors.asStateFlow()

    /** Зеркало, через которое сейчас идут запросы. */
    val current: StateFlow<String> = _current.asStateFlow()

    /** Ручной выбор зеркала из настроек (пустая строка или null — «Авто»). */
    private var pinned: String? = null

    fun pin(baseUrl: String?) {
        pinned = baseUrl?.takeIf { it.isNotBlank() }?.let(::normalize)
        pinned?.let { _current.value = it }
    }

    /**
     * Добавляет зеркала из `/app/status` (`available_api_endpoints`).
     * Новые ставятся сразу после текущего: сервер знает, какие адреса сейчас живы.
     */
    fun mergeFromStatus(endpoints: List<String>) {
        val fresh = endpoints.map(::normalize).filter { it.startsWith("https://") }
        if (fresh.isEmpty()) return
        _mirrors.value = (fresh + _mirrors.value).distinct()
    }

    /** Выполняет [block] на текущем зеркале, при сбое — на следующих. */
    suspend fun <T> execute(block: suspend (baseUrl: String) -> T): T {
        restoreOnce()
        val order = orderedCandidates()
        var lastError: Throwable? = null
        for (base in order) {
            try {
                val result = block(base)
                if (_current.value != base) {
                    _current.value = base
                    store.saveLastWorking(base)
                }
                return result
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                if (!isMirrorProblem(e)) throw e
                lastError = e
            }
        }
        throw AllMirrorsFailedException(order, lastError)
    }

    private suspend fun restoreOnce() = mutex.withLock {
        if (restored) return@withLock
        restored = true
        store.lastWorking()?.let(::normalize)?.let { saved ->
            if (saved !in _mirrors.value) _mirrors.value = listOf(saved) + _mirrors.value
            if (pinned == null) _current.value = saved
        }
    }

    private fun orderedCandidates(): List<String> {
        pinned?.let { return listOf(it) }
        val all = _mirrors.value
        val cur = _current.value
        return listOf(cur) + all.filter { it != cur }
    }

    companion object {
        fun normalize(url: String): String = url.trim().trimEnd('/')

        /** Проблема зеркала (а не запроса): сеть, таймаут, 5xx. */
        fun isMirrorProblem(e: Throwable): Boolean = when (e) {
            is ServerResponseException -> true
            is HttpRequestTimeoutException -> true
            is ClientRequestException -> false
            is IOException -> true
            else -> e.cause?.let(::isMirrorProblem) ?: false
        }
    }
}

/** Все зеркала недоступны: показываем экран «Нет соединения» (§4.15). */
class AllMirrorsFailedException(val tried: List<String>, cause: Throwable?) :
    Exception("Все зеркала недоступны: ${tried.joinToString()}", cause)
