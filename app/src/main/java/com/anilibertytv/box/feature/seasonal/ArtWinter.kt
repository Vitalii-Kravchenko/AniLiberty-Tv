package com.anilibertytv.box.feature.seasonal

import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

// Зима: заснеженная сосна и камелии; с 15 декабря по 14 января — новогоднее (§16)

/** Снежинки: у каждой шесть лучей, а узор у четырёх видов свой. */
internal const val CRYSTALS = 4

internal fun Pen.crystal(r: Float, kind: Int = 0) = at {
    val color = "rgba(235,245,255,1)"
    stroke(color, max(1.4f, r * .13f)); roundCaps()
    fun twig(u: Float, l: Float) { seg(0f, -r * u, r * l, -r * (u + l)); seg(0f, -r * u, -r * l, -r * (u + l)) }
    repeat(6) {
        at(turn = it * TAU / 6) {
            seg(0f, 0f, 0f, -r)
            when (kind) {
                0 -> twig(.55f, .27f)
                1 -> { twig(.3f, .2f); twig(.62f, .3f) }
                2 -> { twig(.42f, .3f); fill(color); circle(0f, -r * .94f, r * .12f) }
                else -> { twig(.7f, .22f); seg(0f, -r * .4f, r * .35f, -r * .2f) } // шестиугольник внутри
            }
        }
    }
}

/** Мягкая точка снега. */
internal fun Pen.snowDot(r: Float) {
    fill(radial(0f, 0f, 0f, r * 1.35f, 0f to "rgba(255,255,255,1)", .6f to "rgba(240,247,255,.9)", 1f to "rgba(230,240,255,0)"))
    circle(0f, 0f, r * 1.35f)
}

/** Камелия (цубаки) — красный цветок, который в Японии цветёт в снегу. */
internal fun Pen.camellia(x: Float, y: Float, r: Float, rot: Float) = at(x, y, rot) {
    cast(r * .9f)
    for ((n, q, o) in listOf(Triple(5, 1f, 0f), Triple(4, .74f, .5f))) for (i in 0 until n) at(turn = (i + o) * TAU / n) {
        fill(radial(0f, 0f, r * .1f, r * .9f, 0f to "#a3122a", 1f to if (q == 1f) "#e0344a" else "#f2566a"))
        stroke("rgba(110,8,26,.45)", max(.5f, r * .04f))
        begin(); oval(0f, -r * .5f * q, r * .5f * q, r * .52f * q); fill(); stroke()
    }
    fill("#fff1c9"); circle(0f, 0f, r * .24f)
    fill("#f6b62e"); repeat(9) { circle(px(it * TAU / 9, r * .23f), py(it * TAU / 9, r * .23f), max(.8f, r * .07f)) }
}

/** Глянцевый лист камелии. */
internal fun Pen.gloss(x: Float, y: Float, s: Float, rot: Float) = at(x, y, rot) {
    fill(linear(-s * .4f, 0f, s * .4f, 0f, 0f to "#2f7a4b", 1f to "#144a2c"))
    begin(); move(0f, 0f); quad(-s * .62f, -s * .6f, 0f, -s * 1.35f); quad(s * .62f, -s * .6f, 0f, 0f); fill()
    stroke("rgba(200,240,210,.4)", 1f); seg(0f, -s * .1f, 0f, -s * 1.15f)
}

internal fun Pen.puff(x: Float, y: Float, w: Float, r: Dice) = at {
    fill(linear(0f, y - w * .3f, 0f, y + w * .2f, 0f to "#fff", 1f to "#bdd3ea"))
    begin()
    for (i in 0..4) { val u = i / 4f - .5f; arc(x + u * w * .85f, y, w * (.24f - .32f * u * u + r() * .03f)) }
    fill()
}

/** Веер сосновых иголок; снег лежит сверху. */
internal fun Pen.pine(x: Float, y: Float, s: Float, rot: Float, r: Dice, snowy: Boolean = true) = at(x, y) {
    at(turn = rot) {
        roundCaps()
        for (i in 0 until 30) {
            val a = -1.25f + 2.5f * i / 29 + (r() - .5f) * .1f
            val l = s * (.8f + r() * .3f)
            stroke(if (i % 3 != 0) "#2f7d52" else "#58ab78", max(1f, s * .055f))
            seg(0f, 0f, sin(a) * l, -kotlin.math.cos(a) * l)
        }
    }
    if (snowy) puff(0f, -s * .12f, s * .85f, r)
}

internal fun Pen.pines() = branch(88, "#3a2c26", "#6d5749") { tips, r ->
    for (t in tips) {
        val k = if (t.low) .55f else 1f
        if (t.q < .62f) pine(t.x, t.y - 6 * k, (22 + r() * 8) * k, PIf + (r() - .5f) * .9f, r)
        else { gloss(t.x - 3, t.y, 13 * k, PIf + .9f); gloss(t.x + 3, t.y, 13 * k, PIf - .9f) }
    }
    for (t in tips) if (!t.low && t.q < .62f) when ((t.q * 100).toInt() % 5) {
        0 -> berries(t.x, t.y + 2, 4.6f)
        1 -> cone(t.x + 2, t.y - 2, 1f)
        else -> Unit
    }
    for (t in tips) if (t.q >= .62f) {
        camellia(t.x, t.y + (if (t.low) 0f else 3f), if (t.low) 9f else 14 + r() * 3, r() * TAU)
        if (!t.low && t.q > .8f) puff(t.x + 1, t.y - 10, 17f, r)
    }
    shadow("rgba(0,0,0,.35)", 5f, 2f)
    fill(linear(0f, 0f, 0f, 12f, 0f to "#fff", 1f to "#c9dcf0"))
    begin(); move(-5f, -5f)
    var x = -5f
    while (x <= w + 10) { line(x, 6 + 3 * sin(x * .021f) + 2.4f * sin(x * .057f + 1)); x += 10 }
    line(w + 10, -5f); close(); fill()
    noShadow()
    // сосульки — кое-где, разной длины
    var i = 210f
    while (i < w - 20) { icicle(i, 6 + 3 * sin(i * .021f), 9 + r() * 15); if (r() > .5f) icicle(i + 9, 6f, 7 + r() * 7); i += 90 + r() * 260 }
}

internal fun Pen.icicle(x: Float, y: Float, l: Float) {
    fill(linear(0f, y, 0f, y + l, 0f to "#f4faff", 1f to "rgba(150,195,235,.75)"))
    begin(); move(x - 2.8f, y - 1); quad(x - 1.2f, y + l * .5f, x, y + l); quad(x + 1.4f, y + l * .5f, x + 2.8f, y - 1); close(); fill()
}

/** Ягоды нандины. */
internal fun Pen.berries(x: Float, y: Float, s: Float) {
    for ((dx, dy) in listOf(0f to 0f, 1.7f to -.7f, .9f to 1.4f, -1.2f to 1f)) {
        fill("#e23b45"); circle(x + dx * s, y + dy * s, s)
        fill("rgba(255,255,255,.7)"); circle(x + dx * s - s * .3f, y + dy * s - s * .33f, s * .26f)
    }
}

/** Шишка. */
internal fun Pen.cone(x: Float, y: Float, s: Float) = at(x, y, sx = s) {
    fill(linear(-7f, 0f, 7f, 0f, 0f to "#a9713f", 1f to "#5e3a1e")); ellipse(0f, 9f, 7.4f, 11f)
    stroke("rgba(50,26,10,.6)", 1.3f)
    for (v in floatArrayOf(3f, 8f, 13f)) { begin(); move(-6.6f, v); quad(-3f, v + 5, 0f, v); quad(3f, v + 5, 6.6f, v); stroke() }
}

/** Юки-усаги — снежный заяц: уши из листьев, глаза из ягод. */
internal fun Pen.usagi(x: Float, y: Float, s: Float, d: Float = 1f) = at(x, y, sx = s * d, sy = s) {
    gloss(-7f, -15f, 11f, -.95f); gloss(-1f, -17f, 11f, -.6f)
    fill(radial(-6f, -14f, 2f, 30f, 0f to "#fff", 1f to "#b4cbe4"))
    begin(); move(-23f, 1f); curve(-26f, -15f, -9f, -21f, 4f, -19f); curve(20f, -17f, 26f, -8f, 23f, 1f); close(); fill()
    fill("#d9263a"); circle(-14f, -8f, 2.3f)
}

/** Камакура — снежный домик, внутри горит свеча. */
internal fun Pen.kamakura(x: Float, y: Float, s: Float) = at(x, y, sx = s) {
    fill(radial(-22f, -58f, 6f, 90f, 0f to "#fff", 1f to "#8fadcd"))
    begin(); move(-66f, 4f); curve(-70f, -62f, -32f, -82f, 0f, -82f); curve(32f, -82f, 70f, -62f, 66f, 4f); close(); fill()
    fill(radial(0f, -10f, 2f, 40f, 0f to "#fff0b8", .45f to "#ffb04a", 1f to "#a34d1c"))
    begin(); move(-23f, 5f); line(-23f, -22f); arc(0f, -22f, 23f, PIf, TAU); line(23f, 5f); close(); fill()
}

/** Юкидарума — японский снеговик из двух шаров. */
internal fun Pen.yukidaruma(x: Float, y: Float, s: Float) = at(x, y, sx = s) {
    fun ball(cy: Float, q: Float) { fill(radial(-q * .35f, cy - q * .4f, q * .1f, q * 1.45f, 0f to "#fff", 1f to "#a9c2de")); circle(0f, cy, q) }
    ball(-16f, 25f)
    fill("#d8323f"); fillBox(-17f, -41f, 34f, 7f); fillBox(7f, -38f, 8f, 20f)
    ball(-54f, 19f)
    fill("#22262e"); circle(-7f, -56f, 2.4f); circle(7f, -56f, 2.4f)
    stroke("#22262e", 1.8f); begin(); arc(0f, -52f, 6f, .35f, PIf - .35f); stroke()
    fill("#c9423f"); begin(); move(-13f, -69f); line(-9f, -86f); line(11f, -86f); line(14f, -69f); close(); fill()
}

/** Сугроб; на заставке — со сценкой. */
internal fun Pen.snowdrift(low: Float, newYear: Boolean) {
    val tint = "52,84,124"
    hills(low, "#8fa9c6" to "#5d7794", "#eaf3fc" to "#9db8d3") {
        if (scene(low)) {
            kamakura(LX, groundY(low, LX, 84f), 1.3f)
            if (newYear) {
                kadomatsu(SX, groundY(low, SX, 30f), 1.05f)
                daruma(rx, groundY(low, rx, 40f), 1.45f)
            } else {
                usagi(SX, groundY(low, SX, 26f) - 4, 1.45f)
                yukidaruma(rx, groundY(low, rx, 34f), 1.4f)
            }
            things(low, WINTER, 1, w * .58f, 1.25f, tint)
            shades += listOf(Shade(LX, 92f, tint), Shade(SX, 34f, tint), Shade(rx, if (newYear) 44f else 36f, tint))
        } else things(low, if (newYear) HOLIDAY else WINTER, 5, tint = tint)
    }
}

/** Свет из снежного домика. */
internal fun Pen.kamakuraLight(low: Float) {
    at(LX, groundY(low, LX, 84f), sx = 1.3f) {
        glow(); alpha(.3f); fill(radial(0f, -12f, 6f, 92f, 0f to "#c9762a", 1f to "rgba(201,118,42,0)")); circle(0f, -10f, 92f)
    }
    at(LX, h - nearTop(low, LX) + 4, sx = 1f, sy = .32f) {
        glow(); alpha(.5f); fill(radial(0f, 0f, 4f, 62f, 0f to "#c47a22", 1f to "rgba(196,122,34,0)")); circle(0f, 0f, 62f)
    }
}

/** Каса — плетёная шляпа под снегом. */
internal fun Pen.kasa(cx: Float, cy: Float, r: Float) = at(cx, cy - r * .62f, -.07f, r / 40) {
    shadow("rgba(0,0,0,.5)", 6f, 2f)
    fill(linear(-40f, 0f, 40f, 0f, 0f to "#e2b56a", 1f to "#94652e"))
    begin(); move(-47f, 6f); quad(-16f, -10f, 0f, -31f); quad(16f, -10f, 47f, 6f); quad(0f, 17f, -47f, 6f); fill()
    noShadow()
    stroke("rgba(86,54,18,.5)", 1.2f)
    for (u in floatArrayOf(-34f, -20f, -7f, 7f, 20f, 34f)) { begin(); move(0f, -30f); quad(u * .36f, -10f, u, 9f); stroke() }
    fill(linear(0f, -38f, 0f, -4f, 0f to "#fff", 1f to "#c3d7ec"))
    begin(); move(-25f, -6f); quad(-11f, -17f, -7f, -30f); quad(0f, -40f, 7f, -30f); quad(12f, -17f, 27f, -6f); quad(20f, 0f, 14f, -7f)
    quad(7f, -1f, 1f, -8f); quad(-6f, 0f, -12f, -7f); quad(-19f, 1f, -25f, -6f); fill()
}

// ——— новогодние дни ———

/** Сидэ — бумажная молния на верёвке; начало в (0, 0). */
internal fun Pen.shide(s: Float) = at(sx = s) {
    shadow("rgba(0,0,0,.4)", 4f, 2f)
    for (i in 0..3) {
        val x = (if (i % 2 == 0) -7f else -2f) + i * 1.2f
        val y = i * 8.6f
        fill(if (i % 2 == 1) "#d3dce8" else "#fff")
        begin(); move(x, y); line(x + 11, y + 3); line(x + 11, y + 13.5f); line(x, y + 10.5f); close(); fill()
        noShadow()
    }
}

/** Бубенчик с ленточкой; начало в (0, 0). */
internal fun Pen.bell() {
    stroke("#d8323f", 2.4f); seg(0f, -4f, 0f, 3f)
    fill(radial(-3.5f, 6f, 1f, 14f, 0f to "#fff6cf", .45f to "#ffc94f", 1f to "#b57416")); circle(0f, 10.5f, 9f)
    stroke("#7c4c0c", 1.6f); seg(-8f, 12f, 8f, 12f); seg(0f, 13f, 0f, 19f)
}

internal fun Pen.bellLight() = at {
    glow(); alpha(.4f); fill(radial(0f, 10f, 2f, 26f, 0f to "#ffc24b", 1f to "rgba(255,194,75,0)")); circle(0f, 10f, 26f)
    alpha(1f); fill("#fff"); circle(-3.4f, 6.5f, 1.7f)
}

/** Эма — деревянная табличка с пожеланием. */
internal fun Pen.ema() {
    stroke("#d8323f", 2f); seg(-7f, 9f, 0f, -4f); seg(7f, 9f, 0f, -4f)
    shadow("rgba(0,0,0,.4)", 4f, 2f)
    fill(linear(0f, 4f, 0f, 32f, 0f to "#f0cf95", 1f to "#c4935a")); begin(); move(-17f, 13f); line(0f, 5f); line(17f, 13f); line(17f, 32f); line(-17f, 32f); close(); fill()
    noShadow()
    stroke("#8a4a2a", 2.2f); seg(-18f, 13f, 0f, 4.5f); seg(18f, 13f, 0f, 4.5f)
    fill("#d8323f"); circle(0f, 21f, 6f); fill("#fff4e0"); at(0f, 21f) { for (i in 0..4) at(turn = i * TAU / 5) { ellipse(0f, -2.7f, 1.5f, 2.1f) } }
}

/** Тэмари — шар, вышитый шёлком. */
internal fun Pen.temari() {
    stroke("#d8323f", 2.2f); seg(0f, -4f, 0f, 6f)
    fill(radial(-4f, 12f, 1f, 18f, 0f to "#ff7f8c", 1f to "#b01f3a")); circle(0f, 16f, 11.5f)
    at(0f, 16f) { for (i in 0..7) at(turn = i * TAU / 8) { fill(if (i % 2 == 0) "#ffe08a" else "#fff"); begin(); move(0f, -10.5f); line(2.4f, -4f); line(0f, 0f); line(-2.4f, -4f); close(); fill() } }
    stroke("#f3c95a", 1.6f); for (i in -1..1) seg(i * 1.5f, 28f, i * 3.4f, 39f)
}

/** Сэнсу — раскрытый веер. */
internal fun Pen.fan() {
    stroke("#d8323f", 2f); seg(0f, -4f, 0f, 8f)
    at(0f, 32f) {
        for (i in -4..4) at(turn = i * .23f) {
            fill(if (i % 2 == 0) "#e8404c" else "#fff3e2"); begin(); move(-1f, -5f); line(-3.6f, -26f); line(3.6f, -26f); line(1f, -5f); close(); fill()
        }
        fill("#ffd35e"); circle(0f, -17f, 4.4f); fill("#7a4a22"); circle(0f, -3f, 2.4f)
    }
}

/** Два мандарина на ленточке. */
internal fun Pen.mikans() {
    stroke("#5a7a35", 2f); seg(-6f, 9f, 0f, -4f); seg(7f, 14f, 0f, -4f)
    for ((x, y) in listOf(-7f to 16f, 8f to 21f)) { fill(radial(x - 3, y - 3, 1f, 13f, 0f to "#ffd27a", .4f to "#ff9a2b", 1f to "#d9620c")); ellipse(x, y, 9f, 8.2f) }
    gloss(-5f, 7f, 9f, 1.1f); gloss(6f, 12f, 8f, -1.2f)
}

/** Провис верёвки между двумя гвоздями: [x] — начало, [k] — над меню верёвка тоньше и короче. */
internal class Swag(val x: Float, val w: Float, val sag: Float, val k: Float, private val y0: Float) {
    fun xAt(u: Float) = x + u * w
    fun yAt(u: Float) = y0 + sag * 2 * u * (1 - u)
}

private fun swags(w: Float, y0: Float, sagMenu: Float, kMenu: Float, sag: Float, k: Float): List<Swag> {
    // ширина одного провиса — как в макете; на широком экране их больше
    val n = ((w - 140) / 297f).roundToInt().coerceAtLeast(1)
    val step = (w + 10 - 150) / n
    return listOf(Swag(-34f, 184f, sagMenu, kMenu, y0)) + List(n) { Swag(150 + it * step, step, sag, k, y0) }
}

internal fun ropeSwags(w: Float) = swags(w, 0f, 16f, .62f, 30f, 1f)
internal fun lanternSwags(w: Float) = swags(w, -8f, 26f, .5f, 52f, .86f)

/** Симэнава — витая верёвка из рисовой соломы, с кисточками. */
internal fun Pen.rope() = at {
    for (g in ropeSwags(w)) {
        fun thick(u: Float) = (7 + 8 * sin(PIf * u)) * g.k
        at {
            shadow("rgba(0,0,0,.5)", 7f, 3f); fill("#d9b46a")
            begin()
            for (i in 0..40) line(g.xAt(i / 40f), g.yAt(i / 40f) - thick(i / 40f) / 2)
            for (i in 40 downTo 0) line(g.xAt(i / 40f), g.yAt(i / 40f) + thick(i / 40f) / 2)
            close(); fill()
        }
        val n = (g.w / 13).roundToInt()
        for (i in 0 until n) {
            val u = (i + .5f) / n
            val x = g.xAt(u); val y = g.yAt(u); val q = thick(u) / 2
            if (i % 2 == 1) stroke("#8f6a2c", 1.8f) else stroke("#f3dc9f", 2.6f)
            begin(); move(x - 5, y + q); quad(x + 1, y + q * .2f, x + 5, y - q); stroke()
        }
        if (g.k == 1f) for (u in floatArrayOf(.26f, .74f)) {
            val x = g.xAt(u); val y = g.yAt(u) + 6
            stroke("#e6c884", 1.5f)
            for (i in -4..4) seg(x + i * .5f, y, x + i * 2.1f, y + 23 + (if (i % 2 != 0) 2 else 0))
            fill("#d8323f"); fillBox(x - 4, y + 3, 8f, 4f)
        }
    }
}

/** Мандарин с листом: круглый значок профиля превращается в кагами-моти. */
internal fun Pen.mikan(cx: Float, cy: Float, r: Float) = at(cx, cy - r * 1.05f, sx = r / 40) {
    shadow("rgba(0,0,0,.5)", 6f, 2f)
    for (q in floatArrayOf(-1f, 1f)) {
        fill(if (q < 0) "#fff" else "#e23b45")
        begin(); move(0f, 10f); line(q * 34, 14f); line(q * 30, 23f); line(0f, 18f); close(); fill()
    }
    fill(radial(-7f, -8f, 2f, 27f, 0f to "#ffd27a", .4f to "#ff9a2b", 1f to "#d9620c")); ellipse(0f, 0f, 20f, 17.5f)
    noShadow()
    fill("rgba(150,60,0,.3)"); for ((x, y) in listOf(6f to 3f, -4f to 7f, 11f to -3f, 2f to -4f, -10f to 2f)) circle(x, y, 1.1f)
    stroke("#4b3a1c", 2.6f); seg(0f, -15f, 1f, -21f)
    gloss(1f, -17f, 14f, 1.15f)
}

/** Кадомацу — бамбук и сосна у входа на Новый год. */
internal fun Pen.kadomatsu(x: Float, y: Float, s: Float) = at(x, y, sx = s) {
    val r = Dice(5)
    for ((px, ph) in listOf(-19f to 96f, 19f to 82f, 0f to 124f)) {
        fill(linear(px - 10, 0f, px + 10, 0f, 0f to "#8fce72", .5f to "#5fa850", 1f to "#2f6e35"))
        begin(); move(px - 10, 0f); line(px - 10, -ph + 20); line(px + 10, -ph - 4); line(px + 10, 0f); close(); fill()
        fill("#f3f3d2"); ellipse(px, -ph + 8, 3.8f, 15.5f, .7f)
        stroke("#2a6030", 2f); for (v in floatArrayOf(.45f, .72f)) seg(px - 10, -ph * v, px + 10, -ph * v)
    }
    pine(-26f, -34f, 27f, -1f, r, false); pine(26f, -32f, 27f, 1f, r, false); pine(-13f, -40f, 27f, -.4f, r, false)
    pine(14f, -40f, 27f, .45f, r, false); pine(0f, -34f, 27f, 0f, r, false)
    camellia(-20f, -34f, 11f, .4f); camellia(18f, -36f, 10f, 1.2f); camellia(1f, -42f, 9f, 2f)
    fill(linear(-30f, 0f, 30f, 0f, 0f to "#e6c27a", 1f to "#9c7434")); fillBox(-29f, -30f, 58f, 36f)
    stroke("rgba(95,62,20,.45)", 1f); for (i in -26 until 29 step 5) seg(i.toFloat(), -30f, i.toFloat(), 6f)
    fill("#d8323f"); fillBox(-30f, -24f, 60f, 5f); fill("#fff"); fillBox(-30f, -18f, 60f, 3f)
}

/** Дарума — кукла-неваляшка на удачу; у нас улыбается, а не хмурится. */
internal fun Pen.daruma(x: Float, y: Float, s: Float) = at(x, y, sx = s) {
    fill(radial(-13f, -48f, 4f, 62f, 0f to "#ff6a5e", 1f to "#a4141f"))
    begin(); move(-26f, 3f); curve(-46f, -14f, -38f, -68f, 0f, -68f); curve(38f, -68f, 46f, -14f, 26f, 3f); close(); fill()
    fill("#fbe7cf"); ellipse(0f, -43f, 22f, 15f)
    val sides = floatArrayOf(-1f, 1f)
    for (q in sides) {
        fill("rgba(255,120,120,.55)"); ellipse(q * 15, -38f, 4.2f, 2.8f)
        fill("#22201f"); ellipse(q * 8.5f, -45f, 3.6f, 4.6f)
        fill("#fff"); circle(q * 8.5f - 1.2f, -46.8f, 1.5f)
    }
    roundCaps(); stroke("#22201f", 2f)
    for (q in sides) { begin(); arc(q * 9, -49f, 5.5f, PIf * 1.2f, PIf * 1.8f); stroke() }
    begin(); arc(0f, -41f, 5f, .25f, PIf - .25f); stroke()
    stroke("#ffd05e", 2.4f)
    for (q in sides) for (v in floatArrayOf(0f, 8f)) { begin(); arc(q * 13, -15 + v, 9f, PIf * 1.1f, PIf * 1.9f); stroke() }
}
