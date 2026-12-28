package com.anilibertytv.box.feature.seasonal

import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

// Осень: клёны и гинкго (§16)

private val mapleColors = listOf("#ffb347" to "#d9641e", "#f58a34" to "#b63f1c", "#e2583a" to "#8f1f27", "#ffcf5c" to "#d58a1f", "#c9413a" to "#6f1626")
internal val MAPLES = mapleColors.size
private val lobes = floatArrayOf(-2.25f, -1.5f, -.74f, 0f, .74f, 1.5f, 2.25f)
private val lobeLen = floatArrayOf(.5f, .8f, .97f, 1.08f, .97f, .8f, .5f)

/** Лист японского клёна: семь острых долей. */
internal fun Pen.momiji(x: Float, y: Float, s: Float, rot: Float, squeeze: Float = 1f, k: Int, stem: Boolean = true) = at(x, y, rot, squeeze, 1f) {
    val (c, d) = mapleColors[k % MAPLES]
    fun ax(q: Float, l: Float) = sin(q) * l * s
    fun ay(q: Float, l: Float) = -cos(q) * l * s
    roundCaps()
    if (stem) { stroke(d, max(1f, s * .07f)); begin(); move(0f, 0f); quad(s * .06f, s * .5f, s * .2f, s * .85f); stroke() }
    fill(radial(0f, 0f, s * .05f, s * 1.1f, 0f to c, 1f to d))
    begin(); move(ax(-2.9f, .16f), ay(-2.9f, .16f))
    for (i in 0..6) {
        val q = lobes[i]
        val l = lobeLen[i]
        quad(ax(q - .3f, l * .62f), ay(q - .3f, l * .62f), ax(q, l), ay(q, l))
        val (e, el) = if (i < 6) q + .37f to .33f else 2.9f to .16f
        quad(ax(q + .3f, l * .62f), ay(q + .3f, l * .62f), ax(e, el), ay(e, el))
    }
    close(); fill()
    noShadow()
    stroke("rgba(255,230,170,.42)", max(.6f, s * .035f))
    for (i in 0..6) seg(0f, 0f, ax(lobes[i], lobeLen[i] * .8f), ay(lobes[i], lobeLen[i] * .8f))
}

internal fun Pen.ginkgo(x: Float, y: Float, s: Float, rot: Float, squeeze: Float = 1f) = at(x, y, rot, squeeze, 1f) {
    stroke("#c9962a", max(1f, s * .08f)); seg(0f, s * .35f, s * .05f, s * 1.1f)
    fill(linear(0f, s * .4f, 0f, -s * .8f, 0f to "#d79a26", 1f to "#ffe07a"))
    begin(); move(0f, s * .45f); quad(-s * .35f, s * .1f, -s * 1.02f, -s * .1f); quad(-s * .8f, -s * .8f, -s * .08f, -s * .78f); line(0f, -s * .42f); line(s * .08f, -s * .78f)
    quad(s * .8f, -s * .8f, s * 1.02f, -s * .1f); quad(s * .35f, s * .1f, 0f, s * .45f); fill()
}

/** Клён или гинкго — по случайному числу. */
internal fun Pen.leaf(x: Float, y: Float, s: Float, rot: Float, squeeze: Float, c: Float) =
    if (c > .82f) ginkgo(x, y, s * .85f, rot, squeeze) else momiji(x, y, s, rot, squeeze, (c * 60).toInt())

internal fun Pen.maple() = branch(58, "#33221c", "#6f4c3a") { tips, r ->
    for (t in tips) {
        if (!t.low && t.q > .84f) {
            repeat(7) {
                val x = t.x + (r() - .5f) * 26
                val y = t.y + 6 + r() * 13
                stroke("#4a2f22", 1.6f); seg(t.x, t.y, x, y)
                fill(radial(x - 1.5f, y - 1.5f, .5f, 6.6f, 0f to "#ffa27a", .5f to "#e2452f", 1f to "#94201f")); circle(x, y, 5.2f)
            }
            continue
        }
        val n = if (t.low) 1 else 1 + (t.q * 2.6f).toInt()
        repeat(n) {
            val dx = (r() - .5f) * 32 * (if (n > 1) 1 else 0)
            val dy = if (t.low) 0f else 4 + r() * 8
            val s = if (t.low) 11 + r() * 3 else 15 + r() * 8
            val turn = PIf + (r() - .5f) * 1.5f
            val k = (r() * 5).toInt()
            if (r() > .82f) ginkgo(t.x + dx, t.y + dy + 4, s * .7f, turn) else momiji(t.x + dx, t.y + dy, s, turn, k = k, stem = false)
        }
        if (!t.low && t.q in .5f.. .58f) acorn(t.x + 12, t.y + 18, .85f, .15f)
    }
}

/** Ковёр листьев; на заставке — каменный фонарь и тануки. */
internal fun Pen.leafHeap(low: Float) {
    val big = scene(low)
    farHill(low, "#5b2a1f" to "#2f1512")
    val r = Dice(15 + take)
    val n = ((if (big) 420 else 300) * w / 1920).toInt()
    var i = 0
    val scale = if (big) 1.75f else 1f
    // лист лежит: сплющен по высоте
    fun flat(x: Float, y: Float, s: Float, rot: Float, squeeze: Float, c: Float) = at(x, y, sx = 1f, sy = .7f) { leaf(0f, 0f, s, rot, squeeze, c) }
    fun pile(until: Float) {
        while (i < n) {
            val u = i / n.toFloat()
            if (u >= until) return
            i++
            val x = r() * (w + 40) - 20
            val y = h - nearTop(low, x) * (1.35f - u * 1.15f) - low * .1f * (1 - u)
            val s = 13 + r() * 8
            val rot = r() * TAU
            val squeeze = .65f + r() * .35f
            bright(if (u < .45f) .62f else if (u < .75f) .84f else 1f)
            flat(x, y, s * scale, rot, squeeze, r())
        }
    }
    pile(.5f); bright(1f)
    if (big) { toro(LX, groundY(low, LX, 30f), 1.25f); critter(rx, groundY(low, rx, 32f), 1.35f, Pet.Tanuki) }
    things(low, AUTUMN, if (big) 2 else 5, if (big) 560f else null, if (big) 1.25f else 1f, "30,8,4")
    val front = "#8a3f22" to "#43201a"
    nearHill(low, front)
    if (big) shades += listOf(Shade(LX, 34f, "30,8,4"), Shade(rx, 40f, "30,8,4"))
    val near = Dice(77 + take)
    settle(low, front) { x, half -> repeat(6) { k ->
        val u = half * ((k + near()) / 3 - 1)
        flat(x + u, h - nearTop(low, x + u) + near() * 5 * scale, (11 + near() * 4) * (if (half < 30) min(scale, 1.2f) else scale), near() * TAU, 1f, near())
    } }
    pile(2f); bright(1f)
}

internal fun Pen.acorn(x: Float, y: Float, s: Float, a: Float) = at(x, y, a, s) {
    fill(linear(-7f, 0f, 7f, 0f, 0f to "#e0a35a", 1f to "#96561f")); begin(); move(-7.5f, -9f); curve(-8f, 2f, -3f, 6f, 0f, 8f); curve(3f, 6f, 8f, 2f, 7.5f, -9f); close(); fill()
    fill("#5c3a20"); ellipse(0f, -10f, 9.5f, 5.5f); fillBox(-1.3f, -19f, 2.6f, 6f)
}

/** Торо — каменный фонарь. */
private fun Pen.toro(x: Float, y: Float, s: Float) = at(x, y, sx = s) {
    fun stone() = fill(linear(-32f, 0f, 32f, 0f, 0f to "#b9b2a8", 1f to "#6b655f"))
    stone(); fillBox(-24f, -10f, 48f, 18f, 3f); fillBox(-9f, -44f, 18f, 36f, 2f); fillBox(-22f, -52f, 44f, 10f, 3f); fillBox(-17f, -78f, 34f, 27f)
    fill(fireGlow(0f, -64f, 17f)); fillBox(-11f, -75f, 22f, 21f); stroke("#5e5852", 2.4f); seg(0f, -76f, 0f, -53f)
    stone(); begin(); move(-36f, -74f); quad(-14f, -82f, -8f, -95f); line(8f, -95f); quad(14f, -82f, 36f, -74f); line(30f, -78f); line(-30f, -78f); close(); fill()
    ellipse(0f, -100f, 6f, 7.5f)
    momiji(-19f, -87f, 11f, -.5f, k = 2); momiji(20f, -84f, 9f, .6f, k = 0)
}

/** Листья на значке профиля. */
internal fun Pen.crown(cx: Float, cy: Float, r: Float) = at {
    shadow("rgba(0,0,0,.55)", 6f, 2f)
    momiji(cx - r * .52f, cy - r * .74f, r * .5f, -.75f, k = 0); momiji(cx + r * .52f, cy - r * .74f, r * .5f, .75f, k = 3); momiji(cx, cy - r * .8f, r * .72f, .12f, k = 2)
}
