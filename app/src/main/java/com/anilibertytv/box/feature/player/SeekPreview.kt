package com.anilibertytv.box.feature.player

import android.content.Context
import android.graphics.Bitmap
import android.util.LruCache
import androidx.core.content.ContextCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.Presentation
import androidx.media3.exoplayer.SeekParameters
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.inspector.frame.FrameExtractor
import com.anilibertytv.box.core.datastore.SeekPreviewPref
import com.anilibertytv.box.core.designsystem.AnimationMode
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

/**
 * Кадры при перемотке (§14.1 п.8): когда показывать.
 *
 * «Авто» — только если памяти больше 2 ГБ и анимации «Полные». Кадры достаёт второй, программный
 * декодер рядом с основным: на приставке с 2 ГБ (видно ~1,8–1,9 ГБ) это лишняя нагрузка на память
 * и ядра, а в «Упрощённых» и «Выключенных» анимациях — то же самое на приставке, которая и так
 * не успевает. «Вкл» и «Выкл» — выбор пользователя, без условий.
 */
object SeekPreviewRule {
    /** Больше 2 ГБ: у приставок с 3 ГБ система видит ~2,7–2,9 ГБ, у 2 ГБ — до ~1,95 ГБ. */
    const val MIN_MEM_MB = 2_400L

    fun enabled(pref: SeekPreviewPref, totalMemMb: Long, mode: AnimationMode): Boolean = when (pref) {
        SeekPreviewPref.On -> true
        SeekPreviewPref.Off -> false
        SeekPreviewPref.Auto -> totalMemMb > MIN_MEM_MB && mode == AnimationMode.Full
    }

    /** Кадры ищем по ключевым кадрам: соседние позиции в пределах шага дают один и тот же кадр. */
    const val BUCKET_MS = 2_000L

    fun bucket(positionMs: Long): Long = positionMs / BUCKET_MS * BUCKET_MS
}

/**
 * Источник кадров одной серии: худшее качество (480p), программный декодер — аппаратный занят
 * основным видео, а второй аппаратный на Amlogic бывает нестабилен. Кадр уменьшается до [HEIGHT_PX]
 * ещё в декодере; ближайший ключевой кадр (`CLOSEST_SYNC`) — без декодирования промежуточных.
 * Последние [CACHE_SIZE] кадров держим в памяти (~330 КБ каждый).
 *
 * Только главный поток. [close] — при смене серии и уходе из плеера.
 */
@UnstableApi
class SeekPreviewSource(context: Context, val url: String, sources: MediaSource.Factory) : AutoCloseable {
    private val extractor = FrameExtractor.Builder(context, MediaItem.fromUri(url))
        .setMediaSourceFactory(sources)
        .setSeekParameters(SeekParameters.CLOSEST_SYNC)
        .setEffects(listOf(Presentation.createForHeight(HEIGHT_PX)))
        .build()
    private val main = ContextCompat.getMainExecutor(context)
    private val cache = LruCache<Long, Bitmap>(CACHE_SIZE)
    private var closed = false

    /** Идущий запрос: отменить его нельзя, поэтому новый ждёт его — очередь в декодере не копится. */
    private var running: ListenableFuture<FrameExtractor.Frame>? = null

    fun cached(positionMs: Long): Bitmap? = cache.get(SeekPreviewRule.bucket(positionMs))

    /**
     * Кадр около [positionMs]; null — не вышло (сеть, декодер). Если корутину отменили (отметка
     * уехала дальше), начатый запрос всё равно доделается и его кадр останется в кеше.
     */
    suspend fun frame(positionMs: Long): Bitmap? {
        val key = SeekPreviewRule.bucket(positionMs)
        cache.get(key)?.let { return it }
        running?.let { if (!it.isDone) await(it) }
        cache.get(key)?.let { return it }
        if (closed) return null
        val f = extractor.getFrame(key)
        running = f
        f.addListener({ result(f)?.let { if (!closed) cache.put(key, it) } }, main)
        await(f)
        return result(f)
    }

    private fun result(f: ListenableFuture<FrameExtractor.Frame>): Bitmap? =
        if (f.isDone && !f.isCancelled) runCatching { f.get().bitmap }.getOrNull() else null

    private suspend fun await(f: ListenableFuture<*>) = suspendCancellableCoroutine { c ->
        f.addListener({ if (c.isActive) c.resume(Unit) }, main)
    }

    override fun close() {
        closed = true
        cache.evictAll()
        extractor.close()
    }

    companion object {
        const val HEIGHT_PX = 216
        const val CACHE_SIZE = 16
    }
}
