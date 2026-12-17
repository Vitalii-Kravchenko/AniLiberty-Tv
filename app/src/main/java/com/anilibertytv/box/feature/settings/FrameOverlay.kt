package com.anilibertytv.box.feature.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Text
import com.anilibertytv.box.R
import com.anilibertytv.box.core.designsystem.AppColors
import com.anilibertytv.box.core.designsystem.AppType
import com.anilibertytv.box.core.diag.FrameStats
import java.util.Locale

/** Скрытый счётчик кадров поверх всего (7 нажатий на версию): правый верхний угол, в безопасной зоне. */
@Composable
fun FrameOverlay(stats: FrameStats, modifier: Modifier = Modifier) {
    Box(modifier.fillMaxSize().padding(top = 12.dp, end = 16.dp), contentAlignment = Alignment.TopEnd) {
        val percent = String.format(Locale.forLanguageTag("ru"), "%.1f", stats.jankPercent)
        Text(
            stringResource(R.string.frames_overlay, stats.fps, stats.janky, percent, stats.worstMs),
            style = AppType.Caption,
            color = if (stats.worstMs > 50) AppColors.Gold else AppColors.Text,
            maxLines = 1,
            modifier = Modifier.background(Color.Black.copy(alpha = 0.72f), RoundedCornerShape(6.dp)).padding(horizontal = 8.dp, vertical = 3.dp),
        )
    }
}
