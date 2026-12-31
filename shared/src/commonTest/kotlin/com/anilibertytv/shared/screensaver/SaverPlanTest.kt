package com.anilibertytv.shared.screensaver

import com.anilibertytv.shared.model.EpisodeDto
import com.anilibertytv.shared.model.ImageSetDto
import com.anilibertytv.shared.model.NameDto
import com.anilibertytv.shared.model.ReleaseDto
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SaverPlanTest {
    private fun r(id: Int, poster: Boolean = true, blocked: Boolean = false) = ReleaseDto(
        id = id, alias = "a$id", name = NameDto("Аниме $id"),
        poster = if (poster) ImageSetDto(src = "/storage/$id.jpg") else null,
        isBlockedByCopyrights = blocked,
    )

    private fun ep(id: String, ordinal: Double) = EpisodeDto(id = id, ordinal = ordinal, preview = ImageSetDto(src = "/storage/$id.jpg"))

    @Test fun mixKeepsGroupOrderAndDropsRepeats() {
        val items = SaverPlan.mix(
            listOf(
                SaverSource.Watching to listOf(r(1), r(2)),
                SaverSource.Favorite to listOf(r(2), r(3)),
                SaverSource.Season to listOf(r(4, poster = false), r(5, blocked = true), r(6)),
            ),
            episodes = mapOf(1 to "6"),
        )
        assertEquals(listOf(1, 2, 3, 6), items.map { it.releaseId })
        assertEquals(listOf(SaverSource.Watching, SaverSource.Watching, SaverSource.Favorite, SaverSource.Season), items.map { it.source })
        assertEquals("6", items.first().episode)
        assertEquals("https://cdn.anilibria.top/storage/1.jpg", items.first().poster)
    }

    /** Без сети: только аниме с постером в кеше, без повторов, первый список главнее. */
    @Test fun offlineKeepsOnlyCachedPosters() {
        val saved = SaverPlan.mix(listOf(SaverSource.Season to listOf(r(1), r(2), r(3))))
            .map { it.copy(frames = listOf(SaverFrame("f${it.releaseId}", "1"))) }
        val home = SaverPlan.mix(listOf(SaverSource.Fresh to listOf(r(2), r(4), r(5))))
        val cached = listOf(2, 3, 4).map { "https://cdn.anilibria.top/storage/$it.jpg" } + "f3"
        val items = SaverPlan.offline(listOf(saved, home)) { it in cached }
        assertEquals(listOf(2, 3, 4), items.map { it.releaseId })
        assertEquals(listOf(SaverSource.Season, SaverSource.Season, SaverSource.Fresh), items.map { it.source })
        // кадр, которого нет в кеше, тоже не показываем
        assertEquals(listOf(0, 1, 0), items.map { it.frames.size })
        assertTrue(SaverPlan.offline(listOf(saved, home)) { false }.isEmpty())
    }

    @Test fun mixStopsAtMax() {
        val items = SaverPlan.mix(listOf(SaverSource.Season to (1..90).map { r(it) }))
        assertEquals(SaverPlan.WALL_ITEMS, items.size)
    }

    /** «Стена»: части одного аниме бывают с одним и тем же постером — остаётся первая. */
    @Test fun differentForWall() {
        fun i(id: Int, title: String, poster: String = "p$id") = SaverItem(id, "a$id", title, poster = poster)
        val out = SaverPlan.different(listOf(
            i(1, "История о перекуре за супермаркетом"), i(2, "История о перекуре за супермаркетом. Мини-сериал"),
            i(3, "Аниме 1"), i(4, "Аниме 10"), i(5, "Другое", poster = "p3"), i(6, "Звучи, эуфониум! Будни"), i(7, "звучи, эуфониум!"), i(1, "Ещё раз"),
        ))
        assertEquals(listOf(1, 3, 4, 6), out.map { it.releaseId })
    }

    @Test fun framesOnlyFirstAndWatched() {
        val eps = listOf(ep("e3", 3.0), ep("e1", 1.0), ep("e2", 2.0), ep("e4", 4.0))
        // смотрели 2-ю целиком, 3-ю — наполовину: кадр 3-й может быть спойлером
        val frames = SaverPlan.safeFrames(eps, watched = setOf("e2"))
        assertEquals(listOf("1", "2"), frames.map { it.episode })
        assertTrue(frames.all { it.url.startsWith("https://cdn.anilibria.top/storage/") })
        // ничего не смотрели — только 1-я
        assertEquals(listOf("1"), SaverPlan.safeFrames(eps, emptySet()).map { it.episode })
        // у серии нет кадра — её нет и в заставке
        assertEquals(emptyList(), SaverPlan.safeFrames(listOf(EpisodeDto("x", ordinal = 1.0)), emptySet()))
    }

    @Test fun oledShiftRange() {
        val rnd = Random(7)
        repeat(200) {
            val (x, y) = SaverPlan.oledShift(rnd)
            assertTrue(kotlin.math.abs(x) in 8..24 && kotlin.math.abs(y) in 8..24)
        }
    }
}
