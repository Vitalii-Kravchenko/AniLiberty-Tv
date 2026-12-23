package com.anilibertytv.box.feature.account

import com.anilibertytv.box.core.datastore.KeyboardPref
import com.anilibertytv.box.core.datastore.LocalInputPrefs
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Icon
import androidx.tv.material3.LocalContentColor
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import com.anilibertytv.box.R
import com.anilibertytv.box.core.designsystem.followFocus
import com.anilibertytv.box.core.designsystem.AppButton
import com.anilibertytv.box.core.designsystem.AppColors
import com.anilibertytv.box.core.designsystem.AppDimens
import com.anilibertytv.box.core.designsystem.AppIcons
import com.anilibertytv.box.core.designsystem.AppType
import com.anilibertytv.box.core.designsystem.DpadHoldState
import com.anilibertytv.box.core.designsystem.KeyboardEvent
import com.anilibertytv.box.core.designsystem.LocalDpadHold
import com.anilibertytv.shared.input.KeyboardTrailing
import com.anilibertytv.box.core.designsystem.RowTrailing
import com.anilibertytv.box.core.designsystem.SectionHeader
import com.anilibertytv.box.core.designsystem.SettingsRow
import com.anilibertytv.box.core.designsystem.TvKeyboard
import com.anilibertytv.box.core.designsystem.requestFocusAfterFrame
import com.anilibertytv.box.core.designsystem.rememberInteractions
import com.anilibertytv.box.core.qr.QrCode
import com.anilibertytv.box.core.util.Format
import com.anilibertytv.box.core.util.UiState
import com.anilibertytv.box.feature.common.ConfirmDialog
import com.anilibertytv.box.feature.common.FieldLabel
import com.anilibertytv.box.feature.common.InputField
import com.anilibertytv.box.feature.common.ShowToggle
import com.anilibertytv.box.feature.common.SideSheet
import com.anilibertytv.box.feature.common.PhysicalKeys
import com.anilibertytv.shared.account.AdToggle
import com.anilibertytv.shared.account.ProfileDto
import com.anilibertytv.shared.account.UserSessionDto
import kotlinx.coroutines.launch
import java.time.OffsetDateTime
import java.util.Locale

/** Настройки аккаунта на сайте: там меняют аватар (на ТВ нет файлов, §7.4). */
const val ACCOUNT_SITE_URL = "https://aniliberty.top/settings/account"

// ── Строки аккаунта (макет 25, слева) ──

/** «Сменить никнейм / логин / пароль / аватар» и «Выйти из аккаунта». */
@Composable
fun AccountRows(
    profile: ProfileDto?,
    onEdit: (AccountEdit) -> Unit,
    onSignOut: () -> Unit,
    modifier: Modifier = Modifier,
    firstModifier: Modifier = Modifier,
    rowFocus: (AccountEdit) -> FocusRequester? = { null },
) {
    var avatar by rememberSaveable { mutableStateOf(false) }
    fun row(kind: AccountEdit) = rowFocus(kind)?.let { Modifier.focusRequester(it) } ?: Modifier
    Column(modifier) {
        SettingsRow(
            stringResource(R.string.account_nickname), stringResource(R.string.account_nickname_text),
            RowTrailing.Value(profile?.nickname.orEmpty()), { onEdit(AccountEdit.Nickname) }, firstModifier.then(row(AccountEdit.Nickname)),
        )
        SettingsRow(
            stringResource(R.string.account_login), stringResource(R.string.account_login_text),
            RowTrailing.Value(profile?.login.orEmpty()), { onEdit(AccountEdit.Login) }, row(AccountEdit.Login),
        )
        SettingsRow(
            stringResource(R.string.account_password), stringResource(R.string.account_password_text),
            RowTrailing.Chevron, { onEdit(AccountEdit.Password) }, row(AccountEdit.Password),
        )
        SettingsRow(
            stringResource(R.string.account_avatar), stringResource(R.string.account_avatar_text),
            RowTrailing.Value(stringResource(R.string.account_avatar_value)), { avatar = true },
        )
        SettingsRow(stringResource(R.string.profile_logout), null, RowTrailing.None, onSignOut)
    }
    if (avatar) AvatarSheet { avatar = false }
}

@Composable
private fun AvatarSheet(onClose: () -> Unit) {
    val close = remember { FocusRequester() }
    SideSheet(
        title = stringResource(R.string.account_avatar),
        onClose = onClose,
        footer = { AppButton(stringResource(R.string.action_understood), onClick = onClose, modifier = Modifier.focusRequester(close)) },
    ) {
        LaunchedEffect(Unit) { close.requestFocusAfterFrame() }
        Text(stringResource(R.string.account_avatar_sheet_text), style = AppType.Body, color = AppColors.Muted)
        Spacer(Modifier.height(18.dp))
        QrCode(ACCOUNT_SITE_URL, 150.dp)
        Spacer(Modifier.height(8.dp))
        Text(stringResource(R.string.account_avatar_link), style = AppType.Caption, color = AppColors.Muted)
    }
}

// ── Реклама (§7.6): три переключателя сайта ──

private val adRows = listOf(
    Triple(AdToggle.VideoAds, R.string.account_ads_video, R.string.account_ads_video_text),
    Triple(AdToggle.VideoAdsAlways, R.string.account_ads_always, R.string.account_ads_always_text),
    Triple(AdToggle.ContentAds, R.string.account_ads_content, R.string.account_ads_content_text),
)

/**
 * Переключатели рекламы. Значение — только из ответа сервера; пока идёт запрос или
 * переключатель «остывает», нажатия не уходят (строка при этом остаётся в фокусе).
 */
fun LazyListScope.adToggleItems(profile: ProfileDto?, state: AdToggleState, onToggle: (AdToggle) -> Unit, firstModifier: Modifier = Modifier) {
    items(adRows, key = { "ad:" + it.first.name }, contentType = { "toggle" }) { (t, title, text) ->
        Column {
            SettingsRow(
                stringResource(title), stringResource(text),
                RowTrailing.Toggle(profile?.let(t::valueIn) ?: (t != AdToggle.VideoAdsAlways)),
                { onToggle(t) },
                if (t == AdToggle.VideoAds) firstModifier else Modifier,
            )
            if (state.failed == t) {
                Text(
                    stringResource(R.string.account_ads_failed),
                    style = AppType.Caption,
                    color = AppColors.BrandSoft,
                    modifier = Modifier.padding(start = 16.dp, bottom = 4.dp),
                )
            }
        }
    }
}

// ── Сессии (макет 25, справа) ──

/**
 * Фокус в списке входов. Закрыли чужой вход — его строка уходит, и фокус встаёт на соседнюю (Compose
 * уводил его наверх, на «Видеорекламу», и следующий OK переключал её). Список вырос — экран едет за
 * кнопкой под ним. Если с тех пор нажимали стрелки, фокус не трогаем.
 */
@Stable
class SessionsFocus internal constructor(internal val list: LazyListState, internal val hold: DpadHoldState?) {
    internal val requester = FocusRequester()
    internal var target by mutableStateOf<String?>(null)
    internal var order = emptyList<String>()
    private var at: String? = null
    private var inside = false
    private var moves = 0

    internal fun row(id: String): Modifier = (if (id == target) Modifier.focusRequester(requester) else Modifier).onFocusChanged {
        if (it.hasFocus) {
            at = id
            inside = true
            moves = hold?.moves ?: 0
        } else if (at == id) {
            inside = false
        }
    }

    internal suspend fun follow(now: List<String>) {
        val was = order
        order = now
        val from = was.indexOf(at)
        if (from < 0 || now.isEmpty()) return
        // строка ушла — фокус на соседнюю, если с тех пор стрелок не нажимали
        if (was[from] !in now && moves == (hold?.moves ?: 0)) {
            val next = now[from.coerceAtMost(now.lastIndex)]
            target = next
            withFrameNanos { }
            show(next, now)
            requester.requestFocusAfterFrame()
        }
        // фокус в списке (наш или уведён стрелкой) — его строка видна целиком, когда всё остановилось
        repeat(3) {
            do withFrameNanos { } while (list.isScrollInProgress)
            at?.takeIf { inside && it in now }?.let { show(it, now) }
        }
    }

    private suspend fun show(id: String, now: List<String>) {
        val info = list.layoutInfo
        // список входов — последний на экране: строки, а под ними кнопка
        val index = info.totalItemsCount - now.size + now.indexOf(id)
        val seen = info.visibleItemsInfo.firstOrNull { it.index == index }
        if (seen == null || seen.offset < info.viewportStartOffset || seen.offset + seen.size > info.viewportEndOffset) list.scrollToItem(index)
    }
}

@Composable
fun rememberSessionsFocus(sessions: UiState<List<UserSessionDto>>, list: LazyListState): SessionsFocus {
    val hold = LocalDpadHold.current
    val focus = remember(list, hold) { SessionsFocus(list, hold) }
    val data = (sessions as? UiState.Content)?.data
    LaunchedEffect(focus, data) {
        val others = data?.filterNot { it.isCurrent }?.map { it.id } ?: return@LaunchedEffect
        focus.follow(if (others.isEmpty()) others else others + AccountSettingsViewModel.OTHERS)
    }
    return focus
}

/**
 * Список сессий: текущая — со значком «Текущая» и без кнопки, остальные закрываются по OK
 * (с подтверждением, как на сайте). [onAsk] получает id сессии или [AccountSettingsViewModel.OTHERS].
 */
fun LazyListScope.sessionItems(
    sessions: UiState<List<UserSessionDto>>,
    closing: String?,
    onAsk: (String) -> Unit,
    onRetry: () -> Unit,
    focus: SessionsFocus? = null,
) {
    when (sessions) {
        is UiState.Content -> {
            items(sessions.data, key = { "s:" + it.id }, contentType = { "session" }) { s ->
                SessionRow(s, closing == s.id, focus?.row(s.id) ?: Modifier) { onAsk(s.id) }
            }
            item(key = "others", contentType = "others") {
                val others = sessions.data.any { !it.isCurrent }
                if (others) {
                    Column(Modifier.padding(top = 10.dp)) {
                        AppButton(
                            stringResource(if (closing == AccountSettingsViewModel.OTHERS) R.string.account_form_busy else R.string.account_others),
                            onClick = { onAsk(AccountSettingsViewModel.OTHERS) },
                            icon = AppIcons.Logout,
                            iconTint = AppColors.BrandSoft,
                            modifier = focus?.row(AccountSettingsViewModel.OTHERS) ?: Modifier,
                        )
                        Text(
                            stringResource(R.string.account_others_text),
                            style = AppType.Caption,
                            color = AppColors.Faint,
                            modifier = Modifier.padding(top = 6.dp),
                        )
                    }
                } else {
                    Text(
                        stringResource(R.string.account_others_none),
                        style = AppType.Caption,
                        color = AppColors.Faint,
                        modifier = Modifier.padding(top = 8.dp, start = 4.dp),
                    )
                }
            }
        }
        is UiState.Error -> item(key = "sessions-error") {
            Column {
                Text(stringResource(R.string.account_sessions_error), style = AppType.Body, color = AppColors.Muted)
                Spacer(Modifier.height(8.dp))
                AppButton(stringResource(R.string.action_retry), onRetry, icon = AppIcons.Refresh)
            }
        }
        UiState.Empty -> item(key = "sessions-empty") {
            Text(stringResource(R.string.account_sessions_empty), style = AppType.Body, color = AppColors.Muted)
        }
        UiState.Loading -> items(2, key = { "s-skeleton:$it" }) {
            Box(
                Modifier
                    .padding(bottom = 8.dp)
                    .fillMaxWidth()
                    .height(68.dp)
                    .clip(RoundedCornerShape(AppDimens.RadiusCard))
                    .background(AppColors.Surface),
            )
        }
    }
}

/** Количество устройств для заголовка «Сессии · 3 устройства». */
@Composable
fun sessionsHeader(sessions: UiState<List<UserSessionDto>>): String {
    val n = (sessions as? UiState.Content)?.data?.size ?: return stringResource(R.string.account_sessions)
    return stringResource(R.string.account_sessions_count, androidx.compose.ui.res.pluralStringResource(R.plurals.devices, n, n))
}

@Composable
private fun SessionRow(s: UserSessionDto, closing: Boolean, modifier: Modifier, onClose: () -> Unit) {
    val shape = RoundedCornerShape(AppDimens.RadiusCard)
    val title = s.title ?: stringResource(if (s.isCurrent) R.string.account_session_this_tv else R.string.account_session_unknown)
    val res = LocalResources.current
    val active = if (s.isCurrent) stringResource(R.string.account_session_now) else sessionActivity(res, s.lastActive)
    val subtitle = listOfNotNull(countryRu(s), active).joinToString(" · ")
    val body: @Composable (Boolean) -> Unit = { focused ->
        Row(
            Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(horizontal = 18.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(Modifier.weight(1f)) {
                Text(title, style = AppType.BodyStrong, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (subtitle.isNotEmpty()) {
                    Text(subtitle, style = AppType.Caption, color = LocalContentColor.current.copy(alpha = 0.65f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            if (s.isCurrent) {
                Text(
                    stringResource(R.string.account_session_current),
                    style = AppType.Label,
                    color = AppColors.Success,
                    maxLines = 1,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(AppColors.Success.copy(alpha = 0.16f))
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                )
            } else {
                val c = LocalContentColor.current
                Text(
                    stringResource(if (closing) R.string.account_form_busy else R.string.account_session_close),
                    style = AppType.Label,
                    maxLines = 1,
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .border(1.dp, c.copy(alpha = if (focused) 0.5f else 0.25f), RoundedCornerShape(50))
                        .padding(horizontal = 16.dp, vertical = 7.dp),
                )
            }
        }
    }
    if (s.isCurrent) {
        // своя сессия не закрывается отсюда (для этого — «Выйти из аккаунта»): фокус её пропускает
        Box(Modifier.padding(bottom = 8.dp).fillMaxWidth().clip(shape).background(AppColors.Surface)) { body(false) }
    } else {
        var focused by remember { mutableStateOf(false) }
        Surface(
            interactionSource = rememberInteractions(),
            onClick = onClose,
            modifier = modifier
                .padding(bottom = 8.dp)
                .fillMaxWidth()
                .onFocusChanged { focused = it.isFocused },
            shape = ClickableSurfaceDefaults.shape(shape),
            scale = ClickableSurfaceDefaults.scale(focusedScale = 1f),
            colors = ClickableSurfaceDefaults.colors(
                containerColor = AppColors.Surface,
                contentColor = AppColors.Text,
                focusedContainerColor = AppColors.Text,
                focusedContentColor = AppColors.Bg,
            ),
        ) { body(focused) }
    }
}

/** Страна по-русски из кода ISO («Германия»), иначе как прислал сервер. */
private fun countryRu(s: UserSessionDto): String? {
    val iso = s.location?.isoCode?.trim()?.takeIf { it.length == 2 }
    val ru = iso?.let { runCatching { Locale.Builder().setRegion(it).build().getDisplayCountry(RU) }.getOrNull() }
    return ru?.takeIf { it.isNotBlank() && it != iso } ?: s.country
}

private val RU: Locale = Locale.forLanguageTag("ru")

/** Когда сессия была активна — коротко, как в макете 25: «2 часа назад», «вчера», «13 дек». */
internal fun sessionActivity(res: android.content.res.Resources, iso: String?, nowMs: Long = System.currentTimeMillis()): String? {
    val t = iso?.let { runCatching { OffsetDateTime.parse(it).toInstant().toEpochMilli() }.getOrNull() } ?: return null
    return if (nowMs - t < 24 * 3_600_000L) Format.ago(res, t, nowMs) else Format.relativeDay(res, iso)
}

/** Подтверждения закрытия сессии и «Выйти на других устройствах» (тексты сайта). */
@Composable
fun SessionConfirm(ask: String?, onConfirm: (String) -> Unit, onDismiss: () -> Unit) {
    ask ?: return
    val others = ask == AccountSettingsViewModel.OTHERS
    ConfirmDialog(
        title = stringResource(if (others) R.string.account_others_title else R.string.account_session_close_title),
        text = stringResource(if (others) R.string.account_others_confirm_text else R.string.account_session_close_text),
        confirm = stringResource(R.string.account_session_close_confirm),
        dismiss = stringResource(R.string.action_cancel),
        onConfirm = { onConfirm(ask) },
        onDismiss = onDismiss,
    )
}

// ── Форма смены никнейма, логина и пароля (как вход по паролю, макет 23) ──

interface AccountFormActions {
    fun onKey(e: KeyboardEvent)
    fun focusField(i: Int)
    fun setText(text: String)
    fun toggleShow()
    fun next()
    fun submit()
    fun close()
}

/**
 * Слева — поля, кнопки и ошибка, справа — своя клавиатура (§3.6). OK на поле или ⌨ открывает
 * системную клавиатуру (и ввод с телефона). Назад закрывает форму без сохранения.
 */
@Composable
fun AccountFormContent(form: AccountForm, actions: AccountFormActions, startPadding: androidx.compose.ui.unit.Dp = 40.dp) {
    val firstKey = remember { FocusRequester() }
    // «Клавиатура → Системная» (§7.5): поле сразу с клавиатурой телевизора
    val systemFirst = LocalInputPrefs.current.keyboard == KeyboardPref.System
    var system by rememberSaveable { mutableStateOf(systemFirst) }
    val large = LocalDensity.current.fontScale > 1.15f
    val scope = rememberCoroutineScope()
    LaunchedEffect(form.kind) { if (!system) firstKey.requestFocusAfterFrame() }
    // «Парковка» фокуса, пока поле меняется на системное и обратно (как в поиске): иначе
    // фокус на кадр уходит в боковое меню и оно мигает
    val park = remember { FocusRequester() }
    var parked by remember { mutableStateOf(false) }
    fun parkFocus() {
        parked = true
        runCatching { park.requestFocus() }
    }
    fun leaveSystem(next: Boolean) {
        if (!system) return
        parkFocus()
        system = false
        if (next) actions.next()
        scope.launch { firstKey.requestFocusAfterFrame() }
    }
    BackHandler(enabled = system) { leaveSystem(next = false) }
    BackHandler(enabled = !system) { actions.close() }

    val (title, text) = when (form.kind) {
        AccountEdit.Nickname -> R.string.account_form_nickname_title to R.string.account_nickname_text
        AccountEdit.Login -> R.string.account_form_login_title to R.string.account_form_login_text
        AccountEdit.Password -> R.string.account_form_password_title to R.string.account_form_password_text
    }
    val labels = when (form.kind) {
        AccountEdit.Nickname -> listOf(R.string.account_form_nickname_label)
        AccountEdit.Login -> listOf(R.string.account_form_login_label)
        AccountEdit.Password -> listOf(R.string.account_form_current, R.string.account_form_new, R.string.account_form_confirm)
    }
    val secret = form.kind == AccountEdit.Password
    val saveText = stringResource(if (secret) R.string.account_form_password_save else R.string.account_form_save)

    val physical = remember { PhysicalKeys() }
    BoxWithConstraints(
        Modifier
            .fillMaxSize()
            .background(AppColors.Bg)
            .onPreviewKeyEvent { e -> physical.typed(e.nativeKeyEvent, system, actions::onKey, actions::next) },
    ) {
        val keyboardW = (maxWidth * if (large) 0.5f else 0.46f).coerceAtMost(480.dp)
        Box(
            Modifier
                .size(1.dp)
                .focusRequester(park)
                .focusProperties { canFocus = parked }
                .onFocusChanged { if (!it.isFocused) parked = false }
                .focusable(),
        )
        Row(
            Modifier.fillMaxSize().padding(start = startPadding, end = AppDimens.SafeH, top = AppDimens.SafeV + 16.dp, bottom = AppDimens.SafeV),
            horizontalArrangement = Arrangement.spacedBy(40.dp),
        ) {
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).followFocus()) {
                Text(stringResource(title), style = AppType.Display, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(6.dp))
                Text(stringResource(text), style = AppType.Body, color = AppColors.Muted)
                Spacer(Modifier.height(18.dp))
                form.fields.forEachIndexed { i, f ->
                    if (i > 0) Spacer(Modifier.height(12.dp))
                    FieldLabel(stringResource(labels[i]))
                    InputField(
                        text = f.text,
                        active = form.current == i,
                        secret = secret && !form.showPassword,
                        system = system && form.current == i,
                        onClick = { parkFocus(); actions.focusField(i); system = true },
                        onSystemText = actions::setText,
                        onSystemDone = { leaveSystem(next = true) },
                        onSystemBack = { leaveSystem(next = false) },
                        trailing = if (secret && i == 0) ({ ShowToggle(form.showPassword, actions::toggleShow) }) else null,
                    )
                    val err = form.error
                    if (err != null && err.field == i) {
                        Spacer(Modifier.height(8.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(AppIcons.Alert, contentDescription = null, tint = AppColors.BrandSoft, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(err.text ?: err.res?.let { stringResource(it) }.orEmpty(), style = AppType.Body, color = AppColors.BrandSoft)
                        }
                    }
                }
                Spacer(Modifier.height(18.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    AppButton(if (form.busy) stringResource(R.string.account_form_busy) else saveText, onClick = actions::submit, primary = true)
                    AppButton(stringResource(R.string.action_cancel), onClick = actions::close)
                }
            }
            Box(Modifier.width(keyboardW).fillMaxSize(), contentAlignment = Alignment.CenterStart) {
                val shape = RoundedCornerShape(AppDimens.RadiusPanel)
                TvKeyboard(
                    layout = form.layout,
                    previous = form.previous,
                    shift = form.active.shift,
                    trailing = KeyboardTrailing.Action(stringResource(if (form.isLast) R.string.action_done else R.string.account_form_next)),
                    firstKey = firstKey,
                    onKey = { e -> if (e == KeyboardEvent.System) { parkFocus(); system = true } else if (e == KeyboardEvent.Action) actions.next() else actions.onKey(e) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(shape)
                        .background(AppColors.Surface)
                        .border(1.dp, AppColors.Border, shape)
                        .padding(14.dp)
                        .focusGroup(),
                )
            }
        }
    }
}
