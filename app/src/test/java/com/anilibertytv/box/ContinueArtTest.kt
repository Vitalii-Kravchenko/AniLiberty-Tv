package com.anilibertytv.box

import android.content.pm.ProviderInfo
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.Shader
import androidx.core.net.toUri
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.asImage
import coil3.decode.DataSource
import coil3.intercept.Interceptor
import coil3.request.ErrorResult
import coil3.request.ImageResult
import coil3.request.SuccessResult
import com.anilibertytv.box.core.tvhome.ContinueArt
import com.anilibertytv.box.core.tvhome.TvCardProvider
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException

/** Карточка «Продолжить» для главного экрана телевизора: плашка и полоса прогресса на кадре серии. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "ru-w960dp-h540dp-land-television-xhdpi")
class ContinueArtTest {
    private val context = ApplicationProvider.getApplicationContext<android.app.Application>()

    private fun picture(w: Int, h: Int): Bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also {
        val p = Paint().apply { shader = LinearGradient(0f, 0f, w.toFloat(), h.toFloat(), 0xFF3B6FB6.toInt(), 0xFFE8B04A.toInt(), Shader.TileMode.CLAMP) }
        Canvas(it).drawRect(0f, 0f, w.toFloat(), h.toFloat(), p)
    }

    @Before fun images() {
        SingletonImageLoader.setUnsafe(
            ImageLoader.Builder(context).components {
                add(object : Interceptor {
                    override suspend fun intercept(chain: Interceptor.Chain): ImageResult =
                        if ("lost" in chain.request.data.toString()) ErrorResult(null, chain.request, IOException("нет сети"))
                        else SuccessResult(picture(1280, 720).asImage(), chain.request, DataSource.MEMORY)
                })
            }.build(),
        )
    }

    private fun provider(): TvCardProvider = Robolectric.buildContentProvider(TvCardProvider::class.java)
        .create(ProviderInfo().apply { authority = "${context.packageName}.tvcards"; exported = true }).get()

    @Test fun drawsBadgeAndProgress() {
        val dir = File("build/outputs/roborazzi").apply { mkdirs() }
        fun save(name: String, b: Bitmap) = File(dir, "$name.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
        val half = ContinueArt.draw(context, picture(1280, 720), "ПРОДОЛЖИТЬ", 0.5f)
        save("tvcard-continue", half)
        save("tvcard-start", ContinueArt.draw(context, picture(1280, 720), "ПРОДОЛЖИТЬ", 0.01f))
        save("tvcard-next", ContinueArt.draw(context, picture(700, 1000), "СМОТРЕТЬ ДАЛЬШЕ", null))
        assertEquals(ContinueArt.WIDTH, half.width)
        assertEquals(ContinueArt.HEIGHT, half.height)
        // полоса: слева от середины белая, справа — просвечивает кадр
        val y = ContinueArt.HEIGHT - 34 - 6
        assertEquals(Color.WHITE, half.getPixel(ContinueArt.WIDTH / 2 - 30, y))
        assertNotEquals(Color.WHITE, half.getPixel(ContinueArt.WIDTH / 2 + 30, y))
    }

    @Test fun cropKeepsFrameAndUpperPartOfPoster() {
        assertEquals(Rect(0, 0, 1280, 720), ContinueArt.crop(1280, 720))
        val poster = ContinueArt.crop(700, 1000)
        assertEquals(700, poster.width())
        assertTrue("${poster.top}..${poster.bottom}", poster.top in 80..160 && poster.bottom < 600)
    }

    @Test fun fileIsServedAndRenamedWithProgress() = runBlocking {
        val art = ContinueArt(context)
        val a = art.card("https://x/1.jpg", "ПРОДОЛЖИТЬ", 0.25f)!!
        assertEquals(a, art.card("https://x/1.jpg", "ПРОДОЛЖИТЬ", 0.252f))
        assertNotEquals(a, art.card("https://x/1.jpg", "ПРОДОЛЖИТЬ", 0.4f))
        assertNull(art.card("https://x/lost.jpg", "ПРОДОЛЖИТЬ", 0.4f))
        assertNull(art.card(null, "ПРОДОЛЖИТЬ", 0.4f))

        val provider = provider()
        val bmp = provider.openFile(a, "r").use { BitmapFactory.decodeFileDescriptor(it.fileDescriptor) }
        assertEquals(ContinueArt.WIDTH, bmp.width)
        // ничего, кроме картинок: ни соли, ни соседних папок, ни записи
        val base = "content://${context.packageName}.tvcards"
        for (bad in listOf("$base/salt", "$base/..%2F..%2Fdatabases%2Fapp.db", "$base/")) {
            assertThrows(FileNotFoundException::class.java) { provider.openFile(bad.toUri(), "r") }
        }
        assertThrows(FileNotFoundException::class.java) { provider.openFile(a, "rw") }

        // свежие картинки остаются, через час — уходят, соль — нет
        art.cleanup()
        provider.openFile(a, "r").close()
        art.cleanup(now = System.currentTimeMillis() + 2 * 60 * 60_000L)
        assertThrows(FileNotFoundException::class.java) { provider.openFile(a, "r") }
        assertEquals(a, art.card("https://x/1.jpg", "ПРОДОЛЖИТЬ", 0.25f))
    }
}
