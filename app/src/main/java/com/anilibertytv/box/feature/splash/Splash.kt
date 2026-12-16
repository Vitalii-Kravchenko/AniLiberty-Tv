package com.anilibertytv.box.feature.splash

import com.anilibertytv.box.R
import androidx.compose.ui.res.stringResource
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import com.anilibertytv.box.core.designsystem.AppColors
import com.anilibertytv.box.core.designsystem.Inter
import com.anilibertytv.box.core.designsystem.Montserrat
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** Тайминги заставки, мс (PLAN §4.1) — те же, что в design/splash.html. */
object SplashMotion {
    val arc = 0 to 620
    val a = 160 to 560
    val l = 300 to 700
    val glow = 420 to 1100
    val shift = 640 to 1040
    val letters = 700 to 1060
    const val LETTER_STEP = 28
    const val LETTER_DUR = 260
    val tag = 980 to 1260
    const val MIN_SHOW = 1300
    const val BAR_AFTER = 1500
    const val STATUS_AFTER = 3000
    const val GIVE_UP = 8000
    const val EXIT = 520
    /** Повторный запуск: всё в 1,8 раза быстрее (~0,7 с). */
    const val FAST = 0.55f

    val std: Easing = CubicBezierEasing(0.2f, 0f, 0f, 1f)
    val dec: Easing = CubicBezierEasing(0f, 0f, 0f, 1f)
    val acc: Easing = CubicBezierEasing(0.3f, 0f, 1f, 1f)
    val emph: Easing = CubicBezierEasing(0.05f, 0.7f, 0.1f, 1f)
}

// Логотип сайта («AL» в круге), viewBox 1174 × 1174: дуга, «A» и «L» — отдельные контуры
private const val VIEW = 1174f
private const val ARC = "M587 0c83.2.1 165.5 17.8 241.3 52.1 75.8 34.3 143.5 84.2 198.5 146.7 55.1 62.4 96.2 135.8 120.7 215.3s31.8 163.3 21.5 245.9c0 5-4 9-9 9h-67c-6 0-11-6-10-12 20.8-146.3-24-294.3-122.5-404.5C862.1 142.4 720 81.3 572.3 85.6 424.6 90 286.3 159.3 194.5 275 102.7 390.8 66.6 541.2 96 686l-1 7-47 81c-5 7-15 6-18-2C.5 683.8-7.6 589.8 6.4 497.8c14-91.9 49.6-179.2 104.1-254.7 54.4-75.4 126-136.8 208.9-179.1C402.2 21.7 494-.2 587 0z"
private const val LETTER_A = "M422 240c4-7 14-7 18 0l360 624c4 7-1 15-8 15H628c-4 0-7-2-9-5l-43-75c-2-3-5-5-9-5H373c-7 0-12-8-8-15l65-113c1-3 5-5 8-5h41c7 0 12-8 8-15l-47-83c-4-7-14-7-18 0L211 929v1l-23 39-1 1-10 19c-4 6-12 7-16 2-36-38-67-82-92-128-2-3-2-7 0-10l10-19 2-2v-1z"
private const val LETTER_L = "M698 245c0-7 8-12 14-9l169 77c4 2 6 6 6 9v395c0 6 4 10 10 10h248c6 0 11 6 9 12-25.3 94.2-73.6 180.7-140.7 251.5-67.1 70.9-150.8 123.9-243.5 154.2-92.7 30.4-191.5 37.2-287.5 19.8-96-17.4-186.2-58.5-262.3-119.5-3-3-4-8-2-12l34-58c3-5 10-7 15-3 51.5 43.1 111.1 75.4 175.4 94.9 64.2 19.6 131.7 25.9 198.5 18.7 66.7-7.2 131.4-27.8 190-60.5 58.6-32.8 110-77 151.1-130.1 5-7 1-16-8-16h-93c-4 0-7-2-9-5L699 574l-1-5z"

private fun parse(d: String): Path = PathParser().parsePathString(d).toPath()

/** Доля пройденного отрезка [start, start+dur] с кривой. */
private fun seg(t: Float, start: Float, dur: Float, easing: Easing): Float =
    if (dur <= 0f) (if (t >= start) 1f else 0f) else easing.transform(((t - start) / dur).coerceIn(0f, 1f))

private fun lerp(a: Float, b: Float, f: Float) = a + (b - a) * f

/**
 * Анимированная заставка (§4.1). Рисуется одним Canvas поверх главной: все значения читаются
 * в фазе рисования, перекомпозиций нет. Размеры в dp и не зависят от fontScale, центр — от
 * реальной ширины окна (21:9, DCI). Логотип приземляется на значок бокового меню [target]
 * (его границы в px из раскладки), поэтому садится точно при любых полях экрана и плотности.
 *
 * [ready] — главная загрузила данные и уже нарисована; [fast] — повторный запуск;
 * [onIntroDone] — вступление доиграно, под заставкой можно собирать главную.
 */
@Composable
fun SplashOverlay(fast: Boolean, ready: Boolean, target: Rect?, onFinished: () -> Unit, onIntroDone: () -> Unit = {}) {
    val k = if (fast) SplashMotion.FAST else 1f
    val time = remember { Animatable(0f) }
    val exit = remember { Animatable(0f) }
    var waitingMs by remember { mutableLongStateOf(0L) }
    val readyNow by rememberUpdatedState(ready)
    val finish by rememberUpdatedState(onFinished)
    val introDone by rememberUpdatedState(onIntroDone)

    LaunchedEffect(Unit) {
        val minShow = SplashMotion.MIN_SHOW * k
        time.animateTo(minShow, tween(minShow.toInt(), easing = LinearEasing))
        // вступление доиграно: теперь главная может собираться под неподвижной заставкой
        introDone()
        // анимация запуск не задерживает: дальше ждём только данные, не дольше 8 с
        val started = System.currentTimeMillis()
        withTimeoutOrNull((SplashMotion.GIVE_UP - minShow).toLong()) {
            coroutineScope {
                val ticker = launch {
                    while (true) {
                        waitingMs = System.currentTimeMillis() - started + minShow.toLong()
                        delay(100)
                    }
                }
                snapshotFlow { readyNow }.first { it }
                ticker.cancel()
            }
        }
        exit.animateTo(SplashMotion.EXIT.toFloat(), tween(SplashMotion.EXIT, easing = LinearEasing))
        finish()
    }

    val density = LocalDensity.current
    val measurer = rememberTextMeasurer()
    val tagText = stringResource(R.string.splash_tagline)
    val statusText = stringResource(R.string.splash_connecting)
    val paths = remember { Triple(parse(ARC), parse(LETTER_A), parse(LETTER_L)) }
    val boundsA = remember(paths) { paths.second.getBounds() }
    val boundsL = remember(paths) { paths.third.getBounds() }
    // размеры текста в dp: на любом fontScale заставка одинаковая
    val wordStyle = remember(density) {
        TextStyle(fontFamily = Montserrat, fontWeight = FontWeight.ExtraBold, fontSize = with(density) { 58.dp.toSp() }, letterSpacing = (-0.01).em, color = Color.White)
    }
    val tagStyle = remember(density) { TextStyle(fontFamily = Inter, fontSize = with(density) { 17.dp.toSp() }, color = AppColors.Faint) }
    val statusStyle = remember(density) { TextStyle(fontFamily = Inter, fontSize = with(density) { 14.dp.toSp() }, color = AppColors.Faint) }
    val word = remember(wordStyle) { measurer.measure("AniLiberty", wordStyle) }
    val letters = remember(wordStyle) { "AniLiberty".map { measurer.measure(it.toString(), wordStyle) } }
    val tag = remember(tagStyle, tagText) { measurer.measure(tagText, tagStyle) }
    val status = remember(statusStyle, statusText) { measurer.measure(statusText, statusStyle) }
    val bar = rememberInfiniteTransition(label = "bar")
    val barPos by bar.animateFloat(0f, 1f, infiniteRepeatable(tween(1100), RepeatMode.Restart), label = "barPos")

    Canvas(Modifier.fillMaxSize()) {
        val t = time.value / k
        val x = exit.value
        val X = SplashMotion.EXIT.toFloat()
        val dp = density.density
        val cx = size.width / 2
        val cy = size.height / 2

        // главная проявляется под заставкой
        val home = seg(x, X * 0.3f, X * 0.7f, SplashMotion.dec)
        drawRect(AppColors.Bg.copy(alpha = 1f - home))

        // раскладка: логотип 120 dp, зазор 26 dp, надпись; всё по центру окна
        val logo = 120 * dp
        val gap = 26 * dp
        val total = logo + gap + word.size.width
        val lx = cx - total / 2 + logo / 2
        val shiftFull = lx - cx
        val pShift = seg(t, SplashMotion.shift.first.toFloat(), (SplashMotion.shift.second - SplashMotion.shift.first).toFloat(), SplashMotion.std)
        val shiftNow = shiftFull * pShift
        val textOut = seg(x, 0f, 180f, SplashMotion.acc)

        // свечение
        val (g0, g1) = SplashMotion.glow
        val gp = ((t - g0) / (g1 - g0)).coerceIn(0f, 1f)
        val glowAlpha = (if (t < g0) 0f else if (gp < 0.55f) SplashMotion.std.transform(gp / 0.55f) else lerp(1f, 0.55f, SplashMotion.std.transform((gp - 0.55f) / 0.45f))) *
            (1f - seg(x, 0f, 260f, SplashMotion.acc))
        val glowScale = if (gp < 0.55f) lerp(0.7f, 1f, SplashMotion.std.transform(gp / 0.55f)) else 1f
        if (glowAlpha > 0f) {
            val r = 225 * dp * glowScale
            val c = Offset(cx + shiftNow, cy)
            drawCircle(
                Brush.radialGradient(
                    0f to AppColors.Brand.copy(alpha = 0.30f), 0.55f to AppColors.Brand.copy(alpha = 0.08f), 1f to Color.Transparent,
                    center = c, radius = r,
                ),
                radius = r, center = c, alpha = glowAlpha,
            )
        }

        // надпись и слоган едут вместе с логотипом, расстояние до «L» всё время 26 dp
        val wx = lx + logo / 2 + gap - shiftFull * (1 - pShift)
        val wordTop = cy - 35 * dp
        letters.forEachIndexed { i, l ->
            val start = SplashMotion.letters.first + i * SplashMotion.LETTER_STEP
            val a = seg(t, start.toFloat(), SplashMotion.LETTER_DUR.toFloat(), SplashMotion.dec) * (1f - textOut)
            val px = word.getHorizontalPosition(i, true)
            if (a > 0f) {
                drawText(l, topLeft = Offset(wx + px - 7 * dp * (1 - a) - 12 * dp * textOut, wordTop), alpha = a)
            }
        }
        val tagA = seg(t, SplashMotion.tag.first.toFloat(), (SplashMotion.tag.second - SplashMotion.tag.first).toFloat(), SplashMotion.dec) * (1f - textOut)
        if (tagA > 0f) drawText(tag, topLeft = Offset(wx + 3 * dp - 12 * dp * textOut, cy + 32 * dp + 5 * dp * (1 - tagA)), alpha = tagA)

        // медленная сеть: индикатор с 1,5 с и строка статуса с 3 с
        val wait = waitingMs.toFloat()
        val barA = seg(wait, SplashMotion.BAR_AFTER.toFloat(), 200f, SplashMotion.std) * (1f - textOut)
        if (barA > 0f) {
            val w = 180 * dp
            val h = 4 * dp
            val top = cy + 100 * dp
            val left = cx - w / 2
            drawRoundRect(Color.White.copy(alpha = 0.10f), Offset(left, top), Size(w, h), CornerRadius(h / 2), alpha = barA)
            clipPath(Path().apply { addRoundRect(androidx.compose.ui.geometry.RoundRect(left, top, left + w, top + h, CornerRadius(h / 2))) }) {
                val seg = 60 * dp
                drawRoundRect(AppColors.Brand, Offset(left - seg + (w + seg) * barPos, top), Size(seg, h), CornerRadius(h / 2), alpha = barA)
            }
        }
        val statusA = seg(wait, SplashMotion.STATUS_AFTER.toFloat(), 250f, SplashMotion.std) * (1f - textOut)
        if (statusA > 0f) drawText(status, topLeft = Offset(cx - status.size.width / 2, cy + 118 * dp), alpha = statusA)

        // логотип: в конце — на месте значка бокового меню, тем же размером и скруглением
        val badge = target ?: Rect(Offset(18 * dp, 27 * dp), Size(36 * dp, 36 * dp))
        val badgeGlyph = badge.width * 0.72f
        val sEnd = badgeGlyph / logo
        val fly = seg(x, 0f, X, SplashMotion.emph)
        val lcx = lerp(cx + shiftNow, badge.center.x, fly)
        val lcy = lerp(cy, badge.center.y, fly)
        val scale = lerp(1f, sEnd, fly)
        val toWhite = seg(x, X * 0.45f, X * 0.4f, SplashMotion.std)

        // красный квадрат значка проявляется во второй половине полёта
        val sqA = seg(x, X * 0.45f, X * 0.55f, SplashMotion.dec)
        if (sqA > 0f) {
            // в конце полёта (scale = sEnd) квадрат ровно равен значку меню
            val side = badge.width / sEnd * scale * lerp(0.4f, 1f, sqA)
            val radius = side * 0.28f
            drawRoundRect(AppColors.Brand, Offset(lcx - side / 2, lcy - side / 2), Size(side, side), CornerRadius(radius), alpha = sqA)
        }

        val unit = logo * scale / VIEW
        withTransform({
            translate(lcx - logo * scale / 2, lcy - logo * scale / 2)
            scale(unit, unit, Offset.Zero)
        }) {
            drawLogo(paths, boundsA, boundsL, t, AppColors.Brand, 1f - toWhite)
            if (toWhite > 0f) drawLogo(paths, boundsA, boundsL, t, Color.White, toWhite)
        }
    }
}

private fun DrawScope.drawLogo(
    paths: Triple<Path, Path, Path>,
    boundsA: Rect,
    boundsL: Rect,
    t: Float,
    color: Color,
    alpha: Float,
) {
    if (alpha <= 0f) return
    val (arc, a, l) = paths
    // дуга «рисуется» по часовой стрелке от −110° (как conic-gradient в splash.html)
    val sweep = 360f * seg(t, SplashMotion.arc.first.toFloat(), (SplashMotion.arc.second - SplashMotion.arc.first).toFloat(), SplashMotion.dec)
    if (sweep > 0f) {
        val wedge = Path().apply {
            moveTo(VIEW / 2, VIEW / 2)
            arcTo(Rect(-VIEW, -VIEW, 2 * VIEW, 2 * VIEW), -200f, sweep.coerceAtMost(359.99f), false)
            close()
        }
        if (sweep >= 359.99f) drawPath(arc, color, alpha = alpha) else clipPath(wedge) { drawPath(arc, color, alpha = alpha) }
    }
    // «A» поднимается снизу, «L» въезжает справа
    val pa = seg(t, SplashMotion.a.first.toFloat(), (SplashMotion.a.second - SplashMotion.a.first).toFloat(), SplashMotion.emph)
    if (pa > 0f) translate(0f, boundsA.height * 0.18f * (1 - pa)) { drawPath(a, color, alpha = alpha * pa) }
    val pl = seg(t, SplashMotion.l.first.toFloat(), (SplashMotion.l.second - SplashMotion.l.first).toFloat(), SplashMotion.emph)
    if (pl > 0f) translate(boundsL.width * 0.14f * (1 - pl), 0f) { drawPath(l, color, alpha = alpha * pl) }
}
