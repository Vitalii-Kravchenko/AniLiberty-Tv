package com.anilibertytv.shared.catalog

import com.anilibertytv.shared.model.FranchiseDto

/**
 * Франшиза, в которой счётчики сходятся с частями. Сайт считает их отдельно и иногда отстаёт: у «Семьи
 * шпиона» пять частей, а в ответе «2023, 1 релиз, 1 эпизод». Тогда годы и эпизоды берём из самих частей;
 * чего по ним не узнать (длительность, эпизоды без числа), не пишем. Повтор части убираем: у карточек
 * одного ряда не бывает одинаковых id.
 */
fun FranchiseDto.tidy(): FranchiseDto {
    val parts = releases.distinctBy { it.release?.id ?: it.releaseId }
    val known = parts.mapNotNull { it.release }
    val f = if (parts.size == releases.size) this else copy(releases = parts)
    // частей нет или пришли без самих аниме — сверять не с чем
    if (known.isEmpty() || known.size < parts.size || parts.size == totalReleases) return f
    val years = known.mapNotNull { it.year }
    val episodes = known.map { it.episodesTotal?.takeIf { n -> n > 0 } }
    return f.copy(
        firstYear = years.minOrNull() ?: firstYear,
        lastYear = years.maxOrNull() ?: lastYear,
        totalReleases = parts.size,
        totalEpisodes = if (null in episodes) null else episodes.sumOf { it ?: 0 },
        totalDuration = null,
    )
}
