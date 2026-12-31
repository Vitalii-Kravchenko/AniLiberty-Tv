package com.anilibertytv.box.feature.screensaver

import android.content.Context
import coil3.imageLoader
import com.anilibertytv.box.core.account.SessionRepository
import com.anilibertytv.box.core.data.DiskCache
import com.anilibertytv.box.core.database.ProgressRepository
import com.anilibertytv.box.core.datastore.ScreensaverStyle
import com.anilibertytv.box.core.util.isOnline
import com.anilibertytv.box.feature.home.HomeSnapshot
import com.anilibertytv.box.feature.home.HomeViewModel
import com.anilibertytv.shared.account.AccountApi
import com.anilibertytv.shared.account.CollectionType
import com.anilibertytv.shared.api.AniLibertyApi
import com.anilibertytv.shared.catalog.CatalogFilter
import com.anilibertytv.shared.catalog.seasonOngoing
import com.anilibertytv.shared.image.ImageUrlResolver
import com.anilibertytv.shared.model.ReleaseDto
import com.anilibertytv.shared.screensaver.SaverItem
import com.anilibertytv.shared.screensaver.SaverPlan
import com.anilibertytv.shared.screensaver.SaverSource
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.builtins.ListSerializer
import java.time.LocalDate
import javax.inject.Inject
import javax.inject.Singleton

/** Нужны ли стилю кадры серий: за ними идёт отдельный запрос. */
val ScreensaverStyle.needsFrames: Boolean get() = this == ScreensaverStyle.Frames || this == ScreensaverStyle.Rotate

/**
 * Что показывает заставка телевизора (макет 34). Данные — не чаще раза в час (§10.1: заставка
 * не должна будить сеть каждые 5 минут простоя), видео и «Серии заранее» не трогаем.
 *
 * Без сети — сохранённая прошлая заставка, аниме с главной и просмотренное на этом устройстве, но
 * только те, чей постер уже есть в кеше картинок (жалоба с приставки: Wi-Fi выключен — и вместо
 * постера чёрный экран).
 */
@Singleton
class ScreensaverRepository @Inject constructor(
    private val api: AniLibertyApi,
    private val account: AccountApi,
    private val session: SessionRepository,
    private val progress: ProgressRepository,
    private val disk: DiskCache,
    @ApplicationContext private val context: Context,
) {
    private val lock = Mutex()
    private var cached: Cached? = null

    private class Cached(val items: List<SaverItem>, val withFrames: Boolean, val viewer: Int, val at: Long)

    suspend fun items(frames: Boolean, now: Long = System.currentTimeMillis()): List<SaverItem> = lock.withLock {
        // системная заставка поднимает приложение с нуля: аккаунт ещё читается с диска
        val user = session.known().isUser
        // сети нет — и список в памяти не годится: его постеры могли не успеть загрузиться
        if (!isOnline(context)) return@withLock offline(user)
        // чей список: раньше различали только «вошёл или гость», и другой аккаунт видел «Моё» прежнего
        val viewer = progress.viewer()
        cached?.let { c ->
            val fresh = now - c.at < SaverPlan.REFRESH_MS && c.viewer == viewer && c.items.isNotEmpty()
            if (fresh && (c.withFrames || !frames)) return@withLock c.items
        }
        val items = load(user, frames)
        if (items.isEmpty()) return@withLock offline(user)
        cached = Cached(items, frames, viewer, now)
        disk.write(savedKey(user), Saved, items)
        items
    }

    /** Сети нет или сервер не отвечает: показываем то, что уже есть на устройстве. */
    private suspend fun offline(user: Boolean): List<SaverItem> = withContext(Dispatchers.IO) {
        val home = disk.read(HomeViewModel.HOME_KEY, HomeSnapshot.serializer())?.value ?: HomeSnapshot()
        val fromHome = SaverPlan.mix(
            listOf(
                SaverSource.Season to home.season,
                SaverSource.Fresh to home.latest + home.today.map { it.release } + home.recommended,
            ),
            max = Int.MAX_VALUE,
        )
        val watched = runCatching { progress.all() }.getOrDefault(emptyList()).sortedByDescending { it.updatedAtMs }.map {
            SaverItem(it.releaseId, it.releaseAlias, it.releaseName, poster = ImageUrlResolver.resolve(it.poster), source = SaverSource.Local, episode = it.episodeNumber)
        }
        val images = context.imageLoader.diskCache
        SaverPlan.offline(listOfNotNull(disk.read(savedKey(user), Saved)?.value, fromHome, watched)) { url ->
            runCatching { images?.openSnapshot(url)?.use { true } }.getOrNull() ?: false
        }
    }

    /** С аккаунтом в списке «Моё», поэтому он стирается при выходе вместе с остальным [DiskCache.MY_PREFIX]. */
    private fun savedKey(user: Boolean) = if (user) DiskCache.MY_PREFIX + "saver" else "saver"

    private suspend fun load(user: Boolean, frames: Boolean): List<SaverItem> = coroutineScope {
        val local = runCatching { progress.all() }.getOrDefault(emptyList())
        // последний эпизод по каждому аниме: «эпизод 6 из 12»
        val lastEpisode = local.groupBy { it.releaseId }.mapValues { (_, l) -> l.maxBy { it.updatedAtMs }.episodeNumber }
        val today = LocalDate.now()
        fun safe(block: suspend () -> List<ReleaseDto>) = async { runCatching { block() }.getOrDefault(emptyList()) }
        val season = safe { api.seasonOngoing(today.year, today.monthValue, limit = 12) }
        // новые релизы — последними: с ними аниме хватает на «Стену» без повторов
        val fresh = safe { api.catalog(CatalogFilter(), page = 1, limit = FRESH).data.ifEmpty { api.latestReleases(12) } }
        val groups = if (user) {
            val watching = safe { account.collection(CollectionType.Watching, page = 1, limit = 12).data }
            val favorites = safe { account.favorites(page = 1, limit = 12).data }
            val planned = safe { account.collection(CollectionType.Planned, page = 1, limit = 8).data }
            listOf(
                SaverSource.Watching to watching.await(), SaverSource.Favorite to favorites.await(),
                SaverSource.Planned to planned.await(), SaverSource.Season to season.await(), SaverSource.Fresh to fresh.await(),
            )
        } else {
            listOf(SaverSource.Season to season.await(), SaverSource.Fresh to fresh.await())
        }
        val items = SaverPlan.mix(groups, lastEpisode)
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
        /** Больше за раз сервер не отдаёт. */
        const val FRESH = 50
        val Saved = ListSerializer(SaverItem.serializer())
    }
}
