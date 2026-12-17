package com.anilibertytv.box.feature.player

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
    data class Mode(val id: Int, val width: Int, val height: Int, val refresh: Float)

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
     */
    fun estimate(deltasUs: LongArray): Float? {
        if (deltasUs.size < SAMPLES / 2) return null
        val sorted = deltasUs.sortedArray()
        val median = sorted[sorted.size / 2]
        if (median <= 0) return null
        val steady = deltasUs.filter { abs(it - median) <= median / 50 }
        if (steady.size < deltasUs.size * 0.8) return null
        val fps = 1_000_000f / steady.average().toFloat()
        val known = KNOWN.minBy { abs(it - fps) }
        return known.takeIf { abs(it - fps) / it < 0.005f }
    }

    /** Частота экрана [refresh] кратна [fps] с допуском [tolerance]. */
    fun fits(refresh: Float, fps: Float, tolerance: Float): Boolean {
        val k = (refresh / fps).roundToInt()
        return k >= 1 && abs(refresh - k * fps) / refresh <= tolerance
    }

    /**
     * Режим экрана для [fps] или null — менять ничего не нужно (текущий уже подходит) или нечем.
     * Разрешение остаётся прежним; из подходящих — с наибольшей частотой (50 Гц лучше 25 Гц:
     * меню поверх видео остаётся плавным).
     */
    fun best(modes: List<Mode>, current: Mode, fps: Float): Mode? {
        if (fits(current.refresh, fps, CLOSE)) return null
        val same = modes.filter { it.width == current.width && it.height == current.height }
        for (tolerance in floatArrayOf(EXACT, CLOSE)) {
            same.filter { fits(it.refresh, fps, tolerance) }.maxByOrNull { it.refresh }?.let { return it }
        }
        return null
    }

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
 * при уходе из плеера возвращается обычный.
 */
@androidx.annotation.OptIn(UnstableApi::class)
@Composable
internal fun MatchFrameRate(player: ExoPlayer?, setting: FrameRateMatch, log: (String) -> Unit) {
    val view = LocalView.current
    DisposableEffect(player, setting) {
        val p = player ?: return@DisposableEffect onDispose {}
        val policy = FrameRateMath.policy(setting, systemPreference(view.context))
        p.videoChangeFrameRateStrategy =
            if (policy == FrameRatePolicy.Off) C.VIDEO_CHANGE_FRAME_RATE_STRATEGY_OFF else C.VIDEO_CHANGE_FRAME_RATE_STRATEGY_ONLY_IF_SEAMLESS
        val window = view.context.findActivity()?.window
        if (policy != FrameRatePolicy.Switch || window == null) return@DisposableEffect onDispose {}
        val switcher = FrameRateSwitcher(window, p, log).also { it.attach() }
        onDispose { switcher.release() }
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
 * Частоту узнаём по меткам времени кадров (в HLS-плейлистах AniLiberty её нет). На время смены
 * режима плеер на паузе: экран гаснет на 1–2 с, серия продолжится с того же места.
 */
@UnstableApi
private class FrameRateSwitcher(
    private val window: Window,
    private val player: ExoPlayer,
    private val log: (String) -> Unit,
) : VideoFrameMetadataListener, Player.Listener {
    private val main = Handler(Looper.getMainLooper())
    private val displays = window.context.getSystemService(DisplayManager::class.java)

    // поток воспроизведения
    private val deltas = LongArray(FrameRateMath.SAMPLES)
    private var count = 0
    private var lastPts = C.TIME_UNSET
    private var seenGeneration = 0

    // общие: новая серия сбрасывает выборку
    @Volatile private var generation = 0
    @Volatile private var decided = false

    // главный поток
    private var released = false
    private var changed = false
    private var listener: DisplayManager.DisplayListener? = null
    private var resume: Runnable? = null

    fun attach() {
        player.setVideoFrameMetadataListener(this)
        player.addListener(this)
    }

    override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
        generation++
        decided = false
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
        val fps = FrameRateMath.estimate(deltas) ?: return
        decided = true
        main.post { apply(fps) }
    }

    private fun apply(fps: Float) {
        if (released || resume != null) return
        val display = window.decorView.display ?: return
        val current = display.mode
        val target = FrameRateMath.best(display.supportedModes.map { it.toMode() }, current.toMode(), fps) ?: return
        val wasPlaying = player.playWhenReady
        if (wasPlaying) player.playWhenReady = false
        val done = Runnable { finish(wasPlaying) }
        resume = done
        val l = object : DisplayManager.DisplayListener {
            override fun onDisplayChanged(displayId: Int) {
                if (displayId == display.displayId && display.mode.modeId == target.id) {
                    // экран переключился — ещё полсекунды, пока телевизор покажет картинку
                    main.removeCallbacks(done)
                    main.postDelayed(done, SETTLE_MS)
                }
            }
            override fun onDisplayAdded(displayId: Int) = Unit
            override fun onDisplayRemoved(displayId: Int) = Unit
        }
        listener = l
        displays?.registerDisplayListener(l, main)
        changed = true
        window.attributes = window.attributes.also { it.preferredDisplayModeId = target.id }
        main.postDelayed(done, TIMEOUT_MS)
        log("частота экрана ${hz(current.refreshRate)} → ${hz(target.refresh)} Гц под видео ${hz(fps)} к/с")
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

    /** Уходим из плеера (или он пересоздаётся): обычный режим экрана обратно. */
    fun release() {
        released = true
        resume?.let(main::removeCallbacks)
        resume = null
        unregister()
        main.removeCallbacksAndMessages(null)
        player.clearVideoFrameMetadataListener(this)
        player.removeListener(this)
        if (changed) window.attributes = window.attributes.also { it.preferredDisplayModeId = 0 }
    }

    private fun Display.Mode.toMode() = FrameRateMath.Mode(modeId, physicalWidth, physicalHeight, refreshRate)

    private fun hz(v: Float) = String.format(Locale.ROOT, "%.3f", v).trimEnd('0').trimEnd('.')

    private companion object {
        const val SETTLE_MS = 500L
        const val TIMEOUT_MS = 3_000L
    }
}
