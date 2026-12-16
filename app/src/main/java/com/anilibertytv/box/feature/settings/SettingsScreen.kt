package com.anilibertytv.box.feature.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Icon
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import com.anilibertytv.box.BuildConfig
import com.anilibertytv.box.core.datastore.Overscan
import com.anilibertytv.box.core.designsystem.AppColors
import com.anilibertytv.box.navigation.RootViewModel
import com.anilibertytv.box.core.designsystem.AppDimens
import com.anilibertytv.box.core.designsystem.AppIcons
import com.anilibertytv.box.core.designsystem.AppLogoBadge
import com.anilibertytv.box.core.designsystem.AppType
import com.anilibertytv.box.core.designsystem.NewDot
import com.anilibertytv.box.core.designsystem.RowTrailing
import com.anilibertytv.box.core.designsystem.SectionHeader
import com.anilibertytv.box.core.designsystem.SettingsRow
import com.anilibertytv.box.core.update.UpdateSettings
import com.anilibertytv.box.core.update.UpdateState
import com.anilibertytv.box.core.update.hasNewVersion
import com.anilibertytv.box.feature.update.NotesList
import com.anilibertytv.box.feature.update.UpdateActions
import com.anilibertytv.box.feature.update.UpdateCard
import com.anilibertytv.box.feature.update.UpdateViewModel
import com.anilibertytv.shared.update.UpdateChannel
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel

/** Разделы настроек (PLAN §7.5). На этапе 0 работает «О приложении», остальные — на этапе 5. */
enum class SettingsSection(val title: String, val icon: ImageVector, val stage: Int) {
    Account("Аккаунт", AppIcons.User, 4),
    Ads("Реклама", AppIcons.Star, 4),
    Player("Плеер", AppIcons.Play, 5),
    Skips("Опенинги и эндинги", AppIcons.Skip, 5),
    Autoplay("Автовоспроизведение", AppIcons.Next, 5),
    HomePage("Главная страница", AppIcons.Home, 5),
    Interface("Интерфейс", AppIcons.Settings, 1),
    Network("Сеть и зеркала", AppIcons.Globe, 5),
    Storage("Память и кэш", AppIcons.Catalog, 5),
    About("О приложении", AppIcons.Info, 0),
}

@Composable
fun SettingsScreen(onOverscan: () -> Unit = {}, vm: UpdateViewModel = hiltViewModel(), root: RootViewModel = hiltViewModel()) {
    val overscan by root.saved.collectAsStateWithLifecycle()
    val state by vm.state.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    val m = vm.manager
    SettingsContent(
        update = state,
        settings = settings,
        installable = m.installable,
        actions = UpdateActions(
            check = m::checkNow, download = m::download, cancel = m::cancelDownload,
            install = m::install, skip = { m.skipCurrent() },
        ),
        onAutoCheck = { m.setAutoCheck(it) },
        onAutoDownload = { m.setAutoDownload(it) },
        onChannel = { m.setChannel(it) },
        overscan = overscan,
        onOverscan = onOverscan,
    )
}

@Composable
fun SettingsContent(
    update: UpdateState,
    settings: UpdateSettings,
    installable: Boolean,
    actions: UpdateActions,
    onAutoCheck: (Boolean) -> Unit,
    onAutoDownload: (Boolean) -> Unit,
    onChannel: (UpdateChannel) -> Unit,
    initial: SettingsSection = SettingsSection.About,
    overscan: Overscan = Overscan.None,
    onOverscan: () -> Unit = {},
) {
    var section by rememberSaveable { mutableStateOf(initial) }
    var showNotes by rememberSaveable { mutableStateOf(false) }
    Row(Modifier.fillMaxSize().padding(start = AppDimens.SafeH, top = AppDimens.SafeV, end = AppDimens.SafeH)) {
        // левая колонка: разделы; фокус на разделе сразу показывает его справа
        Column(Modifier.width(300.dp).fillMaxHeight()) {
            Text("Настройки", style = AppType.H1, maxLines = 1)
            Spacer(Modifier.height(14.dp))
            LazyColumn(Modifier.focusGroup(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                items(SettingsSection.entries) { s ->
                    SectionItem(s, selected = s == section, dot = s == SettingsSection.About && update.hasNewVersion) { section = s }
                }
            }
        }
        Spacer(Modifier.width(30.dp))
        Box(Modifier.weight(1f).fillMaxHeight()) {
            if (section == SettingsSection.About) {
                AboutPane(update, settings, installable, actions.copyWith(showNotes = { showNotes = true }), onAutoCheck, onAutoDownload, onChannel)
            } else if (section == SettingsSection.Interface) {
                InterfacePane(overscan, onOverscan)
            } else {
                Column {
                    Text(section.title, style = AppType.H2)
                    Spacer(Modifier.height(8.dp))
                    Text("Раздел появится на этапе ${section.stage}", style = AppType.BodyL, color = AppColors.Muted)
                }
            }
        }
    }
    if (showNotes) {
        val info = (update as? UpdateState.Ready)?.info ?: (update as? UpdateState.Available)?.info
        if (info != null) NotesOverlay(info.versionName, info.notes) { showNotes = false } else showNotes = false
    }
}

private fun UpdateActions.copyWith(showNotes: () -> Unit) =
    UpdateActions(check, download, cancel, install, showNotes, skip)

@Composable
private fun SectionItem(s: SettingsSection, selected: Boolean, dot: Boolean, onFocus: () -> Unit) {
    Surface(
        onClick = onFocus,
        modifier = Modifier.fillMaxWidth().height(42.dp).onFocusChanged { if (it.isFocused) onFocus() },
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(9.dp)),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1f),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = if (selected) Color.White.copy(alpha = 0.08f) else Color.Transparent,
            contentColor = if (selected) AppColors.Text else Color(0xFFEDEDED),
            focusedContainerColor = AppColors.Text,
            focusedContentColor = AppColors.Bg,
        ),
    ) {
        Row(Modifier.fillMaxSize().padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(s.icon, contentDescription = null, modifier = Modifier.size(20.dp), tint = if (selected) AppColors.Brand else androidx.tv.material3.LocalContentColor.current)
            Spacer(Modifier.width(12.dp))
            Text(s.title, style = AppType.Label, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            if (dot) NewDot(ring = Color.Transparent)
            if (selected) Icon(AppIcons.ChevronRight, contentDescription = null, modifier = Modifier.size(16.dp))
        }
    }
}

/** «Интерфейс» (макет 27): на этапе 1 — «Поля экрана», остальное — на этапе 5. */
@Composable
private fun InterfacePane(overscan: Overscan, onOverscan: () -> Unit) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = AppDimens.SafeV)) {
        Text("Интерфейс", style = AppType.H2)
        Spacer(Modifier.height(8.dp))
        SettingsRow(
            "Поля экрана",
            "Если телевизор обрезает края картинки, отодвиньте интерфейс от краёв",
            RowTrailing.Value("${overscan.label} · ${overscan.percent}"),
            onOverscan,
        )
        Spacer(Modifier.height(12.dp))
        Text("Остальные настройки раздела появятся на этапе 5", style = AppType.Body, color = AppColors.Muted)
    }
}

/** «О приложении» (макет 38). */
@Composable
private fun AboutPane(
    update: UpdateState,
    settings: UpdateSettings,
    installable: Boolean,
    actions: UpdateActions,
    onAutoCheck: (Boolean) -> Unit,
    onAutoDownload: (Boolean) -> Unit,
    onChannel: (UpdateChannel) -> Unit,
) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = AppDimens.SafeV)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            AppLogoBadge(size = 46.dp)
            Spacer(Modifier.width(13.dp))
            Column {
                Text("AniLiberty для Android TV", style = AppType.H2, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text("Версия ${BuildConfig.VERSION_NAME} · неофициальный клиент aniliberty.top", style = AppType.Caption, color = AppColors.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        Spacer(Modifier.height(13.dp))
        UpdateCard(update, settings.channel, installable, actions)
        SectionHeader("Обновления")
        SettingsRow("Проверять автоматически", "При запуске и раз в 12 часов, если есть интернет", RowTrailing.Toggle(settings.autoCheck), { onAutoCheck(!settings.autoCheck) })
        SettingsRow("Скачивать автоматически", "Заранее, в фоне; установка — только с вашего согласия", RowTrailing.Toggle(settings.autoDownload), { onAutoDownload(!settings.autoDownload) })
        val stable = settings.channel == UpdateChannel.Stable
        SettingsRow(
            "Канал обновлений",
            if (stable) "Стабильные — проверенные версии" else "Тестовые — новые функции раньше, возможны ошибки",
            RowTrailing.Value(if (stable) "Стабильные" else "Тестовые"),
            { onChannel(if (stable) UpdateChannel.Beta else UpdateChannel.Stable) },
        )
    }
}

/** «Что нового» из настроек. Назад или OK закрывает. */
@Composable
private fun NotesOverlay(version: String, notes: List<String>, onClose: () -> Unit) {
    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.6f)), contentAlignment = Alignment.Center) {
        Column(
            Modifier
                .width(480.dp)
                .background(AppColors.Surface, RoundedCornerShape(AppDimens.RadiusPanel))
                .padding(24.dp),
        ) {
            Text("Версия $version", style = AppType.H2)
            NotesList(notes, Modifier.padding(top = 12.dp))
            Spacer(Modifier.height(16.dp))
            com.anilibertytv.box.core.designsystem.AppButton("Закрыть", onClose, Modifier.focusOnStart())
        }
    }
    androidx.activity.compose.BackHandler(onBack = onClose)
}

@Composable
private fun Modifier.focusOnStart(): Modifier {
    val r = androidx.compose.runtime.remember { androidx.compose.ui.focus.FocusRequester() }
    androidx.compose.runtime.LaunchedEffect(Unit) { r.requestFocus() }
    return this.then(Modifier.focusRequester(r))
}
