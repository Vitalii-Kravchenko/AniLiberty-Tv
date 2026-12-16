package com.anilibertytv.box.core.designsystem

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

/** Цвета (PLAN §3.2). */
object AppColors {
    val Bg = Color(0xFF0E0E0E)
    val Surface = Color(0xFF181818)
    val Card = Color(0xFF212121)
    val Elevated = Color(0xFF2A2A2A)
    val Border = Color(0x1FFFFFFF)
    val Hairline = Color(0x0FFFFFFF)
    val Fill = Color(0x14FFFFFF)
    val Text = Color(0xFFFFFFFF)
    val Muted = Color(0xFFB8B8B8)
    val Faint = Color(0xFF9E9E9E)
    val Brand = Color(0xFFFE3635)
    val BrandSoft = Color(0xFFFF6F6E)
    val BrandSolid = Color(0xFFD92E2C)
    val Star = Color(0xFFFFC247)
    /** Шкала рекламного ролика, как на сайте. */
    val Gold = Color(0xFFFFC247)
    val Success = Color(0xFF4CAF50)
    val Warning = Color(0xFFFB8C00)
    val Info = Color(0xFF64B5F6)
}

/** Размеры и отступы (dp). */
object AppDimens {
    /** Безопасная зона: 48 по горизонтали, 27 по вертикали (+ «Поля экрана» из настроек). */
    val SafeH = 48.dp
    val SafeV = 27.dp
    val RailCollapsed = 72.dp
    val RailExpanded = 240.dp
    val CardGap = 20.dp
    val RowGap = 32.dp
    val PosterW = 132.dp
    val PosterH = 190.dp
    val RadiusCard = 10.dp
    val RadiusButton = 8.dp
    val RadiusPanel = 16.dp
    val FocusRing = 3.dp
}

/** Фокус: увеличение по типу элемента. Видимый зазор до соседа ≥ 12 dp у карточек (PLAN §3.2). */
object FocusScale {
    const val Poster = 1.06f
    const val Wide = 1.04f
    const val Button = 1.03f
    const val Key = 1.06f
}

/** Движение (PLAN §3.5): длительности и кривые. */
object Motion {
    const val Short = 150
    const val Medium = 250
    const val Long = 400
    /** Новый экран начинает проявляться, когда старый почти погас (fade-through, §3.5). */
    const val ScreenOverlap = 100
    /** Смена экрана в NavHost (100 + 250 мс) уже закончилась. */
    const val ScreenFallbackMs = 450L
    val Standard = CubicBezierEasing(0.2f, 0f, 0f, 1f)
    val Decelerate = CubicBezierEasing(0f, 0f, 0f, 1f)
}
