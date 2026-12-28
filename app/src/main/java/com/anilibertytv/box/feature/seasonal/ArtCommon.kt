package com.anilibertytv.box.feature.seasonal

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

// Общее для всех времён года: ветка сверху, холмы внизу, тень, тёплый свет. Числа — из макета design/seasons.html.

internal const val PIf = PI.toFloat()

/** Высота полосы внизу: на экранах и на заставках. Выше [SCENE] — уже сценка с фонарём и зверьком. */
internal const val LOW = 40f
internal const val SAVER_LOW = 46f
internal const val SPLASH_LOW = 170f
private const val SCENE = 90f
internal fun scene(h: Float) = h > SCENE

/** Конец веточки: где он, висит ли над меню (там ветка короче — логотип не задет) и случайное число. */
internal class Tip(val x: Float, val y: Float, val low: Boolean, val q: Float)

/** Ветка вдоль верхнего края. */
internal fun Pen.branch(seed: Int, dark: String, light: String, leafy: Pen.(List<Tip>, Dice) -> Unit) = at {
    val r = Dice(seed + take * 17)
    fun yAt(x: Float) = 3 + 5 * sin(x * .0061f + 1) + 3 * sin(x * .017f)
    fun bough(width: Float, color: String, shift: Float) {
        stroke(color, width)
        begin()
        var x = -20f
        while (x <= w + 20) { line(x, yAt(x) + shift); x += 16 }
        stroke()
    }
    roundCaps()
    shadow("rgba(0,0,0,.45)", 7f, 3f)
    bough(9f, dark, 0f)
    val tips = mutableListOf<Tip>()
    var x = -6f
    while (x < w + 15) {
        val low = x < 160
        val len = (if (low) 6 else 12) + r() * (if (low) 9 else 24)
        val d = (r() - .5f) * 44
        val y = yAt(x)
        stroke(dark, 3.4f)
        begin(); move(x, y); quad(x + d * .15f, y + len * .7f, x + d, y + len); stroke()
        tips += Tip(x + d, y + len, low, r())
        x += 34 + r() * 34
    }
    noShadow()
    bough(2.4f, light, -1.6f)
    leafy(tips, r)
}

/** Верх ближнего холма над нижним краем. На заставке под фонарём, зверьком и вторым предметом — ровная площадка. */
internal fun Pen.nearTop(h: Float, x: Float): Float {
    val y = wave(h, x)
    if (!scene(h)) return y
    fun seat(at: Float, half: Float, y: Float): Float {
        val k = QuietMap.smooth(1 - (abs(x - at) - half) / (half * .9f + 60))
        return if (k <= 0) y else y + (wave(h, at).coerceIn(h * .34f, h * .5f) - y) * k
    }
    return seat(rx, 50f, seat(SX, 40f, seat(LX, 96f, y)))
}

private fun Pen.wave(h: Float, x: Float) = (4 + shift).let { p -> h * .42f + h * .24f * (.6f * sin(x * .0058f + p) + .4f * sin(x * .0058f * 2.3f + p * 2)) }

/** Самое ровное место для предмета шириной 2 × [half] не дальше [reach] от x: на склоне он или висит краем, или тонет. */
internal fun Pen.flattest(low: Float, x: Float, half: Float, reach: Float): Float {
    fun tilt(at: Float) = abs(nearTop(low, at + half) - nearTop(low, at - half)) + abs(nearTop(low, at) * 2 - nearTop(low, at + half) - nearTop(low, at - half)) * .5f
    var best = x
    var score = tilt(x)
    var d = 6f
    while (d <= reach) {
        // чуть дороже за каждый шаг: без нужды предмет не сдвигается
        for (at in floatArrayOf(x - d, x + d)) (tilt(at) + d * .02f).let { if (it < score) { score = it; best = at } }
        d += 6
    }
    return best
}

/** Сдвиг холмов: у каждого вида свои вершины и ложбины. */
private val Pen.shift: Float get() = take * 1.9f

private fun Pen.hill(base: Float, amp: Float, f: Float, ph: Float, colors: Pair<String, String>, a: Float) = at {
    alpha(a)
    begin(); move(0f, h)
    var x = 0f
    while (x <= w + 8) { line(x, h - base - amp * (.6f * sin(x * f + ph) + .4f * sin(x * f * 2.3f + ph * 2))); x += 8 }
    line(w + 8, h); close()
    fill(linear(0f, h - base - amp, 0f, h, 0f to colors.first, 1f to colors.second)); fill()
}

internal fun Pen.farHill(h: Float, c: Pair<String, String>) = hill(h * .68f, h * .3f, .0042f, 1.1f + shift * 1.3f, c, .92f)
internal fun Pen.nearHill(low: Float, c: Pair<String, String>) = at {
    begin(); move(0f, h)
    var x = 0f
    while (x <= w + 8) { line(x, h - nearTop(low, x)); x += 8 }
    line(w + 8, h); close()
    fill(linear(0f, h - low * .66f, 0f, h, 0f to c.first, 1f to c.second)); fill()
}

/** Дальний холм, потом предметы, потом ближний: предметы стоят В снегу, лепестках и листьях, а не поверх них. */
internal inline fun Pen.hills(h: Float, back: Pair<String, String>, front: Pair<String, String>, noinline cover: Cover? = null, things: Pen.() -> Unit) {
    farHill(h, back)
    things()
    nearHill(h, front)
    settle(h, front, cover)
}

/** Низ предмета шириной 2 × [half]: ниже самой низкой точки холма под ним — край нигде не висит. */
internal fun Pen.groundY(low: Float, x: Float, half: Float = 14f, sink: Float = min(10f, low * .05f + 3)): Float {
    var y = 0f
    var u = -half
    while (u <= half) { y = max(y, h - nearTop(low, x + u)); u += 4 }
    return y + sink
}

/** Мягкая тень на ближнем холме у основания предмета. */
internal fun Pen.shade(low: Float, x: Float, half: Float, rgb: String, a: Float) = at {
    begin(); move(x - half * 2, h)
    var u = -half * 2
    while (u <= half * 2) { line(x + u, h - nearTop(low, x + u)); u += 4 }
    line(x + half * 2, h)
    clip()
    translate(x, h - nearTop(low, x)); scale(1f, min(.34f, low * .1f / half))
    fill(radial(0f, 0f, half * .2f, half * 1.5f, 0f to "rgba($rgb,$a)", 1f to "rgba($rgb,0)")); circle(0f, 0f, half * 1.5f)
}

/** Чем присыпано основание предмета в точке x, в полосе шириной 2 × half: лепестки, листья. */
internal typealias Cover = Pen.(x: Float, half: Float) -> Unit

/**
 * Предметы врастают в ближний холм: у каждого тень и свой намёт перед основанием — того же цвета, что холм,
 * поэтому шва нет, — а сверху [cover]. Без этого фигурки срезаны ровной линией и смотрятся наклейками.
 */
internal fun Pen.settle(low: Float, front: Pair<String, String>, cover: Cover? = null) {
    for (s in shades) {
        shade(low, s.x, s.half, s.tint, .42f)
        bank(low, s.x, s.half, front)
        cover?.invoke(this, s.x, s.half)
    }
    shades.clear()
}

private fun Pen.bank(low: Float, x: Float, half: Float, c: Pair<String, String>) = at {
    val up = min(3.2f + low * .022f, half * .18f + .4f)
    val wide = half * 1.7f
    val n = 28
    fill(linear(0f, h - low * .66f, 0f, h, 0f to c.first, 1f to c.second))
    begin(); move(x - wide, h - nearTop(low, x - wide) + 3)
    for (k in 0..n) {
        val u = -wide + wide * 2 * k / n
        val e = cos(u / wide * PIf / 2).let { it * it }
        // намёт неровный: у каждого места своя волна
        line(x + u, h - nearTop(low, x + u) + .5f - up * e * (1 + .28f * sin(u * .19f + x)))
    }
    line(x + wide, h - nearTop(low, x + wide) + 3); close(); fill()
}

/** На заставке слева тёплый свет, справа зверёк. */
internal const val LX = 205f
/** Место второго предмета. */
internal const val SX = 500f
internal val Pen.rx: Float get() = w - 320

/** Тёплый свет вокруг огня. Рисуется отдельной картинкой: в «Полных» он мерцает. */
internal fun Pen.warm(x: Float, y: Float, r: Float) = at {
    glow(); alpha(.34f)
    fill(radial(x, y, 4f, r, 0f to "#c9762a", 1f to "rgba(201,118,42,0)")); circle(x, y, r)
}

internal fun fireGlow(x: Float, y: Float, r: Float) = radial(x, y, 1f, r, 0f to "#fff3c4", .5f to "#ffc062", 1f to "#e07a2c")

internal enum class Pet { Cat, Frog, Tanuki }

/** Зверёк: одна фигурка и одно выражение на все времена года, отличаются окрас и уши. */
internal fun Pen.critter(x: Float, y: Float, s: Float, pet: Pet) = at(x, y, sx = s) {
    val coat = when (pet) {
        Pet.Cat -> "#fffaf2" to "#d9c9ba"
        Pet.Frog -> "#a5dc74" to "#4f9a45"
        Pet.Tanuki -> "#b98456" to "#74482b"
    }
    fun ball(cx: Float, cy: Float, rx: Float, ry: Float, c: Pair<String, String> = coat) {
        fill(radial(cx - rx * .35f, cy - ry * .4f, 1f, max(rx, ry) * 1.35f, 0f to c.first, 1f to c.second)); ellipse(cx, cy, rx, ry)
    }
    fun ear(q: Float, c: String, z: Float) {
        fill(c); begin(); move(q * (22 - z), -56 - z); line(q * (19 - z * .3f), -81 + z * 1.6f); line(q * (4 + z), -68 - z * .2f); close(); fill()
    }
    val sides = floatArrayOf(-1f, 1f)
    roundCaps()
    if (pet == Pet.Cat) { stroke("#e8a45c", 8f); begin(); move(18f, -6f); quad(40f, -8f, 35f, -28f); stroke() }
    if (pet == Pet.Tanuki) { ball(28f, -12f, 16f, 10f); fill("#4a2c1b"); ellipse(38f, -15f, 6.5f, 7f) }
    ball(0f, -18f, 24f, 23f)
    if (pet != Pet.Cat) ball(0f, -15f, 15f, 16f, if (pet == Pet.Frog) "#f4fbd9" to "#cfe6a4" else "#fbeed6" to "#dfc29a")
    for (q in sides) when (pet) {
        Pet.Cat -> { ear(q, if (q < 0) "#e8a45c" else "#5b4a44", 0f); ear(q, "#f7b9b4", 4f) }
        Pet.Tanuki -> ball(q * 17, -70f, 8f, 8f, "#74482b" to "#4a2c1b")
        Pet.Frog -> ball(q * 12, -70f, 9f, 9f)
    }
    ball(0f, -54f, if (pet == Pet.Frog) 26f else 24f, if (pet == Pet.Frog) 18f else 20f)
    if (pet == Pet.Cat) at {
        begin(); oval(0f, -54f, 24f, 20f); clip()
        fill("#e8a45c"); ellipse(-17f, -68f, 14f, 12f, .4f)
        fill("#5b4a44"); ellipse(18f, -69f, 12f, 10f, -.4f)
    }
    if (pet == Pet.Tanuki) {
        fill("#4a2c1b"); for (q in sides) ellipse(q * 10, -54f, 8.5f, 6.5f, q * .5f)
        ball(0f, -46f, 8f, 6f, "#fbeed6" to "#ecd4b0")
    }
    val tanuki = pet == Pet.Tanuki
    val ey = if (pet == Pet.Frog) -70f else -56f
    val ex = if (pet == Pet.Frog) 12f else 9f
    for (q in sides) {
        fill("rgba(255,120,120,.5)"); ellipse(q * 16, -47f, 4.2f, 2.7f)
        fill(if (tanuki) "#fff" else "#22201f"); ellipse(q * ex, ey, 3.4f, 4.2f)
        fill(if (tanuki) "#22201f" else "#fff"); circle(q * ex - (if (tanuki) 0f else 1.1f), ey - (if (tanuki) 0f else 1.6f), if (tanuki) 2.4f else 1.4f)
    }
    if (pet != Pet.Frog) { fill(if (pet == Pet.Cat) "#ef8f94" else "#22201f"); ellipse(0f, -49.5f, 2.6f, 1.9f) }
    stroke("#22201f", 2f)
    begin(); arc(0f, if (pet == Pet.Frog) -54f else -48f, if (pet == Pet.Frog) 7f else 4.6f, .3f, PIf - .3f); stroke()
    ball(-10f, -2f, 7f, 5f); ball(10f, -2f, 7f, 5f)
    when (pet) {
        Pet.Cat -> blossom(0f, -76f, 9f, .3f, .9f)
        Pet.Tanuki -> momiji(0f, -73f, 14f, .12f, k = 0)
        Pet.Frog -> {
            stroke("#4c8a45", 3f); begin(); move(24f, -14f); quad(38f, -50f, 28f, -88f); stroke()
            ball(-20f, -18f, 5f, 9f)
            fill("#7cc45e"); begin(); oval(14f, -92f, 38f, 12f, from = PIf, to = TAU)
            quad(38f, -88f, 27f, -92f); quad(14f, -87f, 2f, -92f); quad(-12f, -87f, -24f, -90f); close(); fill()
            stroke("rgba(30,90,40,.4)", 1.3f); for (u in floatArrayOf(-14f, 4f, 24f)) seg(15f, -103f, u, -91f)
        }
    }
}

/** Точка на окружности. */
internal fun px(a: Float, r: Float) = cos(a) * r
internal fun py(a: Float, r: Float) = sin(a) * r
