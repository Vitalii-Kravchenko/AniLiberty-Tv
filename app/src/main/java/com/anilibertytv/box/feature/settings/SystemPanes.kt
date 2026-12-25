package com.anilibertytv.box.feature.settings

import androidx.compose.ui.draw.clipToBounds
import com.anilibertytv.shared.player.Quality
import com.anilibertytv.box.core.player.PlaybackQuality
import android.content.Context
import android.os.StatFs
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.tv.material3.Text
import coil3.imageLoader
import com.anilibertytv.box.R
import com.anilibertytv.box.core.designsystem.AppButton
import com.anilibertytv.box.core.designsystem.AppColors
import com.anilibertytv.box.core.designsystem.AppIcons
import com.anilibertytv.box.core.designsystem.AppType
import com.anilibertytv.box.core.designsystem.RowTrailing
import com.anilibertytv.box.core.designsystem.SectionHeader
import com.anilibertytv.box.core.designsystem.SettingsRow
import com.anilibertytv.shared.api.AniLibertyApi
import com.anilibertytv.shared.api.ApiConfig
import com.anilibertytv.shared.mirror.MirrorCheck
import com.anilibertytv.shared.storage.StorageMath
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import com.anilibertytv.box.core.datastore.UiPrefs
import com.anilibertytv.box.core.prefetch.EpisodeStore
import com.anilibertytv.shared.prefetch.PrefetchMode
import kotlinx.coroutines.flow.first
import java.io.File
import javax.inject.Inject

// ── «Сеть и зеркала» (§6.3, §7.5) ──

@Immutable
data class NetworkState(
    val mirrors: List<String> = ApiConfig.defaultMirrors,
    val current: String = ApiConfig.defaultMirrors.first(),
    /** Выбрано вручную; null — «Авто». */
    val pinned: String? = null,
    /** Результаты проверки: зеркала по адресу и сервер картинок; пусто — ещё не проверяли. */
    val checks: Map<String, MirrorCheck> = emptyMap(),
)

interface NetworkActions {
    fun choose(url: String?) {}
    fun check() {}
}

object NoNetworkActions : NetworkActions

@HiltViewModel
class NetworkViewModel @Inject constructor(private val api: AniLibertyApi) : ViewModel(), NetworkActions {
    private val checks = MutableStateFlow<Map<String, MirrorCheck>>(emptyMap())
    private var checking: Job? = null

    val state: StateFlow<NetworkState> = combine(api.mirrors.mirrors, api.mirrors.current, api.mirrors.pinned, checks) { m, c, p, ch ->
        NetworkState(m, c, p, ch)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), NetworkState())

    init {
        // список с сохранёнными зеркалами и ручной выбор — до первого запроса приложения
        viewModelScope.launch { api.mirrors.known() }
    }

    override fun choose(url: String?) {
        viewModelScope.launch { api.mirrors.choose(url) }
    }

    /** Один запрос на каждый адрес, все сразу; повторное нажатие во время проверки ничего не делает. */
    override fun check() {
        if (checking?.isActive == true) return
        val targets = api.mirrors.mirrors.value + ApiConfig.CDN_HOST
        checks.value = targets.associateWith { MirrorCheck.Checking }
        checking = viewModelScope.launch {
            targets.map { url ->
                async {
                    val r = if (url == ApiConfig.CDN_HOST) api.checkHost(url) else api.checkMirror(url)
                    checks.update { it + (url to r) }
                }
            }.awaitAll()
        }
    }
}

internal fun hostOf(url: String): String = url.removePrefix("https://").removePrefix("http://").trimEnd('/')

@Composable
internal fun NetworkPane(state: NetworkState, actions: NetworkActions) {
    var pick by rememberSaveable { mutableStateOf(false) }
    PrefsColumn(R.string.settings_network) {
        SettingsRow(
            stringResource(R.string.pref_mirror),
            stringResource(if (state.pinned == null) R.string.pref_mirror_auto_text else R.string.pref_mirror_manual_text),
            RowTrailing.Value(state.pinned?.let(::hostOf) ?: stringResource(R.string.pref_mirror_auto)), { pick = true },
        )
        SettingsRow(
            stringResource(R.string.pref_net_check),
            stringResource(R.string.pref_net_check_text, hostOf(state.current)),
            RowTrailing.Chevron, actions::check,
        )
        if (state.checks.isNotEmpty()) {
            SectionHeader(stringResource(R.string.pref_net_results))
            state.checks.forEach { (url, r) -> CheckLine(url, r, current = url == state.current) }
        }
        Spacer(Modifier.height(12.dp))
        Text(stringResource(R.string.pref_net_note), style = AppType.Body, color = AppColors.Muted)
    }
    if (pick) {
        OptionsSheet(
            stringResource(R.string.pref_mirror), listOf<String?>(null) + state.mirrors, state.pinned,
            label = { it?.let(::hostOf) ?: stringResource(R.string.pref_mirror_auto) },
            text = { if (it == null) stringResource(R.string.pref_mirror_auto_text) else null },
            onPick = { actions.choose(it); pick = false }, onClose = { pick = false },
        )
    }
}

/** Строка результата: адрес, что это, и время ответа или «Не отвечает». Не фокусируется — только читать. */
@Composable
private fun CheckLine(url: String, r: MirrorCheck, current: Boolean) {
    val images = url == ApiConfig.CDN_HOST
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(hostOf(url), style = AppType.BodyStrong, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                stringResource(if (images) R.string.pref_net_images else if (current) R.string.pref_net_current else R.string.pref_net_mirror),
                style = AppType.Caption, color = AppColors.Faint, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.width(16.dp))
        val (text, color) = when (r) {
            MirrorCheck.Checking -> stringResource(R.string.pref_net_checking) to AppColors.Muted
            is MirrorCheck.Ok -> stringResource(R.string.pref_net_ms, r.ms) to AppColors.Success
            MirrorCheck.Failed -> stringResource(R.string.pref_net_failed) to AppColors.BrandSoft
        }
        Text(text, style = AppType.BodyStrong, color = color, maxLines = 1)
    }
}

// ── «Память и кэш» (макет 35) ──

@Immutable
data class StorageState(
    val total: Long = 0,
    val free: Long = 0,
    /** Картинки и ответы сервера (кэш Coil и OkHttp). */
    val cache: Long = 0,
    /** «Серии заранее» (§5.5). */
    val episodes: Long = 0,
    val loaded: Boolean = false,
    val clearing: Boolean = false,
    val prefetch: PrefetchUi = PrefetchUi(),
    /** Скачано вручную (§5.6): сколько серий и байт. */
    val saved: Int = 0,
    val savedBytes: Long = 0,
    val download: DownloadQualityUi = DownloadQualityUi(),
)

interface StorageActions {
    fun load() {}
    fun clearCache() {}
    fun setPrefetchMode(m: PrefetchMode) {}
    /** null — «Авто». */
    fun setPrefetchLimit(bytes: Long?) {}
    fun removeAnime(id: Int) {}
    fun clearEpisodes() {}
    /** «Качество загрузки»; null — «Как в плеере». */
    fun setDownloadQuality(q: Quality?) {}
    /** «Загружено»: список скачанного вручную. */
    fun openDownloads() {}
}

object NoStorageActions : StorageActions

@HiltViewModel
class StorageViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val okHttp: OkHttpClient,
    private val episodes: EpisodeStore,
    private val prefs: UiPrefs,
    private val disk: com.anilibertytv.box.core.data.DiskCache,
) : ViewModel(), StorageActions {
    private val _state = MutableStateFlow(StorageState())
    val state: StateFlow<StorageState> = _state.asStateFlow()

    /** Размеры считаем в фоне при открытии раздела (§10.1): обход папок не держит экран. */
    override fun load() {
        viewModelScope.launch { _state.value = measure().copy(clearing = false) }
    }

    override fun clearCache() {
        if (_state.value.clearing) return
        _state.update { it.copy(clearing = true) }
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                val loader = context.imageLoader
                loader.memoryCache?.clear()
                loader.diskCache?.clear()
                runCatching { okHttp.cache?.evictAll() }
            }
            val downloaded = withContext(Dispatchers.IO) { episodes.load() }
            disk.clear(keep = downloaded.flatMap { listOf(it.alias, it.id.toString()) } + episodes.downloads.load().flatMap { listOf(it.alias, it.id.toString()) })
            _state.value = measure()
        }
    }

    override fun setPrefetchMode(m: PrefetchMode) {
        viewModelScope.launch { episodes.setMode(m); load() }
    }

    override fun setPrefetchLimit(bytes: Long?) {
        viewModelScope.launch { episodes.setLimit(bytes); load() }
    }

    override fun setDownloadQuality(q: Quality?) {
        viewModelScope.launch { prefs.setDownloadQuality(q); load() }
    }

    override fun removeAnime(id: Int) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { episodes.removeRelease(id) }
            load()
        }
    }

    override fun clearEpisodes() {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { episodes.clearAll() }
            load()
        }
    }

    private suspend fun measure(): StorageState = withContext(Dispatchers.IO) {
        episodes.dropLost()
        val fs = StatFs(context.filesDir.path)
        // «Картинки и данные»: картинки, HTTP-кеш и сохранённые ответы API для работы без сети (§6.4)
        val cache = listOf("images", "http").sumOf { sizeOf(File(context.cacheDir, it)) } + disk.bytes()
        // расчёт места под серии — по качеству «по умолчанию» из «Плеера» («Авто» считаем как 1080p)
        val player = prefs.playerNow().quality
        val height = player?.height ?: 1080
        val space = episodes.space(height)
        val settings = episodes.settings.first()
        val items = episodes.load().sortedByDescending { it.lastWatchedMs }.map { r ->
            val partial = r.episodes.firstOrNull { !it.complete && it.segments > 0 }?.let { e ->
                val done = episodes.completeSegments(e.folder)
                (done * 100 / e.segments).coerceIn(0, 99)
            }
            PrefetchItem(
                id = r.id, name = r.name, poster = r.poster, episodes = r.episodes.map { it.number }.distinct(),
                height = r.episodes.maxOfOrNull { it.height } ?: height, bytes = episodes.bytes(r),
                lastWatchedMs = r.lastWatchedMs, partial = partial,
            )
        }
        StorageState(
            total = fs.totalBytes, free = fs.availableBytes, cache = cache, episodes = space.ours, loaded = true,
            saved = episodes.downloads.load().sumOf { it.episodes.size }, savedBytes = episodes.downloads.totalBytes() + episodes.downloads.imageBytes(),
            download = DownloadQualityUi(prefs.downloadQuality(), player ?: PlaybackQuality.auto(context), Quality.entries.associateWith { episodes.perEpisode(it.height) }),
            prefetch = PrefetchUi(
                mode = settings.mode, manual = settings.manualLimit, limit = space.limit, available = space.available,
                perEpisode = space.perEpisode, height = height, capacity = space.capacity, items = items, used = space.ours,
            ),
        )
    }

    private fun sizeOf(dir: File): Long = dir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
}

private val SystemColor = Color(0xFF5A5A5A)
private val CacheColor = Color(0xFFFF9E9B)
private val FreeColor = Color(0xFF2A2A2A)

@Composable
internal fun StoragePane(state: StorageState, actions: StorageActions) {
    LaunchedEffect(Unit) { actions.load() }
    PrefsColumn(R.string.settings_storage) {
        StorageBar(state)
        EpisodesSection(state, actions)
    }
}

/** Полоса памяти устройства: система, серии, картинки и данные, запас системы (штриховка), свободно. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun StorageBar(state: StorageState) {
    val bar = StorageMath.bar(state.total, state.free, state.cache + state.episodes + state.savedBytes)
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(AppColors.Surface)
            .border(1.dp, AppColors.Border, RoundedCornerShape(14.dp)).padding(horizontal = 18.dp, vertical = 14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.pref_device_storage), style = AppType.Label, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (state.loaded) Text(StorageMath.format(state.total), style = AppType.Caption, color = AppColors.Faint, maxLines = 1)
        }
        Spacer(Modifier.height(10.dp))
        Row(Modifier.fillMaxWidth().height(12.dp).clip(RoundedCornerShape(6.dp)).background(FreeColor)) {
            if (state.loaded && state.total > 0) {
                listOf(
                    bar.system to SystemColor, state.savedBytes to AppColors.Success, state.episodes to AppColors.Brand, state.cache to CacheColor,
                ).forEach { (v, c) -> if (v > 0) Box(Modifier.weight(v.toFloat()).fillMaxHeight().background(c)) }
                if (bar.reserve > 0) Hatch(Modifier.weight(bar.reserve.toFloat()).fillMaxHeight())
                if (bar.free > 0) Spacer(Modifier.weight(bar.free.toFloat()))
            }
        }
        Spacer(Modifier.height(10.dp))
        if (state.loaded) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Legend(stringResource(R.string.pref_storage_system, StorageMath.format(bar.system))) { Swatch(SystemColor) }
                if (state.savedBytes > 0) Legend(stringResource(R.string.pref_storage_saved, StorageMath.format(state.savedBytes))) { Swatch(AppColors.Success) }
                if (state.episodes > 0) Legend(stringResource(R.string.pref_storage_episodes, StorageMath.format(state.episodes))) { Swatch(AppColors.Brand) }
                Legend(stringResource(R.string.pref_storage_cache, StorageMath.format(state.cache))) { Swatch(CacheColor) }
                Legend(stringResource(R.string.pref_storage_reserve, StorageMath.format(bar.reserve))) { Hatch(Modifier.size(10.dp).clip(RoundedCornerShape(3.dp))) }
                Legend(stringResource(R.string.pref_storage_free, StorageMath.format(bar.free))) { Swatch(FreeColor, outline = true) }
            }
            Spacer(Modifier.height(6.dp))
            Text(stringResource(R.string.pref_storage_reserve_text), style = AppType.Caption, color = AppColors.Faint)
        } else {
            Text(stringResource(R.string.pref_storage_counting), style = AppType.Caption, color = AppColors.Faint)
        }
    }
}

@Composable
private fun Legend(text: String, swatch: @Composable () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        swatch()
        Spacer(Modifier.width(6.dp))
        Text(text, style = AppType.Caption, color = AppColors.Muted, maxLines = 1)
    }
}

@Composable
private fun Swatch(color: Color, outline: Boolean = false) {
    Box(
        Modifier.size(10.dp).clip(RoundedCornerShape(3.dp)).background(color)
            .then(if (outline) Modifier.border(1.dp, Color(0xFF444444), RoundedCornerShape(3.dp)) else Modifier),
    )
}

/** Штриховка «запаса системы», как в макете. */
@Composable
private fun Hatch(modifier: Modifier) {
    // штрихи наклонные и выходят за края: без обрезки они ложились на соседнюю часть полосы
    Canvas(modifier.clipToBounds().background(FreeColor)) {
        val step = 6.dp.toPx()
        var x = -size.height
        while (x < size.width) {
            drawLine(Color(0xFF4A4A4A), Offset(x, size.height), Offset(x + size.height, 0f), strokeWidth = 2.dp.toPx())
            x += step
        }
    }
}
