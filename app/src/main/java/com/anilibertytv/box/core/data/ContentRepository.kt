package com.anilibertytv.box.core.data

import com.anilibertytv.shared.api.AniLibertyApi
import com.anilibertytv.shared.model.AgeRatingDto
import com.anilibertytv.shared.model.GenreDto
import com.anilibertytv.shared.model.SortingDto
import com.anilibertytv.shared.model.ValueDto
import com.anilibertytv.shared.team.TeamDirectory
import com.anilibertytv.shared.model.TeamDto
import com.anilibertytv.shared.model.TeamRoleDto
import com.anilibertytv.shared.model.TeamUserDto
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import javax.inject.Inject
import javax.inject.Singleton

/** Справочники каталога (§4.7): сортировки, жанры, типы, сезоны, возраст, статусы и годы. */
@Serializable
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

/** Команда AniLiberty в кеше на диске: три ответа сервера, из которых собирается [TeamDirectory]. */
@Serializable
private data class TeamSnapshot(val teams: List<TeamDto>, val roles: List<TeamRoleDto>, val users: List<TeamUserDto>)

/**
 * Редко меняющиеся данные: справочники каталога, жанры и команда AniLiberty. В памяти — на 6 ч
 * (команда — на сутки, §4.14), на диске — 7 дней (§6.4). Ошибка не кешируется: следующий запрос
 * попробует снова, а без сети отдаётся сохранённое на диске, даже устаревшее.
 */
@Singleton
class ContentRepository @Inject constructor(private val api: AniLibertyApi, private val disk: DiskCache) {
    // у каждого кеша свой замок: медленная загрузка команды не задерживает каталог
    private val refsLock = Mutex()
    private val genresLock = Mutex()
    private val teamLock = Mutex()
    private var refs: Timed<CatalogRefs>? = null
    private var genres: Timed<List<GenreDto>>? = null
    private var team: Timed<TeamSnapshot>? = null

    suspend fun catalogRefs(): CatalogRefs = cached(refsLock, { refs }, { refs = it }, REFS_TTL, "refs:catalog", CatalogRefs.serializer()) {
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
    suspend fun genres(): List<GenreDto> =
        cached(genresLock, { genres }, { genres = it }, REFS_TTL, "refs:genres", ListSerializer(GenreDto.serializer())) { api.genres() }

    /** Команда AniLiberty (§4.14) — кешируется на сутки. */
    suspend fun team(): TeamDirectory {
        val snap = cached(teamLock, { team }, { team = it }, TEAM_TTL, "refs:team", TeamSnapshot.serializer()) {
            coroutineScope {
                val t = async { api.teams() }
                val r = async { api.teamRoles() }
                val u = async { api.teamUsers() }
                TeamSnapshot(t.await(), r.await(), u.await())
            }
        }
        return directory?.takeIf { it.first === snap }?.second
            ?: TeamDirectory(snap.teams, snap.roles, snap.users).also { directory = snap to it }
    }

    /**
     * Мало памяти (§14 п.3): справочники уходят из памяти, на диске они остаются. Занятый замок —
     * значит, данные как раз читаются, их не трогаем.
     */
    fun trimMemory() {
        if (refsLock.tryLock()) try { refs = null } finally { refsLock.unlock() }
        if (genresLock.tryLock()) try { genres = null } finally { genresLock.unlock() }
        if (teamLock.tryLock()) try { team = null; directory = null } finally { teamLock.unlock() }
    }

    /** Собранный [TeamDirectory] для последнего снимка: индексы строятся один раз. */
    @Volatile private var directory: Pair<TeamSnapshot, TeamDirectory>? = null

    /** Память → свежий диск → сеть; без сети — диск любой давности. */
    private suspend fun <T> cached(
        lock: Mutex,
        get: () -> Timed<T>?,
        set: (Timed<T>) -> Unit,
        ttl: Long,
        key: String,
        serializer: KSerializer<T>,
        load: suspend () -> T,
    ): T = lock.withLock {
        val now = System.currentTimeMillis()
        get()?.takeIf { now - it.at < ttl }?.value?.let { return@withLock it }
        val saved = disk.read(key, serializer)
        if (saved != null && saved.fresh(DiskCache.REFS_TTL_MS, now)) {
            set(Timed(saved.value, now))
            return@withLock saved.value
        }
        try {
            load().also {
                set(Timed(it, now))
                disk.write(key, serializer, it, now)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            saved?.value ?: throw e
        }
    }

    private class Timed<T>(val value: T, val at: Long)

    private companion object {
        const val REFS_TTL = 6 * 60 * 60 * 1000L
        const val TEAM_TTL = 24 * 60 * 60 * 1000L
    }
}
