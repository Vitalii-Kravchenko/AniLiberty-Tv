package com.anilibertytv.box.feature.release

import com.anilibertytv.box.feature.seasonal.garlandRoom
import com.anilibertytv.box.core.designsystem.cardDecor
import com.anilibertytv.shared.schedule.airDay
import com.anilibertytv.box.feature.download.downloadHint
import com.anilibertytv.box.feature.download.downloadOf
import com.anilibertytv.box.feature.update.notesKeys
import com.anilibertytv.box.feature.update.bottomFade
import com.anilibertytv.box.feature.update.CloseRow
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.anilibertytv.box.feature.common.keepErrorWhileLoading
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import com.anilibertytv.box.core.designsystem.rememberImageRequest
import com.anilibertytv.box.core.designsystem.OnScreenReturn
import com.anilibertytv.box.core.designsystem.rememberFocusMemory
import com.anilibertytv.box.core.designsystem.AppDialog
import com.anilibertytv.box.core.designsystem.requestFocusAfterFrame
import android.content.res.Resources
import androidx.compose.ui.platform.LocalResources
import com.anilibertytv.box.R
import com.anilibertytv.box.feature.common.EpisodeMenu
import com.anilibertytv.box.feature.common.EpisodeMenuActions
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.Arrangement.spacedBy
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Icon
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import com.anilibertytv.box.core.designsystem.AllTile
import com.anilibertytv.box.feature.team.MemberSheet
import com.anilibertytv.box.feature.team.ReleaseTeam
import com.anilibertytv.shared.catalog.totalFor
import com.anilibertytv.shared.model.MemberDto
import com.anilibertytv.box.core.designsystem.AppButton
import com.anilibertytv.box.core.designsystem.ButtonLine
import com.anilibertytv.box.core.designsystem.AppColors
import com.anilibertytv.box.core.designsystem.AppDimens
import com.anilibertytv.box.core.designsystem.AppIcons
import com.anilibertytv.box.core.designsystem.AppType
import com.anilibertytv.box.core.designsystem.focusTitle
import com.anilibertytv.box.core.designsystem.rememberFocusTitle
import com.anilibertytv.box.core.designsystem.EpisodeCard
import com.anilibertytv.box.core.designsystem.FocusScale
import com.anilibertytv.box.core.designsystem.HeroBackdrop
import com.anilibertytv.box.core.designsystem.LocalDpadHold
import com.anilibertytv.box.core.designsystem.NoAutoScroll
import com.anilibertytv.box.core.designsystem.PivotRow
import com.anilibertytv.box.core.designsystem.RowEntry
import com.anilibertytv.box.core.designsystem.RowInMap
import com.anilibertytv.box.core.designsystem.rememberRowEntry
import com.anilibertytv.box.core.designsystem.PosterCard
import com.anilibertytv.box.core.designsystem.Skeleton
import com.anilibertytv.box.core.designsystem.revealSpan
import kotlinx.coroutines.Job
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.LayoutCoordinates
import com.anilibertytv.box.core.designsystem.tvFocus
import com.anilibertytv.box.core.designsystem.rememberInteractions
import com.anilibertytv.box.core.qr.QrCode
import com.anilibertytv.box.core.util.Format
import com.anilibertytv.box.core.util.UiState
import com.anilibertytv.box.feature.common.DialogPanel
import com.anilibertytv.box.feature.common.ErrorState
import com.anilibertytv.box.feature.home.RowHeader
import com.anilibertytv.box.feature.home.episodesOf
import com.anilibertytv.box.navigation.PlayerRoute
import com.anilibertytv.shared.image.ImageUrlResolver
import com.anilibertytv.shared.model.EpisodeDto
import com.anilibertytv.shared.model.ReleaseDto
import com.anilibertytv.shared.player.PlaybackRules
import com.anilibertytv.shared.progress.ContinueWatching
import com.anilibertytv.shared.progress.LocalTimecode
import kotlinx.coroutines.launch
import java.util.Locale

/** Действия аккаунта на странице релиза. */
data class AccountActions(
    val toggleFavorite: () -> Unit = {},
    val setCollection: (com.anilibertytv.shared.account.CollectionType?) -> Unit = {},
    val setRating: (Int?) -> Unit = {},
)

private enum class AccountSheet { None, Collection, Rating }

/** Адрес релиза на сайте (QR «Открыть на телефоне»). */
fun siteUrl(r: ReleaseDto) = "https://aniliberty.top/anime/releases/release/${r.alias}"

@Composable
fun ReleaseScreen(
    onPlay: (PlayerRoute) -> Unit,
    onOpenRelease: (String) -> Unit,
    onLogin: () -> Unit,
    onEpisodes: (String) -> Unit = {},
    onFranchise: (String) -> Unit = {},
    onTeam: () -> Unit = {},
    viewModel: ReleaseViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val tc by viewModel.timecodes.collectAsStateWithLifecycle()
    val account by viewModel.account.collectAsStateWithLifecycle()
    val actions = remember(viewModel) { AccountActions(viewModel::toggleFavorite, viewModel::setCollection, viewModel::setRating) }
    val menu = remember(viewModel) {
        EpisodeMenuActions(
            playFromStart = {},
            setWatched = viewModel::setWatched,
            remove = viewModel::removeEpisode,
            resetRelease = viewModel::resetProgress,
        )
    }
    LifecycleResumeEffect(Unit) {
        viewModel.onShown()
        onPauseOrDispose { viewModel.onHidden() }
    }
    ReleaseContent(state, tc, { viewModel.load(force = true) }, onPlay, onOpenRelease, onLogin, onEpisodes, onFranchise, onTeam, account, actions, menu)
}

@Composable
fun ReleaseContent(
    state: UiState<ReleaseData>,
    timecodes: Map<String, LocalTimecode>,
    onRetry: () -> Unit,
    onPlay: (PlayerRoute) -> Unit = {},
    onOpenRelease: (String) -> Unit = {},
    onLogin: () -> Unit = {},
    onEpisodes: (String) -> Unit = {},
    onFranchise: (String) -> Unit = {},
    onTeam: () -> Unit = {},
    account: ReleaseAccount = ReleaseAccount(),
    actions: AccountActions = AccountActions(),
    menu: EpisodeMenuActions = EpisodeMenuActions(),
) {
    when (val state = state.keepErrorWhileLoading()) {
        UiState.Loading, UiState.Empty -> ReleaseSkeleton()
        is UiState.Error -> ErrorState(
            stringResource(R.string.release_error_title),
            stringResource(R.string.release_error_text),
            onRetry,
            details = state.message,
        )
        is UiState.Content -> ReleaseLoaded(state.data, onRetry, timecodes, onPlay, onOpenRelease, onLogin, onEpisodes, onFranchise, onTeam, account, actions, menu)
    }
}

@Composable
private fun ReleaseLoaded(
    data: ReleaseData,
    onRetry: () -> Unit,
    timecodes: Map<String, LocalTimecode>,
    onPlay: (PlayerRoute) -> Unit,
    onOpenRelease: (String) -> Unit,
    onLogin: () -> Unit,
    onEpisodes: (String) -> Unit,
    onFranchise: (String) -> Unit,
    onTeam: () -> Unit,
    account: ReleaseAccount,
    actions: AccountActions,
    menu: EpisodeMenuActions,
) {
    val r = data.release
    val key = r.alias.ifEmpty { r.id.toString() }
    val hold = LocalDpadHold.current
    val scope = rememberCoroutineScope()
    val list = rememberLazyListState()
    val margin = with(LocalDensity.current) { 24.dp.toPx() }
    val main = remember { FocusRequester() }
    val restore = remember { FocusRequester() }
    var lastFocus by rememberFocusMemory<String>()
    var fullText by remember { mutableStateOf(false) }
    var member by remember { mutableStateOf<MemberDto?>(null) }
    var sheet by remember { mutableStateOf(AccountSheet.None) }
    var menuFor by remember { mutableStateOf<EpisodeDto?>(null) }
    // гость: любая кнопка аккаунта ведёт ко входу
    fun ifUser(block: () -> Unit) { if (account.signedIn) block() else onLogin() }

    fun focusMod(k: String): Modifier =
        (if (k == lastFocus) Modifier.focusRequester(restore) else Modifier)
            .onFocusChanged { if (it.isFocused) lastFocus = k }

    // ряды ниже шапки: прокрутка к ряду, где фокус, по его настоящим границам на экране
    val spans = remember { HashMap<String, LayoutCoordinates>() }
    val listBox = remember { arrayOfNulls<LayoutCoordinates>(1) }
    val revealJob = remember { arrayOfNulls<Job>(1) }
    val titleRoom = with(LocalDensity.current) { 44.dp.toPx() }

    fun revealNow(k: String, extraTop: Float) {
        revealJob[0]?.cancel()
        revealJob[0] = scope.launch {
            // очень быстрые ↓: ряд построен только что и ещё не на своём месте. Доехали — смотрим ещё раз;
            // виден целиком — второй раз ничего не двигается
            repeat(3) {
                val c = spans[k]?.takeIf { it.isAttached }
                val l = listBox[0]?.takeIf { it.isAttached }
                if (c != null && l != null) {
                    val b = l.localBoundingBoxOf(c, clipBounds = false)
                    list.revealSpan(b.top, b.bottom, l.size.height.toFloat(), hold?.holding == true, margin, extraTop)
                }
                withFrameNanos { }
            }
        }
    }

    // ряд, где фокус, и запас над ним; null — фокус в шапке или не на странице
    val inFocus = remember { arrayOfNulls<Pair<String, Float>>(1) }

    fun revealArea(k: String, extraTop: Float = 0f): Modifier = Modifier.onGloballyPositioned { spans[k] = it }.onFocusChanged {
        if (it.hasFocus) { inFocus[0] = k to extraTop; revealNow(k, extraTop) } else if (inFocus[0]?.first == k) inFocus[0] = null
    }

    // Верх страницы виден от самого начала, пока элемент в фокусе помещается на экран. С крупным
    // текстом и длинным названием шапка выше экрана: описание в фокусе оставалось за нижним краем
    // (случайный пульт на эмуляторе, текст 130 %)
    val headFocus = remember { arrayOfNulls<String>(1) }

    fun revealHeadNow(k: String) {
        val head = spans["header"]?.takeIf { c -> c.isAttached }
        val c = spans[k]?.takeIf { c -> c.isAttached }
        val bottom = if (head != null && c != null) head.localBoundingBoxOf(c, clipBounds = false).bottom else 0f
        val offset = (bottom + margin - (listBox[0]?.size?.height ?: 0)).coerceAtLeast(0f)
        revealJob[0]?.cancel()
        revealJob[0] = scope.launch { list.animateScrollToItem(0, offset.toInt()) }
    }

    fun revealHead(k: String): Modifier = Modifier.onGloballyPositioned { spans[k] = it }.onFocusChanged {
        if (it.isFocused) { headFocus[0] = k; revealHeadNow(k) } else if (headFocus[0] == k) headFocus[0] = null
    }
    // «Нет соединения» появилось в шапке, кнопка стала длиннее или страница обновилась — то, что в фокусе,
    // сдвинулось вниз, за край
    LaunchedEffect(data, account, timecodes) {
        withFrameNanos { }
        inFocus[0]?.let { (k, extraTop) -> revealNow(k, extraTop) }
        headFocus[0]?.let { revealHeadNow(it) }
    }

    // ряды карточек, которые сейчас на странице: по началу ключа карточки
    val rowEntries = remember { HashMap<String, RowEntry>() }
    // зритель уже жмёт кнопки — первый фокус больше не трогаем
    var pressed by remember { mutableStateOf(false) }
    // откуда ушли — при сборке экрана, а не в эффекте: на медленном запуске система успевает отдать фокус
    // первому эпизоду раньше, и он принимался за место, с которого ушли
    val left = remember { lastFocus }
    val window = LocalWindowInfo.current
    // есть ли фокус на странице прямо сейчас. [lastFocus] помнит последнее место и тогда, когда фокус отобрали:
    // после «О релизе» в плеере страница считала, что стоит на «Смотреть», а его не было нигде (Reports #140)
    val inside = remember { booleanArrayOf(false) }
    OnScreenReturn { if (!restore.requestFocusAfterFrame()) main.requestFocusAfterFrame() }
    LaunchedEffect(Unit) {
        // фокус — туда, где был до плеера; иначе на главную кнопку
        var target = restore
        var there: (String) -> Boolean = { it == left }
        if (left == null || !restore.requestFocusAfterFrame()) {
            // пока нас не было, «Похожие» сменились (сайт каждый раз советует другие) — фокус остаётся в том же
            // ряду. Раньше его не было нигде: «Смотреть» — за верхним краем
            val row = left?.substringBeforeLast(':')
            val entry = rowEntries[row]?.requester
            if (entry != null && entry.requestFocusAfterFrame()) {
                target = entry
                there = { it.startsWith("$row:") }
            } else {
                target = main
                val mainKey = if (r.episodes.any { it.hasHls }) "play" else if (r.episodes.isNotEmpty()) "episodesBtn" else "fav"
                there = { it == "play" || it == mainKey }
                if (left != null) list.scrollToItem(0)
                main.requestFocusAfterFrame()
            }
        }
        // страховка (жалоба с приставки, 0.8.11): аниме с главного экрана ТВ — окно в эти же кадры
        // снова получает фокус, и общий запасной путь каркаса мог отдать его первому, что найдёт, —
        // эпизоду. Пока зритель ничего не нажал, возвращаем фокус на свою кнопку, пока он не простоит
        // на ней треть секунды при открытом окне (не дольше трёх секунд)
        var stable = 0
        repeat(180) {
            withFrameNanos { }
            if (pressed) return@LaunchedEffect
            if (!inside[0] || lastFocus?.let(there) != true) {
                stable = 0
                runCatching { target.requestFocus() }
            } else if (window.isWindowFocused && ++stable >= 20) {
                return@LaunchedEffect
            }
        }
    }

    val playable = r.episodes.filter { it.hasHls }
    // широкий фоновый кадр релиза, если команда его добавила; иначе — кадр последнего эпизода
    val cover = r.backgroundCovers.firstOrNull { !it.preview.isNullOrBlank() }
    val backdrop = cover?.preview ?: r.episodes.lastOrNull()?.preview?.best() ?: r.poster?.small()

    Box(Modifier.fillMaxSize().onFocusChanged { inside[0] = it.hasFocus }.onPreviewKeyEvent { if (it.type == KeyEventType.KeyDown) pressed = true; false }) {
        HeroBackdrop(backdrop, placeholder = cover?.thumbnail)
        CompositionLocalProvider(LocalBringIntoViewSpec provides NoAutoScroll) {
            LazyColumn(
                state = list,
                contentPadding = PaddingValues(bottom = 48.dp),
                modifier = Modifier.fillMaxSize().padding(top = garlandRoom()).onGloballyPositioned { listBox[0] = it },
            ) {
                item(key = "header") {
                    Header(
                        r = r,
                        offline = data.offline,
                        onOnline = onRetry,
                        timecodes = timecodes,
                        playable = playable,
                        mainRequester = main,
                        focusMod = { k -> focusMod(k).then(revealHead(k)) },
                        onPlay = onPlay,
                        onEpisodes = { onEpisodes(key) },
                        account = account,
                        onFavorite = { ifUser(actions.toggleFavorite) },
                        onCollection = { ifUser { sheet = AccountSheet.Collection } },
                        onRate = { ifUser { sheet = AccountSheet.Rating } },
                        onDescription = { fullText = true },
                        modifier = Modifier.onGloballyPositioned { spans["header"] = it },
                    )
                }
                if (r.episodes.isNotEmpty()) {
                    item(key = "episodes") {
                        Episodes(
                            r, timecodes, focusMod = ::focusMod, entries = rowEntries,
                            onPlay = { ep -> onPlay(PlayerRoute(key, ep.id)) },
                            onMenu = { menuFor = it },
                            modifier = Modifier.padding(top = 8.dp).then(revealArea("episodes")),
                        )
                    }
                }
                if (r.members.isNotEmpty()) {
                    item(key = "team") {
                        ReleaseTeam(
                            r.members,
                            onMember = { member = it },
                            // чип и подпись группы рядом; сверху запас под заголовок «Команда»
                            chipModifier = { k -> focusMod(k).then(revealArea(k, titleRoom)) },
                            modifier = Modifier.padding(top = AppDimens.RowGap),
                        )
                    }
                }
                item(key = "more") {
                    More(
                        data, focusMod = ::focusMod, entries = rowEntries, onOpenRelease = onOpenRelease, onFranchise = onFranchise,
                        rowModifier = { k -> revealArea(k) },
                        modifier = Modifier.padding(top = AppDimens.RowGap).then(
                            if (data.franchise == null && data.similar.isEmpty()) revealArea("more") else Modifier,
                        ),
                    )
                }
            }
        }
    }
    if (fullText) DescriptionDialog(r, onClose = { fullText = false })
    menuFor?.let { ep ->
        val tc = timecodes[ep.id]
        val dur = tc?.durationSec?.takeIf { it > 0 } ?: ep.duration ?: 0
        EpisodeMenu(
            r, ep,
            watched = tc != null && (tc.watched || PlaybackRules.isWatched(tc.positionSec, dur, ep.ending)),
            hasProgress = tc != null,
            actions = menu.copy(playFromStart = { onPlay(PlayerRoute(key, it.id, fromBeginning = true)) }),
            onClose = { menuFor = null },
            synced = account.signedIn,
        )
    }
    when (sheet) {
        AccountSheet.Collection -> CollectionSheet(r, account.collection, onPick = { actions.setCollection(it); sheet = AccountSheet.None }, onClose = { sheet = AccountSheet.None })
        AccountSheet.Rating -> RatingSheet(account.rating, onPick = { actions.setRating(it); sheet = AccountSheet.None }, onClose = { sheet = AccountSheet.None })
        AccountSheet.None -> Unit
    }
    member?.let { m ->
        val roles = r.members.filter { it.nickname.equals(m.nickname, ignoreCase = true) }.mapNotNull { it.role?.description }.distinct()
        MemberSheet(m, roles, data.team, onTeam = { member = null; onTeam() }, onClose = { member = null })
    }
}

// ——— верх страницы ———

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Header(
    r: ReleaseDto,
    offline: Boolean,
    onOnline: () -> Unit,
    timecodes: Map<String, LocalTimecode>,
    playable: List<EpisodeDto>,
    mainRequester: FocusRequester,
    focusMod: (String) -> Modifier,
    onPlay: (PlayerRoute) -> Unit,
    onEpisodes: () -> Unit,
    account: ReleaseAccount,
    onFavorite: () -> Unit,
    onCollection: () -> Unit,
    onRate: () -> Unit,
    onDescription: () -> Unit,
    modifier: Modifier,
) {
    val key = r.alias.ifEmpty { r.id.toString() }
    Row(modifier.padding(start = AppDimens.SafeH, end = AppDimens.SafeH, top = AppDimens.SafeV + 20.dp - garlandRoom())) {
        Box(Modifier.size(180.dp, 256.dp).cardDecor(r.id).clip(RoundedCornerShape(AppDimens.RadiusCard)).background(AppColors.Card)) {
            AsyncImage(model = rememberImageRequest(ImageUrlResolver.resolve(r.poster?.best())), contentDescription = null, modifier = Modifier.fillMaxSize(), contentScale = androidx.compose.ui.layout.ContentScale.Crop)
        }
        Spacer(Modifier.width(30.dp))
        Column(Modifier.weight(1f).widthIn(max = 680.dp)) {
            TagLine(tagsOf(LocalResources.current, r), r.notification)
            Spacer(Modifier.height(12.dp))
            Text(r.name.main, style = AppType.Display, maxLines = 2, overflow = TextOverflow.Ellipsis)
            r.name.english?.takeIf { it.isNotBlank() }?.let {
                Text(it, style = AppType.BodyL, color = AppColors.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Spacer(Modifier.height(6.dp))
            val res = LocalResources.current
            val meta = listOfNotNull(episodesOf(res, r), r.averageDuration?.let { res.getString(R.string.release_minutes_approx, it) }) + r.genres.map { it.name }
            Text(meta.joinToString("  •  "), style = AppType.BodyL, color = AppColors.Muted, maxLines = 2, overflow = TextOverflow.Ellipsis)

            if (r.isBlockedByGeo || r.isBlockedByCopyrights) {
                Spacer(Modifier.height(10.dp))
                Banner(stringResource(if (r.isBlockedByGeo) R.string.release_geo_blocked else R.string.release_copyright_blocked))
            }
            // без сети: показана сохранённая версия (§6.4); справа сверху места нет — там теги
            if (offline) {
                Spacer(Modifier.height(10.dp))
                com.anilibertytv.box.feature.common.OfflineBadge(onOnline, edge = false)
            }
            Spacer(Modifier.height(16.dp))

            // кнопки: «Продолжить» / «Смотреть», «Эпизоды», избранное
            val cont = ContinueWatching.forRelease(timecodes.values.toList(), r.id, r.episodes)
            ButtonLine {
                val first = playable.firstOrNull()
                // досмотрено всё, что вышло, а новые серии ещё будут: не с первой, а последнюю
                val again = ContinueWatching.upToDate(timecodes.values.toList(), r)?.takeIf { it.hasHls }
                when {
                    cont != null && !cont.isNext -> AppButton(
                        stringResource(R.string.release_continue),
                        extra = stringResource(R.string.release_continue_at, cont.episodeNumber, PlaybackRules.clock(cont.positionSec.toLong())),
                        onClick = { onPlay(PlayerRoute(key, cont.episodeId, startSec = cont.positionSec)) },
                        icon = AppIcons.Play, primary = true,
                        modifier = Modifier.focusRequester(mainRequester).then(focusMod("play")),
                    )
                    cont != null -> AppButton(
                        stringResource(R.string.release_watch_episode, cont.episodeNumber),
                        onClick = { onPlay(PlayerRoute(key, cont.episodeId, startSec = 0)) },
                        icon = AppIcons.Play, primary = true,
                        modifier = Modifier.focusRequester(mainRequester).then(focusMod("play")),
                    )
                    again != null -> AppButton(
                        stringResource(R.string.release_rewatch_episode, again.number),
                        onClick = { onPlay(PlayerRoute(key, again.id, startSec = 0)) },
                        icon = AppIcons.Play, primary = true,
                        modifier = Modifier.focusRequester(mainRequester).then(focusMod("play")),
                    )
                    first != null -> AppButton(
                        stringResource(R.string.action_watch),
                        onClick = { onPlay(PlayerRoute(key, first.id)) },
                        icon = AppIcons.Play, primary = true,
                        modifier = Modifier.focusRequester(mainRequester).then(focusMod("play")),
                    )
                }
                if (r.episodes.isNotEmpty()) {
                    AppButton(
                        "", onClick = onEpisodes, icon = AppIcons.List, contentDescription = stringResource(R.string.release_episodes),
                        modifier = (if (first == null) Modifier.focusRequester(mainRequester) else Modifier).then(focusMod("episodesBtn")),
                    )
                }
                // анонс без серий: ни «Смотреть», ни «Эпизодов» — фокус на ♥, иначе экран оставался без фокуса
                // и его забирало боковое меню
                val noMain = cont == null && first == null && r.episodes.isEmpty()
                FavoriteButton(
                    account.favorite, if (account.signedIn) account.favorites else r.favorites, onClick = onFavorite,
                    modifier = (if (noMain) Modifier.focusRequester(mainRequester) else Modifier).then(focusMod("fav")),
                )
                CollectionButton(account.collection, onClick = onCollection, modifier = focusMod("collection"))
            }
            if (playable.isEmpty() && r.episodes.isNotEmpty()) {
                Spacer(Modifier.height(10.dp))
                Banner(stringResource(R.string.release_external_only))
            }
            Spacer(Modifier.height(18.dp))
            Ratings(r, rateButton = { RateButton(account.rating, onClick = onRate, modifier = focusMod("rate")) })
            r.description?.takeIf { it.isNotBlank() }?.let { d ->
                Spacer(Modifier.height(14.dp))
                Description(d, onDescription, focusMod("desc"))
            }
        }
    }
}

private fun tagsOf(res: Resources, r: ReleaseDto): List<String> = listOfNotNull(
    // статус — как на сайте: «Онгоинг», пока аниме выходит, иначе — что с озвучкой
    // и день, по которому выходят серии: раньше его было видно только в «Расписании»
    res.getString(if (r.isOngoing) R.string.release_ongoing else dubbingTag(r)).let { status ->
        r.airDay?.let { res.getString(R.string.air_day_status, status, res.getStringArray(R.array.air_days)[it - 1]) } ?: status
    },
    r.ageRating?.label,
    r.type?.description,
    r.year?.toString(),
    r.season?.description,
)

/**
 * Озвучка (`is_in_production`), как на сайте: «В озвучке»; есть серии или релиз заблокирован —
 * «Озвучка завершена»; ни того ни другого — «Анонс».
 */
@androidx.annotation.StringRes
internal fun dubbingTag(r: ReleaseDto): Int = when {
    r.isInProduction -> R.string.release_dubbing
    r.episodes.isNotEmpty() || r.isBlockedByGeo || r.isBlockedByCopyrights -> R.string.release_dubbing_done
    else -> R.string.release_announce
}

/**
 * Теги (§3.7 п.8): что не влезло, сворачивается в «+N». Статус и возраст видны всегда:
 * если рядом с ними не помещается оранжевое предупреждение, оно уходит второй строкой.
 */
@Composable
private fun TagLine(tags: List<String>, warning: String?) {
    SubcomposeLayout { constraints ->
        val max = constraints.maxWidth
        val loose = Constraints(maxWidth = max)
        val gap = 8.dp.roundToPx()
        val tagPl = subcompose("tags") { tags.forEach { Tag(it) } }.map { it.measure(loose) }
        val warnPl = warning?.let { subcompose("warn") { Tag(it, warning = true) }.first().measure(loose) }
        val plus = HashMap<Int, androidx.compose.ui.layout.Placeable>()
        fun plusOf(shown: Int) = plus.getOrPut(shown) { subcompose("plus$shown") { Tag("+${tagPl.size - shown}") }.first().measure(loose) }
        fun tagsWidth(shown: Int): Int =
            tagPl.take(shown).sumOf { it.width + gap } + (if (shown < tagPl.size) plusOf(shown).width + gap else 0)
        // сколько тегов влезает в [room], не меньше [min]
        fun fit(room: Int, min: Int): Int {
            var n = tagPl.size
            while (n > min && tagsWidth(n) > room) n--
            return n
        }
        val keep = minOf(2, tagPl.size) // статус и возраст
        val oneLine = warnPl == null || tagsWidth(fit(max - warnPl.width - gap, keep)) + warnPl.width <= max
        val shown = if (oneLine) fit(max - (warnPl?.let { it.width + gap } ?: 0), minOf(1, tagPl.size)) else fit(max, minOf(1, tagPl.size))
        val line1 = tagPl.take(shown) + listOfNotNull(if (shown < tagPl.size) plusOf(shown) else null) + listOfNotNull(warnPl.takeIf { oneLine })
        val h1 = line1.maxOfOrNull { it.height } ?: 0
        val second = if (!oneLine) warnPl else null
        val h = h1 + (second?.let { gap + it.height } ?: 0)
        layout(max, h) {
            var x = 0
            line1.forEach { p ->
                if (x + p.width <= max) p.place(x, (h1 - p.height) / 2)
                x += p.width + gap
            }
            second?.place(0, h1 + gap)
        }
    }
}

@Composable
private fun Tag(text: String, warning: Boolean = false) {
    Row(
        Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(if (warning) AppColors.Warning.copy(alpha = 0.16f) else Color.White.copy(alpha = 0.1f))
            .padding(horizontal = 12.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (warning) {
            Icon(AppIcons.Info, contentDescription = null, tint = AppColors.Warning, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(6.dp))
        }
        Text(text, style = AppType.Label, color = if (warning) AppColors.Warning else AppColors.Text, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun Banner(text: String) {
    Row(
        Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(AppColors.Warning.copy(alpha = 0.16f))
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(AppIcons.Alert, contentDescription = null, tint = AppColors.Warning, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text(text, style = AppType.Body, color = AppColors.Warning)
    }
}

/** «9.4 · 241 оценка зрителей | Шикимори 7.75 | MAL 8.30». */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Ratings(r: ReleaseDto, rateButton: @Composable () -> Unit) {
    // с крупным текстом кнопка оценки переносится на следующую строку, а не сжимается
    FlowRow(itemVerticalAlignment = Alignment.CenterVertically, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        val avg = r.rating?.average
        if (avg != null && avg > 0) {
            Column {
                Text(String.format(Locale.US, "%.1f", avg), style = AppType.Display.copy(fontSize = 40.sp), maxLines = 1)
                Text(votesText(r.rating?.votes ?: 0), style = AppType.Caption, color = AppColors.Muted, maxLines = 1)
            }
            Spacer(Modifier.width(26.dp))
            Box(Modifier.width(1.dp).height(44.dp).background(AppColors.Border))
            Spacer(Modifier.width(26.dp))
        }
        listOfNotNull(r.shikimori?.rating?.let { stringResource(R.string.release_shikimori) to it }, r.mal?.rating?.let { "MAL" to it }).forEach { (name, v) ->
            Column(Modifier.padding(end = 28.dp)) {
                Text(name, style = AppType.Caption, color = AppColors.Faint, maxLines = 1)
                Text(String.format(Locale.US, "%.2f", v), style = AppType.H2, maxLines = 1)
            }
        }
        Spacer(Modifier.width(4.dp))
        rateButton()
    }
}

@Composable
fun votesText(n: Int) = pluralStringResource(R.plurals.fmt_votes, n, n)

/** Описание на 3 строки; OK открывает полный текст (§4.4). */
@Composable
private fun Description(text: String, onOpen: () -> Unit, modifier: Modifier) {
    val shape = RoundedCornerShape(AppDimens.RadiusButton)
    val interaction = rememberInteractions()
    Surface(
        onClick = onOpen,
        interactionSource = interaction,
        // текст ровно по левому краю остальных строк, а подложка фокуса выходит на 8 dp влево
        modifier = modifier.offset(x = (-8).dp).tvFocus(FocusScale.Button, shape, interaction = interaction),
        shape = ClickableSurfaceDefaults.shape(shape),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1f),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = Color.Transparent,
            focusedContainerColor = Color.White.copy(alpha = 0.08f),
            contentColor = AppColors.Text,
            focusedContentColor = AppColors.Text,
        ),
    ) {
        Text(
            text.replace(Regex("\\s+"), " ").trim(),
            style = AppType.BodyL,
            color = AppColors.Text.copy(alpha = 0.85f),
            maxLines = 3,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
        )
    }
}

@Composable
private fun DescriptionDialog(r: ReleaseDto, onClose: () -> Unit) {
    val focus = remember { FocusRequester() }
    val scroll = rememberScrollState()
    AppDialog(onDismissRequest = onClose) {
        Box(Modifier.fillMaxSize().background(AppColors.Bg.copy(alpha = 0.7f)), contentAlignment = Alignment.Center) {
            DialogPanel(Modifier.heightIn(max = 460.dp).notesKeys(scroll), maxWidth = 640.dp) {
                Column {
                    Text(r.name.main, style = AppType.H2, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Spacer(Modifier.height(12.dp))
                    Column(Modifier.weight(1f, fill = false).bottomFade(scroll).verticalScroll(scroll)) {
                        Text(r.description.orEmpty().trim(), style = AppType.BodyL, color = AppColors.Muted)
                    }
                    Spacer(Modifier.height(16.dp))
                    CloseRow(scroll, focus, onClose)
                }
            }
        }
    }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
}

// ——— эпизоды ———

@Composable
private fun Episodes(
    r: ReleaseDto,
    timecodes: Map<String, LocalTimecode>,
    focusMod: (String) -> Modifier,
    entries: MutableMap<String, RowEntry>,
    onPlay: (EpisodeDto) -> Unit,
    onMenu: (EpisodeDto) -> Unit,
    modifier: Modifier,
) {
    // больше 50 эпизодов — чипы-диапазоны «1–50», «51–100»… (§4.4)
    val chunks = r.episodes.chunked(50)
    var range by rememberSaveable { mutableIntStateOf(0) }
    val shown = chunks.getOrElse(range) { chunks.first() }
    Column(modifier) {
        val total = totalFor(r.episodes.size, r.episodesTotal)
        val count = if (total != null) stringResource(R.string.fmt_of, r.episodes.size.toString(), total.toString()) else Format.episodes(LocalResources.current, r.episodes.size)
        RowHeader(stringResource(R.string.release_episodes), listOfNotNull(count, downloadHint(r)).joinToString(" · "))
        if (chunks.size > 1) {
            Spacer(Modifier.height(10.dp))
            LazyRow(contentPadding = PaddingValues(horizontal = AppDimens.SafeH), horizontalArrangement = spacedBy(8.dp)) {
                items(chunks.size) { i ->
                    val from = chunks[i].first().number
                    val to = chunks[i].last().number
                    RangeChip("$from–$to", selected = i == range, onClick = { range = i })
                }
            }
        }
        Spacer(Modifier.height(4.dp))
        // своя прокрутка у каждого диапазона: иначе после 40-й серии «51–100» начинался с 90-й
        val entry = key(range) { rememberRowEntry() }
        RowInMap(entries, "ep", entry)
        PivotRow(pivot = AppDimens.SafeH, entry = entry) {
            LazyRow(
                state = entry.state,
                contentPadding = PaddingValues(horizontal = AppDimens.SafeH, vertical = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(AppDimens.CardGap),
                modifier = Modifier.fillMaxWidth().then(entry.rowModifier),
            ) {
                itemsIndexed(shown, key = { _, ep -> ep.id }) { i, ep ->
                    val tc = timecodes[ep.id]
                    val dur = tc?.durationSec?.takeIf { it > 0 } ?: ep.duration ?: 0
                    val watched = tc != null && (tc.watched || PlaybackRules.isWatched(tc.positionSec, dur, ep.ending))
                    EpisodeCard(
                        preview = ImageUrlResolver.resolve(ep.preview?.best()),
                        fallback = ImageUrlResolver.resolve(r.poster?.best()),
                        number = ep.number,
                        title = stringResource(R.string.episode_n, ep.number),
                        subtitle = ep.name?.takeIf { it.isNotBlank() },
                        chip = Format.episodeChip(LocalResources.current, dur, ep.publishedAt),
                        progress = tc?.let { if (dur > 0) it.positionSec.toFloat() / dur else null },
                        watched = watched,
                        downloaded = downloadOf(ep.id)?.percent,
                        onClick = { onPlay(ep) },
                        onLongClick = { onMenu(ep) },
                        modifier = entry.item(i).then(focusMod("ep:${ep.id}")),
                    )
                }
            }
        }
    }
}

@Composable
private fun RangeChip(text: String, selected: Boolean, onClick: () -> Unit) {
    Surface(
        interactionSource = rememberInteractions(),
        onClick = onClick,
        shape = ClickableSurfaceDefaults.shape(CircleShape),
        scale = ClickableSurfaceDefaults.scale(focusedScale = FocusScale.Button),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = if (selected) AppColors.Brand else Color.White.copy(alpha = 0.1f),
            contentColor = AppColors.Text,
            focusedContainerColor = AppColors.Text,
            focusedContentColor = AppColors.Bg,
        ),
    ) {
        Text(text, style = AppType.Label, maxLines = 1, modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp))
    }
}

// ——— ниже: франшиза, похожие, оценки, QR ———

@Composable
private fun More(
    data: ReleaseData,
    focusMod: (String) -> Modifier,
    entries: MutableMap<String, RowEntry>,
    onOpenRelease: (String) -> Unit,
    onFranchise: (String) -> Unit,
    modifier: Modifier,
    rowModifier: (String) -> Modifier = { Modifier },
) {
    val r = data.release
    Row(modifier.fillMaxWidth().padding(end = AppDimens.SafeH)) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(AppDimens.RowGap)) {
            // все части по порядку сайта, вместе с этой (§4.4): видно, какой это сезон и что дальше
            val all = data.franchise?.releases?.sortedBy { it.sortOrder }?.mapNotNull { it.release }.orEmpty()
            val parts = all.filter { it.id != r.id }
            if (parts.isNotEmpty()) {
                val fr = data.franchise
                val here = stringResource(R.string.release_franchise_here)
                PosterRow(
                    stringResource(R.string.release_franchise),
                    fr?.name,
                    all.ifEmpty { parts },
                    focusMod,
                    entries,
                    onOpenRelease,
                    current = r.id,
                    label = { x -> if (x.id == r.id) listOf(here) else partLabel(x) },
                    modifier = rowModifier("franchiseRow"),
                ) {
                    if (fr != null) {
                        AllTile(
                            stringResource(R.string.franchise_all),
                            Format.parts(LocalResources.current, fr.releases.size.takeIf { it > 0 } ?: fr.totalReleases ?: 0),
                            AppIcons.Layers,
                            onClick = { onFranchise(fr.id) },
                            modifier = focusMod("franchiseAll"),
                        )
                    }
                }
            }
            if (data.similar.isNotEmpty()) {
                PosterRow(stringResource(R.string.release_similar), null, data.similar, focusMod, entries, onOpenRelease, modifier = rowModifier("similarRow"))
            }
            val nothingFocusable = parts.isEmpty() && data.similar.isEmpty()
            if (nothingFocusable) Spacer(Modifier.height(1.dp))
        }
        Column(Modifier.width(340.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
            r.rating?.takeIf { it.votes > 0 && it.distribution.isNotEmpty() }?.let { RatingCard(it.average ?: 0.0, it.votes, it.distribution) }
            QrCard(siteUrl(r), focusable = data.franchise == null && data.similar.isEmpty(), focusMod = focusMod)
        }
    }
}

@Composable
private fun PosterRow(
    title: String,
    subtitle: String?,
    items: List<ReleaseDto>,
    focusMod: (String) -> Modifier,
    entries: MutableMap<String, RowEntry>,
    onOpen: (String) -> Unit,
    current: Int? = null,
    label: (ReleaseDto) -> List<String> = { emptyList() },
    modifier: Modifier = Modifier,
    trailing: (@Composable () -> Unit)? = null,
) {
    Column(modifier) {
        val above = rememberFocusTitle()
        RowHeader(title, subtitle, focused = above)
        Spacer(Modifier.height(4.dp))
        val entry = rememberRowEntry()
        RowInMap(entries, title, entry)
        PivotRow(pivot = AppDimens.SafeH, entry = entry) {
            LazyRow(
                state = entry.state,
                contentPadding = PaddingValues(horizontal = AppDimens.SafeH, vertical = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(AppDimens.CardGap),
                modifier = Modifier.fillMaxWidth().then(entry.rowModifier),
            ) {
                itemsIndexed(items, key = { _, x -> x.id }, contentType = { _, _ -> "card" }) { i, x ->
                    PosterCard(
                        title = x.name.main,
                        poster = ImageUrlResolver.resolve(x.poster?.best()),
                        rating = x.rating?.average,
                        releaseId = x.id,
                        label = label(x),
                        // эта же страница: никуда не переходим
                        onClick = { if (x.id != current) onOpen(x.alias.ifEmpty { x.id.toString() }) },
                        modifier = entry.item(i).then(focusMod("$title:${x.id}")).focusTitle(above, x.name.main)
                            .then(if (i == items.lastIndex && trailing == null) EndOfRow else Modifier),
                    )
                }
                if (trailing != null) item(key = "trailing", contentType = "trailing") { Box(EndOfRow) { trailing() } }
            }
        }
    }
}

/** «2024 · ТВ» на постере части франшизы, а если не влезает — «2024». */
private fun partLabel(r: ReleaseDto): List<String> {
    val year = r.year?.toString() ?: return listOfNotNull(r.type?.description)
    return listOfNotNull(r.type?.description?.let { "$year · $it" }, year)
}

/** → с последней карточки ряда никуда не ведёт: иначе фокус прыгал по диагонали наверх, на озвучку. */
private val EndOfRow = Modifier.focusProperties { right = FocusRequester.Cancel }

/** Гистограмма оценок 10 → 1 (§13.1 п.7, макет 07). */
@Composable
private fun RatingCard(average: Double, votes: Int, distribution: Map<String, Int>) {
    val max = (distribution.values.maxOrNull() ?: 0).coerceAtLeast(1)
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(AppDimens.RadiusPanel))
            .background(AppColors.Surface.copy(alpha = 0.92f))
            .border(1.dp, AppColors.Hairline, RoundedCornerShape(AppDimens.RadiusPanel))
            .padding(20.dp),
    ) {
        Row(verticalAlignment = Alignment.Bottom) {
            Text(String.format(Locale.US, "%.1f", average), style = AppType.H1, maxLines = 1)
            Spacer(Modifier.width(10.dp))
            Text(votesText(votes), style = AppType.Body, color = AppColors.Muted, maxLines = 2, modifier = Modifier.padding(bottom = 4.dp))
        }
        Spacer(Modifier.height(12.dp))
        for (score in 10 downTo 1) {
            val n = distribution[score.toString()] ?: 0
            // не меньше 16 dp, но с крупным шрифтом строка растёт: иначе цифры налезают друг на друга
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.heightIn(min = 16.dp)) {
                Text("$score", style = AppType.Caption, color = AppColors.Muted, maxLines = 1, modifier = Modifier.width(26.dp))
                Box(Modifier.weight(1f).height(6.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.1f))) {
                    Box(Modifier.fillMaxWidth(n.toFloat() / max).height(6.dp).clip(CircleShape).background(if (n * 3 >= max) AppColors.Brand else AppColors.Brand.copy(alpha = 0.6f)))
                }
                Text("$n", style = AppType.Caption, color = AppColors.Muted, maxLines = 1, modifier = Modifier.width(40.dp).padding(start = 10.dp))
            }
        }
    }
}

/** QR «Открыть на телефоне» (§4.4). Фокусируется, только если ниже нет рядов: иначе до него не дойти. */
@Composable
private fun QrCard(url: String, focusable: Boolean, focusMod: (String) -> Modifier) {
    val content: @Composable () -> Unit = {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            QrCode(url, 96.dp)
            Spacer(Modifier.width(16.dp))
            Column {
                Text(stringResource(R.string.release_qr_title), style = AppType.BodyStrong.copy(fontSize = 18.sp), maxLines = 2)
                Spacer(Modifier.height(4.dp))
                Text(stringResource(R.string.release_qr_text), style = AppType.Caption, color = AppColors.Muted)
            }
        }
    }
    val shape = RoundedCornerShape(AppDimens.RadiusPanel)
    if (focusable) {
        val interaction = rememberInteractions()
        Surface(
            onClick = {},
            interactionSource = interaction,
            modifier = focusMod("qr").fillMaxWidth().tvFocus(FocusScale.Wide, shape, interaction = interaction),
            shape = ClickableSurfaceDefaults.shape(shape),
            scale = ClickableSurfaceDefaults.scale(focusedScale = 1f),
            colors = ClickableSurfaceDefaults.colors(containerColor = AppColors.Surface, focusedContainerColor = AppColors.Surface),
        ) { content() }
    } else {
        Box(
            Modifier.fillMaxWidth().clip(shape).background(AppColors.Surface.copy(alpha = 0.92f))
                .border(1.dp, AppColors.Hairline, shape),
        ) { content() }
    }
}

@Composable
private fun ReleaseSkeleton() {
    Row(Modifier.fillMaxSize().padding(start = AppDimens.SafeH, top = AppDimens.SafeV + 20.dp)) {
        Skeleton(Modifier.size(180.dp, 256.dp))
        Spacer(Modifier.width(30.dp))
        Column {
            Skeleton(Modifier.width(360.dp).height(28.dp))
            Spacer(Modifier.height(16.dp))
            Skeleton(Modifier.width(460.dp).height(44.dp))
            Spacer(Modifier.height(14.dp))
            Skeleton(Modifier.width(380.dp).height(18.dp))
            Spacer(Modifier.height(22.dp))
            Skeleton(Modifier.width(300.dp).height(40.dp))
        }
    }
}
