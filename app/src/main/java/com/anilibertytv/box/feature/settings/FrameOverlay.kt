package com.anilibertytv.box.feature.settings

import android.app.ActivityManager
import android.os.Debug
import android.view.View
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Text
import com.anilibertytv.box.R
import com.anilibertytv.box.core.designsystem.AnimationMode
import com.anilibertytv.box.core.designsystem.AppColors
import com.anilibertytv.box.core.designsystem.AppType
import com.anilibertytv.box.core.designsystem.LocalAnimationMode
import com.anilibertytv.box.core.diag.DeviceStats
import com.anilibertytv.box.core.diag.FrameCounter
import com.anilibertytv.box.core.diag.FrameStats
import com.anilibertytv.box.core.diag.VideoStats
import com.anilibertytv.box.feature.player.FrameRateMath
import com.anilibertytv.box.feature.player.hz
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.util.Locale
import kotlin.math.roundToInt

/** Скрытый счётчик кадров с живыми данными: раз в секунду, пока включён. */
@Composable
fun FrameOverlay(frames: FrameCounter) {
    val view = LocalView.current
    val stats by frames.stats.collectAsStateWithLifecycle()
    val video by frames.video.collectAsStateWithLifecycle()
    val compiled by frames.compiled.collectAsStateWithLifecycle()
    val device by produceState<DeviceStats?>(null, view) {
        while (true) {
            value = withContext(Dispatchers.Default) { deviceStats(view) }
            // режим экрана мог смениться вместе с началом серии; память — тем же шагом
            delay(2_000)
        }
    }
    FrameOverlay(stats, device = device, video = video, compiled = compiled, animations = LocalAnimationMode.current)
}

private fun deviceStats(view: View): DeviceStats? {
    val mode = view.display?.mode ?: return null
    val memory = ActivityManager.MemoryInfo().also { view.context.getSystemService(ActivityManager::class.java)?.getMemoryInfo(it) }
    // десятками: цифра, которая дрожит каждую секунду, сама перерисовывала бы экран и мешала замеру
    fun tens(mb: Long) = (mb / 10 * 10).toInt()
    return DeviceStats(mode.physicalWidth, mode.physicalHeight, mode.refreshRate, tens(Debug.getPss() / 1024), tens(memory.availMem shr 20))
}

/**
 * Счётчик поверх всего (7 нажатий на версию): правый верхний угол, в безопасной зоне. Строки:
 * интерфейс, экран, приложение, а в плеере ещё серия и поток. Жёлтая строка — здесь причина рывков.
 */
@Composable
fun FrameOverlay(
    stats: FrameStats,
    modifier: Modifier = Modifier,
    device: DeviceStats? = null,
    video: VideoStats? = null,
    compiled: Boolean? = null,
    animations: AnimationMode? = null,
) {
    val ru = Locale.forLanguageTag("ru")
    Box(modifier.fillMaxSize().padding(top = 12.dp, end = 16.dp), contentAlignment = Alignment.TopEnd) {
        Column(
            Modifier.background(Color.Black.copy(alpha = 0.72f), RoundedCornerShape(6.dp)).padding(horizontal = 8.dp, vertical = 3.dp),
            horizontalAlignment = Alignment.End,
        ) {
            val percent = String.format(ru, "%.1f", stats.jankPercent)
            Line(stringResource(R.string.frames_overlay, stats.fps, stats.janky, percent, stats.worstMs), alarm = stats.worstMs > 50)
            if (device != null) {
                val screen = stringResource(R.string.frames_screen, device.width, device.height, hz(device.refreshHz, ru))
                val motion = animations?.let { stringResource(R.string.frames_motion, stringResource(it.label).lowercase(ru)) }
                Line(listOfNotNull(screen, motion).joinToString(" · "))
                val code = when (compiled) {
                    null -> null
                    true -> stringResource(R.string.frames_compiled)
                    false -> stringResource(R.string.frames_not_compiled)
                }
                Line(
                    listOfNotNull(stringResource(R.string.frames_memory, device.appMb, device.freeMb), code).joinToString(" · "),
                    alarm = compiled == false,
                )
            }
            if (video != null && video.height > 0) {
                val fps = video.fps
                val even = if (fps != null && device != null) FrameRateMath.even(device.refreshHz, fps) else null
                val rhythm = when {
                    even == null || fps == null || device == null -> null
                    even -> stringResource(R.string.frames_even, (device.refreshHz / fps).roundToInt())
                    else -> stringResource(R.string.frames_uneven, hz(device.refreshHz, ru))
                }
                val rate = if (fps != null) stringResource(R.string.frames_video_fps, hz(fps, ru)) else stringResource(if (video.varying) R.string.frames_video_varying else R.string.frames_video_measuring)
                Line(
                    listOfNotNull(stringResource(R.string.frames_video, video.width, video.height), rate, rhythm).joinToString(" · "),
                    alarm = even == false,
                )
                val decoder = video.codec?.let { if (video.software) stringResource(R.string.frames_software, it) else it }
                Line(
                    listOfNotNull(
                        decoder, stringResource(R.string.frames_dropped, video.dropped), stringResource(R.string.frames_buffer, video.bufferSec),
                        stringResource(R.string.frames_net, video.netMbps.roundToInt()),
                    ).joinToString(" · "),
                    alarm = video.software || video.dropped > 0,
                )
            }
        }
    }
}

@Composable
private fun Line(text: String, alarm: Boolean = false) =
    Text(text, style = AppType.Caption, color = if (alarm) AppColors.Gold else AppColors.Text, maxLines = 1, softWrap = false)
