package com.anilibertytv.box.core.prefetch

import com.anilibertytv.box.core.database.ProgressRepository
import com.anilibertytv.shared.model.EpisodeDto
import com.anilibertytv.shared.model.NameDto
import com.anilibertytv.shared.model.ImageSetDto
import com.anilibertytv.shared.model.ReleaseDto
import com.anilibertytv.shared.progress.LocalTimecode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

data class DownloadItem(val episode: EpisodeDto, val height: Int, val state: EpisodeDownload, val timecode: LocalTimecode? = null) {
    val done: Boolean get() = state.phase == DownloadPhase.Done
}

/** Аниме со скачанными или скачиваемыми сериями — для «Загружено» и ряда на главной без интернета. */
data class DownloadGroup(val release: ReleaseDto, val items: List<DownloadItem>, val bytes: Long) {
    val complete: List<DownloadItem> get() = items.filter { it.done }

    /** Что включить с карточки аниме: начатую серию, иначе следующую за досмотренной, иначе первую. */
    fun toPlay(): DownloadItem? {
        val ready = complete
        ready.filter { it.timecode?.let { t -> !t.watched && t.positionSec > 0 } == true }.maxByOrNull { it.timecode!!.updatedAtMs }?.let { return it }
        val seen = ready.indexOfLast { it.timecode?.watched == true }
        return ready.getOrNull(seen + 1) ?: ready.firstOrNull()
    }
}

/** Скачанное вручную вместе со страницами аниме и местом просмотра (§5.6). */
@Singleton
class DownloadLibrary @Inject constructor(private val downloader: EpisodeDownloader, private val progress: ProgressRepository) {
    private val store = downloader.store
    private val pages = HashMap<Int, Pair<Long, ReleaseDto>>()

    @OptIn(ExperimentalCoroutinesApi::class)
    private val timecodes: Flow<Map<String, LocalTimecode>> = store.releases.map { list -> list.map { it.id } }.distinctUntilChanged().flatMapLatest { ids ->
        if (ids.isEmpty()) flowOf(emptyMap())
        else combine(ids.map(progress::release)) { all -> all.fold(emptyMap()) { sum, m -> sum + m } }
    }

    val groups: Flow<List<DownloadGroup>> = combine(store.releases, downloader.states, timecodes) { list, states, tcs ->
        list.map { r ->
            val page = page(r)
            DownloadGroup(
                release = page,
                items = r.episodes.map { e ->
                    val ep = page.episodes.firstOrNull { it.id == e.id } ?: EpisodeDto(id = e.id, ordinal = e.number.toDoubleOrNull() ?: 0.0)
                    DownloadItem(ep, e.height, states[e.id] ?: EpisodeDownload(r.id, e.percent, if (e.complete) DownloadPhase.Done else DownloadPhase.Queued, e.height), tcs[e.id])
                },
                bytes = r.episodes.sumOf { if (it.complete) it.size else it.estimate * it.percent / 100 },
            )
        }
    }.conflate().flowOn(Dispatchers.IO)

    /** Страница с диска читается заново, только когда её сохранили снова. */
    private fun page(r: DownloadedRelease): ReleaseDto = synchronized(pages) {
        val stamp = store.pageStamp(r.id)
        pages[r.id]?.takeIf { it.first == stamp }?.second ?: (
            store.page(r.id.toString())?.release
                ?: ReleaseDto(id = r.id, alias = r.alias, name = NameDto(main = r.name), poster = r.poster?.let { ImageSetDto(src = it) })
            ).also { pages[r.id] = stamp to it }
    }
}
