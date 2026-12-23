package com.anilibertytv.box.core.tvhome

import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.util.Log
import androidx.core.net.toUri
import androidx.tvprovider.media.tv.PreviewChannelHelper
import androidx.tvprovider.media.tv.TvContractCompat
import androidx.tvprovider.media.tv.WatchNextProgram
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.anilibertytv.box.R
import com.anilibertytv.box.core.account.SessionRepository
import com.anilibertytv.box.core.database.ProgressRepository
import com.anilibertytv.box.core.datastore.UiPrefs
import com.anilibertytv.shared.image.ImageUrlResolver
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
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
import javax.inject.Inject
import javax.inject.Singleton

/**
 * «Продолжить просмотр» на главном экране Google TV (§6.6, макет 29). Карточки рисует система,
 * мы только передаём данные: кадр эпизода 16:9, название, номер, позицию и длительность. OK на
 * карточке открывает плеер по ссылке `anilibertytv://release/…?episode=…&t=…&src=tvhome`.
 *
 * Обновление — в WorkManager через 2 с после последнего изменения прогресса (пока серия идёт — раз
 * в минуту, [WatchNextPlan.same]) и только разницей ([WatchNextPlan.diff]). Без системного TvProvider ничего не делаем, а переключатель скрыт.
 */
@Singleton
class WatchNextPublisher @Inject constructor(
    @ApplicationContext private val context: Context,
    private val progress: ProgressRepository,
    private val prefs: UiPrefs,
    session: SessionRepository,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /** Есть ли на устройстве системный ряд Watch Next (Android TV 8+ с TvProvider). */
    val supported: Boolean by lazy {
        context.packageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK) &&
            runCatching {
                context.contentResolver.acquireContentProviderClient(TvContractCompat.AUTHORITY)?.let { it.close(); true } ?: false
            }.getOrDefault(false)
    }

    /** По одному за раз: новая задача сменяет прежнюю, а та ещё дописывает карточки. */
    private val syncing = Mutex()

    init {
        if (supported) {
            scope.launch {
                @OptIn(FlowPreview::class)
                combine(progress.continueWatching, prefs.watchNext, prefs.watchNextHidden, progress.watching) { items, on, hidden, watching ->
                    WatchNextPlan.Row(WatchNextPlan.desired(items, hidden, on), watching)
                }
                    .distinctUntilChanged { old, new -> if (new.watching) WatchNextPlan.same(old.cards, new.cards, slackSec = 60) else old.cards == new.cards }
                    .debounce(2_000)
                    .collect { WatchNextWorker.schedule(context) }
            }
            // вышли из аккаунта — карточки уходят; вернутся, когда релиз снова начнут смотреть
            scope.launch {
                session.session.map { it.isUser }.distinctUntilChanged().drop(1).collect { user ->
                    if (!user) {
                        val now = System.currentTimeMillis()
                        // часы приставки отстали (после отключения питания) — просмотр «новее» момента, когда убрали
                        prefs.hideWatchNext(progress.continueWatching.first().associate { it.releaseId to maxOf(now, it.updatedAtMs) })
                    }
                }
            }
        }
    }

    /** Привести наши карточки к нужному набору. */
    suspend fun sync() = withContext(Dispatchers.IO) { if (supported) syncing.withLock { syncNow() } }

    private suspend fun syncNow() {
        val items = progress.continueWatching.first()
        val on = prefs.watchNext.first()
        val existing = existing()
        // карточку убрали, а сообщение об этом до нас не дошло (приложение было остановлено)
        val removed = WatchNextPlan.removed(existing, WatchNextPlan.desired(items, prefs.watchNextHidden.first(), on))
        if (removed.isNotEmpty()) prefs.hideWatchNext(removed)
        val desired = WatchNextPlan.desired(items, prefs.watchNextHidden.first() + removed, on)
        val ops = WatchNextPlan.diff(existing, desired)
        if (ops.isEmpty) return
        val helper = PreviewChannelHelper(context)
        ops.delete.forEach { id -> runCatching { context.contentResolver.delete(TvContractCompat.buildWatchNextProgramUri(id), null, null) } }
        ops.update.forEach { (id, card) -> runCatching { helper.updateWatchNextProgram(program(card), id) } }
        ops.insert.forEach { card -> runCatching { helper.publishWatchNextProgram(program(card)) } }
    }

    /** Зритель убрал карточку с главного экрана: релиз больше не показываем, пока его не досмотрят дальше. */
    suspend fun onRemoved(programId: Long) = withContext(Dispatchers.IO) {
        val card = existing().firstOrNull { it.programId == programId } ?: return@withContext
        prefs.hideWatchNext(mapOf(card.releaseId to maxOf(System.currentTimeMillis(), card.engagedAtMs)))
    }

    @SuppressLint("RestrictedApi")
    private fun existing(): List<WatchNextPlan.Existing> = runCatching {
        context.contentResolver.query(TvContractCompat.WatchNextPrograms.CONTENT_URI, WatchNextProgram.PROJECTION, null, null, null)?.use { c ->
            buildList {
                while (c.moveToNext()) {
                    val p = WatchNextProgram.fromCursor(c)
                    val episode = p.internalProviderId ?: continue
                    add(
                        WatchNextPlan.Existing(
                            programId = p.id,
                            episodeId = episode,
                            releaseId = p.internalProviderFlag1.toInt(),
                            positionSec = p.lastPlaybackPositionMillis / 1000,
                            next = p.watchNextType == TvContractCompat.WatchNextPrograms.WATCH_NEXT_TYPE_NEXT,
                            engagedAtMs = p.lastEngagementTimeUtcMillis,
                            browsable = p.isBrowsable,
                        ),
                    )
                }
            }
        }.orEmpty()
    }.onFailure { Log.w(TAG, "watch next query", it) }.getOrDefault(emptyList())

    // методы Builder объявлены в базовом классе с @RestrictTo, но это и есть публичный способ из
    // документации Android TV; lint принимает их за внутренние (известная ложная тревога tvprovider)
    @SuppressLint("RestrictedApi")
    private fun program(card: WatchNextPlan.Card): WatchNextProgram {
        val number = context.getString(R.string.episode_n, card.episodeNumber)
        val link = link(card)
        return WatchNextProgram.Builder()
            .setType(TvContractCompat.PreviewPrograms.TYPE_TV_EPISODE)
            .setWatchNextType(
                if (card.next) TvContractCompat.WatchNextPrograms.WATCH_NEXT_TYPE_NEXT
                else TvContractCompat.WatchNextPrograms.WATCH_NEXT_TYPE_CONTINUE,
            )
            .setLastEngagementTimeUtcMillis(card.engagedAtMs)
            .setTitle(card.title)
            .setEpisodeTitle(card.episodeName?.let { "$number · $it" } ?: number)
            .setEpisodeNumber(card.episodeNumber, card.episodeNumber.toDoubleOrNull()?.toInt() ?: 0)
            .apply { ImageUrlResolver.resolve(card.image)?.let { setPosterArtUri(it.toUri()) } }
            .setPosterArtAspectRatio(TvContractCompat.PreviewPrograms.ASPECT_RATIO_16_9)
            .setLastPlaybackPositionMillis(card.positionSec * 1000)
            .setDurationMillis(card.durationSec * 1000)
            .setIntentUri(link)
            .setInternalProviderId(card.episodeId)
            .setInternalProviderFlag1(card.releaseId.toLong())
            .build()
    }

    companion object {
        private const val TAG = "WatchNext"

        /** Ссылка карточки: сразу в плеер с места остановки (`src=tvhome` — назад ведёт на страницу релиза). */
        fun link(card: WatchNextPlan.Card): Uri = Uri.Builder().scheme("anilibertytv").authority("release").appendPath(card.releaseKey)
            .appendQueryParameter("episode", card.episodeId)
            .apply { if (card.positionSec > 0) appendQueryParameter("t", card.positionSec.toString()) }
            .appendQueryParameter("src", "tvhome")
            .build()
    }
}

@EntryPoint
@InstallIn(SingletonComponent::class)
interface WatchNextEntryPoint {
    fun watchNext(): WatchNextPublisher
}

private fun Context.watchNext() = EntryPointAccessors.fromApplication(applicationContext, WatchNextEntryPoint::class.java).watchNext()

/** Обновление карточек в фоне: приложение к этому моменту может быть уже свёрнуто. */
class WatchNextWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        applicationContext.watchNext().sync()
        return Result.success()
    }

    companion object {
        private const val NAME = "watch-next"

        fun schedule(context: Context) {
            val req = OneTimeWorkRequestBuilder<WatchNextWorker>().build()
            runCatching { WorkManager.getInstance(context).enqueueUniqueWork(NAME, ExistingWorkPolicy.REPLACE, req) }
        }
    }
}

/**
 * Система сообщает: зритель убрал нашу карточку (`WATCH_NEXT_PROGRAM_BROWSABLE_DISABLED`) или
 * просит заполнить ряды заново после установки (`INITIALIZE_PROGRAMS`): и «Продолжить просмотр», и наш канал.
 */
class WatchNextReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val publisher = context.watchNext()
        if (!publisher.supported) return
        when (intent.action) {
            TvContractCompat.ACTION_WATCH_NEXT_PROGRAM_BROWSABLE_DISABLED -> {
                val id = intent.getLongExtra(TvContractCompat.EXTRA_WATCH_NEXT_PROGRAM_ID, -1L)
                if (id < 0) return
                val pending = goAsync()
                CoroutineScope(Dispatchers.IO).launch {
                    try {
                        publisher.onRemoved(id)
                    } finally {
                        pending.finish()
                    }
                }
            }
            TvContractCompat.ACTION_INITIALIZE_PROGRAMS -> {
                WatchNextWorker.schedule(context)
                ChannelWorker.runNow(context)
            }
        }
    }
}
