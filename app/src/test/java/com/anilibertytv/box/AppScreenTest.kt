package com.anilibertytv.box

import android.os.Looper
import androidx.media3.common.Player
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.anilibertytv.box.feature.player.AppScreen
import com.anilibertytv.box.feature.player.FrameRateMath.Mode
import com.anilibertytv.box.feature.player.HoldWhileDark
import com.anilibertytv.box.feature.player.SavedScreen
import com.anilibertytv.box.feature.player.Tv
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import java.lang.reflect.Proxy
import java.time.Duration

/** Частота экрана на всё приложение (0.8.33): телевизор и приставка — ненастоящие, правила — как у Android. */
@RunWith(AndroidJUnit4::class)
class AppScreenTest {
    /** Телевизор: режим меняется через 0,8 с, просьба окна действует, пока окно на экране; [blinks] — сколько раз погас. */
    private class Box(override val modes: List<Mode>, var system: Mode) : Tv {
        override var current = system
        var visible = true
        var blinks = 0
        private val watchers = mutableListOf<() -> Unit>()
        override var asked = 0
        override fun watch(onChange: () -> Unit): () -> Unit { watchers += onChange; return { watchers -= onChange } }

        fun settle() {
            pass(800)
            val to = modes.firstOrNull { it.id == asked }.takeIf { visible } ?: system
            if (to.id != current.id) { current = to; blinks++; watchers.toList().forEach { it() } }
            pass(7_000)
        }
    }

    /** Приставка и монитор автора проекта. */
    private val monitor = listOf(
        Mode(1, 3840, 2160, 60f), Mode(2, 3840, 2160, 59.94f),
        Mode(3, 1920, 1080, 60f), Mode(4, 1920, 1080, 59.94f), Mode(5, 1920, 1080, 120f), Mode(6, 1920, 1080, 119.88f),
    )
    /** Обычный телевизор: 24 Гц есть, 120 нет. */
    private val television = listOf(
        Mode(1, 3840, 2160, 60f), Mode(2, 3840, 2160, 50f), Mode(3, 3840, 2160, 25f), Mode(4, 3840, 2160, 24f), Mode(5, 3840, 2160, 23.976f),
        Mode(6, 1920, 1080, 60f),
    )

    private var memory: String? = null
    private val log = mutableListOf<String>()

    private fun Box.enter() { visible = true; AppScreen.enter(this, memory) { log += it }?.let { memory = it }; settle() }
    private fun Box.leave() { AppScreen.leave(this); visible = false; settle(); pass(10_000) }
    private fun Box.watch(fps: Float) { AppScreen.show(this, fps) { log += it }; settle() }
    private fun closePlayer() { AppScreen.playing = null }

    /** Система закрыла приложение: в памяти ничего нет, остались только настройки. */
    private fun killed() = AppScreen.resetForTest()

    @Before fun start() = AppScreen.resetForTest()
    @After fun end() = AppScreen.resetForTest()

    @Test fun `монитор — один раз на входе, серии экран не трогают`() {
        val tv = Box(monitor, monitor[0])
        tv.enter()
        assertEquals("1080p 119,88", 6, tv.current.id)
        repeat(3) { tv.watch(23.976f); closePlayer(); tv.settle() }
        assertEquals("погас один раз", 1, tv.blinks)
        tv.leave()
        assertEquals("вернулись 4K 60", 1, tv.current.id)
        assertEquals(2, tv.blinks)
    }

    @Test fun `на 119,88 и серии с 24, 29,97 и 30 кадрами ничего не меняют`() {
        val tv = Box(monitor, monitor[0])
        tv.enter()
        for (fps in listOf(24f, 29.97f, 30f, 59.94f, 23.976f)) tv.watch(fps)
        assertEquals(6, tv.current.id)
        assertEquals(1, tv.blinks)
        // 25 к/с монитор ровно показать не может: экран не трогаем, в отчёт пишем почему
        tv.watch(25f)
        assertEquals(1, tv.blinks)
        assertTrue(log.last(), "режима нет" in log.last())
    }

    @Test fun `телевизор — серия с 24 к_с меняет режим, и он остаётся после плеера`() {
        val tv = Box(television, television[0])
        tv.enter()
        assertEquals("23,976 Гц", 5, tv.current.id)
        tv.watch(24f)
        assertEquals("24 Гц", 4, tv.current.id)
        // следующая серия того же аниме
        tv.watch(24f)
        closePlayer(); tv.settle()
        assertEquals("вышли из плеера — осталось 24", 4, tv.current.id)
        assertEquals(2, tv.blinks)
        // другое аниме, 25 к/с
        tv.watch(25f)
        assertEquals("25 Гц", 3, tv.current.id)
        assertEquals(3, tv.blinks)
        // обычное аниме
        tv.watch(23.976f)
        assertEquals(5, tv.current.id)
        assertEquals(4, tv.blinks)
    }

    @Test fun `после 24 вышли из приложения и вернулись — снова обычная частота`() {
        val tv = Box(television, television[0])
        tv.enter(); tv.watch(24f); closePlayer()
        tv.leave()
        assertEquals("стандартная", 1, tv.current.id)
        tv.enter()
        assertEquals("23,976, а не 24", 5, tv.current.id)
    }

    @Test fun `свернули плеер с 24 к_с и вернулись в него — сразу 24, без лишнего мигания`() {
        val tv = Box(television, television[0])
        tv.enter(); tv.watch(24f); tv.leave()
        val before = tv.blinks
        tv.enter()
        assertEquals(4, tv.current.id)
        tv.watch(24f)
        assertEquals(before + 1, tv.blinks)
    }

    @Test fun `выбор запоминается и берётся из памяти`() {
        val tv = Box(monitor, monitor[0])
        tv.enter()
        assertTrue(memory, memory!!.endsWith("|3840x2160@60|1920x1080@119.88|2"))
        val first = memory
        tv.leave(); killed()
        tv.enter()
        assertEquals(6, tv.current.id)
        assertEquals("запоминать нечего", first, memory)
    }

    @Test fun `в память попало другое, но подходящее — берём из памяти, а не ищем`() {
        val tv = Box(monitor, monitor[0])
        tv.enter(); tv.leave(); killed()
        memory = memory!!.replace("|1920x1080@119.88|", "|1920x1080@120|")
        tv.enter()
        assertEquals(5, tv.current.id)
    }

    @Test fun `подключили другой телевизор — выбираем заново`() {
        Box(monitor, monitor[0]).run { enter(); leave() }
        killed()
        val tv = Box(television, television[0])
        tv.enter()
        assertEquals(5, tv.current.id)
    }

    @Test fun `в настройках приставки выбрали Full HD — ищем от него`() {
        val tv = Box(monitor, monitor[0])
        tv.enter(); tv.leave(); killed()
        tv.system = monitor[2]; tv.settle()
        tv.enter()
        assertEquals(6, tv.current.id)
        tv.leave()
        assertEquals("вернулись в Full HD 60, а не в 4K", 3, tv.current.id)
    }

    @Test fun `быстро вышли и вошли — прежний режим не перепутан с нашим`() {
        val tv = Box(monitor, monitor[0])
        tv.enter()
        AppScreen.leave(tv); pass(500) // экран ещё не успел вернуться
        tv.enter()
        assertEquals(1, tv.blinks)
        tv.leave()
        assertEquals(1, tv.current.id)
    }

    @Test fun `закрыли и сразу открыли заново — то же`() {
        val tv = Box(monitor, monitor[0])
        tv.enter()
        AppScreen.leave(tv); killed()
        tv.enter()
        assertEquals("экран держим", 6, tv.current.id)
        assertEquals(1, tv.blinks)
        assertTrue(memory!!.contains("|3840x2160@60|"))
    }

    @Test fun `приставка уже на 119,88 — экран не гаснет ни разу`() {
        val tv = Box(monitor, monitor[5])
        tv.enter(); tv.watch(23.976f); closePlayer(); tv.leave()
        assertEquals(0, tv.blinks)
        assertEquals(6, tv.current.id)
    }

    @Test fun `подходящей частоты нет — экран не трогаем`() {
        val only60 = monitor.take(4)
        val tv = Box(only60, only60[0])
        tv.enter(); tv.watch(23.976f); tv.leave()
        assertEquals(0, tv.blinks)
        assertTrue(log.toString(), "есть 3840×2160 60 Гц" in log.first())
    }

    @Test fun `настройку включили и выключили, не выходя из приложения`() {
        val tv = Box(monitor, monitor[0])
        tv.enter()
        AppScreen.off(tv); tv.settle()
        assertEquals("прежний режим сразу", 1, tv.current.id)
        pass(9_000)
        assertEquals("просьба снята", 0, tv.asked)
        tv.watch(23.976f)
        assertEquals("выключено — серия экран не меняет", 1, tv.current.id)
        tv.enter()
        assertEquals(6, tv.current.id)
    }

    /** Телевизор 4K 120 Гц: в одном разрешении есть и 119,88, и 23,976 Гц. */
    private val fast = listOf(
        Mode(1, 3840, 2160, 60f), Mode(2, 3840, 2160, 50f), Mode(3, 3840, 2160, 25f), Mode(4, 3840, 2160, 24f), Mode(5, 3840, 2160, 23.976f),
        Mode(6, 3840, 2160, 120f), Mode(7, 3840, 2160, 119.88f),
    )

    @Test fun `есть и 119,88, и 23,976 — приложение на 119,88, после 25 к_с возвращаемся туда же`() {
        val tv = Box(fast, fast[0])
        tv.enter()
        assertEquals("119,88 Гц", 7, tv.current.id)
        for (fps in listOf(23.976f, 24f, 29.97f, 30f)) tv.watch(fps)
        assertEquals("ровно и так", 1, tv.blinks)
        tv.watch(25f)
        assertEquals(3, tv.current.id)
        tv.watch(23.976f)
        assertEquals("снова 119,88, а не 23,976", 7, tv.current.id)
        closePlayer(); tv.leave()
        assertEquals(1, tv.current.id)
    }

    @Test fun `обновились с 0_8_33 — прежний выбор 23,976 не мешает новому порядку`() {
        val screen = SavedScreen.screen(fast)
        memory = "$screen|3840x2160@60|3840x2160@23.976"
        val tv = Box(fast, fast[0])
        tv.enter()
        assertEquals(7, tv.current.id)
        assertEquals("$screen|3840x2160@60|3840x2160@119.88|2", memory)
        // приложение обновилось, пока экран ещё на 23,976: прежний режим помним — 4K 60, а не 23,976
        killed(); memory = "$screen|3840x2160@60|3840x2160@23.976"
        val held = Box(fast, fast[0]).also { it.asked = 5; it.settle() }
        held.enter()
        assertEquals(7, held.current.id)
        assertTrue(memory, "|3840x2160@60|" in memory!!)
    }

    @Test fun `пока экран чёрный, серия ждёт`() {
        val tv = Box(television, television[0])
        tv.enter()
        var plays = false
        val listeners = mutableListOf<Player.Listener>()
        val player = Proxy.newProxyInstance(javaClass.classLoader, arrayOf(Player::class.java)) { _, m, a ->
            when (m.name) {
                "addListener" -> { listeners += a[0] as Player.Listener; Unit }
                "removeListener" -> { listeners -= a[0] as Player.Listener; Unit }
                "getPlayWhenReady" -> plays
                "setPlayWhenReady" -> { val v = a[0] as Boolean; if (v != plays) { plays = v; listeners.toList().forEach { it.onPlayWhenReadyChanged(v, 1) } }; Unit }
                else -> error(m.name)
            }
        } as Player
        val hold = HoldWhileDark(player)
        player.playWhenReady = true
        assertTrue("экран на месте — играет", plays)
        AppScreen.show(tv, 24f) {}
        pass(0)
        assertFalse("гаснет — стоит", plays); assertTrue(HoldWhileDark.held)
        player.playWhenReady = true
        assertFalse("нажали «играть» в темноте — всё равно ждёт", plays)
        tv.settle()
        assertTrue("дальше сама", plays); assertFalse(HoldWhileDark.held)
        hold.release()
        assertEquals(0, listeners.size)
    }

    @Test fun `зритель на паузе — после смены экрана пауза осталась`() {
        val tv = Box(television, television[0])
        assertNull(AppScreen.playing)
        tv.enter(); tv.watch(24f)
        assertFalse(HoldWhileDark.held)
        assertEquals(24f, AppScreen.playing)
    }

    private companion object {
        fun pass(ms: Long) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))
    }
}
