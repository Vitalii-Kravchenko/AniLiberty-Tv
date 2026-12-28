package com.anilibertytv.box.navigation

import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.anilibertytv.box.core.designsystem.AppColors
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.math.abs

/** Фон раскрытого меню: сплошной под пунктами, дальше растворяется без полос и ступенек. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class RailFadeTest {
    @get:Rule val compose = createComposeRule()

    @Test @Config(sdk = [35], qualifiers = "ru-w960dp-h540dp-land-television-xhdpi")
    fun fadesAt1080p() = check(2f)

    /** 720p: середина растворения попадает не на целый пиксель. */
    @Test @Config(sdk = [35], qualifiers = "ru-w960dp-h540dp-land-television-tvdpi")
    fun fadesAt720p() = check(213 / 160f)

    private fun check(density: Float) {
        compose.setContent { Box(Modifier.fillMaxSize().background(Color.White)) { Box(Modifier.width(RailFadeEnd).height(40.dp).railFade()) } }
        val b = compose.onRoot().captureToImage().asAndroidBitmap().copy(Bitmap.Config.ARGB_8888, false)
        val row = IntArray(b.width) { b.getPixel(it, 10) and 0xff }
        val bg = AppColors.Bg.toArgb() and 0xff
        val solid = 200 * density; val end = 560 * density
        for (x in 0 until end.toInt() - 1) {
            val t = ((x + .5f - solid) / (end - solid)).coerceIn(0f, 1f)
            val want = 255 - (255 - bg) * (1f - t * t * t * (t * (6f * t - 15f) + 10f))
            assertTrue("x=$x: ${row[x]}, а должно быть $want", abs(row[x] - want) <= 3f)
            if (x > 0) assertTrue("x=$x: темнее соседа слева", row[x] >= row[x - 1] - 1)
        }
        assertEquals(255, row[end.toInt() + 2])
    }
}
