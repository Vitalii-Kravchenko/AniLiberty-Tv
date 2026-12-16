package com.anilibertytv.box.core.data

import com.anilibertytv.shared.api.AniLibertyApi
import com.anilibertytv.shared.model.AgeRatingDto
import com.anilibertytv.shared.model.GenreDto
import com.anilibertytv.shared.model.SortingDto
import com.anilibertytv.shared.model.ValueDto
import com.anilibertytv.shared.team.TeamDirectory
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import javax.inject.Inject
import javax.inject.Singleton

/** Справочники каталога (§4.7): сортировки, жанры, типы, сезоны, возраст, статусы и годы. */
data class CatalogRefs(
    val sorting: List<SortingDto>,
    val genres: List<GenreDto>,
    val types: List<ValueDto>,
    val seasons: List<ValueDto>,
    val ageRatings: List<AgeRatingDto>,
    val publishStatuses: List<ValueDto>,
    val productionStatuses: List<ValueDto>,
    val years: List<Int>,
)

/**
 * Редко меняющиеся данные этапа 2 в памяти: справочники каталога, жанры и команда AniLiberty
 * (команда — на сутки, §4.14). Ошибка не кешируется: следующий запрос попробует снова.
 */
@Singleton
class ContentRepository @Inject constructor(private val api: AniLibertyApi) {
    // у каждого кеша свой замок: медленная загрузка команды не задерживает каталог
    private val refsLock = Mutex()
    private val genresLock = Mutex()
    private val teamLock = Mutex()
    private var refs: Timed<CatalogRefs>? = null
    private var genres: Timed<List<GenreDto>>? = null
    private var team: Timed<TeamDirectory>? = null

    suspend fun catalogRefs(): CatalogRefs = cached(refsLock, { refs }, { refs = it }, REFS_TTL) {
        coroutineScope {
            val sorting = async { api.catalogSorting() }
            val genres = async { api.catalogGenres() }
            val types = async { api.catalogTypes() }
            val seasons = async { api.catalogSeasons() }
            val ages = async { api.catalogAgeRatings() }
            val publish = async { api.catalogPublishStatuses() }
            val production = async { api.catalogProductionStatuses() }
            val years = async { api.catalogYears() }
            CatalogRefs(
                sorting.await(), genres.await(), types.await(), seasons.await(), ages.await(),
                publish.await(), production.await(), years.await().sorted(),
            )
        }
    }

    /** Жанры с картинками и числом релизов — экран «Жанры» (§4.11). */
    suspend fun genres(): List<GenreDto> = cached(genresLock, { genres }, { genres = it }, REFS_TTL) { api.genres() }

    /** Команда AniLiberty (§4.14) — кешируется на сутки. */
    suspend fun team(): TeamDirectory = cached(teamLock, { team }, { team = it }, TEAM_TTL) {
        coroutineScope {
            val t = async { api.teams() }
            val r = async { api.teamRoles() }
            val u = async { api.teamUsers() }
            TeamDirectory(t.await(), r.await(), u.await())
        }
    }

    private suspend fun <T> cached(lock: Mutex, get: () -> Timed<T>?, set: (Timed<T>) -> Unit, ttl: Long, load: suspend () -> T): T =
        lock.withLock {
            val now = System.currentTimeMillis()
            get()?.takeIf { now - it.at < ttl }?.value ?: load().also { set(Timed(it, now)) }
        }

    private class Timed<T>(val value: T, val at: Long)

    private companion object {
        const val REFS_TTL = 6 * 60 * 60 * 1000L
        const val TEAM_TTL = 24 * 60 * 60 * 1000L
    }
}
