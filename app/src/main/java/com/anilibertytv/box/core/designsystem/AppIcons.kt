package com.anilibertytv.box.core.designsystem

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp

/** Контурные иконки 24×24 (те же, что в макетах design/). Сгенерировано из SVG, толщина линии 2. */
object AppIcons {
    private fun icon(name: String, vararg paths: String): ImageVector =
        ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).apply {
            paths.forEach {
                addPath(
                    pathData = addPathNodes(it),
                    stroke = SolidColor(Color.White),
                    strokeLineWidth = 2f,
                    strokeLineCap = StrokeCap.Round,
                    strokeLineJoin = StrokeJoin.Round,
                )
            }
        }.build()

    /** Залитая иконка (треугольник «Плеер», «Следующий»). */
    private fun filled(name: String, path: String): ImageVector =
        ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).apply {
            addPath(pathData = addPathNodes(path), fill = SolidColor(Color.White))
        }.build()

    private fun circle(cx: Float, cy: Float, r: Float) = "M${cx - r},${cy}a$r,$r 0 1,0 ${2 * r},0a$r,$r 0 1,0 ${-2 * r},0"

    val Search: ImageVector by lazy { icon("Search", "M4,11a7,7 0 1,0 14,0a7,7 0 1,0 -14,0", "m21 21-4.3-4.3") }
    val Home: ImageVector by lazy { icon("Home", "M3 10.5 12 3l9 7.5V20a1 1 0 0 1-1 1h-5v-6H9v6H4a1 1 0 0 1-1-1z") }
    val Catalog: ImageVector by lazy { icon("Catalog", "M4.5,3h4a1.5,1.5 0 0 1 1.5,1.5v4a1.5,1.5 0 0 1 -1.5,1.5h-4a1.5,1.5 0 0 1 -1.5,-1.5v-4a1.5,1.5 0 0 1 1.5,-1.5z", "M15.5,3h4a1.5,1.5 0 0 1 1.5,1.5v4a1.5,1.5 0 0 1 -1.5,1.5h-4a1.5,1.5 0 0 1 -1.5,-1.5v-4a1.5,1.5 0 0 1 1.5,-1.5z", "M4.5,14h4a1.5,1.5 0 0 1 1.5,1.5v4a1.5,1.5 0 0 1 -1.5,1.5h-4a1.5,1.5 0 0 1 -1.5,-1.5v-4a1.5,1.5 0 0 1 1.5,-1.5z", "M15.5,14h4a1.5,1.5 0 0 1 1.5,1.5v4a1.5,1.5 0 0 1 -1.5,1.5h-4a1.5,1.5 0 0 1 -1.5,-1.5v-4a1.5,1.5 0 0 1 1.5,-1.5z") }
    val Schedule: ImageVector by lazy { icon("Schedule", "M5,4h14a2,2 0 0 1 2,2v14a2,2 0 0 1 -2,2h-14a2,2 0 0 1 -2,-2v-14a2,2 0 0 1 2,-2z", "M16 2v4M8 2v4M3 10h18") }
    val Heart: ImageVector by lazy { icon("Heart", "M19 14c1.49-1.46 3-3.21 3-5.5A5.5 5.5 0 0 0 16.5 3c-1.76 0-3 .5-4.5 2-1.5-1.5-2.74-2-4.5-2A5.5 5.5 0 0 0 2 8.5c0 2.3 1.5 4.05 3 5.5l7 7Z") }
    val Genres: ImageVector by lazy { icon("Genres", "M12 2H2v10l9.29 9.29a1 1 0 0 0 1.41 0l8.59-8.59a1 1 0 0 0 0-1.41Z", "M5.5,7a1.5,1.5 0 1,0 3,0a1.5,1.5 0 1,0 -3,0") }
    val Settings: ImageVector by lazy { icon("Settings", "M4 21v-7M4 10V3M12 21v-9M12 8V3M20 21v-5M20 12V3M1 14h6M9 8h6M17 16h6") }
    val User: ImageVector by lazy { icon("User", "M8,8a4,4 0 1,0 8,0a4,4 0 1,0 -8,0", "M4 21a8 8 0 0 1 16 0") }
    val Refresh: ImageVector by lazy { icon("Refresh", "M3 12a9 9 0 0 1 9-9 9.75 9.75 0 0 1 6.74 2.74L21 8", "M21 3v5h-5M21 12a9 9 0 0 1-9 9 9.75 9.75 0 0 1-6.74-2.74L3 16", "M8 16H3v5") }
    val ChevronDown: ImageVector by lazy { icon("ChevronDown", "m6 9 6 6 6-6") }
    val ChevronRight: ImageVector by lazy { icon("ChevronRight", "M9 18l6-6-6-6") }
    val Alert: ImageVector by lazy { icon("Alert", "M10.3 3.9 1.8 18a2 2 0 0 0 1.7 3h17a2 2 0 0 0 1.7-3L13.7 3.9a2 2 0 0 0-3.4 0z", "M12 9v4M12 17h.01") }
    val Download: ImageVector by lazy { icon("Download", "M21 15v4a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2v-4M7 10l5 5 5-5M12 15V3") }
    val Check: ImageVector by lazy { icon("Check", "M20 6 9 17l-5-5") }
    val Trash: ImageVector by lazy { icon("Trash", "M3 6h18M19 6v14a2 2 0 0 1-2 2H7a2 2 0 0 1-2-2V6M8 6V4a2 2 0 0 1 2-2h4a2 2 0 0 1 2 2v2M10 11v6M14 11v6") }
    val Close: ImageVector by lazy { icon("Close", "M18 6 6 18M6 6l12 12") }
    val Key: ImageVector by lazy { icon("Key", circle(7.5f, 15.5f, 5.5f), "m21 2-9.6 9.6M15.5 7.5l3 3L22 7l-3-3") }
    val Info: ImageVector by lazy { icon("Info", circle(12f, 12f, 10f), "M12 16v-4M12 8h.01") }
    val Star: ImageVector by lazy { icon("Star", "M12 2l3.09 6.26L22 9.27l-5 4.87 1.18 6.88L12 17.77l-6.18 3.25L7 14.14 2 9.27l6.91-1.01z") }
    val Play: ImageVector by lazy { filled("Play", "M7 4v16l13-8z") }
    val Skip: ImageVector by lazy { icon("Skip", "m6 17 5-5-5-5M13 17l5-5-5-5") }
    val Next: ImageVector by lazy {
        ImageVector.Builder("Next", 24.dp, 24.dp, 24f, 24f).apply {
            addPath(pathData = addPathNodes("m5 4 10 8-10 8z"), fill = SolidColor(Color.White))
            addPath(pathData = addPathNodes("M19 5v14"), stroke = SolidColor(Color.White), strokeLineWidth = 2f, strokeLineCap = StrokeCap.Round)
        }.build()
    }
    val Globe: ImageVector by lazy { icon("Globe", circle(12f, 12f, 10f), "M2 12h20M12 2a15.3 15.3 0 0 1 4 10 15.3 15.3 0 0 1-4 10 15.3 15.3 0 0 1-4-10 15.3 15.3 0 0 1 4-10z") }

    val StarFilled: ImageVector by lazy { filled("StarFilled", "M12 2l3.09 6.26L22 9.27l-5 4.87 1.18 6.88L12 17.77l-6.18 3.25L7 14.14 2 9.27l6.91-1.01z") }
    val Pause: ImageVector by lazy { filled("Pause", "M6 4h4v16H6zM14 4h4v16h-4z") }
    val Prev: ImageVector by lazy {
        ImageVector.Builder("Prev", 24.dp, 24.dp, 24f, 24f).apply {
            addPath(pathData = addPathNodes("m19 4-10 8 10 8z"), fill = SolidColor(Color.White))
            addPath(pathData = addPathNodes("M5 5v14"), stroke = SolidColor(Color.White), strokeLineWidth = 2f, strokeLineCap = StrokeCap.Round)
        }.build()
    }
    val List: ImageVector by lazy { icon("List", "M8 6h13M8 12h13M8 18h13M3 6h.01M3 12h.01M3 18h.01") }
    val Rewind: ImageVector by lazy { icon("Rewind", "M3 12a9 9 0 1 0 9-9 9.75 9.75 0 0 0-6.74 2.74L3 8", "M3 3v5h5") }
    val Forward: ImageVector by lazy { icon("Forward", "M21 12a9 9 0 1 1-9-9c2.52 0 4.93 1 6.74 2.74L21 8", "M21 3v5h-5") }
    val Gauge: ImageVector by lazy { icon("Gauge", "m12 14 4-4", "M3.34 19a10 10 0 1 1 17.32 0") }
    // буквы HD по центру рамки: раньше справа внутри было меньше места, чем слева
    val Quality: ImageVector by lazy { icon("Quality", "M5,5h14a2,2 0 0 1 2,2v10a2,2 0 0 1 -2,2h-14a2,2 0 0 1 -2,-2v-10a2,2 0 0 1 2,-2z", "M6.25 9v6M10.25 9v6M6.25 12h4M13.25 9v6h1.5a2.5 2.5 0 0 0 0-6z") }
    val Frame: ImageVector by lazy { icon("Frame", "M8 3H5a2 2 0 0 0-2 2v3m18 0V5a2 2 0 0 0-2-2h-3m0 18h3a2 2 0 0 0 2-2v-3M3 16v3a2 2 0 0 0 2 2h3") }
    // ── Этап 3: аккаунт ──
    val HeartFilled: ImageVector by lazy { filled("HeartFilled", "M19 14c1.49-1.46 3-3.21 3-5.5A5.5 5.5 0 0 0 16.5 3c-1.76 0-3 .5-4.5 2-1.5-1.5-2.74-2-4.5-2A5.5 5.5 0 0 0 2 8.5c0 2.3 1.5 4.05 3 5.5l7 7Z") }
    val Bookmark: ImageVector by lazy { icon("Bookmark", "m19 21-7-4-7 4V5a2 2 0 0 1 2-2h10a2 2 0 0 1 2 2v16z") }
    val Logout: ImageVector by lazy { icon("Logout", "M9 21H5a2 2 0 0 1-2-2V5a2 2 0 0 1 2-2h4", "m16 17 5-5-5-5", "M21 12H9") }
    val Clock: ImageVector by lazy { icon("Clock", circle(12f, 12f, 10f), "M12 6v6l4 2") }

    // ── Этап 2: каталог, поиск, клавиатура, команда ──
    val Shuffle: ImageVector by lazy { icon("Shuffle", "M2 18h1.4c1.3 0 2.5-.6 3.3-1.7l6.1-8.6c.7-1.1 2-1.7 3.3-1.7H22", "m18 2 4 4-4 4", "M2 6h1.9c1.5 0 2.9.9 3.6 2.2", "M22 18h-5.9c-1.3 0-2.6-.7-3.3-1.8l-.5-.8", "m18 14 4 4-4 4") }
    val History: ImageVector by lazy { icon("History", "M3 12a9 9 0 1 0 9-9 9.75 9.75 0 0 0-6.74 2.74L3 8", "M3 3v5h5", "M12 7v5l4 2") }
    val Backspace: ImageVector by lazy { icon("Backspace", "M10 5a2 2 0 0 0-1.344.519l-6.328 5.74a1 1 0 0 0 0 1.481l6.328 5.741A2 2 0 0 0 10 19h10a2 2 0 0 0 2-2V7a2 2 0 0 0-2-2z", "m12 9 6 6", "m18 9-6 6") }
    val Keyboard: ImageVector by lazy { icon("Keyboard", "M4,4h16a2,2 0 0 1 2,2v12a2,2 0 0 1 -2,2h-16a2,2 0 0 1 -2,-2v-12a2,2 0 0 1 2,-2z", "M10 8h.01M12 12h.01M14 8h.01M16 12h.01M18 8h.01M6 8h.01M7 16h10M8 12h.01") }
    val Mic: ImageVector by lazy { icon("Mic", "M12,2a3,3 0 0 1 3,3v7a3,3 0 0 1 -6,0v-7a3,3 0 0 1 3,-3z", "M19 10v2a7 7 0 0 1-14 0v-2", "M12 19v3") }
    val MicOff: ImageVector by lazy { icon("MicOff", "M2 2l20 20", "M18.89 13.23A7.12 7.12 0 0 0 19 12v-2", "M5 10v2a7 7 0 0 0 12 5", "M15 9.34V5a3 3 0 0 0-5.68-1.33", "M9 9v3a3 3 0 0 0 5.12 2.12", "M12 19v3") }
    val Users: ImageVector by lazy { icon("Users", "M16 21v-2a4 4 0 0 0-4-4H6a4 4 0 0 0-4 4v2", circle(9f, 7f, 4f), "M22 21v-2a4 4 0 0 0-3-3.87", "M16 3.13a4 4 0 0 1 0 7.75") }
    val Filter: ImageVector by lazy { icon("Filter", "M3 6h18", "M7 12h10", "M10 18h4") }
    val Sort: ImageVector by lazy { icon("Sort", "m21 16-4 4-4-4", "M17 20V4", "m3 8 4-4 4 4", "M7 4v16") }
    val Phone: ImageVector by lazy { icon("Phone", "M7,2h10a2,2 0 0 1 2,2v16a2,2 0 0 1 -2,2h-10a2,2 0 0 1 -2,-2v-16a2,2 0 0 1 2,-2z", "M12 18h.01") }
    val Eye: ImageVector by lazy { icon("Eye", "M2.062 12.348a1 1 0 0 1 0-.696 10.75 10.75 0 0 1 19.876 0 1 1 0 0 1 0 .696 10.75 10.75 0 0 1-19.876 0", circle(12f, 12f, 3f)) }
    val EyeOff: ImageVector by lazy { icon("EyeOff", "M10.733 5.076a10.744 10.744 0 0 1 11.205 6.575 1 1 0 0 1 0 .696 10.747 10.747 0 0 1-1.444 2.49", "M14.084 14.158a3 3 0 0 1-4.242-4.242", "M17.479 17.499a10.75 10.75 0 0 1-15.417-5.151 1 1 0 0 1 0-.696 10.75 10.75 0 0 1 4.446-5.143", "m2 2 20 20") }
    val Shift: ImageVector by lazy { icon("Shift", "M9 18v-6H5l7-7 7 7h-4v6H9z") }
    val ShiftLocked: ImageVector by lazy { filled("ShiftLocked", "M8 18v-5H3.6L12 4.2l8.4 8.8H16v5zM8 20h8v2H8z") }
    val Video: ImageVector by lazy { icon("Video", "M2.5 17a24.12 24.12 0 0 1 0-10 2 2 0 0 1 1.4-1.4 49.56 49.56 0 0 1 16.2 0A2 2 0 0 1 21.5 7a24.12 24.12 0 0 1 0 10 2 2 0 0 1-1.4 1.4 49.55 49.55 0 0 1-16.2 0A2 2 0 0 1 2.5 17", "m10 15 5-3-5-3z") }
    val Layers: ImageVector by lazy { icon("Layers", "M12.83 2.18a2 2 0 0 0-1.66 0L2.6 6.08a1 1 0 0 0 0 1.83l8.58 3.91a2 2 0 0 0 1.66 0l8.58-3.9a1 1 0 0 0 0-1.83Z", "m22 17.65-9.17 4.16a2 2 0 0 1-1.66 0L2 17.65", "m22 12.65-9.17 4.16a2 2 0 0 1-1.66 0L2 12.65") }
}
