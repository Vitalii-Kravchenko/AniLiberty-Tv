package com.anilibertytv.box

import android.content.ComponentCallbacks2
import com.anilibertytv.box.core.datastore.FrameRateMatch
import com.anilibertytv.box.core.prefetch.WarmupRules
import com.anilibertytv.box.core.util.MemoryTrim
import com.anilibertytv.box.core.util.TrimAction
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
        assertNull(FrameRateMath.best(modes, modes[0], 29.97f))
        assertNull(FrameRateMath.best(modes, modes[4], 23.976f))
        assertNull(FrameRateMath.best(modes, Mode(9, 1920, 1080, 120f), 24f))
    }

    @Test fun `из кратных берём большую частоту`() {
        val list = listOf(Mode(1, 1920, 1080, 60f), Mode(2, 1920, 1080, 25f), Mode(3, 1920, 1080, 50f))
        assertEquals(3, FrameRateMath.best(list, list[0], 25f)?.id)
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
