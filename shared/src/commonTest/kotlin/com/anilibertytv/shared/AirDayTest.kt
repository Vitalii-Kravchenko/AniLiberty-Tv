package com.anilibertytv.shared

import com.anilibertytv.shared.model.EpisodeDto
import com.anilibertytv.shared.model.PublishDayDto
import com.anilibertytv.shared.model.ReleaseDto
import com.anilibertytv.shared.model.ValueDto
import com.anilibertytv.shared.schedule.airDay
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class AirDayTest {
    private val r = ReleaseDto(id = 1, publishDay = PublishDayDto(3), isOngoing = true, isInProduction = true, episodesTotal = 12)
    private fun eps(n: Int) = List(n) { EpisodeDto(id = "e$it", ordinal = it + 1.0) }

    @Test fun whileEpisodesAreComing() {
        assertEquals(3, r.airDay)
        assertEquals(3, r.copy(episodes = eps(11)).airDay)
        assertEquals(3, r.copy(latestEpisode = eps(11).last()).airDay)
        // аниме вышло целиком, а озвучка ещё идёт
        assertEquals(3, r.copy(isOngoing = false, episodes = eps(7)).airDay)
        assertEquals(3, r.copy(episodesTotal = null, episodes = eps(7)).airDay)
        // нумерация продолжает прошлый сезон: 14-я серия, а в этом сезоне их 12
        assertEquals(3, r.copy(latestEpisode = eps(14).last()).airDay)
    }

    @Test fun notWhenFinished() {
        assertNull(r.copy(isOngoing = false, isInProduction = false).airDay)
        assertNull(r.copy(episodes = eps(12)).airDay)
        assertNull(r.copy(latestEpisode = eps(12).last()).airDay)
        assertNull(r.copy(type = ValueDto("MOVIE", "Фильм")).airDay)
        assertNull(r.copy(publishDay = null).airDay)
        assertNull(r.copy(publishDay = PublishDayDto(0)).airDay)
    }
}
