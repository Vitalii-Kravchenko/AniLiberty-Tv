package com.anilibertytv.box.feature.player.ads

import android.content.Context
import android.os.Handler
import android.os.Looper
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import com.anilibertytv.shared.ads.AdCreativePlayer
import com.anilibertytv.shared.ads.CreativeEvent
import com.anilibertytv.shared.ads.MediaFile
import com.anilibertytv.shared.ads.Vast
import com.anilibertytv.shared.ads.VastError

/**
 * Проигрыватель рекламного ролика (§7.6): отдельный ExoPlayer, основной в это время освобождён,
 * поэтому декодер на приставке один. MP4/WebM и HLS — через общий OkHttp.
 * [onPlayer] сообщает экрану, какой ExoPlayer показывать (null — ролика нет).
 */
@OptIn(UnstableApi::class)
class ExoAdPlayer(
    private val context: Context,
    private val dataSource: DataSource.Factory,
    private val onPlayer: (ExoPlayer?) -> Unit,
) : AdCreativePlayer {
    private val handler = Handler(Looper.getMainLooper())
    private var player: ExoPlayer? = null
    private var events: ((CreativeEvent) -> Unit)? = null
    private var loaded = false
    private var started = false
    private var ended = false

    private val ticker = object : Runnable {
        override fun run() {
            val p = player ?: return
            val dur = p.duration.takeIf { it != C.TIME_UNSET && it > 0 }
            if (dur != null) events?.invoke(CreativeEvent.Time(p.currentPosition / 1000.0, dur / 1000.0))
            else events?.invoke(CreativeEvent.Time(p.currentPosition / 1000.0, 0.0))
            if (p.isPlaying) handler.postDelayed(this, TICK_MS)
        }
    }

    private val listener = object : Player.Listener {
        override fun onPlaybackStateChanged(state: Int) {
            val p = player ?: return
            when (state) {
                Player.STATE_READY -> if (!loaded) {
                    loaded = true
                    val d = p.duration.takeIf { it != C.TIME_UNSET && it > 0 }?.let { it / 1000.0 }
                    events?.invoke(CreativeEvent.Loaded(d))
                }
                Player.STATE_ENDED -> if (!ended) {
                    ended = true
                    handler.removeCallbacks(ticker)
                    events?.invoke(CreativeEvent.Ended)
                }
                else -> Unit
            }
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            if (isPlaying) {
                started = true
                events?.invoke(CreativeEvent.Playing)
                handler.removeCallbacks(ticker)
                handler.post(ticker)
            } else {
                handler.removeCallbacks(ticker)
            }
        }

        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
            // пауза пультом или потеря аудиофокуса; буферизация паузой не считается
            if (!playWhenReady && started && !ended) events?.invoke(CreativeEvent.Paused)
        }

        override fun onPlayerError(error: PlaybackException) {
            handler.removeCallbacks(ticker)
            val code = if (error.errorCode in 2000..2999) VastError.FILE_NOT_FOUND else VastError.MEDIA_DISPLAY
            events?.invoke(CreativeEvent.Failed(code))
        }
    }

    override fun load(media: MediaFile, events: (CreativeEvent) -> Unit) {
        this.events = events
        val p = ExoPlayer.Builder(context)
            .setRenderersFactory(DefaultRenderersFactory(context).setEnableDecoderFallback(true))
            .setMediaSourceFactory(DefaultMediaSourceFactory(dataSource))
            .setAudioAttributes(
                AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(),
                /* handleAudioFocus = */ true,
            )
            .build()
        p.addListener(listener)
        player = p
        val mime = when {
            Vast.isHls(media.mimeType) -> MimeTypes.APPLICATION_M3U8
            else -> media.mimeType
        }
        p.setMediaItem(MediaItem.Builder().setUri(media.url).setMimeType(mime).build())
        p.playWhenReady = false
        p.prepare()
        onPlayer(p)
    }

    override fun start() { player?.playWhenReady = true }
    override fun pause() { player?.playWhenReady = false }
    override fun resume() { player?.playWhenReady = true }
    override fun stop() { player?.stop() }

    override fun destroy() {
        handler.removeCallbacks(ticker)
        events = null
        val p = player ?: return
        player = null
        p.removeListener(listener)
        p.release()
        onPlayer(null)
    }

    private companion object {
        const val TICK_MS = 250L
    }
}
