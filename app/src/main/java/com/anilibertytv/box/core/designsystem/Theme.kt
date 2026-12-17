package com.anilibertytv.box.core.designsystem

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.tv.material3.LocalContentColor
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.darkColorScheme

/** Предел размера текста: системный (и наш «Крупный») вместе не больше 130% (PLAN §3.7 п. 8). */
const val MAX_FONT_SCALE = 1.3f

/** [textScale] — «Размер текста» (§7.5): 1 или 1,2 для «Крупного». */
@Composable
fun AniLibertyTheme(textScale: Float = 1f, content: @Composable () -> Unit) {
    val density = LocalDensity.current
    val capped = Density(density.density, (density.fontScale * textScale).coerceAtMost(MAX_FONT_SCALE))
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = AppColors.Brand,
            onPrimary = AppColors.Text,
            background = AppColors.Bg,
            onBackground = AppColors.Text,
            surface = AppColors.Surface,
            onSurface = AppColors.Text,
            surfaceVariant = AppColors.Card,
            onSurfaceVariant = AppColors.Muted,
            border = AppColors.Border,
            error = AppColors.BrandSoft,
        ),
    ) {
        // текст по умолчанию белый: вне Surface у tv-material цвет содержимого чёрный
        CompositionLocalProvider(
            LocalDensity provides capped,
            LocalContentColor provides AppColors.Text,
        ) { ProvideSkeletonPulse(content) }
    }
}
