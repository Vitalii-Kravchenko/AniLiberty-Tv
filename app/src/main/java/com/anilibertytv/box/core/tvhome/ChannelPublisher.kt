package com.anilibertytv.box.core.tvhome

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.util.Log
import androidx.core.content.ContextCompat
import androidx.core.graphics.drawable.toBitmap
import androidx.core.net.toUri
import androidx.tvprovider.media.tv.PreviewChannel
import androidx.tvprovider.media.tv.PreviewChannelHelper
import androidx.tvprovider.media.tv.PreviewProgram
import androidx.tvprovider.media.tv.TvContractCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.anilibertytv.box.BuildConfig
import com.anilibertytv.box.MainActivity
import com.anilibertytv.box.R
import com.anilibertytv.box.core.account.LibraryRepository
import com.anilibertytv.box.core.account.Session
import com.anilibertytv.box.core.account.SessionRepository
import com.anilibertytv.box.core.database.ProgressRepository
import com.anilibertytv.box.core.datastore.UiPrefs
import com.anilibertytv.box.core.util.Format
import com.anilibertytv.box.feature.my.MyViewModel.Companion.hasNewEpisode
import com.anilibertytv.shared.account.CollectionType
import com.anilibertytv.shared.api.AniLibertyApi
import com.anilibertytv.shared.image.ImageUrlResolver
import com.anilibertytv.shared.model.ReleaseDto
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Канал «AniLiberty: новые серии» на главном экране Android TV (§6.6): ряд постеров из «Новых
 * эпизодов» сайта, с аккаунтом первыми идут новые серии из избранного и «Смотрю». OK на постере
 * открывает страницу релиза. Ряд рисует система; Google TV показывает такие каналы не везде.
 *
 * Обновление — в WorkManager раз в 3 часа при сети, при запуске, входе и выходе из аккаунта и по
 * просьбе системы (`INITIALIZE_PROGRAMS`). Пишем в TvProvider только разницу ([ChannelPlan.diff]).
 * Переключатель выключили — канал удаляется целиком.
 */
@Singleton
class ChannelPublisher @Inject constructor(
    @ApplicationContext private val context: Context,
    private val api: AniLibertyApi,
    private val session: SessionRepository,
    private val library: LibraryRepository,
    private val progress: ProgressRepository,
    private val prefs: UiPrefs,
    private val art: ContinueArt,
    watchNext: WatchNextPublisher,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /** Есть ли на устройстве TvProvider: тот же признак, что у «Продолжить просмотр». */
    val supported: Boolean = watchNext.supported

    /** Запуск приложения: фоновое обновление и пересборка при смене аккаунта или переключателя. */
    fun start() {
        if (!supported) return
        ChannelWorker.schedulePeriodic(context)
        scope.launch {
            combine(prefs.tvChannel, session.session.map { it.isUser }) { on, user -> on to user }
                .distinctUntilChanged()
                .collect { ChannelWorker.runNow(context) }
        }
        // недосмотренное в начале канала: пересобираем, когда меняется первая тройка, с точностью до минуты.
        // Пока серия идёт — раз в 10 минут: пересборка — это запрос к сайту и картинка с полосой
        scope.launch {
            @OptIn(FlowPreview::class)
            combine(progress.continueWatching, prefs.watchNext, prefs.watchNextHidden, progress.watching) { items, on, hidden, watching ->
                WatchNextPlan.Row(WatchNextPlan.desired(items, hidden, on).take(ChannelPlan.CONTINUE_LIMIT), watching)
            }
                .distinctUntilChanged { old, new -> WatchNextPlan.same(old.cards, new.cards, slackSec = if (new.watching) 10 * 60 else 60) }
                .drop(1)
                .debounce(5_000)
                .collect { ChannelWorker.runNow(context) }
        }
                // ♥ и «Смотрю» загрузились или изменились — новые серии из них переезжают в начало ряда
        scope.launch {
            combine(library.favorites, library.collections) { f, c -> f to c }.distinctUntilChanged().drop(1)
                .collect { ChannelWorker.runNow(context) }
        }
    }

    /**
     * Привести канал к нужному виду. false — данные не загрузились, WorkManager повторит позже;
     * канал при этом не трогаем: пусть лучше висят вчерашние серии, чем пустой ряд.
     */
    suspend fun sync(): Boolean = withContext(Dispatchers.IO) { if (supported) syncing.withLock { syncNow() } else true }

    /**
     * По одному обновлению за раз. Фоновое (раз в 3 ч) и «сейчас» — разные задачи WorkManager, и при
     * первом запуске они идут одновременно: обе не находили канала, и каждая создавала свой.
     */
    private val syncing = Mutex()

    private suspend fun syncNow(): Boolean {
        val helper = PreviewChannelHelper(context)
        val channels = runCatching { ourChannels(helper) }.getOrDefault(emptyList())
        val existing = channels.firstOrNull()
        // второй такой же канал остался от прошлых версий
        channels.drop(1).forEach { ch -> runCatching { helper.deletePreviewChannel(ch.id) } }
        if (!prefs.tvChannel.first()) {
            existing?.let { ch -> runCatching { helper.deletePreviewChannel(ch.id) } }
            return true
        }
        val latest = try {
            api.latestReleases(ChannelPlan.LIMIT)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "latest releases", e)
            return false
        }
        if (latest.isEmpty()) return true
        val mine = mine(latest)
        val cards = ChannelPlan.withContinue(continueCards(), ChannelPlan.cards(latest, mine, ::describe))
        val channelId = existing?.id ?: createChannel(helper) ?: return false
        // проверка на эмуляторе читает канал отсюда: чужие карточки система из TvProvider не отдаёт
        if (BuildConfig.EMULATOR) {
            Log.i(TAG, "channel ${cards.size}")
            cards.forEach { Log.i(TAG, "card ${it.key} | ${it.title} | ${it.description} | ${it.poster} | ${it.link ?: "anilibertytv://release/${it.alias}"}") }
        }
        val ops = ChannelPlan.diff(programs(channelId), cards)
        if (ops.isEmpty) return true
        ops.delete.forEach { id -> runCatching { helper.deletePreviewProgram(id) } }
        ops.update.forEach { (id, card) -> runCatching { helper.updatePreviewProgram(id, program(channelId, card)) } }
        ops.insert.forEach { card -> runCatching { helper.publishPreviewProgram(program(channelId, card)) } }
        art.cleanup()
        return true
    }

    /**
     * Недосмотренные серии (гостя — по локальным таймкодам, с аккаунтом — по синхронизированным)
     * для начала канала. Подчиняются переключателю «Продолжить просмотр» и убранным карточкам.
     */
    private suspend fun continueCards(): List<ChannelPlan.Card> {
        val items = WatchNextPlan.desired(progress.continueWatching.first(), prefs.watchNextHidden.first(), prefs.watchNext.first())
        val res = context.resources
        return items.take(ChannelPlan.CONTINUE_LIMIT).map { c ->
            val fresh = c.next || c.durationSec <= 0
            // кадр серии с плашкой и полосой прогресса, как у YouTube; не нарисовался — кадр как есть, нет и его — постер
            val drawn = art.card(
                c.image, res.getString(if (fresh) R.string.channel_badge_next else R.string.channel_badge_continue),
                progress = if (fresh) null else c.positionSec.toFloat() / c.durationSec,
            )
            val left = ((c.durationSec - c.positionSec).coerceAtLeast(0) + 59) / 60
            ChannelPlan.Card(
                releaseId = c.releaseId,
                alias = c.releaseKey,
                title = c.title,
                description = if (fresh) res.getString(R.string.channel_next, c.episodeNumber)
                else res.getString(R.string.channel_continue, c.episodeNumber, left),
                poster = drawn?.toString() ?: ImageUrlResolver.resolve(c.image ?: c.poster),
                wide = drawn != null || (c.image != null && c.image != c.poster),
                positionSec = c.positionSec,
                durationSec = c.durationSec,
                mine = true,
                weight = 0,
                episodeNumber = c.episodeNumber,
                continueEpisodeId = c.episodeId,
                link = WatchNextPublisher.link(c).toString(),
            )
        }
    }

    /** С аккаунтом — релизы из ♥ и «Смотрю», где вышла серия новее просмотренной (как «Вышли новые серии»). */
    private suspend fun mine(latest: List<ReleaseDto>): Set<Int> {
        // в свежем процессе сессия читается с диска: ждём её, но недолго
        val s = withTimeoutOrNull(5_000) { session.session.first { it !is Session.Unknown } } ?: return emptySet()
        if (!s.isUser) return emptySet()
        runCatching { library.refreshIfNeeded() }
        val fav = library.favorites.value
        val col = library.collections.value
        val seen = progress.seen.first()
        return latest.filter { r -> (r.id in fav || col[r.id] == CollectionType.Watching) && r.hasNewEpisode(seen[r.id]) }.map { it.id }.toSet()
    }

    /** «Новая серия · 11 эпизод · вчера»: подпись под постером. */
    private fun describe(r: ReleaseDto, mine: Boolean): String {
        val res = context.resources
        val ep = r.latestEpisode
        val parts = buildList {
            if (mine) add(res.getString(R.string.channel_new_for_you))
            if (ep != null) add(res.getString(R.string.channel_episode, ep.number))
            Format.relativeDay(res, ep?.publishedAt ?: r.freshAt)?.let(::add)
        }
        return parts.joinToString(" · ").ifEmpty { r.name.main }
    }

    @SuppressLint("RestrictedApi")
    private fun ourChannels(helper: PreviewChannelHelper): List<PreviewChannel> =
        helper.allChannels.filter { it.internalProviderId == CHANNEL_KEY }

    @SuppressLint("RestrictedApi")
    private fun createChannel(helper: PreviewChannelHelper): Long? = runCatching {
        val open = Intent(context, MainActivity::class.java).setAction(Intent.ACTION_MAIN)
        val channel = PreviewChannel.Builder()
            .setDisplayName(context.getString(R.string.channel_name))
            .setDescription(context.getString(R.string.channel_description))
            .setAppLinkIntent(open)
            .setInternalProviderId(CHANNEL_KEY)
            .apply { logo()?.let { setLogo(it) } }
            .build()
        val id = helper.publishChannel(channel)
        // первый канал приложения система показывает без вопроса (канал по умолчанию)
        TvContractCompat.requestChannelBrowsable(context, id)
        id
    }.onFailure { Log.w(TAG, "publish channel", it) }.getOrNull()

    private fun logo(): Bitmap? = ContextCompat.getDrawable(context, R.drawable.logo_red)?.toBitmap(LOGO_PX, LOGO_PX)

    @SuppressLint("RestrictedApi")
    private fun programs(channelId: Long): List<ChannelPlan.Existing> = runCatching {
        context.contentResolver.query(
            TvContractCompat.buildPreviewProgramsUriForChannel(channelId), PreviewProgram.PROJECTION, null, null, null,
        )?.use { c ->
            buildList {
                while (c.moveToNext()) {
                    val p = PreviewProgram.fromCursor(c)
                    val key = p.internalProviderId.orEmpty()
                    val link = if (key.startsWith("c:")) p.intentUri?.toString() else null
                    val image = if (key.startsWith("c:")) p.posterArtUri?.toString() else null
                    val wide = p.posterArtAspectRatio == TvContractCompat.PreviewPrograms.ASPECT_RATIO_16_9
                    add(ChannelPlan.Existing(p.id, key, p.weight, p.description.orEmpty(), p.title.orEmpty(), link, wide, image))
                }
            }
        }.orEmpty()
    }.onFailure { Log.w(TAG, "channel programs", it) }.getOrDefault(emptyList())

    // методы Builder объявлены в базовом классе с @RestrictTo — ложная тревога tvprovider, см. WatchNextPublisher
    @SuppressLint("RestrictedApi")
    private fun program(channelId: Long, card: ChannelPlan.Card): PreviewProgram =
        PreviewProgram.Builder()
            .setChannelId(channelId)
            .setType(if (card.continueEpisodeId != null) TvContractCompat.PreviewPrograms.TYPE_TV_EPISODE else TvContractCompat.PreviewPrograms.TYPE_TV_SERIES)
            .setTitle(card.title)
            .setDescription(card.description)
            .apply { (card.poster?.takeIf { it.startsWith("content:") } ?: ImageUrlResolver.resolve(card.poster))?.let { setPosterArtUri(it.toUri()) } }
            .setPosterArtAspectRatio(if (card.wide) TvContractCompat.PreviewPrograms.ASPECT_RATIO_16_9 else TvContractCompat.PreviewPrograms.ASPECT_RATIO_2_3)
            .apply {
                if (card.continueEpisodeId != null) {
                    card.episodeNumber?.let { n ->
                        setEpisodeNumber(n, n.toDoubleOrNull()?.toInt() ?: 0)
                        setEpisodeTitle(context.getString(R.string.episode_n, n))
                    }
                    // полоса прогресса — нарисована на картинке; не нарисовалась — пусть попробует оболочка
                    if (card.durationSec > 0 && card.poster?.startsWith("content:") != true) {
                        setDurationMillis(card.durationSec * 1000)
                        setLastPlaybackPositionMillis(card.positionSec * 1000)
                    }
                }
            }
            .setIntentUri((card.link ?: "anilibertytv://release/${android.net.Uri.encode(card.alias)}").toUri())
            .setInternalProviderId(card.key)
            .setWeight(card.weight)
            .build()

    companion object {
        private const val TAG = "TvChannel"
        private const val CHANNEL_KEY = "new-episodes"
        private const val LOGO_PX = 160
    }
}

@EntryPoint
@InstallIn(SingletonComponent::class)
interface ChannelEntryPoint {
    fun channel(): ChannelPublisher
}

/** Обновление канала в фоне: приложение к этому моменту может быть закрыто. */
class ChannelWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val publisher = EntryPointAccessors.fromApplication(applicationContext, ChannelEntryPoint::class.java).channel()
        return if (publisher.sync() || runAttemptCount >= 3) Result.success() else Result.retry()
    }

    companion object {
        private const val PERIODIC = "tv-channel"
        private const val NOW = "tv-channel-now"

        private val network = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()

        fun schedulePeriodic(context: Context) {
            val req = PeriodicWorkRequestBuilder<ChannelWorker>(3, TimeUnit.HOURS).setConstraints(network).build()
            runCatching { WorkManager.getInstance(context).enqueueUniquePeriodicWork(PERIODIC, ExistingPeriodicWorkPolicy.KEEP, req) }
        }

        fun runNow(context: Context) {
            val req = OneTimeWorkRequestBuilder<ChannelWorker>().build()
            runCatching { WorkManager.getInstance(context).enqueueUniqueWork(NOW, ExistingWorkPolicy.REPLACE, req) }
        }
    }
}
