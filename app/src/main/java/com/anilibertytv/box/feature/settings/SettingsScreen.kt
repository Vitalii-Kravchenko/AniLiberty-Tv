package com.anilibertytv.box.feature.settings

import androidx.compose.runtime.Immutable
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.widthIn
import com.anilibertytv.box.core.account.Session
import com.anilibertytv.box.core.designsystem.followFocus
import com.anilibertytv.box.core.designsystem.AppButton
import com.anilibertytv.box.feature.account.AccountHost
import com.anilibertytv.box.feature.account.AccountPaneActions
import com.anilibertytv.box.feature.account.AccountPaneState
import com.anilibertytv.box.feature.account.AccountRows
import com.anilibertytv.box.feature.account.AccountSettingsViewModel
import com.anilibertytv.box.feature.account.NoAccountActions
import com.anilibertytv.box.feature.account.adToggleItems
import com.anilibertytv.box.feature.account.rememberSessionsFocus
import com.anilibertytv.box.feature.account.sessionItems
import com.anilibertytv.box.feature.account.sessionsHeader
import com.anilibertytv.box.feature.common.ConfirmDialog
import com.anilibertytv.box.feature.profile.ProfileAvatar
import com.anilibertytv.shared.account.ProfileDto
import androidx.compose.ui.focus.focusRestorer
import com.anilibertytv.box.core.designsystem.OnScreenReturn
import com.anilibertytv.box.core.designsystem.requestFocusAfterFrame
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import com.anilibertytv.box.navigation.RailItem
import com.anilibertytv.box.navigation.OnPageStart
import androidx.annotation.StringRes
import com.anilibertytv.box.R
import androidx.compose.ui.res.stringResource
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
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.res.pluralStringResource
import kotlinx.coroutines.delay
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
import com.anilibertytv.box.core.designsystem.AnimationMode
import com.anilibertytv.box.core.designsystem.AnimationSettings
import com.anilibertytv.box.feature.common.SideSheet
import androidx.compose.runtime.LaunchedEffect
import com.anilibertytv.box.core.designsystem.AppColors
import com.anilibertytv.box.navigation.RootViewModel
import com.anilibertytv.box.core.designsystem.AppDimens
import com.anilibertytv.box.core.designsystem.AppIcons
import com.anilibertytv.box.core.designsystem.AppLogoBadge
import com.anilibertytv.box.core.designsystem.AppType
import com.anilibertytv.box.core.designsystem.edgeKeys
import com.anilibertytv.box.core.designsystem.NewDot
import com.anilibertytv.box.core.designsystem.RowTrailing
import com.anilibertytv.box.core.designsystem.SectionHeader
import com.anilibertytv.box.core.designsystem.SettingsRow
import com.anilibertytv.box.core.designsystem.rememberInteractions
import com.anilibertytv.box.core.update.UpdateSettings
import com.anilibertytv.box.core.update.UpdateState
import com.anilibertytv.box.core.update.hasNewVersion
import com.anilibertytv.box.feature.update.NotesList
import com.anilibertytv.box.feature.update.notesKeys
import com.anilibertytv.box.feature.update.UpdateActions
import com.anilibertytv.box.feature.update.UpdateCard
import com.anilibertytv.box.feature.update.UpdateViewModel
import com.anilibertytv.shared.update.UpdateChannel
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel

/** Разделы настроек (PLAN §7.5). На этапе 0 работает «О приложении», остальные — на этапе 5. */
enum class SettingsSection(@StringRes val title: Int, val icon: ImageVector) {
    Account(R.string.settings_account, AppIcons.User),
    Ads(R.string.settings_ads, AppIcons.Star),
    Player(R.string.settings_player, AppIcons.Play),
    Skips(R.string.settings_skips, AppIcons.Skip),
    Autoplay(R.string.settings_autoplay, AppIcons.Next),
    HomePage(R.string.settings_home, AppIcons.Home),
    Interface(R.string.settings_interface, AppIcons.Settings),
    Network(R.string.settings_network, AppIcons.Globe),
    Storage(R.string.settings_storage, AppIcons.Catalog),
    About(R.string.settings_about, AppIcons.Info),
}

@Composable
fun SettingsScreen(
    onOverscan: () -> Unit = {},
    onSaverPreview: () -> Unit = {},
    onTeam: () -> Unit = {},
    onLogin: () -> Unit = {},
    onDownloads: () -> Unit = {},
    /** Открыть сразу этот раздел (из окна «Место под серии занято»). */
    section: SettingsSection? = null,
    vm: UpdateViewModel = hiltViewModel(),
    root: RootViewModel = hiltViewModel(),
    accountVm: AccountSettingsViewModel = hiltViewModel(),
    prefsVm: AppPrefsViewModel = hiltViewModel(),
    networkVm: NetworkViewModel = hiltViewModel(),
    storageVm: StorageViewModel = hiltViewModel(),
    diagVm: DiagViewModel = hiltViewModel(),
) {
    val diag by diagVm.state.collectAsStateWithLifecycle()
    val network by networkVm.state.collectAsStateWithLifecycle()
    val storage by storageVm.state.collectAsStateWithLifecycle()
    val session by accountVm.state.collectAsStateWithLifecycle()
    val prefs by prefsVm.state.collectAsStateWithLifecycle()
    val overscan by root.saved.collectAsStateWithLifecycle()
    val animations by root.animations.collectAsStateWithLifecycle()
    val watchNext by root.watchNext.collectAsStateWithLifecycle()
    val tvChannel by root.tvChannel.collectAsStateWithLifecycle()
    val state by vm.state.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    val m = vm.manager
    // сессии грузит раздел «Аккаунт», когда его открыли, а не каждый вход в настройки
    AccountHost(accountVm, loadSessions = false) { pane, accountActions ->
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
        onSaverPreview = onSaverPreview,
        onTeam = onTeam,
        animations = animations,
        onAnimations = root::setAnimations,
        watchNext = watchNext,
        onWatchNext = root::setWatchNext,
        tvChannel = tvChannel,
        onTvChannel = root::setTvChannel,
        account = SettingsAccount(session is Session.User, (session as? Session.User)?.profile, pane),
        accountActions = accountActions,
        onLogin = onLogin,
        onSignOut = accountVm::signOut,
        prefs = prefs,
        prefsActions = prefsVm,
        network = network,
        networkActions = networkVm,
        storage = storage,
        storageActions = remember(storageVm) { object : StorageActions by storageVm { override fun openDownloads() = onDownloads() } },
        initial = section ?: SettingsSection.entries.first(),
        focusSection = section != null,
        diag = diag,
        diagActions = diagVm,
    )
    }
}

/** Что разделам «Аккаунт» и «Реклама» нужно знать об аккаунте. */
@Immutable
data class SettingsAccount(
    val signedIn: Boolean = false,
    val profile: ProfileDto? = null,
    val pane: AccountPaneState = AccountPaneState(),
)

@Composable
fun SettingsContent(
    update: UpdateState,
    settings: UpdateSettings,
    installable: Boolean,
    actions: UpdateActions,
    onAutoCheck: (Boolean) -> Unit,
    onAutoDownload: (Boolean) -> Unit,
    onChannel: (UpdateChannel) -> Unit,
    // открываемся с верха списка — так привычнее, чем с «О приложении»
    initial: SettingsSection = SettingsSection.entries.first(),
    overscan: Overscan = Overscan.None,
    onOverscan: () -> Unit = {},
    onSaverPreview: () -> Unit = {},
    onTeam: () -> Unit = {},
    animations: AnimationSettings = AnimationSettings(),
    onAnimations: (AnimationMode?) -> Unit = {},
    watchNext: Boolean? = null,
    onWatchNext: (Boolean) -> Unit = {},
    tvChannel: Boolean? = null,
    onTvChannel: (Boolean) -> Unit = {},
    account: SettingsAccount = SettingsAccount(),
    accountActions: AccountPaneActions = NoAccountActions,
    onLogin: () -> Unit = {},
    onSignOut: () -> Unit = {},
    prefs: PrefsState = PrefsState(),
    prefsActions: PrefsActions = NoPrefsActions,
    network: NetworkState = NetworkState(),
    networkActions: NetworkActions = NoNetworkActions,
    storage: StorageState = StorageState(),
    storageActions: StorageActions = NoStorageActions,
    diag: DiagState = DiagState(),
    diagActions: DiagActions = NoDiagActions,
    focusSection: Boolean = false,
) {
    var section by rememberSaveable { mutableStateOf(initial) }
    var showNotes by rememberSaveable { mutableStateOf(false) }
    // вернулись с «Команды AniLiberty» — фокус снова на её строку, а не в боковое меню
    var backFromTeam by rememberSaveable { mutableStateOf(false) }
    // «Настройки» выбраны в боковом меню (§4.2): фокус на открытый раздел
    val sectionFocus = remember { FocusRequester() }
    // → с раздела — на верхний пункт справа. Без этого Compose выбирал строку, ближайшую по высоте
    // к разделу, и с нижних разделов («О приложении») фокус попадал в середину или низ списка
    val paneFocus = remember { FocusRequester() }
    // в «О приложении» сверху шапка с версией, а первый нужный пункт — кнопка карточки обновления
    val aboutEntry = remember { FocusRequester() }
    fun enterPane(): Boolean =
        (section == SettingsSection.About && runCatching { aboutEntry.requestFocus() }.getOrDefault(false)) ||
            runCatching { paneFocus.requestFocus(FocusDirection.Down) }.getOrDefault(false)
    OnPageStart(RailItem.Settings) {
        sectionFocus.requestFocusAfterFrame()
    }
    if (focusSection) LaunchedEffect(Unit) { sectionFocus.requestFocusAfterFrame() }
    OnScreenReturn { if (!backFromTeam) sectionFocus.requestFocusAfterFrame() }
    Row(Modifier.fillMaxSize().padding(start = AppDimens.SafeH, top = AppDimens.SafeV, end = AppDimens.SafeH)) {
        // левая колонка: разделы; фокус на разделе сразу показывает его справа
        Column(Modifier.width(300.dp).fillMaxHeight()) {
            Text(stringResource(R.string.settings_title), style = AppType.H1, maxLines = 1)
            Spacer(Modifier.height(14.dp))
            // вход в список (→ из меню, ← из раздела) — всегда на открытый раздел, а не на ближайший по высоте
            LazyColumn(
                Modifier
                    .focusRestorer(sectionFocus)
                    .focusGroup()
                    .onPreviewKeyEvent {
                        it.type == KeyEventType.KeyDown && it.key == Key.DirectionRight && enterPane()
                    },
                verticalArrangement = Arrangement.spacedBy(2.dp)) {
                items(SettingsSection.entries) { s ->
                    SectionItem(
                        s, selected = s == section, dot = s == SettingsSection.About && update.hasNewVersion,
                        modifier = if (s == section) Modifier.focusRequester(sectionFocus) else Modifier,
                        // OK на разделе — как →: сразу к первому пункту справа
                        onClick = { section = s; enterPane() },
                    ) { section = s }
                }
            }
        }
        Spacer(Modifier.width(30.dp))
        Box(Modifier.weight(1f).fillMaxHeight().focusRequester(paneFocus).focusGroup()) {
            if (section == SettingsSection.About) {
                AboutPane(update, settings, installable, actions.copyWith(showNotes = { showNotes = true }), onAutoCheck, onAutoDownload, onChannel,
                    onTeam = { backFromTeam = true; onTeam() },
                    restoreTeam = backFromTeam,
                    onTeamRestored = { backFromTeam = false },
                    diag = diag,
                    diagActions = diagActions,
                    entry = aboutEntry,
                )
            } else if (section == SettingsSection.Account) {
                AccountPane(account, accountActions, onLogin, onSignOut)
            } else if (section == SettingsSection.Ads) {
                AdsPane(account, accountActions, onLogin)
            } else if (section == SettingsSection.Interface) {
                InterfacePane(overscan, onOverscan, onSaverPreview, animations, onAnimations, watchNext, onWatchNext, tvChannel, onTvChannel, prefs, prefsActions)
            } else if (section == SettingsSection.Player) {
                PlayerPane(prefs, prefsActions)
            } else if (section == SettingsSection.Skips) {
                SkipsPane(prefs, prefsActions)
            } else if (section == SettingsSection.Autoplay) {
                AutoplayPane(prefs, prefsActions)
            } else if (section == SettingsSection.HomePage) {
                HomePane(prefs, prefsActions, account.signedIn)
            } else if (section == SettingsSection.Network) {
                NetworkPane(network, networkActions)
            } else if (section == SettingsSection.Storage) {
                StoragePane(storage, storageActions)
            }
        }
    }
    if (showNotes) {
        val info = (update as? UpdateState.Ready)?.info ?: (update as? UpdateState.Available)?.info
        if (info != null) NotesOverlay(info.versionName, info.notes) { showNotes = false } else showNotes = false
    }
}

/** «Аккаунт» (§7.5): никнейм, логин, пароль, аватар, выход и сессии; гостю — «Войти». */
@Composable
private fun AccountPane(account: SettingsAccount, actions: AccountPaneActions, onLogin: () -> Unit, onSignOut: () -> Unit) {
    if (!account.signedIn) {
        GuestPane(stringResource(R.string.account_guest_title), stringResource(R.string.account_guest_text), onLogin)
        return
    }
    var confirm by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { actions.retrySessions() }
    val p = account.profile
    val list = rememberLazyListState()
    val sessionsFocus = rememberSessionsFocus(account.pane.sessions, list)
    LazyColumn(Modifier.fillMaxSize().edgeKeys(list), state = list, contentPadding = PaddingValues(bottom = AppDimens.SafeV)) {
        item(key = "who") {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(start = 16.dp, bottom = 8.dp)) {
                ProfileAvatar(p, 46.dp)
                Spacer(Modifier.width(13.dp))
                Column {
                    Text(p?.displayName?.ifEmpty { null } ?: stringResource(R.string.profile_loading), style = AppType.H2, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    p?.login?.let { Text(stringResource(R.string.profile_login, it), style = AppType.Caption, color = AppColors.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                }
            }
        }
        item(key = "rows") { AccountRows(p, actions::edit, onSignOut = { confirm = true }, rowFocus = actions::rowFocus) }
        item(key = "sessions-header") { SectionHeader(sessionsHeader(account.pane.sessions), Modifier.padding(start = 16.dp, top = 10.dp)) }
        sessionItems(account.pane.sessions, account.pane.closing, actions::askClose, actions::retrySessions, sessionsFocus)
    }
    if (confirm) {
        ConfirmDialog(
            title = stringResource(R.string.profile_logout_title),
            text = stringResource(R.string.profile_logout_text),
            confirm = stringResource(R.string.profile_logout),
            dismiss = stringResource(R.string.profile_logout_stay),
            onConfirm = { confirm = false; onSignOut() },
            onDismiss = { confirm = false },
        )
    }
}

/** «Реклама» (§7.6): три переключателя аккаунта, общие с сайтом; гостю — почему реклама всегда. */
@Composable
private fun AdsPane(account: SettingsAccount, actions: AccountPaneActions, onLogin: () -> Unit) {
    if (!account.signedIn) {
        GuestPane(stringResource(R.string.account_ads_guest_title), stringResource(R.string.account_ads_guest_text), onLogin)
        return
    }
    val list = rememberLazyListState()
    LazyColumn(Modifier.fillMaxSize().edgeKeys(list), state = list, contentPadding = PaddingValues(bottom = AppDimens.SafeV)) {
        item(key = "title") { Text(stringResource(R.string.settings_ads), style = AppType.H2, modifier = Modifier.padding(start = 16.dp, bottom = 8.dp)) }
        adToggleItems(account.profile, account.pane.ads, actions::toggleAd)
        item(key = "rule") {
            Text(
                stringResource(R.string.account_ads_rule),
                style = AppType.Caption,
                color = AppColors.Faint,
                modifier = Modifier.padding(start = 16.dp, top = 12.dp, end = 16.dp),
            )
        }
    }
}

@Composable
private fun GuestPane(title: String, text: String, onLogin: () -> Unit) {
    Column(Modifier.widthIn(max = 560.dp)) {
        Text(title, style = AppType.H2)
        Spacer(Modifier.height(8.dp))
        Text(text, style = AppType.BodyL, color = AppColors.Muted)
        Spacer(Modifier.height(18.dp))
        AppButton(stringResource(R.string.rail_login), onLogin, icon = AppIcons.User, primary = true)
    }
}

private fun UpdateActions.copyWith(showNotes: () -> Unit) =
    UpdateActions(check, download, cancel, install, showNotes, skip)

@Composable
private fun SectionItem(s: SettingsSection, selected: Boolean, dot: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit = {}, onFocus: () -> Unit) {
    Surface(
        interactionSource = rememberInteractions(),
        onClick = onClick,
        modifier = modifier.fillMaxWidth().height(42.dp).onFocusChanged { if (it.isFocused) onFocus() },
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
            Text(stringResource(s.title), style = AppType.Label, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            if (dot) NewDot(ring = Color.Transparent)
            if (selected) Icon(AppIcons.ChevronRight, contentDescription = null, modifier = Modifier.size(16.dp))
        }
    }
}

/** «Интерфейс» (макет 27). */
@Composable
private fun InterfacePane(
    overscan: Overscan,
    onOverscan: () -> Unit,
    onSaverPreview: () -> Unit,
    animations: AnimationSettings,
    onAnimations: (AnimationMode?) -> Unit,
    watchNext: Boolean?,
    onWatchNext: (Boolean) -> Unit,
    tvChannel: Boolean?,
    onTvChannel: (Boolean) -> Unit,
    prefs: PrefsState,
    prefsActions: PrefsActions,
) {
    var pick by rememberSaveable { mutableStateOf(false) }
    var sheet by rememberSaveable { mutableStateOf<String?>(null) }
    val scroll = rememberScrollState()
    Column(Modifier.fillMaxSize().edgeKeys(scroll).verticalScroll(scroll).followFocus().padding(bottom = AppDimens.SafeV)) {
        Text(stringResource(R.string.settings_interface), style = AppType.H2)
        Spacer(Modifier.height(8.dp))
        val value = when {
            animations.systemOff -> stringResource(AnimationMode.Off.label)
            animations.choice == null -> stringResource(R.string.anim_auto_value, stringResource(animations.auto.label))
            else -> stringResource(animations.choice.label)
        }
        SettingsRow(
            stringResource(R.string.anim_title),
            stringResource(if (animations.systemOff) R.string.anim_system_off else R.string.anim_text),
            RowTrailing.Value(value),
            { pick = true },
        )
        SeasonRows(prefs, prefsActions) { sheet = "season" }
        TextSizeRow(prefs) { sheet = "text" }
        SettingsRow(
            stringResource(R.string.overscan_title),
            stringResource(R.string.settings_overscan_text),
            RowTrailing.Value(stringResource(R.string.settings_value_percent, stringResource(overscan.label), overscan.percent)),
            onOverscan,
        )
        InputRows(prefs, onKeyboard = { sheet = "keyboard" }, onVoice = { sheet = "voice" })
        PauseSaverRow(prefs, prefsActions)
        ScreensaverRow(prefs) { sheet = "saver" }
        SettingsRow(stringResource(R.string.pref_saver_preview), stringResource(R.string.pref_saver_preview_text), RowTrailing.None, onSaverPreview)
        // только где есть системный ряд Watch Next (§1.6 п.3)
        if (watchNext != null) {
            SettingsRow(
                stringResource(R.string.settings_watch_next_title),
                stringResource(R.string.settings_watch_next_text),
                RowTrailing.Toggle(watchNext),
                { onWatchNext(!watchNext) },
            )
        }
        if (tvChannel != null) {
            SettingsRow(
                stringResource(R.string.settings_tv_channel_title),
                stringResource(R.string.settings_tv_channel_text),
                RowTrailing.Toggle(tvChannel),
                { onTvChannel(!tvChannel) },
            )
        }
    }
    if (pick) AnimationsSheet(animations, onPick = { onAnimations(it); pick = false }, onClose = { pick = false })
    InterfaceSheets(sheet, prefs, prefsActions) { sheet = null }
}

/** Выбор «Анимации» (§3.5 п.10): «Авто» и три режима с пояснениями. */
@Composable
private fun AnimationsSheet(animations: AnimationSettings, onPick: (AnimationMode?) -> Unit, onClose: () -> Unit) {
    val focus = remember { FocusRequester() }
    SideSheet(stringResource(R.string.anim_title), onClose, width = 560.dp) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            val options: List<AnimationMode?> = listOf(null) + AnimationMode.entries
            options.forEach { m ->
                val selected = animations.choice == m
                SettingsRow(
                    stringResource(m?.label ?: R.string.anim_auto),
                    if (m == null) stringResource(R.string.anim_auto_text, stringResource(animations.auto.label)) else stringResource(m.text),
                    RowTrailing.Check(selected),
                    { onPick(m) },
                    modifier = if (selected) Modifier.focusRequester(focus) else Modifier,
                )
            }
        }
        LaunchedEffect(Unit) { focus.requestFocusAfterFrame() }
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
    onTeam: () -> Unit,
    restoreTeam: Boolean = false,
    onTeamRestored: () -> Unit = {},
    diag: DiagState = DiagState(),
    diagActions: DiagActions = NoDiagActions,
    entry: FocusRequester? = null,
) {
    val teamFocus = remember { FocusRequester() }
    val back by rememberUpdatedState(restoreTeam)
    suspend fun toTeam() {
        if (!back) return
        teamFocus.requestFocusAfterFrame()
        onTeamRestored()
    }
    LaunchedEffect(Unit) { toTeam() }
    OnScreenReturn { toTeam() }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).followFocus().padding(bottom = AppDimens.SafeV)) {
        VersionHeader(diag.frameCounter, diagActions::toggleFrameCounter)
        Spacer(Modifier.height(13.dp))
        UpdateCard(update, settings.channel, installable, actions, entry = entry)
        SectionHeader(stringResource(R.string.about_updates))
        SettingsRow(stringResource(R.string.about_auto_check), stringResource(R.string.about_auto_check_text), RowTrailing.Toggle(settings.autoCheck), { onAutoCheck(!settings.autoCheck) })
        SettingsRow(stringResource(R.string.about_auto_download), stringResource(R.string.about_auto_download_text), RowTrailing.Toggle(settings.autoDownload), { onAutoDownload(!settings.autoDownload) })
        val stable = settings.channel == UpdateChannel.Stable
        SettingsRow(
            stringResource(R.string.about_channel),
            stringResource(if (stable) R.string.about_channel_stable_text else R.string.about_channel_beta_text),
            RowTrailing.Value(stringResource(if (stable) R.string.about_channel_stable else R.string.about_channel_beta)),
            { onChannel(if (stable) UpdateChannel.Beta else UpdateChannel.Stable) },
        )
        DiagSection(diag, diagActions)
        SectionHeader(stringResource(R.string.about_project))
        SettingsRow(stringResource(R.string.about_team), stringResource(R.string.about_team_text), RowTrailing.Chevron, onTeam, Modifier.focusRequester(teamFocus))
    }
}

/**
 * Название и версия. Как «Номер сборки» в Android: 7 нажатий OK подряд включают и выключают
 * скрытый счётчик кадров (§10.1 этап 6); с 3-го нажатия подпись считает, сколько осталось.
 */
@Composable
private fun VersionHeader(counting: Boolean, onToggle: () -> Unit) {
    var taps by remember { mutableIntStateOf(0) }
    var toggled by remember { mutableStateOf(false) }
    LaunchedEffect(taps, toggled) {
        if (taps == 0 && !toggled) return@LaunchedEffect
        delay(3_000)
        taps = 0
        toggled = false
    }
    Surface(
        interactionSource = rememberInteractions(),
        onClick = {
            if (taps + 1 >= VERSION_TAPS) {
                taps = 0
                toggled = true
                onToggle()
            } else {
                taps++
                toggled = false
            }
        },
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(9.dp)),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1f),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = Color.Transparent,
            contentColor = AppColors.Text,
            focusedContainerColor = AppColors.Text.copy(alpha = 0.12f),
            focusedContentColor = AppColors.Text,
        ),
    ) {
        Row(Modifier.padding(horizontal = 8.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            AppLogoBadge(size = 46.dp)
            Spacer(Modifier.width(13.dp))
            Column {
                Text(stringResource(R.string.about_title), style = AppType.H2, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val caption = when {
                    toggled -> stringResource(if (counting) R.string.frames_on else R.string.frames_off)
                    taps >= 3 -> pluralStringResource(R.plurals.frames_taps_left, VERSION_TAPS - taps, VERSION_TAPS - taps)
                    else -> stringResource(R.string.about_version, BuildConfig.VERSION_NAME)
                }
                Text(caption, style = AppType.Caption, color = AppColors.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

private const val VERSION_TAPS = 7

/** «Что нового» из настроек. Назад или OK закрывает. */
@Composable
private fun NotesOverlay(version: String, notes: List<String>, onClose: () -> Unit) {
    val scroll = androidx.compose.foundation.rememberScrollState()
    // окно не выше безопасной зоны: длинный список изменений прокручивается ↑/↓, а не обрезается снизу
    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.6f)).padding(vertical = AppDimens.SafeV), contentAlignment = Alignment.Center) {
        Column(
            Modifier
                .width(480.dp)
                .background(AppColors.Surface, RoundedCornerShape(AppDimens.RadiusPanel))
                .notesKeys(scroll)
                .padding(24.dp),
        ) {
            Text(stringResource(R.string.about_notes_title, version), style = AppType.H2)
            NotesList(notes, Modifier.padding(top = 12.dp).weight(1f, fill = false), scroll)
            Spacer(Modifier.height(16.dp))
            com.anilibertytv.box.core.designsystem.AppButton(stringResource(R.string.action_close), onClose, Modifier.focusOnStart())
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
