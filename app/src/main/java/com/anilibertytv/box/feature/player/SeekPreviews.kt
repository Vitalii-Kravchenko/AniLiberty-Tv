package com.anilibertytv.box.feature.player

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.SystemClock
import android.util.LruCache
import com.anilibertytv.shared.prefetch.HlsSegment
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.ByteArrayOutputStream
import kotlin.math.abs

/** Кадр серии и его настоящее место. */
class Grabbed(val bitmap: Bitmap, val timeMs: Long)

/** Достаёт кадры серии по одному. */
interface FrameGrabber : AutoCloseable {
    /** Кадр у [positionMs]; null — не вышло (сеть, декодер). */
    suspend fun frame(positionMs: Long): Grabbed?
    /** Сколько скачано, байт. */
    val bytes: Long
}

/**
 * Миниатюры одной серии (§14.1 п.8). Пока серия идёт, кадры готовятся заранее: сначала редко по всей
 * длине, потом чаще ([SeekPreviewPlan]). При перемотке сразу виден ближайший готовый кадр, а точный
 * встаёт на его место, как только будет. Раньше каждый кадр искали только после нажатия, и первый — с
 * начала серии: ждать приходилось секунды.
 *
 * Кадры лежат сжатыми (по 10–20 КБ), раскрыты только последние. Кадр достаём по одному: начатый отменить
 * нельзя, и очередь из проскоченных мест задерживала бы нужное. Всё — в главном потоке, кроме сжатия.
 */
class SeekPreviews(
    val url: String,
    private val scope: CoroutineScope,
    private val load: suspend () -> List<HlsSegment>,
    private val open: () -> FrameGrabber,
    /** Где сейчас смотрят. */
    private val position: () -> Long,
    /** Можно готовить заранее: серия идёт с запасом, и мы ей не мешаем. */
    private val quiet: () -> Boolean,
    private val show: (Bitmap?) -> Unit,
    private val log: (String) -> Unit,
    private val trace: (String) -> Unit = {},
    private val codec: CoroutineDispatcher = Dispatchers.Default,
    private val now: () -> Long = SystemClock::elapsedRealtime,
    /** Кадры, сохранённые с прошлого раза: место → JPEG (серия на диске). */
    private val saved: suspend () -> Map<Long, ByteArray> = { emptyMap() },
    /** Сохранить новые; второе — готовы все. false — серии на диске нет, спросить позже ещё раз. */
    private val save: (Map<Long, ByteArray>, Boolean) -> Boolean = { _, _ -> false },
) {
    private var segments: List<HlsSegment> = emptyList()
    private var stride = 1
    private val ready = HashMap<Int, ByteArray>()
    private val unsaved = LinkedHashSet<Int>()
    private var wholeSaved = false
    private val opened = LruCache<Int, Bitmap>(OPENED)
    private val fails = HashMap<Int, Int>()
    private var failedInRow = 0

    /** Заранее доставать больше нечего. */
    var done = false
        private set
    /** Сколько раз подряд бросали: кадры не достаются. */
    var gaveUp = 0
        private set

    private var job: Job? = null
    private var grabber: FrameGrabber? = null
    private val wake = Channel<Unit>(Channel.CONFLATED)

    private var aim: Long? = null
    private var aimAt = 0L
    private var forward = true
    private var shown = NONE
    private var showing: Job? = null
    private var showAgain = false

    // итог — в отчёт о проблеме: по нему видно, сколько это стоит на приставке
    private var spentMs = 0L
    private var bytes = 0L
    private var told = false

    fun start() {
        if (job?.isActive != true) job = scope.launch { run() }
    }

    /** Свернули приложение или плеер занят рекламой: декодер отпускаем, готовые кадры остаются. */
    fun pause() {
        job?.cancel()
        job = null
        keep(whole = false)
        release()
        opened.evictAll()
        aim(null)
    }

    /** Другая серия или настройку выключили. */
    fun close() {
        pause()
        tell()
        ready.clear()
    }

    private fun keep(whole: Boolean) {
        if (unsaved.isEmpty() && (!whole || wholeSaved)) return
        if (save(unsaved.associate { middle(segments[it]) to ready.getValue(it) }, whole)) {
            unsaved.clear()
            if (whole) wholeSaved = true
        }
    }

    /** Место, где берём кадр: не ровно начало — длительности в плейлисте округлены, и попали бы в предыдущий сегмент. */
    private fun middle(s: HlsSegment) = s.startMs + s.durationMs / 4

    /** Отметка перемотки; null — отпустили. */
    fun aim(target: Long?) {
        aim?.let { old -> if (target != null && target != old) forward = target > old }
        aim = target
        aimAt = now()
        if (target == null) { shown = NONE; show(null) } else present()
        wake.trySend(Unit)
    }

    /** Лучший из готовых кадров — на экран. Нажатия идут чаще, чем раскрывается кадр: берём последнее место. */
    private fun present() {
        if (showing?.isActive == true) { showAgain = true; return }
        showing = scope.launch {
            do {
                showAgain = false
                val target = aim ?: break
                val exact = if (segments.isEmpty()) NONE else SeekPreviewPlan.at(segments, target)
                val i = if (exact in ready) exact else SeekPreviewPlan.nearest(segments, ready.keys, target) ?: NONE
                if (i == NONE) {
                    if (shown != NONE) { shown = NONE; show(null) }
                    continue
                }
                val bitmap = opened[i] ?: withContext(codec) { ready[i]?.let { BitmapFactory.decodeByteArray(it, 0, it.size) } }?.also { opened.put(i, it) }
                if (bitmap == null || aim == null) continue
                if (shown != i) { shown = i; show(bitmap) }
                trace("thumb: $target ${if (i == exact) "exact" else "near"} ${now() - aimAt}")
            } while (showAgain)
        }
    }

    private suspend fun run() {
        while (true) {
            val target = aim
            if (target == null && !quiet()) { idle(IDLE_MS); continue }
            if (segments.isEmpty()) {
                segments = try { load() } catch (e: CancellationException) { throw e } catch (_: Exception) { emptyList() }
                if (segments.isEmpty()) { idle(RETRY_MS); continue }
                stride = SeekPreviewPlan.stride(segments)
                saved().forEach { (ms, jpeg) -> ready.putIfAbsent(SeekPreviewPlan.at(segments, ms), jpeg) }
                if (aim != null) present()
            }
            if (target != null) {
                // кнопку ещё держат: достанем то место, где остановятся
                val left = aimAt + SETTLE_MS - now()
                if (left > 0) { idle(left); continue }
            }
            val next = if (target != null) wanted(target) else ahead()
            if (next == null) {
                if (target == null && failedInRow == 0) {
                    done = true
                    release()
                    tell()
                    keep(whole = true)
                }
                idle(IDLE_MS)
                continue
            }
            val took = take(next)
            if (failedInRow >= GIVE_UP) {
                // сеть пропала или ссылки сегментов устарели: список берём заново
                release()
                fails.clear()
                failedInRow = 0
                gaveUp++
                if (ready.isEmpty()) segments = emptyList()
                idle(RETRY_MS)
            } else if (aim == null) idle(if (took > SLOW_MS) took * 3 else took.coerceAtLeast(REST_MS))
        }
    }

    private fun skip(i: Int) = i in ready || (fails[i] ?: 0) >= 2

    private fun ahead(): Int? {
        // новый декодер всё равно начинает с начала серии — заодно и этот кадр
        if (grabber == null && !skip(0)) return 0
        return SeekPreviewPlan.ahead(segments, stride, ::skip, position())
    }

    private fun wanted(target: Long): Int? {
        val around = SeekPreviewPlan.around(segments, target, forward)
        // соседние — только если серии это не мешает
        return (if (quiet()) around else around.take(1)).firstOrNull { !skip(it) }
    }

    /** Достать кадр сегмента [i]; ответ — сколько это заняло, мс. */
    private suspend fun take(i: Int): Long {
        val s = segments[i]
        val from = now()
        val g = grabber ?: open().also { grabber = it }
        val before = g.bytes
        val got = g.frame(middle(s))
        bytes += g.bytes - before
        val packed = got?.takeIf { abs(it.timeMs - s.startMs) <= s.durationMs / 2 + 500 }?.let { withContext(codec) { pack(it.bitmap) } }
        val took = now() - from
        spentMs += took
        if (packed == null) {
            fails[i] = (fails[i] ?: 0) + 1
            failedInRow++
            return took
        }
        failedInRow = 0
        gaveUp = 0
        ready[i] = packed
        unsaved += i
        if (aim != null) present()
        return took
    }

    private fun pack(b: Bitmap): ByteArray = ByteArrayOutputStream(24 * 1024).also { b.compress(Bitmap.CompressFormat.JPEG, 80, it) }.toByteArray()

    private suspend fun idle(ms: Long) { withTimeoutOrNull(ms) { wake.receive() } }

    private fun release() {
        grabber?.close()
        grabber = null
    }

    private fun tell() {
        if (told || ready.size < 10) return
        told = true
        log("миниатюры: ${ready.size} из ${(segments.size + stride - 1) / stride}, в среднем ${spentMs / ready.size} мс, скачано ${bytes / 1_000_000} МБ, в памяти ${ready.values.sumOf { it.size } / 1024} КБ")
    }

    companion object {
        /** Пауза в нажатиях, после которой достаём точный кадр. */
        const val SETTLE_MS = 150L
        private const val OPENED = 8
        private const val NONE = -1
        private const val IDLE_MS = 1_000L
        private const val RETRY_MS = 10_000L
        private const val REST_MS = 250L
        private const val SLOW_MS = 2_000L
        private const val GIVE_UP = 3
    }
}
