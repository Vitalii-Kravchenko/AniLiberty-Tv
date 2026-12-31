package com.anilibertytv.box.feature.common

import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.MutableIntState
import androidx.compose.runtime.State
import androidx.compose.runtime.setValue
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.layout.LazyLayoutCacheWindow
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.remember
import androidx.compose.foundation.focusGroup
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.delay
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch
import com.anilibertytv.box.core.designsystem.LocalDpadHold
import androidx.compose.foundation.lazy.grid.LazyGridLayoutInfo
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Text
import com.anilibertytv.box.R
import com.anilibertytv.box.core.designsystem.AppButton
import com.anilibertytv.box.core.designsystem.AppColors
import com.anilibertytv.box.core.designsystem.AppDimens
import com.anilibertytv.box.core.designsystem.AppIcons
import com.anilibertytv.box.core.designsystem.AppType
import com.anilibertytv.box.core.designsystem.GridDimens
import com.anilibertytv.box.core.designsystem.EdgeScroll
import com.anilibertytv.box.core.designsystem.rowDistance
import com.anilibertytv.box.core.designsystem.GridPoster
import com.anilibertytv.box.core.designsystem.Skeleton
import com.anilibertytv.box.core.designsystem.gridLayout
import com.anilibertytv.box.core.designsystem.yearAndType
import com.anilibertytv.box.feature.seasonal.cardRaise
import com.anilibertytv.box.feature.seasonal.cardRoom
import com.anilibertytv.box.feature.seasonal.raised
import com.anilibertytv.shared.image.ImageUrlResolver
import com.anilibertytv.shared.model.ReleaseDto
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first

/** Не меньше 5 колонок (§4.7); с крупным текстом — 4, иначе названия под постерами не читаются. */
@Composable
fun gridMinColumns(normal: Int = 5): Int = if (LocalDensity.current.fontScale > 1.15f) normal - 1 else normal

/** Самая узкая карточка: с крупным текстом шире, иначе название под постером рвётся на слоги. */
@Composable
fun gridMinCard(): Dp = if (LocalDensity.current.fontScale > 1.15f) 112.dp else GridDimens.MinCard

/**
 * Состояние сетки постеров с «окном кеша»: ряды сверх видимых собираются заранее, в паузах
 * между кадрами. Без него каждый ↓ собирал новый ряд (5 карточек по 5–10 мс) прямо в кадре
 * прокрутки — на приставке кадр шёл до 100 мс, отсюда постоянные рывки в каталоге.
 * Вперёд — экран, назад — полэкрана: возврат вверх тоже без сборки.
 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun rememberTvGridState(): LazyGridState =
    rememberLazyGridState(cacheWindow = remember { LazyLayoutCacheWindow(aheadFraction = 1f, behindFraction = 0.5f) })

/**
 * Сетка — в начало, когда сменилось то, что в ней показано ([what]: вкладка, день, сортировка, запрос).
 * При возврате на экран она остаётся где была: раньше уезжала в начало и тогда, и карточку, с которой
 * ушли — 26-ю серию, аниме из пятого ряда, — фокус уже не находил. null — показать ещё нечего.
 */
@Composable
fun StartOver(grid: LazyGridState, what: String?) {
    var shown by rememberSaveable { mutableStateOf(what) }
    LaunchedEffect(what) {
        if (what == null || what == shown) return@LaunchedEffect
        val first = shown == null
        shown = what
        if (!first) grid.scrollToItem(0)
    }
}

/** Ключ релиза для маршрута: alias, а если его нет — id. */
val ReleaseDto.routeKey: String get() = alias.ifEmpty { id.toString() }

/**
 * Сетка постеров с подгрузкой (каталог, жанр): когда фокус подходит к последним трём рядам,
 * вызывается [onNearEnd]. Внизу — плашки загрузки или «Повторить», если страница не пришла.
 * [card] рисует карточку шириной, которую выбрала сетка.
 */
@Composable
fun ReleaseGrid(
    items: List<ReleaseDto>,
    modifier: Modifier = Modifier,
    state: LazyGridState = rememberTvGridState(),
    minColumns: Int = gridMinColumns(),
    contentPadding: PaddingValues = PaddingValues(start = GridDimens.FocusRoom, end = AppDimens.SafeH, top = GridDimens.FocusRoom, bottom = AppDimens.SafeV + 24.dp),
    loadingMore: Boolean = false,
    moreError: Boolean = false,
    onRetryMore: () -> Unit = {},
    onNearEnd: () -> Unit = {},
    header: (LazyGridScope.(columns: Int) -> Unit)? = null,
    enterFirst: Boolean = false,
    back: FocusRequester? = null,
    card: @Composable (release: ReleaseDto, index: Int, width: Dp) -> Unit,
) {
    // [enterFirst]: вход в сетку сверху (с вкладок) — на первый постер или туда, где был фокус,
    // а не на ближайший по горизонтали (жалоба с приставки: из «Сегодня» вниз попадали на третий)
    // [back] — карточка, на которую возвращаются с другого экрана: вход в сетку перехватывал и этот
    // запрос фокуса, и пока первый постер на экране (карточка из первых двух рядов), фокус вставал на него
    val first = remember { FocusRequester() }
    val entry = remember { mutableIntStateOf(0) }
    val tail = remember { mutableStateOf(false) }
    // кнопки уже нет: о потере фокуса она могла и не сказать
    LaunchedEffect(moreError) { if (!moreError) tail.value = false }
    val near by rememberUpdatedState(onNearEnd)
    val dir = LocalLayoutDirection.current
    BoxWithConstraints(modifier) {
        val inner = maxWidth - contentPadding.calculateStartPadding(dir) - contentPadding.calculateEndPadding(dir)
        val (cols, cardW) = gridLayout(inner, minColumns, minCard = gridMinCard())
        LaunchedEffect(state, items.size, cols) {
            snapshotFlow { state.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0 }
                .distinctUntilChanged()
                .collect { last -> if (items.isNotEmpty() && last >= items.size - cols * 3) near() }
        }
        EdgeGrid(
            state = state,
            cols = cols,
            keys = remember(items) { items.map { it.id } },
            contentPadding = contentPadding,
            modifier = if (enterFirst && items.isNotEmpty()) Modifier.focusRestorer(back ?: first).focusGroup() else Modifier,
            entry = entry,
            tail = tail.takeIf { moreError },
            raise = if (header == null) cardRaise() else 0.dp,
        ) { cell ->
            header?.invoke(this, cols)
            // contentType: ленивая сетка переиспользует карточку только для карточки, а скелет — для скелета
            itemsIndexed(items, key = { _, r -> r.id }, contentType = { _, _ -> "poster" }) { i, r ->
                val mark = cell(i)
                Box(if (enterFirst && i == entry.intValue) mark.focusRequester(first) else mark) { card(r, i, cardW) }
            }
            if (loadingMore) {
                items(cols, key = { "more$it" }, contentType = { "skeleton" }) { SkeletonPoster(cardW) }
            }
            if (moreError) {
                item(key = "moreError", span = { GridItemSpan(maxLineSpan) }, contentType = "error") {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(stringResource(R.string.catalog_more_error), style = AppType.Body, color = AppColors.Muted)
                        Spacer(Modifier.width(16.dp))
                        AppButton(stringResource(R.string.action_retry), onClick = onRetryMore, icon = AppIcons.Refresh, modifier = Modifier.onFocusChanged { tail.value = it.hasFocus })
                    }
                }
            }
        }
    }
}

/**
 * Сетка, которая ездит целыми рядами: каталог, жанр, вкладки «Жанры» и «Франшизы». Сверху не бывает
 * обрезанного ряда, ←/→ сетку не двигают, удержание ↑/↓ сохраняет колонку.
 *
 * [keys] — ключи карточек по порядку, те же, что в `items(key = …)`. [content] получает метку ячейки:
 * карточка с номером i ставит её на свой внешний блок. До карточек может идти шапка.
 * [entry] — номер карточки, на которую ведёт вход в сетку, если его перехватывает [modifier].
 * [tail] — под карточками есть кнопка («Повторить»); в нём — на ней ли фокус. Нет кнопки — null.
 * [raise] — на сколько край сетки выше отведённого ей места ([raised]); 0 — сетка начинается у самого верха страницы.
 */
@Composable
fun EdgeGrid(
    state: LazyGridState,
    cols: Int,
    keys: List<Any>,
    contentPadding: PaddingValues,
    modifier: Modifier = Modifier,
    entry: MutableIntState? = null,
    tail: State<Boolean>? = null,
    raise: Dp = cardRaise(),
    content: LazyGridScope.(cell: @Composable (Int) -> Modifier) -> Unit,
) {
    // сетка стоит «по краю ряда»: сверху нет наполовину видного ряда
    val aligned = remember(state) {
        {
            val info = state.layoutInfo
            info.visibleItemsInfo.none { it.offset.y < info.viewportStartOffset - 4 && it.offset.y + it.size.height > info.viewportStartOffset + 4 }
        }
    }
    // карточка, на которой фокус (или был последним), и в сетке ли он сейчас. Ключ, а не номер: в «Истории»
    // аниме после просмотра встаёт первым, и по номеру было бы уже другое
    val focused = remember { arrayOfNulls<Any>(1) }
    val inside = remember { booleanArrayOf(false) }
    val below by rememberUpdatedState(tail)
    // страховка: прокрутка закончилась, а сверху виден край ряда (хвосты подписей прежнего ряда
    // или обрезанная карточка, #9) — доводим сетку до края ряда. Почти скрытый ряд прячем,
    // заметную часть — показываем целиком
    val hold = LocalDpadHold.current
    val room = cardRoom()
    val roomPx = with(LocalDensity.current) { room.toPx() }
    val lowPx = with(LocalDensity.current) { GridDimens.FocusRoom.toPx() }
    LaunchedEffect(state, roomPx) {
        // своя докрутка тоже кончается остановкой: после неё не докручиваем ещё раз (у конца
        // списка сетка дальше не едет — иначе попытки шли бы по кругу)
        var own = false
        val outer = this
        snapshotFlow { state.isScrollInProgress }.distinctUntilChanged().collectLatest { scrolling ->
            if (scrolling) return@collectLatest
            if (own) { own = false; return@collectLatest }
            delay(80)
            // кнопку ещё держат — ждём, пока отпустят: едет дальше — эта проверка отменится сама
            snapshotFlow { hold?.holding == true }.first { !it }
            // фокус на кнопке под карточками: сетка и должна стоять в самом низу
            if (below?.value == true) return@collectLatest
            val d = rowAlignCorrection(state.layoutInfo, roomPx, focused[0].takeIf { inside[0] })
            if (d == 0f || (d > 0f && !state.canScrollForward) || (d < 0f && !state.canScrollBackward)) return@collectLatest
            own = true
            // отдельно от collectLatest: начало этой же прокрутки отменяло бы её саму
            outer.launch { state.animateScrollBy(d) }
        }
    }
    // ↑/↓ в ряд, которого ещё нет на экране: сетка подгружала для поиска фокуса по одной карточке —
    // для ↑ последнюю карточку ряда выше, для ↓ первую ниже, и фокус перескакивал на крайнюю
    // (жалоба с приставки: удержание ↑ с третьей карточки уводило вправо). Сами прокручиваем
    // на ряд и ставим фокус на карточку той же колонки
    val requesters = remember { HashMap<Int, FocusRequester>() }
    val busy = remember { booleanArrayOf(false) }
    val scope = rememberCoroutineScope()
    val focusManager = LocalFocusManager.current
    val gapPx = with(LocalDensity.current) { GridDimens.RowGap.toPx() }
    val currentKeys by rememberUpdatedState(keys)
    val rowKeys = Modifier.onPreviewKeyEvent { e ->
        if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
        val dir = when (e.key) {
            Key.DirectionUp -> -1
            Key.DirectionDown -> 1
            else -> return@onPreviewKeyEvent false
        }
        if (busy[0]) return@onPreviewKeyEvent true
        val list = currentKeys
        val i = list.indexOf(focused[0])
        val t = i + dir * cols
        // ↑ с кнопки под карточками — на карточку, с которой на неё пришли, а не через ряд
        if (below?.value == true && dir < 0) return@onPreviewKeyEvent runCatching { requesters[i]?.requestFocus() }.getOrNull() == true
        if (i !in list.indices || t !in list.indices) return@onPreviewKeyEvent false
        val info = state.layoutInfo
        val cur = info.visibleItemsInfo.firstOrNull { it.key == list[i] } ?: return@onPreviewKeyEvent false
        val holding = hold?.holding == true
        // одно нажатие в ряд, который уже в раскладке, — обычный переход фокуса и плавная прокрутка
        if (!holding && info.visibleItemsInfo.any { it.index == cur.index + dir * cols }) return@onPreviewKeyEvent false
        busy[0] = true
        // Удержание: прокрутка и фокус — в одном кадре (UNDISPATCHED: прямо здесь, а не позже). Раньше между ними
        // проходило два кадра: ряд съезжал вниз вместе с рамкой, и только потом рамка переходила
        // выше, — а через шаг, наоборот, рамка уходила за край и сетка догоняла её («проскальзывает»).
        // Только scrollBy: scrollToItem сбрасывает заранее построенные ряды ([rememberTvGridState]),
        // и при удержании ↑ каждый ряд строился с нуля прямо в кадре (0.8.14)
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            try {
                fun target() = state.layoutInfo.visibleItemsInfo.firstOrNull { it.index == cur.index + dir * cols }
                fun rowHeight(y: Int) = state.layoutInfo.visibleItemsInfo.filter { it.offset.y == y }.maxOf { it.size.height }
                // ряда-цели нет в раскладке — показываем его край: теперь известен точный верх
                if (target() == null) {
                    val need = if (dir < 0) info.viewportStartOffset - (cur.offset.y - gapPx) + 2f
                    else cur.offset.y + rowHeight(cur.offset.y) + gapPx - info.viewportEndOffset + 2f
                    if (need > 0f) state.scrollBy(dir * need)
                }
                // удержание: сразу ставим ряд на место — туда же, куда его привела бы прокрутка
                // к фокусу ([EdgeScroll]); одно нажатие она довезёт сама, плавно
                val row = if (holding) target() else null
                if (row != null) {
                    val now = state.layoutInfo
                    val top = (row.offset.y + now.beforeContentPadding).toFloat()
                    val d = rowDistance(top, rowHeight(row.offset.y).toFloat(), now.viewportSize.height.toFloat(), roomPx, lowPx, aligned())
                    if (d != 0f) state.scrollBy(d)
                }
                // одно нажатие: плавной прокрутке к фокусу нужна карточка, уже поставленная на место
                if (!holding) repeat(2) { withFrameNanos { } }
                val req = requesters[t]
                if (req == null || !runCatching { req.requestFocus() }.getOrDefault(false)) {
                    focusManager.moveFocus(if (dir < 0) FocusDirection.Up else FocusDirection.Down)
                }
            } finally {
                busy[0] = false
            }
        }
        true
    }
    // кнопка под карточками получила фокус: довозим сетку до самого низа. Просьбу показать себя во время другой
    // прокрутки Compose пропускал: кнопка оставалась за краем экрана, и рамки не было нигде
    LaunchedEffect(state) {
        snapshotFlow { below?.value == true && !state.isScrollInProgress && state.canScrollForward }.collectLatest { hidden ->
            if (!hidden) return@collectLatest
            withFrameNanos { }
            scope.launch { state.animateScrollBy(state.layoutInfo.viewportSize.height.toFloat()) }
        }
    }
    // метка ячейки: по ней находим карточку той же колонки в соседнем ряду
    val cell: @Composable (Int) -> Modifier = { i ->
        val req = remember { FocusRequester() }
        DisposableEffect(i, req) {
            requesters[i] = req
            onDispose { if (requesters[i] === req) requesters.remove(i) }
        }
        Modifier.focusRequester(req).onFocusChanged { if (it.hasFocus) focused[0] = currentKeys.getOrNull(i) }
    }
    // карточка в фокусе переехала за край экрана — сетка едет за ней: иначе рамки фокуса нигде не видно
    LaunchedEffect(keys) {
        withFrameNanos { }
        // сетка ещё едет к прежнему месту карточки: пусть остановится. Фокус за это время мог уйти на соседнюю
        do {
            snapshotFlow { state.isScrollInProgress }.first { !it }
            withFrameNanos { }
            snapshotFlow { hold?.holding == true }.first { !it }
        } while (busy[0] || state.isScrollInProgress)
        val key = focused[0]
        val place = keys.indexOf(key)
        if (place < 0 || !inside[0]) return@LaunchedEffect
        val info = state.layoutInfo
        val seen = info.visibleItemsInfo.firstOrNull { it.key == key }
        if (seen != null && seen.offset.y >= info.viewportStartOffset && seen.offset.y + seen.size.height <= info.viewportEndOffset) return@LaunchedEffect
        val header = info.visibleItemsInfo.firstOrNull { it.key != key && it.key in currentKeys }?.let { it.index - currentKeys.indexOf(it.key) } ?: 0
        state.scrollToItem(if (place < cols) 0 else header + place / cols * cols)
    }
    // карточка в фокусе из списка ушла (♥ сняли с телефона, расписание поменялось): фокус — на то же место
    // сетки, иначе он прыгал на вкладку. Считаем при сборке: при раскладке карточка уйдёт вместе с фокусом
    val before = remember { arrayOf(keys) }
    // кнопка под карточками исчезла вместе с фокусом (нажали «Повторить», сеть вернулась) — на карточку над ней
    val hadTail = remember { arrayOf(tail) }
    val lost = remember(keys, tail) {
        val gone = tail == null && hadTail[0]?.value == true
        hadTail[0] = tail
        if (gone && keys.isNotEmpty()) {
            before[0] = keys
            return@remember arrayOf(keys.indexOf(focused[0]).let { if (it < 0) keys.lastIndex else it })
        }
        val i = before[0].indexOf(focused[0])
        before[0] = keys
        if (i < 0 || !inside[0] || keys.isEmpty() || focused[0] in keys) null else arrayOf(i.coerceAtMost(keys.lastIndex))
    }
    LaunchedEffect(lost) {
        val i = lost?.first() ?: return@LaunchedEffect
        // вход в сетку перехватывает запрос и ставит фокус на свою карточку — пусть это будет она
        entry?.intValue = i
        try {
            repeat(2) { attempt ->
                withFrameNanos { }
                val done = runCatching { requesters[i]?.requestFocus() }.getOrNull() == true
                if (done && focused[0] == keys[i] || attempt > 0) return@LaunchedEffect
                val shown = state.layoutInfo.visibleItemsInfo.firstOrNull { it.key in keys }
                state.scrollToItem((shown?.let { it.index - keys.indexOf(it.key) } ?: 0) + i / cols * cols)
            }
        } finally {
            entry?.intValue = 0
        }
    }
    // запас снизу — под название и «2027 • ТВ» под постером
    EdgeScroll(top = room, bottom = GridDimens.FocusRoom + 64.dp, alignRows = true, aligned = aligned, grid = state) {
        LazyVerticalGrid(
            columns = GridCells.Fixed(cols),
            state = state,
            contentPadding = if (raise == 0.dp) contentPadding else contentPadding.lower(raise),
            horizontalArrangement = Arrangement.spacedBy(GridDimens.Gap, Alignment.Start),
            verticalArrangement = Arrangement.spacedBy(GridDimens.RowGap),
            modifier = Modifier.raised(raise).onFocusChanged { inside[0] = it.hasFocus }.then(rowKeys).then(modifier),
        ) { content(cell) }
    }
}

/** Отступ сверху больше на [by]. */
@Composable
private fun PaddingValues.lower(by: Dp): PaddingValues {
    val dir = LocalLayoutDirection.current
    return remember(this, by, dir) { PaddingValues(calculateStartPadding(dir), calculateTopPadding() + by, calculateEndPadding(dir), calculateBottomPadding()) }
}

/** Обычная карточка релиза в сетке: постер, рейтинг, «2027 • ТВ» и название. */
@Composable
fun ReleaseGridCard(r: ReleaseDto, width: Dp, onOpen: (String) -> Unit, modifier: Modifier = Modifier, label: List<String> = emptyList(), isNew: Boolean = false) {
    GridPoster(
        title = r.name.main,
        poster = ImageUrlResolver.resolve(r.poster?.best()),
        width = width,
        rating = r.rating?.average,
        releaseId = r.id,
        meta = r.yearAndType(),
        label = label,
        isNew = isNew,
        onClick = { onOpen(r.routeKey) },
        modifier = modifier,
    )
}

/** Плашка-заглушка постера с местом под подпись. */
@Composable
fun SkeletonPoster(width: Dp) {
    Column(Modifier.width(width)) {
        Skeleton(Modifier.size(width, width * (AppDimens.PosterH / AppDimens.PosterW)))
        Spacer(Modifier.height(10.dp))
        Skeleton(Modifier.fillMaxWidth(0.5f).height(12.dp))
        Spacer(Modifier.height(6.dp))
        Skeleton(Modifier.fillMaxWidth(0.85f).height(14.dp))
    }
}

/** Скелет сетки на время первой загрузки (§4.15). */
@Composable
fun GridSkeleton(
    modifier: Modifier = Modifier,
    minColumns: Int = gridMinColumns(),
    contentPadding: PaddingValues = PaddingValues(start = GridDimens.FocusRoom, end = AppDimens.SafeH, top = GridDimens.FocusRoom),
    rows: Int = 2,
) {
    BoxWithConstraints(modifier.padding(contentPadding)) {
        val (cols, cardW) = gridLayout(maxWidth, minColumns, minCard = gridMinCard())
        Column(verticalArrangement = Arrangement.spacedBy(GridDimens.RowGap)) {
            repeat(rows) {
                Row(horizontalArrangement = Arrangement.spacedBy(GridDimens.Gap)) {
                    repeat(cols) { SkeletonPoster(cardW) }
                }
            }
        }
    }
}

/**
 * На сколько докрутить остановившуюся сетку, чтобы сверху не было видно края ряда (#9).
 * 0 — всё ровно. Координаты — от верхнего края сетки (с отступом), [roomPx] — запас над рядом.
 * [focused] — ключ карточки в фокусе: она важнее ровного верха, и её ряд не прячем (случайные стрелки,
 * текст 130 %: у конца списка сетка возвращалась к верхнему ряду, и ряд с фокусом уходил за нижний край).
 * Быстрые ↑ и ↓: сетка ехала к верхнему ряду, а фокус уже снова внизу, — доезжаем до него.
 */
internal fun rowAlignCorrection(info: LazyGridLayoutInfo, roomPx: Float, focused: Any? = null): Float {
    val before = info.beforeContentPadding
    val rows = info.visibleItemsInfo.groupBy { it.offset.y }
        .map { (y, list) -> (y + before).toFloat() to (y + before + list.maxOf { it.size.height }).toFloat() }
        .sortedBy { it.first }
    val at = info.visibleItemsInfo.firstOrNull { it.key == focused }
    if (at != null && at.offset.y + at.size.height > info.viewportEndOffset + 1) return at.offset.y + before - roomPx
    val cut = rows.firstOrNull { (top, bottom) -> top < -1f && bottom > 1f } ?: return 0f
    val (top, bottom) = cut
    val next = rows.firstOrNull { it.first >= bottom }
    val visible = bottom / (bottom - top)
    val onCut = at != null && (at.offset.y + before).toFloat() == top
    // почти скрыт (хвосты подписей) — прячем, следующий ряд встаёт к верху; иначе показываем целиком
    if (visible < 0.4f && next != null && !onCut) return next.first - roomPx
    val back = top - roomPx
    return if (at != null && at.offset.y + at.size.height - back > info.viewportEndOffset) 0f else back
}
