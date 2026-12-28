package com.anilibertytv.box.feature.download

import com.anilibertytv.shared.player.Quality
import com.anilibertytv.box.core.prefetch.DownloadChoice
import com.anilibertytv.box.core.designsystem.SettingsRow
import com.anilibertytv.box.core.designsystem.RowTrailing
import androidx.tv.material3.Icon
import androidx.compose.runtime.produceState
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.tv.material3.Text
import com.anilibertytv.box.R
import com.anilibertytv.box.core.designsystem.AppButton
import com.anilibertytv.box.core.designsystem.AppColors
import com.anilibertytv.box.core.designsystem.AppDialog
import com.anilibertytv.box.core.designsystem.AppIcons
import com.anilibertytv.box.core.designsystem.AppType
import com.anilibertytv.box.core.designsystem.requestFocusAfterFrame
import com.anilibertytv.box.core.prefetch.DownloadAsk
import com.anilibertytv.box.core.prefetch.DownloadPhase
import com.anilibertytv.box.core.prefetch.EpisodeDownload
import com.anilibertytv.box.core.prefetch.EpisodeDownloader
import com.anilibertytv.box.feature.common.ConfirmDialog
import com.anilibertytv.box.feature.common.DialogPanel
import com.anilibertytv.box.feature.common.MenuRow
import com.anilibertytv.box.feature.common.SideSheet
import com.anilibertytv.shared.model.EpisodeDto
import com.anilibertytv.shared.model.ReleaseDto
import com.anilibertytv.shared.storage.StorageMath
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import javax.inject.Inject

/** Загрузка серий вручную (§5.6) для любого экрана: что скачано, «Скачать» и «Удалить». */
interface Downloads {
    val states: StateFlow<Map<String, EpisodeDownload>>
    /** [quality] — выбранное только для этой серии; null — как для всех («Качество загрузки»). */
    fun download(r: ReleaseDto, ep: EpisodeDto, quality: Quality? = null) {}
    /** В каких качествах её можно скачать и сколько она займёт. */
    suspend fun choices(r: ReleaseDto, ep: EpisodeDto): List<DownloadChoice> = emptyList()
    fun remove(episodeIds: List<String>) {}
    /** Уже скачана «Сериями заранее» — в этом качестве. */
    fun ready(ep: EpisodeDto): Quality? = null
}

/** null — загрузки нет (снимки экранов в проверках): пункты меню и значки не показываются. */
val LocalDownloads = staticCompositionLocalOf<Downloads?> { null }

/** Что с серией [id]: карточка перерисовывается, только когда меняется её серия. */
@Composable
fun downloadOf(id: String): EpisodeDownload? {
    val downloads = LocalDownloads.current ?: return null
    val flow = remember(downloads, id) { downloads.states.map { it[id] }.distinctUntilChanged() }
    val first = remember(downloads, id) { downloads.states.value[id] } // верное значение уже в первом кадре
    val state by flow.collectAsState(first)
    return state
}

/** Есть ли что-нибудь скачанное или в очереди. */
@Composable
fun hasDownloads(): Boolean {
    val downloads = LocalDownloads.current ?: return false
    val flow = remember(downloads) { downloads.states.map { it.isNotEmpty() }.distinctUntilChanged() }
    val first = remember(downloads) { downloads.states.value.isNotEmpty() }
    val any by flow.collectAsState(first)
    return any
}

/** «Скачивается · 43%», «В очереди», «Нет интернета · 43%»; скачанная — «На приставке»; с [quality] — и «· 720p». */
@Composable
fun downloadText(d: EpisodeDownload, quality: Boolean = false): String {
    val name = stringResource(
        when (d.phase) {
            DownloadPhase.Queued -> R.string.download_queued
            DownloadPhase.Loading -> R.string.download_loading
            DownloadPhase.Saving -> R.string.download_saving
            DownloadPhase.Network -> R.string.download_no_network
            DownloadPhase.Space -> R.string.download_no_space
            DownloadPhase.Metered -> R.string.download_metered
            DownloadPhase.Done -> R.string.download_done
        },
    )
    val text = if (d.phase == DownloadPhase.Done || (d.phase == DownloadPhase.Queued && d.percent == 0)) name else stringResource(R.string.download_percent, name, d.percent)
    return if (quality && d.height > 0) "$text · ${d.height}p" else text
}

/** «удерживайте OK — скачать» в подписи списка серий: иначе жеста никто не найдёт. */
@Composable
fun downloadHint(r: ReleaseDto): String? =
    if (LocalDownloads.current == null || r.isBlockedByGeo || r.isBlockedByCopyrights || r.episodes.none { it.hasHls }) null
    else stringResource(R.string.download_hint)

/**
 * Пункты меню серии: «Скачать» и «Другое качество», «Отменить загрузку» или «Удалить с приставки». Серия уже
 * загружена («Серии заранее») — «Сохранить на приставке»: качать нечего, она лишь перестаёт удаляться сама.
 */
@Composable
fun DownloadMenuRows(release: ReleaseDto, episode: EpisodeDto, onClose: () -> Unit, modifier: Modifier = Modifier) {
    val downloads = LocalDownloads.current ?: return
    val d = downloadOf(episode.id)
    if (d == null) {
        if (!episode.hasHls || release.isBlockedByGeo || release.isBlockedByCopyrights) return
        val ready = remember(downloads, episode.id) { downloads.ready(episode) }
        if (ready != null) {
            MenuRow(
                AppIcons.Download, stringResource(R.string.download_keep), { onClose(); downloads.download(release, episode, ready) },
                modifier, text = stringResource(R.string.download_keep_text, ready.label),
            )
            Note(stringResource(R.string.download_keep_note), Modifier.padding(start = 15.dp, end = 14.dp, top = 2.dp, bottom = 12.dp), gap = 17.dp)
            return
        }
        val choices by produceState<List<DownloadChoice>?>(null, downloads, episode.id) { value = downloads.choices(release, episode) }
        // место под подпись — сразу: пункты под «Скачать» не сдвигаются, когда размер посчитан
        val usual = choices?.firstOrNull { it.usual }?.let { choiceText(it) } ?: if (choices == null) " " else null
        MenuRow(AppIcons.Download, stringResource(R.string.download_action), { onClose(); downloads.download(release, episode) }, modifier, text = usual)
        var pick by remember { mutableStateOf(false) }
        if (Quality.available(episode).size > 1) {
            MenuRow(AppIcons.Quality, stringResource(R.string.download_other), { pick = true }, text = stringResource(R.string.download_other_text))
        }
        choices?.takeIf { pick }?.let { list ->
            DownloadQualitySheet(episode, list, { pick = false; onClose(); downloads.download(release, episode, it) }, { pick = false })
        }
        return
    }
    MenuRow(
        if (d.phase == DownloadPhase.Done) AppIcons.Trash else AppIcons.Close,
        stringResource(if (d.phase == DownloadPhase.Done) R.string.download_remove else R.string.download_cancel),
        { onClose(); downloads.remove(listOf(episode.id)) },
        modifier,
    )
    val states by downloads.states.collectAsState()
    val all = states.filterValues { it.releaseId == d.releaseId }.keys.toList()
    var confirm by remember { mutableStateOf(false) }
    if (all.size > 1) MenuRow(AppIcons.Trash, stringResource(R.string.download_remove_all, all.size), { confirm = true })
    if (confirm) {
        ConfirmDialog(
            title = stringResource(R.string.download_remove_all_title),
            text = stringResource(R.string.download_remove_all_text, release.name.main),
            confirm = stringResource(R.string.download_remove_confirm),
            dismiss = stringResource(R.string.action_cancel),
            onConfirm = { confirm = false; onClose(); downloads.remove(all) },
            onDismiss = { confirm = false },
        )
    }
}

/** Пояснение со значком «i». */
@Composable
private fun Note(text: String, modifier: Modifier, gap: Dp = 12.dp) {
    Row(modifier) {
        Icon(AppIcons.Info, contentDescription = null, tint = AppColors.Info, modifier = Modifier.padding(top = 1.dp).size(20.dp))
        Spacer(Modifier.width(gap))
        Text(text, style = AppType.Body, color = AppColors.Muted)
    }
}

/** «1080p · ≈ 0,9 ГБ». */
@Composable
private fun choiceText(c: DownloadChoice): String = stringResource(R.string.download_quality_size, c.quality.label, StorageMath.format(c.bytes))

/** «Другое качество»: только для этой серии, загрузка начнётся сразу. Где поменять для всех — сказано тут же. */
@Composable
internal fun DownloadQualitySheet(episode: EpisodeDto, choices: List<DownloadChoice>, onPick: (Quality) -> Unit, onClose: () -> Unit) {
    val focus = remember { FocusRequester() }
    val first = choices.firstOrNull { it.usual } ?: choices.firstOrNull()
    SideSheet(title = stringResource(R.string.download_quality_title, episode.number), onClose = onClose, width = 560.dp) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            choices.forEach { c ->
                val size = stringResource(R.string.download_size, StorageMath.format(c.bytes))
                SettingsRow(
                    c.quality.label,
                    if (c.usual) stringResource(R.string.download_quality_usual, size) else size,
                    RowTrailing.Check(c.usual), { onPick(c.quality) },
                    modifier = if (c == first) Modifier.focusRequester(focus) else Modifier,
                )
            }
        }
        Spacer(Modifier.height(16.dp))
        Note(stringResource(R.string.download_quality_note), Modifier.padding(horizontal = 16.dp))
        LaunchedEffect(Unit) { focus.requestFocusAfterFrame() }
    }
}

/** Меню серии в «Эпизодах» плеера: включить её и всё про загрузку. Прогресс здесь не трогаем — серия идёт. */
@Composable
fun PlayerEpisodeMenu(release: ReleaseDto, episode: EpisodeDto, onPlay: () -> Unit, onClose: () -> Unit) {
    val focus = remember { FocusRequester() }
    val d = downloadOf(episode.id)
    SideSheet(title = stringResource(R.string.episode_n, episode.number), onClose = onClose) {
        val subtitle = listOfNotNull(episode.name?.takeIf { it.isNotBlank() }, d?.let { downloadText(it, quality = true) }).joinToString(" · ")
        if (subtitle.isNotEmpty()) {
            Text(subtitle, style = AppType.Body, color = AppColors.Muted, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(14.dp))
        }
        DownloadMenuRows(release, episode, onClose, Modifier.focusRequester(focus))
        MenuRow(AppIcons.Play, stringResource(R.string.download_play), { onClose(); onPlay() })
        LaunchedEffect(Unit) { focus.requestFocusAfterFrame() }
    }
}

/** Вопрос перед загрузкой. */
sealed interface DownloadDialog {
    data class NoSpace(val need: Long, val free: Long) : DownloadDialog
    data class OverLimit(val need: Long, val limit: Long, val used: Long) : DownloadDialog
    data class Metered(val need: Long) : DownloadDialog
}

/** Подсказка внизу экрана: серию поставили на загрузку или она скачана. */
sealed interface DownloadNote {
    /** [own] — качество выбрали только для этой серии. */
    data class Started(val number: String, val quality: Quality, val own: Boolean) : DownloadNote
    /** Уже загруженную серию оставили: качать нечего. */
    data class Kept(val number: String) : DownloadNote
    data class Finished(val name: String, val number: String) : DownloadNote
}

@HiltViewModel
class DownloadsViewModel @Inject constructor(private val downloader: EpisodeDownloader) : ViewModel(), Downloads {
    override val states: StateFlow<Map<String, EpisodeDownload>> = downloader.states

    private val _dialog = MutableStateFlow<DownloadDialog?>(null)
    val dialog: StateFlow<DownloadDialog?> = _dialog.asStateFlow()

    private val _notes = MutableSharedFlow<DownloadNote>(extraBufferCapacity = 4)
    val notes: SharedFlow<DownloadNote> = _notes.asSharedFlow()

    private data class Asked(val r: ReleaseDto, val ep: EpisodeDto, val quality: Quality?, val limit: Boolean = false, val metered: Boolean = false)
    private var asked: Asked? = null
    private var asking: Job? = null

    init {
        viewModelScope.launch {
            var seen = downloader.finished.value.count
            downloader.finished.collect { f ->
                if (f.count > seen) _notes.tryEmit(DownloadNote.Finished(f.name, f.number))
                seen = f.count
            }
        }
    }

    override fun download(r: ReleaseDto, ep: EpisodeDto, quality: Quality?) = ask(Asked(r, ep, quality))
    override suspend fun choices(r: ReleaseDto, ep: EpisodeDto): List<DownloadChoice> = downloader.choices(ep, r.id)

    private fun ask(a: Asked) {
        asked = a
        asking?.cancel()
        asking = viewModelScope.launch {
            when (val answer = downloader.ask(a.ep, a.limit, a.metered, a.quality, a.r.id)) {
                DownloadAsk.Go -> {
                    asked = null
                    val usual = downloader.choices(a.ep).firstOrNull { it.usual }?.quality
                    val ready = downloader.ready(a.ep)
                    val q = downloader.enqueue(a.r, a.ep, a.metered, a.quality)
                    if (q != null && q == ready) _notes.tryEmit(DownloadNote.Kept(a.ep.number))
                    else if (q != null) _notes.tryEmit(DownloadNote.Started(a.ep.number, q, own = a.quality != null && q != usual))
                }
                DownloadAsk.Nothing -> asked = null
                is DownloadAsk.NoSpace -> _dialog.value = DownloadDialog.NoSpace(answer.need, answer.free)
                is DownloadAsk.OverLimit -> _dialog.value = DownloadDialog.OverLimit(answer.need, answer.limit, answer.used)
                is DownloadAsk.Metered -> _dialog.value = DownloadDialog.Metered(answer.need)
            }
        }
    }

    /** «Скачать всё равно». */
    fun agree() {
        val d = _dialog.value
        val a = asked ?: return
        _dialog.value = null
        ask(if (d is DownloadDialog.Metered) a.copy(metered = true) else a.copy(limit = true))
    }

    fun dismiss() {
        _dialog.value = null
        asked = null
    }

    override fun remove(episodeIds: List<String>) = downloader.remove(episodeIds)
    override fun ready(ep: EpisodeDto): Quality? = downloader.ready(ep)
}

/** Окна о месте и лимитной сети поверх любого экрана, в том числе плеера. */
@Composable
fun DownloadDialogs(vm: DownloadsViewModel, onDownloads: () -> Unit, onSettings: () -> Unit) {
    val dialog by vm.dialog.collectAsStateWithLifecycle()
    val states by vm.states.collectAsStateWithLifecycle()
    dialog?.let { DownloadDialogContent(it, hasDownloads = states.isNotEmpty(), vm::agree, vm::dismiss, onDownloads, onSettings) }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DownloadDialogContent(d: DownloadDialog, hasDownloads: Boolean, onAgree: () -> Unit, onDismiss: () -> Unit, onDownloads: () -> Unit, onSettings: () -> Unit) {
    val focus = remember { FocusRequester() }
    fun size(b: Long) = StorageMath.format(b)
    val (title, text) = when (d) {
        is DownloadDialog.NoSpace -> stringResource(R.string.download_space_title) to stringResource(R.string.download_space_text, size(d.need), size(d.free))
        is DownloadDialog.OverLimit -> stringResource(R.string.download_limit_title) to stringResource(R.string.download_limit_text, size(d.need), size(d.limit), size(d.used))
        is DownloadDialog.Metered -> stringResource(R.string.download_metered_title) to stringResource(R.string.download_metered_text, size(d.need))
    }
    AppDialog(onDismissRequest = onDismiss) {
        Box(Modifier.fillMaxSize().background(AppColors.Bg.copy(alpha = 0.6f)), contentAlignment = Alignment.Center) {
            DialogPanel(maxWidth = 640.dp) {
                Column(Modifier.widthIn(min = 324.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(title, style = AppType.H2, textAlign = TextAlign.Center)
                    Spacer(Modifier.height(10.dp))
                    Text(text, style = AppType.Body, color = AppColors.Muted, textAlign = TextAlign.Center)
                    Spacer(Modifier.height(24.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        AppButton(stringResource(R.string.action_cancel), onClick = onDismiss, modifier = Modifier.focusRequester(focus))
                        when (d) {
                            is DownloadDialog.NoSpace ->
                                if (hasDownloads) AppButton(stringResource(R.string.download_what), onClick = { onDismiss(); onDownloads() }, primary = true)
                                else AppButton(stringResource(R.string.download_settings), onClick = { onDismiss(); onSettings() }, primary = true)
                            is DownloadDialog.OverLimit -> {
                                AppButton(stringResource(R.string.download_settings), onClick = { onDismiss(); onSettings() })
                                AppButton(stringResource(R.string.download_anyway), onClick = onAgree, primary = true)
                            }
                            is DownloadDialog.Metered -> AppButton(stringResource(R.string.download_anyway), onClick = onAgree, primary = true)
                        }
                    }
                }
            }
        }
        LaunchedEffect(Unit) { focus.requestFocusAfterFrame() }
    }
}
