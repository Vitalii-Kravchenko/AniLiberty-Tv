package com.anilibertytv.box.feature.seasonal

import kotlin.math.max

// Весна: сакура (§16)

/** Лепесток сакуры, острым концом вниз; середина в (0, 0). */
internal fun Pen.petal(x: Float, y: Float, s: Float, rot: Float, squeeze: Float, a: Float, c: Float) = at(x, y, rot, squeeze, 1f) {
    dim(a)
    fill(linear(0f, s * .6f, 0f, -s, 0f to if (c > .5f) "#ee8fb0" else "#e67aa1", 1f to if (c > .5f) "#fff0f4" else "#ffd0de"))
    begin(); move(0f, s * .75f); curve(-s * .85f, s * .2f, -s * .7f, -s * .8f, -s * .16f, -s); line(0f, -s * .76f); line(s * .16f, -s)
    curve(s * .7f, -s * .8f, s * .85f, s * .2f, 0f, s * .75f); fill()
}

/** Цветок сакуры. */
internal fun Pen.blossom(x: Float, y: Float, r: Float, rot: Float, c: Float = .7f) = at(x, y, rot) {
    cast(r * .85f)
    for (i in 0..4) at(turn = i * TAU / 5) {
        fill(linear(0f, 0f, 0f, -r, 0f to "#e4628f", .42f to if (c > .5f) "#ffc3d5" else "#fba9c3", 1f to if (c > .5f) "#fff2f6" else "#ffdbe6"))
        stroke("rgba(190,80,120,.35)", max(.5f, r * .03f))
        begin(); move(0f, 0f); curve(-r * .62f, -r * .3f, -r * .6f, -r * .92f, -r * .15f, -r); line(0f, -r * .84f); line(r * .15f, -r)
        curve(r * .6f, -r * .92f, r * .62f, -r * .3f, 0f, 0f); fill(); stroke()
    }
    stroke("#c43f70", max(.6f, r * .04f)); fill("#ffd886")
    for (i in 0..7) {
        val a = i * TAU / 8 + .3f
        val l = r * (.26f + .12f * (i % 2))
        seg(0f, 0f, px(a, l), py(a, l)); circle(px(a, l), py(a, l), max(.9f, r * .065f))
    }
}

internal fun Pen.sakura() = branch(31, "#3b2523", "#80594f") { tips, r ->
    // плакучие плети: мелкие цветы и бутоны вразнобой
    for (t in tips) if (!t.low && t.q in .3f.. .4f) {
        val l = 20 + r() * 14
        stroke("#6b4a41", 1.6f); begin(); move(t.x, t.y - 6); quad(t.x + 6, t.y + l * .4f, t.x + 2, t.y + l); stroke()
        for (k in 1..4) { val u = k / 4f; if (k % 2 == 0) blossom(t.x + 5 * u, t.y + l * u, 6 + r() * 2, r() * TAU, r()) else { fill("#e0608c"); ellipse(t.x + 6 * u - 4, t.y + l * u, 2.6f, 4f, .5f) } }
    }
    for (t in tips) {
        if (t.q < .2f) {
            fill("#e0608c"); ellipse(t.x, t.y + 4, 4f, 6.5f); fill("#6b3a3f"); circle(t.x, t.y - 1, 3f)
            continue
        }
        val n = if (t.low) 1 else 1 + (t.q * 3.2f).toInt()
        repeat(n) {
            val dx = (r() - .5f) * 30 * (if (n > 1) 1 else 0)
            val dy = if (t.low) 0f else (r() - .35f) * 17
            blossom(t.x + dx, t.y + dy, if (t.low) 9 + r() * 3 else 11 + r() * 7, r() * TAU, r())
        }
    }
}

/** Ковёр лепестков внизу; на заставке — фонарь и котик. */
internal fun Pen.carpet(low: Float) {
    val big = if (scene(low)) 1.5f else 1f
    val near = Dice(77 + take)
    // лепестки лежат плашмя, а у предметов их намело больше
    fun lying(r: Dice) = (if (r() > .5f) PIf else -PIf) / 2 + (r() - .5f) * .9f
    val drift: Cover = { x, half -> repeat(9) { k ->
        val u = half * ((k + near()) / 4.5f - 1)
        petal(x + u, h - nearTop(low, x + u) - 1 + near() * 5 * big, (6 + near() * 3) * big, lying(near), .55f + near() * .25f, 1f, near())
    } }
    hills(low, "#8d5470" to "#54314a", "#f3bfd0" to "#a5647f", drift) {
        if (scene(low)) {
            bonbori(LX, groundY(low, LX, 20f), 1.35f)
            critter(rx, groundY(low, rx, 32f), 1.35f, Pet.Cat)
            things(low, SPRING, 2, 560f, 1.25f, "90,25,60")
            shades += listOf(Shade(LX, 24f, "90,25,60"), Shade(rx, 40f, "90,25,60"))
        } else things(low, SPRING, 5, tint = "90,25,60")
    }
    val r = Dice(9 + take)
    val n = ((low * 4 + 90) * w / 1920).toInt()
    repeat(n) {
        val x = r() * (w + 10)
        val d = r()
        petal(x, h - nearTop(low, x) + d * low * .55f, (6 + r() * 5) * big, lying(r), .5f + r() * .5f, .95f, r())
    }
}

/** Бонбори — фонарь под цветущей сакурой. */
private fun Pen.bonbori(x: Float, y: Float, s: Float) = at(x, y, sx = s) {
    fill("#5a2a2c"); fillBox(-3f, -52f, 6f, 58f); fillBox(-15f, -2f, 30f, 6f)
    fill(fireGlow(0f, -72f, 30f)); begin(); move(-15f, -52f); line(-22f, -92f); line(22f, -92f); line(15f, -52f); close(); fill()
    stroke("#5a2a2c", 2f); seg(-5f, -52f, -8f, -92f); seg(5f, -52f, 8f, -92f)
    blossom(0f, -71f, 8f, .2f, .9f)
    fill("#7c383a"); begin(); move(-30f, -91f); quad(-10f, -97f, 0f, -108f); quad(10f, -97f, 30f, -91f); close(); fill()
    fillBox(-18f, -54f, 36f, 5f)
}

/** Три цветка на значке профиля. */
internal fun Pen.hairClip(cx: Float, cy: Float, r: Float) = at {
    shadow("rgba(0,0,0,.5)", 5f, 2f)
    blossom(cx - r * .5f, cy - r * .8f, r * .38f, .5f, .3f); blossom(cx + r * .5f, cy - r * .8f, r * .38f, .9f, .4f); blossom(cx, cy - r * .98f, r * .52f, .2f, .9f)
}
