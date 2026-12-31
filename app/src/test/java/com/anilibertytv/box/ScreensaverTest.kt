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
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.Density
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
import com.anilibertytv.box.core.datastore.ScreensaverStyle
import com.anilibertytv.box.core.designsystem.AniLibertyTheme
import com.anilibertytv.box.feature.screensaver.SaverKey
import com.anilibertytv.box.feature.screensaver.SaverState
import com.anilibertytv.box.feature.screensaver.SaverStyles
import com.anilibertytv.box.feature.screensaver.Screensaver
import com.anilibertytv.box.feature.screensaver.beside
import com.anilibertytv.box.feature.screensaver.current
import com.anilibertytv.box.feature.screensaver.saverKey
import com.anilibertytv.shared.screensaver.SaverFrame
import com.anilibertytv.shared.screensaver.SaverItem
import com.anilibertytv.shared.screensaver.SaverSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.IOException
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
    private class FakeImages(private val broken: Set<String> = emptySet()) : Interceptor {
        override suspend fun intercept(chain: Interceptor.Chain): ImageResult {
            val url = chain.request.data.toString()
            if (url in broken) return ErrorResult(null, chain.request, IOException("нет сети"))
            if ("light" in url) {
                val light = Bitmap.createBitmap(480, 270, Bitmap.Config.ARGB_8888).apply { eraseColor(android.graphics.Color.WHITE) }
                return SuccessResult(light.asImage(), chain.request, DataSource.MEMORY)
            }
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
    /** Столько приходит с сайта: «Стене» нужно больше, чем «Постерам». */
    private val many = (1..50).map { item(it, "Аниме $it", SaverSource.Season) }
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
        compose.onRoot().captureChecked("build/outputs/roborazzi/saver-$res-$name.png")
    }

    private fun saver(style: ScreensaverStyle, list: List<SaverItem>) = @Composable {
        Screensaver(style, list, clock = clock, ticking = false)
    }

    private fun screens(resolution: String, full: Boolean) {
        res = resolution
        shot("posters") { saver(ScreensaverStyle.Posters, items)() }
        shot("posters-long-font130", 1.3f) { saver(ScreensaverStyle.Posters, longItems)() }
        shot("wall") { saver(ScreensaverStyle.Wall, many)() }
        shot("frames") { saver(ScreensaverStyle.Frames, fool)() }
        if (full) {
            shot("posters-long") { saver(ScreensaverStyle.Posters, longItems)() }
            shot("frames-long-font130", 1.3f) { saver(ScreensaverStyle.Frames, longItems)() }
            shot("wall-font130", 1.3f) { saver(ScreensaverStyle.Wall, many)() }
            shot("wall-24") { saver(ScreensaverStyle.Wall, many.take(24))() }
            shot("wall-few") { saver(ScreensaverStyle.Wall, items)() }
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

    /**
     * Без сети часть постеров в кеше, а части нет: заставка показывает только те, что есть, и не
     * останавливается на чёрном экране (жалоба с приставки, 0.8.16).
     */
    @Test fun skipsMissingPictures() {
        val lost = setOf(1, 2, 4).map { "https://x/poster$it.jpg" }.toSet()
        SingletonImageLoader.setUnsafe(ImageLoader.Builder(ApplicationProvider.getApplicationContext()).components { add(FakeImages(lost)) }.build())
        val state = SaverState()
        val list = items.take(5)
        val seen = mutableListOf<Int?>()
        compose.mainClock.autoAdvance = false
        compose.setContent { AniLibertyTheme { Screensaver(ScreensaverStyle.Posters, list, state = state, clock = clock) } }
        fun settle(until: () -> Boolean) {
            repeat(200) { if (until()) return; compose.mainClock.advanceTimeBy(100); Thread.sleep(5) }
        }
        settle { state.ready }
        seen += state.current(ScreensaverStyle.Posters, list)?.releaseId
        repeat(3) {
            val before = state.index
            settle { state.index != before }
            seen += state.current(ScreensaverStyle.Posters, list)?.releaseId
        }
        assertEquals(listOf<Int?>(3, 5, 3, 5), seen)
    }

    /**
     * Белый кадр и сдвиг OLED: дата под часами читается, название стоит на одной линии с подсказкой
     * (проверка на эмуляторе, 44.4: даты на бежевом кадре не было видно, подсказка съезжала вбок).
     */
    @Test fun lightFrameKeepsDateReadable() {
        val light = listOf(item(1).copy(frames = listOf(SaverFrame("https://x/light.jpg", "1")))) + items.drop(1)
        val state = SaverState(ready = true).apply { shift = 20 to -14 }
        compose.mainClock.autoAdvance = false
        compose.setContent { AniLibertyTheme { Screensaver(ScreensaverStyle.Frames, light, state = state, clock = clock, ticking = false) } }
        compose.mainClock.advanceTimeBy(3_000)
        fun bounds(text: String) = compose.onNodeWithText(text, substring = true).getUnclippedBoundsInRoot()
        assertEquals(bounds("OK — открыть").left, bounds("Голубая шкатулка 2").left)
        compose.onRoot().captureChecked("build/outputs/roborazzi/saver-light-frame.png")
        val png = compose.onRoot().captureToImage().asAndroidBitmap()
        val date = bounds("декабря"); val k = png.width / 960f
        // фон слева от даты: темнее половины, иначе светлый текст на нём теряется
        val c = png.getPixel(((date.left.value - 6) * k).toInt(), ((date.top + date.bottom).value / 2 * k).toInt())
        assertTrue("фон под датой: ${Integer.toHexString(c)}", android.graphics.Color.red(c) < 100)
    }

    /**
     * «Стена»: одинаковых постеров на экране нет ни в покое, ни пока ряды едут; все постеры на местах;
     * углы экрана затемнены так же, как середина (жалобы с приставки, 1.0.1-beta).
     */
    @Test fun wallHasNoRepeats() {
        compose.mainClock.autoAdvance = false
        compose.setContent { AniLibertyTheme { Screensaver(ScreensaverStyle.Wall, many, clock = clock) } }
        compose.mainClock.advanceTimeBy(2_000)
        fun shown() = compose.onAllNodes(SemanticsMatcher("постер стены") { it.config.getOrNull(SemanticsProperties.TestTag)?.startsWith("wall:") == true })
            .fetchSemanticsNodes().map { it.config[SemanticsProperties.TestTag] }
        val first = shown()
        assertTrue("постеров ${first.size}", first.size >= 28)
        val seen = mutableSetOf(first)
        repeat(26) { minute ->
            // посреди переезда и после него
            for (ms in listOf(59_000L, 1_000L)) {
                compose.mainClock.advanceTimeBy(ms)
                val now = shown()
                assertEquals("минута $minute: повторы", now.toSet().size, now.size)
                assertEquals(first.size, now.size)
                seen += now
            }
        }
        assertTrue("ряды не едут", seen.size > 20)
    }

    @Test fun wallIsDarkInCorners() {
        val white = many.map { it.copy(poster = "https://x/light${it.releaseId}.jpg", posterSmall = "https://x/light${it.releaseId}.jpg") }
        compose.mainClock.autoAdvance = false
        compose.setContent { AniLibertyTheme { Screensaver(ScreensaverStyle.Wall, white, clock = clock, ticking = false) } }
        compose.mainClock.advanceTimeBy(2_000)
        val png = compose.onRoot().captureToImage().asAndroidBitmap()
        var bright = 0
        for (x in 0 until png.width step 3) for (y in 0 until png.height step 3) {
            // часы в середине и подсказка внизу слева — белые
            if (x in 600..1320 && y in 280..800 || x < 700 && y > 900) continue
            if (android.graphics.Color.red(png.getPixel(x, y)) > 150) bright++
        }
        assertEquals("светлых точек", 0, bright)
    }

    /** Ни одной картинки — логотип и часы, а не пустой экран с названием; OK ничего не открывает. */
    @Test fun clockWhenNoPictures() {
        val lost = items.map { it.poster!! }.toSet()
        SingletonImageLoader.setUnsafe(ImageLoader.Builder(ApplicationProvider.getApplicationContext()).components { add(FakeImages(lost)) }.build())
        val state = SaverState()
        compose.mainClock.autoAdvance = false
        compose.setContent { AniLibertyTheme { Screensaver(ScreensaverStyle.Posters, items, state = state, clock = clock) } }
        repeat(20) { compose.mainClock.advanceTimeBy(200); Thread.sleep(5) }
        assertEquals(false, state.ready)
        assertEquals(null, state.current(ScreensaverStyle.Posters, items))
        compose.onNodeWithText("23:41").assertExists()
        compose.onNodeWithText("Голубая шкатулка 2").assertDoesNotExist()
        compose.onRoot().captureChecked("build/outputs/roborazzi/saver-no-pictures.png")
    }

    /** Прокрутить время, пока не наступит [until]; возвращает, сколько прошло. */
    private fun run(maxMs: Long, until: () -> Boolean): Long {
        var ms = 0L
        while (!until() && ms < maxMs) { compose.mainClock.advanceTimeBy(250); ms += 250; Thread.sleep(1) }
        return ms
    }

    /** «По очереди»: три стиля по кругу через 3 минуты, следующий показ начинается со следующего. */
    @Test fun rotation() {
        val state = SaverState()
        compose.mainClock.autoAdvance = false
        var on by mutableStateOf(true)
        compose.setContent { AniLibertyTheme { if (on) Screensaver(ScreensaverStyle.Rotate, items, state = state, clock = clock) } }
        run(20_000) { state.shown != null }
        val seen = mutableListOf(state.shown)
        repeat(3) {
            val was = state.shown
            val ms = run(400_000) { state.shown != was }
            assertTrue("$was держался ${ms / 1000} с", ms in 170_000..200_000)
            // стиль появляется только с загруженной картинкой: часов между ними нет
            assertTrue("${state.shown} без картинки", state.ready || state.shown == ScreensaverStyle.Wall)
            seen += state.shown
        }
        assertEquals(seen.first(), seen.last())
        assertEquals(ScreensaverStyle.entries.take(3).toSet(), seen.toSet())
        for (i in 0..2) assertEquals(seen[i]!!.beside(1), seen[i + 1])
        // OK: у «Стены» выход, у остальных — показанное аниме
        val open = state.current(ScreensaverStyle.Rotate, items)
        assertEquals(state.shown == ScreensaverStyle.Wall, open == null)
        on = false; Snapshot.sendApplyNotifications(); compose.mainClock.advanceTimeBy(100)
        val last = state.shown!!
        state.reset(); on = true; Snapshot.sendApplyNotifications()
        run(20_000) { state.shown != null }
        assertEquals(last.beside(1), state.shown)
    }

    /** «По очереди» без единого безопасного кадра: только «Постеры» и «Стена», без повторов. */
    @Test fun rotationWithoutFrames() {
        val state = SaverState()
        val list = items.map { it.copy(frames = emptyList()) }
        compose.mainClock.autoAdvance = false
        compose.setContent { AniLibertyTheme { Screensaver(ScreensaverStyle.Rotate, list, state = state, clock = clock) } }
        run(20_000) { state.shown != null }
        val seen = mutableListOf(state.shown)
        repeat(2) { val was = state.shown; run(400_000) { state.shown != was }; seen += state.shown }
        assertEquals(setOf(ScreensaverStyle.Posters, ScreensaverStyle.Wall), seen.toSet())
        assertEquals(seen[0], seen[2])
    }

    /** Просмотр из настроек: своя подсказка на каждом стиле, стиль меняется сразу и без часов между ними. */
    @Test fun preview() {
        val state = SaverState()
        var style by mutableStateOf(ScreensaverStyle.Posters)
        compose.mainClock.autoAdvance = false
        compose.setContent {
            val d = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(d.density, 1.3f)) {
                AniLibertyTheme { Screensaver(style, items, state = state, clock = clock, hint = "«${style.name}» · ← → — другая · OK — выбрать · Назад — выйти") }
            }
        }
        for (s in SaverStyles + ScreensaverStyle.Posters) {
            style = s; Snapshot.sendApplyNotifications()
            assertTrue("$s", run(5_000) { state.shown == s } < 1_000)
            assertTrue("$s без картинки", state.ready || s == ScreensaverStyle.Wall)
            compose.mainClock.advanceTimeBy(1_600)
            compose.onNodeWithText("«${s.name}»", substring = true).assertExists()
            compose.onNodeWithText("OK — открыть", substring = true).assertDoesNotExist()
            compose.onRoot().captureChecked("build/outputs/roborazzi/saver-preview-${s.name.lowercase()}.png")
        }
        assertEquals(ScreensaverStyle.Frames, ScreensaverStyle.Posters.beside(-1))
    }

    @Test fun keys() {
        assertEquals(SaverKey.Open, saverKey(isOk = true, ScreensaverStyle.Posters))
        assertEquals(SaverKey.Open, saverKey(isOk = true, ScreensaverStyle.Frames))
        // «Стена» — просто фон: OK тоже выходит
        assertEquals(SaverKey.Exit, saverKey(isOk = true, ScreensaverStyle.Wall))
        assertEquals(SaverKey.Exit, saverKey(isOk = false, ScreensaverStyle.Posters))
    }

    @Test fun currentItem() {
        val state = SaverState(start = 15, ready = true)
        assertEquals(2, state.current(ScreensaverStyle.Posters, items)?.releaseId)
        assertEquals(null, state.current(ScreensaverStyle.Wall, items))
        // картинка ещё не загрузилась — открывать нечего
        assertEquals(null, SaverState(start = 15).current(ScreensaverStyle.Posters, items))
        // «Кадры»: только аниме с безопасными кадрами
        val mixed = listOf(item(1).copy(frames = emptyList()), item(2), item(3))
        assertEquals(3, SaverState(start = 1, ready = true).current(ScreensaverStyle.Frames, mixed)?.releaseId)
    }
}
