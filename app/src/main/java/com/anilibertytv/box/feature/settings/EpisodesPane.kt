package com.anilibertytv.box.feature.settings

import com.anilibertytv.shared.player.Quality
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Icon
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import com.anilibertytv.box.R
import com.anilibertytv.box.core.designsystem.AppButton
import com.anilibertytv.box.core.designsystem.AppColors
import com.anilibertytv.box.core.designsystem.AppIcons
import com.anilibertytv.box.core.designsystem.AppType
import com.anilibertytv.box.core.designsystem.DeferredImage
import com.anilibertytv.box.core.designsystem.RowTrailing
import com.anilibertytv.box.core.designsystem.SectionHeader
import com.anilibertytv.box.core.designsystem.SettingsRow
import com.anilibertytv.box.core.designsystem.requestFocusAfterFrame
import com.anilibertytv.box.core.designsystem.rememberInteractions
import com.anilibertytv.shared.image.ImageUrlResolver
import com.anilibertytv.box.feature.common.ConfirmDialog
import com.anilibertytv.box.feature.common.SideSheet
import com.anilibertytv.shared.prefetch.PrefetchBlock
import com.anilibertytv.shared.prefetch.PrefetchCapacity
import com.anilibertytv.shared.prefetch.PrefetchMode
import com.anilibertytv.shared.prefetch.PrefetchRules
import com.anilibertytv.shared.prefetch.PrefetchSpace
import com.anilibertytv.shared.storage.StorageMath

/** «Серии заранее» в «Память и кэш» (§5.5, макеты 35–37). */
@Immutable
data class PrefetchUi(
    val mode: PrefetchMode = PrefetchMode.Both,
    /** null — «Авто». */
    val manual: Long? = null,
    val limit: Long = 0,
    val available: Long = 0,
    val perEpisode: Long = PrefetchSpace.upper(1080),
    val height: Int = 1080,
    val capacity: PrefetchCapacity = PrefetchCapacity.Full,
    val items: List<PrefetchItem> = emptyList(),
    /** Сейчас занято сериями. */
    val used: Long = 0,
)

/** «Качество загрузки» (§5.6): [chosen] null — «Как в плеере», тогда [player]; [sizes] — сколько весит обычная серия. */
@Immutable
data class DownloadQualityUi(
    val chosen: Quality? = null,
    val player: Quality = Quality.P1080,
    val sizes: Map<Quality, Long> = Quality.entries.associateWith { PrefetchSpace.upper(it.height) },
) {
    fun size(q: Quality?): String = StorageMath.format(sizes[q ?: player] ?: PrefetchSpace.upper((q ?: player).height))
}

/** Аниме со скачанными сериями: «Ночь дурака · эп. 5 и 6 · 1080p · смотрели сегодня». */
@Immutable
data class PrefetchItem(
    val id: Int,
    val name: String,
    val poster: String?,
    val episodes: List<String>,
    val height: Int,
    val bytes: Long,
    val lastWatchedMs: Long,
    /** Есть недокачанная серия: сколько процентов на диске. */
    val partial: Int? = null,
)

@Composable
internal fun EpisodesSection(state: StorageState, actions: StorageActions, now: Long = System.currentTimeMillis()) {
    val p = state.prefetch
    var sheet by rememberSaveable { mutableStateOf<String?>(null) }
    var confirmClear by rememberSaveable { mutableStateOf(false) }
    val off = p.capacity as? PrefetchCapacity.Off
    // строка или кнопка в фокусе сейчас исчезнет — фокус заранее уходит на соседнюю, а не в разделы
    val modeFocus = remember { FocusRequester() }
    val limitFocus = remember { FocusRequester() }
    val cacheFocus = remember { FocusRequester() }
    val rowFocus = remember(p.items.map { it.id }) { p.items.associate { it.id to FocusRequester() } }
    fun remove(i: Int) {
        val near = p.items.getOrNull(i + 1) ?: p.items.getOrNull(i - 1)
        runCatching { (near?.let { rowFocus[it.id] } ?: limitFocus).requestFocus() }
        actions.removeAnime(p.items[i].id)
    }
    // «Проверить снова»: место нашлось — карточки с кнопкой больше нет, фокус на строку под ней
    val rechecking = remember { booleanArrayOf(false) }
    LaunchedEffect(state) {
        if (rechecking[0] && off == null) modeFocus.requestFocusAfterFrame()
        rechecking[0] = false
    }
    if (state.loaded && off != null) {
        Spacer(Modifier.height(16.dp))
        LowSpaceCard(off, state, onRecheck = { rechecking[0] = true; actions.load() })
    }
    SectionHeader(stringResource(R.string.pref_saved))
    SettingsRow(
        stringResource(R.string.download_title),
        stringResource(if (state.saved > 0) R.string.pref_saved_text else R.string.pref_saved_none),
        RowTrailing.Value(if (state.saved > 0) "${com.anilibertytv.box.core.util.Format.episodes(androidx.compose.ui.platform.LocalResources.current, state.saved)} · ${StorageMath.format(state.savedBytes)}" else "—"),
        actions::openDownloads,
        enabled = state.saved > 0,
    )
    SettingsRow(
        stringResource(R.string.pref_download_quality),
        stringResource(R.string.pref_download_quality_text, state.download.size(state.download.chosen)),
        RowTrailing.Value(qualityLabel(state.download, state.download.chosen)),
        { sheet = "quality" },
    )
    SectionHeader(stringResource(R.string.pref_prefetch))
    val q = "${p.height}p"
    SettingsRow(
        stringResource(R.string.pref_prefetch_mode),
        when {
            off != null -> stringResource(R.string.pref_prefetch_mode_off_text)
            p.mode == PrefetchMode.Both && p.capacity == PrefetchCapacity.OnlyCurrent -> stringResource(R.string.pref_prefetch_only_current_text)
            else -> stringResource(modeText(p.mode))
        },
        RowTrailing.Value(if (off != null) stringResource(R.string.pref_prefetch_unavailable) else stringResource(modeLabel(p.mode))),
        { sheet = "mode" },
        modifier = Modifier.focusRequester(modeFocus),
        enabled = off == null,
    )
    SettingsRow(
        stringResource(R.string.pref_prefetch_limit),
        if (off != null) stringResource(R.string.pref_prefetch_limit_none)
        else stringResource(R.string.pref_prefetch_limit_text, q, StorageMath.format(p.perEpisode)),
        RowTrailing.Value(
            when {
                off != null -> "—"
                p.manual == null -> stringResource(R.string.pref_prefetch_auto_value, StorageMath.format(p.limit))
                else -> StorageMath.format(p.limit)
            },
        ),
        { sheet = "limit" },
        modifier = Modifier.focusRequester(limitFocus),
        enabled = off == null,
    )
    if (p.items.isNotEmpty()) {
        SectionHeader(stringResource(R.string.pref_prefetch_loaded, StorageMath.format(p.used), StorageMath.format(p.limit)))
        p.items.forEachIndexed { i, item -> key(item.id) { DownloadedRow(item, now, Modifier.focusRequester(rowFocus.getValue(item.id))) { remove(i) } } }
    }
    Spacer(Modifier.height(16.dp))
    FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (p.items.isNotEmpty()) AppButton(stringResource(R.string.pref_prefetch_clear_all), onClick = { confirmClear = true }, icon = AppIcons.Trash)
        AppButton(
            if (state.clearing) stringResource(R.string.pref_cache_clearing)
            else stringResource(R.string.pref_cache_button, if (state.loaded) StorageMath.format(state.cache) else "…"),
            onClick = actions::clearCache,
            modifier = Modifier.focusRequester(cacheFocus),
            icon = if (p.items.isEmpty()) AppIcons.Trash else null,
        )
    }
    Spacer(Modifier.height(10.dp))
    Text(stringResource(R.string.pref_cache_text), style = AppType.Caption, color = AppColors.Faint)

    when (sheet) {
        "mode" -> OptionsSheet(
            title = stringResource(R.string.pref_prefetch_mode),
            options = PrefetchMode.entries,
            selected = p.mode,
            label = { stringResource(modeLabel(it)) },
            text = { stringResource(modeText(it)) },
            onPick = { actions.setPrefetchMode(it); sheet = null },
            onClose = { sheet = null },
        )
        "quality" -> OptionsSheet(
            title = stringResource(R.string.pref_download_quality),
            options = listOf<Quality?>(null) + Quality.entries,
            selected = state.download.chosen,
            label = { qualityLabel(state.download, it) },
            text = {
                val size = stringResource(R.string.download_size, state.download.size(it))
                if (it == null) stringResource(R.string.pref_download_quality_player_text, size) else size
            },
            onPick = { actions.setDownloadQuality(it); sheet = null },
            onClose = { sheet = null },
            footer = stringResource(R.string.pref_download_quality_note),
        )
        "limit" -> LimitSheet(p, onPick = { actions.setPrefetchLimit(it); sheet = null }, onClose = { sheet = null })
    }
    if (confirmClear) {
        ConfirmDialog(
            title = stringResource(R.string.pref_prefetch_clear_title),
            text = stringResource(R.string.pref_prefetch_clear_text, StorageMath.format(p.used)),
            confirm = stringResource(R.string.pref_prefetch_clear_confirm),
            dismiss = stringResource(R.string.action_cancel),
            onConfirm = { confirmClear = false; runCatching { cacheFocus.requestFocus() }; actions.clearEpisodes() },
            onDismiss = { confirmClear = false },
        )
    }
}

/** «Как в плеере · 1080p» или само качество. */
@Composable
private fun qualityLabel(d: DownloadQualityUi, q: Quality?): String = q?.label ?: stringResource(R.string.pref_download_quality_player, d.player.label)

private fun modeLabel(m: PrefetchMode) = when (m) {
    PrefetchMode.Both -> R.string.pref_prefetch_both
    PrefetchMode.Current -> R.string.pref_prefetch_current
    PrefetchMode.Off -> R.string.pref_prefetch_off
}

private fun modeText(m: PrefetchMode) = when (m) {
    PrefetchMode.Both -> R.string.pref_prefetch_both_text
    PrefetchMode.Current -> R.string.pref_prefetch_current_text
    PrefetchMode.Off -> R.string.pref_prefetch_off_text
}

/** Макет 37: места не хватает — что не так и «Проверить снова». */
@Composable
private fun LowSpaceCard(off: PrefetchCapacity.Off, state: StorageState, onRecheck: () -> Unit) {
    val shape = RoundedCornerShape(14.dp)
    Row(
        Modifier.fillMaxWidth().clip(shape).background(AppColors.Warning.copy(alpha = 0.08f))
            .border(1.dp, AppColors.Warning.copy(alpha = 0.5f), shape).padding(18.dp),
    ) {
        Icon(AppIcons.Alert, contentDescription = null, tint = AppColors.Warning, modifier = Modifier.size(26.dp))
        Spacer(Modifier.width(14.dp))
        Column {
            Text(stringResource(R.string.pref_prefetch_off_title), style = AppType.BodyStrong)
            Spacer(Modifier.height(4.dp))
            val p = state.prefetch
            val text = when (off.reason) {
                PrefetchBlock.SmallDevice -> stringResource(R.string.pref_prefetch_small_device, StorageMath.format(state.total))
                PrefetchBlock.LowRam -> stringResource(R.string.pref_prefetch_low_ram)
                PrefetchBlock.NoSpace -> stringResource(
                    R.string.pref_prefetch_no_space,
                    StorageMath.format(state.free), StorageMath.format(off.need),
                    StorageMath.format(StorageMath.reserve(state.total)), StorageMath.format(p.perEpisode), "${p.height}p",
                )
            }
            Text(text, style = AppType.Body, color = AppColors.Muted)
            if (off.reason == PrefetchBlock.NoSpace) {
                Spacer(Modifier.height(12.dp))
                AppButton(stringResource(R.string.pref_prefetch_recheck), onClick = onRecheck, icon = AppIcons.Refresh)
            }
        }
    }
}

@Composable
private fun DownloadedRow(item: PrefetchItem, now: Long, modifier: Modifier, onDelete: () -> Unit) {
    Surface(
        interactionSource = rememberInteractions(),
        onClick = onDelete,
        modifier = modifier.fillMaxWidth().heightIn(min = 60.dp),
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(9.dp)),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1f),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = androidx.compose.ui.graphics.Color.Transparent,
            contentColor = AppColors.Text,
            focusedContainerColor = AppColors.Text,
            focusedContentColor = AppColors.Bg,
        ),
    ) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(width = 34.dp, height = 48.dp).clip(RoundedCornerShape(5.dp)).background(AppColors.Card)) {
                DeferredImage(ImageUrlResolver.resolve(item.poster), Modifier.size(width = 34.dp, height = 48.dp))
            }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(item.name, style = AppType.BodyStrong, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(details(item, now), style = AppType.Caption, color = androidx.tv.material3.LocalContentColor.current.copy(alpha = 0.7f), maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            Spacer(Modifier.width(12.dp))
            Text(StorageMath.format(item.bytes), style = AppType.BodyStrong, maxLines = 1)
            Spacer(Modifier.width(12.dp))
            Icon(AppIcons.Trash, contentDescription = stringResource(R.string.pref_prefetch_delete, item.name), modifier = Modifier.size(20.dp))
        }
    }
}

@Composable
private fun details(item: PrefetchItem, now: Long): String {
    val eps = when (item.episodes.size) {
        0 -> ""
        1 -> stringResource(R.string.pref_prefetch_ep_one, item.episodes[0])
        else -> stringResource(R.string.pref_prefetch_ep_two, item.episodes.dropLast(1).joinToString(", "), item.episodes.last())
    }
    val part = item.partial?.let { stringResource(R.string.pref_prefetch_partial, it) }
    val days = ((now - item.lastWatchedMs) / DAY).toInt().coerceAtLeast(0)
    val watched = when (days) {
        0 -> stringResource(R.string.pref_prefetch_today)
        1 -> stringResource(R.string.pref_prefetch_yesterday)
        else -> pluralStringResource(R.plurals.pref_prefetch_days_ago, days, days)
    }
    val left = ((PrefetchRules.STALE_MS - (now - item.lastWatchedMs)) / DAY + 1).toInt().coerceAtLeast(1)
    val delete = if (days >= 1) pluralStringResource(R.plurals.pref_prefetch_deletes_in, left, left) else null
    return listOfNotNull(listOfNotNull(eps.takeIf { it.isNotEmpty() }, part).joinToString(", "), "${item.height}p", watched, delete).joinToString(" · ")
}

private const val DAY = 24 * 60 * 60_000L

/** Макет 36: «Авто» и 1 / 2 / 5 / 10 / 15… ГБ; не помещающийся вариант — серым с пояснением. */
@Composable
private fun LimitSheet(p: PrefetchUi, onPick: (Long?) -> Unit, onClose: () -> Unit) {
    val focus = remember { FocusRequester() }
    val q = "${p.height}p"
    SideSheet(stringResource(R.string.pref_prefetch_limit), onClose, width = 600.dp) {
        Text(
            stringResource(R.string.pref_prefetch_limit_sheet, StorageMath.format(p.available), StorageMath.format(PrefetchSpace.auto(p.available))),
            style = AppType.Body, color = AppColors.Muted, modifier = Modifier.padding(horizontal = 16.dp),
        )
        Spacer(Modifier.height(12.dp))
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            val auto = PrefetchSpace.auto(p.available)
            val choices = PrefetchSpace.choices(p.available)
            // выбранного вручную варианта уже нет в списке (места стало меньше) — фокус на «Авто»
            val autoFocused = p.manual == null || choices.none { it.first == p.manual && it.second }
            SettingsRow(
                stringResource(R.string.pref_prefetch_auto_value, StorageMath.format(auto)),
                fitText(auto, p.perEpisode, q) + " · " + stringResource(R.string.pref_prefetch_auto_suffix),
                RowTrailing.Check(p.manual == null), { onPick(null) },
                modifier = if (autoFocused) Modifier.focusRequester(focus) else Modifier,
            )
            choices.forEachIndexed { i, (bytes, fits) ->
                val max = fits && choices.getOrNull(i + 1)?.second != true
                SettingsRow(
                    StorageMath.format(bytes),
                    when {
                        !fits -> stringResource(R.string.pref_prefetch_too_big, StorageMath.format(p.available))
                        max -> stringResource(R.string.pref_prefetch_max)
                        else -> fitText(bytes, p.perEpisode, q)
                    },
                    RowTrailing.Check(p.manual == bytes), { onPick(bytes) },
                    modifier = if (!autoFocused && p.manual == bytes) Modifier.focusRequester(focus) else Modifier,
                    enabled = fits,
                )
            }
        }
        LaunchedEffect(Unit) { focus.requestFocusAfterFrame() }
    }
}

@Composable
private fun fitText(limit: Long, perEpisode: Long, q: String): String = when (val f = PrefetchSpace.fits(limit, perEpisode)) {
    is PrefetchSpace.Fit.Anime -> pluralStringResource(R.plurals.pref_prefetch_fit_anime, f.count, f.count, q)
    PrefetchSpace.Fit.OneEpisode -> stringResource(R.string.pref_prefetch_fit_one, q)
    PrefetchSpace.Fit.None -> stringResource(R.string.pref_prefetch_fit_none, q)
}
