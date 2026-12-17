package com.anilibertytv.shared.player

import com.anilibertytv.shared.model.EpisodeDto
import com.anilibertytv.shared.model.SkipRangeDto
import com.anilibertytv.shared.player.PlaybackRules.Segment
import com.anilibertytv.shared.player.PlaybackRules.Start
import com.anilibertytv.shared.progress.ContinueWatching
import com.anilibertytv.shared.progress.LocalTimecode
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PlaybackRulesTest {
    private val op = SkipRangeDto(138, 225)
    private val ed = SkipRangeDto(1330, 1420)

    @Test
    fun startDecision() {
        assertEquals(Start.FromBeginning, PlaybackRules.start(null, 1420))
        assertEquals(Start.FromBeginning, PlaybackRules.start(30, 1420))
        assertEquals(Start.Ask(751), PlaybackRules.start(751, 1420))
        // 95% и больше — досмотрено, начинаем сначала без вопроса
        assertEquals(Start.FromBeginning, PlaybackRules.start(1349, 1420))
        assertEquals(Start.FromBeginning, PlaybackRules.start(500, 1420, watched = true))
    }

    @Test
    fun segments() {
        assertEquals(Segment.Opening, PlaybackRules.segmentAt(138.0, op, ed))
        assertNull(PlaybackRules.segmentAt(225.0, op, ed))
        assertEquals(Segment.Ending, PlaybackRules.segmentAt(1400.5, op, ed))
        assertNull(PlaybackRules.segmentAt(150.0, SkipRangeDto(null, null), null))
        assertEquals(225, PlaybackRules.skipTarget(Segment.Opening, op, ed))
    }

    @Test
    fun nextCard() {
        assertEquals(1330, PlaybackRules.nextCardFrom(1420, ed))
        assertEquals(1400, PlaybackRules.nextCardFrom(1420, SkipRangeDto(null, null)))
    }

    @Test
    fun episodeOrder() {
        val eps = listOf(ep("c", 3.0, 3), ep("a", 1.0, 1), ep("b", 2.0, 2))
        assertEquals("b", PlaybackRules.next(eps, "a")?.id)
        assertNull(PlaybackRules.next(eps, "c"))
        assertEquals("b", PlaybackRules.previous(eps, "c")?.id)
        assertNull(PlaybackRules.previous(eps, "a"))
    }

    @Test
    fun seekAcceleration() {
        assertEquals(10, PlaybackRules.seekStepSec(0))
        assertEquals(30, PlaybackRules.seekStepSec(6))
        assertEquals(60, PlaybackRules.seekStepSec(20))
        // «Шаг перемотки» из настроек: при удержании шаг не меньше выбранного
        assertEquals(5, PlaybackRules.seekStepSec(0, 5))
        assertEquals(30, PlaybackRules.seekStepSec(6, 5))
        assertEquals(30, PlaybackRules.seekStepSec(0, 30))
        assertEquals(30, PlaybackRules.seekStepSec(6, 30))
        assertEquals(60, PlaybackRules.seekStepSec(20, 30))
    }

    @Test
    fun clock() {
        assertEquals("1:18", PlaybackRules.clock(78))
        assertEquals("25:42", PlaybackRules.clock(1542))
        assertEquals("1:02:15", PlaybackRules.clock(3735))
    }

    @Test
    fun qualityPick() {
        val e = EpisodeDto(id = "x", hls480 = "a", hls720 = "b")
        assertEquals(listOf(Quality.P720, Quality.P480), Quality.available(e))
        assertEquals(Quality.P720, Quality.pick(e, Quality.P1080))
        assertEquals(Quality.P480, Quality.pick(e, Quality.P480))
        assertEquals(Quality.P720, Quality.pick(EpisodeDto(id = "y", hls720 = "b"), Quality.P480))
    }

    @Test
    fun continueWatching() {
        val list = listOf(
            tc("r1e1", 1, pos = 1400, upd = 1, next = "r1e2"),
            tc("r1e2", 1, pos = 300, upd = 5),
            tc("r2e5", 2, pos = 1419, upd = 10, next = "r2e6"),
            tc("r3e9", 3, pos = 1419, upd = 20, next = null),
        )
        val items = ContinueWatching.build(list)
        // r3 досмотрен и следующего нет — его в ряду нет; r2 — следующий эпизод с нуля
        assertEquals(listOf(2, 1), items.map { it.releaseId })
        assertTrue(items[0].isNext)
        assertEquals("r2e6", items[0].episodeId)
        assertEquals("r1e2", items[1].episodeId)
        assertEquals(300, items[1].positionSec)
    }

    private fun ep(id: String, ord: Double, sort: Int) = EpisodeDto(id = id, ordinal = ord, sortOrder = sort)

    private fun tc(id: String, rel: Int, pos: Int, upd: Long, next: String? = null) = LocalTimecode(
        episodeId = id, releaseId = rel, releaseAlias = "a$rel", releaseName = "R$rel", poster = null,
        episodeNumber = "1", episodeName = null, preview = null, positionSec = pos, durationSec = 1420,
        watched = false, updatedAtMs = upd, nextEpisodeId = next, nextEpisodeNumber = next?.let { "2" },
    )
}
