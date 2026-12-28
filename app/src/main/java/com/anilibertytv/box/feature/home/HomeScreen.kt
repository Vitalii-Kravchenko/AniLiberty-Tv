package com.anilibertytv.box.feature.home

import com.anilibertytv.shared.schedule.airDay
import com.anilibertytv.box.core.prefetch.DownloadGroup
import com.anilibertytv.box.feature.common.keepErrorWhileLoading
import com.anilibertytv.box.feature.common.OfflineBadge
import com.anilibertytv.box.feature.genres.FranchiseCard
import com.anilibertytv.box.feature.genres.GenreTile
import com.anilibertytv.box.feature.genres.years
import com.anilibertytv.shared.catalog.totalFor
import com.anilibertytv.shared.model.FranchiseDto
import com.anilibertytv.shared.model.GenreDto
import com.anilibertytv.box.core.datastore.HomeRow
import com.anilibertytv.shared.model.VideoDto

import com.anilibertytv.box.core.designsystem.VideoCard
import com.anilibertytv.box.core.designsystem.OnScreenReturn
import com.anilibertytv.box.core.designsystem.rememberFocusMemory

import androidx.compose.ui.graphics.vector.ImageVector

import com.anilibertytv.box.core.designsystem.prefetchBackdrop
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.LocalContext
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.withFrameNanos
import com.anilibertytv.box.core.designsystem.requestFocusAfterFrame
import com.anilibertytv.box.navigation.RailItem
import com.anilibertytv.box.navigation.OnPageStart
import com.anilibertytv.box.core.util.AppLocale
import android.content.res.Resources
import androidx.compose.ui.platform.LocalResources
import com.anilibertytv.box.R
import androidx.compose.ui.res.stringResource
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Icon
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import com.anilibertytv.box.core.designsystem.AppButton
import com.anilibertytv.box.core.designsystem.AppColors
import com.anilibertytv.box.core.designsystem.AppDimens
import com.anilibertytv.box.core.designsystem.AppIcons
import com.anilibertytv.box.core.designsystem.AppType
import com.anilibertytv.box.core.designsystem.FocusTitleState
import com.anilibertytv.box.core.designsystem.RunningTitle
import com.anilibertytv.box.core.designsystem.EpisodeCard
import com.anilibertytv.box.core.designsystem.HeroBackdrop
import com.anilibertytv.box.core.data.CoverEntry
import com.anilibertytv.box.core.data.ReleaseText
import com.anilibertytv.box.core.data.oneLineDescription
import com.anilibertytv.box.core.designsystem.NoAutoScroll
import com.anilibertytv.box.core.designsystem.toTop
import com.anilibertytv.box.core.designsystem.LocalDpadHold
import com.anilibertytv.box.core.designsystem.LocalEndPress
import com.anilibertytv.box.core.designsystem.Motion
import com.anilibertytv.box.core.designsystem.PivotRow
import com.anilibertytv.box.core.designsystem.RowEntry
import com.anilibertytv.box.core.designsystem.RowInMap
import com.anilibertytv.box.core.designsystem.rememberRowEntry
import com.anilibertytv.box.core.designsystem.PosterCard
import com.anilibertytv.box.core.designsystem.Skeleton
import com.anilibertytv.box.core.util.Format
import com.anilibertytv.box.core.util.UiState
import com.anilibertytv.box.feature.common.ConfirmDialog
import com.anilibertytv.box.feature.common.ErrorState
import com.anilibertytv.box.navigation.PlayerRoute
import com.anilibertytv.shared.image.ImageUrlResolver
import com.anilibertytv.shared.model.PromotionDto
import com.anilibertytv.shared.model.ReleaseDto
import com.anilibertytv.shared.model.ScheduleItemDto
import com.anilibertytv.shared.progress.ContinueItem
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Locale

/** Что показывает верх главной: промо-слайд или сфокусированная карточка (§4.3). */
data class HeroInfo(
    val overline: String,
    val title: String,
    val meta: AnnotatedString,
    val genres: String,
    val description: String?,
    val backdrop: String?,
    /** Промо без релиза (объявление проекта или реклама): вместо текста — баннер (§4.3, §7.6). */
    val promo: PromotionDto? = null,
    /** Релиз, чей широкий фоновый кадр заменяет [backdrop], когда он известен. */
    val coverId: Int? = null,
)

@Composable
fun HomeScreen(
    onOpenRelease: (String) -> Unit,
    onPlay: (PlayerRoute) -> Unit,
    onLogin: () -> Unit,
    onExit: () -> Unit,
    onReady: () -> Unit = {},
    holdContent: Boolean = false,
    splashing: Boolean = false,
    onOpenGenre: (GenreDto) -> Unit = {},
    onOpenFranchise: (String) -> Unit = {},
    onDownloads: () -> Unit = {},
    viewModel: HomeViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val shown = !holdContent && state !is UiState.Loading
    // заставка ждёт данные главной (или ошибку), §4.1 п.3. Сигнал — через два кадра после
    // появления главной: первая сборка экрана тяжёлая и не должна совпасть с полётом логотипа
    LaunchedEffect(shown) {
        if (shown) {
            withFrameNanos { }
            withFrameNanos { }
            onReady()
        }
    }
    val cont by viewModel.continueWatching.collectAsStateWithLifecycle()
    val hint by viewModel.loginHint.collectAsStateWithLifecycle()
    val signedIn by viewModel.signedIn.collectAsStateWithLifecycle()
    val newEpisodes by viewModel.newEpisodes.collectAsStateWithLifecycle()
    val rows by viewModel.rows.collectAsStateWithLifecycle()
    val favoriteUpdates by viewModel.favoriteUpdates.collectAsStateWithLifecycle()
    // State, а не значение: новый кадр перерисовывает только фон, а не всю главную
    val covers = viewModel.covers.collectAsStateWithLifecycle()
    val texts by viewModel.texts.collectAsStateWithLifecycle()
    val downloads by viewModel.downloads.collectAsStateWithLifecycle()
    // вернулись на главную (из плеера, с сайта, включили телевизор) — свежий «Продолжить просмотр»
    // аккаунта, не чаще раза в 2 мин, и сама главная, если показана давно
    LifecycleResumeEffect(Unit) {
        viewModel.onShown()
        onPauseOrDispose { }
    }
    // пока идёт вступление заставки, главная под ней не собирается: данные грузятся,
    // а тяжёлая первая сборка экрана ждёт паузы после вступления
    if (holdContent) {
        Box(Modifier.fillMaxSize())
    } else {
        HomeContent(
            state = state,
            continueItems = cont,
            loginHint = hint,
            deviceOnly = !signedIn,
            onRetry = viewModel::retry,
            onOpenRelease = onOpenRelease,
            onPlay = onPlay,
            onLogin = onLogin,
            onHideHint = viewModel::hideLoginHint,
            onPromoShown = viewModel::promoShown,
            onPromoOpened = viewModel::promoOpened,
            newEpisodes = newEpisodes,
            rows = rows,
            favoriteUpdates = favoriteUpdates,
            onOpenGenre = onOpenGenre,
            onOpenFranchise = onOpenFranchise,
            covers = covers,
            onWantCover = viewModel::wantCover,
            texts = texts,
            downloads = downloads,
            onDownloads = onDownloads,
        )
    }
    // Назад на главной — «Выйти?» (§2.1, §4.3); пока поверх заставка — выход сразу, его ловит AppRoot
    var askExit by remember { mutableStateOf(false) }
    BackHandler(enabled = !splashing) { askExit = true }
    if (askExit) {
        ConfirmDialog(
            title = stringResource(R.string.home_exit_title),
            confirm = stringResource(R.string.action_exit),
            dismiss = stringResource(R.string.action_stay),
            onConfirm = onExit,
            onDismiss = { askExit = false },
        )
    }
}

@Composable
fun HomeContent(
    state: UiState<HomeData>,
    continueItems: List<ContinueItem>,
    loginHint: Boolean,
    onRetry: () -> Unit,
    deviceOnly: Boolean = true,
    onOpenRelease: (String) -> Unit = {},
    onPlay: (PlayerRoute) -> Unit = {},
    onLogin: () -> Unit = {},
    onHideHint: () -> Unit = {},
    onPromoShown: (PromotionDto) -> Unit = {},
    onPromoOpened: (PromotionDto) -> Unit = {},
    newEpisodes: List<ReleaseDto> = emptyList(),
    rows: List<HomeRow> = HomeRow.entries,
    favoriteUpdates: List<ReleaseDto> = emptyList(),
    onOpenGenre: (GenreDto) -> Unit = {},
    onOpenFranchise: (String) -> Unit = {},
    covers: State<Map<Int, CoverEntry>> = NoCovers,
    onWantCover: (Int) -> Unit = {},
    texts: Map<Int, ReleaseText> = emptyMap(),
    /** Скачанные серии: видны, только когда интернета нет. */
    downloads: List<DownloadGroup> = emptyList(),
    onDownloads: () -> Unit = {},
) {
    when (val state = state.keepErrorWhileLoading()) {
        UiState.Loading -> HomeSkeleton()
        UiState.Empty -> ErrorState(stringResource(R.string.home_empty_title), stringResource(R.string.home_empty_text), onRetry)
        is UiState.Error -> ErrorState(
            stringResource(R.string.home_offline_title),
            stringResource(R.string.home_offline_text),
            onRetry,
            details = state.message,
            extra = if (downloads.isEmpty()) null else ({ AppButton(stringResource(R.string.download_what), onClick = onDownloads, icon = AppIcons.Download) }),
        )
        is UiState.Content -> HomeLoaded(state.data, onRetry, continueItems, loginHint, deviceOnly, onOpenRelease, onPlay, onLogin, onHideHint, onPromoShown, onPromoOpened, newEpisodes, if (state.data.offline && downloads.isNotEmpty()) listOf(HomeRow.Downloads) + (rows - HomeRow.Downloads) else rows - HomeRow.Downloads, favoriteUpdates, onOpenGenre, onOpenFranchise, covers, onWantCover, texts, downloads)
    }
}

@Composable
private fun HomeLoaded(
    data: HomeData,
    onRetry: () -> Unit,
    continueItems: List<ContinueItem>,
    loginHint: Boolean,
    deviceOnly: Boolean,
    onOpenRelease: (String) -> Unit,
    onPlay: (PlayerRoute) -> Unit,
    onLogin: () -> Unit,
    onHideHint: () -> Unit,
    onPromoShown: (PromotionDto) -> Unit,
    onPromoOpened: (PromotionDto) -> Unit,
    newEpisodes: List<ReleaseDto>,
    rows: List<HomeRow>,
    favoriteUpdates: List<ReleaseDto>,
    onOpenGenre: (GenreDto) -> Unit,
    onOpenFranchise: (String) -> Unit,
    covers: State<Map<Int, CoverEntry>>,
    onWantCover: (Int) -> Unit,
    texts: Map<Int, ReleaseText>,
    downloads: List<DownloadGroup>,
) {
    val hold = LocalDpadHold.current
    val density = LocalDensity.current
    // крупный текст: в подписи «Продолжить просмотр» остаётся только подсказка
    val large = density.fontScale > 1.15f
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()

    var slide by rememberSaveable { mutableIntStateOf(0) }
    // вернулись к нижнему ряду: hero за краем экрана и сам о фокусе не скажет, а сверху нужно описание карточки
    val returned = remember { booleanArrayOf(listState.firstVisibleItemIndex > 0) }
    // фокус возвращается туда, где был до перехода на релиз или в плеер (§6.5)
    var lastFocus by rememberFocusMemory<String>()
    val res = LocalResources.current
    fun infoOf(key: String) = cardHero(key, res, data, continueItems, texts, newEpisodes, favoriteUpdates, downloads)
    // вернулись — описание той карточки, с которой ушли, с первого же кадра: пока фокус до неё не дошёл, наверху
    // успевал мелькнуть чужой слайд, и экран моргал
    var cardInfo by remember { mutableStateOf(lastFocus?.let(::infoOf)) }
    var shownCard by remember { mutableStateOf(cardInfo) }
    var heroFocused by remember { mutableStateOf(!returned[0] && shownCard == null) }
    // Наверху слайд, а не карточка. Не то же, что фокус: ушли с «Смотреть» в боковое меню — слайд остаётся,
    // раньше вместо него возвращалась карточка, на которой стояли последней
    var slideOnTop by remember { mutableStateOf(heroFocused) }
    val onCard = remember { booleanArrayOf(!heroFocused) }
    // серию посмотрели — «осталось» и номер серии меняются и в описании, а не только на карточке; и описание
    // аниме могло дойти, когда карточка уже в фокусе
    LaunchedEffect(continueItems, texts) {
        val key = lastFocus
        if (key?.startsWith("c:") == true && !heroFocused && shownCard != null) infoOf(key)?.let { cardInfo = it; shownCard = it }
    }
    val restore = remember { FocusRequester() }
    val watch = remember { FocusRequester() }

    val slides = data.slides
    if (slide >= slides.size) slide = 0
    // карточка в фокусе попадает в hero через 300 мс: при быстром листании лишнее не грузим (§4.3, §3.5)
    // фон заранее: за 300 мс он успевает загрузиться и декодироваться. При удержании стрелки — нет
    val context = LocalContext.current
    val window = LocalWindowInfo.current.containerSize
    LaunchedEffect(cardInfo) {
        if (returned[0] && cardInfo != null) {
            returned[0] = false
            shownCard = cardInfo
            if (onCard[0]) slideOnTop = false
            return@LaunchedEffect
        }
        delay(120)
        if (hold?.holding != true) prefetchBackdrop(context, cardInfo?.let { backdropFor(it, covers.value).first }, window)
        delay(180)
        shownCard = cardInfo
        if (onCard[0]) slideOnTop = false
    }
    // и фон следующего слайда — до автосмены
    LaunchedEffect(slide, slides.size) {
        if (slides.size > 1) {
            val next = slides[(slide + 1) % slides.size]
            val cover = next.release?.takeIf { !next.banner }?.let { covers.value[it.id]?.preview }
            prefetchBackdrop(context, cover ?: next.backdrop, window)
        }
    }
    // широкие кадры релизов из слайдов — сразу: их немного, а слайды сменяются сами
    LaunchedEffect(slides) {
        slides.forEach { s -> if (!s.banner) s.release?.let { onWantCover(it.id) } }
    }
    // автосмена слайдов каждые 8 с, только пока фокус в hero
    // «Подробнее» есть только у слайда с релизом: если фокус на ней, а следующий слайд —
    // объявление, сначала переносим фокус на главную кнопку, иначе он терялся и уходил в меню
    val detailsFocused = remember { booleanArrayOf(false) }
    val titleRunning = remember { mutableStateOf(false) }
    LaunchedEffect(heroFocused, slides.size) {
        if (heroFocused && slides.size > 1) {
            while (true) {
                delay(8000)
                // длинное название ещё бежит — дать дочитать
                while (titleRunning.value) delay(200)
                val next = (slide + 1) % slides.size
                if (detailsFocused[0] && slides[next].promo != null) {
                    runCatching { watch.requestFocus() }
                    withFrameNanos { }
                }
                slide = next
            }
        }
    }
    val cards = remember(rows, data, continueItems, newEpisodes, favoriteUpdates, loginHint, downloads) {
        cardKeys(rows, data, continueItems, newEpisodes, favoriteUpdates, loginHint, downloads)
    }
    // ряды, которые сейчас собраны
    val rowEntries = remember { HashMap<String, RowEntry>() }
    // откуда ушли — при сборке экрана, а не в эффекте: на медленном запуске система успевает отдать фокус
    // первой карточке раньше, и она принималась за место, с которого ушли
    val left = remember { lastFocus }
    LaunchedEffect(Unit) {
        // фокус — туда, где был до релиза или плеера; иначе на «Смотреть»
        if (left != null && restore.requestFocusAfterFrame()) return@LaunchedEffect
        // Карточки не видно: пока нас не было, система закрыла приложение или главная обновилась, и в ряду уже
        // другие аниме (жанры и советы каждый раз случайные). Встаём на неё, где бы она ни была, а если её
        // больше нет — на первую видимую в том же ряду. Раньше фокуса не было нигде: «Смотреть» — за верхним краем
        val row = if (left == null) null else rowOf(cards, left)
        if (row != null) {
            if (rowEntries[row] == null) listState.scrollToItem(1 + cards.entries.filter { it.value.isNotEmpty() }.indexOfFirst { rowKey(it.key) == row })
            if (restore.requestFocusAfterFrame()) return@LaunchedEffect
            val entry = rowEntries[row]
            if (entry != null) {
                val at = cards.entries.first { rowKey(it.key) == row }.value.indexOf(left)
                if (at >= 0) { entry.state.scrollToItem(at); if (restore.requestFocusAfterFrame()) return@LaunchedEffect }
                if (entry.requester.requestFocusAfterFrame()) return@LaunchedEffect
            }
        }
        if (left != null) listState.scrollToItem(0)
        watch.requestFocusAfterFrame()
    }
    OnScreenReturn { if (!restore.requestFocusAfterFrame()) watch.requestFocusAfterFrame() }
    // «Главная» выбрана в боковом меню (§4.2): наверх, первый слайд, фокус на «Смотреть»
    OnPageStart(RailItem.Home) {
        slide = 0
        listState.scrollToItem(0)
        watch.requestFocusAfterFrame()
    }

    // главная обновилась сама, и карточки, на которой стоял фокус, в ней больше нет: он остаётся в том же
    // ряду, на соседней. Без этого он пропадал или прыгал наверх страницы (случайный пульт с помехами)
    val pageFocused = remember { booleanArrayOf(false) }
    val before = remember { arrayOf(cards) }
    val next = remember { FocusRequester() }
    // считаем при сборке экрана: при раскладке исчезнувшая карточка уйдёт, и фокус встанет куда придётся
    val moved = remember(cards) {
        val old = before[0]
        before[0] = cards
        neighbour(old, cards, lastFocus)?.let { it to pageFocused[0] }
    }
    LaunchedEffect(moved) {
        val (key, focused) = moved ?: return@LaunchedEffect
        if (!focused) lastFocus = key
        else if (key == HERO_WATCH || !next.requestFocusAfterFrame()) {
            listState.scrollToItem(0)
            watch.requestFocusAfterFrame()
        }
    }

    val current = slides.getOrNull(slide)
    val slideShown = slideOnTop || shownCard == null
    val info = if (slideShown) current?.let { s -> s.release?.let { heroOf(res, it, stringResource(s.overline), s.backdrop, coverId = if (s.banner) null else it.id) } ?: promoInfo(s) } else shownCard
    // фокус задержался на релизе — узнаём его широкий кадр (при удержании стрелки — нет)
    LaunchedEffect(info?.coverId) {
        val id = info?.coverId ?: return@LaunchedEffect
        delay(500)
        if (hold?.holding != true) onWantCover(id)
    }
    // рекламный слайд на экране — показ засчитываем (один раз за запуск, как сайт)
    val promoOnScreen = current?.promo?.takeIf { slideShown }
    LaunchedEffect(promoOnScreen?.id) { promoOnScreen?.let(onPromoShown) }
    var promoDialog by remember { mutableStateOf<PromotionDto?>(null) }
    var videoDialog by remember { mutableStateOf<VideoDto?>(null) }

    // запоминаем: вернулись — ряды сразу на месте. С нуля первый кадр рисовал их у верхнего края экрана
    var infoHeight by rememberSaveable { mutableIntStateOf(0) }
    val infoHeightDp = with(density) { infoHeight.toDp() }
    // всё, что уехало вверх, полностью скрыто уже у нижнего края описания: раньше растворение
    // начиналось на 24 dp выше, и кнопки и чёрточки слайдов просвечивали сквозь последнюю строку.
    // Растворение — в зазоре 16 dp между описанием и заголовком ряда, сам ряд виден целиком
    val fadeFrom = with(density) { infoHeight + 2.dp.toPx() }
    val fadeTo = with(density) { infoHeight + 14.dp.toPx() }

    val underText by remember { derivedStateOf { listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 0 } }

    val rowInFocus = remember { arrayOfNulls<String>(1) }

    /** Поставить ряд [key] сразу под hero. При удержании стрелки — без анимации. */
    fun bringRow(key: String) {
        rowInFocus[0] = key
        // hero, затем ряды, в которых есть карточки
        val index = 1 + cards.entries.filter { it.value.isNotEmpty() }.indexOfFirst { rowKey(it.key) == key }
        if (index == 0) return
        scope.launch { listState.toTop(key, index, hold?.holding == true) }
    }

    // ряды над карточкой в фокусе появились или исчезли, пока список ехал («Продолжить» после просмотра,
    // тихое обновление): он приехал бы не к тому ряду. Остановился — проверяем, что ряд с фокусом на месте
    LaunchedEffect(cards) {
        withFrameNanos { }
        snapshotFlow { listState.isScrollInProgress }.collect { moving ->
            val key = rowInFocus[0]
            if (moving || key == null || !pageFocused[0]) return@collect
            val at = listState.layoutInfo.visibleItemsInfo.firstOrNull { it.key == key }?.offset
            if (at == null || (at > 1 && listState.canScrollForward) || (at < -1 && listState.canScrollBackward)) bringRow(key)
        }
    }

    fun focusMod(key: String, onFocus: () -> Unit = {}): Modifier =
        (if (key == lastFocus) Modifier.focusRequester(restore) else Modifier)
            .then(if (key == moved?.first && key != HERO_WATCH) Modifier.focusRequester(next) else Modifier)
            .onFocusChanged {
                if (it.isFocused) {
                    lastFocus = key
                    infoOf(key)?.let { i ->
                        cardInfo = i
                        onCard[0] = true
                        // её описание уже готово; другой карточки — через 300 мс, а до тех пор слайд, а не прежняя
                        if (i == shownCard) slideOnTop = false
                    }
                    onFocus()
                }
            }

    Box(Modifier.fillMaxSize().onFocusChanged { pageFocused[0] = it.hasFocus }) {
        HomeBackdrop(info, covers)
        CompositionLocalProvider(LocalBringIntoViewSpec provides NoAutoScroll) {
            LazyColumn(
                state = listState,
                contentPadding = PaddingValues(top = infoHeightDp + 16.dp, bottom = 360.dp),
                verticalArrangement = Arrangement.spacedBy(AppDimens.RowGap),
                modifier = Modifier
                    .fillMaxSize()
                    // ряды, уехавшие вверх, растворяются под текстом hero. Маске нужен отдельный
                    // слой во весь экран — включаем его, только когда ряды правда заехали под текст
                    .graphicsLayer { compositingStrategy = if (underText) CompositingStrategy.Offscreen else CompositingStrategy.Auto }
                    // градиент — один на высоту описания, а не новый на каждом кадре прокрутки
                    .drawWithCache {
                        val mask = Brush.verticalGradient(HeroMask, startY = fadeFrom, endY = fadeTo)
                        onDrawWithContent {
                            drawContent()
                            if (underText && infoHeight > 0) drawRect(mask, blendMode = BlendMode.DstIn)
                        }
                    },
            ) {
                item(key = "hero") {
                    // слайд читаем здесь, а не снаружи: иначе при каждой автосмене (раз в 8 с) список
                    // получал новое содержимое, и перестраивались все карточки на экране
                    val onSlide = slides.getOrNull(slide)
                    HeroActions(
                        slides = slides.size,
                        current = slide,
                        watchRequester = watch,
                        modifier = Modifier.onFocusChanged {
                            heroFocused = it.hasFocus
                            if (it.hasFocus) {
                                slideOnTop = true
                                onCard[0] = false
                                rowInFocus[0] = null
                                scope.launch { listState.animateScrollToItem(0) }
                            }
                        },
                        focusMod = ::focusMod,
                        promo = onSlide?.promo,
                        onWatch = { onSlide?.releaseKey?.let { onPlay(PlayerRoute(it)) } },
                        onDetails = { onSlide?.releaseKey?.let(onOpenRelease) },
                        onPromo = {
                            onSlide?.promo?.let { p ->
                                if (p.url != null) onPromoOpened(p)
                                promoDialog = p
                            }
                        },
                        onDetailsFocus = { detailsFocused[0] = it },
                    )
                }
                if (loginHint) {
                    item(key = rowKey(null)) {
                        LoginHintBanner(
                            onLogin = onLogin,
                            onHide = onHideHint,
                            modifier = Modifier.onFocusChanged { if (it.hasFocus) { cardInfo = null; bringRow(rowKey(null)) } },
                            focusMod = ::focusMod,
                        )
                    }
                }
                // ряды в порядке из «Настройки → Главная страница», скрытые не строятся
                rows.forEach { homeRow ->
                    when (homeRow) {
                        HomeRow.Continue -> {
                            if (continueItems.isNotEmpty()) {
                                row(rowKey(homeRow), res.getString(R.string.home_row_continue), if (deviceOnly && !large) res.getString(R.string.home_row_continue_hint) else res.getString(R.string.home_continue_hold), ::bringRow, rowEntries,
                                    place = { continueItems.indexOfFirst { "c:${it.releaseId}" == lastFocus } }) { entry ->
                                    // ключ — аниме, а не серия: досмотрели — на той же карточке уже следующая
                                    itemsIndexed(continueItems, key = { _, c -> c.releaseId }) { i, c ->
                                        ContinueCard(c, onPlay, onOpenRelease, entry.item(i).then(focusMod("c:${c.releaseId}")))
                                    }
                                }
                            }
                        }
                        HomeRow.Downloads -> {
                            if (downloads.isNotEmpty()) {
                                row(rowKey(homeRow), res.getString(R.string.download_title), res.getString(if (large) R.string.home_continue_hold else R.string.home_row_downloads_hint), ::bringRow, rowEntries) { entry ->
                                    itemsIndexed(downloads, key = { _, d -> d.release.id }) { i, d ->
                                        DownloadCard(d, onPlay, onOpenRelease, entry.item(i).then(focusMod("d:${d.release.id}")))
                                    }
                                }
                            }
                        }
                        HomeRow.Latest -> {
                            if (data.latest.isNotEmpty()) {
                                row(rowKey(homeRow), res.getString(R.string.home_row_latest), res.getString(R.string.home_row_latest_hint), ::bringRow, rowEntries) { entry ->
                                    itemsIndexed(data.latest, key = { _, r -> r.id }) { i, r ->
                                        LatestCard(r, onOpenRelease, entry.item(i).then(focusMod("l:${r.id}")))
                                    }
                                }
                            }
                        }
                        HomeRow.Today -> {
                            if (data.today.isNotEmpty()) {
                                row(rowKey(homeRow), res.getString(R.string.home_row_today), null, ::bringRow, rowEntries) { entry ->
                                    itemsIndexed(data.today, key = { _, s -> s.release.id }) { i, s ->
                                        ScheduleCard(s, onOpenRelease, entry.item(i).then(focusMod("t:${s.release.id}")))
                                    }
                                }
                            }
                        }
                        HomeRow.NewEpisodes -> {
                            if (newEpisodes.isNotEmpty()) {
                                row(rowKey(homeRow), res.getString(R.string.home_row_new_episodes), res.getString(R.string.home_row_new_episodes_hint), ::bringRow, rowEntries) { entry ->
                                    itemsIndexed(newEpisodes, key = { _, r -> r.id }) { i, r ->
                                        LatestCard(r, onOpenRelease, entry.item(i).then(focusMod("n:${r.id}")), newEpisode = true)
                                    }
                                }
                            }
                        }
                        HomeRow.Videos -> {
                            if (data.videos.isNotEmpty()) {
                                row(rowKey(homeRow), res.getString(R.string.home_row_videos), null, ::bringRow, rowEntries, icon = AppIcons.Video) { entry ->
                                    itemsIndexed(data.videos, key = { _, v -> v.id }) { i, v ->
                                        val views = Format.views(res, v.views)
                                        VideoCard(
                                            title = v.title,
                                            preview = ImageUrlResolver.resolve(v.image?.best()),
                                            views = views,
                                            announce = v.isAnnounce,
                                            onClick = { if (!openVideo(context, v)) videoDialog = v },
                                            modifier = entry.item(i).then(focusMod("v:${v.id}")),
                                        )
                                    }
                                }
                            }
                        }
                        HomeRow.Season -> {
                            val seasonKey = data.seasonKey
                            if (data.season.isNotEmpty() && seasonKey != null) {
                                val seasonName = res.getStringArray(R.array.seasons)[seasonKey.index]
                                row(rowKey(homeRow), res.getString(R.string.home_row_season, seasonName, seasonKey.year), res.getString(R.string.home_row_season_hint), ::bringRow, rowEntries) { entry ->
                                    itemsIndexed(data.season, key = { _, r -> r.id }) { i, r ->
                                        PosterCard(
                                            title = r.name.main,
                                            poster = ImageUrlResolver.resolve(r.poster?.best()),
                                            rating = r.rating?.average,
                                            releaseId = r.id,
                                            onClick = { onOpenRelease(r.alias.ifEmpty { r.id.toString() }) },
                                            modifier = entry.item(i).then(focusMod("s:${r.id}")),
                                        )
                                    }
                                }
                            }
                        }
                        HomeRow.FavoriteUpdates -> {
                            if (favoriteUpdates.isNotEmpty()) {
                                row(rowKey(homeRow), res.getString(R.string.home_row_favorites), res.getString(R.string.home_row_favorites_hint), ::bringRow, rowEntries) { entry ->
                                    itemsIndexed(favoriteUpdates, key = { _, r -> r.id }) { i, r ->
                                        PosterCard(
                                            title = r.name.main,
                                            poster = ImageUrlResolver.resolve(r.poster?.best()),
                                            rating = r.rating?.average,
                                            releaseId = r.id,
                                            onClick = { onOpenRelease(r.alias.ifEmpty { r.id.toString() }) },
                                            modifier = entry.item(i).then(focusMod("f:${r.id}")),
                                        )
                                    }
                                }
                            }
                        }
                        HomeRow.Franchises -> {
                            if (data.franchises.isNotEmpty()) {
                                row(rowKey(homeRow), res.getString(R.string.home_row_franchises), null, ::bringRow, rowEntries) { entry ->
                                    itemsIndexed(data.franchises, key = { _, f -> f.id }) { i, f ->
                                        FranchiseCard(
                                            f, FranchiseWidth,
                                            onClick = { onOpenFranchise(f.id) },
                                            modifier = entry.item(i).then(focusMod("fr:${f.id}")),
                                        )
                                    }
                                }
                            }
                        }
                        HomeRow.Genres -> {
                            if (data.genres.isNotEmpty()) {
                                row(rowKey(homeRow), res.getString(R.string.home_row_genres), null, ::bringRow, rowEntries) { entry ->
                                    itemsIndexed(data.genres, key = { _, g -> g.id }) { i, g ->
                                        GenreTile(
                                            g, AppDimens.PosterW,
                                            onClick = { onOpenGenre(g) },
                                            modifier = entry.item(i).then(focusMod("g:${g.id}")),
                                        )
                                    }
                                }
                            }
                        }
                        HomeRow.Recommended -> {
                            if (data.recommended.isNotEmpty()) {
                                row(rowKey(homeRow), res.getString(R.string.home_row_recommended), null, ::bringRow, rowEntries) { entry ->
                                    itemsIndexed(data.recommended, key = { _, r -> r.id }) { i, r ->
                                        PosterCard(
                                            title = r.name.main,
                                            poster = ImageUrlResolver.resolve(r.poster?.best()),
                                            rating = r.rating?.average,
                                            releaseId = r.id,
                                            onClick = { onOpenRelease(r.alias.ifEmpty { r.id.toString() }) },
                                            modifier = entry.item(i).then(focusMod("r:${r.id}")),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        if (info != null) HeroText(info, titleRunning, Modifier.onSizeChanged { infoHeight = it.height })
        if (data.offline) OfflineBadge(onRetry, Modifier.align(Alignment.TopEnd))
    }
    promoDialog?.let { p -> PromoDialog(p, onClose = { promoDialog = null }) }
    videoDialog?.let { v -> VideoQrDialog(v, onClose = { videoDialog = null }) }
}

private const val HERO_WATCH = "hero:watch"

/** Ключ ряда в списке; null — подсказка «Войдите в аккаунт». */
private fun rowKey(row: HomeRow?): String = row?.name ?: "hint"

/** Ряд карточки [key], даже если её самой в нём больше нет: по началу ключа («g:12» — жанры). null — ряда нет. */
internal fun rowOf(cards: Map<HomeRow?, List<String>>, key: String): String? =
    cards.entries.firstOrNull { (_, keys) -> keys.any { it.substringBefore(':') == key.substringBefore(':') } }?.let { rowKey(it.key) }

/** Описание карточки [key] для верха главной; null — это не карточка или её больше нет. */
private fun cardHero(
    key: String,
    res: Resources,
    data: HomeData,
    continueItems: List<ContinueItem>,
    texts: Map<Int, ReleaseText>,
    newEpisodes: List<ReleaseDto>,
    favoriteUpdates: List<ReleaseDto>,
    downloads: List<DownloadGroup>,
): HeroInfo? {
    val id = key.substringAfter(':')
    fun release(list: List<ReleaseDto>, over: Int) = list.firstOrNull { "${it.id}" == id }?.let { heroOf(res, it, res.getString(over), HomeViewModel.backdropOf(it)) }
    return when (key.substringBefore(':')) {
        "c" -> continueItems.firstOrNull { "${it.releaseId}" == id }?.let { it.heroInfo(res, texts[it.releaseId]) }
        "l" -> data.latest.firstOrNull { "${it.id}" == id }?.latestInfo(res)
        "n" -> newEpisodes.firstOrNull { "${it.id}" == id }?.latestInfo(res)
        "t" -> release(data.today.map { it.release }, R.string.home_over_today)
        "s" -> release(data.season, R.string.home_over_season)
        "f" -> release(favoriteUpdates, R.string.home_over_favorites)
        "d" -> release(downloads.map { it.release }, R.string.home_over_downloads)
        "r" -> release(data.recommended, R.string.home_over_recommended)
        "v" -> data.videos.firstOrNull { "${it.id}" == id }?.heroInfo(res)
        "fr" -> data.franchises.firstOrNull { it.id == id }?.heroInfo(res)
        "g" -> data.genres.firstOrNull { "${it.id}" == id }?.heroInfo(res)
        else -> null
    }
}

/** Карточки главной по рядам; ключи — те же, что у `focusMod`. */
private fun cardKeys(
    rows: List<HomeRow>,
    data: HomeData,
    continueItems: List<ContinueItem>,
    newEpisodes: List<ReleaseDto>,
    favoriteUpdates: List<ReleaseDto>,
    loginHint: Boolean,
    downloads: List<DownloadGroup>,
): Map<HomeRow?, List<String>> = buildMap {
    put(null, if (loginHint) listOf("hint:login", "hint:hide") else emptyList())
    rows.forEach { row ->
        put(
            row,
            when (row) {
                HomeRow.Continue -> continueItems.map { "c:${it.releaseId}" }
                HomeRow.Latest -> data.latest.map { "l:${it.id}" }
                HomeRow.Today -> data.today.map { "t:${it.release.id}" }
                HomeRow.NewEpisodes -> newEpisodes.map { "n:${it.id}" }
                HomeRow.Videos -> data.videos.map { "v:${it.id}" }
                HomeRow.Season -> if (data.seasonKey != null) data.season.map { "s:${it.id}" } else emptyList()
                HomeRow.FavoriteUpdates -> favoriteUpdates.map { "f:${it.id}" }
                HomeRow.Recommended -> data.recommended.map { "r:${it.id}" }
                HomeRow.Franchises -> data.franchises.map { "fr:${it.id}" }
                HomeRow.Genres -> data.genres.map { "g:${it.id}" }
                HomeRow.Downloads -> downloads.map { "d:${it.release.id}" }
            },
        )
    }
}

/**
 * Куда перейти фокусу с карточки [key], которой в [now] больше нет: на то же место её ряда, а если ряда
 * нет — на «Смотреть». null — карточка на месте или фокус был не на карточке.
 */
internal fun neighbour(old: Map<HomeRow?, List<String>>, now: Map<HomeRow?, List<String>>, key: String?): String? {
    if (key == null || now.values.any { key in it }) return null
    val (row, cards) = old.entries.firstOrNull { key in it.value } ?: return null
    val left = now[row].orEmpty()
    return left.getOrNull(cards.indexOf(key).coerceAtMost(left.lastIndex)) ?: HERO_WATCH
}

/**
 * Ряд: заголовок и горизонтальный список с пивотом; пока он на экране, записан в [entries]. [place] — где сейчас карточка, на которой стоял
 * фокус (−1 — не в этом ряду): для ряда, который переставляется.
 */
private fun LazyListScope.row(
    key: String,
    title: String,
    subtitle: String?,
    bring: (String) -> Unit,
    entries: MutableMap<String, RowEntry>,
    icon: ImageVector? = null,
    place: (() -> Int)? = null,
    content: LazyListScope.(RowEntry) -> Unit,
) {
    item(key = key, contentType = key) {
        val entry = rememberRowEntry()
        RowInMap(entries, key, entry)
        if (place != null) FollowCard(entry.state, place)
        Column(Modifier.onFocusChanged { if (it.hasFocus) bring(key) }) {
            RowHeader(title, subtitle, icon)
            Spacer(Modifier.height(4.dp))
            PivotRow(pivot = AppDimens.SafeH, entry = entry) {
                LazyRow(
                    state = entry.state,
                    // запас сверху/снизу, чтобы увеличенная карточка и рамка не обрезались
                    contentPadding = PaddingValues(horizontal = AppDimens.SafeH, vertical = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(AppDimens.CardGap),
                    modifier = Modifier.fillMaxWidth().then(entry.rowModifier),
                    content = { content(entry) },
                )
            }
        }
    }
}

/**
 * Из середины «Продолжить просмотр» включили серию — аниме в ряду стало первым. Ряд едет за ним: карточку
 * за краем экрана фокус не находил и уходил наверх страницы, на «Смотреть».
 */
@Composable
private fun FollowCard(state: LazyListState, place: () -> Int) {
    // вернулись на главную: до первой раскладки, чтобы фокусу было куда вернуться
    val placed = remember(state) { booleanArrayOf(false) }
    SideEffect {
        if (placed[0]) return@SideEffect
        placed[0] = true
        val i = place()
        if (i >= 0 && i !in state.firstVisibleItemIndex..state.firstVisibleItemIndex + 2) state.requestScrollToItem(i)
    }
    // место записалось, когда главная уже на экране
    LaunchedEffect(place) {
        withFrameNanos { }
        val i = place()
        val info = state.layoutInfo
        if (i in 0 until info.totalItemsCount && info.visibleItemsInfo.none { it.index == i && it.offset >= info.viewportStartOffset && it.offset + it.size <= info.viewportEndOffset }) {
            state.scrollToItem(i)
        }
    }
}

@Composable
fun RowHeader(
    title: String,
    subtitle: String?,
    icon: ImageVector? = null,
    /** Под постерами ряда нет названий: название того, что в фокусе, встаёт на место подписи. */
    focused: FocusTitleState? = null,
) {
    Row(Modifier.padding(horizontal = AppDimens.SafeH), verticalAlignment = Alignment.Bottom) {
        if (icon != null) {
            Icon(icon, contentDescription = null, tint = AppColors.Brand, modifier = Modifier.size(28.dp).padding(bottom = 2.dp))
            Spacer(Modifier.width(10.dp))
        }
        // заголовок важнее подписи: не влезают оба — сокращается подпись
        Text(title, style = AppType.RowTitle, maxLines = 1, overflow = TextOverflow.Ellipsis)
        val name = focused?.title
        if (name != null) {
            Spacer(Modifier.width(10.dp))
            RunningTitle(name, active = { true }, style = AppType.BodyStrong, modifier = Modifier.weight(1f, fill = false).padding(bottom = 2.dp))
        } else if (subtitle != null) {
            Spacer(Modifier.width(10.dp))
            Text(subtitle, style = AppType.Body, color = AppColors.Faint, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false).padding(bottom = 2.dp))
        }
    }
}

/**
 * Текст hero. Число строк зарезервировано (надзаголовок, название, метаданные, жанры,
 * 2 строки описания), чтобы при смене карточки ряды не прыгали. При крупном тексте
 * описание в одну строку (§3.7 п.8).
 */
@Composable
private fun HeroText(info: HeroInfo, running: MutableState<Boolean>, modifier: Modifier = Modifier) {
    val m = modifier
        .padding(start = AppDimens.SafeH, end = AppDimens.SafeH, top = AppDimens.SafeV + 20.dp)
        .widthIn(max = 640.dp)
    val promo = info.promo
    if (promo == null) {
        HeroLines(info, m, running)
    } else {
        // высота та же, что у текста релиза (невидимая заготовка), — ряды ниже не прыгают
        Box(m.fillMaxWidth()) {
            HeroLines(PromoPlaceholder, Modifier.graphicsLayer { alpha = 0f }.clearAndSetSemantics { })
            PromoBlock(promo, Modifier.matchParentSize())
        }
    }
}

private val PromoPlaceholder = HeroInfo("A", "A", AnnotatedString("A"), "A", "A", null)

@Composable
private fun HeroLines(info: HeroInfo, modifier: Modifier, running: MutableState<Boolean> = remember { mutableStateOf(false) }) {
    val large = LocalDensity.current.fontScale > 1.15f
    Column(modifier) {
        Text(info.overline, style = AppType.Overline, color = AppColors.BrandSoft, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.height(6.dp))
        RunningTitle(info.title, active = { true }, style = AppType.Display, runs = 1, running = running)
        Spacer(Modifier.height(8.dp))
        Text(info.meta, style = AppType.BodyL, color = AppColors.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(info.genres, style = AppType.BodyL, color = AppColors.Muted, maxLines = 1, minLines = 1, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.height(10.dp))
        val lines = if (large) 1 else 2
        Text(
            info.description.orEmpty(),
            style = AppType.BodyL,
            color = AppColors.Text.copy(alpha = 0.85f),
            maxLines = lines,
            minLines = lines,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun HeroActions(
    slides: Int,
    current: Int,
    watchRequester: FocusRequester,
    modifier: Modifier,
    focusMod: (String, () -> Unit) -> Modifier,
    promo: PromotionDto?,
    onWatch: () -> Unit,
    onDetails: () -> Unit,
    onPromo: () -> Unit,
    onDetailsFocus: (Boolean) -> Unit = {},
) {
    Column(modifier.padding(horizontal = AppDimens.SafeH)) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.focusRestorer(watchRequester)) {
            // главная кнопка — один и тот же элемент на всех слайдах, меняются только подпись и
            // действие. Раньше у рекламного слайда была своя кнопка: при автосмене слайда кнопка
            // с фокусом исчезала, фокус уходил в боковое меню, и оно само раскрывалось
            AppButton(
                when {
                    promo == null -> stringResource(R.string.action_watch)
                    promo.url != null -> promo.urlLabel?.takeIf { it.isNotBlank() } ?: stringResource(R.string.promo_open)
                    // промо без релиза: ссылка (на ТВ — QR в окне) или текст объявления
                    else -> stringResource(R.string.action_details)
                },
                onClick = if (promo == null) onWatch else onPromo,
                icon = when {
                    promo == null -> AppIcons.Play
                    promo.url != null -> AppIcons.ChevronRight
                    else -> AppIcons.Info
                },
                primary = true,
                modifier = Modifier.focusRequester(watchRequester).then(focusMod(HERO_WATCH) {}),
            )
            if (promo == null) {
                AppButton(
                    stringResource(R.string.action_details), onClick = onDetails, icon = AppIcons.Info,
                    modifier = Modifier.onFocusChanged { onDetailsFocus(it.isFocused) }.then(focusMod("hero:details") {}),
                )
            }
        }
        if (slides > 1) {
            Spacer(Modifier.height(16.dp))
            // индикатор слайдов чёрточками, как на сайте
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                repeat(slides) { i ->
                    Box(
                        Modifier
                            .width(if (i == current) 36.dp else 18.dp)
                            .height(4.dp)
                            .clip(CircleShape)
                            .background(if (i == current) AppColors.Text else AppColors.Text.copy(alpha = 0.3f)),
                    )
                }
            }
        }
    }
}

/** Подсказка о входе (§3.8, макет 43): фокус не забирает, до неё доходят стрелкой вниз. */
@Composable
private fun LoginHintBanner(onLogin: () -> Unit, onHide: () -> Unit, modifier: Modifier, focusMod: (String, () -> Unit) -> Modifier) {
    Row(
        modifier
            .padding(horizontal = AppDimens.SafeH)
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(AppColors.Surface.copy(alpha = 0.92f))
            .border(1.dp, AppColors.Border, RoundedCornerShape(12.dp))
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(32.dp).clip(CircleShape).background(AppColors.Brand.copy(alpha = 0.18f)), contentAlignment = Alignment.Center) {
            Icon(AppIcons.User, contentDescription = null, tint = AppColors.Brand, modifier = Modifier.size(18.dp))
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(stringResource(R.string.home_login_hint), style = AppType.BodyStrong, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(stringResource(R.string.home_login_hint_restore), style = AppType.Caption, color = AppColors.Faint, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        Spacer(Modifier.width(12.dp))
        AppButton(stringResource(R.string.action_login), onClick = onLogin, modifier = focusMod("hint:login") {})
        Spacer(Modifier.width(8.dp))
        AppButton(stringResource(R.string.action_hide), onClick = onHide, modifier = focusMod("hint:hide") {})
    }
}

@Composable
private fun ContinueCard(c: ContinueItem, onPlay: (PlayerRoute) -> Unit, onOpen: (String) -> Unit, modifier: Modifier) {
    val remainMin = (c.remainingSec + 59) / 60
    val key = c.releaseAlias.ifEmpty { c.releaseId.toString() }
    val endPress = LocalEndPress.current
    EpisodeCard(
        preview = ImageUrlResolver.resolve(c.preview ?: c.poster),
        title = c.releaseName,
        subtitle = stringResource(R.string.episode_short, c.episodeNumber),
        chip = if (c.isNext) {
            listOf(stringResource(R.string.home_next_episode), stringResource(R.string.home_next_short))
        } else {
            listOf(stringResource(R.string.home_min_left, remainMin), stringResource(R.string.home_min_short, remainMin))
        },
        progress = if (c.isNext) null else c.progress,
        onClick = {
            onPlay(PlayerRoute(key, c.episodeId, startSec = if (c.isNext) 0 else c.positionSec))
        },
        // страница аниме: описание, другие серии, ♥, оценка
        onLongClick = { endPress(); onOpen(key) },
        modifier = modifier,
    )
}

/** Аниме со скачанными сериями: OK включает ту, на которой остановились, долгое OK — страница аниме. */
@Composable
private fun DownloadCard(d: DownloadGroup, onPlay: (PlayerRoute) -> Unit, onOpen: (String) -> Unit, modifier: Modifier) {
    val item = d.toPlay() ?: return
    val ep = item.episode
    val key = d.release.alias.ifEmpty { d.release.id.toString() }
    val endPress = LocalEndPress.current
    val tc = item.timecode?.takeIf { !it.watched && it.positionSec > 0 }
    EpisodeCard(
        preview = ImageUrlResolver.resolve(ep.preview?.best()),
        fallback = ImageUrlResolver.resolve(d.release.poster?.best()),
        number = ep.number,
        title = d.release.name.main,
        subtitle = stringResource(R.string.episode_short, ep.number),
        chip = listOf(Format.episodes(LocalResources.current, d.complete.size)),
        progress = tc?.let { if (it.durationSec > 0) it.positionSec.toFloat() / it.durationSec else null },
        downloaded = 100,
        onClick = { onPlay(PlayerRoute(key, ep.id, startSec = tc?.positionSec ?: 0)) },
        onLongClick = { endPress(); onOpen(key) },
        modifier = modifier,
    )
}

@Composable
private fun LatestCard(r: ReleaseDto, onOpen: (String) -> Unit, modifier: Modifier, newEpisode: Boolean = false) {
    val ep = r.latestEpisode?.number
    val res = LocalResources.current
    // дата выхода самой серии (`published_at`); «поднятие» релиза (`fresh_at`) — если её нет
    val at = r.latestEpisode?.publishedAt ?: r.freshAt
    val day = Format.relativeDay(res, at)
    PosterCard(
        title = r.name.main,
        poster = ImageUrlResolver.resolve(r.poster?.best()),
        rating = r.rating?.average,
        releaseId = r.id,
        isNew = !newEpisode && Format.daysAgo(at) == 0L,
        newEpisode = newEpisode,
        label = if (ep == null) emptyList() else listOfNotNull(
            day?.let { res.getString(R.string.home_latest_label, ep, it) },
            day?.let { res.getString(R.string.home_latest_label_short, ep, it) },
            res.getString(R.string.episode_abbr, ep),
        ),
        onClick = { onOpen(r.alias.ifEmpty { r.id.toString() }) },
        modifier = modifier,
    )
}

@Composable
private fun ScheduleCard(s: ScheduleItemDto, onOpen: (String) -> Unit, modifier: Modifier) {
    val r = s.release
    val published = s.publishedEpisode?.number
    val next = s.nextEpisodeNumber
    val total = totalFor(next ?: 0, r.episodesTotal)
    val label = when {
        published != null -> listOfNotNull(
            Format.relativeDay(LocalResources.current, s.publishedEpisode?.publishedAt)?.let { stringResource(R.string.home_latest_label, published, it) },
            stringResource(R.string.home_published_label, published),
            stringResource(R.string.home_published_label_short, published),
            stringResource(R.string.episode_abbr, published),
        )
        next != null -> listOfNotNull(
            total?.let { stringResource(R.string.home_waiting_of, next, it) },
            stringResource(R.string.home_waiting, next),
            stringResource(R.string.episode_abbr, next.toString()),
        )
        else -> emptyList()
    }
    PosterCard(
        title = r.name.main,
        poster = ImageUrlResolver.resolve(r.poster?.best()),
        rating = r.rating?.average,
        releaseId = r.id,
        isNew = published != null,
        label = label,
        onClick = { onOpen(r.alias.ifEmpty { r.id.toString() }) },
        modifier = modifier,
    )
}

/** Скелет загрузки: пульсирующие плашки на месте hero и ряда, без спиннера на весь экран (§4.15). */
@Composable
private fun HomeSkeleton() {
    Column(Modifier.fillMaxSize().padding(start = AppDimens.SafeH, top = AppDimens.SafeV + 20.dp)) {
        Skeleton(Modifier.width(140.dp).height(14.dp))
        Spacer(Modifier.height(12.dp))
        Skeleton(Modifier.width(420.dp).height(40.dp))
        Spacer(Modifier.height(14.dp))
        Skeleton(Modifier.width(300.dp).height(18.dp))
        Spacer(Modifier.height(10.dp))
        Skeleton(Modifier.width(520.dp).height(18.dp))
        Spacer(Modifier.height(24.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Skeleton(Modifier.width(150.dp).height(40.dp))
            Skeleton(Modifier.width(150.dp).height(40.dp))
        }
        Spacer(Modifier.height(48.dp))
        Skeleton(Modifier.width(220.dp).height(22.dp))
        Spacer(Modifier.height(16.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(AppDimens.CardGap)) {
            repeat(8) { Skeleton(Modifier.width(AppDimens.PosterW).fillMaxHeight(0.6f)) }
        }
    }
}

// ——— hero для разных карточек ———

private val starStyle = SpanStyle(color = AppColors.Star)

/** «серии по понедельникам»; [day] — [airDay]. */
fun airDayText(res: Resources, day: Int?): String? = day?.let { res.getString(R.string.air_day, res.getStringArray(R.array.air_days)[it - 1]) }

/**
 * День выхода серий — в строке над названием («НОВЫЙ ЭПИЗОД · СЕГОДНЯ · СЕРИИ ПО СРЕДАМ»): в метаданных он не
 * влезал вместе с рейтингом или названием серии.
 */
private fun withDay(res: Resources, overline: String, day: Int?): String =
    listOfNotNull(overline, airDayText(res, day)?.uppercase(AppLocale.RU)).joinToString(" · ")

/** Метаданные: «2026 • ONA • 16+ • 5 из 12 эпизодов • ★ 9.4». */
fun metaOf(res: Resources, r: ReleaseDto, extra: String? = null): AnnotatedString = buildAnnotatedString {
    val parts = listOfNotNull(
        r.year?.toString(),
        r.type?.description,
        r.ageRating?.label,
        extra ?: episodesOf(res, r),
    )
    append(parts.joinToString("  •  "))
    r.rating?.average?.takeIf { it > 0 }?.let {
        if (parts.isNotEmpty()) append("  •  ")
        withStyle(starStyle) { append("★ ") }
        append(String.format(Locale.US, "%.1f", it))
    }
}

/** «5 из 12 эпизодов», «12 эпизодов» или «5 эпизод» (с цифры: строка может начинаться с него). */
fun episodesOf(res: Resources, r: ReleaseDto): String? {
    val last = r.latestEpisode ?: r.episodes.maxByOrNull { it.ordinal }
    val total = totalFor(last?.ordinal ?: 0, r.episodesTotal)
    val all = r.episodesTotal?.let { maxOf(it, r.episodes.size) } ?: 0
    return when {
        last != null && total != null -> res.getString(R.string.fmt_of, last.number, Format.episodes(res, total))
        all > 0 -> Format.episodes(res, all)
        last != null -> res.getString(R.string.episode_n_lower, last.number)
        else -> null
    }
}

private val NoCovers: State<Map<Int, CoverEntry>> = mutableStateOf(emptyMap())

/** Фон hero и его размытая подложка: широкий кадр релиза, если известен, иначе обычный фон. */
private fun backdropFor(info: HeroInfo, covers: Map<Int, CoverEntry>): Pair<String?, String?> {
    val cover = info.coverId?.let { covers[it] }?.takeIf { it.preview != null }
    return if (cover != null) cover.preview to cover.thumbnail else info.backdrop to null
}

/** Фон главной: читает кадры здесь, чтобы новый кадр перерисовывал только фон. */
@Composable
private fun HomeBackdrop(info: HeroInfo?, covers: State<Map<Int, CoverEntry>>) {
    val (url, under) = info?.let { backdropFor(it, covers.value) } ?: (null to null)
    HeroBackdrop(url, placeholder = under)
}

fun heroOf(res: Resources, r: ReleaseDto, overline: String, backdrop: String?, coverId: Int? = r.id) = HeroInfo(
    overline = withDay(res, overline, r.airDay),
    title = r.name.main,
    meta = metaOf(res, r),
    genres = r.genres.joinToString("  •  ") { it.name },
    description = r.oneLineDescription(),
    backdrop = backdrop,
    coverId = coverId,
)

private fun ReleaseDto.latestInfo(res: Resources): HeroInfo {
    val day = Format.relativeDay(res, latestEpisode?.publishedAt ?: freshAt)
    val over = listOfNotNull(res.getString(R.string.home_over_new_episode), day?.uppercase(AppLocale.RU)).joinToString(" · ")
    return heroOf(res, this, over, HomeViewModel.backdropOf(this))
}

private fun ContinueItem.heroInfo(res: Resources, text: ReleaseText?): HeroInfo {
    val remain = (remainingSec + 59) / 60
    val meta = if (isNext) res.getString(R.string.home_meta_next, episodeNumber) else res.getString(R.string.home_meta_left, episodeNumber, remain)
    return HeroInfo(
        overline = withDay(res, res.getString(R.string.home_over_continue), text?.day),
        title = releaseName,
        meta = AnnotatedString(listOfNotNull(meta, episodeName).joinToString(" · ")),
        genres = text?.genres.orEmpty().joinToString("  •  "),
        description = text?.description,
        backdrop = preview ?: poster,
        coverId = releaseId,
    )
}

/** Ширина карточки франшизы в ряду главной (16:9, §3.3 WideCard). */
private val FranchiseWidth = 240.dp

/** Франшиза в hero: годы, части и эпизоды, фон — её картинка. */
private fun FranchiseDto.heroInfo(res: Resources): HeroInfo = HeroInfo(
    overline = res.getString(R.string.home_over_franchise),
    title = name,
    meta = AnnotatedString(
        listOfNotNull(
            years(),
            totalReleases?.takeIf { it > 0 }?.let { Format.parts(res, it) },
            totalEpisodes?.takeIf { it > 0 }?.let { Format.episodes(res, it) },
        ).joinToString(" · "),
    ),
    genres = "",
    description = nameEnglish,
    backdrop = image?.best(),
)

/** Ролик в hero: просмотры, фон — его кадр. */
private fun VideoDto.heroInfo(res: Resources): HeroInfo = HeroInfo(
    overline = res.getString(R.string.home_over_video),
    title = title,
    meta = AnnotatedString(Format.views(res, views)),
    genres = "",
    description = null,
    backdrop = image?.best(),
)

/** Жанр в hero: количество релизов, фон — картинка жанра. */
private fun GenreDto.heroInfo(res: Resources): HeroInfo = HeroInfo(
    overline = res.getString(R.string.home_over_genre),
    title = name,
    meta = AnnotatedString(totalReleases?.let { Format.releases(res, it) }.orEmpty()),
    genres = "",
    description = null,
    backdrop = image?.best(),
)

/** Маска рядов под текстом hero. */
private val HeroMask = listOf(Color.Transparent, Color.Black)
