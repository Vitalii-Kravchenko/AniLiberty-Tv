package com.anilibertytv.shared.catalog

import com.anilibertytv.shared.api.AniLibertyApi
import com.anilibertytv.shared.model.ReleaseDto
import kotlin.coroutines.cancellation.CancellationException

import kotlinx.serialization.Serializable

/**
 * Фильтры каталога (§4.7) — те же, что на сайте: сортировка, жанры, тип, годы, сезон, возраст,
 * статус выхода и статус озвучки. Пустое множество — фильтр не задан.
 *
 * Жанры API объединяет через «И»: релиз должен иметь все выбранные жанры, как на сайте.
 */
@Serializable
data class CatalogFilter(
    val sorting: String = DEFAULT_SORTING,
    val genres: Set<Int> = emptySet(),
    val types: Set<String> = emptySet(),
    val seasons: Set<String> = emptySet(),
    val yearFrom: Int? = null,
    val yearTo: Int? = null,
    val ageRatings: Set<String> = emptySet(),
    val publishStatuses: Set<String> = emptySet(),
    val productionStatuses: Set<String> = emptySet(),
) {
    /** Сколько фильтров выбрано, не считая сортировки (счётчик «Сбросить»). */
    val activeCount: Int
        get() = genres.size + types.size + seasons.size + ageRatings.size +
            publishStatuses.size + productionStatuses.size + (if (yearFrom != null || yearTo != null) 1 else 0)

    val isDefault: Boolean get() = this == CatalogFilter()

    /** Параметры запроса `GET /anime/catalog/releases`: `f[genres]=8,15`, `f[years][from_year]=2020`… */
    fun queryParams(): List<Pair<String, String>> = buildList {
        add("f[sorting]" to sorting)
        if (genres.isNotEmpty()) add("f[genres]" to genres.sorted().joinToString(","))
        if (types.isNotEmpty()) add("f[types]" to types.sorted().joinToString(","))
        if (seasons.isNotEmpty()) add("f[seasons]" to seasons.sorted().joinToString(","))
        // год «от» без «до» (и наоборот) API понимает как открытый интервал; меняем местами, если перепутаны
        val (from, to) = if (yearFrom != null && yearTo != null && yearFrom > yearTo) yearTo to yearFrom else yearFrom to yearTo
        if (from != null) add("f[years][from_year]" to from.toString())
        if (to != null) add("f[years][to_year]" to to.toString())
        if (ageRatings.isNotEmpty()) add("f[age_ratings]" to ageRatings.sorted().joinToString(","))
        if (publishStatuses.isNotEmpty()) add("f[publish_statuses]" to publishStatuses.sorted().joinToString(","))
        if (productionStatuses.isNotEmpty()) add("f[production_statuses]" to productionStatuses.sorted().joinToString(","))
    }

    companion object {
        /** Сортировка по умолчанию, как на сайте: «Обновлены недавно». */
        const val DEFAULT_SORTING = "FRESH_AT_DESC"

        /** Поля, которые сетке каталога не нужны: ответ в несколько раз меньше (§4.7). */
        const val GRID_EXCLUDE = "description,episodes,torrents,members"
    }
}

/** Сезон аниме: зима — январь–март, весна — апрель–июнь, лето — июль–сентябрь, осень — октябрь–декабрь. */
enum class AnimeSeason(val value: String) {
    Winter("winter"), Spring("spring"), Summer("summer"), Autumn("autumn");

    companion object {
        fun ofMonth(month: Int): AnimeSeason = when (month) {
            in 1..3 -> Winter
            in 4..6 -> Spring
            in 7..9 -> Summer
            else -> Autumn
        }
    }
}

/** Ряд «Аниме сезона» на главной (§4.3, §13 №2): онгоинги текущего сезона по рейтингу. */
fun seasonOngoingFilter(year: Int, month: Int): CatalogFilter = CatalogFilter(
    sorting = "RATING_DESC",
    seasons = setOf(AnimeSeason.ofMonth(month).value),
    yearFrom = year,
    yearTo = year,
    publishStatuses = setOf("IS_ONGOING"),
)

/**
 * Аниме текущего сезона. В первые дни сезона (1 января, 1 апреля…) в нём одна-две серии, а прошлый
 * ещё выходит: ряд на главной сжимался до одного постера. Пока новых меньше [SEASON_MIN], показываем
 * прошлый сезон.
 */
suspend fun AniLibertyApi.seasonOngoing(year: Int, month: Int, limit: Int): List<ReleaseDto> {
    val now = catalog(seasonOngoingFilter(year, month), page = 1, limit = limit).data
    if (now.size >= SEASON_MIN) return now
    val before = seasonOngoingFilter(if (month <= 3) year - 1 else year, (month + 8) % 12 + 1)
    // прошлый не ответил — показываем то, что есть
    val last = try { catalog(before, page = 1, limit = limit).data } catch (e: CancellationException) { throw e } catch (_: Exception) { emptyList() }
    return if (last.size > now.size) last else now
}

private const val SEASON_MIN = 6
