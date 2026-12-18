package com.anilibertytv.shared.ads

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlin.random.Random

/** События проигрывателя ролика (платформа: ExoPlayer на Android). */
sealed interface CreativeEvent {
    /** Длительность известна (или нет — null). */
    data class Loaded(val durationSec: Double?) : CreativeEvent
    /** Кадры пошли: в первый раз — показ, после паузы — продолжение. */
    data object Playing : CreativeEvent
    data class Time(val currentSec: Double, val durationSec: Double) : CreativeEvent
    data object Paused : CreativeEvent
    data object Ended : CreativeEvent
    data class Failed(val code: Int) : CreativeEvent
}

/** Проигрыватель одного ролика. Все вызовы и события — в одном потоке (главном). */
interface AdCreativePlayer {
    fun load(media: MediaFile, events: (CreativeEvent) -> Unit)
    fun start()
    fun pause()
    fun resume()
    fun stop()
    fun destroy()
}

/** Номер ролика в блоке для «Реклама 1 из 3». */
data class AdPod(val position: Int, val size: Int)

/** Что показывать поверх ролика (§7.6, тексты сайта). */
data class AdState(
    val active: Boolean = false,
    val loading: Boolean = false,
    val currentSec: Double = 0.0,
    val durationSec: Double? = null,
    val skipAfterSec: Double? = null,
    val skippable: Boolean = false,
    val paused: Boolean = false,
    /** id объявления — ключ маркировки (erid, ИНН, компания). */
    val id: String? = null,
    val pod: AdPod? = null,
) {
    /** «Пропустить через N»: null — счётчика нет (пропуск недоступен или уже доступен). */
    val secondsUntilSkippable: Int?
        get() = if (skipAfterSec == null || skippable) null else kotlin.math.ceil(skipAfterSec - currentSec).toInt().coerceAtLeast(0)
}

/** Таймауты — как у плеера сайта. */
data class AdTimeouts(
    /** До начала первого ролика. */
    val budgetMs: Long = 15_000,
    /** До начала следующего ролика блока. */
    val nextAdBudgetMs: Long = 8_000,
    /** Ролик стоит без движения (непропускаемый / пропускаемый). */
    val bareStallMs: Long = 5_000,
    val skippableStallMs: Long = 10_000,
    /** Один VAST-документ. */
    val documentTimeoutMs: Long = 5_000,
    val maxDepth: Int = 5,
)

/**
 * Показ pre-roll перед эпизодом — порт рекламного модуля сайта (§7.6): водопад объявлений из
 * manifest.xml (первое, что запустилось, и показывается), блоки роликов по `sequence`, пропуск,
 * все трекеры и коды ошибок, таймауты. Платформа даёт только [createPlayer] и сеть.
 *
 * Все методы — в главном потоке; [scope] — тоже главный (viewModelScope).
 */
class AdSession(
    private val scope: CoroutineScope,
    private val tagUrl: String,
    private val fetch: suspend (String) -> String,
    private val fire: (String) -> Unit,
    private val createPlayer: () -> AdCreativePlayer,
    private val canPlay: (String) -> Boolean,
    private val preferredWidth: Int,
    private val macros: MacroContext,
    private val timestamp: () -> String? = { null },
    private val timeouts: AdTimeouts = AdTimeouts(),
    random: Random = Random.Default,
) {
    private val _trace = mutableListOf<String>()
    /** Почему рекламы не было: по строке на каждую неудачу цепочки (для журнала ошибок). */
    val trace: List<String> get() = _trace.toList()
    /** Хоть один ролик пошёл (первый кадр). Нет — водопад был пустым или не успел. */
    var started: Boolean = false
        private set

    /** Код VAST-ошибки, которым закончился показ (null — без ошибки). */
    var finalCode: Int? = null
        private set

    private fun note(line: String) { if (_trace.size < MAX_TRACE) _trace += line }

    private val _state = MutableStateFlow(AdState())
    val state: StateFlow<AdState> = _state.asStateFlow()

    private val done = CompletableDeferred<AdOutcome>()
    private var finished: AdOutcome? = null
    private var running = false
    private var resolverJob: Job? = null
    private var attempt: Attempt? = null

    /** Последний доигранный ролик и его место в блоке. */
    private var best: Played? = null
    private var bestSlot: AdSlot? = null
    private var played = 0
    private var abortCode: Int? = null
    private val sentErrors = mutableSetOf<String>()
    private val transactionId = buildString { repeat(4) { append(random.nextLong().toULong().toString(16).padStart(16, '0')) } }
        .let { "${it.take(8)}-${it.substring(8, 12)}-${it.substring(12, 16)}-${it.substring(16, 20)}-${it.substring(20, 32)}" }

    private data class Played(val outcome: AdOutcome, val code: Int?)
    private sealed interface AttemptResult {
        data object Dropped : AttemptResult
        data class Done(val played: Played) : AttemptResult
    }

    // ---------- сторож времени ----------
    private var budgetJob: Job? = null
    private var stallJob: Job? = null
    private var stallSkippable = false
    private var stallPaused = false

    private fun startBudget(ms: Long) {
        budgetJob?.cancel()
        budgetJob = scope.launch { delay(ms); onTimeout(budget = true) }
    }

    private fun clearBudget() { budgetJob?.cancel(); budgetJob = null }

    private fun watch(skippable: Boolean) {
        stallSkippable = skippable
        stallJob?.cancel()
        if (!stallPaused) scheduleStall()
    }

    private fun scheduleStall() {
        stallJob = scope.launch {
            delay(if (stallSkippable) timeouts.skippableStallMs else timeouts.bareStallMs)
            onTimeout(budget = false)
        }
    }

    private fun pauseWatch() { stallPaused = true; stallJob?.cancel() }
    private fun resumeWatch() { if (stallPaused) { stallPaused = false; scheduleStall() } }
    private fun stopWatch() { stallPaused = false; clearBudget(); stallJob?.cancel(); stallJob = null }

    private fun onTimeout(budget: Boolean) {
        val a = attempt
        val code = when {
            a == null -> VastError.WRAPPER_TIMEOUT
            budget -> VastError.MEDIA_TIMEOUT
            else -> VastError.LINEAR_GENERAL
        }
        if (a == null) abortCode = code
        note(if (budget) "ролик не начался за ${(if (played > 0) timeouts.nextAdBudgetMs else timeouts.budgetMs) / 1000} с" else "ролик остановился")
        val b = best
        if (b != null && budget) {
            a?.tracker?.error(code)
            finishWith(b)
        } else {
            finish(AdOutcome.Failed, code)
        }
    }

    // ---------- показ ----------

    /** Показать рекламу; вернёт, чем закончилось. Отмена вызывающего — [AdOutcome.Aborted]. */
    suspend fun run(): AdOutcome {
        if (!running && finished == null) {
            running = true
            _state.value = AdState(active = true, loading = true)
            startBudget(timeouts.budgetMs)
            resolverJob = scope.launch {
                try {
                    val resolver = VastResolver(
                        fetch = fetch, canPlay = canPlay, preferredWidth = preferredWidth,
                        requestMacros = macros.copy(transactionId = transactionId, timestamp = timestamp()),
                        onChainError = { trackers, code ->
                            AdTracker(trackers, fire, { macros.copy(transactionId = transactionId, timestamp = timestamp()) }, sentErrors = sentErrors).error(code)
                        },
                        readAbortCode = { abortCode },
                        isSlotFilled = { s -> bestSlot.let { it != null && s.pod == it.pod && s.position <= it.position } },
                        timeoutMs = timeouts.documentTimeoutMs,
                        maxDepth = timeouts.maxDepth,
                        trace = ::note,
                    )
                    resolver.resolve(tagUrl, ::visit)
                    if (finished == null) best?.let(::finishWith) ?: finish(AdOutcome.Failed, VastError.NO_ADS)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    finish(AdOutcome.Failed, VastError.UNDEFINED)
                }
            }
        }
        return try {
            done.await()
        } catch (e: CancellationException) {
            finish(AdOutcome.Aborted)
            throw e
        }
    }

    private suspend fun visit(c: AdCandidate): Boolean {
        if (finished != null) return false
        val b = best
        if (b != null && (bestSlot == null || c.slot?.pod != bestSlot?.pod)) return false
        val pod = c.slot?.let { podOf(it, played) }
        val r = play(c, pod)
        if (finished != null) return false
        if (r !is AttemptResult.Done) return true
        best = r.played
        bestSlot = c.slot
        played++
        if (r.played.outcome == AdOutcome.Failed && r.played.code == null) {
            if (played == 1) finish(AdOutcome.Refused)
            return false
        }
        val slot = bestSlot ?: return false
        if (slot.position >= slot.size) return false
        advance(slot)
        return true
    }

    private fun podOf(slot: AdSlot, played: Int): AdPod {
        val before = slot.position - 1 - played
        return AdPod(position = played + 1, size = slot.size - before)
    }

    private fun advance(slot: AdSlot) {
        attempt?.player?.destroy()
        attempt = null
        stopWatch()
        startBudget(timeouts.nextAdBudgetMs)
        val next = podOf(slot.copy(position = slot.position + 1), played)
        _state.value = AdState(active = true, loading = true, pod = next)
    }

    private suspend fun play(c: AdCandidate, pod: AdPod?): AttemptResult {
        val a = Attempt(c, pod)
        attempt = a
        // «Загружается реклама N из M» — номер виден уже во время загрузки
        if (pod != null) _state.update { it.copy(pod = pod) }
        a.load()
        return a.result.await()
    }

    /** Пульт: OK на «Пропустить рекламу». */
    fun skip() {
        val a = attempt ?: return
        if (!a.skippable || a.settled) return
        a.player.stop()
        a.tracker.event("skip")
        a.settle(Played(AdOutcome.Skipped, null))
    }

    fun pause() { attempt?.player?.pause() }
    fun resume() { attempt?.player?.resume() }

    /** «Продолжить без рекламы» (как на сайте: считается показом, ошибки не отправляем). */
    fun dismiss() = finish(AdOutcome.Failed)

    /** Ушли из плеера или свернули приложение. */
    fun abort() = finish(AdOutcome.Aborted)

    private fun finishWith(p: Played) = if (p.outcome == AdOutcome.Failed) finish(AdOutcome.Failed, p.code) else finish(p.outcome)

    private fun finish(outcome: AdOutcome, code: Int? = null) {
        if (finished != null) return
        finished = outcome
        finalCode = code
        stopWatch()
        val a = attempt
        if (outcome == AdOutcome.Failed && code != null) a?.tracker?.error(code)
        a?.disposeView()
        runCatching { a?.player?.stop() }
        a?.player?.destroy()
        attempt = null
        resolverJob?.cancel()
        _state.value = AdState()
        done.complete(outcome)
    }

    /** Один ролик: проигрыватель, трекеры, пропуск, видимость. */
    private inner class Attempt(val c: AdCandidate, val pod: AdPod?) {
        val player = createPlayer()
        val result = CompletableDeferred<AttemptResult>()
        var settled = false
        var started = false
        var skippable = false
        var paused = false
        var skipAfter: Double? = null
        var hasClock = false
        var playhead = 0.0
        private var loadedOnce = false
        private var lastTime = -1.0
        private val quartiles = mutableSetOf<String>()
        // видимость: на ТВ ролик во весь экран — «видим», если 2 с шёл подряд
        private var viewSec = 0.0
        private var viewLast: Double? = null
        private var viewable = false

        val tracker = AdTracker(
            trackers = c.trackers, fire = fire, sentOnce = c.sentOnce, sentErrors = sentErrors,
            context = {
                macros.copy(
                    transactionId = transactionId, timestamp = timestamp(), mediaMime = c.media.mimeType,
                    adCount = c.slot?.position ?: 1, podSequence = c.slot?.sequence, adServingId = c.adServingId,
                    universalAdId = c.universalAdId, playheadSec = playhead, assetUri = c.media.url,
                )
            },
        )

        fun load() = player.load(c.media, ::on)

        private fun on(e: CreativeEvent) {
            if (settled || attempt !== this) return
            when (e) {
                is CreativeEvent.Loaded -> onLoaded(e.durationSec)
                CreativeEvent.Playing -> onPlaying()
                is CreativeEvent.Time -> onTime(e.currentSec, e.durationSec)
                CreativeEvent.Paused -> onPaused()
                CreativeEvent.Ended -> { tracker.event("complete"); settle(Played(AdOutcome.Completed, null)) }
                is CreativeEvent.Failed -> if (!started) drop(e.code) else {
                    note("ролик ${hostOf(c.media.url)}: оборвался, ошибка ${e.code}")
                    tracker.error(e.code)
                    settle(Played(AdOutcome.Failed, e.code))
                }
            }
        }

        private fun onLoaded(duration: Double?) {
            if (loadedOnce) return
            loadedOnce = true
            tracker.event("loaded")
            val d = duration?.takeIf { it > 0 } ?: c.durationSec
            skipAfter = AdRules.skipAfter(d, c.skipOffset)
            hasClock = (d ?: 0.0) > 0 || skipAfter != null
            _state.update { it.copy(id = c.id, durationSec = d, skipAfterSec = skipAfter, pod = pod ?: it.pod) }
            player.start()
        }

        private fun onPlaying() {
            if (!started) {
                started = true
                this@AdSession.started = true
                clearBudget()
                watch(skippable)
                _state.update { it.copy(loading = false) }
                tracker.impression()
                tracker.event("creativeView")
                tracker.event("start")
                if (skipAfter == 0.0) offerSkip()
            } else if (paused) {
                paused = false
                tracker.event("resume")
                resumeWatch()
                _state.update { it.copy(paused = false) }
            }
        }

        private fun onPaused() {
            if (!started || paused) return
            paused = true
            tracker.event("pause")
            pauseWatch()
            viewLast = null
            viewSec = 0.0
            _state.update { it.copy(paused = true) }
        }

        private fun onTime(cur: Double, dur: Double) {
            if (cur != lastTime) {
                lastTime = cur
                if (started && (hasClock || skippable)) watch(skippable)
            }
            if (started) viewTime(cur)
            playhead = cur
            if (dur > 0) {
                listOf(0.25 to "firstQuartile", 0.5 to "midpoint", 0.75 to "thirdQuartile").forEach { (q, name) ->
                    if (cur / dur >= q && quartiles.add(name)) tracker.event(name)
                }
            }
            tracker.progress(cur, dur)
            _state.update { it.copy(currentSec = cur, durationSec = it.durationSec ?: dur.takeIf { d -> d > 0 }) }
            val s = skipAfter
            if (s != null && cur >= s) offerSkip()
        }

        private fun viewTime(t: Double) {
            if (viewable) return
            val d = viewLast?.let { t - it } ?: 0.0
            viewLast = t
            if (d < 0 || d > 1) viewSec = 0.0 else viewSec += d
            if (viewSec >= 2) viewable = true
        }

        fun disposeView() {
            if (started) tracker.viewability(if (viewable) Viewability.Viewable else Viewability.NotViewable)
        }

        private fun offerSkip() {
            if (skippable) return
            skippable = true
            _state.update { it.copy(skippable = true) }
            if (started) watch(true)
        }

        private fun drop(code: Int) {
            note("ролик ${hostOf(c.media.url)} (${c.media.mimeType}): ошибка $code")
            if (!c.hasFallback) tracker.error(code)
            disposeView()
            player.destroy()
            if (attempt === this) attempt = null
            _state.update { it.copy(currentSec = 0.0, durationSec = null, skipAfterSec = null, skippable = false, paused = false, id = null) }
            settled = true
            result.complete(AttemptResult.Dropped)
        }

        fun settle(p: Played) {
            if (settled) return
            settled = true
            disposeView()
            result.complete(AttemptResult.Done(p))
        }
    }

    private companion object {
        const val MAX_TRACE = 12
    }
}
