package com.anilibertytv.box

import android.content.ComponentCallbacks2
import com.anilibertytv.box.core.datastore.FrameRateMatch
import com.anilibertytv.box.core.prefetch.WarmupRules
import com.anilibertytv.box.core.util.MemoryTrim
import com.anilibertytv.box.core.util.TrimAction
import com.anilibertytv.box.feature.player.FrameCountMeter
import com.anilibertytv.box.feature.player.FrameRateMath
import com.anilibertytv.box.feature.player.FrameRateMath.Mode
import com.anilibertytv.box.feature.player.FrameRatePolicy
import com.anilibertytv.shared.prefetch.HlsSegment
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Идеи из YouTube и ТВ-приложений (PLAN §14): частота экрана, быстрый старт, память. */
class OptimizationIdeasTest {

    /** Метки времени кадров как в TS-сегментах: такты 90 кГц, округлённые до микросекунд. */
    private fun deltas(fps: Double, n: Int = FrameRateMath.SAMPLES): LongArray {
        val ticks = 90_000.0 / fps
        return LongArray(n) { i -> (((i + 1) * ticks).toLong() - (i * ticks).toLong()) * 1_000_000L / 90_000L }
    }

    @Test fun `частота кадров определяется по меткам времени`() {
        assertEquals(23.976f, FrameRateMath.estimate(deltas(24_000.0 / 1001))!!, 0.001f)
        assertEquals(24f, FrameRateMath.estimate(deltas(24.0))!!, 0.001f)
        assertEquals(25f, FrameRateMath.estimate(deltas(25.0))!!, 0.001f)
        assertEquals(29.97f, FrameRateMath.estimate(deltas(30_000.0 / 1001))!!, 0.001f)
    }

    /** Декодер приставки отдаёт метки в целых миллисекундах: 41, 42, 42 (счётчик на Xiaomi без конца писал «измеряем»). */
    @Test fun `метки округлены до миллисекунд`() {
        for (fps in listOf(24_000.0 / 1001, 24.0, 25.0, 30_000.0 / 1001)) {
            val d = LongArray(FrameRateMath.SAMPLES) { i -> ((i + 1) * 1_000 / fps).toLong() * 1_000 - (i * 1_000 / fps).toLong() * 1_000 }
            assertEquals(fps.toFloat(), FrameRateMath.estimate(d)!!, 0.001f)
        }
    }

    private fun counted(fps: Double, seconds: Int, stop: Set<Int> = emptySet(), jumpAt: Int = -1): Float? {
        val m = FrameCountMeter()
        var pos = 100_000L; var frames = 3
        for (i in 0 until seconds) {
            if (i in stop) { m.add(frames, pos, false); continue }
            if (i == jumpAt) { pos += 60_000; frames += 2 }
            m.add(frames, pos, true)?.let { return it }
            pos += 1_000; frames = 3 + ((pos - 100_000 - (if (jumpAt in 0..i) 60_000 else 0)) * fps / 1_000).toInt()
        }
        return null
    }

    @Test fun `частота по числу кадров`() {
        assertEquals(23.976f, counted(24_000.0 / 1001, 15)!!, 0.001f)
        assertEquals(25f, counted(25.0, 15)!!, 0.001f)
        assertEquals(29.97f, counted(30_000.0 / 1001, 15)!!, 0.001f)
        assertNull("мало времени", counted(23.976, 8))
        assertNull("частоты такой нет", counted(20.0, 40))
        assertNull("пауза — счёт заново", counted(23.976, 16, stop = setOf(8)))
        assertEquals(23.976f, counted(23.976, 25, stop = setOf(8))!!, 0.001f)
        assertEquals("перемотка", 23.976f, counted(23.976, 25, jumpAt = 6)!!, 0.001f)
    }

    /** Full HD на 60 и 120 Гц без 24: под аниме годится 120 — каждый кадр ровно пять раз. */
    @Test fun `монитор без 24 герц`() {
        val list = listOf(Mode(1, 1920, 1080, 59.94f), Mode(2, 1920, 1080, 60f), Mode(3, 1920, 1080, 120f))
        assertEquals(3, FrameRateMath.best(list, list[1], 23.976f)?.id)
        assertEquals(true, FrameRateMath.even(120f, 23.976f))
        // 119,88 — ровно пять раз по 23,976: точнее, чем 120
        assertEquals(4, FrameRateMath.best(list + Mode(4, 1920, 1080, 119.88f), list[1], 23.976f)?.id)
    }

    private val uhd = listOf(Mode(1, 3840, 2160, 60f), Mode(2, 3840, 2160, 59.94f), Mode(3, 1920, 1080, 60f), Mode(4, 1920, 1080, 120f), Mode(5, 1280, 720, 24f))

    @Test fun `в 4K нет нужной частоты — берём Full HD`() {
        assertEquals(4, FrameRateMath.best(uhd, uhd[0], 23.976f)?.id)
        // в своём разрешении частота есть — разрешение не трогаем, даже если в меньшем она выше
        assertEquals(6, FrameRateMath.best(uhd + Mode(6, 3840, 2160, 23.976f), uhd[0], 23.976f)?.id)
    }

    @Test fun `идём по разрешениям по порядку`() {
        val qhd = uhd + Mode(7, 2560, 1440, 120f)
        assertEquals(7, FrameRateMath.best(qhd, uhd[0], 23.976f)?.id)
        // вверх не поднимаемся: 4K на 24 Гц есть, но зритель выбрал Full HD
        assertEquals(4, FrameRateMath.best(uhd + Mode(6, 3840, 2160, 23.976f), uhd[2], 23.976f)?.id)
    }

    @Test fun `ниже Full HD и в другую форму экрана не переключаем`() {
        assertNull(FrameRateMath.best(uhd - uhd[3], uhd[0], 23.976f))
        val wide = Mode(8, 2560, 1080, 60f)
        assertNull(FrameRateMath.best(uhd + wide, wide, 23.976f))
        // приставка и так на 720p — ищем только в нём
        assertEquals(5, FrameRateMath.best(uhd, Mode(9, 1280, 720, 60f), 24f)?.id)
    }

    @Test fun `следующая серия с другой частотой — ищем от прежнего режима`() {
        val home = uhd[0]; val now = uhd[3]
        assertNull("та же частота", FrameRateMath.next(uhd, home, now, 23.976f))
        val film = Mode(11, 1920, 1080, 23.976f)
        assertEquals("подходит прежний", home, FrameRateMath.next(uhd + film, home, film, 30f))
        val with50 = uhd + Mode(10, 3840, 2160, 50f)
        assertEquals(10, FrameRateMath.next(with50, home, now, 25f)?.id)
    }

    /** Медленная приставка теряет кадры: полной выборки подряд может не набраться. */
    @Test fun `точные метки — хватает половины выборки, округлённые — нет`() {
        val half = FrameRateMath.SAMPLES / 2
        for (fps in listOf(24_000.0 / 1001, 24.0, 25.0, 30_000.0 / 1001, 30.0)) {
            assertEquals(fps.toFloat(), FrameRateMath.early(deltas(fps, half))!!, 0.001f)
        }
        assertNull(FrameRateMath.early(LongArray(half) { i -> if (i % 3 == 0) 41_000 else 42_000 }))
        // шаг записан ровно 42 мс (23,81 к/с) — это обычное аниме, а не «измеряем» без конца
        assertEquals(23.976f, FrameRateMath.estimate(LongArray(FrameRateMath.SAMPLES) { 42_000 }))
        assertEquals(29.97f, FrameRateMath.estimate(LongArray(FrameRateMath.SAMPLES) { 33_000 }))
    }

    @Test fun `частота переменная — видно по нескольким неудачным счётам`() {
        val m = FrameCountMeter()
        for (i in 0..40) assertNull(m.add(i * 27, i * 1_000L, true))
        assertEquals(3, m.failed)
        m.next()
        assertEquals(0, m.failed)
    }

    @Test fun `неровные кадры и мало данных — частоты нет`() {
        assertNull(FrameRateMath.estimate(LongArray(5) { 41_708 }))
        val mixed = deltas(23.976).also { d -> for (i in 0 until d.size / 3) d[i * 3] = 20_000 }
        assertNull(FrameRateMath.estimate(mixed))
    }

    private val modes = listOf(
        Mode(1, 1920, 1080, 60f), Mode(2, 1920, 1080, 59.94f), Mode(3, 1920, 1080, 50f),
        Mode(4, 1920, 1080, 24f), Mode(5, 1920, 1080, 23.976f), Mode(6, 3840, 2160, 23.976f),
    )

    @Test fun `аниме 23,976 на экране 60 Гц — переход на 23,976 Гц того же разрешения`() {
        assertEquals(5, FrameRateMath.best(modes, modes[0], 23.976f)?.id)
        assertEquals(4, FrameRateMath.best(modes, modes[0], 24f)?.id)
        assertEquals(3, FrameRateMath.best(modes, modes[0], 25f)?.id)
    }

    @Test fun `нет точного режима — берём почти подходящий, нет никакого — не трогаем`() {
        val noExact = modes.filterNot { it.id == 5 || it.id == 6 }
        assertEquals(4, FrameRateMath.best(noExact, noExact[0], 23.976f)?.id)
        assertNull(FrameRateMath.best(listOf(modes[0], modes[1]), modes[0], 23.976f))
    }

    @Test fun `подходящий экран не переключаем`() {
        assertNull(FrameRateMath.best(modes, modes[0], 30f))
        assertEquals("точная — 59,94", 2, FrameRateMath.best(modes, modes[0], 29.97f)?.id)
        assertNull(FrameRateMath.best(modes, modes[4], 23.976f))
        assertNull(FrameRateMath.best(modes, Mode(9, 1920, 1080, 120f), 24f))
    }

    /** На каждую частоту аниме — свои частоты экрана; телевизор умеет всё, приставка стоит на 60 Гц. */
    @Test fun `каждой частоте аниме — своя частота экрана`() {
        val rates = floatArrayOf(23.976f, 24f, 25f, 29.97f, 30f, 47.952f, 48f, 50f, 59.94f, 60f, 100f, 119.88f, 120f, 143.856f, 144f)
        val now = Mode(0, 3840, 2160, 60f)
        fun order(fps: Float): List<Float> {
            var left = rates.mapIndexed { i, r -> Mode(i + 1, 3840, 2160, r) }
            return buildList { while (true) { val m = FrameRateMath.best(left + now, now, fps) ?: break; add(m.refresh); left = left - m } }
        }
        // сначала родная, потом точно кратные, потом почти кратные — внутри каждой группы от большей к меньшей
        assertEquals(listOf(23.976f, 143.856f, 119.88f, 47.952f, 144f, 120f, 48f, 24f), order(23.976f))
        assertEquals(listOf(24f, 144f, 120f, 48f, 143.856f, 119.88f, 47.952f, 23.976f), order(24f))
        assertEquals(listOf(25f, 100f, 50f), order(25f))
        assertEquals(listOf(29.97f, 119.88f, 59.94f, 120f), order(29.97f).take(4))
        assertEquals("приставка уже на 60 Гц", emptyList<Float>(), order(30f))
        assertEquals("50 к/с", listOf(50f, 100f), order(50f))
    }

    /**
     * Любой экран × любая частота аниме × любой режим, выбранный в приставке: частоту находим всегда, когда она
     * есть, не поднимаем разрешение, не опускаемся ниже Full HD и не меняем форму картинки.
     */
    @Test fun `все экраны и все частоты`() {
        fun screen(vararg sizes: Pair<Pair<Int, Int>, List<Float>>): List<Mode> {
            var id = 0
            return sizes.flatMap { (s, rates) -> rates.map { Mode(++id, s.first, s.second, it) } }
        }
        val hd = 1280 to 720; val fhd = 1920 to 1080; val qhd = 2560 to 1440; val uhd = 3840 to 2160; val dci = 4096 to 2160
        val ntsc = listOf(60f, 59.94f, 30f, 29.97f, 24f, 23.976f); val pal = listOf(50f, 25f)
        val screens = mapOf(
            "телевизор 4K, все частоты" to screen(uhd to ntsc + pal, dci to ntsc + pal, fhd to ntsc + pal, hd to listOf(60f, 59.94f, 50f)),
            "телевизор 4K 120 Гц" to screen(uhd to ntsc + pal + listOf(100f, 119.88f, 120f), fhd to ntsc + pal + listOf(100f, 119.88f, 120f)),
            "4K только 60 Гц, остальное в Full HD" to screen(uhd to listOf(60f, 30f), fhd to ntsc + pal, hd to listOf(60f, 50f)),
            "старый телевизор Full HD" to screen(fhd to listOf(60f, 50f, 24f), hd to listOf(60f, 50f)),
            "телевизор 720p" to screen(hd to listOf(60f, 59.94f, 50f)),
            "монитор автора" to screen(uhd to listOf(60f, 59.94f), fhd to listOf(60f, 59.94f, 120f, 119.88f)),
            "монитор 2K 144 Гц" to screen(qhd to listOf(60f, 59.94f, 120f, 144f), fhd to listOf(60f, 75f, 120f)),
            "монитор 165 Гц" to screen(qhd to listOf(59.951f, 164.9f), fhd to listOf(60f, 74.973f)),
            "широкий монитор" to screen((3440 to 1440) to listOf(59.973f, 100f), (2560 to 1080) to listOf(60f), fhd to listOf(60f, 50f, 24f)),
            "проектор только 60 Гц" to screen(fhd to listOf(60f)),
        )
        for ((name, modes) in screens) for (home in modes) for (fps in floatArrayOf(23.976f, 24f, 25f, 29.97f, 30f, 50f, 59.94f, 60f)) {
            val at = "$name, ${home.width}×${home.height} ${home.refresh}, $fps к/с"
            val got = FrameRateMath.next(modes, home, home, fps) ?: home
            val allowed = modes.filter { m ->
                m.sameSize(home) || (m.width in 1920..home.width && m.height in 1080..home.height &&
                    kotlin.math.abs(m.width * home.height / (m.height * home.width).toFloat() - 1) < 0.08f)
            }
            assertEquals("$at: разрешение", true, got in allowed)
            assertEquals("$at: частота есть, а не выбрана (${got.refresh})", allowed.any { FrameRateMath.even(it.refresh, fps) }, FrameRateMath.even(got.refresh, fps))
            // в том же разрешении есть точная — берём её, а не «почти» (от 100 Гц разницы не видно)
            val exact = allowed.any { it.sameSize(got) && FrameRateMath.settled(it.refresh, fps) }
            if (exact) assertEquals("$at: ${got.refresh}", true, FrameRateMath.settled(got.refresh, fps))
            // приложение открыто на обычной частоте, серия — на другой, потом снова обычная: возвращаемся туда же
            val usual = FrameRateMath.best(modes, home, 23.976f, smooth = true) ?: home
            assertEquals("$at: частота приложения", allowed.any { FrameRateMath.even(it.refresh, 23.976f) }, FrameRateMath.even(usual.refresh, 23.976f))
            // разрешение — то же, что выбрали бы и для одной серии: ради плавного меню его не уменьшаем
            assertEquals("$at: разрешение приложения", true, usual.sameSize(FrameRateMath.best(modes, home, 23.976f) ?: home))
            val quick = modes.any { it.sameSize(usual) && it.refresh >= 100f && FrameRateMath.even(it.refresh, 23.976f) }
            assertEquals("$at: плавное меню", quick, usual.refresh >= 100f && FrameRateMath.even(usual.refresh, 23.976f))
            val during = FrameRateMath.next(modes, home, usual, fps) ?: usual
            val after = FrameRateMath.next(modes, home, during, 23.976f, smooth = true) ?: during
            assertEquals("$at: после серии", FrameRateMath.even(usual.refresh, 23.976f), FrameRateMath.even(after.refresh, 23.976f))
        }
    }

    /** Решение автора проекта для частоты всего приложения: меню должно листаться плавно. */
    @Test fun `приложению — сначала 119,88 и 120 Гц, потом 23,976 и 24`() {
        val now = Mode(0, 3840, 2160, 60f)
        fun order(vararg rates: Float): List<Float> {
            var left = rates.mapIndexed { i, r -> Mode(i + 1, 3840, 2160, r) }
            return buildList { while (true) { val m = FrameRateMath.best(left + now, now, 23.976f, smooth = true) ?: break; add(m.refresh); left = left - m } }
        }
        assertEquals(listOf(119.88f, 120f, 23.976f, 24f), order(23.976f, 24f, 25f, 50f, 59.94f, 100f, 119.88f, 120f))
        // в 4K есть 23,976, а 120 — только в Full HD: остаёмся в 4K
        val uhd24 = Mode(1, 3840, 2160, 23.976f); val fhd120 = Mode(2, 1920, 1080, 119.88f)
        assertEquals(uhd24, FrameRateMath.best(listOf(now, uhd24, fhd120), now, 23.976f, smooth = true))
        // сама приставка стоит на 23,976
        val uhd120 = Mode(3, 3840, 2160, 120f)
        assertEquals(uhd120, FrameRateMath.best(listOf(uhd24, uhd120), uhd24, 23.976f, smooth = true))
        assertNull(FrameRateMath.best(listOf(uhd24, fhd120), uhd24, 23.976f, smooth = true))
    }

    @Test fun `29,97 на 60 Гц и 30 на 59,94 — переходим на точную, если она есть`() {
        val m60 = Mode(1, 1920, 1080, 60f); val m59 = Mode(2, 1920, 1080, 59.94f)
        assertEquals(m59, FrameRateMath.next(listOf(m60, m59), m60, m60, 29.97f))
        assertEquals(m60, FrameRateMath.next(listOf(m60, m59), m60, m59, 30f))
        assertNull("точной нет — и так почти ровно", FrameRateMath.next(listOf(m60), m60, m60, 29.97f))
        val m119 = Mode(3, 1920, 1080, 119.88f)
        for (fps in listOf(23.976f, 24f, 29.97f, 30f)) assertNull("на 119,88 Гц ровно всё", FrameRateMath.next(listOf(m60, m59, m119), m60, m119, fps))
    }

    /** Порядок автора проекта: родная частота, потом кратные — точные раньше почти точных, большие раньше меньших. */
    @Test fun `сначала родная частота, потом кратные`() {
        fun order(fps: Float, vararg rates: Float): List<Float> {
            val now = Mode(0, 1920, 1080, 60f)
            var left = rates.mapIndexed { i, r -> Mode(i + 1, 1920, 1080, r) }
            return buildList { while (true) { val m = FrameRateMath.best(left + now, now, fps) ?: break; add(m.refresh); left = left - m } }
        }
        assertEquals(listOf(23.976f, 119.88f, 120f, 24f), order(23.976f, 24f, 50f, 59.94f, 120f, 119.88f, 23.976f))
        assertEquals(listOf(24f, 120f, 119.88f, 23.976f), order(24f, 23.976f, 50f, 59.94f, 119.88f, 120f, 24f))
        assertEquals(listOf(25f, 100f, 50f), order(25f, 24f, 50f, 25f, 100f, 120f))
    }

    @Test fun `настройка и системное соответствие частоте кадров`() {
        assertEquals(FrameRatePolicy.Switch, FrameRateMath.policy(FrameRateMatch.Always, FrameRateMath.SYSTEM_NEVER))
        assertEquals(FrameRatePolicy.Off, FrameRateMath.policy(FrameRateMatch.Off, FrameRateMath.SYSTEM_ALWAYS))
        assertEquals(FrameRatePolicy.Switch, FrameRateMath.policy(FrameRateMatch.System, FrameRateMath.SYSTEM_ALWAYS))
        assertEquals(FrameRatePolicy.Off, FrameRateMath.policy(FrameRateMatch.System, FrameRateMath.SYSTEM_NEVER))
        assertEquals(FrameRatePolicy.Seamless, FrameRateMath.policy(FrameRateMatch.System, 1))
        assertEquals(FrameRatePolicy.Seamless, FrameRateMath.policy(FrameRateMatch.System, null))
    }

    private val segments = (0 until 5).map { HlsSegment("https://cdn/x_0000$it.ts", it * 12_000L, 12_000L) }

    @Test fun `быстрый старт — начало сегмента или сегмент целиком`() {
        assertEquals(WarmupRules.HEAD_BYTES, WarmupRules.plan(segments, 0)?.bytes)
        assertEquals(segments[0], WarmupRules.plan(segments, 0)?.segment)
        // продолжение с 0:30 — плеер прочитает сегмент 24–36 с с самого начала
        val mid = WarmupRules.plan(segments, 30_000)
        assertEquals(segments[2], mid?.segment)
        assertNull(mid?.bytes)
        assertEquals(WarmupRules.HEAD_BYTES, WarmupRules.plan(segments, 37_000)?.bytes)
        assertNull(WarmupRules.plan(segments, 60_000))
        assertNull(WarmupRules.plan(emptyList(), 0))
    }

    @Suppress("DEPRECATION")
    @Test fun `сигналы памяти`() {
        assertEquals(TrimAction.None, MemoryTrim.action(ComponentCallbacks2.TRIM_MEMORY_RUNNING_MODERATE))
        assertEquals(TrimAction.Caches, MemoryTrim.action(ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW))
        assertEquals(TrimAction.Caches, MemoryTrim.action(ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL))
        assertEquals(TrimAction.Caches, MemoryTrim.action(ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN))
        assertEquals(TrimAction.All, MemoryTrim.action(ComponentCallbacks2.TRIM_MEMORY_BACKGROUND))
        assertEquals(TrimAction.All, MemoryTrim.action(ComponentCallbacks2.TRIM_MEMORY_COMPLETE))
    }
}
