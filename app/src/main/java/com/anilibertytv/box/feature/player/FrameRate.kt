package com.anilibertytv.box.feature.player

import com.anilibertytv.box.core.diag.FrameCounter
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.hardware.display.DisplayManager
import android.media.MediaFormat
import android.os.Build
import android.os.Handler
import android.os.Looper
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

    /** Сколько интервалов смотрим за раз: четыре секунды при 24 к/с. Меньше — и 24 не отличить от 23,976, если метки округлены до мс. */
    const val SAMPLES = 96

    private val KNOWN = floatArrayOf(23.976f, 24f, 25f, 29.97f, 30f, 47.952f, 48f, 50f, 59.94f, 60f)

    /** Точное совпадение: 23,976 и 24 уже различаются (0,1%). */
    private const val EXACT = 0.0005f

    /** Почти: один лишний кадр раз в 20+ с — рывков уже не видно, гасить экран ради этого не стоит. */
    private const val CLOSE = 0.002f

    /** С этой частоты меню листается плавно, а лишнее обновление экрана (8 мс и меньше) в серии не видно. */
    private const val SMOOTH = 100f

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
        if (abs(known - fps) / known < 0.005f) return known
        // кадры ровные, но частота чуть в стороне (метки записаны с шагом ровно 42 мс — 23,81 к/с): ближайшая обычная
        return rough(fps)
    }

    /**
     * По меткам с точностью до микросекунд частота ясна по половине выборки. Целые миллисекунды — нужна вся:
     * иначе 24 не отличить от 23,976. Медленной приставке, которая теряет кадры, всей выборки подряд не набрать.
     */
    fun early(deltasUs: LongArray): Float? =
        estimate(deltasUs)?.takeIf { fps -> fps == 25f || fps == 50f || deltasUs.count { it % 1_000 != 0L } > deltasUs.size / 2 }

    /**
     * Частота по числу кадров [frames] за [spanMs] серии — грубо, до полутора процентов: 24 от 25 отличает,
     * 23,976 от 24 — нет, поэтому это всегда 23,976: другой у аниме почти не бывает.
     */
    fun byCount(frames: Int, spanMs: Long): Float? {
        if (spanMs <= 0) return null
        return rough(frames * 1_000f / spanMs)
    }

    private fun rough(fps: Float): Float? {
        val known = KNOWN.filter { it != 24f && it != 30f && it != 48f && it != 60f }.minBy { abs(it - fps) }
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
     * Экран менять незачем: частота кратна точно, а от 100 Гц — и почти точно: лишнее обновление там 8 мс, его не
     * видно. На 24–60 Гц «почти» заметно: 24 к/с на 23,976 Гц раз в 42 с теряют целый кадр, 29,97 к/с на 60 Гц
     * раз в 17 с сбиваются на 17 мс, — поэтому ищем точную частоту (29,97 или 59,94).
     */
    fun settled(refresh: Float, fps: Float): Boolean = fits(refresh, fps, if (refresh >= SMOOTH) CLOSE else EXACT)

    /**
     * Режим экрана для [fps] или null — менять ничего не нужно (текущий уже подходит) или нечем.
     * Сначала ищем частоту в том же разрешении, нет её — в следующем поменьше, и так до Full HD: ниже не
     * опускаемся, картинка дороже ровных кадров. Серии всё равно не больше 1080p, так что 4K → Full HD
     * деталей не убирает. В одном разрешении порядок такой (решение автора проекта): родная частота аниме,
     * затем кратные ей точно, затем почти — каждый раз с наибольшей. Для 23,976 к/с: 23,976 → 119,88 → 120 Гц,
     * для 24 к/с: 24 → 120 → 119,88 Гц.
     *
     * [smooth] — частота для всего приложения, а не для одной серии: сначала от 100 Гц, 119,88 → 120 → 23,976 → 24.
     * Серия идёт на них так же ровно, а меню и каталог на 23,976 Гц листались бы рывками. Разрешение ради этого
     * не уменьшаем: 4K с 23,976 Гц остаётся, даже если в Full HD есть 120.
     */
    fun best(modes: List<Mode>, current: Mode, fps: Float, smooth: Boolean = false): Mode? {
        if (settled(current.refresh, fps) && (!smooth || current.refresh >= SMOOTH)) return null
        val sizes = modes.filter { it.sameSize(current) || it.smaller(current) }.groupBy { it.width to it.height }
        for (size in sizes.keys.sortedByDescending { it.first * it.second }) {
            if (smooth) for (tolerance in floatArrayOf(EXACT, CLOSE)) {
                sizes.getValue(size).filter { it.refresh >= SMOOTH && fits(it.refresh, fps, tolerance) }.maxByOrNull { it.refresh }?.let { return it }
            }
            sizes.getValue(size).filter { abs(it.refresh - fps) / fps <= EXACT }.minByOrNull { abs(it.refresh - fps) }
                ?.let { m -> return m.takeIf { it.id != current.id } }
            for (tolerance in floatArrayOf(EXACT, CLOSE)) {
                sizes.getValue(size).filter { fits(it.refresh, fps, tolerance) }.maxByOrNull { it.refresh }?.let { m -> return m.takeIf { it.id != current.id } }
            }
        }
        return null
    }

    /**
     * То же, когда экран уже переключали: [home] — режим, который был до приложения. У следующей серии другая
     * частота — ищем от него, а не от уменьшенного разрешения; подходит он сам — возвращаемся в него.
     * [smooth] — серия обычная: возвращаемся в тот же режим, что и при входе в приложение.
     */
    fun next(modes: List<Mode>, home: Mode, current: Mode, fps: Float, smooth: Boolean = false): Mode? = when {
        settled(current.refresh, fps) -> null
        settled(home.refresh, fps) && !smooth -> home
        // точной нет, а прежний режим подходит почти — возвращаемся в него, а не остаёмся на частоте прошлой серии
        else -> (best(modes, home, fps, smooth) ?: home.takeIf { fits(it.refresh, fps, CLOSE) })?.takeIf { it.id != current.id }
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
 * Частота экрана под серию (§14 п.1). Обычную для аниме приложение включило само при входе ([AppScreen]);
 * здесь — только серии с другой частотой. Включён скрытый счётчик кадров — заодно измеряем видео для него
 * ([PlaybackProbe]).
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
        val tv = if (policy == FrameRatePolicy.Switch) view.context.findActivity()?.window?.let(::tv) else null
        val hold = tv?.let { HoldWhileDark(p) }
        val probe = if (counting) PlaybackProbe(view.context, p, frames) else null
        if (tv == null && probe == null) return@DisposableEffect onDispose {}
        val meter = VideoFpsMeter(p, log) { fps ->
            if (fps != null) tv?.let { AppScreen.show(it, fps, log) }
            probe?.let { it.fps = fps; it.varying = fps == null }
        }
        onDispose {
            meter.release()
            hold?.release()
            probe?.release()
        }
    }
    // плеер закрыт совсем, а не до возвращения в приложение
    DisposableEffect(Unit) { onDispose { AppScreen.playing = null } }
}

/** Пока экран переключается, он чёрный: серия ждёт и идёт дальше с того же места. */
@UnstableApi
internal class HoldWhileDark(private val player: Player) : Player.Listener {
    private val scope = MainScope()

    init {
        player.addListener(this)
        scope.launch(Dispatchers.Main.immediate) {
            AppScreen.changing.collect { dark ->
                if (dark) stop() else if (held) { held = false; player.playWhenReady = true }
            }
        }
    }

    private fun stop() {
        if (!player.playWhenReady) return
        held = true
        player.playWhenReady = false
    }

    // серия готова, а экран ещё чёрный
    override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
        if (playWhenReady && AppScreen.changing.value) stop()
    }

    fun release() {
        scope.cancel()
        player.removeListener(this)
        held = false
    }

    companion object {
        /** Серия стоит из-за экрана, а не потому, что зритель нажал паузу. */
        var held = false
            private set
    }
}

internal fun systemPreference(context: Context): Int? =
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

    /** Сколько раз подряд частота не похожа ни на одну из обычных: у серии она переменная. */
    var failed = 0
        private set

    fun reset() { from = -1 }

    fun next() { reset(); failed = 0 }

    fun add(count: Int, positionMs: Long, playing: Boolean): Float? {
        val broken = count < lastFrames || positionMs - last !in 0..JUMP_MS
        lastFrames = count
        last = positionMs
        if (!playing) { reset(); return null }
        if (from < 0 || broken) { from = positionMs; frames = count; return null }
        if (positionMs - from < SPAN_MS) return null
        val fps = FrameRateMath.byCount(count - frames, positionMs - from)
        // не похоже ни на одну: начинаем счёт заново
        if (fps == null) { reset(); failed++ }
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
 * поэтому смена режима экрана и счётчик кадров получают ответ отсюда. [onFps] — в главном потоке; null — частота
 * переменная, экран под неё не подобрать.
 */
@UnstableApi
private class VideoFpsMeter(private val player: ExoPlayer, private val log: (String) -> Unit, private val onFps: (Float?) -> Unit) :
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
                if (!decided && counter.failed >= VARYING) {
                    log("частота кадров серии переменная; метки времени: ${uneven?.let(::steps) ?: "их нет"}")
                    decide(generation, null)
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
        counter.next()
    }

    /** Ответ от прежней серии опоздал — он не про эту. */
    private fun decide(from: Int, fps: Float?) {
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
        val fps = when (count) {
            deltas.size / 2 -> FrameRateMath.early(deltas.copyOf(count)) ?: return
            deltas.size -> FrameRateMath.estimate(deltas)
            else -> return
        }
        count = 0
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

    private companion object {
        const val VARYING = 3
    }
}

/** Частота без лишних нулей: 23.976, 24, 59.94. */
internal fun hz(v: Float, locale: Locale = Locale.ROOT): String =
    String.format(locale, "%.3f", v).trimEnd('0').trimEnd('.', ',')
