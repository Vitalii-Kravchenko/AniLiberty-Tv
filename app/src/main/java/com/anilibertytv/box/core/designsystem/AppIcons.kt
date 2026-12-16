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
    val ChevronRight: ImageVector by lazy { icon("ChevronRight", "M9 18l6-6-6-6") }
    val Alert: ImageVector by lazy { icon("Alert", "M10.3 3.9 1.8 18a2 2 0 0 0 1.7 3h17a2 2 0 0 0 1.7-3L13.7 3.9a2 2 0 0 0-3.4 0z", "M12 9v4M12 17h.01") }
    val Download: ImageVector by lazy { icon("Download", "M21 15v4a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2v-4M7 10l5 5 5-5M12 15V3") }
    val Check: ImageVector by lazy { icon("Check", "M20 6 9 17l-5-5") }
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
    val Quality: ImageVector by lazy { icon("Quality", "M5,5h14a2,2 0 0 1 2,2v10a2,2 0 0 1 -2,2h-14a2,2 0 0 1 -2,-2v-10a2,2 0 0 1 2,-2z", "M7 9v6M11 9v6M7 12h4M14 9v6h1.5a2.5 2.5 0 0 0 0-6z") }
    val Frame: ImageVector by lazy { icon("Frame", "M8 3H5a2 2 0 0 0-2 2v3m18 0V5a2 2 0 0 0-2-2h-3m0 18h3a2 2 0 0 0 2-2v-3M3 16v3a2 2 0 0 0 2 2h3") }
    val Clock: ImageVector by lazy { icon("Clock", circle(12f, 12f, 10f), "M12 6v6l4 2") }
}
