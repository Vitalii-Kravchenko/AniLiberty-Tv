package com.anilibertytv.box

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.Density
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.asImage
import coil3.decode.DataSource
import coil3.intercept.Interceptor
import coil3.request.ImageResult
import coil3.request.SuccessResult
import com.anilibertytv.box.core.datastore.ScreensaverStyle
import com.anilibertytv.box.core.designsystem.AniLibertyTheme
import com.anilibertytv.box.feature.screensaver.SaverKey
import com.anilibertytv.box.feature.screensaver.SaverState
import com.anilibertytv.box.feature.screensaver.Screensaver
import com.anilibertytv.box.feature.screensaver.current
import com.anilibertytv.box.feature.screensaver.saverKey
import com.anilibertytv.shared.screensaver.SaverFrame
import com.anilibertytv.shared.screensaver.SaverItem
import com.anilibertytv.shared.screensaver.SaverSource
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.LocalDateTime

/**
 * Заставка телевизора (макет 34, правило 8): три стиля, самое длинное название из каталога,
 * текст 100% и 130%, экраны 720p, 1080p, 4K, DCI и 21:9.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "ru-w960dp-h540dp-land-television-xhdpi")
class ScreensaverTest {
    @get:Rule val compose = createComposeRule()

    /** Картинки без сети: постер или кадр — градиент своего цвета. */
    private class FakeImages : Interceptor {
        override suspend fun intercept(chain: Interceptor.Chain): ImageResult {
            val url = chain.request.data.toString()
            val frame = "frame" in url
            val (w, h) = if (frame) 480 to 270 else 140 to 200
            val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val c = Canvas(bmp)
            val hue = (url.hashCode() and 0xff) / 255f * 360f
            val a = android.graphics.Color.HSVToColor(floatArrayOf(hue, 0.55f, 0.85f))
            val b = android.graphics.Color.HSVToColor(floatArrayOf((hue + 60) % 360, 0.6f, 0.35f))
            c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), Paint().apply { shader = LinearGradient(0f, 0f, w.toFloat(), h.toFloat(), a, b, Shader.TileMode.CLAMP) })
            c.drawCircle(w * 0.6f, h * 0.4f, h * 0.22f, Paint().apply { color = android.graphics.Color.argb(150, 255, 255, 255) })
            return SuccessResult(bmp.asImage(), chain.request, DataSource.MEMORY)
        }
    }

    @Before fun images() {
        SingletonImageLoader.setUnsafe(ImageLoader.Builder(ApplicationProvider.getApplicationContext()).components { add(FakeImages()) }.build())
    }

    private val longTitle = "Прохождение параллельного мира вместе с богиней, у которой нет последователей: Слабейший маг среди одноклассников"

    private fun item(i: Int, title: String = "Голубая шкатулка 2", source: SaverSource = SaverSource.Watching) = SaverItem(
        releaseId = i, alias = "a$i", title = title, year = 2026, type = "ТВ", episodesTotal = 12, age = "16+",
        genres = listOf("Романтика", "Спорт", "Сёнен"), poster = "https://x/poster$i.jpg", posterSmall = "https://x/poster$i.jpg",
        source = source, episode = if (source == SaverSource.Watching) "6" else null,
        frames = listOf(SaverFrame("https://x/frame$i.jpg", "1")),
    )

    private val items = (1..14).map { item(it, if (it == 1) "Голубая шкатулка 2" else "Аниме $it", if (it < 4) SaverSource.Watching else SaverSource.Season) }
    private val longItems = listOf(item(1, longTitle)) + items.drop(1)
    private val fool = listOf(item(1, "Ночь дурака", SaverSource.Season)) + items.drop(1)

    private var current by mutableStateOf<Triple<Int, Float, @Composable () -> Unit>?>(null)
    private var counter = 0
    private var res = ""
    private val clock = { LocalDateTime.of(2026, 12, 15, 23, 41) }

    private fun shot(name: String, fontScale: Float = 1f, content: @Composable () -> Unit) {
        val first = current == null
        current = Triple(++counter, fontScale, content)
        Snapshot.sendApplyNotifications()
        if (first) {
            compose.setContent {
                current?.let { (n, fs, body) ->
                    val d = LocalDensity.current
                    key(n) { CompositionLocalProvider(LocalDensity provides Density(d.density, fs)) { AniLibertyTheme { body() } } }
                }
            }
        }
        compose.mainClock.autoAdvance = false
        compose.mainClock.advanceTimeBy(1_600)
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/saver-$res-$name.png")
    }

    private fun saver(style: ScreensaverStyle, list: List<SaverItem>) = @Composable {
        Screensaver(style, list, clock = clock, ticking = false)
    }

    private fun screens(resolution: String, full: Boolean) {
        res = resolution
        shot("posters") { saver(ScreensaverStyle.Posters, items)() }
        shot("posters-long-font130", 1.3f) { saver(ScreensaverStyle.Posters, longItems)() }
        shot("wall") { saver(ScreensaverStyle.Wall, items)() }
        shot("frames") { saver(ScreensaverStyle.Frames, fool)() }
        if (full) {
            shot("posters-long") { saver(ScreensaverStyle.Posters, longItems)() }
            shot("frames-long-font130", 1.3f) { saver(ScreensaverStyle.Frames, longItems)() }
            shot("wall-font130", 1.3f) { saver(ScreensaverStyle.Wall, items)() }
            shot("empty") { saver(ScreensaverStyle.Posters, emptyList())() }
        }
    }

    @Test fun screens1080p() = screens("1080p", full = true)

    @Config(qualifiers = "ru-w960dp-h540dp-land-television-tvdpi")
    @Test fun screens720p() = screens("720p", full = true)

    @Config(qualifiers = "ru-w960dp-h540dp-land-television-xxxhdpi")
    @Test fun screens4k() = screens("4k", full = false)

    @Config(qualifiers = "ru-w1280dp-h540dp-land-television-xhdpi")
    @Test fun screensUltraWide() = screens("21x9", full = false)

    @Config(qualifiers = "ru-w1024dp-h540dp-land-television-xxxhdpi")
    @Test fun screensDci() = screens("dci", full = false)

    @Test fun keys() {
        assertEquals(SaverKey.Open, saverKey(isOk = true, ScreensaverStyle.Posters))
        assertEquals(SaverKey.Open, saverKey(isOk = true, ScreensaverStyle.Frames))
        // «Стена» — просто фон: OK тоже выходит
        assertEquals(SaverKey.Exit, saverKey(isOk = true, ScreensaverStyle.Wall))
        assertEquals(SaverKey.Exit, saverKey(isOk = false, ScreensaverStyle.Posters))
    }

    @Test fun currentItem() {
        val state = SaverState(start = 15)
        assertEquals(2, state.current(ScreensaverStyle.Posters, items)?.releaseId)
        assertEquals(null, state.current(ScreensaverStyle.Wall, items))
        // «Кадры»: только аниме с безопасными кадрами
        val mixed = listOf(item(1).copy(frames = emptyList()), item(2), item(3))
        assertEquals(3, SaverState(start = 1).current(ScreensaverStyle.Frames, mixed)?.releaseId)
    }
}
