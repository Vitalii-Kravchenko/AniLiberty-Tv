package com.anilibertytv.box.feature.search

import com.anilibertytv.box.core.designsystem.FocusMemory
import com.anilibertytv.box.feature.common.returnFocus
import com.anilibertytv.box.feature.common.StartOver
import com.anilibertytv.box.feature.common.keepErrorWhileLoading
import com.anilibertytv.box.feature.common.rememberTvGridState
import kotlinx.coroutines.delay
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import com.anilibertytv.box.core.datastore.KeyboardPref
import com.anilibertytv.box.core.datastore.LocalInputPrefs
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Icon
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import com.anilibertytv.box.R
import com.anilibertytv.box.core.designsystem.AppColors
import com.anilibertytv.box.core.designsystem.AppDimens
import com.anilibertytv.box.core.designsystem.AppIcons
import com.anilibertytv.box.core.designsystem.AppType
import com.anilibertytv.box.core.designsystem.FilterChip
import com.anilibertytv.box.core.designsystem.GridDimens
import com.anilibertytv.box.core.designsystem.KeyboardEvent
import com.anilibertytv.box.core.designsystem.TvKeyboard
import com.anilibertytv.box.core.designsystem.edgeFade
import com.anilibertytv.box.core.designsystem.requestFocusAfterFrame
import com.anilibertytv.box.core.designsystem.rememberInteractions
import com.anilibertytv.box.core.util.UiState
import com.anilibertytv.box.feature.common.ErrorState
import com.anilibertytv.box.feature.common.PhysicalKeys
import com.anilibertytv.box.feature.common.GridSkeleton
import com.anilibertytv.box.feature.common.ReleaseGrid
import com.anilibertytv.box.feature.common.ReleaseGridCard
import com.anilibertytv.box.feature.common.gridMinColumns
import com.anilibertytv.box.navigation.OnPageStart
import com.anilibertytv.box.navigation.RailItem
import com.anilibertytv.shared.input.KeyboardTrailing
import com.anilibertytv.shared.input.SearchHistory
import com.anilibertytv.shared.input.SearchRules
import com.anilibertytv.shared.input.TextInput
import com.anilibertytv.shared.model.ReleaseDto

/** Запрос на поиск снаружи: кнопка поиска пульта (сразу слушать) или Google Assistant (готовый текст). */
data class SearchRequest(val query: String? = null, val voice: Boolean = false)

/** Действия экрана поиска. */
interface SearchActions {
    fun onKey(e: KeyboardEvent)
    fun setText(text: String)
    /** Подсказка из истории: подставить и запомнить. */
    fun pick(query: String)
    fun open(key: String)
    fun retry()
    fun clearHistory()
    /** Запомнить текущий запрос (системная клавиатура: «Поиск»). */
    fun remember()
}

@Composable
fun SearchScreen(
    onOpenRelease: (String) -> Unit,
    request: SearchRequest? = null,
    onRequestHandled: () -> Unit = {},
    viewModel: SearchViewModel = hiltViewModel(),
) {
    val input by viewModel.input.collectAsStateWithLifecycle()
    val keyboard by viewModel.keyboard.collectAsStateWithLifecycle()
    val history by viewModel.history.collectAsStateWithLifecycle()
    val results by viewModel.results.collectAsStateWithLifecycle()
    val popular by viewModel.popular.collectAsStateWithLifecycle()
    val voice = rememberVoiceController(
        viewModel.voicePolicy,
        onPartial = viewModel::setText,
        onFinal = { viewModel.setText(it); viewModel.remember(it) },
    )
    val actions = remember(viewModel, onOpenRelease) {
        object : SearchActions {
            override fun onKey(e: KeyboardEvent) = viewModel.onKey(e)
            override fun setText(text: String) = viewModel.setText(text)
            override fun pick(query: String) {
                viewModel.setText(query)
                viewModel.remember(query)
            }
            override fun open(key: String) {
                viewModel.remember()
                onOpenRelease(key)
            }
            override fun retry() = viewModel.retry()
            override fun clearHistory() = viewModel.clearHistory()
            override fun remember() = viewModel.remember()
        }
    }
    LaunchedEffect(request) {
        val r = request ?: return@LaunchedEffect
        r.query?.takeIf { it.isNotBlank() }?.let { actions.pick(it) }
        if (r.voice) {
            if (voice.available) voice.start() else Unit
        }
        onRequestHandled()
    }
    SearchContent(input, keyboard, history, results, popular, voice.ui, voice, actions)
}

/**
 * Поиск (§4.8, макеты 16–18): слева строка запроса, своя клавиатура и «Недавно искали», справа
 * живые результаты (без запроса — «Популярное»). Первое Back с клавиатуры переводит фокус на
 * результаты, второе уходит с экрана. Физическая клавиатура и цифры пульта печатают сразу в поле.
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun SearchContent(
    input: TextInput,
    keyboard: KeyboardState,
    history: List<String>,
    results: SearchResults,
    popular: UiState<List<ReleaseDto>>,
    voiceUi: VoiceUi,
    voice: VoiceActions,
    actions: SearchActions,
) {
    val large = LocalDensity.current.fontScale > 1.15f
    val scope = rememberCoroutineScope()
    val firstKey = remember { FocusRequester() }
    val fieldFocus = remember { FocusRequester() }
    val restore = remember { FocusRequester() }
    val gridState = rememberTvGridState()
    var lastFocus by rememberSaveable { mutableStateOf<Int?>(null) }
    var keyboardFocused by remember { mutableStateOf(false) }
    // «Клавиатура → Системная» (§7.5): сразу клавиатура телевизора
    val systemFirst = LocalInputPrefs.current.keyboard == KeyboardPref.System
    var systemMode by rememberSaveable { mutableStateOf(systemFirst) }
    val query = SearchHistory.normalize(input.text)
    val searching = SearchRules.shouldSearch(query)
    val shown: List<ReleaseDto> = if (searching) results.items else (popular as? UiState.Content)?.data.orEmpty()
    val focusTarget = shown.firstOrNull { it.id == lastFocus }?.id ?: shown.firstOrNull()?.id
    // «Парковка» фокуса: пока клавиатура и поле меняются местами, фокус держит
    // невидимая точка внутри экрана — иначе Android отдаёт его меню слева, и оно мигает
    val park = remember { FocusRequester() }
    var parked by remember { mutableStateOf(false) }
    fun parkFocus() {
        parked = true
        runCatching { park.requestFocus() }
    }
    fun openSystem() {
        parkFocus()
        systemMode = true
    }
    fun leaveSystem(toResults: Boolean) {
        if (!systemMode) return
        parkFocus()
        systemMode = false
        scope.launch {
            val target = if (toResults && focusTarget != null) restore else firstKey
            if (!target.requestFocusAfterFrame()) firstKey.requestFocusAfterFrame()
        }
    }


    // здесь место фокуса — состояние: от него зависит, куда ведут «Назад» и Enter с клавиатуры
    val memory = remember {
        object : FocusMemory<Int>(null) {
            override var value: Int?
                get() = lastFocus
                set(v) { lastFocus = v }
        }
    }
    returnFocus(memory, shown.map { it.id }, gridState, restore, otherwise = firstKey, first = false)
    // «Поиск» выбран в меню (§4.2): фокус на первую букву
    OnPageStart(RailItem.Search) {
        lastFocus = null
        gridState.requestScrollToItem(0)
        if (systemFirst) {
            if (!systemMode) openSystem()
        } else {
            systemMode = false
            firstKey.requestFocusAfterFrame()
        }
    }
    // пока ищется, на экране прежнее: сетку не трогаем. После закрытия системой — тоже: место вернётся с фокусом
    StartOver(gridState, results.query.takeIf { !searching || (it == query && !results.loading) })

    // первое Back с клавиатуры — к результатам (§3.6), текст не стирается
    BackHandler(enabled = keyboardFocused && !systemMode && focusTarget != null && voiceUi == VoiceUi.Idle) {
        runCatching { restore.requestFocus() }
    }
    BackHandler(enabled = systemMode) { leaveSystem(toResults = false) }

    val physical = remember { PhysicalKeys() }
    BoxWithConstraints(Modifier.fillMaxSize()) {
    // клавиатура — около половины экрана, но на широких экранах не шире 480 dp: остальное — результатам
    val leftW = (maxWidth * (if (large) 0.52f else 0.47f)).coerceAtMost(if (large) 560.dp else 480.dp)
    Row(
        Modifier
            .fillMaxSize()
            .onPreviewKeyEvent { e ->
                // Enter после набранного — к результатам, как «Готово» системной клавиатуры
                physical.typed(e.nativeKeyEvent, systemMode, actions::onKey) {
                    if (focusTarget != null && runCatching { restore.requestFocus() }.isSuccess) {
                        actions.remember()
                        physical.done()
                    }
                }
            },
    ) {
        Box(Modifier.fillMaxHeight().width(leftW)) {
            Box(
                Modifier
                    .size(1.dp)
                    .focusRequester(park)
                    .focusProperties { canFocus = parked }
                    .onFocusChanged { if (!it.isFocused) parked = false }
                    .focusable(),
            )
            Column(
                Modifier
                    .fillMaxSize()
                    .onFocusChanged { keyboardFocused = it.hasFocus }
                    .padding(start = 40.dp, end = 8.dp, top = AppDimens.SafeV + 8.dp, bottom = AppDimens.SafeV),
            ) {
                QueryField(
                    input = input,
                    systemMode = systemMode,
                    focus = fieldFocus,
                    onOpenSystem = ::openSystem,
                    onSystemText = actions::setText,
                    onSystemDone = {
                        actions.remember()
                        leaveSystem(toResults = true)
                    },
                    onSystemBack = { leaveSystem(toResults = false) },
                )
                Spacer(Modifier.height(18.dp))
                if (systemMode) {
                    Text(stringResource(R.string.search_system_hint), style = AppType.Body, color = AppColors.Muted)
                } else {
                    TvKeyboard(
                        layout = keyboard.layout,
                        previous = keyboard.previous,
                        shift = input.shift,
                        trailing = if (voice.available) KeyboardTrailing.Mic else KeyboardTrailing.None,
                        micDimmed = voice.dimmed,
                        firstKey = firstKey,
                        modifier = Modifier.fillMaxWidth().focusGroup(),
                        onKey = { e ->
                            when (e) {
                                KeyboardEvent.System -> openSystem()
                                KeyboardEvent.Mic -> voice.start()
                                else -> actions.onKey(e)
                            }
                        },
                    )
                    // сначала совпадения с набранным, потом остальная история (макет 16)
                    Recent((SearchHistory.suggestions(history, query) + history).distinct().take(8), firstKey, actions)
                }
            }
        }
        Column(Modifier.weight(1f).fillMaxHeight().padding(top = AppDimens.SafeV + 8.dp)) {
            ResultsTitle(searching, results, query)
            Spacer(Modifier.height(4.dp))
            val pad = PaddingValues(start = 24.dp, end = 32.dp, top = GridDimens.FocusRoom, bottom = AppDimens.SafeV + 24.dp)
            val minCols = gridMinColumns(4)
            // набрали вторую букву, а поиск ещё не начался (ждёт 0,4 с) — это тоже «ищем», а не «ничего не нашлось»
            val loading = if (searching) results.items.isEmpty() && (results.loading || (results.query != query && results.error == null)) else popular is UiState.Loading
            val error = keepErrorWhileLoading(if (searching) results.error else (popular as? UiState.Error)?.message, loading)
            when {
                error != null && shown.isEmpty() -> Box(Modifier.padding(start = 0.dp)) {
                    ErrorState(stringResource(R.string.search_error_title), stringResource(R.string.catalog_offline_text), actions::retry, details = error)
                }
                loading -> GridSkeleton(minColumns = minCols, contentPadding = pad)
                searching && shown.isEmpty() -> EmptyResults(query)
                else -> ReleaseGrid(
                    items = shown,
                    state = gridState,
                    minColumns = minCols,
                    contentPadding = pad,
                    modifier = Modifier.focusRestorer(restore),
                ) { r, _, w ->
                    ReleaseGridCard(
                        r, w, actions::open,
                        Modifier
                            .then(if (r.id == focusTarget) Modifier.focusRequester(restore) else Modifier)
                            .onFocusChanged { if (it.isFocused) lastFocus = r.id },
                    )
                }
            }
        }
    }
    }

    when (voiceUi) {
        is VoiceUi.Listening -> VoiceOverlay(voiceUi, onDone = voice::finish, onCancel = voice::cancel)
        is VoiceUi.Panel -> VoicePanelDialog(
            kind = voiceUi.kind,
            systemAvailable = voice.systemDialogAvailable,
            onRetry = { voice.closePanel(); voice.start(force = true) },
            onSystem = { voice.closePanel(); voice.openSystemDialog() },
            onPhone = { voice.closePanel(); systemMode = true },
            onKeyboard = { voice.closePanel(); scope.launch { firstKey.requestFocusAfterFrame() } },
            onDismiss = { voice.closePanel(); scope.launch { firstKey.requestFocusAfterFrame() } },
        )
        VoiceUi.Idle -> Unit
    }
}

/**
 * Строка запроса (макет 16): лупа, текст и мигающий курсор в конце. OK на поле открывает
 * системную клавиатуру (⌨): тогда это настоящее поле ввода — так работает и ввод с телефона.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun QueryField(
    input: TextInput,
    systemMode: Boolean,
    focus: FocusRequester,
    onOpenSystem: () -> Unit,
    onSystemText: (String) -> Unit,
    onSystemDone: () -> Unit,
    onSystemBack: () -> Unit,
) {
    val shape = RoundedCornerShape(12.dp)
    val textStyle = AppType.BodyL.copy(fontSize = 24.sp, lineHeight = 30.sp, color = AppColors.Text)
    if (systemMode) {
        val ime = LocalSoftwareKeyboardController.current
        val edit = remember { FocusRequester() }
        var imeSeen by remember { mutableStateOf(false) }
        val imeVisible = WindowInsets.isImeVisible
        LaunchedEffect(Unit) {
            edit.requestFocusAfterFrame()
            ime?.show()
        }
        // системная клавиатура спрятана кнопкой «Назад» — сразу возвращаем нашу,
        // без второго нажатия (если система сообщает о клавиатуре через insets)
        LaunchedEffect(imeVisible) {
            if (imeVisible) imeSeen = true else if (imeSeen) onSystemBack()
        }
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = 60.dp)
                .background(AppColors.Elevated, shape)
                .then(Modifier.padding(horizontal = 18.dp)),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(AppIcons.Keyboard, contentDescription = null, tint = AppColors.Muted, modifier = Modifier.size(24.dp))
            Spacer(Modifier.width(14.dp))
            BasicTextField(
                value = input.text,
                onValueChange = { onSystemText(it.take(input.maxLength)) },
                singleLine = true,
                textStyle = textStyle,
                cursorBrush = SolidColor(AppColors.Brand),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { ime?.hide(); onSystemDone() }),
                modifier = Modifier
                    .weight(1f)
                    .focusRequester(edit)
                    // «Назад» при спрятанной системной клавиатуре: поле само его не съедает
                    // (снятие выделения мигало курсором), а сразу возвращает нашу клавиатуру
                    .onPreviewKeyEvent { e ->
                        if (e.key != Key.Back) return@onPreviewKeyEvent false
                        if (e.type == KeyEventType.KeyUp) onSystemBack()
                        true
                    },
            )
        }
        return
    }
    Surface(
        interactionSource = rememberInteractions(),
        onClick = onOpenSystem,
        modifier = Modifier.fillMaxWidth().heightIn(min = 60.dp).focusRequester(focus),
        shape = ClickableSurfaceDefaults.shape(shape),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1f),
        border = ClickableSurfaceDefaults.border(
            border = Border(BorderStroke(1.dp, AppColors.Border), shape = shape),
            focusedBorder = Border(BorderStroke(2.dp, AppColors.Text), shape = shape),
        ),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = AppColors.Surface,
            contentColor = AppColors.Text,
            focusedContainerColor = AppColors.Elevated,
            focusedContentColor = AppColors.Text,
        ),
    ) {
        Row(Modifier.fillMaxWidth().heightIn(min = 60.dp).padding(horizontal = 18.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(AppIcons.Search, contentDescription = null, tint = AppColors.Muted, modifier = Modifier.size(24.dp))
            Spacer(Modifier.width(14.dp))
            if (input.text.isEmpty()) {
                Caret()
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.search_hint), style = textStyle, color = AppColors.Faint, maxLines = 1, overflow = TextOverflow.Ellipsis)
            } else {
                // длинный запрос: виден конец, где курсор
                Text(
                    input.text,
                    style = textStyle,
                    maxLines = 1,
                    overflow = TextOverflow.StartEllipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                Spacer(Modifier.width(2.dp))
                Caret()
            }
        }
    }
}

/**
 * Курсор: мигает только прозрачностью (§3.5), два раза в секунду по таймеру, а не анимацией
 * на каждый кадр. При выключенных анимациях бесконечная анимация остановилась бы на «невидим».
 */
@Composable
internal fun Caret(height: androidx.compose.ui.unit.Dp = 28.dp) {
    val shown = remember { mutableStateOf(true) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(530)
            shown.value = !shown.value
        }
    }
    Box(
        Modifier
            .size(2.5.dp, height)
            .graphicsLayer { alpha = if (shown.value) 1f else 0f }
            .background(AppColors.Brand),
    )
}

/** «Недавно искали»: история, а при наборе — совпадения из неё. */
@Composable
private fun Recent(items: List<String>, keyboard: FocusRequester, actions: SearchActions) {
    if (items.isEmpty()) return
    Spacer(Modifier.height(22.dp))
    Text(stringResource(R.string.search_recent), style = AppType.BodyStrong, color = AppColors.Muted)
    Spacer(Modifier.height(8.dp))
    val state = rememberLazyListState()
    // выбранный запрос встаёт в начало истории, а ряд держал прежнюю прокрутку — чип с фокусом
    // уезжал за левый край, и фокус пропадал из виду (замер на приставке): возвращаем ряд в начало
    LaunchedEffect(items.firstOrNull()) { if (state.firstVisibleItemIndex > 0 || state.firstVisibleItemScrollOffset > 0) state.scrollToItem(0) }
    @OptIn(ExperimentalComposeUiApi::class)
    LazyRow(
        state = state,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        contentPadding = PaddingValues(start = 4.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
        modifier = Modifier.fillMaxWidth().edgeFade(state).focusRestorer().focusGroup(),
    ) {
        items(items, key = { it }) { q ->
            FilterChip(q, selected = false, onClick = { actions.pick(q) }, leading = AppIcons.History)
        }
        item(key = "clear") {
            // ряд исчезнет вместе с кнопкой — фокус заранее на клавиатуру
            FilterChip(
                stringResource(R.string.search_clear_history), selected = false,
                onClick = { runCatching { keyboard.requestFocus() }; actions.clearHistory() }, leading = AppIcons.Close,
            )
        }
    }
}

@Composable
private fun ResultsTitle(searching: Boolean, results: SearchResults, query: String) {
    Row(Modifier.padding(start = 24.dp + 4.dp, end = 32.dp), verticalAlignment = Alignment.CenterVertically) {
        if (searching) {
            Text(stringResource(R.string.search_results), style = AppType.RowTitle, maxLines = 1)
            if (!results.loading || results.items.isNotEmpty()) {
                if (results.query == query && results.error == null) {
                    Text(" · ${results.items.size}", style = AppType.RowTitle, color = AppColors.Faint, maxLines = 1)
                }
            }
        } else {
            Text(stringResource(R.string.search_popular), style = AppType.RowTitle, maxLines = 1)
            Spacer(Modifier.width(12.dp))
            Text(
                stringResource(if (query.length == 1) R.string.search_type_more else R.string.search_popular_hint),
                style = AppType.Caption,
                color = AppColors.Faint,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun EmptyResults(query: String) {
    Column(Modifier.padding(start = 28.dp, end = 32.dp, top = 32.dp).widthIn(max = 520.dp)) {
        Icon(AppIcons.Search, contentDescription = null, tint = AppColors.Faint, modifier = Modifier.size(40.dp))
        Spacer(Modifier.height(16.dp))
        Text(stringResource(R.string.search_empty_title, query), style = AppType.H2, maxLines = 3, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.height(8.dp))
        Text(stringResource(R.string.search_empty_text), style = AppType.Body, color = AppColors.Muted)
    }
}
