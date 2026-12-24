package com.anilibertytv.box.feature.player

import android.content.Context
import android.net.Uri
import androidx.core.content.ContextCompat
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSourceException
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.TransferListener
import androidx.media3.effect.Presentation
import androidx.media3.exoplayer.SeekParameters
import androidx.media3.exoplayer.hls.HlsDataSourceFactory
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.media3.inspector.frame.FrameExtractor
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.suspendCancellableCoroutine
import java.io.IOException
import java.io.InterruptedIOException
import java.util.concurrent.atomic.AtomicLong
import kotlin.coroutines.resume

/**
 * Кадры серии для миниатюр: программный декодер — аппаратный занят основным видео, а второй аппаратный на
 * Amlogic бывает нестабилен. Кадр уменьшается до [HEIGHT_PX] ещё в декодере. Из сегмента качаем только
 * начало ([SegmentHead]): ключевой кадр — в первых десятках килобайт из полутора мегабайт.
 */
@UnstableApi
class MediaFrames(context: Context, url: String, playlist: () -> DataSource, video: () -> DataSource) : FrameGrabber {
    @Volatile private var wanted = false
    private val read = AtomicLong()
    override val bytes: Long get() = read.get()

    private val extractor = FrameExtractor.Builder(context, MediaItem.fromUri(url))
        .setMediaSourceFactory(
            HlsMediaSource.Factory(
                HlsDataSourceFactory { type ->
                    if (type == C.DATA_TYPE_MANIFEST) playlist() else SegmentHead(video(), { wanted }) { read.addAndGet(it.toLong()) }
                },
            ).setAllowChunklessPreparation(true),
        )
        .setSeekParameters(SeekParameters.CLOSEST_SYNC)
        .setEffects(listOf(Presentation.createForHeight(HEIGHT_PX)))
        .build()
    private val main = ContextCompat.getMainExecutor(context)
    private var running: ListenableFuture<FrameExtractor.Frame>? = null

    override suspend fun frame(positionMs: Long): Grabbed? {
        running?.let { if (!it.isDone) await(it) }
        wanted = true
        val f = extractor.getFrame(positionMs)
        running = f
        // и когда ждать перестали: докачивать сегмент дальше незачем
        f.addListener({ if (running === f) wanted = false }, main)
        await(f)
        return if (f.isDone && !f.isCancelled) runCatching { f.get().let { Grabbed(it.bitmap, it.presentationTimeMs) } }.getOrNull() else null
    }

    private suspend fun await(f: ListenableFuture<*>) = suspendCancellableCoroutine { c ->
        f.addListener({ if (c.isActive) c.resume(Unit) }, main)
    }

    override fun close() = extractor.close()

    companion object {
        const val HEIGHT_PX = 216
    }
}

/**
 * Начало сегмента: качает по [PART] и, пока кадр не готов ([wanted]), берёт ещё. Обрезать сегмент жёстко
 * нельзя: не хватило бы декодеру данных — он ждал бы их вечно, и вместе с ним все следующие кадры.
 */
@UnstableApi
internal class SegmentHead(private val src: DataSource, private val wanted: () -> Boolean, private val onRead: (Int) -> Unit) : DataSource {
    private var spec: DataSpec? = null
    private var at = 0L
    private var partLeft = 0L
    private var ended = false

    override fun open(dataSpec: DataSpec): Long {
        // просят конкретный кусок (не сегмент целиком) — отдаём как есть
        if (dataSpec.length != C.LENGTH_UNSET.toLong()) { spec = null; return src.open(dataSpec) }
        spec = dataSpec
        at = 0
        ended = false
        openPart()
        return C.LENGTH_UNSET.toLong()
    }

    private fun openPart() {
        val s = spec ?: return
        src.open(s.buildUpon().setPosition(s.position + at).setLength(PART).build())
        partLeft = PART
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        if (spec == null) return src.read(buffer, offset, length).also { if (it > 0) onRead(it) }
        if (ended) return C.RESULT_END_OF_INPUT
        if (partLeft == 0L && !more()) { ended = true; return C.RESULT_END_OF_INPUT }
        val n = src.read(buffer, offset, minOf(length.toLong(), partLeft).toInt())
        // отдали меньше, чем просили, — сегмент кончился
        if (n == C.RESULT_END_OF_INPUT) { ended = true; return n }
        at += n
        partLeft -= n
        onRead(n)
        return n
    }

    /** Кусок прочитан: кадру обычно этого хватает — даём декодеру время, прежде чем качать ещё. */
    private fun more(): Boolean {
        var waited = 0L
        while (wanted() && waited < GRACE_MS) {
            try { Thread.sleep(STEP_MS) } catch (_: InterruptedException) { throw InterruptedIOException() }
            waited += STEP_MS
        }
        if (!wanted()) return false
        src.close()
        return try {
            openPart()
            true
        } catch (e: IOException) {
            // сегмент ровно на границе куска: дальше ничего нет
            if (DataSourceException.isCausedByPositionOutOfRange(e)) false else throw e
        }
    }

    override fun getUri(): Uri? = src.uri
    override fun getResponseHeaders(): Map<String, List<String>> = src.responseHeaders
    override fun addTransferListener(transferListener: TransferListener) = src.addTransferListener(transferListener)
    override fun close() = src.close()

    companion object {
        const val PART = 256L * 1024
        private const val GRACE_MS = 400L
        private const val STEP_MS = 20L
    }
}
