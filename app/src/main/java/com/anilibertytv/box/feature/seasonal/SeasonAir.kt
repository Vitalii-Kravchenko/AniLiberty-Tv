package com.anilibertytv.box.feature.seasonal

import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import com.anilibertytv.box.core.designsystem.AnimationMode
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sign
import kotlin.math.sin

/** Насколько видно летящее в этой точке: 0…1. Не лямбда: та упаковывала бы числа в объекты на каждом кадре. */
internal fun interface Quiet { fun at(x: Float, y: Float): Float }

/**
 * Летящее: снег, лепестки, светлячки, листья (§16). Число частиц постоянное, на кадре ничего не создаётся:
 * место каждой считается из времени, картинка переносится готовой.
 */
internal class SeasonAir(private val season: Season, mode: AnimationMode, private val w: Float, private val h: Float) {
    private val full = mode == AnimationMode.Full
    private val list: List<Speck> = specks(mode)
    val count: Int get() = list.size

    private class Speck(
        val kind: Int, val x: Float, val y: Float, val size: Float, val speed: Float,
        val a: Float, val p: Float, val f: Float, val sway: Float, val spin: Float,
    )

    /** Число из макета — для экрана 16:9; на широком летящего больше, а гуще не становится. */
    private fun n(count: Int) = (count * w / 1920f).toInt()

    private fun specks(mode: AnimationMode): List<Speck> {
        if (mode == AnimationMode.Off) return emptyList()
        val out = mutableListOf<Speck>()
        fun fly(seed: Int, count: Int, from: Float, to: Float, speed: Float, kind: (Float) -> Int) {
            val r = Dice(seed)
            repeat(n(count)) {
                val x = r() * (w + 140) - 70
                val y = r() * (h + 120)
                val s = from + r() * (to - from)
                val v = speed * (.7f + r() * .6f)
                val p = r() * TAU
                val f = .5f + r() * .6f
                val a = .7f + r() * .3f
                val c = r()
                out += Speck(kind(c), x, y, s, v, a, p, f, 0f, if (c > .5f) 1f else -1f)
            }
        }
        when (season) {
            Season.Winter, Season.NewYear -> {
                val r = Dice(7)
                fun add(count: Int, kind: Int, from: Float, to: Float, v: Float, a: Float) {
                    val total = n(count)
                    for (i in 0 until total) out += Speck(
                        if (kind == 0) 0 else 1 + i % CRYSTALS, r() * (w + 80) - 40, (i + r()) / total * (h + 100), from + r() * (to - from), v * (.8f + r() * .4f),
                        a * (.75f + r() * .25f), r() * TAU, .5f + r() * .7f, 10 + r() * 22, (r() - .5f) * .9f,
                    )
                }
                if (full) { add(44, 0, 1.4f, 2.6f, 42f, .6f); add(26, 0, 3f, 4.6f, 74f, .8f); add(26, 1, 8f, 11f, 84f, .85f); add(18, 1, 12f, 18f, 104f, .95f) }
                else { add(12, 0, 1.8f, 2.8f, 42f, .6f); add(8, 0, 3f, 4.4f, 60f, .8f); add(14, 1, 9f, 15f, 72f, .9f) }
            }
            Season.Spring -> fly(21, if (full) 60 else 22, 10f, 19f, if (full) 52f else 46f) { if (it > .93f) 2 else if (it > .5f) 1 else 0 }
            Season.Summer -> fly(43, if (full) 46 else 18, 2.2f, 4f, 14f) { 0 }
            Season.Autumn -> fly(64, if (full) 34 else 13, 17f, 31f, if (full) 62f else 54f) { if (it > .82f) MAPLES else (it * 60).toInt() % MAPLES }
        }
        return out
    }

    private val matrix = Matrix()
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG).apply {
        if (season == Season.Summer) xfermode = PorterDuffXfermode(PorterDuff.Mode.ADD)
    }

    /** [t] — секунды: Double, иначе за ночь на заставке движение стало бы ступенчатым. Холст уже в единицах макета. */
    fun draw(c: Canvas, images: SeasonImages, t: Double, alpha: Float, quiet: Quiet) {
        val u = 1 / images.unit
        for (i in list.indices) {
            val s = list[i]
            var x: Float
            var y: Float
            var rot = 0f
            var squeeze = 1f
            var a = s.a
            val nominal: Float
            when (season) {
                Season.Winter, Season.NewYear -> {
                    y = wrap(s.y + s.speed * t, h + 100) - 50
                    x = s.x + if (full) wave(t, s.f, s.p) * s.sway else 0f
                    rot = s.p + if (full) turn(t * s.spin) else 0f
                    nominal = if (s.kind == 0) SeasonImages.DOT else SeasonImages.CRYSTAL
                }
                Season.Spring -> {
                    y = wrap(s.y + s.speed * t, h + 120) - 60
                    x = wrap(s.x + (if (full) 26 * t + wave(t, s.f, s.p) * 46 else 16 * t) + 70, w + 140) - 70
                    rot = s.p + if (full) turn(t * s.f * .8) else 0f
                    squeeze = if (full) wave(t, s.f * 1.7f, s.p + QUARTER) else .8f * s.spin
                    squeeze = max(.18f, abs(squeeze)) * sign(squeeze)
                    nominal = SeasonImages.PETAL
                }
                Season.Summer -> {
                    y = h + 50 - wrap(h + 120 - s.y + s.speed * t, h + 120)
                    x = s.x + if (full) wave(t, s.f * .7f, s.p) * 60 + wave(t, s.f * 1.9f, s.p * 2) * 14 else 0f
                    a *= if (full) .35f + .65f * (.5f + .5f * wave(t, s.f * 2, s.p)).pow(1.5f) else .8f
                    nominal = 4f
                }
                Season.Autumn -> {
                    y = wrap(s.y + s.speed * t, h + 120) - 60
                    x = wrap(s.x - (if (full) 20 * t - wave(t, s.f, s.p) * 60 else 12 * t) + 70, w + 140) - 70
                    rot = s.p + if (full) wave(t, s.f * 1.3f, s.p) * 1.1f else 0f
                    squeeze = if (full) wave(t, s.f * 1.2f, s.p * 2 + QUARTER) else .85f
                    squeeze = max(.25f, abs(squeeze)) * sign(squeeze)
                    nominal = SeasonImages.LEAF
                }
            }
            a *= alpha * quiet.at(x, y)
            val level = (a * 255).toInt()
            if (level <= 2) continue
            val sprite = images.air[s.kind]
            val k = s.size / nominal
            matrix.setScale(u, u)
            matrix.postTranslate(-sprite.ax, -sprite.ay)
            matrix.postScale(k * squeeze, k)
            if (rot != 0f) matrix.postRotate(rot * 57.29578f)
            matrix.postTranslate(x, y)
            paint.alpha = level.coerceAtMost(255)
            c.drawBitmap(sprite.bitmap, matrix, paint)
        }
    }

    private fun wrap(v: Double, m: Float): Float { val r = v % m; return (if (r < 0) r + m else r).toFloat() }
    private fun turn(v: Double): Float = (v % (2 * PI)).toFloat()
    private fun wave(t: Double, f: Float, p: Float): Float = sin(t * f + p).toFloat()

    private companion object { const val QUARTER = (PI / 2).toFloat() }
}
