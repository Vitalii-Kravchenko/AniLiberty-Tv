package com.anilibertytv.shared.api

import com.anilibertytv.shared.model.EpisodeDto
import com.anilibertytv.shared.model.FranchiseDto
import com.anilibertytv.shared.model.GenreDto
import com.anilibertytv.shared.model.PageDto
import com.anilibertytv.shared.model.ReleaseDto
import com.anilibertytv.shared.model.ScheduleItemDto
import com.anilibertytv.shared.model.ScheduleNowDto
import com.anilibertytv.shared.model.TeamDto
import com.anilibertytv.shared.model.TeamUserDto
import com.anilibertytv.shared.model.VideoDto

/**
 * Ответ сервера без повторов. Карточки рядов и сеток различаются по id, и две одинаковые закрывают
 * приложение, а сохранённый ответ — и при каждом следующем запуске.
 */
internal fun unique(answer: Any?): Any? = when (answer) {
    is List<*> -> answer.distinctOrSame(::idOf)
    is PageDto<*> -> answer.data.distinctOrSame(::idOf).let { if (it === answer.data) answer else PageDto(it, answer.meta) }
    is ScheduleNowDto -> answer.copy(
        today = answer.today.distinctOrSame(::idOf), tomorrow = answer.tomorrow.distinctOrSame(::idOf), yesterday = answer.yesterday.distinctOrSame(::idOf),
    )
    is ReleaseDto -> answer.episodes.distinctOrSame { it.id }.let { if (it === answer.episodes) answer else answer.copy(episodes = it) }
    else -> answer
}

private fun idOf(x: Any?): Any? = when (x) {
    is ReleaseDto -> x.id
    is ScheduleItemDto -> x.release.id
    is EpisodeDto -> x.id
    is GenreDto -> x.id
    is FranchiseDto -> x.id
    is VideoDto -> x.id
    is TeamDto -> x.id
    is TeamUserDto -> x.id
    else -> x
}

private inline fun <T> List<T>.distinctOrSame(key: (T) -> Any?): List<T> = distinctBy(key).let { if (it.size == size) this else it }
