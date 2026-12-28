package com.anilibertytv.box.feature.seasonal

import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt

// Лето: вечерний фестиваль — фонарики, светлячки, ипомея (§16)

private val lampColors = listOf("#ff9a56" to "#d8502c", "#ffe0a0" to "#e79a3c", "#ff7c74" to "#c53243", "#fff3da" to "#dfae6a")

/** Бумажные фонарики четырёх видов: круглый, длинный, сплюснутый и длинный с полосой. */
internal const val LAMPS = 8

/** Висит из (0, 0). */
internal fun Pen.lamp(k: Int) {
    val (c, d) = lampColors[k % 4]
    // полуширина, полувысота
    val (rx, ry) = when ((k + k / 4) % 4) { 0 -> 19f to 16f; 1 -> 13.5f to 20f; 2 -> 22f to 12.5f; else -> 16f to 17f }
    val cy = 7 + ry
    val top = rx * .5f
    stroke("#2a2320", 2f); seg(0f, -2f, 0f, 5f)
    at { glow(); alpha(.38f); fill(radial(0f, cy, 4f, 46f, 0f to c, 1f to "rgba(0,0,0,0)")); circle(0f, cy, 46f) }
    fun body() { begin(); move(-top, cy - ry); curve(-rx * 1.18f, cy - ry * .7f, -rx * 1.18f, cy + ry * .7f, -top, cy + ry); line(top, cy + ry); curve(rx * 1.18f, cy + ry * .7f, rx * 1.18f, cy - ry * .7f, top, cy - ry); close() }
    fill(radial(0f, cy, 2f, max(rx, ry) * 1.12f, 0f to "#fffbe2", .4f to c, 1f to d)); body(); fill()
    if (k % 4 == 3 || k == 5) at { body(); clip(); fill("rgba(214,56,60,.75)"); fillBox(-30f, cy - 4, 60f, 8f) }
    stroke("rgba(110,40,20,.32)", 1.1f)
    for (i in -2..2) {
        val q = i * .36f
        begin(); oval(0f, cy + q * ry, rx * sqrt(max(0f, 1 - q * q)) * .97f, 2.4f, from = 0f, to = PIf); stroke()
    }
    fill("#2a2320"); fillBox(-top - .5f, cy - ry - 3, top * 2 + 1, 4.6f, 2f); fillBox(-top - .5f, cy + ry - 1.4f, top * 2 + 1, 4.6f, 2f)
    stroke(c, 1.6f); seg(0f, cy + ry + 3, 0f, cy + ry + 10)
}

internal fun Pen.lampString() = at {
    stroke("#3a2f2a", 3f)
    begin()
    for (g in lanternSwags(w)) { move(g.x, g.yAt(0f)); quad(g.x + g.w / 2, g.yAt(0f) + g.sag, g.x + g.w, g.yAt(1f)) }
    stroke()
}

/** Светлячок: середина в (0, 0). */
internal fun Pen.firefly(r: Float) {
    fill(radial(0f, 0f, 0f, r, 0f to "rgba(250,255,190,1)", .18f to "rgba(214,242,110,.75)", 1f to "rgba(150,210,60,0)")); circle(0f, 0f, r)
}

internal fun Pen.heart(x: Float, y: Float, s: Float, a: Float, c: String) = at(x, y, a) {
    fill(linear(0f, -s, 0f, s, 0f to c, 1f to "#2c6338"))
    begin(); move(0f, s); curve(-s * 1.25f, s * .1f, -s * .85f, -s * 1.05f, 0f, -s * .5f); curve(s * .85f, -s * 1.05f, s * 1.25f, s * .1f, 0f, s); fill()
    stroke("rgba(220,255,200,.35)", 1f); seg(0f, -s * .45f, 0f, s * .8f)
}

internal val asagaoColors = listOf("#7d8bff" to "#4c4fd8", "#b48cff" to "#7a45cf", "#6cc0ff" to "#2f7fd6")

/** Ипомея (асагао): летний цветок с синим краем и белой звездой. */
internal fun Pen.asagao(x: Float, y: Float, r: Float, c: Pair<String, String>, a: Float) = at(x, y, a) {
    fill(radial(0f, 0f, r * .08f, r, 0f to "#fffbe0", .26f to "#fff", .55f to c.first, 1f to c.second))
    begin(); for (i in 0..60) { val u = i / 60f * TAU; val q = r * (1 + .045f * cos(u * 5)); line(px(u, q), py(u, q)) }; close(); fill()
    noShadow()
    fill("rgba(255,255,255,.62)")
    for (i in 0..4) at(turn = i * TAU / 5) { begin(); move(-r * .13f, -r * .2f); line(0f, -r * .9f); line(r * .13f, -r * .2f); close(); fill() }
}

/** Трава внизу: дальняя, предметы, ближняя — тремя картинками: в «Полных» траву качает ветер. */
internal class Meadow(private val low: Float, take: Int) {
    private val big = scene(low)
    private val grass = low * (if (big) .68f else .82f)

    private val seed = take

    private fun Pen.blades(r: Dice, count: Int, k: Float, dark: String, light: String) {
        repeat((count * w / 1920).toInt()) {
            val x = r() * (w + 40) - 20
            val tall = grass * (k * (.55f + r() * .75f))
            val b = (r() - .5f) * tall * .7f
            val t = 2 + tall * .045f
            fill(linear(0f, h - tall, 0f, h, 0f to light, 1f to dark))
            begin(); move(x - t, h + 2); quad(x - t * .4f + b * .2f, h - tall * .6f, x + b, h - tall); quad(x + t * .6f + b * .25f, h - tall * .55f, x + t, h + 2); close(); fill()
        }
    }

    val back: Pen.() -> Unit = {
        fill(linear(0f, h - grass * 1.5f, 0f, h, 0f to "rgba(8,26,16,0)", 1f to "rgba(8,26,16,.85)")); fillBox(0f, h - grass * 1.5f, w, grass * 1.5f)
        blades(Dice(77 + take), 520, 1.25f, "#0a2415", "#255c35")
    }

    val things: Pen.() -> Unit = { if (big) { chochin(LX, h - 28, 1.35f); critter(rx, h - 38, 1.35f, Pet.Frog); things(low, SUMMER, 2, 560f, 1.3f) } else things(low, SUMMER, 5) }

    /** Где стоят фигурки: полевые цветы их не закрывают. */
    private fun Pen.taken(): List<Float> =
        (if (big) spots(low, SUMMER, 2, 560f, 1.3f) else spots(low, SUMMER, 5)).map { it.x }

    val front: Pen.() -> Unit = {
        val r = Dice(78 + take)
        val busy = taken()
        for (i in 0 until (26 * w / 1920).toInt()) {
            val x = 20 + i * 76 + r() * 40
            val tall = grass * (.75f + r() * .5f)
            val s = (if (big) 1.7f else 1f) * (5 + r() * 2.5f)
            val a = r()
            if (big && (kotlin.math.abs(x - LX) < 75 || kotlin.math.abs(x - rx) < 75)) continue
            if (busy.any { kotlin.math.abs(x + 4 - it) < (if (big) 64 else 42) }) continue
            if (i % 5 == seed % 5) { bluebell(x, h, tall, s * 1.5f); continue }
            stroke("#3c7a40", 2f); seg(x, h, x + 4, h - tall)
            if (i % 3 == 0) asagao(x + 4, h - tall, s * 1.35f, asagaoColors[i % 2], a)
            else {
                fill("#fdfbee")
                for (j in 0..8) at(x + 4, h - tall, j * TAU / 9) { ellipse(0f, -s * .95f, s * .32f, s * .72f) }
                fill("#ffc845"); circle(x + 4, h - tall, s * .48f)
            }
        }
        blades(r, 560, .8f, "#0f3a1e", "#58a652")
    }
}

/** Тётин — бумажный фонарь на столбе. */
private fun Pen.chochin(x: Float, y: Float, s: Float) = at(x, y, sx = s) {
    roundCaps(); stroke("#4a3324", 6f); seg(-24f, 8f, -24f, -108f)
    stroke("#4a3324", 4.5f); seg(-32f, -100f, 16f, -100f); seg(-24f, -82f, -6f, -100f)
    at(8f, -98f, sx = 1.45f) { lamp(0) }
}

/** Соломенная шляпа с синей лентой. */
internal fun Pen.straw(cx: Float, cy: Float, r: Float) = at(cx - r * .1f, cy - r * .74f, -.2f, r / 40) {
    shadow("rgba(0,0,0,.5)", 6f, 2f)
    fill(linear(0f, -8f, 0f, 12f, 0f to "#ffe09a", 1f to "#c88f3a")); ellipse(0f, 2f, 46f, 11f)
    noShadow()
    fill(linear(0f, -32f, 0f, 2f, 0f to "#ffe9b4", 1f to "#dba64c")); begin(); move(-25f, 1f); curve(-26f, -34f, 26f, -34f, 25f, 1f); curve(14f, 7f, -14f, 7f, -25f, 1f); fill()
    fill("#4a5fe0"); begin(); move(-25.4f, -8f); curve(-12f, -2f, 12f, -2f, 25.4f, -8f); line(25f, 1f); curve(14f, 7f, -14f, 7f, -25f, 1f); fill()
    stroke("rgba(150,95,25,.45)", 1f)
    for (k in floatArrayOf(.72f, .5f)) { begin(); oval(0f, -9f, 24 * k + 4, 18 * k, from = PIf * 1.08f, to = PIf * 1.92f); stroke() }
    begin(); oval(0f, 2f, 38f, 8f, from = .15f, to = PIf - .15f); stroke()
}
