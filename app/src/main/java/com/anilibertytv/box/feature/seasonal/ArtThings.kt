package com.anilibertytv.box.feature.seasonal

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

// Мелочи в полосе внизу. Их много, и на одном экране две одинаковые не встречаются; на соседней вкладке набор другой.

/** Фигурка: стоит в (0, 0), ростом до 40, в ширину до 50. */
internal typealias Thing = Pen.() -> Unit

internal val WINTER: List<Thing> = listOf(
    { usagi(0f, 0f, 1.05f) },
    { snowMan() },
    { bush() },
    { bird("#ffffff", "#dfe6ee", "#2b2f36") },
    { usagi(-8f, 0f, .95f); usagi(22f, 2f, .6f, -1f) },
    { firTree() },
    { kamakura(0f, 0f, .42f) },
    { bird("#ffffff", "#dfe6ee", "#2b2f36", -12f); bird("#ffffff", "#dfe6ee", "#2b2f36", 14f, .8f) },
    { at(sx = .9f) { cone(-8f, -20f, 1f); cone(9f, -17f, .85f); berries(0f, -6f, 4f) } },
)

internal val HOLIDAY: List<Thing> = listOf(
    { mochi() },
    { usagi(0f, 0f, 1.05f) },
    { daruma(0f, 0f, .52f) },
    { bird("#ffffff", "#dfe6ee", "#2b2f36") },
    { kadomatsu(0f, 0f, .36f) },
    { usagi(-8f, 0f, .95f); usagi(22f, 2f, .6f, -1f) },
    { fruit(-10f, 11f); fruit(11f, 11f); fruit(0f, 11f, -15f) },
    { daruma(-11f, 0f, .4f); daruma(16f, 2f, .3f) },
)

internal val SPRING: List<Thing> = listOf(
    { blossom(-9f, -9f, 11f, .4f, .4f); blossom(9f, -11f, 13f, 1.1f, .9f) },
    { dango() },
    { bird("#b7d36b", "#7ea23c", "#4d6a24") },
    { shoot(0f, 1f); shoot(17f, .6f) },
    { critter(0f, 0f, .5f, Pet.Cat) },
    { tulip(-11f, 28f, "#ff8fae"); tulip(3f, 36f, "#fff0f4"); tulip(16f, 25f, "#ffc75e") },
    { bird("#b7d36b", "#7ea23c", "#4d6a24", -13f); blossom(14f, -9f, 12f, .8f, .8f) },
    { blossom(-15f, -7f, 9f, .1f, .8f); blossom(0f, -13f, 14f, .5f, .3f); blossom(16f, -8f, 10f, 1f, .9f) },
)

internal val SUMMER: List<Thing> = listOf(
    { sunflower(0f, 44f, 14f) },
    { hydrangea(-14f, 27f, 11f, 0); hydrangea(9f, 32f, 13f, 1) },
    { critter(0f, -6f, .5f, Pet.Frog) },
    { pinwheel() },
    { melon() },
    { sunflower(-12f, 34f, 11f); sunflower(12f, 42f, 13f) },
    { hydrangea(0f, 32f, 14f, 2) },
    { mushroom(-9f, 24f, 11f, "#ff8b6b"); mushroom(9f, 31f, 13f, "#e2483f") },
)

internal val AUTUMN: List<Thing> = listOf(
    { acorn(-10f, -13f, 1.25f, -.5f); acorn(10f, -12f, 1.15f, .6f) },
    { mushroom(-9f, 21f, 12f, "#d2542c"); mushroom(10f, 29f, 14f, "#b8431f") },
    { at(0f, -7f) { chestnut() } },
    { persimmon(-9f, 12f, -5f); persimmon(13f, 9f, -5f) },
    { critter(0f, 0f, .5f, Pet.Tanuki) },
    { at(0f, -4f) { gourd() } },
    { mushroom(0f, 27f, 15f, "#c98a3c"); acorn(20f, -10f, 1f, .7f) },
    { at(0f, -8f) { bird("#e08a4a", "#a9552a", "#5a2c18") } },
)

/** На заставке уже стоят крупные зверёк, снеговик и домик: их маленькие двойники там не нужны. */
private val twins: Set<Thing> = setOf(WINTER[0], WINTER[1], WINTER[4], WINTER[6], SPRING[4], SUMMER[2], AUTUMN[4])

/** Место фигурки: что, где и какого размера; [flip] — смотрит в другую сторону. */
internal class Spot(val what: Thing, val x: Float, val s: Float, val flip: Boolean)

/**
 * [count] разных фигурок в ряд. Место каждой немного случайное, соседние смотрят в разные стороны.
 * [from] — где начать, если левый край занят.
 */
internal fun Pen.spots(low: Float, all: List<Thing>, count: Int, from: Float? = null, scale: Float = 1f): List<Spot> {
    val r = Dice(211 + take * 31)
    val left = all.filterNot { scene(low) && it in twins }.toMutableList()
    val a = from ?: 260f
    // правее — фигурка заставки; в обычной полосе — до самого края
    val b = if (from == null) w - 40 else rx - 170
    val n = if (from == null) (count * w / 1920).toInt().coerceIn(count, all.size) else count
    val cell = (b - a) / n
    return List(n) { i ->
        val x = a + cell * (i + .25f + r() * .5f)
        val what = left.removeAt((r() * left.size).toInt().coerceAtMost(left.lastIndex))
        val s = scale * (.92f + r() * .2f)
        Spot(what, if (all === SUMMER) x else flattest(low, x, 22f * scale, if (from == null) 36f else 90f), s, r() <= .5f)
    }
}

/** Рисует их: [spots]; под каждой тень цвета [tint]. */
internal fun Pen.things(low: Float, all: List<Thing>, count: Int, from: Float? = null, scale: Float = 1f, tint: String? = null) {
    val big = scene(low)
    for (p in spots(low, all, count, from, scale)) {
        // на заставке трава выше: фигурка стоит глубже на лугу, а не прячется за ближними стеблями
        val y = if (all === SUMMER) (if (big) h - low * .26f else h - 6 * scale) else groundY(low, p.x, 18f * scale, if (big) 5f else min(10f, low * .05f + 3))
        at(p.x, y, sx = if (p.flip) -p.s else p.s, sy = p.s) { p.what(this) }
        // тень ложится на ближний холм, а он рисуется позже: запоминаем её до тех пор
        if (tint != null) shades += Shade(p.x, 20f * scale, tint)
    }
}

internal class Shade(val x: Float, val half: Float, val tint: String)

/** Снеговик на вырост: две кадки снега, шарф и веточки. */
private fun Pen.snowMan() = at(sx = .46f) { yukidaruma(0f, 0f, 1f) }

/** Птичка: круглая, как синица симаэнага зимой и белоглазка весной. */
internal fun Pen.bird(light: String, dark: String, tail: String, x: Float = 0f, s: Float = 1f) = at(x, 0f, sx = s) {
    roundCaps()
    stroke(tail, 5f); seg(12f, -14f, 27f, -25f)
    fill(radial(-5f, -20f, 2f, 23f, 0f to light, 1f to dark)); ellipse(0f, -14f, 16f, 14.5f)
    fill(tail); begin(); move(3f, -19f); quad(17f, -21f, 15f, -9f); quad(7f, -9f, 3f, -19f); fill()
    fill("#1f2022"); circle(-8.5f, -17f, 1.9f)
    fill("#fff"); circle(-9f, -17.7f, .7f)
    fill("#e0932f"); begin(); move(-14.5f, -16f); line(-20f, -13.8f); line(-14f, -12.6f); close(); fill()
    fill("rgba(255,120,120,.4)"); ellipse(-7f, -12f, 2.8f, 1.8f)
}

/** Куст камелии под снегом. */
private fun Pen.bush() {
    for ((x, a) in listOf(-15f to -.9f, -8f to -.4f, 0f to 0f, 8f to .4f, 15f to .9f)) gloss(x, -6f, 15f, a)
    camellia(-11f, -13f, 9f, .4f); camellia(9f, -15f, 10f, 1.4f); camellia(0f, -8f, 7f, 2.2f)
    puff(-1f, -22f, 22f, Dice(4))
}

/** Ёлочка: каждый ярус под снегом. */
private fun Pen.firTree() {
    fill("#5b3a22"); fillBox(-2.5f, -8f, 5f, 12f)
    for ((y, half) in listOf(-6f to 17f, -16f to 13f, -26f to 9f)) {
        fill(linear(0f, y - 16, 0f, y, 0f to "#3f9a68", 1f to "#1f5a3c")); begin(); move(-half, y); quad(0f, y + 3, half, y); line(0f, y - 17); close(); fill()
        fill("#f3f9ff"); begin(); move(-half * .72f, y - 4.5f); quad(-half * .2f, y - 1, 0f, y - 5); quad(half * .3f, y - 1, half * .72f, y - 4.5f); line(0f, y - 17); close(); fill()
    }
}

private fun Pen.fruit(x: Float, r: Float, up: Float = 0f) = at(x, up) {
    fill(radial(-r * .35f, -r * 1.35f, 1f, r * 1.5f, 0f to "#ffd27a", .4f to "#ff9a2b", 1f to "#d9620c")); ellipse(0f, -r * .92f, r, r * .9f)
    gloss(0f, -r * 1.75f, r * .65f, 1.1f)
}

/** Кагами-моти: две рисовые лепёшки и мандарин. */
internal fun Pen.mochi() {
    fill(linear(-20f, 0f, 20f, 0f, 0f to "#c98a4a", 1f to "#8a5526")); fillBox(-17f, -6f, 34f, 9f, 1.5f)
    fill("#d8323f"); fillBox(-19f, -9f, 38f, 3.6f)
    fill(linear(0f, -20f, 0f, -8f, 0f to "#fff", 1f to "#d5dde8")); ellipse(0f, -14f, 17f, 7f); ellipse(0f, -23f, 12.5f, 6f)
    fruit(0f, 6.6f, -26f)
}

/** Ханами-данго: три шарика на палочке. */
private fun Pen.dango() {
    fun stick(x: Float, a: Float) = at(x, 0f, a) {
        stroke("#d8b27a", 2.4f); seg(0f, 6f, 0f, -50f)
        for ((y, c, d) in listOf(Triple(-19f, "#b7dc8c", "#7fae52"), Triple(-31f, "#ffffff", "#dcd3cb"), Triple(-43f, "#ffc0d2", "#e8809f"))) {
            fill(radial(-2.5f, y - 3, .5f, 10f, 0f to c, 1f to d)); circle(0f, y, 7.2f)
        }
    }
    stick(-8f, -.22f); stick(9f, .2f)
}

/** Росток бамбука. */
private fun Pen.shoot(x: Float, s: Float) = at(x, 0f, sx = s) {
    fill(linear(-12f, 0f, 12f, 0f, 0f to "#b99a5e", 1f to "#6f5530")); begin(); move(-12f, 4f); quad(-11f, -20f, 0f, -40f); quad(11f, -20f, 12f, 4f); close(); fill()
    stroke("rgba(70,48,20,.55)", 1.6f)
    for ((y, q) in listOf(-4f to 11.5f, -13f to 9.6f, -22f to 7f)) { begin(); move(-q, y); quad(0f, y - 9, q, y); stroke() }
    fill("#8fc05a"); begin(); move(-3f, -33f); line(0f, -45f); line(4f, -34f); close(); fill()
}

private fun Pen.tulip(x: Float, tall: Float, c: String) {
    stroke("#5f9a4a", 2.4f); seg(x, 4f, x, -tall)
    fill("#6fae55"); ellipse(x - 5, -tall * .3f, 2.6f, 9f, -.5f)
    fill(c); begin(); move(x - 6.5f, -tall - 8); line(x - 2.6f, -tall - 3.5f); line(x, -tall - 10); line(x + 2.6f, -tall - 3.5f); line(x + 6.5f, -tall - 8); curve(x + 8, -tall + 4, x - 8, -tall + 4, x - 6.5f, -tall - 8); fill()
}

internal fun Pen.sunflower(x: Float, tall: Float, r: Float) {
    if (tall > 0) { stroke("#3f8a3f", 3f); seg(x, 6f, x, -tall); heart(x - 7, -tall * .42f, 6f, 1f, "#6db858") }
    at(x, -tall) {
        cast(r * .85f)
        for (i in 0..12) at(turn = i * TAU / 13) { fill(linear(0f, -r * .4f, 0f, -r, 0f to "#f2a01e", 1f to "#ffdb57")); ellipse(0f, -r * .72f, r * .2f, r * .36f) }
        fill(radial(0f, 0f, 1f, r * .5f, 0f to "#8a5526", 1f to "#4a2a14")); circle(0f, 0f, r * .46f)
    }
}

private val rainColors = listOf("#8fa2ff" to "#5b6fe0", "#c79bff" to "#8d5fd6", "#ff9ec4" to "#d9628f")

/** Гортензия — цветок сезона дождей. */
internal fun Pen.hydrangea(x: Float, tall: Float, r: Float, k: Int) = at {
    val (c, d) = rainColors[k % 3]
    if (tall > 0) { stroke("#3f7f3f", 2.6f); seg(x, 6f, x, -tall) }
    gloss(x - r * .5f, -tall + r * .7f, r * 1.1f, -1.9f); gloss(x + r * .5f, -tall + r * .7f, r * 1.1f, 1.9f)
    fill(d); circle(x, -tall, r * .92f); noShadow()
    val g = Dice(k * 5 + 3)
    for (i in 0..17) {
        val a = i * 2.4f
        val q = r * .95f * kotlin.math.sqrt(i / 18f)
        at(x + cos(a) * q, -tall + sin(a) * q, g() * 2) {
            fill(if (g() > .4f) c else "#dfe3ff"); for (j in 0..3) at(turn = j * TAU / 4) { ellipse(0f, -r * .13f, r * .12f, r * .15f) }
            fill("#fff7c9"); circle(0f, 0f, r * .05f)
        }
    }
}

internal fun Pen.bluebell(x: Float, base: Float, tall: Float, s: Float) {
    stroke("#3c7a40", 2f); begin(); move(x, base); quad(x + 1, base - tall * .8f, x + s, base - tall); stroke()
    for ((u, v) in listOf(s to 0f, s * .35f to s * .75f)) at(x + u, base - tall + v, .3f) {
        fill(linear(0f, 0f, 0f, s, 0f to "#6f7ff0", 1f to "#b9c2ff")); begin(); move(-s * .2f, 0f); quad(-s * .45f, s * .5f, -s * .55f, s); line(0f, s * .8f); line(s * .55f, s); quad(s * .45f, s * .5f, s * .2f, 0f); close(); fill()
    }
}

/** Казагурума — бумажная вертушка с праздника. */
private fun Pen.pinwheel() {
    stroke("#d9c2a0", 2.6f); seg(0f, 8f, 0f, -34f)
    for (i in 0..5) at(0f, -34f, i * TAU / 6) {
        fill(listOf("#ff6b6b", "#ffd75e", "#5fb7ff")[i % 3]); begin(); move(0f, 0f); quad(-2f, -9f, 5f, -15f); quad(12f, -9f, 0f, 0f); fill()
    }
    fill("#fff"); circle(0f, -34f, 2.4f)
}

private fun Pen.melon() = at(0f, -4f, -.12f) {
    fill("#2f7d3b"); begin(); move(-22f, -20f); arc(0f, -20f, 22f, 0f, PIf); close(); fill()
    fill("#e9f7cf"); begin(); move(-19.5f, -20f); arc(0f, -20f, 19.5f, 0f, PIf); close(); fill()
    fill(linear(0f, -20f, 0f, 0f, 0f to "#ff6d62", 1f to "#e2383f")); begin(); move(-17.5f, -20f); arc(0f, -20f, 17.5f, 0f, PIf); close(); fill()
    fill("#2a1512"); for ((x, y) in listOf(-9f to -15f, 0f to -13f, 9f to -15f, -4f to -7f, 5f to -7f)) ellipse(x, y, 1.2f, 2f)
}

internal fun Pen.mushroom(x: Float, tall: Float, r: Float, c: String) {
    fill(linear(x - r * .4f, 0f, x + r * .4f, 0f, 0f to "#fff4e0", 1f to "#d9c0a0")); fillBox(x - r * .32f, -tall + 2, r * .64f, tall + 3, r * .2f)
    fill(linear(0f, -tall - r * .8f, 0f, -tall + r * .3f, 0f to c, 1f to "#7c2a16")); begin(); move(x - r, -tall + r * .28f); curve(x - r, -tall - r, x + r, -tall - r, x + r, -tall + r * .28f); quad(x, -tall + r * .55f, x - r, -tall + r * .28f); fill()
    fill("rgba(255,246,230,.9)"); circle(x - r * .4f, -tall - r * .15f, r * .13f); circle(x + r * .18f, -tall - r * .4f, r * .16f); circle(x + r * .55f, -tall, r * .1f)
}

/** Каштан в колючей скорлупе. */
internal fun Pen.chestnut() {
    stroke("#8a9a3c", 1.8f); roundCaps()
    for (i in 0..22) { val a = PIf + .1f + i * (PIf - .2f) / 22; seg(cos(a) * 12, -6 + sin(a) * 11, cos(a) * 20, -6 + sin(a) * 19) }
    fill("#76852f"); begin(); move(-16f, 3f); curve(-20f, -20f, 20f, -20f, 16f, 3f); close(); fill()
    fill("#f0e2b8"); ellipse(0f, -5f, 11f, 9f)
    fill(radial(-4f, -11f, 1f, 16f, 0f to "#b0602c", 1f to "#5c2812")); begin(); move(-10f, -2f); curve(-11f, -13f, -3f, -15f, 0f, -18f); curve(3f, -15f, 11f, -13f, 10f, -2f); quad(0f, 3f, -10f, -2f); fill()
}

/** Хурма. */
internal fun Pen.persimmon(x: Float, r: Float, y: Float = 0f) = at(x, y) {
    fill(radial(-r * .35f, -r * 1.2f, 1f, r * 1.5f, 0f to "#ffb35c", .5f to "#f37a26", 1f to "#b84a10")); ellipse(0f, -r * .8f, r, r * .86f)
    fill("#6f8a35"); for (i in 0..3) at(0f, -r * 1.5f, i * TAU / 4 + .78f) { ellipse(0f, -r * .3f, r * .17f, r * .32f) }
    stroke("#5a4020", 2f); seg(0f, -r * 1.5f, 1f, -r * 1.9f)
}

/** Тыква. */
private fun Pen.gourd() {
    for (q in floatArrayOf(-12f, 12f, -6f, 6f, 0f)) { fill(radial(q - 3, -16f, 1f, 19f, 0f to "#ffb648", 1f to if (abs(q) > 8) "#b8560f" else "#d9711a")); ellipse(q, -11f, 9f, 12.5f) }
    stroke("#5f7a30", 3.4f); begin(); move(0f, -22f); quad(1f, -28f, 6f, -30f); stroke()
}
