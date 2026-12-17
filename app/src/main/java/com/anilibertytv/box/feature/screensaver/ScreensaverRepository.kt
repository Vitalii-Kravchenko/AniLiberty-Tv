package com.anilibertytv.box.feature.screensaver

import com.anilibertytv.box.core.account.SessionRepository
import com.anilibertytv.box.core.database.ProgressRepository
import com.anilibertytv.shared.account.AccountApi
import com.anilibertytv.shared.account.CollectionType
import com.anilibertytv.shared.api.AniLibertyApi
import com.anilibertytv.shared.catalog.seasonOngoingFilter
import com.anilibertytv.shared.model.ReleaseDto
import com.anilibertytv.shared.screensaver.SaverItem
import com.anilibertytv.shared.screensaver.SaverPlan
import com.anilibertytv.shared.screensaver.SaverSource
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.LocalDate
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Что показывает заставка телевизора (макет 34). Данные — не чаще раза в час (§10.1: заставка
 * не должна будить сеть каждые 5 минут простоя), видео и «Серии заранее» не трогаем.
 */
@Singleton
class ScreensaverRepository @Inject constructor(
    private val api: AniLibertyApi,
    private val account: AccountApi,
    private val session: SessionRepository,
    private val progress: ProgressRepository,
) {
    private val lock = Mutex()
    private var cached: Cached? = null

    private class Cached(val items: List<SaverItem>, val withFrames: Boolean, val user: Boolean, val at: Long)

    suspend fun items(frames: Boolean, now: Long = System.currentTimeMillis()): List<SaverItem> = lock.withLock {
        val user = session.session.value.isUser
        cached?.let { c ->
            val fresh = now - c.at < SaverPlan.REFRESH_MS && c.user == user && c.items.isNotEmpty()
            if (fresh && (c.withFrames || !frames)) return@withLock c.items
        }
        val items = load(user, frames)
        if (items.isNotEmpty()) cached = Cached(items, frames, user, now)
        items
    }

    private suspend fun load(user: Boolean, frames: Boolean): List<SaverItem> = coroutineScope {
        val local = runCatching { progress.all() }.getOrDefault(emptyList())
        // последний эпизод по каждому аниме: «эпизод 6 из 12»
        val lastEpisode = local.groupBy { it.releaseId }.mapValues { (_, l) -> l.maxBy { it.updatedAtMs }.episodeNumber }
        val today = LocalDate.now()
        fun safe(block: suspend () -> List<ReleaseDto>) = async { runCatching { block() }.getOrDefault(emptyList()) }
        val season = safe { api.catalog(seasonOngoingFilter(today.year, today.monthValue), page = 1, limit = 12).data }
        val groups = if (user) {
            val watching = safe { account.collection(CollectionType.Watching, page = 1, limit = 12).data }
            val favorites = safe { account.favorites(page = 1, limit = 12).data }
            val planned = safe { account.collection(CollectionType.Planned, page = 1, limit = 8).data }
            listOf(
                SaverSource.Watching to watching.await(), SaverSource.Favorite to favorites.await(),
                SaverSource.Planned to planned.await(), SaverSource.Season to season.await(),
            )
        } else {
            val fresh = safe { api.latestReleases(12) }
            listOf(SaverSource.Season to season.await(), SaverSource.Fresh to fresh.await())
        }
        var items = SaverPlan.mix(groups, lastEpisode)
        if (items.isEmpty()) {
            // без сети: то, что смотрели на этом устройстве (постеры — из кэша Coil)
            items = local.sortedByDescending { it.updatedAtMs }.distinctBy { it.releaseId }.take(SaverPlan.MAX_ITEMS).map {
                SaverItem(it.releaseId, it.releaseAlias, it.releaseName, poster = it.poster, posterSmall = it.poster, source = SaverSource.Local, episode = it.episodeNumber)
            }
        }
        if (!frames || items.isEmpty()) return@coroutineScope items
        // «Кадры без спойлеров»: эпизоды одним запросом, кадры — только 1-я и просмотренные серии
        val watched = local.filter { it.watched }.map { it.episodeId }.toSet()
        val ids = items.take(FRAME_RELEASES).map { it.releaseId }
        val episodes = runCatching { api.releasesByIds(ids, withEpisodes = true) }.getOrDefault(emptyList()).associate { it.id to it.episodes }
        items.map { it.copy(frames = SaverPlan.safeFrames(episodes[it.releaseId].orEmpty(), watched)) }
    }

    private companion object {
        /** Эпизоды тяжёлые: берём кадры только для первых аниме списка. */
        const val FRAME_RELEASES = 12
    }
}
