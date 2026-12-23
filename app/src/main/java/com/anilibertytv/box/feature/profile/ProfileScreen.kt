package com.anilibertytv.box.feature.profile

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.tv.material3.Icon
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import com.anilibertytv.box.R
import com.anilibertytv.box.core.account.LibraryRepository
import com.anilibertytv.box.core.account.Session
import com.anilibertytv.box.core.account.SessionRepository
import com.anilibertytv.box.core.account.SyncRepository
import com.anilibertytv.box.core.designsystem.followFocus
import com.anilibertytv.box.core.designsystem.AppColors
import com.anilibertytv.box.core.designsystem.AppDimens
import com.anilibertytv.box.core.designsystem.AppIcons
import com.anilibertytv.box.core.designsystem.AppType
import com.anilibertytv.box.core.designsystem.InitialAvatar
import com.anilibertytv.box.core.designsystem.RowTrailing
import com.anilibertytv.box.core.designsystem.SettingsRow
import com.anilibertytv.box.core.designsystem.rememberImageRequest
import com.anilibertytv.box.core.designsystem.requestFocusAfterFrame
import com.anilibertytv.box.feature.common.ConfirmDialog
import com.anilibertytv.box.feature.account.AccountHost
import com.anilibertytv.box.feature.account.AccountPaneActions
import com.anilibertytv.box.feature.account.AccountPaneState
import com.anilibertytv.box.feature.account.AccountRows
import com.anilibertytv.box.feature.account.AccountSettingsViewModel
import com.anilibertytv.box.feature.account.NoAccountActions
import com.anilibertytv.box.feature.account.adToggleItems
import com.anilibertytv.box.feature.account.rememberSessionsFocus
import com.anilibertytv.box.feature.account.sessionItems
import androidx.compose.foundation.lazy.rememberLazyListState
import com.anilibertytv.box.feature.account.sessionsHeader
import com.anilibertytv.box.core.designsystem.SectionHeader
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.lazy.LazyColumn
import com.anilibertytv.shared.account.CollectionType
import com.anilibertytv.shared.account.ProfileDto
import com.anilibertytv.shared.image.ImageUrlResolver
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/** Счётчики профиля (макет 25): из ID в памяти, без запросов. */
@Immutable
data class ProfileStats(val favorites: Int = 0, val watching: Int = 0, val watched: Int = 0, val planned: Int = 0)

@HiltViewModel
class ProfileViewModel @Inject constructor(
    session: SessionRepository,
    private val sync: SyncRepository,
    library: LibraryRepository,
) : ViewModel() {
    val state: StateFlow<Session> = session.session

    val stats: StateFlow<ProfileStats> = combine(library.favorites, library.collections) { f, c ->
        val byType = c.values.groupingBy { it }.eachCount()
        ProfileStats(
            favorites = f.size,
            watching = byType[CollectionType.Watching] ?: 0,
            watched = byType[CollectionType.Watched] ?: 0,
            planned = byType[CollectionType.Planned] ?: 0,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ProfileStats())

    // свежий профиль запрашивает AccountSettingsViewModel (он есть на этом экране) — один запрос

    /**
     * Сначала уходит несохранённый прогресс. На главную возвращает сам экран, когда станет гостем:
     * если зритель уже перешёл в каталог, его оттуда не выдёргиваем.
     */
    fun signOut() {
        viewModelScope.launch { sync.signOut() }
    }
}

@Composable
fun ProfileScreen(
    onSignedOut: () -> Unit,
    viewModel: ProfileViewModel = hiltViewModel(),
    account: AccountSettingsViewModel = hiltViewModel(),
) {
    val s by viewModel.state.collectAsStateWithLifecycle()
    val stats by viewModel.stats.collectAsStateWithLifecycle()
    LaunchedEffect(s) { if (s is Session.Guest) onSignedOut() }
    AccountHost(account) { state, actions ->
        ProfileContent((s as? Session.User)?.profile, stats, onSignOut = viewModel::signOut, account = state, actions = actions)
    }
}

/**
 * Профиль (макет 25, §7.2, §7.4): слева аватар, ник, логин и год регистрации, счётчики и смена
 * никнейма, логина, пароля и аватара; справа реклама аккаунта и сессии.
 */
@Composable
fun ProfileContent(
    profile: ProfileDto?,
    stats: ProfileStats,
    onSignOut: () -> Unit,
    account: AccountPaneState = AccountPaneState(),
    actions: AccountPaneActions = NoAccountActions,
) {
    var confirm by remember { mutableStateOf(false) }
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) { first.requestFocusAfterFrame() }
    Row(
        Modifier.fillMaxSize().padding(start = 40.dp, end = AppDimens.SafeH, top = AppDimens.SafeV + 16.dp),
        horizontalArrangement = Arrangement.spacedBy(40.dp),
    ) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).followFocus().padding(bottom = AppDimens.SafeV)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                ProfileAvatar(profile, 84.dp)
                Spacer(Modifier.width(20.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        profile?.displayName?.takeIf { it.isNotEmpty() } ?: stringResource(R.string.profile_loading),
                        style = AppType.Display,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    val login = profile?.login
                    val year = profile?.createdAt?.take(4)?.toIntOrNull()
                    if (login != null) {
                        Text(
                            if (year != null) stringResource(R.string.profile_since, login, year) else stringResource(R.string.profile_login, login),
                            style = AppType.BodyL,
                            color = AppColors.Muted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (profile?.isBanned == true) {
                        Text(stringResource(R.string.profile_banned), style = AppType.Body, color = AppColors.BrandSoft)
                    }
                }
            }
            Spacer(Modifier.height(20.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                StatTile(stats.favorites, stringResource(R.string.my_favorites), Modifier.weight(1f))
                StatTile(stats.watching, stringResource(R.string.collection_watching), Modifier.weight(1f))
            }
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                StatTile(stats.watched, stringResource(R.string.collection_watched), Modifier.weight(1f))
                StatTile(stats.planned, stringResource(R.string.collection_planned), Modifier.weight(1f))
            }
            Spacer(Modifier.height(14.dp))
            AccountRows(profile, actions::edit, onSignOut = { confirm = true }, firstModifier = Modifier.focusRequester(first), rowFocus = actions::rowFocus)
        }
        val list = rememberLazyListState()
        val sessionsFocus = rememberSessionsFocus(account.sessions, list)
        LazyColumn(
            Modifier.weight(1f).fillMaxHeight(),
            state = list,
            contentPadding = PaddingValues(bottom = AppDimens.SafeV),
        ) {
            item(key = "ads-header") { SectionHeader(stringResource(R.string.account_ads_header), Modifier.padding(start = 16.dp)) }
            adToggleItems(profile, account.ads, actions::toggleAd)
            item(key = "sessions-header") {
                SectionHeader(sessionsHeader(account.sessions), Modifier.padding(start = 16.dp, top = 10.dp))
            }
            sessionItems(account.sessions, account.closing, actions::askClose, actions::retrySessions, sessionsFocus)
        }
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

@Composable
private fun StatTile(value: Int, label: String, modifier: Modifier) {
    val shape = RoundedCornerShape(AppDimens.RadiusCard)
    // число над подписью: «Запланировано» помещается целиком и при крупном тексте
    Column(
        modifier
            .heightIn(min = 56.dp)
            .clip(shape)
            .background(AppColors.Surface)
            .border(1.dp, AppColors.Border, shape)
            .padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        Text(value.toString(), style = AppType.H2, maxLines = 1)
        Text(label, style = AppType.Caption, color = AppColors.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** Аватар с сайта, а если его нет — круг с инициалом (как у команды). */
@Composable
fun ProfileAvatar(profile: ProfileDto?, size: Dp, modifier: Modifier = Modifier) {
    val url = ImageUrlResolver.resolve(profile?.avatar?.best())
    val name = profile?.displayName.orEmpty()
    Box(modifier.size(size).clip(CircleShape), contentAlignment = Alignment.Center) {
        if (name.isNotEmpty()) InitialAvatar(name, size)
        else Box(Modifier.size(size).background(AppColors.Elevated), contentAlignment = Alignment.Center) {
            Icon(AppIcons.User, contentDescription = null, tint = AppColors.Muted, modifier = Modifier.size(size * 0.45f))
        }
        if (url != null) {
            AsyncImage(
                model = rememberImageRequest(url),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.size(size).clip(CircleShape),
            )
        }
    }
}
