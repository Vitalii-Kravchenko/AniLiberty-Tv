package com.anilibertytv.box.feature.player

import android.content.Context
import android.os.Handler
import android.os.Looper
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.upstream.DefaultBandwidthMeter
import com.anilibertytv.box.core.diag.FrameCounter
import com.anilibertytv.box.core.diag.VideoStats

/**
 * Данные о видео для скрытого счётчика кадров: раз в секунду и только пока счётчик включён.
 * Всё — в главном потоке: ExoPlayer к другим не пускает.
 */
@UnstableApi
internal class PlaybackProbe(context: Context, private val player: ExoPlayer, private val frames: FrameCounter) : Player.Listener, AnalyticsListener {
    private val main = Handler(Looper.getMainLooper())
    // тот же измеритель, что ExoPlayer берёт по умолчанию
    private val meter = DefaultBandwidthMeter.getSingletonInstance(context)
    private var software = false
    var fps: Float? = null
    var varying = false

    private val tick = object : Runnable {
        override fun run() {
            frames.onVideo(read())
            main.postDelayed(this, 1_000)
        }
    }

    init {
        player.addListener(this)
        player.addAnalyticsListener(this)
        tick.run()
    }

    // у новой серии своя частота: до нового замера — «ещё не измерили»
    override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) { fps = null; varying = false }

    override fun onVideoDecoderInitialized(eventTime: AnalyticsListener.EventTime, decoderName: String, initializedTimestampMs: Long, initializationDurationMs: Long) {
        software = isSoftware(decoderName)
    }

    private fun read(): VideoStats {
        val counters = player.videoDecoderCounters?.also { it.ensureUpdated() }
        return VideoStats(
            width = player.videoSize.width,
            height = player.videoSize.height,
            fps = fps,
            varying = varying,
            codec = codec(player.videoFormat?.sampleMimeType),
            software = software,
            dropped = counters?.droppedBufferCount ?: 0,
            bufferSec = (player.totalBufferedDuration / 1_000).toInt(),
            netMbps = meter.bitrateEstimate / 1_000_000f,
        )
    }

    fun release() {
        main.removeCallbacksAndMessages(null)
        player.removeListener(this)
        player.removeAnalyticsListener(this)
        frames.onVideo(null)
    }

    internal companion object {
        /** Декодеры Android, которые считают на процессоре, а не на видеочипе. */
        fun isSoftware(name: String): Boolean =
            name.startsWith("c2.android.") || name.startsWith("OMX.google.") || name.startsWith("c2.google.")

        fun codec(mime: String?): String? = when (mime) {
            null -> null
            MimeTypes.VIDEO_H264 -> "H.264"
            MimeTypes.VIDEO_H265 -> "H.265"
            MimeTypes.VIDEO_AV1 -> "AV1"
            MimeTypes.VIDEO_VP9 -> "VP9"
            else -> mime.substringAfter('/')
        }
    }
}
