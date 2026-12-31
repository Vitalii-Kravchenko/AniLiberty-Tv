package com.anilibertytv.box.feature.seasonal

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.anilibertytv.box.core.designsystem.AnimationMode
import com.anilibertytv.box.core.designsystem.LocalAnimationMode
import com.anilibertytv.box.core.designsystem.LocalCardDecor
import com.anilibertytv.box.core.designsystem.cardDecor
import com.anilibertytv.box.core.designsystem.quietZone
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Оформление поверх экрана (§16): где его нет, где оно тише и не мешает ли пульту. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "ru-w960dp-h540dp-land-television-xhdpi")
class SeasonStageTest {
    @get:Rule val compose = createComposeRule()

    private val host = SeasonHost(frozenAt = 7.3)
    private var season by mutableStateOf<Season?>(null)
    private var look by mutableStateOf<SeasonLook?>(SeasonLook())
    private var mode by mutableStateOf(AnimationMode.Full)
    private var rail by mutableStateOf(0f)

    private fun show(content: @Composable BoxScope.() -> Unit) = compose.setContent {
        host.season = season
        CompositionLocalProvider(LocalSeason provides host, LocalCardDecor provides host.cards, LocalAnimationMode provides mode) {
            SeasonStage(look, Modifier.fillMaxSize().background(Color(0xFF0F0F0F)), railOpen = { rail }, content = content)
        }
    }

    private fun picture(): Bitmap {
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(1_000)
        return compose.onRoot().captureToImage().asAndroidBitmap().copy(Bitmap.Config.ARGB_8888, false)
    }

    private fun Bitmap.part(x: Int, y: Int, w: Int, h: Int) = IntArray(w * h).also { getPixels(it, 0, w, x, y, w, h) }

    /** Сколько точек отличается от фона. */
    private fun Bitmap.touched(x: Int, y: Int, w: Int, h: Int) = part(x, y, w, h).count { it != BACK }

    @Test fun nothingWhenOffOrInPlayer() {
        show { }
        assertEquals(0, picture().touched(0, 0, 1920, 1080))
        season = Season.Winter; look = null
        assertEquals(0, picture().touched(0, 0, 1920, 1080))
        look = SeasonLook()
        assertTrue(picture().touched(0, 0, 1920, 1080) > 10_000)
    }

    /**
     * Кромки карточек готовит фоновый поток, и карточка должна перерисоваться сама, когда кромка готова: на
     * эмуляторе расписание так и оставалось без снега. Ничего другого на экране не меняется («Выключенные»).
     */
    @Test fun edgesAppearByThemselves() {
        val live = SeasonHost().apply { season = Season.Winter }
        var page by mutableStateOf(0)
        compose.setContent {
            CompositionLocalProvider(LocalSeason provides live, LocalCardDecor provides live.cards, LocalAnimationMode provides AnimationMode.Off) {
                SeasonStage(SeasonLook(), Modifier.fillMaxSize().background(Color(0xFF0F0F0F))) {
                    // ширина каждый раз новая — и кромки новые
                    key(page) { for (i in 0 until 4) Box(Modifier.offset((100 + i * 200).dp, 200.dp).size((100 + page).dp, 150.dp).cardDecor(page * 10 + i)) }
                }
            }
        }
        repeat(8) {
            page = it
            compose.waitForIdle()
            val until = System.currentTimeMillis() + 10_000
            var bare: List<Int>
            do {
                val b = compose.onRoot().captureToImage().asAndroidBitmap()
                bare = (0 until 4).filter { i -> b.touched((100 + i * 200) * 2 + 20, 390, 100, 10) < 100 }
                Thread.sleep(100)
                compose.waitForIdle()
            } while (bare.isNotEmpty() && System.currentTimeMillis() < until)
            assertEquals("страница $it: карточки без снега", emptyList<Int>(), bare)
        }
    }

    /** Пока приложение запускается, рисунки на местах, но ничего не летит; запустилось — полетело. */
    @Test fun nothingFliesUntilLaunched() {
        host.launched = false
        show { }
        for (s in Season.entries) {
            host.launched = false; season = s
            val still = picture()
            assertEquals("$s: летит на заставке", 0, still.touched(300, 300, 1500, 500))
            assertTrue("$s: внизу пусто", still.touched(0, 1000, 1920, 80) > 10_000)
            host.launched = true
            assertTrue("$s: не полетело", picture().touched(300, 300, 1500, 500) > 200)
        }
    }

    /** Слабая приставка с «Анимациями: Авто»: рисунки на местах, движения нет; выбрали режим сами — летит. */
    @Test fun stillOnWeakBox() {
        host.still = true; season = Season.Winter
        show { }
        val b = picture()
        assertEquals(0, b.touched(300, 300, 1500, 500))
        assertTrue(b.touched(0, 1000, 1920, 80) > 10_000)
        host.still = false
        assertTrue(picture().touched(300, 300, 1500, 500) > 200)
    }

    /** Кадры до запуска не перерисовываются: иначе снег отнимал бы процессор у загрузки главной. */
    @Test fun stillUntilLaunched() {
        val live = SeasonHost().apply { launched = false; season = Season.Winter }
        compose.setContent {
            CompositionLocalProvider(LocalSeason provides live, LocalAnimationMode provides AnimationMode.Full) {
                SeasonStage(look, Modifier.fillMaxSize().background(Color(0xFF0F0F0F))) { }
            }
        }
        val until = System.currentTimeMillis() + 10_000
        while (picture().touched(0, 1000, 1920, 80) < 10_000) { check(System.currentTimeMillis() < until) { "рисунков нет" }; Thread.sleep(100) }
        picture()
        assertArrayEquals(picture().part(0, 0, 1920, 1080), picture().part(0, 0, 1920, 1080))
    }

    /** QR-код и клавиатура: точь-в-точь как без оформления, в любое время года. */
    @Test fun nothingOverQuietZone() {
        show { Box(Modifier.offset(200.dp, 150.dp).size(300.dp, 200.dp).quietZone().background(Color.White)) }
        val clean = picture().part(400, 300, 600, 400)
        for (s in Season.entries) for (m in listOf(AnimationMode.Full, AnimationMode.Reduced)) {
            season = s; mode = m
            val b = picture()
            assertArrayEquals("$s $m", clean, b.part(400, 300, 600, 400))
            assertTrue("$s $m: рядом летит", b.touched(1010, 100, 800, 800) > 50)
        }
    }

    /** «Выключены»: посередине экрана ничего нет, украшения по краям на месте. */
    @Test fun offKeepsOnlyStill() {
        mode = AnimationMode.Off
        show { }
        for (s in Season.entries) {
            season = s
            val b = picture()
            assertEquals("$s", 0, b.touched(0, 150, 1920, 750))
            assertTrue("$s: сверху", b.touched(0, 0, 1920, 100) > 5_000)
            assertTrue("$s: снизу", b.touched(0, 1040, 1920, 40) > 40_000)
        }
    }

    /** Раскрытое меню: над ним не летит. */
    @Test fun nothingOverOpenRail() {
        show { }
        rail = 1f
        for (s in Season.entries) { season = s; assertEquals("$s", 0, picture().touched(0, 150, 400, 700)) }
    }

    @Test fun quieterAtText() {
        val map = QuietMap(1920f, 1080f)
        compose.setContent {
            Box(Modifier.fillMaxSize()) {
                BasicText("Светлый текст на тёмном", Modifier.offset(100.dp, 100.dp), style = TextStyle(Color.White, 20.sp))
                Box(Modifier.offset(100.dp, 300.dp).background(Color.White).clickable { }) { BasicText("Смотреть", style = TextStyle(Color(0xFF111111), 20.sp)) }
            }
        }
        val root = compose.onRoot().fetchSemanticsNode()
        map.begin(root, emptyList())
        while (!map.work(Offset.Zero, 1f, 200_000)) Unit
        map.step(1f)
        assertEquals("пусто", 1f, map.at(1500f, 800f), .001f)
        assertEquals("у текста", QuietMap.TEXT, map.at(300f, 222f), .06f)
        assertEquals("на светлой кнопке", QuietMap.ON_LIGHT, map.at(260f, 620f), .06f)
    }

    /** Заголовок у верхнего края безопасной зоны (27 dp) — там же, где у настроек: украшение его не касается. */
    @Test fun topLeavesTitle() {
        mode = AnimationMode.Off
        val dirty = mutableListOf<String>()
        show { }
        for (s in Season.entries) {
            season = s
            // 54 — безопасная зона, буквы начинаются ещё ниже
            val n = picture().touched(300, 60, 1500, 90)
            if (n > 0) dirty += "$s: $n"
        }
        assertEquals("украшение заходит на строку заголовка", emptyList<String>(), dirty)
    }

    /**
     * Переход между вкладками (замечание пользователя, 31.12.2026): страница меняется, а оформление стоит — не мигает и
     * не ездит. В 1.0.0 у каждой вкладки был свой вид, он проступал с нуля, а верх подстраивался под заголовок.
     */
    @Test fun staysWhilePagesChange() {
        // у каждого времени года свой хозяин: прежние рисунки остаются на экране, пока готовятся новые
        val hosts = Season.entries.map { s -> SeasonHost().apply { launched = false; season = s } }
        var now by mutableStateOf(0)
        var page by mutableStateOf(0)
        for ((n, s) in Season.entries.withIndex()) {
            now = n
            if (n == 0) compose.setContent {
                key(now) { CompositionLocalProvider(LocalSeason provides hosts[now], LocalAnimationMode provides AnimationMode.Full) {
                    SeasonStage(SeasonLook(calm = page % 2 == 1, hat = true), Modifier.fillMaxSize().background(Color(0xFF0F0F0F))) {
                        BasicText("Настройки", Modifier.offset(300.dp, if (page % 2 == 1) 28.dp else 200.dp), style = TextStyle(Color.White, 24.sp))
                    }
                } }
            }
            val until = System.currentTimeMillis() + 10_000
            while (picture().let { it.touched(0, 1040, 1920, 40) < 30_000 || it.touched(0, 0, 1920, 50) < 3_000 }) { check(System.currentTimeMillis() < until) { "$s: рисунков нет" }; Thread.sleep(100) }
            compose.mainClock.advanceTimeBy(4_000)
            val was = picture()
            compose.mainClock.autoAdvance = false
            page++
            repeat(40) {
                compose.mainClock.advanceTimeBy(48)
                val b = compose.onRoot().captureToImage().asAndroidBitmap()
                assertArrayEquals("$s: верх, ${it * 48} мс", was.part(0, 0, 1920, 54), b.part(0, 0, 1920, 54))
                assertArrayEquals("$s: низ, ${it * 48} мс", was.part(0, 940, 1920, 140), b.part(0, 940, 1920, 140))
            }
            compose.mainClock.autoAdvance = true
        }
    }

    /** Оформление не видно пульту и не забирает фокус. */
    @Test fun focusStays() {
        season = Season.Autumn
        show { Box(Modifier.offset(300.dp, 300.dp).size(100.dp).cardDecor(1).focusable()) }
        compose.waitForIdle()
        assertEquals("лишние узлы", 1, compose.onAllNodes(androidx.compose.ui.test.SemanticsMatcher("все с фокусом") { androidx.compose.ui.semantics.SemanticsProperties.Focused in it.config }).fetchSemanticsNodes().size)
        assertEquals(0, compose.onAllNodes(isFocused()).fetchSemanticsNodes().size)
    }

    /** Оценка, «Новое», отметка: ниже кромки украшение почти не заходит на карточку, кроме углов. */
    @Test fun edgesLeaveBadges() {
        val busy = mutableListOf<String>()
        for (s in Season.entries) for (w in listOf(180f, 240f, 360f)) for (i in 0 until EDGES) {
            val b = cardEdge(s, 1f, w, i)
            val y = (EDGE_UP + 22).toInt()
            val bad = b.part(EDGE_SIDE.toInt() + 20, y, w.toInt() - 40, b.height - y).count { (it ushr 24) > 110 }
            assertTrue("$s-$i шириной $w: ниже кромки $bad точек", bad < 40)
            // справа вверху оценка, слева — «Новая» и отметка о просмотре: 12 единиц от краёв
            for ((side, x) in listOf("справа" to w - 98, "слева" to 14f)) {
                val n = b.part((EDGE_SIDE + x).toInt(), (EDGE_UP + 13).toInt(), 84, 30).count { (it ushr 24) > 110 }
                if (n > 60) busy += "$s-$i/${w.toInt()} $side: $n"
            }
        }
        assertEquals("закрывают значки", emptyList<String>(), busy)
    }

    /** Ни одно украшение не закрывает экран: рисунок полосы не выше, чем в макете. */
    @Test fun bandIsLow() {
        for (s in Season.entries) for (t in 0 until SeasonLook.TAKES) {
            val im = SeasonImages(s, 1920f, 1080f, 1f, LOW, true, t)
            val all = Bitmap.createBitmap(1920, im.lowHeight.toInt() + 1, Bitmap.Config.ARGB_8888).also { val c = Canvas(it); for (l in im.low) c.drawBitmap(l.bitmap, 0f, 0f, null) }
            // сплошное — не выше 46 единиц; фигурки — до 75
            val solid = all.part(0, 0, 1920, all.height - 46).count { (it ushr 24) > 110 } / 1920f
            assertTrue("$s-$t: $solid", solid < 6f)
            assertEquals("$s-$t: выше 76", 0, all.part(0, 0, 1920, all.height - 76).count { (it ushr 24) > 40 })
            val top = im.top!!
            val depth = SeasonImages.TOP_ROOM.toInt() + 4
            assertTrue("$s-$t: сверху ниже $depth", top.part(0, depth, 1920, top.height - depth).count { (it ushr 24) > 110 } < 60)
        }
    }

    private companion object { const val BACK = 0xFF0F0F0F.toInt() }
}
