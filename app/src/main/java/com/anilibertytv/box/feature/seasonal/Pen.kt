package com.anilibertytv.box.feature.seasonal

import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import kotlin.math.PI

internal const val TAU = (PI * 2).toFloat()

/**
 * Перо для сезонных рисунков (§16). Те же команды, что у холста в утверждённом макете
 * `design/seasons.html`, — рисунки перенесены из него как есть и выглядят так же.
 *
 * Единица — пиксель макета 1920 × 1080, то есть половина dp; [w] и [h] — размер экрана в этих единицах.
 * Рисуем не на экран, а один раз в картинку, в фоне: на кадре отсюда ничего не вызывается.
 * [take] — который из видов рисуем: на разных вкладках холмы, ветки и фигурки разные.
 */
internal class Pen(val c: Canvas, val w: Float, val h: Float, val take: Int = 0) {
    /** Тени под фигурками: ложатся, когда нарисован холм перед ними. */
    val shades = mutableListOf<Shade>()

    private val path = Path()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val rect = RectF()
    private val turn = Matrix()

    private class State(
        var fill: Any, var stroke: Any, var line: Float, var round: Boolean, var alpha: Float,
        var shadow: Int, var blur: Float, var dy: Float, var glow: Boolean, var bright: Float,
    ) {
        fun copy() = State(fill, stroke, line, round, alpha, shadow, blur, dy, glow, bright)
    }

    private var s = State(Color.BLACK, Color.BLACK, 1f, false, 1f, 0, 0f, 0f, glow = false, bright = 1f)
    private val stack = ArrayDeque<State>()

    fun save() { c.save(); stack.addLast(s.copy()) }
    fun restore() { c.restore(); s = stack.removeLast() }

    /** [block] со своими настройками и сдвигом, потом всё как было. */
    inline fun at(x: Float = 0f, y: Float = 0f, turn: Float = 0f, sx: Float = 1f, sy: Float = sx, block: Pen.() -> Unit) {
        save()
        if (x != 0f || y != 0f) translate(x, y)
        if (turn != 0f) rotate(turn)
        if (sx != 1f || sy != 1f) scale(sx, sy)
        block()
        restore()
    }

    fun translate(x: Float, y: Float) = c.translate(x, y)
    fun rotate(rad: Float) = c.rotate(rad / TAU * 360f)
    fun scale(x: Float, y: Float = x) = c.scale(x, y)

    fun fill(color: String) { s.fill = rgba(color) }
    fun fill(color: Int) { s.fill = color }
    fun fill(shader: Shader) { s.fill = shader }
    fun stroke(color: String, width: Float) { s.stroke = rgba(color); s.line = width }
    fun roundCaps() { s.round = true }
    fun alpha(v: Float) { s.alpha = v.coerceIn(0f, 1f) }
    fun dim(v: Float) { s.alpha = (s.alpha * v).coerceIn(0f, 1f) }
    /** Свет складывается с тем, что под ним. */
    fun glow() { s.glow = true }
    fun bright(v: Float) { s.bright = v }
    fun shadow(color: String, blur: Float, dy: Float = 0f) { s.shadow = rgba(color); s.blur = blur; s.dy = dy }
    fun noShadow() { s.shadow = 0 }

    fun begin() = path.rewind()
    fun move(x: Float, y: Float) = path.moveTo(x, y)
    fun line(x: Float, y: Float) = if (path.isEmpty) path.moveTo(x, y) else path.lineTo(x, y)
    fun quad(x1: Float, y1: Float, x: Float, y: Float) = path.quadTo(x1, y1, x, y)
    fun curve(x1: Float, y1: Float, x2: Float, y2: Float, x: Float, y: Float) = path.cubicTo(x1, y1, x2, y2, x, y)
    fun close() = path.close()

    fun arc(x: Float, y: Float, r: Float, from: Float = 0f, to: Float = TAU) = oval(x, y, r, r, 0f, from, to)

    /** Дуга или целый овал; [tilt] действует только на целый. */
    fun oval(x: Float, y: Float, rx: Float, ry: Float, tilt: Float = 0f, from: Float = 0f, to: Float = TAU) {
        rect.set(x - rx, y - ry, x + rx, y + ry)
        var sweep = to - from
        if (sweep < 0) sweep += TAU
        if (sweep < TAU - 0.001f) { path.arcTo(rect, from / TAU * 360f, sweep / TAU * 360f, false); return }
        if (tilt == 0f) { path.addOval(rect, Path.Direction.CW); return }
        val p = Path().apply { addOval(rect, Path.Direction.CW) }
        turn.setRotate(tilt / TAU * 360f, x, y)
        path.addPath(p, turn)
    }

    fun box(x: Float, y: Float, w: Float, h: Float, r: Float = 0f) {
        rect.set(x, y, x + w, y + h)
        path.addRoundRect(rect, r, r, Path.Direction.CW)
    }

    fun fill() = draw(s.fill, Paint.Style.FILL)
    fun stroke() = draw(s.stroke, Paint.Style.STROKE)
    fun clip() { c.clipPath(path) }

    fun circle(x: Float, y: Float, r: Float) { begin(); arc(x, y, r); fill() }
    fun ellipse(x: Float, y: Float, rx: Float, ry: Float, tilt: Float = 0f) { begin(); oval(x, y, rx, ry, tilt); fill() }
    fun fillBox(x: Float, y: Float, w: Float, h: Float, r: Float = 0f) { begin(); box(x, y, w, h, r); fill() }
    fun seg(x0: Float, y0: Float, x1: Float, y1: Float) { begin(); move(x0, y0); line(x1, y1); stroke() }

    /**
     * Тень цветка [r] целиком. Дальше внутри него теней нет: иначе каждый лепесток темнит соседний, и цветок
     * выходит грязным.
     */
    fun cast(r: Float) {
        if (s.shadow == 0) return
        paint.style = Paint.Style.FILL
        begin(); arc(0f, 0f, r); shade(); noShadow()
    }

    /** Тень — отдельным проходом: у заливки градиентом система красит её самим градиентом, и под снегом выходит сияние. */
    private fun shade() {
        paint.shader = null; paint.xfermode = null; paint.colorFilter = null
        paint.color = s.shadow
        paint.alpha = (Color.alpha(s.shadow) * s.alpha).toInt()
        paint.maskFilter = BlurMaskFilter(s.blur * 0.8f, BlurMaskFilter.Blur.NORMAL)
        c.save(); c.translate(0f, s.dy); c.drawPath(path, paint); c.restore()
        paint.maskFilter = null
    }

    private fun draw(what: Any, style: Paint.Style) {
        paint.style = style
        paint.strokeWidth = s.line
        paint.strokeCap = if (s.round) Paint.Cap.ROUND else Paint.Cap.BUTT
        if (s.shadow != 0) shade()
        if (what is Shader) { paint.shader = what; paint.color = Color.BLACK } else { paint.shader = null; paint.color = what as Int }
        paint.alpha = (paint.alpha * s.alpha).toInt().coerceIn(0, 255)
        paint.xfermode = if (s.glow) Plus else null
        paint.colorFilter = if (s.bright == 1f) null else ColorMatrixColorFilter(ColorMatrix().apply { setScale(s.bright, s.bright, s.bright, 1f) })
        c.drawPath(path, paint)
    }

    private companion object {
        val Plus = PorterDuffXfermode(PorterDuff.Mode.ADD)
    }
}

/** «#rrggbb», «#rgb» или «rgba(r,g,b,a)», как в макете. */
internal fun rgba(v: String): Int {
    if (v.startsWith("#")) {
        val hex = v.drop(1)
        return Color.parseColor(if (hex.length == 3) "#" + hex.map { "$it$it" }.joinToString("") else v)
    }
    val p = v.substringAfter('(').substringBefore(')').split(',').map { it.trim().toFloat() }
    return Color.argb((p[3] * 255).toInt(), p[0].toInt(), p[1].toInt(), p[2].toInt())
}

internal fun linear(x0: Float, y0: Float, x1: Float, y1: Float, vararg stops: Pair<Float, String>): Shader =
    LinearGradient(x0, y0, x1, y1, IntArray(stops.size) { rgba(stops[it].second) }, FloatArray(stops.size) { stops[it].first }, Shader.TileMode.CLAMP)

/** Как на холсте: [r0] — радиус, до которого держится первый цвет; [fx], [fy] — центр света. */
internal fun radial(fx: Float, fy: Float, r0: Float, r1: Float, vararg stops: Pair<Float, String>): Shader {
    val k = r0 / r1
    return RadialGradient(fx, fy, r1, IntArray(stops.size) { rgba(stops[it].second) }, FloatArray(stops.size) { k + (1 - k) * stops[it].first }, Shader.TileMode.CLAMP)
}

/** Случайные числа макета: одно и то же зерно — один и тот же рисунок. */
internal class Dice(seed: Int) {
    private var a = seed

    operator fun invoke(): Float {
        a += 0x6D2B79F5
        var t = (a xor (a ushr 15)) * (1 or a)
        t = (t + (t xor (t ushr 7)) * (61 or t)) xor t
        return ((t xor (t ushr 14)).toLong() and 0xFFFFFFFFL) / 4294967296f
    }

    fun <T> pick(of: List<T>): T = of[(invoke() * of.size).toInt().coerceAtMost(of.lastIndex)]
}
