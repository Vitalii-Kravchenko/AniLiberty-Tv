package com.anilibertytv.box

import com.anilibertytv.box.core.tvhome.WatchNextPlan
import com.anilibertytv.box.core.tvhome.WatchNextPlan.Existing
import com.anilibertytv.shared.progress.ContinueItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** «Продолжить просмотр» на главном экране Google TV (§6.6): какие карточки нужны и разница с тем, что есть. */
class WatchNextPlanTest {
    private fun item(release: Int, ep: String, pos: Int = 300, next: Boolean = false, at: Long = 1_000L * release) = ContinueItem(
        releaseId = release, releaseAlias = "r$release", releaseName = "Релиз $release", poster = "/p$release.jpg",
        episodeId = ep, episodeNumber = "3", episodeName = null, preview = "/e$ep.jpg",
        positionSec = pos, durationSec = 1_400, isNext = next, updatedAtMs = at,
    )

    @Test fun desiredRespectsSwitchLimitAndHidden() {
        val items = (1..14).map { item(it, "e$it") }
        assertTrue(WatchNextPlan.desired(items, emptyMap(), enabled = false).isEmpty())
        assertEquals(WatchNextPlan.LIMIT, WatchNextPlan.desired(items, emptyMap(), enabled = true).size)
        // релиз 1 убрали после последнего просмотра — его нет; релиз 2 убрали раньше, потом смотрели снова — есть
        val hidden = mapOf(1 to 5_000L, 2 to 1_000L)
        val ids = WatchNextPlan.desired(listOf(item(1, "a", at = 4_000), item(2, "b", at = 3_000)), hidden, true).map { it.releaseId }
        assertEquals(listOf(2), ids)
    }

    @Test fun nextEpisodeStartsFromZero() {
        val c = WatchNextPlan.desired(listOf(item(1, "e2", pos = 1_390, next = true)), emptyMap(), true).single()
        assertEquals(0, c.positionSec)
        assertEquals(true, c.next)
        assertEquals("/ee2.jpg", c.image)
        assertEquals("r1", c.releaseKey)
    }

    @Test fun diffOnlyChanges() {
        val desired = WatchNextPlan.desired(listOf(item(1, "a"), item(2, "b", pos = 600), item(3, "c")), emptyMap(), true)
        val existing = listOf(
            Existing(10, "a", 1, 300, false, 1_000, browsable = true), // без изменений
            Existing(11, "b", 2, 300, false, 2_000, browsable = true), // досмотрели дальше
            Existing(12, "old", 4, 100, false, 500, browsable = true), // больше не нужна
        )
        val ops = WatchNextPlan.diff(existing, desired)
        assertEquals(listOf("c"), ops.insert.map { it.episodeId })
        assertEquals(listOf(11L), ops.update.map { it.first })
        assertEquals(listOf(12L), ops.delete)
        assertTrue(WatchNextPlan.diff(existing.take(1), desired.take(1)).isEmpty)
    }

    /** Серия идёт: плеер пишет место каждые 5 с, а карточка обновляется раз в минуту. */
    @Test fun cardIsNotRewrittenEveryFiveSeconds() {
        fun row(pos: Int, ep: String = "a") = WatchNextPlan.desired(listOf(item(1, ep, pos = pos, at = 100_000L * pos), item(2, "b")), emptyMap(), true)
        var shown = row(600)
        val updates = (605..1_200 step 5).count { pos -> (!WatchNextPlan.same(shown, row(pos), slackSec = 60)).also { if (it) shown = row(pos) } }
        assertEquals("за 10 минут", 10, updates)
        assertTrue("перемотали назад", !WatchNextPlan.same(row(600), row(300), 60))
        assertTrue("другая серия — сразу", !WatchNextPlan.same(row(600), row(600, ep = "c"), 60))
        assertTrue("новое аниме — сразу", !WatchNextPlan.same(row(600).take(1), row(600), 60))
        assertTrue("смотрели другое — порядок другой", !WatchNextPlan.same(row(600), row(600).reversed(), 60))
    }

    /** Карточку убрали, пока приложение было остановлено: она не возвращается, пока не посмотрят дальше. */
    @Test fun removedWhileStoppedStaysRemoved() {
        val gone = listOf(Existing(10, "a", 1, 300, false, 1_000, browsable = false), Existing(11, "b", 2, 300, false, 2_000, browsable = true))
        val items = listOf(item(1, "a", at = 1_000), item(2, "b", at = 2_000))
        val removed = WatchNextPlan.removed(gone, WatchNextPlan.desired(items, emptyMap(), true))
        assertEquals(mapOf(1 to 1_000L), removed)
        assertEquals(listOf(2), WatchNextPlan.desired(items, removed, true).map { it.releaseId })
        // посмотрели дальше — карточка снова нужна
        val later = WatchNextPlan.desired(listOf(item(1, "a", pos = 500, at = 9_000)), emptyMap(), true)
        assertTrue(WatchNextPlan.removed(gone, later).isEmpty())
    }

    @Test fun removedCardIsRecreatedNotUpdated() {
        val desired = WatchNextPlan.desired(listOf(item(1, "a", at = 9_000)), emptyMap(), true)
        val ops = WatchNextPlan.diff(listOf(Existing(10, "a", 1, 300, false, 1_000, browsable = false)), desired)
        assertEquals(listOf("a"), ops.insert.map { it.episodeId })
        assertEquals(listOf(10L), ops.delete)
        assertTrue(ops.update.isEmpty())
    }
}
