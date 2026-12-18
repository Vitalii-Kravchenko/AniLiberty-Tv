package com.anilibertytv.shared.ads

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withTimeout

/** Итог предварительной проверки рекламы (§7.6). */
enum class AdProbeResult {
    /** Нашёлся ролик, который приставка может сыграть, и его файл отвечает. */
    Available,
    /** Документы пришли, но ролика нет: сети ответили «объявлений нет», не ответили вовремя или файл недоступен. */
    NoFill,
    /** Сеть не ответила вовсе (даже manifest.xml) — судить нельзя. */
    Unknown,
}

/**
 * Предварительная проверка рекламы (§7.6): тот же водопад VAST, что и перед серией, но без показа.
 * Ни impression, ни событий, ни ошибок в сети не отправляется — проверка для сетей выглядит как
 * запрос без показа. Первый ролик, который приставка умеет играть и чей файл отвечает
 * ([reachable]), — значит, реклама есть; дальше не идём.
 *
 * Зачем: там, куда рекламу не продают (Польша), каждая первая серия показывала «Реклама
 * загружается» 10–15 с и запускалась сама. Если проверка заранее увидела пустой водопад,
 * экран рекламы перед серией не появляется вовсе (та же пауза, что после пустого показа).
 */
class AdProbe(
    private val fetch: suspend (String) -> String,
    private val canPlay: (String) -> Boolean,
    private val reachable: suspend (MediaFile) -> Boolean,
    private val preferredWidth: Int,
    private val macros: MacroContext,
    private val timeouts: AdTimeouts = AdTimeouts(),
    /** Вся проверка, мс: дольше бюджета показа, ей не надо спешить. */
    private val totalMs: Long = 30_000,
) {
    private val _trace = mutableListOf<String>()

    /** Что ответили сети — для журнала, как у показа. */
    val trace: List<String> get() = _trace

    suspend fun run(tagUrl: String): AdProbeResult {
        var answered = 0
        var found = false
        val resolver = VastResolver(
            fetch = { url -> fetch(url).also { answered++ } },
            canPlay = canPlay,
            preferredWidth = preferredWidth,
            requestMacros = macros,
            onChainError = { _, _ -> },
            timeoutMs = timeouts.documentTimeoutMs,
            maxDepth = timeouts.maxDepth,
            trace = { if (_trace.size < MAX_TRACE) _trace += it },
        )
        try {
            withTimeout(totalMs) {
                resolver.resolve(tagUrl) { c ->
                    val ok = runCatching { reachable(c.media) }.getOrElse { if (it is CancellationException) throw it else false }
                    if (ok) found = true else if (_trace.size < MAX_TRACE) _trace += "${hostOf(c.media.url)}: файл ролика не отвечает"
                    !ok
                }
            }
        } catch (e: TimeoutCancellationException) {
            if (_trace.size < MAX_TRACE) _trace += "проверка не уложилась в ${totalMs / 1000} с"
        }
        return when {
            found -> AdProbeResult.Available
            answered == 0 -> AdProbeResult.Unknown
            else -> AdProbeResult.NoFill
        }
    }

    private companion object {
        const val MAX_TRACE = 12
    }
}
