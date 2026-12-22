package com.anilibertytv.box

import com.anilibertytv.box.core.tvhome.ChannelPlan
import com.anilibertytv.box.core.tvhome.ChannelPlan.Existing
import com.anilibertytv.shared.model.EpisodeDto
import com.anilibertytv.shared.model.ImageSetDto
import com.anilibertytv.shared.model.NameDto
import com.anilibertytv.shared.model.ReleaseDto
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Канал «AniLiberty: новые серии» на главном экране телевизора (§6.6): порядок карточек и разница с тем, что есть. */
class ChannelPlanTest {
    private fun release(id: Int, ep: Double = 3.0, alias: String = "r$id") = ReleaseDto(
        id = id, alias = alias, name = NameDto("Релиз $id"), poster = ImageSetDto(src = "/p$id.jpg"),
        latestEpisode = EpisodeDto(id = "e$id", ordinal = ep),
    )

    private val describe: (ReleaseDto, Boolean) -> String = { r, mine -> (if (mine) "Новая серия · " else "") + "${r.latestEpisode?.number} эпизод" }

    @Test fun mineFirstThenSiteOrder() {
        val latest = (1..5).map { release(it) }
        val cards = ChannelPlan.cards(latest, mine = setOf(4, 2), describe)
        assertEquals(listOf(2, 4, 1, 3, 5), cards.map { it.releaseId })
        assertEquals(listOf(5, 4, 3, 2, 1), cards.map { it.weight })
        assertEquals("Новая серия · 3 эпизод", cards[0].description)
        assertEquals("3 эпизод", cards[2].description)
        assertEquals("/p2.jpg", cards[0].poster)
        assertEquals("2:3", cards[0].key)
    }

    @Test fun skipsBrokenAndRespectsLimit() {
        val latest = listOf(release(1, alias = ""), release(2), release(2)) + (3..30).map { release(it) }
        val cards = ChannelPlan.cards(latest, emptySet(), describe)
        assertEquals(ChannelPlan.LIMIT, cards.size)
        assertEquals(2, cards.first().releaseId)
        assertTrue(cards.none { it.releaseId == 1 })
        // спецвыпуск 5.5 — свой ключ: это другая серия
        assertEquals("7:5.5", ChannelPlan.cards(listOf(release(7, ep = 5.5)), emptySet(), describe).single().key)
    }

    @Test fun diffOnlyChanges() {
        val desired = ChannelPlan.cards(listOf(release(1), release(2, ep = 4.0), release(3)), mine = emptySet(), describe)
        val existing = listOf(
            Existing(10, "1:3", 3, "3 эпизод", "Релиз 1"), // без изменений
            Existing(11, "2:3", 2, "3 эпизод", "Релиз 2"), // вышла 4-я серия: старая карточка уходит
            Existing(12, "3:3", 3, "3 эпизод", "Релиз 3"), // сдвинулся вправо
            Existing(13, "1:3", 3, "3 эпизод", "Релиз 1"), // повтор
            Existing(14, "9:1", 1, "1 эпизод", "Релиз 9"), // выпал из «Новых эпизодов»
        )
        val ops = ChannelPlan.diff(existing, desired)
        assertEquals(listOf(11L, 13L, 14L), ops.delete)
        assertEquals(listOf(12L), ops.update.map { it.first })
        assertEquals(listOf("2:4"), ops.insert.map { it.key })
        assertTrue(ChannelPlan.diff(existing.take(1), desired.take(1)).isEmpty)
    }

    @Test fun descriptionChangeUpdates() {
        val card = ChannelPlan.cards(listOf(release(1)), emptySet(), { _, _ -> "3 эпизод · сегодня" }).single()
        val ops = ChannelPlan.diff(listOf(Existing(10, card.key, card.weight, "3 эпизод · вчера", card.title)), listOf(card))
        assertEquals(listOf(10L), ops.update.map { it.first })
    }

    /** Google TV не даёт свой ряд «Продолжить просмотр» сторонним приложениям: недосмотренное — первым в канале. */
    @Test fun continueGoesFirst() {
        val news = ChannelPlan.cards((1..5).map { release(it) }, emptySet(), describe)
        fun cont(id: Int, ep: String) = ChannelPlan.Card(
            releaseId = id, alias = "r$id", title = "Релиз $id", description = "Продолжить", poster = null, mine = true,
            weight = 0, episodeNumber = ep, continueEpisodeId = "x$id", link = "anilibertytv://release/r$id?episode=x$id",
        )
        val all = ChannelPlan.withContinue(listOf(cont(3, "2"), cont(9, "1"), cont(9, "2"), cont(8, "1"), cont(7, "1")), news)
        // не больше трёх, по одной на релиз; релиз 3 в новых сериях не повторяется
        assertEquals(listOf(3, 9, 8, 1, 2, 4, 5), all.map { it.releaseId })
        assertEquals((7 downTo 1).toList(), all.map { it.weight })
        assertEquals("c:x3", all[0].key)
        // ссылка поменялась (досмотрели дальше) — карточка обновляется
        val ops = ChannelPlan.diff(
            listOf(Existing(10, "c:x3", 7, "Продолжить", "Релиз 3", "anilibertytv://release/r3?episode=x3&t=5")),
            all.take(1),
        )
        assertEquals(listOf(10L), ops.update.map { it.first })
        // досмотрели ещё немного: ссылка та же, а картинка с полосой новая — карточка обновляется
        val drawn = all[0].copy(poster = "content://tvcards/new.jpg")
        fun existing(image: String) = Existing(10, "c:x3", 7, "Продолжить", "Релиз 3", drawn.link, image = image)
        assertEquals(1, ChannelPlan.diff(listOf(existing("content://tvcards/old.jpg")), listOf(drawn)).update.size)
        assertTrue(ChannelPlan.diff(listOf(existing("content://tvcards/new.jpg")), listOf(drawn)).isEmpty)
    }
}
