package com.anilibertytv.shared.mirror

import io.ktor.client.plugins.ClientRequestException
import io.ktor.client.plugins.HttpRequestTimeoutException
import io.ktor.client.plugins.ResponseException
import io.ktor.client.plugins.ServerResponseException
import io.ktor.utils.io.errors.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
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
    /** Переключились на другое зеркало (для журнала ошибок, §6.8). */
    private val onSwitch: (from: String, to: String) -> Unit = { _, _ -> },
    /** Запрос не удался совсем: молчат все зеркала или ответ не разобрать (для журнала ошибок). */
    private val onFailed: (cause: Throwable) -> Unit = {},
) {
    private val mutex = Mutex()
    private val _mirrors = MutableStateFlow(defaults.map(::normalize).distinct())
    private val _current = MutableStateFlow(_mirrors.value.first())
    private var restored = false

    /** Все известные зеркала в порядке перебора. */
    val mirrors: StateFlow<List<String>> = _mirrors.asStateFlow()

    /** Зеркало, через которое сейчас идут запросы. */
    val current: StateFlow<String> = _current.asStateFlow()

    private val _pinned = MutableStateFlow<String?>(null)

    /** Зеркало, выбранное вручную в настройках; null — «Авто» (перебор при сбое). */
    val pinned: StateFlow<String?> = _pinned.asStateFlow()

    /**
     * Ручной выбор зеркала («Сеть и зеркала», §7.5): все запросы идут только через него,
     * без перебора. null или пустая строка — снова «Авто». Выбор запоминается.
     */
    suspend fun choose(baseUrl: String?) {
        restoreOnce()
        val url = baseUrl?.takeIf { it.isNotBlank() }?.let(::normalize)
        _pinned.value = url
        if (url != null) {
            if (url !in _mirrors.value) _mirrors.value = _mirrors.value + url
            _current.value = url
        }
        store.savePinned(url)
    }

    /** Все известные зеркала (после восстановления сохранённых). */
    suspend fun known(): List<String> {
        restoreOnce()
        return _mirrors.value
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
                    onSwitch(_current.value, base)
                    _current.value = base
                    store.saveLastWorking(base)
                }
                return result
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                // запрос отменили (рядом упал другой): зеркало ни при чём, и в журнал это не пишем — иначе
                // одна ошибка сервера на главной записывалась восемь раз
                currentCoroutineContext().ensureActive()
                if (!isMirrorProblem(e)) {
                    // 4xx — обычный ответ («не найдено», «неверный пароль»), его объясняет сам экран
                    if (e !is ResponseException) onFailed(e)
                    throw e
                }
                lastError = e
            }
        }
        lastError?.let(onFailed)
        throw AllMirrorsFailedException(order, lastError)
    }

    private suspend fun restoreOnce() = mutex.withLock {
        if (restored) return@withLock
        restored = true
        store.lastWorking()?.let(::normalize)?.let { saved ->
            if (saved !in _mirrors.value) _mirrors.value = listOf(saved) + _mirrors.value
            _current.value = saved
        }
        store.pinned()?.let(::normalize)?.let { pin ->
            if (pin !in _mirrors.value) _mirrors.value = _mirrors.value + pin
            _pinned.value = pin
            _current.value = pin
        }
    }

    private fun orderedCandidates(): List<String> {
        _pinned.value?.let { return listOf(it) }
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
    Exception("$MESSAGE: ${tried.joinToString()}", cause) {
    companion object {
        /** С этого начинается сообщение: по нему экран ошибки отличает молчащий сайт от остального. */
        const val MESSAGE = "Все зеркала недоступны"
    }
}
