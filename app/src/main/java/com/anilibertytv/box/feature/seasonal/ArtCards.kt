package com.anilibertytv.box.feature.seasonal

import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

// Кромка карточек: у каждого времени года [EDGES] видов — разные и сугробы, и то, что на них.

internal const val EDGES = 12

/**
 * Выше кромки карточки на столько поднимается самое высокое украшение. В сетке между рядами 22 dp: фигурка на
 * карточке в фокусе (×1,06) должна в них поместиться — иначе у верхнего ряда её срезает край сетки ([cardRoom]).
 */
internal const val EDGE_TALL = 30f

/**
 * В каком порядке виды достаются карточкам: у соседей украшение в разных углах, а похожие виды (i и i + 6)
 * не стоят рядом. Первые шесть — все непохожие: слабым приставкам хватает их.
 */
internal val EDGE_ORDER = intArrayOf(0, 3, 7, 10, 2, 5, 9, 1, 4, 6, 11, 8)

/** Верхний угол карточки, где стоит украшение. [m] — куда оно смотрит. */
internal class Corner(private val w: Float, val i: Int) {
    private val right = (i % 2 == 1) != (i >= 6)
    val m = if (right) 1f else -1f
    /** Точка на [u] от угла вдоль кромки. */
    fun at(u: Float) = if (right) w - u else u
}

/**
 * На чём стоят украшения: верх снега, а без снега — сама кромка карточки. Всё, что стоит, стоит В нём: основание
 * прикрывает тот же снег (листья, трава), рядом — мягкая тень. Поверх кромки ничего не приклеено.
 */
private class Ground(private val x0: Float, private val step: Float, private val top: FloatArray) {
    /** Верх в точке [u] от угла с украшением: чем выше, тем меньше. */
    fun y(u: Float): Float {
        val p = ((u - x0) / step).coerceIn(0f, top.size - 1.001f)
        val i = p.toInt()
        return top[i] + (top[i + 1] - top[i]) * (p - i)
    }
}

private fun smooth(v: Float) = QuietMap.smooth(v)

/** Тень не чёрная: на снегу чёрная отделяет предмет от него. */
private fun Pen.soft() = shadow("rgba(20,38,66,.4)", 4f, 1f)

// ---------- зима ----------

/** Снег одной карточки: [thick] — сколько его, [peaks] — где горки и какие, [tongue] — где свисает, [reach] — докуда лежит от угла с украшением, [seat] — ровное место под украшение: от и до. */
private class Snow(
    val thick: Float, val peaks: List<Pair<Float, Float>>, val seat: Pair<Float, Float>,
    val tongue: List<Pair<Float, Float>> = emptyList(), val reach: Float = 1f, val icicles: Boolean = false,
)

private val SNOW = listOf(
    Snow(1f, listOf(.4f to 6f), 0f to 40f, listOf(.62f to 8f)),
    Snow(.7f, listOf(.75f to 14f), 0f to 22f),                                       // высокий сугроб у края
    Snow(.9f, listOf(.8f to 9f), 16f to 48f, listOf(.5f to 9f, .7f to 6f), icicles = true),
    Snow(.55f, listOf(.6f to 6f), 0f to 24f, reach = .68f),                          // часть уже осыпалась
    Snow(1.5f, listOf(.6f to 6f), 0f to 36f, listOf(.45f to 9f)),                    // толстая шапка
    Snow(.7f, listOf(.62f to 8f), 22f to 50f),                                       // тонкий слой волной
    Snow(1.1f, listOf(.62f to 13f), 0f to 30f, listOf(.5f to 5f), icicles = true),
    Snow(.8f, listOf(.35f to 7f), 0f to 46f, listOf(.42f to 9f), reach = .8f),
    Snow(1.35f, listOf(.75f to 7f, .45f to 5f), 0f to 24f, listOf(.55f to 10f)),
    Snow(.6f, listOf(.45f to 11f, .8f to 6f), 8f to 66f),
    Snow(.9f, listOf(.7f to 5f), 8f to 54f, listOf(.48f to 8f, .6f to 5f), icicles = true),
    Snow(1.2f, listOf(.4f to 6f), 0f to 28f, reach = .6f),
)

/** Высота снега там, где стоит предмет. */
private const val SEAT = 8f

/** Цвет снега зависит только от высоты: снег перед предметом сливается с остальным без шва. */
private fun Pen.snowy() = fill(linear(0f, -18f, 0f, 14f, 0f to "#fff", .55f to "#f0f6fd", 1f to "#b9cfe6"))

/** Снег по верху карточки: у каждой свой — от тонкой присыпки до шапки с языками и сосульками. */
private fun Pen.cap(w: Float, i: Int, c: Corner): Ground {
    val s = SNOW[i]
    val r = Dice(i * 97 + 13)
    val bumps = FloatArray(40) { r() }
    fun noise(u: Float, k: Int): Float { val p = max(0f, u) / 24 + k; val n = p.toInt(); return bumps[n % 40] + (bumps[(n + 1) % 40] - bumps[n % 40]) * smooth(p - n) }
    fun bell(u: Float, at: Float, wide: Float) = ((u - at) / wide).let { exp(-it * it) }
    fun drift(from: Float, to: Float, thick: Float, peaks: List<Pair<Float, Float>>, tongue: List<Pair<Float, Float>>, seat: Pair<Float, Float>?): Ground {
        val n = (to - from).toInt()
        val step = (to - from) / n
        val top = FloatArray(n + 1)
        val bottom = FloatArray(n + 1)
        for (k in 0..n) {
            val u = from + k * step
            // края круглые, как у настоящей шапки снега, а не сходят на нет остриём
            val d = min(1f, min(u - from, to - u) / 15f).coerceAtLeast(0f)
            val e = sqrt(1 - (1 - d) * (1 - d))
            var up = (3 + noise(u, 0) * 5) * thick
            for ((at, tall) in peaks) up += tall * bell(u / w, at, .13f)
            if (seat != null) { val flat = smooth(1 - max(seat.first - u, u - seat.second) / 16); up += (max(SEAT, 4 + 4 * thick) - up) * flat }
            var down = (1.5f + noise(u, 17) * 4) * thick
            // язык свисает только посередине: по углам карточки — оценка, «Новая» и отметка
            val x = c.at(u)
            for ((at, l) in tongue) down += l * bell(u / w, at, .06f) * (.3f + .7f * smooth((x - w * .34f) / (w * .1f)) * smooth((w - 108 - x) / (w * .1f)))
            top[k] = 2 - min(up, 19f) * e
            bottom[k] = 2 + down * e
        }
        begin(); move(c.at(from), 2f)
        for (k in 0..n) line(c.at(from + k * step), top[k])
        for (k in n downTo 0) line(c.at(from + k * step), bottom[k])
        close(); fill()
        return Ground(from, step, top)
    }
    if (s.icicles) for (k in 0..4) { val x = w * .4f + k * 11 + r() * 5; if (x < w - 134) icicle(x, 4f, 8 + r() * 11) }
    lateinit var ground: Ground
    at {
        shadow("rgba(0,0,0,.45)", 8f, 3f)
        snowy()
        // то, что осталось с другого края
        if (s.reach < .75f) drift(w * (s.reach + .1f), w + 2, .5f, listOf((s.reach + 1.1f) / 2 to 3f), emptyList(), null)
        ground = drift(-3f, if (s.reach == 1f) w + 3 else w * s.reach, s.thick, s.peaks, s.tongue, s.seat)
    }
    return ground
}

/** Край шапки: снаружи карточки снега нет. */
private const val CAP_EDGE = -2f

/** Предмет в снегу: ниже верха сугроба его не видно. */
private inline fun Pen.above(c: Corner, g: Ground, u: Float, half: Float, block: Pen.() -> Unit) = at {
    begin(); move(c.at(u - half), -90f)
    for (k in 0..24) { val x = u - half + half * 2 * k / 24; line(c.at(x), g.y(x) + 1.5f) }
    line(c.at(u + half), -90f); close(); clip()
    soft(); block()
}

/** Снег, наметённый к предмету: прикрывает его основание от [from] до [to], посередине на [up] выше самого сугроба. */
private fun Pen.tuck(c: Corner, g: Ground, from: Float, to: Float, up: Float) {
    val a = max(from - 9, CAP_EDGE)
    val b = to + 9
    fun rise(u: Float) = up * (.85f + .15f * sin(u * .6f)) * smooth(min(u - a, b - u) / min(12f, (b - a) / 2))
    fun wave(more: Float, deep: Float) {
        val n = 24
        begin(); move(c.at(a), g.y(a) + 1)
        for (k in 0..n) { val u = a + (b - a) * k / n; line(c.at(u), g.y(u) - rise(u) * (1 + more) - more) }
        for (k in n downTo 0) { val u = a + (b - a) * k / n; line(c.at(u), g.y(u) + deep * sin(PIf * k / n) + .5f) }
        close(); fill()
    }
    // тонкая тень там, где предмет входит в снег
    at { alpha(.5f); fill("rgba(96,128,170,.45)"); begin(); clipTo(c, a + 6, b - 6); wave(.35f, 0f) }
    snowy(); wave(0f, 3f)
}

/** Ограничить рисование полосой от [from] до [to]. */
private fun Pen.clipTo(c: Corner, from: Float, to: Float) { val x = c.at(from); val y = c.at(to); begin(); box(min(x, y), -90f, kotlin.math.abs(y - x), 130f); clip() }

/** Фигурка сидит в снегу и смотрит внутрь карточки. [half] — полширины её основания в её же единицах. */
private fun Pen.sit(c: Corner, g: Ground, u: Float, s: Float, half: Float, up: Float = 2.2f, block: Pen.() -> Unit) {
    above(c, g, u, 46f) { at(c.at(u), g.y(u) + 1.5f, sx = s * -c.m, sy = s) { block() } }
    tuck(c, g, u - half * s, u + half * s, up)
}

/** Цветок камелии наполовину в снегу. */
private fun Pen.inSnow(c: Corner, g: Ground, at: Float, r: Float, turn: Float) {
    val u = max(at, r * .85f)
    above(c, g, u, 40f) { camellia(c.at(u), g.y(u) - r * .5f, r, turn) }
    tuck(c, g, u - r * .6f, u + r * .6f, r * .2f)
}

internal fun Pen.snowCard(w: Float, i: Int, newYear: Boolean) {
    val c = Corner(w, i)
    val r = Dice(i * 41 + 7)
    // хвоя и листья растут из-под снега: сначала они, потом сугроб
    fun leaves(u: Float, s: Float, vararg turns: Float) = at { soft(); for (a in turns) gloss(c.at(u), 0f, s, a * c.m) }
    fun twigs() = at { soft(); pine(c.at(6f), 0f, 22f, .75f * c.m, r, snowy = false); pine(c.at(15f), 0f, 19f, -.55f * c.m, r, snowy = false) }
    when (i) {
        0 -> leaves(9f, 20f, 1.2f, -1.2f)
        1, 4, 8 -> twigs()
        3 -> leaves(9f, 20f, 1.15f, -1.15f, .1f)
        6 -> { leaves(8f, 21f, .9f, -.2f); leaves(20f, 18f, -.9f) }
        7 -> leaves(8f, 18f, 1.2f, .3f)
        11 -> leaves(12f, 20.5f, .8f, -.05f, -.95f)
    }
    val g = cap(w, i, c)
    fun berry(u: Float, s: Float) { above(c, g, u, 30f) { berries(c.at(u), g.y(u) - s * .5f, s) }; tuck(c, g, u - s * 1.5f, u + s * 1.9f, s * .55f) }
    when (i) {
        0 -> { inSnow(c, g, 31f, 10f, r() * TAU); inSnow(c, g, 9f, 15f, r() * TAU) }
        1 -> berry(10f, 4.2f)
        2 -> if (newYear) sit(c, g, 32f, .5f, 22f) { at(sx = .5f) { daruma(0f, 2f, 1f) } } else sit(c, g, 32f, .66f, 23f, 1.6f) { usagi(0f, 0f, 1f) }
        3 -> inSnow(c, g, 9f, 15f, r() * TAU)
        4 -> if (newYear) sit(c, g, 28f, .72f, 10f) { mikanFruit() } else sit(c, g, 27f, .95f, 6f) { at(0f, -17f) { cone(0f, 0f, 1f) } }
        5 -> sit(c, g, 36f, .66f, 12f) { bird("#ffffff", "#dfe6ee", "#2b2f36") }
        6 -> { berry(23f, 3.4f); berry(9f, 4.2f) }
        7 -> { inSnow(c, g, 41f, 7f, r() * TAU); inSnow(c, g, 25f, 9f, r() * TAU); inSnow(c, g, 7f, 12f, r() * TAU) }
        8 -> inSnow(c, g, 10f, 12f, r() * TAU)
        9 -> if (newYear) sit(c, g, 30f, .58f, 17f) { mochi() } else { sit(c, g, 53f, .42f, 23f, 1.4f) { usagi(0f, 0f, 1f, -1f) }; sit(c, g, 21f, .62f, 23f, 1.6f) { usagi(0f, 0f, 1f) } }
        10 -> { sit(c, g, 40f, .5f, 12f) { bird("#ffffff", "#dfe6ee", "#2b2f36") }; sit(c, g, 20f, .6f, 12f) { bird("#ffffff", "#dfe6ee", "#2b2f36") } }
        else -> berry(12f, 4.6f)
    }
}

private fun Pen.mikanFruit() {
    fill(radial(-5f, -15f, 1f, 20f, 0f to "#ffd27a", .4f to "#ff9a2b", 1f to "#d9620c")); ellipse(0f, -11f, 13f, 12f)
    gloss(0f, -22f, 9f, 1.15f)
}

// ---------- весна ----------

/** Веточка из-за угла карточки: цветы, бутоны и птичка — на ней самой. */
private class Twig(private val w: Float, private val long: Float, private val low: Float) {
    fun u(t: Float) = (1 - t) * (1 - t) * -12 + 2 * (1 - t) * t * 4 + t * t * w * long
    fun y(t: Float) = (1 - t) * (1 - t) * low + 2 * (1 - t) * t * 2 + t * t * -7
    /** Какой точке ветки соответствует расстояние от угла. */
    fun at(u: Float): Float { var a = 0f; var b = 1f; repeat(14) { val m = (a + b) / 2; if (u(m) < u) a = m else b = m }; return a }
}

/** Весна: веточки сакуры, россыпь лепестков, бутоны, птичка. */
internal fun Pen.sprig(w: Float, i: Int) {
    val c = Corner(w, i)
    val r = Dice(i * 71 + 5)
    fun lie(x: Float, y: Float, s: Float) = petal(x, y, s, PIf / 2 + (r() - .5f) * .5f, .62f, 1f, r())
    // лепестки лежат на кромке плашмя, а не висят над ней
    fun strew(n: Int, from: Float, to: Float) = repeat(n) { lie(c.at(w * (from + r() * (to - from))), -1.2f - r() * 1.2f, 6.5f + r() * 3) }
    // горка лепестков
    fun heap(u: Float, half: Float, n: Int, up: Float) = at { shadow("rgba(70,10,36,.3)", 3f, 1f); repeat(n) { k -> val q = (k + r()) / n * 2 - 1; lie(c.at(u + q * half), -up * (1 - q * q) * r(), 7 + r() * 3) } }
    fun flower(u: Float, y: Float, s: Float) = blossom(c.at(u), y, s, r() * TAU, r())
    fun bud(u: Float, y: Float, side: Float = 1f) {
        val x = c.at(u) - c.m * 4 * side
        stroke("#6b4a3a", 1.8f); begin(); move(c.at(u), y + 1); quad(c.at(u), y - 5, x, y - 7); stroke()
        fill("#e0608c"); ellipse(x - c.m * 1.6f * side, y - 10, 3.6f, 5.2f, -.35f * c.m * side); fill("#6b4a3a"); circle(x, y - 6.4f, 2f)
    }
    fun twig(long: Float, width: Float = 4f): Twig {
        roundCaps(); stroke("#4a2f2c", width)
        // под кромкой справа — оценка, слева — «Новая» и отметка: ветка там почти не спускается
        val low = 9f
        begin(); move(c.at(-12f), low); quad(c.at(4f), 2f, c.at(w * long), -7f); stroke()
        return Twig(w, long, low)
    }
    fun Twig.flower(u: Float, s: Float) = at(u).let { t -> flower(u(t), y(t) - 1, s) }
    fun Twig.bud(u: Float, side: Float = 1f) = at(u).let { t -> bud(u(t), y(t), side) }
    val green = Triple("#b7d36b", "#7ea23c", "#4d6a24")
    fun birdAt(u: Float, y: Float) {
        at(c.at(u), y, sx = .62f * -c.m, sy = .62f) { soft(); bird(green.first, green.second, green.third) }
        // лапки держатся за ветку
        roundCaps(); stroke("#8a5a2c", 1.8f); for (q in floatArrayOf(-2.6f, 2.6f)) seg(c.at(u + q), y - 1, c.at(u + q - 1), y + 2.4f)
    }
    at {
        shadow("rgba(0,0,0,.45)", 6f, 2f)
        when (i) {
            0 -> { strew(4, .5f, .95f); val t = twig(.36f); t.flower(w * .3f, 9f); t.flower(38f, 11f); t.flower(-5f, 11f); t.flower(16f, 14f) }
            1 -> { strew(9, .3f, .97f); flower(22f, -5f, 9f); flower(3f, -3f, 14f) }
            2 -> { strew(2, .7f, .95f); val t = twig(.55f, 3.4f); for (k in 0..5) if (k % 2 == 0) t.bud(w * (.13f + k * .08f), if (k == 2) -1f else 1f) else t.flower(w * (.13f + k * .08f), 8f); t.flower(1f, 13f) }
            3 -> { strew(5, .3f, .6f); bud(24f, -2f, -1f); flower(4f, -5f, 17f) }
            4 -> { val t = twig(.36f); birdAt(t.u(t.at(44f)), t.y(t.at(44f)) - 1); t.flower(12f, 9f); t.flower(-3f, 11f); strew(3, .6f, .9f) }
            5 -> { flower(47f, -4f, 7f); flower(31f, -5f, 10f); flower(-6f, 22f, 8f); flower(14f, -5f, 12f); flower(-2f, 6f, 11f); strew(3, .55f, .95f) }
            6 -> { val t = twig(.3f); t.bud(12f, -1f); t.bud(28f); t.bud(w * .27f, -1f); t.flower(-4f, 11f); strew(2, .45f, .6f) }
            7 -> { heap(w * .5f, 22f, 7, 4f); flower(w * .5f, -4f, 9f); flower(4f, 3f, 11f); strew(3, .7f, .95f) }
            8 -> { val t = twig(.72f, 3f); for (k in 3 downTo 0) t.flower(w * (.14f + k * .17f), 10 - k * 1.2f); t.bud(w * .69f); t.flower(-2f, 12f) }
            9 -> { heap(26f, 18f, 5, 3f); at(c.at(28f), 1f, sx = .62f * -c.m, sy = .62f) { soft(); bird(green.first, green.second, green.third) }; heap(28f, 13f, 6, 2f); flower(4f, 3f, 12f); strew(5, .35f, .95f) }
            10 -> { heap(w * .24f, 26f, 9, 6f); heap(w * .72f, 18f, 6, 4f); strew(4, .4f, .95f) } // только лепестки: ветер намёл
            else -> { bud(39f, -4f, -1f); flower(27f, -5f, 13f); flower(3f, 4f, 19f); strew(2, .6f, .8f) }
        }
    }
}

// ---------- лето ----------

private val greens = listOf("#8ed06b", "#6db858", "#a4db7c")
private val BARE = setOf(1, 4, 7, 8, 9)

/** Лето: вьюнок с цветами, подсолнух, гортензия, клевер, божья коровка, лягушка. */
internal fun Pen.vine(w: Float, i: Int) {
    val c = Corner(w, i)
    val r = Dice(i * 53 + 11)
    val len = w * (.35f + r() * .4f)
    fun v(u: Float) = -2.5f + 2 * sin(u * .055f + i)
    // пучок травы: растёт из кромки и прикрывает то, что в нём стоит
    fun tuft(u: Float, half: Float, n: Int, tall: Float) = repeat(n) { k ->
        val x = c.at(u - half + 2 * half * (k + r() * .6f) / n)
        val h = tall * (.6f + r() * .6f)
        val b = (r() - .5f) * h * .8f
        fill(linear(0f, -h, 0f, 3f, 0f to r.pick(greens), 1f to "#2c6338")); begin(); move(x - 1.8f, 3f); quad(x - .8f, -h * .5f, x + b, -h); quad(x + 1.4f, -h * .45f, x + 1.8f, 3f); close(); fill()
    }
    at {
        shadow("rgba(0,0,0,.45)", 6f, 2f)
        roundCaps()
        if (i !in BARE) {
            stroke("#4c8a45", 3f)
            begin(); move(c.at(-5f), 52f); quad(c.at(-10f), 12f, c.at(6f), v(6f))
            var u = 10f
            while (u < len) { line(c.at(u), v(u)); u += 8 }
            stroke()
            stroke("#4c8a45", 1.8f); begin(); move(c.at(len - 4), v(len - 4)); curve(c.at(len + 16), -20f, c.at(len + 26), -2f, c.at(len + 14), -7f); stroke()
            u = 14f
            while (u < len) { heart(c.at(u), v(u) + (r() - .6f) * 8, 8 + r() * 4, (r() - .5f) * 2.4f, r.pick(greens)); u += 22 + r() * 12 }
            heart(c.at(-6f), 34f, 9f, .5f, "#8ed06b"); heart(c.at(-7f), 54f, 7f, -.3f, "#a4db7c")
        }
        fun bloom(u: Float, y: Float, s: Float, k: Int) = asagao(c.at(u), y, s, asagaoColors[k % 3], r())
        // побег от цветка вдоль кромки с листьями на нём
        fun shoot(to: Float, n: Int) {
            stroke("#4c8a45", 2.4f); begin(); move(c.at(8f), 0f); quad(c.at(to * .5f), -5f, c.at(to), -3f); stroke()
            for (k in 1..n) heart(c.at(8 + (to - 8) * k / n), -3f - k % 2 * 2, 8f - k * .6f, (k % 2 - .5f) * 1.6f, greens[k % 3])
        }
        fun clovers(from: Float, n: Int, big: Float) = repeat(n) { k ->
            val u = from + k * 12 + r() * 4
            val h = 6 + r() * 7
            stroke("#4c8a45", 1.6f); seg(c.at(u), 3f, c.at(u + 1), -h)
            clover(c.at(u + 1), -h, big + r() * 1.5f, r)
        }
        when (i) {
            0 -> { bloom(len * .55f, v(len * .55f), 12f, 1); bloom(3f, -2f, 16f, 0) }
            1 -> { shoot(66f, 4); at(c.at(4f), -4f) { sunflower(0f, 0f, 16f) } }
            2 -> { bloom(len * .8f, v(len * .8f), 9f, 0); bloom(28f, v(28f), 10f, 2); bloom(3f, 0f, 13f, 1) }
            3 -> { bloom(3f, -3f, 16f, 2); heart(c.at(len * .7f), v(len * .7f) - 1, 11f, .3f, greens[0]); ladybug(c.at(len * .7f), v(len * .7f) - 7, c.m) }
            4 -> { shoot(74f, 4); at(c.at(6f), -4f) { hydrangea(0f, 0f, 14f, 1) } }
            5 -> for (k in 4 downTo 0) if (k * 24f < len) daisy(c.at(6f + k * 24), v(6f + k * 24) - 1, if (k == 0) 11f else 6f + r() * 3)
            6 -> { at(c.at(31f), v(31f)) { hydrangea(0f, 0f, 9f, 2) }; at(c.at(5f), -4f) { hydrangea(0f, 0f, 13f, 0) } }
            7 -> { tuft(26f, 26f, 14, 11f); at(c.at(24f), 1f, sx = .27f * -c.m, sy = .27f) { critter(0f, 0f, 1f, Pet.Frog) }; tuft(24f, 13f, 9, 6f); tuft(56f, 8f, 5, 8f) }
            8 -> { tuft(44f, 42f, 18, 7f); clovers(6f, 7, 5f); ladybug(c.at(58f), -13f, c.m) }
            9 -> { shoot(72f, 4); at(c.at(33f), -4f) { sunflower(0f, 0f, 10f) }; at(c.at(7f), -3f) { sunflower(0f, 0f, 14f) } }
            10 -> { for (k in 0..2) bloom(26f + k * 19, v(26f + k * 19), 7f, k); daisy(c.at(4f), -3f, 13f) }
            else -> { bloom(44f, v(44f), 8f, 2); daisy(c.at(24f), v(24f), 8f); bloom(4f, 5f, 12f, 1); butterfly(c.at(len + 6), -14f, c.m) }
        }
    }
}

/** Бабочка-голубянка. */
private fun Pen.butterfly(x: Float, y: Float, d: Float) = at(x, y, -.35f * d, d * .9f, .9f) {
    for (q in floatArrayOf(-1f, 1f)) {
        fill(linear(0f, -10f, 0f, 10f, 0f to "#bfe3ff", 1f to "#5a8df0")); ellipse(q * 6, -4f, 6f, 7f, q * .6f); ellipse(q * 5, 5f, 4f, 5f, -q * .5f)
        fill("rgba(255,255,255,.75)"); circle(q * 7.4f, -6f, 1.5f)
    }
    stroke("#2b2a35", 2f); roundCaps(); seg(0f, -6f, 0f, 8f)
}

private fun Pen.clover(x: Float, y: Float, s: Float, r: Dice) { for (k in -1..1) at(x, y, k * 1.25f) { heart(0f, -s * .8f, s * .8f, 0f, r.pick(greens)) } }

private fun Pen.daisy(x: Float, y: Float, s: Float) = at(x, y) {
    cast(s * .8f)
    fill("#fdfbee"); for (j in 0..8) at(turn = j * TAU / 9) { ellipse(0f, -s * .62f, s * .2f, s * .44f) }
    fill("#ffc845"); circle(0f, 0f, s * .32f)
}

private fun Pen.ladybug(x: Float, y: Float, d: Float) = at(x, y, sx = d, sy = 1f) {
    fill("#22201f"); circle(6.5f, 1f, 3.6f)
    fill(radial(-2f, -3f, 1f, 10f, 0f to "#ff6a55", 1f to "#c21f26")); begin(); move(-8f, 4f); curve(-9f, -8f, 7f, -8f, 6.5f, 4f); close(); fill()
    fill("#22201f"); circle(-3.5f, -1f, 1.5f); circle(2.2f, -2f, 1.4f); circle(-.5f, 2f, 1.2f)
}

// ---------- осень ----------

/** Осень: листья разных деревьев, жёлуди, грибы, хурма, каштан, стрекоза. */
internal fun Pen.fallen(w: Float, i: Int) {
    val c = Corner(w, i)
    val r = Dice(i * 37 + 3)
    fun maple(u: Float, y: Float, s: Float, k: Int, turn: Float = (r() - .5f) * 2.4f) = momiji(c.at(u), y, s, turn, .9f, k)
    fun gold(u: Float, y: Float, s: Float, turn: Float) = ginkgo(c.at(u), y, s, turn * c.m)
    // листья лежат на кромке: середина почти на ней
    // лист лежит плашмя: сплющен по высоте и всей нижней стороной касается кромки
    fun flat(u: Float, y: Float, s: Float, k: Float = r()) = at(c.at(u), y, sx = 1f, sy = .52f) { if (k > .82f) ginkgo(0f, 0f, s * .85f, r() * TAU) else momiji(0f, 0f, s, r() * TAU, 1f, (k * 60).toInt(), stem = false) }
    fun strew(n: Int, from: Float, to: Float) = repeat(n) { k -> flat(w * (from + (to - from) * (k + r() * .7f) / n), -3f, 11 + r() * 5) }
    // кучка листьев: сначала задние, потом предмет, потом передние — он стоит в них
    fun heap(u: Float, half: Float, n: Int, y: Float) = repeat(n) { k -> flat(u - half + 2 * half * (k + r() * .5f) / n, y + (r() - .5f) * 2, 9 + r() * 3) }
    fun inLeaves(u: Float, half: Float, block: Pen.() -> Unit) {
        heap(u, half + 4, 5, -3f)
        at(c.at(u), 1f, sx = -c.m, sy = 1f) { begin(); box(-60f, -90f, 120f, 91f); clip(); soft(); block() }
        fill("rgba(40,14,6,.35)"); ellipse(c.at(u), 0f, half, 2.4f)
        heap(u, half, 5, 0f)
    }
    at {
        shadow("rgba(0,0,0,.5)", 6f, 2f)
        when (i) {
            0 -> { strew(2, .34f, .8f); maple(26f, -4f, 16f, 3); maple(1f, 0f, 19f, 1, c.m * .8f) }
            1 -> { strew(2, .5f, .9f); gold(38f, -2f, 11f, .9f); gold(21f, -2f, 15f, -.5f); gold(1f, 1f, 16f, .6f) }
            2 -> { strew(3, .4f, .95f); inLeaves(29f, 11f) { acorn(0f, -7f, .85f, 1.2f) }; maple(1f, 0f, 17f, 4, c.m * .5f) }
            3 -> { inLeaves(24f, 14f) { at(sx = .78f) { mushroom(-9f, 14f, 11f, "#d2542c"); mushroom(9f, 19f, 13f, "#b8431f") } }; maple(-1f, 2f, 15f, 0, c.m); strew(2, .45f, .85f) }
            4 -> { strew(6, .14f, .97f); maple(3f, -4f, 21f, 2, c.m * .4f) }
            5 -> { gold(40f, -2f, 11f, .4f); maple(23f, -1f, 13f, 1); maple(2f, 0f, 16f, 3, c.m * .9f); strew(1, .6f, .8f) }
            6 -> { inLeaves(24f, 20f) { persimmon(-9f, 11f); persimmon(11f, 8f) }; strew(2, .4f, .8f) }
            7 -> { maple(2f, 1f, 15f, 0, c.m * .7f); flat(w * .55f, -3.5f, 15f, .3f); dragonfly(c.at(w * .55f), -11f, c.m); strew(1, .8f, .95f) }
            8 -> { for (k in 5 downTo 1) flat(6f + k * 15, -3f, 17 - k * 1.2f, k * .137f); maple(1f, -1f, 16f, 0) }
            9 -> { inLeaves(28f, 13f) { at(sx = .62f) { bird("#e08a4a", "#a9552a", "#5a2c18") } }; gold(0f, 2f, 13f, .8f); strew(3, .4f, .9f) }
            10 -> { inLeaves(24f, 13f) { at(sx = .6f) { chestnut() } }; maple(-1f, 2f, 13f, 2, c.m); flat(w * .5f, -3f, 13f, .9f) }
            else -> { for (k in 3 downTo 1) flat(w * (.1f + k * .24f), -3f, 15 - k % 2 * 3f, .9f); inLeaves(12f, 11f) { acorn(-3f, -7f, .8f, -1.1f); acorn(8f, -6f, .7f, 1.3f) } }
        }
    }
}

/** Красная стрекоза акатомбо — примета японской осени. Сидит на листе лапками в (0, 9), крылья подняты и отведены к хвосту. */
private fun Pen.dragonfly(x: Float, y: Float, d: Float) = at(x, y, -.1f * d, .78f * d, .78f) {
    fun wing(root: Float, a: Float, l: Float, c: String) = at(root, -2f, a) {
        fill(c); begin(); move(0f, 0f); curve(-4.6f, -l * .35f, -4.4f, -l * .95f, 0f, -l); curve(3.4f, -l * .9f, 2.4f, -l * .3f, 0f, 0f); close(); fill()
        fill("#b8432f"); ellipse(-1.2f, -l * .88f, 1.1f, 1.7f)
    }
    roundCaps()
    stroke("#5a1a14", 1.1f); seg(-3f, 2f, -5f, 9f); seg(0f, 2f, 0f, 9f); seg(2f, 2f, 5f, 8.6f)
    wing(-1f, .3f, 19f, "rgba(176,196,216,.75)"); wing(2f, .86f, 18f, "rgba(176,196,216,.75)")
    // хвост тонкий, к концу чуть толще
    stroke("#d8402f", 2.6f); seg(3f, 0f, 23f, -1.5f); stroke("#a92a20", 3f); seg(20.5f, -1.3f, 23.5f, -1.6f)
    fill(linear(0f, -4f, 0f, 4f, 0f to "#f0604a", 1f to "#b52d22")); ellipse(0f, 0f, 5.4f, 3.7f)
    wing(-2f, .02f, 20f, "rgba(236,245,255,.9)"); wing(1.5f, .58f, 19f, "rgba(236,245,255,.9)")
    fill("#d8402f"); circle(-7f, .3f, 3.4f); fill("#5a1a14"); circle(-8.2f, -.7f, 1.9f); fill("#fff"); circle(-8.8f, -1.3f, .6f)
}
