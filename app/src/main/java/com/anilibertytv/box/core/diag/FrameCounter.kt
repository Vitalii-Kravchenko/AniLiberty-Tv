package com.anilibertytv.box.core.diag

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

/** Что показывает скрытый счётчик кадров: за последнюю секунду и с момента включения. */
data class FrameStats(
    /** Кадров за последнюю секунду (стоящий интерфейс не рисует — тогда 0). */
    val fps: Int = 0,
    /** Подёргиваний (JankStats) с момента включения. */
    val janky: Long = 0,
    /** Всего кадров с момента включения. */
    val total: Long = 0,
    /** Самый долгий кадр за последние 5 с, мс. */
    val worstMs: Int = 0,
) {
    val jankPercent: Float get() = if (total == 0L) 0f else janky * 100f / total
}

/** Экран и приложение — вторая и третья строки счётчика. */
data class DeviceStats(
    /** Что приставка выводит на экран: разрешение и частота текущего режима. */
    val width: Int,
    val height: Int,
    val refreshHz: Float,
    /** Память приложения и свободная память приставки, МБ. */
    val appMb: Int,
    val freeMb: Int,
)

/** Видео в плеере — ещё две строки, только пока плеер открыт. */
data class VideoStats(
    val width: Int = 0,
    val height: Int = 0,
    /** Частота кадров самой серии (по меткам времени кадров); null — ещё не измерили. */
    val fps: Float? = null,
    /** Частота меняется по ходу серии: одного числа нет. */
    val varying: Boolean = false,
    /** «H.264», «H.265»… */
    val codec: String? = null,
    /** Декодирует процессор, а не видеочип: на слабой приставке кадры будут теряться. */
    val software: Boolean = false,
    /** Кадры, которые декодер не успел показать вовремя, с начала серии. */
    val dropped: Int = 0,
    /** Сколько секунд уже загружено вперёд. */
    val bufferSec: Int = 0,
    /** Скорость сети по последним загрузкам, Мбит/с. */
    val netMbps: Float = 0f,
)

/**
 * Скрытый счётчик пропущенных кадров (§3.5 «Как проверяем», §10.1 этап 6): включается
 * 7 нажатиями на версию в «О приложении», живёт до перезапуска приложения. Кадры приходят
 * от того же JankStats, что и «Анимации: Авто»; пока счётчик выключен, кадры не считаются.
 * Экран обновляется раз в секунду, а не на каждый кадр — сам счётчик не мешает замеру.
 */
@Singleton
class FrameCounter @Inject constructor() {
    private val _enabled = MutableStateFlow(false)
    val enabled: StateFlow<Boolean> = _enabled.asStateFlow()

    private val _stats = MutableStateFlow(FrameStats())
    val stats: StateFlow<FrameStats> = _stats.asStateFlow()

    private val _video = MutableStateFlow<VideoStats?>(null)
    /** Что играет сейчас; null — плеер закрыт. */
    val video: StateFlow<VideoStats?> = _video.asStateFlow()

    private val _compiled = MutableStateFlow<Boolean?>(null)
    /** Скомпилирован ли код по профилю: до этого (сразу после обновления) рывки ожидаемы. null — ещё не знаем. */
    val compiled: StateFlow<Boolean?> = _compiled.asStateFlow()

    fun onVideo(v: VideoStats?) { _video.value = v }
    fun onCompiled(done: Boolean) { _compiled.value = done }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var ticker: Job? = null

    private val lock = Any()
    private var second = 0
    private var janky = 0L
    private var total = 0L
    // самый долгий кадр по секундам: последние 5
    private val worst = IntArray(WORST_SECONDS)
    private var slot = 0

    fun toggle() = setEnabled(!_enabled.value)

    fun setEnabled(on: Boolean) {
        if (_enabled.value == on) return
        synchronized(lock) {
            second = 0; janky = 0; total = 0; worst.fill(0); slot = 0
        }
        _stats.value = FrameStats()
        _enabled.value = on
        ticker?.cancel()
        ticker = if (on) scope.launch {
            while (isActive) {
                delay(1_000)
                tick()
            }
        } else null
    }

    /** Кадр от JankStats (любой поток). */
    fun onFrame(durationNanos: Long, isJank: Boolean) {
        if (!_enabled.value) return
        val ms = (durationNanos / 1_000_000).toInt()
        synchronized(lock) {
            second++
            total++
            if (isJank) janky++
            if (ms > worst[slot]) worst[slot] = ms
        }
    }

    /** Раз в секунду: итог секунды на экран, новая секунда. Открыто для тестов. */
    internal fun tick() {
        val s = synchronized(lock) {
            val r = FrameStats(fps = second, janky = janky, total = total, worstMs = worst.max())
            second = 0
            slot = (slot + 1) % WORST_SECONDS
            worst[slot] = 0
            r
        }
        _stats.value = s
    }

    private companion object {
        const val WORST_SECONDS = 5
    }
}
