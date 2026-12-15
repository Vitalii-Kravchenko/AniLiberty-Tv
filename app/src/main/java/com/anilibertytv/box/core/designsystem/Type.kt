package com.anilibertytv.box.core.designsystem

import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.intl.LocaleList
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.anilibertytv.box.R

/** Вариативные шрифты: один файл, нужная жирность задаётся осью wght. */
private fun variable(res: Int, vararg weights: Int): FontFamily = FontFamily(
    weights.map { w ->
        Font(res, weight = FontWeight(w), variationSettings = FontVariation.Settings(FontVariation.weight(w)))
    },
)

val Inter: FontFamily = variable(R.font.inter, 400, 500, 600, 700)
val Montserrat: FontFamily = variable(R.font.montserrat, 700, 800)

/** Интерфейс на русском: правила переноса и типографики — русские, независимо от языка системы. */
private val Ru = LocaleList("ru")

/** Типографика (PLAN §3.2): Montserrat для заголовков, Inter для текста. */
object AppType {
    val Display = TextStyle(localeList = Ru, fontFamily = Montserrat, fontWeight = FontWeight.Bold, fontSize = 40.sp, lineHeight = 46.sp)
    val H1 = TextStyle(localeList = Ru, fontFamily = Montserrat, fontWeight = FontWeight.Bold, fontSize = 32.sp, lineHeight = 38.sp)
    val H2 = TextStyle(localeList = Ru, fontFamily = Montserrat, fontWeight = FontWeight.Bold, fontSize = 24.sp, lineHeight = 30.sp)
    val RowTitle = TextStyle(localeList = Ru, fontFamily = Montserrat, fontWeight = FontWeight.Bold, fontSize = 22.sp, lineHeight = 28.sp)
    val BodyL = TextStyle(localeList = Ru, fontFamily = Inter, fontWeight = FontWeight.Normal, fontSize = 18.sp, lineHeight = 26.sp)
    val Body = TextStyle(localeList = Ru, fontFamily = Inter, fontWeight = FontWeight.Normal, fontSize = 16.sp, lineHeight = 22.sp)
    val BodyStrong = Body.copy(fontWeight = FontWeight.SemiBold)
    val Caption = TextStyle(localeList = Ru, fontFamily = Inter, fontWeight = FontWeight.Normal, fontSize = 14.sp, lineHeight = 19.sp)
    val Overline = TextStyle(localeList = Ru, fontFamily = Inter, fontWeight = FontWeight.SemiBold, fontSize = 13.sp, lineHeight = 17.sp, letterSpacing = 0.06.em)
    val Label = TextStyle(localeList = Ru, fontFamily = Inter, fontWeight = FontWeight.Medium, fontSize = 16.sp, lineHeight = 20.sp)
}
