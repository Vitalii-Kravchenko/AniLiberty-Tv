package com.anilibertytv.box.feature.seasonal

import android.graphics.Bitmap
import android.graphics.Canvas
import kotlin.math.ceil

/** Картинка и точка в ней, за которую её ставят, крутят и качают (в единицах макета). */
internal class Sprite(val bitmap: Bitmap, val ax: Float, val ay: Float)

/** Висит на верёвке: фонарик, бумажная молния, бубенчик. */
internal class Hang(val x: Float, val y: Float, val scale: Float, val sprite: Sprite, val light: Sprite? = null)

/** Слой полосы внизу. [sway] — трава, её качает ветер; [light] — свет, он мерцает. */
internal class LowLayer(val bitmap: Bitmap, val sway: Boolean = false, val light: Boolean = false)

/** Рисует [block] один раз в картинку: левый верхний угол — ([x], [y]), единиц в ней [w] × [h]. */
internal fun picture(unit: Float, x: Float, y: Float, w: Float, h: Float, screenW: Float, screenH: Float, take: Int = 0, block: Pen.() -> Unit): Bitmap {
    val b = Bitmap.createBitmap(ceil(w * unit).toInt().coerceAtLeast(1), ceil(h * unit).toInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)
    val c = Canvas(b)
    c.scale(unit, unit)
    c.translate(-x, -y)
    Pen(c, screenW, screenH, take).block()
    b.prepareToDraw()
    return b
}

/**
 * Неподвижные картинки одного времени года для экрана [w] × [h] единиц (единица — [unit] пикселей).
 * Готовятся один раз и в фоне; на кадре — только перенос готового. В памяти — только текущее время года.
 */
internal class SeasonImages(val season: Season, val w: Float, val h: Float, val unit: Float, low: Float, top: Boolean, take: Int = 0) {
    private fun sprite(half: Float, up: Float = half, down: Float = half, block: Pen.() -> Unit) =
        Sprite(picture(unit, -half, -up, half * 2, up + down, w, h, block = block), half, up)

    /**
     * Украшение сверху рисуется крупнее и целиком уменьшается, чтобы кончалось над первой строкой любого экрана
     * ([TOP_ROOM]). Одинаково везде: подвинься оно под заголовок страницы — при каждом переходе бы ездило.
     */
    private val fit = TOP_ROOM / topDepth(season)

    /** Украшение сверху. */
    val top: Bitmap? = if (!top) null else picture(unit * fit, 0f, 0f, w / fit, TOP_H, w / fit, h / fit, take) {
        when (season) {
            Season.Winter -> pines()
            Season.NewYear -> rope()
            Season.Spring -> sakura()
            Season.Summer -> lampString()
            Season.Autumn -> maple()
        }
    }

    val hangs: List<Hang> = hung(top, w / fit, take).map { Hang(it.x * fit, it.y * fit, it.scale * fit, it.sprite, it.light) }

    private fun hung(top: Boolean, w: Float, take: Int): List<Hang> = when {
        !top -> emptyList()
        season == Season.Summer -> {
            val lamps = List(LAMPS) { k -> sprite(48f, 26f, 78f) { lamp(k) } }
            var k = take * 3
            lanternSwags(w).flatMap { g ->
                val n = if (g.k < .6f) 3 else 4
                List(n) { j -> val u = (j + .5f) / n; Hang(g.xAt(u), g.yAt(u), g.k, lamps[(k++).let { n -> (n + n / LAMPS * 3) % LAMPS }]) }
            }
        }
        season == Season.NewYear -> {
            val paper = sprite(24f, 6f, 48f) { shide(1f) }
            val bell = sprite(16f, 8f, 26f) { bell() }
            val gifts = listOf<Pen.() -> Unit>({ ema() }, { temari() }, { fan() }, { mikans() }).map { sprite(24f, 8f, 44f, it) }
            var n = take
            val light = sprite(28f, 18f, 40f) { bellLight() }
            ropeSwags(w).flatMap { g ->
                val menu = g.k < 1f
                val us = if (menu) listOf(.36f, .8f) else listOf(.14f, .38f, .62f, .86f)
                us.map { Hang(g.xAt(it), g.yAt(it) + 5 * g.k, g.k, paper) } +
                    // посередине по очереди: бубенчик и что-нибудь ещё
                    if (menu) emptyList() else listOf((n++).let { k -> if (k % 2 == 0) Hang(g.xAt(.5f), g.yAt(.5f) + 11, 1f, bell, light) else Hang(g.xAt(.5f), g.yAt(.5f) + 11, 1f, gifts[k / 2 % gifts.size]) })
            }
        }
        else -> emptyList()
    }

    /** Высота травы в полосе — по ней её качает ветер. */
    val grass = low * (if (scene(low)) .68f else .82f)

    val lowHeight = if (scene(low)) low * .68f + 320 else low * 1.2f + 60

    /** Полоса внизу, слой за слоем. */
    val low: List<LowLayer> = buildList {
        fun layer(sway: Boolean = false, light: Boolean = false, block: Pen.() -> Unit) =
            add(LowLayer(picture(unit, 0f, h - lowHeight, w, lowHeight, w, h, take, block), sway, light))
        val big = scene(low)
        when (season) {
            Season.Winter, Season.NewYear -> {
                layer { snowdrift(low, newYear = season == Season.NewYear) }
                if (big) layer(light = true) { kamakuraLight(low) }
            }
            Season.Spring -> {
                layer { carpet(low) }
                if (big) layer(light = true) { warm(LX, groundY(low, LX, 20f) - 72 * 1.35f, 128f) }
            }
            Season.Autumn -> {
                layer { leafHeap(low) }
                if (big) layer(light = true) { warm(LX, groundY(low, LX, 30f) - 80, 119f) }
            }
            Season.Summer -> Meadow(low, take).let { m ->
                layer(sway = true, block = m.back)
                layer(block = m.things)
                if (big) layer(light = true) { warm(LX + 11, h - 28 - 84, 128f) }
                layer(sway = true, block = m.front)
            }
        }
    }

    /** Украшение значка профиля: круг радиусом 40 с серединой в точке привязки. */
    val hat: Sprite = sprite(66f, 84f, 30f) {
        when (season) {
            Season.Winter -> kasa(0f, 0f, 40f)
            Season.NewYear -> mikan(0f, 0f, 40f)
            Season.Spring -> hairClip(0f, 0f, 40f)
            Season.Summer -> straw(0f, 0f, 40f)
            Season.Autumn -> crown(0f, 0f, 40f)
        }
    }

    /** Летящее. Тень — в самой картинке: видно и на светлом постере. */
    val air: List<Sprite> = when (season) {
        Season.Winter, Season.NewYear -> listOf(
            sprite(16f) { shadow("rgba(0,20,45,.55)", 5f); snowDot(DOT) },
        ) + List(CRYSTALS) { k -> sprite(28f) { shadow("rgba(0,20,45,.6)", 5f); crystal(CRYSTAL, k) } }
        Season.Spring -> listOf(.2f, .8f).map { c -> sprite(26f) { shadow("rgba(40,0,20,.45)", 5f, 1f); petal(0f, 0f, PETAL, 0f, 1f, 1f, c) } } +
            sprite(26f) { shadow("rgba(40,0,20,.45)", 5f, 1f); blossom(0f, 0f, PETAL, .3f, .8f) }
        Season.Summer -> listOf(sprite(GLOW) { firefly(GLOW) })
        Season.Autumn -> List(MAPLES) { k -> sprite(42f) { shadow("rgba(0,0,0,.45)", 5f, 1f); momiji(0f, 0f, LEAF, 0f, k = k) } } +
            sprite(42f) { shadow("rgba(0,0,0,.45)", 5f, 1f); ginkgo(0f, 0f, LEAF * .85f, 0f) }
    }

    companion object {
        const val TOP_H = 104f

        /** Размеры, в которых нарисовано летящее; на экране оно такое же или меньше. */
        const val DOT = 5f
        const val CRYSTAL = 18f
        const val PETAL = 19f
        const val GLOW = 28f
        const val LEAF = 31f

        /** Выше безопасной зоны (SafeV, 27 dp — это 54) ни у одного экрана ничего нет. */
        const val TOP_ROOM = 52f

        /** Докуда свисает украшение, как оно нарисовано. */
        private fun topDepth(season: Season): Float = when (season) {
            Season.Winter -> 62f
            Season.NewYear -> 64f
            Season.Spring -> 70f
            Season.Summer -> 78f
            Season.Autumn -> 64f
        }
    }
}

/** Кромка карточки шириной [w] единиц, [variant] — какая из [EDGES]. */
internal fun cardEdge(season: Season, unit: Float, w: Float, variant: Int): Bitmap =
    picture(unit, -EDGE_SIDE, -EDGE_UP, w + EDGE_SIDE * 2, EDGE_UP + EDGE_DOWN, w, 0f) {
        when (season) {
            Season.Winter, Season.NewYear -> snowCard(w, variant, newYear = season == Season.NewYear)
            Season.Spring -> sprig(w, variant)
            Season.Summer -> vine(w, variant)
            Season.Autumn -> fallen(w, variant)
        }
    }

internal const val EDGE_SIDE = 32f
internal const val EDGE_UP = 36f
internal const val EDGE_DOWN = 72f
