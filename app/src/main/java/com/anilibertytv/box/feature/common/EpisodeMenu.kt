package com.anilibertytv.box.feature.common

import androidx.tv.material3.LocalContentColor
import androidx.compose.foundation.layout.Column
import com.anilibertytv.box.feature.download.downloadText
import com.anilibertytv.box.feature.download.downloadOf
import com.anilibertytv.box.feature.download.DownloadMenuRows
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Icon
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import com.anilibertytv.box.R
import com.anilibertytv.box.core.designsystem.AppColors
import com.anilibertytv.box.core.designsystem.AppIcons
import com.anilibertytv.box.core.designsystem.AppType
import com.anilibertytv.box.core.designsystem.requestFocusAfterFrame
import com.anilibertytv.box.core.designsystem.rememberInteractions
import com.anilibertytv.shared.model.EpisodeDto
import com.anilibertytv.shared.model.ReleaseDto

/** Что делать с эпизодом из меню (долгое OK, §4.4). */
data class EpisodeMenuActions(
    val playFromStart: (EpisodeDto) -> Unit = {},
    val setWatched: (EpisodeDto, Boolean) -> Unit = { _, _ -> },
    val remove: (EpisodeDto) -> Unit = {},
    val resetRelease: () -> Unit = {},
)

/**
 * Меню эпизода (макет 09): «Смотреть с начала», «Не просмотрено» / «Отметить просмотренным»,
 * «Удалить из истории» (если есть прогресс), «Сбросить прогресс» всего релиза — с подтверждением.
 */
@Composable
fun EpisodeMenu(
    release: ReleaseDto,
    episode: EpisodeDto,
    watched: Boolean,
    hasProgress: Boolean,
    actions: EpisodeMenuActions,
    onClose: () -> Unit,
    synced: Boolean = true,
) {
    var confirm by remember { mutableStateOf(false) }
    val focus = remember { FocusRequester() }
    val download = downloadOf(episode.id)
    val subtitle = listOfNotNull(
        episode.name?.takeIf { it.isNotBlank() },
        if (watched) stringResource(R.string.episode_menu_watched) else null,
        download?.let { downloadText(it, quality = true) },
    ).joinToString(" · ").ifEmpty { null }
    SideSheet(
        title = stringResource(R.string.episode_n, episode.number),
        onClose = onClose,
        footer = if (!synced) null else { { Text(stringResource(R.string.episode_menu_hint), style = AppType.Caption, color = AppColors.Faint, modifier = Modifier.padding(horizontal = 14.dp)) } },
    ) {
        if (subtitle != null) {
            Text(subtitle, style = AppType.Body, color = AppColors.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(14.dp))
        }
        MenuRow(AppIcons.Play, stringResource(R.string.episode_menu_from_start), { actions.playFromStart(episode); onClose() })
        MenuRow(
            AppIcons.Eye,
            stringResource(if (watched) R.string.episode_menu_unwatched else R.string.episode_menu_mark_watched),
            { actions.setWatched(episode, !watched); onClose() },
            Modifier.focusRequester(focus),
        )
        // скачать или удалить с приставки (§5.6)
        DownloadMenuRows(release, episode, onClose)
        if (hasProgress) MenuRow(AppIcons.History, stringResource(R.string.episode_menu_remove), { actions.remove(episode); onClose() })
        MenuRow(AppIcons.Refresh, stringResource(R.string.episode_menu_reset), { confirm = true }, tint = AppColors.BrandSoft)
        LaunchedEffect(Unit) { focus.requestFocusAfterFrame() }
    }
    if (confirm) {
        ConfirmDialog(
            title = stringResource(R.string.episode_menu_reset_title),
            text = stringResource(if (synced) R.string.episode_menu_reset_text else R.string.episode_menu_reset_text_local, release.name.main),
            confirm = stringResource(R.string.episode_menu_reset_confirm),
            dismiss = stringResource(R.string.action_cancel),
            onConfirm = { confirm = false; actions.resetRelease(); onClose() },
            onDismiss = { confirm = false },
        )
    }
}

@Composable
internal fun MenuRow(icon: ImageVector, title: String, onClick: () -> Unit, modifier: Modifier = Modifier, tint: Color? = null, text: String? = null) {
    Surface(
        interactionSource = rememberInteractions(),
        onClick = onClick,
        modifier = modifier.fillMaxWidth().heightIn(min = 52.dp),
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(12.dp)),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1f),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = Color.Transparent,
            contentColor = tint ?: AppColors.Text,
            focusedContainerColor = AppColors.Text,
            focusedContentColor = AppColors.Bg,
        ),
    ) {
        Row(Modifier.heightIn(min = 52.dp).padding(horizontal = 14.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(22.dp))
            Spacer(Modifier.width(16.dp))
            Column {
                Text(title, style = AppType.BodyL, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (text != null) Text(text, style = AppType.Caption, color = LocalContentColor.current.copy(alpha = 0.7f), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
    Spacer(Modifier.height(4.dp))
}
