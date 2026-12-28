package com.anilibertytv.box

import android.app.Application
import android.graphics.Bitmap
import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.datasource.ByteArrayDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSourceException
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.TransferListener
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.anilibertytv.box.feature.player.FrameGrabber
import com.anilibertytv.box.feature.player.Grabbed
import com.anilibertytv.box.feature.player.SeekPreviewPlan
import com.anilibertytv.box.feature.player.SeekPreviews
import com.anilibertytv.box.feature.player.SegmentHead
import com.anilibertytv.shared.prefetch.HlsSegment
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** Миниатюры при перемотке: готовятся заранее, сразу виден ближайший кадр, за пройденные места не ждём. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], application = Application::class)
class SeekPreviewsTest {
    private val segments = List(158) { HlsSegment("s$it", it * 10_000L, 10_000L) }

    // ── что готовить ──

    @Test fun `кадры — раз в сегмент, у фильма реже`() {
        assertEquals(1, SeekPreviewPlan.stride(segments))
        assertEquals("2 ч", 3, SeekPreviewPlan.stride(List(720) { HlsSegment("s$it", it * 10_000L, 10_000L) }))
        assertEquals("сегменты по 4 с", 2, SeekPreviewPlan.stride(List(100) { HlsSegment("s$it", it * 4_000L, 4_000L) }))
    }

    @Test fun `ближайшее начало сегмента`() {
        assertEquals(0, SeekPreviewPlan.at(segments, 0))
        assertEquals(0, SeekPreviewPlan.at(segments, 4_900))
        assertEquals(1, SeekPreviewPlan.at(segments, 5_100))
        assertEquals(64, SeekPreviewPlan.at(segments, 640_000))
        assertEquals(157, SeekPreviewPlan.at(segments, 9_999_999))
    }

    @Test fun `заранее — сначала редко по всей серии, потом чаще, и каждый по разу`() {
        val done = LinkedHashSet<Int>()
        while (true) done += SeekPreviewPlan.ahead(segments, 1, { it in done }, 400_000) ?: break
        assertEquals(segments.indices.toSet(), done)
        val order = done.toList()
        assertEquals("ближе к месту просмотра и вперёд", 48, order.first())
        // после десяти кадров покрыта вся серия, кроме последней полуминуты: до любого места — не больше 90 с
        val first = order.take(10).toSet()
        for (i in 0..153) assertTrue("$i", SeekPreviewPlan.nearest(segments, first, segments[i].startMs) != null)
    }

    @Test fun `далёкий кадр вместо нужного не показываем`() {
        assertEquals(10, SeekPreviewPlan.nearest(segments, setOf(10, 40), 150_000))
        assertNull(SeekPreviewPlan.nearest(segments, setOf(10, 40), 250_000))
        assertNull(SeekPreviewPlan.nearest(segments, emptySet(), 0))
    }

    @Test fun `рядом с отметкой — туда, куда её двигают`() {
        assertEquals(listOf(5, 6, 7, 4), SeekPreviewPlan.around(segments, 50_000, forward = true))
        assertEquals(listOf(5, 4, 3, 6), SeekPreviewPlan.around(segments, 50_000, forward = false))
        assertEquals(listOf(0, 1), SeekPreviewPlan.around(segments, 0, forward = false))
    }

    // ── работа целиком ──

    private inner class Player(val scope: TestScope, val frameMs: Long = 400) {
        var at = 0L
        var quiet = true
        var online = true
        var wrongTime = false
        var opens = 0
        var closes = 0
        val asked = mutableListOf<Int>()
        /** Что и когда на экране: ширина кадра = номер сегмента + 1. */
        val shown = mutableListOf<Int?>()
        val log = mutableListOf<String>()

        /** Что лежит на диске; null — серии там нет. */
        var disk: MutableMap<Long, ByteArray>? = null
        var whole = false

        private inner class Fake : FrameGrabber {
            override var bytes = 0L
            override suspend fun frame(positionMs: Long): Grabbed? {
                val i = (positionMs / 10_000).toInt()
                asked += i
                delay(frameMs)
                if (!online) return null
                bytes += 200_000
                return Grabbed(Bitmap.createBitmap(i + 1, 4, Bitmap.Config.ARGB_8888), if (wrongTime) (i + 1) * 10_000L else i * 10_000L + 83)
            }
            override fun close() { closes++ }
        }

        val previews = SeekPreviews(
            "u", scope.backgroundScope, load = { check(online); segments }, open = { opens++; Fake() },
            position = { at }, quiet = { quiet }, show = { shown += it?.let { b -> b.width - 1 } }, log = { log += it },
            codec = StandardTestDispatcher(scope.testScheduler), now = { scope.testScheduler.currentTime },
            saved = { disk.orEmpty() }, save = { f, all -> disk?.let { it += f; if (all) whole = true; true } ?: false },
        )

        fun pass(ms: Long) { scope.advanceTimeBy(ms); scope.runCurrent() }
        fun last() = shown.lastOrNull()
    }

    @Test fun `подготовились — кадр сразу и без новых запросов`() = runTest {
        val p = Player(this)
        p.previews.start(); p.pass(300_000)
        assertEquals("каждый по разу", segments.indices.toList(), p.asked.sorted())
        assertEquals("декодер отпущен", p.opens, p.closes)
        assertEquals(1, p.log.size)
        for (ms in listOf(100_000L, 900_000L, 30_000L)) { p.previews.aim(ms); p.pass(1); assertEquals((ms / 10_000).toInt(), p.last()) }
        p.pass(5_000)
        assertEquals(158, p.asked.size)
        p.previews.aim(null)
        assertNull(p.last())
    }

    @Test fun `серия на диске — кадры сохраняются, и второй раз их не достаём`() = runTest {
        val p = Player(this).apply { disk = mutableMapOf() }
        p.previews.start(); p.pass(20_000)
        assertFalse(p.previews.done)
        p.previews.pause()
        val part = p.disk!!.size
        assertTrue("$part", part > 5 && !p.whole)
        p.previews.start(); p.pass(300_000)
        assertTrue(p.previews.done && p.whole)
        assertEquals(158, p.disk!!.size)
        // без интернета и без единого нового кадра
        val again = Player(this).apply { disk = p.disk; quiet = false }
        again.previews.start(); again.previews.aim(1_030_000); again.pass(1)
        assertEquals(103, again.last())
        again.previews.aim(null); again.quiet = true; again.pass(5_000)
        assertTrue(again.asked.toString(), again.asked.isEmpty())
        assertTrue(again.previews.done)
    }

    @Test fun `серия попала на диск, пока её смотрели, — сохраняются и прежние кадры`() = runTest {
        val p = Player(this)
        p.previews.start(); p.pass(20_000); p.previews.pause()
        p.disk = mutableMapOf()
        p.previews.start(); p.pass(300_000)
        assertEquals(158, p.disk!!.size)
    }

    @Test fun `ещё готовятся — сразу ближайший, потом точный`() = runTest {
        val p = Player(this)
        p.previews.start(); p.pass(12_000)
        val before = p.asked.size
        p.previews.aim(1_030_000); p.pass(1)
        val near = checkNotNull(p.last()) { "кадра нет" }
        assertTrue("$near", near != 103 && kotlin.math.abs(near - 103) <= 9)
        p.pass(1_500)
        assertEquals(103, p.last())
        assertTrue("точный — следующим же запросом", 103 in p.asked.drop(before).take(2))
    }

    @Test fun `держат кнопку — за каждое место не беремся`() = runTest {
        val p = Player(this)
        p.quiet = false
        p.previews.start(); p.pass(2_000)
        assertTrue("серия без запаса — заранее ничего", p.asked.isEmpty())
        for (i in 1..40) { p.previews.aim(i * 10_000L); p.pass(50) }
        p.pass(1_000)
        assertEquals(listOf(40), p.asked)
        assertEquals(40, p.last())
        p.pass(20_000)
        assertEquals("соседние тоже ждут запаса", listOf(40), p.asked)
    }

    @Test fun `отпустили, пока кадр доставался, — на экране пусто`() = runTest {
        val p = Player(this)
        p.quiet = false
        p.previews.start(); p.previews.aim(500_000); p.pass(300)
        p.previews.aim(null); p.pass(3_000)
        assertTrue(p.shown.toString(), p.shown.all { it == null })
        // но кадр остался
        p.previews.aim(500_000); p.pass(1)
        assertEquals(50, p.last())
    }

    @Test fun `свернули и вернулись — готовое осталось, декодер отпускали`() = runTest {
        val p = Player(this)
        p.previews.start(); p.pass(20_000)
        val had = p.asked.toSet()
        p.previews.pause()
        assertEquals(p.opens, p.closes)
        val n = p.asked.size
        p.pass(60_000)
        assertEquals("в фоне тихо", n, p.asked.size)
        p.previews.start(); p.pass(300_000)
        // начатый при сворачивании кадр не засчитан — его берём ещё раз
        assertTrue(p.asked.size <= 159)
        assertTrue(p.asked.toSet().containsAll(segments.indices.toSet()) && had.isNotEmpty())
    }

    @Test fun `нет сети — не долбим, появилась — догоняем`() = runTest {
        val p = Player(this)
        p.previews.start(); p.pass(5_000)
        p.online = false
        val n = p.asked.size
        p.pass(60_000)
        assertTrue("за минуту без сети: ${p.asked.size - n}", p.asked.size - n in 1..24)
        p.online = true
        p.pass(400_000)
        for (i in listOf(3, 77, 157)) { p.previews.aim(i * 10_000L); p.pass(1); assertEquals(i, p.last()) }
    }

    @Test fun `кадр не из того сегмента не берём`() = runTest {
        val p = Player(this)
        p.wrongTime = true
        p.previews.start(); p.previews.aim(500_000); p.pass(5_000)
        assertTrue(p.shown.all { it == null })
    }

    // ── начало сегмента ──

    /** Сервер: отдаёт куски и помнит, сколько просили. */
    private class Server(val body: ByteArray) : DataSource {
        val asked = mutableListOf<LongRange>()
        private var inner: ByteArrayDataSource? = null
        override fun open(dataSpec: DataSpec): Long {
            asked += dataSpec.position until dataSpec.position + dataSpec.length
            if (dataSpec.position >= body.size) throw DataSourceException(PlaybackException.ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE)
            val n = minOf(dataSpec.length, body.size - dataSpec.position)
            inner = ByteArrayDataSource(body)
            return inner!!.open(dataSpec.buildUpon().setLength(n).build())
        }
        override fun read(buffer: ByteArray, offset: Int, length: Int) = inner!!.read(buffer, offset, length)
        override fun getUri(): Uri? = Uri.EMPTY
        override fun getResponseHeaders(): Map<String, List<String>> = emptyMap()
        override fun addTransferListener(transferListener: TransferListener) = Unit
        override fun close() { inner = null }
    }

    private fun drain(s: DataSource): ByteArray {
        val out = java.io.ByteArrayOutputStream(); val b = ByteArray(10_000)
        while (true) { val n = s.read(b, 0, b.size); if (n == C.RESULT_END_OF_INPUT) return out.toByteArray(); out.write(b, 0, n) }
    }

    @Test fun `кадр готов — качаем только начало сегмента, не готов — до конца`() {
        val part = SegmentHead.PART.toInt()
        for ((size, wanted, want) in listOf(
            Triple(part * 5 + 17, false, part), Triple(part * 2 + 17, true, part * 2 + 17), Triple(part * 2, true, part * 2), Triple(1_000, true, 1_000),
        )) {
            val body = ByteArray(size) { (it % 251).toByte() }
            val server = Server(body); var read = 0
            val head = SegmentHead(server, { wanted }) { read += it }
            head.open(DataSpec(Uri.parse("http://x/a.ts")))
            val got = drain(head)
            assertArrayEquals("$size", body.copyOf(want), got)
            assertEquals(want, read)
            assertEquals("после конца — снова конец", C.RESULT_END_OF_INPUT, head.read(ByteArray(8), 0, 8))
            head.close()
            assertFalse(server.asked.isEmpty())
        }
    }
}
