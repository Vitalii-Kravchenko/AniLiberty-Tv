package com.anilibertytv.box.feature.seasonal

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** Листы со всеми кромками карточек и всеми видами полосы (§16): посмотреть разом, что ничто не повторяется и не вылезает. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "ru-w960dp-h540dp-land-television-xhdpi")
class SeasonSheetTest {
    private fun save(b: Bitmap, name: String) = File("build/outputs/roborazzi/season/$name.png").apply { parentFile!!.mkdirs() }.outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 90, it) }

    private fun pixels(b: Bitmap) = IntArray(b.width * b.height).also { b.getPixels(it, 0, b.width, 0, 0, b.width, b.height) }

    @Test fun edges() = Season.entries.forEach { s ->
        val sheet = Bitmap.createBitmap(1900, 960, Bitmap.Config.ARGB_8888)
        val c = Canvas(sheet).apply { drawColor(Color.rgb(15, 15, 15)) }
        val card = Paint().apply { color = Color.rgb(48, 48, 52) }
        val seen = (0 until EDGES).map { i ->
            listOf(200f to 0, 360f to 320).map { (w, dy) ->
                val x = 40f + i % 6 * if (w > 300) 310 else 230
                val y = 60f + dy + i / 6 * if (w > 300) 320f else 150f
                val b = cardEdge(s, 1f, if (w > 300) 270f else w, i)
                c.drawRect(x, y, x + (if (w > 300) 270 else 200), y + if (w > 300) 190 else 110, card)
                c.drawBitmap(b, x - EDGE_SIDE, y - EDGE_UP, null)
                b
            }.first()
        }
        save(sheet, "edges-$s")
        assertEquals("$s: одинаковые кромки", EDGES, seen.map { pixels(it).contentHashCode() }.toSet().size)
        // рисунок не обрезан краем картинки
        for ((i, b) in seen.withIndex()) {
            val rows = (0 until b.width).count { Color.alpha(b.getPixel(it, 0)) > 40 }
            val sides = (0 until b.height).count { Color.alpha(b.getPixel(0, it)) > 40 || Color.alpha(b.getPixel(b.width - 1, it)) > 40 }
            assertTrue("$s-$i срезано сверху: $rows", rows == 0)
            // и не выше, чем помещается в сетке над карточкой в фокусе
            val spare = (EDGE_UP - EDGE_TALL).toInt()
            val high = (0 until spare).firstOrNull { y -> (0 until b.width).any { Color.alpha(b.getPixel(it, y)) > 40 } }
            assertTrue("$s-$i выше $EDGE_TALL: ${EDGE_UP - (high ?: 0)}", high == null)
            assertTrue("$s-$i срезано сбоку: $sides", sides == 0)
        }
    }

    @Test fun bands() = Season.entries.forEach { s ->
        val sheet = Bitmap.createBitmap(1920, SeasonLook.TAKES * 230, Bitmap.Config.ARGB_8888)
        val c = Canvas(sheet).apply { drawColor(Color.rgb(15, 15, 15)) }
        val takes = List(SeasonLook.TAKES) { SeasonImages(s, 1920f, 1080f, 1f, LOW, true, it) }
        for ((i, im) in takes.withIndex()) {
            c.drawBitmap(im.top!!, 0f, i * 230f, null)
            for (h in im.hangs) { c.save(); c.translate(h.x, i * 230f + h.y); c.scale(h.scale, h.scale); c.drawBitmap(h.sprite.bitmap, -h.sprite.ax, -h.sprite.ay, null); c.restore() }
            for (l in im.low) c.drawBitmap(l.bitmap, 0f, i * 230f + 225 - l.bitmap.height, null)
        }
        save(sheet, "bands-$s")
        assertEquals("$s: одинаковые полосы", SeasonLook.TAKES, takes.map { t -> t.low.map { pixels(it.bitmap).contentHashCode() } }.toSet().size)
    }

    /** Кромки крупно: видно, что всё стоит в снегу, траве и листьях, а не поверх. */
    @Test fun close() = Season.entries.forEach { s ->
        val sheet = Bitmap.createBitmap(1860, 760, Bitmap.Config.ARGB_8888)
        val c = Canvas(sheet).apply { drawColor(Color.rgb(15, 15, 15)) }
        val card = Paint().apply { color = Color.rgb(64, 64, 72) }
        for (i in 0 until EDGES) {
            val x = 60f + i % 3 * 610
            val y = 90f + i / 3 * 185
            c.drawRect(x, y, x + 500, y + 85, card)
            c.drawBitmap(cardEdge(s, 2.5f, 200f, i), x - EDGE_SIDE * 2.5f, y - EDGE_UP * 2.5f, null)
        }
        save(sheet, "close-$s")
    }

    @Test fun things() {
        val sheet = Bitmap.createBitmap(1300, 700, Bitmap.Config.ARGB_8888)
        val c = Canvas(sheet).apply { drawColor(Color.rgb(60, 70, 90)) }
        for ((row, all) in listOf(WINTER, HOLIDAY, SPRING, SUMMER, AUTUMN).withIndex()) for ((i, t) in all.withIndex()) {
            c.save(); c.translate(70f + i * 135, 120f + row * 135); c.scale(2.2f, 2.2f)
            Pen(c, 1920f, 1080f).t()
            c.restore()
        }
        save(sheet, "things")
    }
}
