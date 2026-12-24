package com.anilibertytv.box.feature.player

import com.anilibertytv.box.core.diag.FrameCounter
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.hardware.display.DisplayManager
import android.media.MediaFormat
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.Display
import android.view.Window
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.platform.LocalView
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.video.VideoFrameMetadataListener
import com.anilibertytv.box.core.datastore.FrameRateMatch
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/** Что делать с частотой экрана (§14 п.1). */
internal enum class FrameRatePolicy {
    /** Переключать режим экрана самим: экран может на секунду погаснуть. */
    Switch,
    /** Только без перерыва картинки — это ExoPlayer делает сам через Surface.setFrameRate. */
    Seamless,
    /** Не трогать. */
    Off,
}

/**
 * Подбор режима экрана под частоту кадров серии (§14 п.1). Аниме обычно 23,976 к/с, а экран —
 * 60 Гц: кадры показываются то 2, то 3 раза (рывки при движении камеры). Экран 24 Гц (или 120,
 * кратный) показывает каждый кадр одинаково долго. Здесь — чистая математика, без Android.
 */
internal object FrameRateMath {
    data class Mode(val id: Int, val width: Int, val height: Int, val refresh: Float) {
        fun sameSize(other: Mode) = width == other.width && height == other.height
    }

    /** Сколько интервалов между кадрами смотрим за раз: две секунды при 24 к/с. */
    const val SAMPLES = 48

    private val KNOWN = floatArrayOf(23.976f, 24f, 25f, 29.97f, 30f, 50f, 59.94f, 60f)

    /** Точное совпадение: 23,976 и 24 уже различаются (0,1%). */
    private const val EXACT = 0.0005f

    /** Почти: один лишний кадр раз в 20+ с — рывков уже не видно, гасить экран ради этого не стоит. */
    private const val CLOSE = 0.002f

    /**
     * Частота кадров по интервалам между ними (мкс). Интервалы должны идти ровно (80% у медианы),
     * иначе — пропуски или переход, ждём следующую выборку. Результат привязан к стандартной частоте.
     * Допуск — десятая часть интервала: декодер приставки может округлять метки до миллисекунды, и 41 мс
     * рядом с 42 — та же частота. При допуске в 2 % такая серия не измерялась никогда.
     */
    fun estimate(deltasUs: LongArray): Float? {
        if (deltasUs.size < SAMPLES / 2) return null
        val sorted = deltasUs.sortedArray()
        val median = sorted[sorted.size / 2]
        if (median <= 0) return null
        val steady = deltasUs.filter { abs(it - median) <= median / 10 }
        if (steady.size < deltasUs.size * 0.8) return null
        val fps = 1_000_000f / steady.average().toFloat()
        val known = KNOWN.minBy { abs(it - fps) }
        return known.takeIf { abs(it - fps) / it < 0.005f }
    }

    /**
     * Частота по числу кадров [frames] за [spanMs] серии — грубо, до полутора процентов: 24 от 25 отличает,
     * 23,976 от 24 — нет, поэтому это всегда 23,976: другой у аниме почти не бывает.
     */
    fun byCount(frames: Int, spanMs: Long): Float? {
        if (spanMs <= 0) return null
        val fps = frames * 1_000f / spanMs
        val known = KNOWN.filter { it != 24f && it != 30f && it != 60f }.minBy { abs(it - fps) }
        return known.takeIf { abs(it - fps) / it < 0.015f }
    }

    /** Частота экрана [refresh] кратна [fps] с допуском [tolerance]. */
    fun fits(refresh: Float, fps: Float, tolerance: Float): Boolean {
        val k = (refresh / fps).roundToInt()
        return k >= 1 && abs(refresh - k * fps) / refresh <= tolerance
    }

    /** Каждый кадр серии виден на экране одинаково долго; иначе — рывки при движении камеры. */
    fun even(refresh: Float, fps: Float): Boolean = fits(refresh, fps, CLOSE)

    /**
     * Режим экрана для [fps] или null — менять ничего не нужно (текущий уже подходит) или нечем.
     * Сначала ищем частоту в том же разрешении, нет её — в следующем поменьше, и так до Full HD: ниже не
     * опускаемся, картинка дороже ровных кадров. Серии всё равно не больше 1080p, так что 4K → Full HD
     * деталей не убирает. В одном разрешении порядок такой (решение автора проекта): родная частота аниме,
     * затем кратные ей точно, затем почти — каждый раз с наибольшей. Для 23,976 к/с: 23,976 → 119,88 → 120 Гц,
     * для 24 к/с: 24 → 120 → 119,88 Гц.
     */
    fun best(modes: List<Mode>, current: Mode, fps: Float): Mode? {
        if (fits(current.refresh, fps, CLOSE)) return null
        val sizes = modes.filter { it.sameSize(current) || it.smaller(current) }.groupBy { it.width to it.height }
        for (size in sizes.keys.sortedByDescending { it.first * it.second }) {
            sizes.getValue(size).filter { abs(it.refresh - fps) / fps <= EXACT }.minByOrNull { abs(it.refresh - fps) }?.let { return it }
            for (tolerance in floatArrayOf(EXACT, CLOSE)) {
                sizes.getValue(size).filter { fits(it.refresh, fps, tolerance) }.maxByOrNull { it.refresh }?.let { return it }
            }
        }
        return null
    }

    /**
     * То же, когда экран уже переключали: [home] — режим, который был до аниме. У следующей серии другая
     * частота — ищем от него, а не от уменьшенного разрешения; подходит он сам — возвращаемся в него.
     */
    fun next(modes: List<Mode>, home: Mode, current: Mode, fps: Float): Mode? = when {
        fits(current.refresh, fps, CLOSE) -> null
        fits(home.refresh, fps, CLOSE) -> home
        else -> best(modes, home, fps)?.takeIf { it.id != current.id }
    }

    /** Меньше, чем [other], но не меньше Full HD и той же формы: на широком мониторе были бы полосы по бокам. */
    private fun Mode.smaller(other: Mode): Boolean =
        width <= other.width && height <= other.height && width * height < other.width * other.height &&
            width >= 1920 && height >= 1080 && abs(width * other.height / (height * other.width).toFloat() - 1) < 0.08f

    /**
     * «Как в системе» — по настройке Google TV «Соответствие частоте кадров» (Android 12+):
     * «Всегда» — переключаем сами, «Никогда» — не трогаем, иначе — только без перерыва.
     */
    fun policy(setting: FrameRateMatch, systemPreference: Int?): FrameRatePolicy = when (setting) {
        FrameRateMatch.Always -> FrameRatePolicy.Switch
        FrameRateMatch.Off -> FrameRatePolicy.Off
        FrameRateMatch.System -> when (systemPreference) {
            SYSTEM_ALWAYS -> FrameRatePolicy.Switch
            SYSTEM_NEVER -> FrameRatePolicy.Off
            else -> FrameRatePolicy.Seamless
        }
    }

    // значения DisplayManager.MATCH_CONTENT_FRAMERATE_* (Android 12)
    const val SYSTEM_NEVER = 0
    const val SYSTEM_ALWAYS = 2
}

/**
 * Частота экрана под серию (§14 п.1). Пока плеер на экране — режим экрана подобран под видео,
 * при уходе из плеера возвращается обычный. Включён скрытый счётчик кадров — заодно измеряем
 * видео для него ([PlaybackProbe]).
 */
@androidx.annotation.OptIn(UnstableApi::class)
@Composable
internal fun MatchFrameRate(player: ExoPlayer?, setting: FrameRateMatch, log: (String) -> Unit, frames: FrameCounter) {
    val view = LocalView.current
    val counting by frames.enabled.collectAsStateWithLifecycle()
    DisposableEffect(player, setting, counting) {
        val p = player ?: return@DisposableEffect onDispose {}
        val policy = FrameRateMath.policy(setting, systemPreference(view.context))
        p.videoChangeFrameRateStrategy =
            if (policy == FrameRatePolicy.Off) C.VIDEO_CHANGE_FRAME_RATE_STRATEGY_OFF else C.VIDEO_CHANGE_FRAME_RATE_STRATEGY_ONLY_IF_SEAMLESS
        val window = view.context.findActivity()?.window
        val switcher = if (policy == FrameRatePolicy.Switch && window != null) FrameRateSwitcher(window, p, log) else null
        val probe = if (counting) PlaybackProbe(view.context, p, frames) else null
        if (switcher == null && probe == null) return@DisposableEffect onDispose {}
        val meter = VideoFpsMeter(p, log) { fps ->
            switcher?.apply(fps)
            probe?.fps = fps
        }
        onDispose {
            meter.release()
            switcher?.release()
            probe?.release()
        }
    }
}

private fun systemPreference(context: Context): Int? =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        runCatching { context.getSystemService(DisplayManager::class.java)?.matchContentFrameRateUserPreference }.getOrNull()
    } else {
        null
    }

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

/**
 * Сколько кадров серии прошло через плеер за [SPAN_MS] без остановок и перемоток: запасной способ, когда по
 * меткам времени частота не выходит. Раз в секунду — счётчик кадров декодера и место в серии.
 */
internal class FrameCountMeter {
    private var frames = 0
    private var from = -1L
    private var lastFrames = 0
    private var last = 0L

    fun reset() { from = -1 }

    fun add(count: Int, positionMs: Long, playing: Boolean): Float? {
        val broken = count < lastFrames || positionMs - last !in 0..JUMP_MS
        lastFrames = count
        last = positionMs
        if (!playing) { reset(); return null }
        if (from < 0 || broken) { from = positionMs; frames = count; return null }
        if (positionMs - from < SPAN_MS) return null
        val fps = FrameRateMath.byCount(count - frames, positionMs - from)
        // не похоже ни на одну: начинаем счёт заново
        if (fps == null) reset()
        return fps
    }

    companion object {
        const val SPAN_MS = 10_000L
        /** За секунду серия не уходит дальше (и при скорости ×2): дальше — перемотка. */
        private const val JUMP_MS = 3_500L
    }
}

/**
 * Частота кадров серии (в HLS-плейлистах AniLiberty её нет): один раз на серию. Обычно — по меткам времени
 * кадров, за две секунды. На части приставок так не выходит: метки идут неровно, а в туннельном режиме их нет
 * вовсе. Тогда считаем кадры ([FrameCountMeter]) — за десять секунд. Слушатель кадров у плеера только один,
 * поэтому смена режима экрана и счётчик кадров получают ответ отсюда. [onFps] — в главном потоке.
 */
@UnstableApi
private class VideoFpsMeter(private val player: ExoPlayer, private val log: (String) -> Unit, private val onFps: (Float) -> Unit) :
    VideoFrameMetadataListener, Player.Listener {
    private val main = Handler(Looper.getMainLooper())

    // поток воспроизведения
    private val deltas = LongArray(FrameRateMath.SAMPLES)
    private var count = 0
    private var lastPts = C.TIME_UNSET
    private var seenGeneration = 0

    // общие: новая серия сбрасывает выборку
    @Volatile private var generation = 0
    @Volatile private var decided = false

    /** Последняя выборка, по которой частота не вышла, — в журнал. */
    @Volatile private var uneven: LongArray? = null

    // главный поток
    private val counter = FrameCountMeter()
    private val tick = object : Runnable {
        override fun run() {
            if (!decided) {
                val c = player.videoDecoderCounters?.also { it.ensureUpdated() }
                val shown = c?.let { it.renderedOutputBufferCount + it.skippedOutputBufferCount + it.droppedBufferCount } ?: 0
                counter.add(shown, player.currentPosition, player.isPlaying)?.let { fps ->
                    log("частота кадров серии ${hz(fps)} к/с — по числу кадров; метки времени: ${uneven?.let(::steps) ?: "их нет"}")
                    decide(generation, fps)
                }
            }
            main.postDelayed(this, 1_000)
        }
    }

    init {
        player.setVideoFrameMetadataListener(this)
        player.addListener(this)
        main.postDelayed(tick, 1_000)
    }

    override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
        generation++
        decided = false
        uneven = null
        counter.reset()
    }

    /** Ответ от прежней серии опоздал — он не про эту. */
    private fun decide(from: Int, fps: Float) {
        if (decided || from != generation) return
        decided = true
        onFps(fps)
    }

    override fun onVideoFrameAboutToBeRendered(presentationTimeUs: Long, releaseTimeNs: Long, format: Format, mediaFormat: MediaFormat?) {
        if (seenGeneration != generation) {
            seenGeneration = generation
            count = 0
            lastPts = C.TIME_UNSET
        }
        if (decided) return
        val last = lastPts
        lastPts = presentationTimeUs
        if (last == C.TIME_UNSET) return
        val d = presentationTimeUs - last
        // перемотка или пропуск кадров — выборка заново
        if (d !in 5_000L..100_000L) { count = 0; return }
        deltas[count++] = d
        if (count < deltas.size) return
        count = 0
        val fps = FrameRateMath.estimate(deltas)
        if (fps == null) { uneven = deltas.copyOf(); return }
        val from = seenGeneration
        main.post { decide(from, fps) }
    }

    /** «42 мс ×30, 41 мс ×12»: как на самом деле шли кадры. */
    private fun steps(d: LongArray): String = d.groupBy { (it + 500) / 1_000 }.entries.sortedByDescending { it.value.size }.take(5)
        .joinToString { "${it.key} мс ×${it.value.size}" }

    fun release() {
        main.removeCallbacksAndMessages(null)
        player.clearVideoFrameMetadataListener(this)
        player.removeListener(this)
    }
}

/**
 * Режим экрана, который был до аниме, — один на приложение: серии и сезоны сменяются, плеер создаётся
 * заново, а вернуться нужно туда, где экран был до первой из них. Всё — в главном потоке.
 */
internal object HomeMode {
    /** null — экран не переключали. */
    var mode: FrameRateMath.Mode? = null
        private set
    private val main = Handler(Looper.getMainLooper())
    private var end: Runnable? = null

    /** Переключаем экран; [from] — что на нём сейчас. Возврат, который ещё идёт, отменяется. */
    fun leave(from: FrameRateMath.Mode) {
        end?.let(main::removeCallbacks)
        end = null
        if (mode == null) mode = from
    }

    /**
     * Обратно. Просим именно прежний режим, а не «любой обычный»: на части приставок это разное. Экран
     * вернулся — просьбу снимаем, иначе она спорила бы с настройками телевизора.
     */
    fun back(window: Window) {
        val home = mode ?: return
        end?.let(main::removeCallbacks)
        window.request(home.id)
        val done = Runnable {
            end = null
            mode = null
            if (window.attributes.preferredDisplayModeId == home.id) window.request(0)
        }
        end = done
        main.postDelayed(done, BACK_MS)
    }

    private const val BACK_MS = 8_000L
}

private fun Window.request(modeId: Int) { attributes = attributes.also { it.preferredDisplayModeId = modeId } }

/**
 * Переключает режим экрана под частоту серии. На время смены плеер на паузе: экран гаснет
 * на 1–2 с (со сменой разрешения — дольше), серия продолжится с того же места.
 */
@UnstableApi
private class FrameRateSwitcher(
    private val window: Window,
    private val player: ExoPlayer,
    private val log: (String) -> Unit,
) {
    private val main = Handler(Looper.getMainLooper())
    private val displays = window.context.getSystemService(DisplayManager::class.java)

    // главный поток
    private var released = false
    private var listener: DisplayManager.DisplayListener? = null
    private var resume: Runnable? = null

    fun apply(fps: Float) {
        if (released || resume != null) return
        val display = window.decorView.display ?: return
        val modes = display.supportedModes.map { it.toMode() }
        // экран мог ещё не успеть за прошлой просьбой: считаем от неё
        val current = modes.firstOrNull { it.id == window.attributes.preferredDisplayModeId } ?: display.mode.toMode()
        val target = FrameRateMath.next(modes, HomeMode.mode ?: current, current, fps)
        if (target == null) {
            // прежний плеер уже просил вернуть экран, а он подходит и этой серии
            if (FrameRateMath.even(current.refresh, fps)) return
            log("частота экрана ${name(current)} осталась: под видео ${hz(fps)} к/с режима нет, есть ${modes.joinToString { name(it) }}")
            return
        }
        val resize = !target.sameSize(current)
        val wasPlaying = player.playWhenReady
        if (wasPlaying) player.playWhenReady = false
        val done = Runnable { finish(wasPlaying) }
        resume = done
        val l = object : DisplayManager.DisplayListener {
            override fun onDisplayChanged(displayId: Int) {
                if (displayId == display.displayId && display.mode.modeId == target.id) {
                    // экран переключился — ещё немного, пока телевизор покажет картинку
                    main.removeCallbacks(done)
                    main.postDelayed(done, if (resize) SETTLE_RESIZE_MS else SETTLE_MS)
                }
            }
            override fun onDisplayAdded(displayId: Int) = Unit
            override fun onDisplayRemoved(displayId: Int) = Unit
        }
        listener = l
        displays?.registerDisplayListener(l, main)
        HomeMode.leave(current)
        window.request(target.id)
        main.postDelayed(done, if (resize) TIMEOUT_RESIZE_MS else TIMEOUT_MS)
        log("частота экрана ${name(current)} → ${name(target)} под видео ${hz(fps)} к/с")
    }

    private fun finish(play: Boolean) {
        unregister()
        resume = null
        if (play && !released) player.playWhenReady = true
    }

    private fun unregister() {
        listener?.let { displays?.unregisterDisplayListener(it) }
        listener = null
    }

    /** Уходим из плеера (или он пересоздаётся): режим экрана, который был до аниме, обратно. */
    fun release() {
        released = true
        resume?.let(main::removeCallbacks)
        resume = null
        unregister()
        main.removeCallbacksAndMessages(null)
        HomeMode.back(window)
    }

    private fun Display.Mode.toMode() = FrameRateMath.Mode(modeId, physicalWidth, physicalHeight, refreshRate)

    private fun name(m: FrameRateMath.Mode) = "${m.width}×${m.height} ${hz(m.refresh)} Гц"

    private companion object {
        const val SETTLE_MS = 500L
        const val TIMEOUT_MS = 3_000L
        // другое разрешение телевизор и монитор подхватывают дольше
        const val SETTLE_RESIZE_MS = 1_500L
        const val TIMEOUT_RESIZE_MS = 6_000L
    }
}

/** Частота без лишних нулей: 23.976, 24, 59.94. */
internal fun hz(v: Float, locale: Locale = Locale.ROOT): String =
    String.format(locale, "%.3f", v).trimEnd('0').trimEnd('.', ',')
