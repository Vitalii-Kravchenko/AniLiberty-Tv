package com.anilibertytv.shared

import com.anilibertytv.shared.api.ApiJson
import com.anilibertytv.shared.model.GenreDto
import com.anilibertytv.shared.model.MemberDto
import com.anilibertytv.shared.model.PageDto
import com.anilibertytv.shared.model.ReleaseDto
import com.anilibertytv.shared.model.ScheduleItemDto
import com.anilibertytv.shared.model.SortingDto
import com.anilibertytv.shared.model.TeamDto
import com.anilibertytv.shared.model.TeamRoleDto
import com.anilibertytv.shared.model.TeamUserDto
import com.anilibertytv.shared.model.VideoDto
import com.anilibertytv.shared.schedule.groupByDay
import com.anilibertytv.shared.team.TeamDirectory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** Разбор ответов API для каталога, расписания, жанров, видео и команды (образцы 16.12.2026). */
class Stage2ParsingTest {
    private fun read(name: String): String =
        requireNotNull(javaClass.getResource("/api/$name")) { name }.readText()

    @Test
    fun catalogPage() {
        val p = ApiJson.decodeFromString<PageDto<ReleaseDto>>(read("catalog.json"))
        assertEquals(2, p.data.size)
        assertEquals(2, p.meta.pagination.total)
        assertEquals(1, p.meta.pagination.totalPages)
        assertTrue(p.data.first().name.main.isNotEmpty())
    }

    @Test
    fun references() {
        val s = ApiJson.decodeFromString<List<SortingDto>>(read("sorting.json"))
        assertEquals(6, s.size)
        assertEquals("Самый высокий рейтинг", s.first { it.value == "RATING_DESC" }.label)
        val g = ApiJson.decodeFromString<List<GenreDto>>(read("genres.json"))
        assertEquals(23, g.first().totalReleases)
        assertNotNull(g.first().image?.best())
    }

    @Test
    fun scheduleWeekByDay() {
        val items = ApiJson.decodeFromString<List<ScheduleItemDto>>(read("schedule_week.json"))
        val days = groupByDay(items)
        assertEquals((1..7).toList(), days.keys.toList())
        assertEquals(1, days.getValue(7).size)
        assertEquals(1, days.getValue(1).size)
        assertTrue(days.getValue(2).isEmpty())
    }

    @Test
    fun videos() {
        val v = ApiJson.decodeFromString<List<VideoDto>>(read("videos.json"))
        assertEquals("ohQuEfC3yTU", v.first().videoId)
        assertTrue(v.first().views > 0)
        assertNotNull(v.first().image?.best())
    }

    @Test
    fun team() {
        val dir = TeamDirectory(
            ApiJson.decodeFromString<List<TeamDto>>(read("teams.json")),
            ApiJson.decodeFromString<List<TeamRoleDto>>(read("team_roles.json")),
            ApiJson.decodeFromString<List<TeamUserDto>>(read("team_users.json")),
        )
        assertEquals("Itashi", dir.find(" itashi ")?.nickname)
        assertEquals("II Лига", dir.find("Itashi")?.team?.title)
        assertTrue(dir.users.isNotEmpty())
        val members = ApiJson.decodeFromString<List<MemberDto>>(read("members.json"))
        val groups = TeamDirectory.groupMembers(members)
        assertEquals("Озвучка", groups.first().first)
        assertEquals("Работа со звуком", groups[1].first)
    }
}
