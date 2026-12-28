package com.anilibertytv.box.feature.player

import com.anilibertytv.box.feature.seasonal.SeasonStage
import com.anilibertytv.box.feature.seasonal.SeasonLook
import com.anilibertytv.box.feature.seasonal.LocalSeason
import com.anilibertytv.box.core.designsystem.LocalCardDecor
import androidx.compose.runtime.CompositionLocalProvider
import kotlinx.coroutines.withContext
import com.anilibertytv.box.core.designsystem.RealTimeMotion
import com.anilibertytv.box.core.datastore.SkipMode
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.Animatable
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.platform.LocalResources
import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.compose.ContentFrame
import com.anilibertytv.box.feature.player.ads.AdActions
import com.anilibertytv.box.feature.player.ads.AdScreen
import com.anilibertytv.box.core.designsystem.AppColors
import com.anilibertytv.shared.model.EpisodeDto
import com.anilibertytv.shared.player.PlaybackRules
import com.anilibertytv.shared.player.Quality
import kotlinx.coroutines.delay

/** Действия плеера: ViewModel или заглушка в скриншот-тестах. */
interface PlayerActions {
    fun togglePlay() {}
    fun play() {}
    fun pause() {}
    fun seekBy(deltaSec: Int) {}
    fun scrubBy(deltaSec: Int) {}
    fun commitSeek() {}
    fun cancelScrub() {}
    fun skip() {}
    fun answerResume(fromStart: Boolean) {}
    fun playNext() {}
    /** OK или конец отсчёта на карточке «Следующий эпизод» с серией [id]. */
    fun playFromCard(id: String) = playNext()
    fun playPrevious() {}
    fun playEpisode(ep: EpisodeDto) {}
    fun restartRelease() {}
    fun dismissNext() {}
    fun setQuality(q: Quality?) {}
    fun setSpeed(v: Float) {}
    fun setFrame(f: FrameMode) {}
    fun retry() {}
    fun failedQuality(q: Quality) {}
    fun clearToast() {}
}

private class VmActions(private val vm: PlayerViewModel) : PlayerActions {
    override fun togglePlay() = vm.togglePlay()
    override fun play() = vm.play()
    override fun pause() = vm.pause()
    override fun seekBy(deltaSec: Int) = vm.seekBy(deltaSec)
    override fun scrubBy(deltaSec: Int) = vm.scrubBy(deltaSec)
    override fun commitSeek() = vm.commitSeek()
    override fun cancelScrub() = vm.cancelScrub()
    override fun skip() = vm.skip()
    override fun answerResume(fromStart: Boolean) = vm.answerResume(fromStart)
    override fun playNext() = vm.playNext()
    override fun playFromCard(id: String) = vm.playNext(card = id)
    override fun playPrevious() = vm.playPrevious()
    override fun playEpisode(ep: EpisodeDto) = vm.playEpisode(ep)
    override fun restartRelease() = vm.restartRelease()
    override fun dismissNext() = vm.dismissNext()
    override fun setQuality(q: Quality?) = vm.setQuality(q)
    override fun setSpeed(v: Float) = vm.setSpeed(v)
    override fun setFrame(f: FrameMode) = vm.setFrame(f)
    override fun retry() = vm.retry()
    override fun failedQuality(q: Quality) = vm.failedQuality(q)
    override fun clearToast() = vm.clearToast()
}

/** Серия стоит столько без ответа зрителя — телевизору снова можно погасить экран. */
private const val SCREEN_OFF_MS = 30 * 60_000L

/** Боковые панели плеера. */
enum class PlayerPanel { Episodes, Quality, Speed, Frame }

@OptIn(UnstableApi::class)
@Composable
fun PlayerScreen(onBack: () -> Unit, onOpenRelease: (String) -> Unit, onPlayRelease: (String) -> Unit = {}) {
    val vm: PlayerViewModel = hiltViewModel()
    // уходим из плеера: видео (SurfaceView не гаснет вместе с экраном) убираем сразу —
    // экран плавно гаснет чёрным, без застывшего кадра поверх анимации перехода
    var leaving by remember { mutableStateOf(false) }
    val latestBack by rememberUpdatedState(onBack)
    val latestOpen by rememberUpdatedState(onOpenRelease)
    val leaveBack: () -> Unit = remember(vm) { { leaving = true; vm.onLeaving(); latestBack() } }
    val leaveToRelease: (String) -> Unit = remember(vm) { { alias -> leaving = true; vm.onLeaving(); latestOpen(alias) } }
    val latestPlay by rememberUpdatedState(onPlayRelease)
    val leaveToPlay: (String) -> Unit = remember(vm) { { alias -> leaving = true; vm.onLeaving(); latestPlay(alias) } }
    val ui by vm.ui.collectAsStateWithLifecycle()
    val tick = vm.tick.collectAsStateWithLifecycle()
    val player by vm.player.collectAsStateWithLifecycle()
    val actions = remember(vm) { VmActions(vm) }
    // частота экрана под серию (§14 п.1)
    MatchFrameRate(player, ui.settings.frameRate, vm::logInfo, vm.frames)

    // плеер освобождается в onStop и создаётся заново в onStart (§5.4)
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle, vm) {
        val obs = LifecycleEventObserver { _, e ->
            when (e) {
                Lifecycle.Event.ON_START -> vm.onStart()
                Lifecycle.Event.ON_STOP -> vm.onStop()
                else -> Unit
            }
        }
        lifecycle.addObserver(obs)
        onDispose { lifecycle.removeObserver(obs) }
    }

    // реклама перед эпизодом (§7.6) — вместо плеера, пока не закончится
    val ad by vm.ad.collectAsStateWithLifecycle()
    val adPlayer by vm.adPlayer.collectAsStateWithLifecycle()
    val adActions = remember(vm) { VmAdActions(vm) }
    val shownAd = ad
    if (shownAd != null) {
        AdScreen(
            ad = shownAd,
            actions = adActions,
            onBack = leaveBack,
            video = { if (!leaving) adPlayer?.let { ContentFrame(player = it, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Fit) } },
        )
        return
    }

    // кадр при перемотке (§14.1 п.8): состояние передаётся как есть, читают его только оверлеи перемотки
    val preview = vm.preview.collectAsStateWithLifecycle()
    PlayerContent(
        ui = ui,
        tick = tick,
        actions = actions,
        onBack = leaveBack,
        onOpenRelease = leaveToRelease,
        onPlayRelease = leaveToPlay,
        preview = preview,
        video = { scale ->
            if (!leaving) player?.let { ContentFrame(player = it, modifier = Modifier.fillMaxSize(), contentScale = scale) }
        },
    )
}

private class VmAdActions(private val vm: PlayerViewModel) : AdActions {
    override fun skip() = vm.adSkip()
    override fun dismiss() = vm.adDismiss()
    override fun pause() = vm.adPause()
    override fun resume() = vm.adResume()
    override fun togglePause() = vm.adTogglePause()
}

/**
 * Экран плеера без ExoPlayer: видео передаётся в [video]. Управление с пульта по PLAN §2.2.
 * [initialControls] и [initialPanel] — для скриншот-тестов.
 */
@Composable
fun PlayerContent(
    ui: PlayerUi,
    tick: State<Tick>,
    actions: PlayerActions,
    onBack: () -> Unit,
    onOpenRelease: (String) -> Unit,
    onPlayRelease: (String) -> Unit = {},
    video: @Composable (ContentScale) -> Unit = {},
    initialControls: Boolean = false,
    initialPanel: PlayerPanel? = null,
    initialSaver: Boolean = false,
    preview: State<ImageBitmap?> = NoPreview,
) {
    var controls by remember { mutableStateOf(initialControls) }
    var shownByBack by remember { mutableStateOf(false) }
    // меню только что скрыли кнопкой Назад: следующее Назад сразу выходит, а не показывает меню снова
    var hiddenByBackAt by remember { mutableLongStateOf(0L) }
    var seekMini by remember { mutableStateOf(false) }
    var panel by remember { mutableStateOf(initialPanel) }
    var saver by remember { mutableStateOf(initialSaver) }
    var lastInput by remember { mutableLongStateOf(0L) }
    var pendingFocus by remember { mutableStateOf<FocusRequester?>(null) }

    val f = remember { PlayerFocus() }
    val isPlaying by remember { derivedStateOf { tick.value.isPlaying } }
    val buffering by remember { derivedStateOf { tick.value.buffering } }
    val segment by remember { derivedStateOf { tick.value.segment } }
    val nextCard by remember { derivedStateOf { tick.value.nextCard } }
    val nextReady by remember { derivedStateOf { tick.value.nextReady } }
    val hasTarget by remember { derivedStateOf { tick.value.targetMs != null } }
    val atEnd by remember { derivedStateOf { tick.value.durationMs > 0 && tick.value.positionMs >= tick.value.durationMs - 500 } }

    val blocking = ui.problem != null || ui.finished || ui.loading
    val dialog = ui.resumeAsk != null
    val showNext = nextCard && !blocking && !dialog && panel == null && ui.next != null
    // пока видна карточка «Следующая серия», «Пропустить эндинг» не показываем: она лежала под
    // карточкой и забирала фокус по → с «Смотреть»; дальше эндинга и так только следующая серия
    val skipAllowed = segment != null && !blocking && !dialog && panel == null && !showNext
    // «вручную»: кнопка не висит весь опенинг — через 8 с просмотра уходит сама (просьба с приставки:
    // мешает тем, кто хочет его посмотреть). Меню плеера показывает её снова, пока идёт отрезок
    val skipLeft = remember(segment) { Animatable(1f) }
    var skipGone by remember(segment) { mutableStateOf(false) }
    val skipMode = if (segment == PlaybackRules.Segment.Opening) ui.settings.skipOpening else ui.settings.skipEnding
    val showSkip = skipAllowed && (controls || !skipGone)
    val skipTicks = showSkip && !skipGone && skipMode == SkipMode.Manual && isPlaying && !controls && !seekMini && !saver
    LaunchedEffect(skipLeft, skipTicks) {
        if (!skipTicks) return@LaunchedEffect
        // отсчёт — в реальном времени при любом режиме «Анимации» (§3.5 п.10); с меню и на паузе стоит
        withContext(RealTimeMotion) { skipLeft.animateTo(0f, tween((SKIP_VISIBLE_MS * skipLeft.value).toInt(), easing = LinearEasing)) }
        skipGone = true
    }

    val cardFocus = remember { booleanArrayOf(false) }
    val skipFocus = remember { booleanArrayOf(false) }
    // OK при скрытом интерфейсе срабатывает на нажатие, а кнопка Play в фокусе — на отпускание той
    // же клавиши: без этого флага пауза тут же снималась (значок мигал). Отпускание проглатываем
    var swallowOkUp by remember { mutableStateOf(false) }
    fun focusIdle() = if (skipAllowed && !skipGone) f.skip else if (showNext) f.next else f.root

    fun showControls(focus: FocusRequester? = f.play) {
        // меню открыли, не дождавшись перехода: переходим сразу — иначе полоса меню сбросила бы перемотку
        if (seekMini && hasTarget) actions.commitSeek()
        controls = true
        shownByBack = false
        seekMini = false
        lastInput = System.nanoTime()
        if (focus != null) pendingFocus = focus
    }

    fun hideControls() {
        controls = false
        shownByBack = false
        panel = null
        actions.cancelScrub()
        // фокус уже на кнопке карточки «Далее» («Отмена»): не перекидываем его на «Смотреть сейчас»
        if (!(showNext && cardFocus[0])) pendingFocus = focusIdle()
    }

    fun openPanel(p: PlayerPanel) {
        controls = true
        panel = p
    }

    fun closePanel() {
        val back = when (panel) {
            PlayerPanel.Episodes -> f.episodes
            PlayerPanel.Quality -> f.quality
            PlayerPanel.Speed -> f.speed
            PlayerPanel.Frame -> f.frame
            null -> f.play
        }
        panel = null
        if (controls) pendingFocus = back
    }

    // OK зажат (между нажатием и отпусканием). Кнопки tv-material3 срабатывают на отпускание: если
    // за это время фокус сами перенесли на другую кнопку, отпускание нажимало её. После перемотки
    // на полосе OK в эндинге так сам нажимался «Смотреть сейчас» на появившейся карточке
    val okHeld = remember { booleanArrayOf(false) }

    // фокус ставим после того, как нужный элемент появился в композиции
    LaunchedEffect(pendingFocus) {
        val target = pendingFocus ?: return@LaunchedEffect
        withFrameNanos { }
        if (okHeld[0]) swallowOkUp = true
        // requestFocus сообщает о неудаче и false, а не только исключением: тогда ждём ещё кадр
        // (кнопка могла ещё не принять фокус) и лишь потом уходим на корневой приёмник
        var ok = runCatching { target.requestFocus() }.getOrDefault(false)
        if (!ok) {
            withFrameNanos { }
            ok = runCatching { target.requestFocus() }.getOrDefault(false)
        }
        if (!ok) runCatching { f.root.requestFocus() }
        // за этот кадр могли попросить другой фокус (карточка «Далее» появилась сразу после ↑):
        // не стираем новый запрос, иначе он терялся
        if (pendingFocus === target) pendingFocus = null
    }

    // интерфейс скрывается через 4 с бездействия во время воспроизведения (§2.2)
    LaunchedEffect(controls, lastInput, isPlaying, panel, hasTarget) {
        if (controls && isPlaying && panel == null && !hasTarget) {
            delay(4_000)
            hideControls()
        }
    }
    // откуда начали мотать: белый путь на полосе (§5.1). Со скрытым меню шаги применяются через 1,5 с,
    // а место помним, пока полоса на экране, — чтобы успеть вернуться
    val seekFrom = remember(ui.episode?.id) { mutableStateOf<Long?>(null) }
    LaunchedEffect(seekFrom, hasTarget, seekMini) {
        if (hasTarget) { if (seekFrom.value == null) seekFrom.value = tick.value.positionMs } else if (!seekMini) seekFrom.value = null
    }
    LaunchedEffect(seekMini, lastInput, hasTarget) {
        if (seekMini && !hasTarget) {
            delay(1_500)
            seekMini = false
        }
    }

    // кнопка «Пропустить» и карточка «Далее» сами получают фокус (§2.2)
    LaunchedEffect(showSkip) {
        if (showSkip && !controls) pendingFocus = f.skip
        if (!showSkip && !controls && !showNext) pendingFocus = f.root
    }
    LaunchedEffect(showNext) {
        if (showNext) pendingFocus = f.next
        else if (!controls && panel == null) pendingFocus = focusIdle()
    }
    // карточка «Следующая серия» или «Пропустить» исчезла («Отмена», следующая серия, конец
    // отрезка), а фокус был на её кнопке: он терялся, и видимое управление не отвечало на пульт
    // и не скрывалось. Возвращаем фокус на «Пауза» (управление видно) или туда, где он ждёт кнопок
    val focusInside = remember { booleanArrayOf(false) }
    // фокус на невидимом приёмнике кнопок, хотя управление видно: на приставке так бывало, когда
    // кнопка с фокусом исчезала и система сама отдавала фокус первому элементу экрана (#17)
    val rootFocused = remember { booleanArrayOf(false) }
    LaunchedEffect(showNext, showSkip) {
        // кнопка ушла вместе с фокусом: флаг её onFocusChanged остался «в фокусе»
        val lost = (!showNext && cardFocus[0]) || (!showSkip && skipFocus[0])
        if (!showNext) cardFocus[0] = false
        if (!showSkip) skipFocus[0] = false
        withFrameNanos { }
        withFrameNanos { }
        val stray = !focusInside[0] || (controls && rootFocused[0])
        if ((lost || stray) && !blocking && !dialog && panel == null) pendingFocus = if (controls) f.play else focusIdle()
    }
    // запасной путь: управление видно, а фокуса в плеере нет (кнопка с фокусом исчезла при смене
    // серии) — пульт не работал, пока управление само не скроется
    LaunchedEffect(controls, blocking, dialog, panel) {
        if (!controls || blocking || dialog || panel != null) return@LaunchedEffect
        while (true) {
            delay(400)
            if ((!focusInside[0] || rootFocused[0]) && pendingFocus == null) pendingFocus = f.play
        }
    }
    // и при каждой новой ошибке: экран загрузки между ними тоже «блокирующий», и без этого ключа
    // вернувшаяся ошибка оставалась без фокуса
    LaunchedEffect(dialog, blocking, ui.problem) {
        // панель закрываем вместе с меню: сеть пропала при открытом списке серий — после «Повторить» он
        // оставался открытым под низом, а фокуса не было нигде
        if (dialog || blocking) panel = null
        if (dialog) {
            controls = false
            pendingFocus = f.resume
        } else if (blocking) {
            controls = false
            pendingFocus = f.blocking
        } else if (!controls && panel == null) {
            pendingFocus = focusIdle()
        }
    }

    // заставка на паузе через 5 мин; через 30 мин отдаём экран системной заставке (§5.2)
    val paused = !isPlaying && !buffering && !blocking && !dialog
    var keepOn by remember { mutableStateOf(true) }
    LaunchedEffect(paused, dialog, ui.settings.pauseScreensaver) {
        if (dialog) {
            // открыли серию и уснули, не ответив «Продолжить с …»: вопрос горел на экране всю ночь
            saver = false
            keepOn = true
            delay(SCREEN_OFF_MS)
            keepOn = false
        } else if (paused) {
            if (ui.settings.pauseScreensaver) {
                delay(5 * 60_000L)
                saver = true
                delay(SCREEN_OFF_MS - 5 * 60_000L)
            } else {
                delay(SCREEN_OFF_MS)
            }
            keepOn = false
        } else {
            saver = false
            keepOn = true
        }
    }
    val view = LocalView.current
    DisposableEffect(keepOn, blocking) {
        view.keepScreenOn = keepOn && !blocking
        onDispose { view.keepScreenOn = false }
    }

    val latestOnBack by rememberUpdatedState(onBack)
    BackHandler {
        when {
            saver -> { saver = false; showControls() }
            blocking || dialog -> latestOnBack()
            panel != null -> closePanel()
            // ждёт перехода: «Назад» отменяет перемотку, даже если тем временем появилась карточка «Далее»
            seekMini && hasTarget -> actions.cancelScrub()
            showNext && !controls -> actions.dismissNext()
            hasTarget -> actions.cancelScrub()
            controls && shownByBack -> latestOnBack()
            controls -> { hideControls(); hiddenByBackAt = System.nanoTime() }
            // на паузе выйти случайно нельзя: картинка стоит, интерфейс только что скрыли сами —
            // второе Назад выходит сразу, без повторного показа интерфейса. Так же, если меню
            // только что (≤ 5 с, без других кнопок) скрыли этим же Назад во время просмотра
            !isPlaying -> latestOnBack()
            hiddenByBackAt != 0L && System.nanoTime() - hiddenByBackAt < BACK_EXIT_WINDOW_NS -> latestOnBack()
            else -> { showControls(); shownByBack = true }
        }
    }


    /** Кнопки при скрытом интерфейсе (§2.2). */
    fun hiddenKey(e: KeyEvent, allowOk: Boolean): Boolean {
        if (e.type != KeyEventType.KeyDown) return false
        val repeats = e.nativeKeyEvent.repeatCount
        return when (e.key) {
            Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> {
                if (!allowOk) return false
                if (repeats == 0) {
                    if (isPlaying) actions.pause()
                    showControls()
                }
                swallowOkUp = true
                true
            }
            Key.DirectionLeft, Key.DirectionRight -> {
                val step = PlaybackRules.seekStepSec(repeats, ui.settings.seekStepSec)
                actions.seekBy(if (e.key == Key.DirectionLeft) -step else step)
                seekMini = true
                lastInput = System.nanoTime()
                true
            }
            Key.DirectionUp -> { showControls(); true }
            // ↓ — интерфейс с фокусом на «Пауза», как ↑: так просили на приставке (раньше был на
            // «Эпизоды»). До «Эпизоды» — ← от кнопок по центру
            Key.DirectionDown -> { showControls(); true }
            else -> false
        }
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
            .onFocusChanged { focusInside[0] = it.hasFocus }
            .onPreviewKeyEvent { e ->
                if (e.key in OkKeys) {
                    okHeld[0] = e.type == KeyEventType.KeyDown
                    // новое нажатие: флаг от прошлого (отпускание до плеера так и не дошло) не должен
                    // съесть это — иначе кнопка в фокусе не нажималась бы с первого раза
                    if (e.type == KeyEventType.KeyDown && e.nativeKeyEvent.repeatCount == 0) swallowOkUp = false
                }
                lastInput = System.nanoTime()
                if (e.key != Key.Back) hiddenByBackAt = 0L
                if (saver) {
                    // любая кнопка возвращает интерфейс; Back обработает BackHandler
                    if (e.key != Key.Back && e.type == KeyEventType.KeyDown) {
                        saver = false
                        showControls()
                    }
                    return@onPreviewKeyEvent e.key != Key.Back
                }
                if (swallowOkUp && e.type == KeyEventType.KeyUp && e.key in OkKeys) {
                    swallowOkUp = false
                    return@onPreviewKeyEvent true
                }
                if (e.type != KeyEventType.KeyDown || blocking) return@onPreviewKeyEvent false
                // OK после перемотки на одной полосе (интерфейс скрыт) только подтверждает место:
                // раньше он ставил паузу и открывал управление, а в зоне эндинга нажимал «Смотреть»
                // на карточке следующей серии, которая успела забрать фокус
                if (seekMini && !controls && !dialog && e.key in OkKeys) {
                    if (hasTarget) actions.commitSeek()
                    seekMini = false
                    swallowOkUp = true
                    return@onPreviewKeyEvent true
                }
                // кнопку придержали: перемотка идёт дальше, а ⏯ и ⏭ срабатывают один раз — раньше повторы
                // мигали паузой и проскакивали несколько серий
                val media = e.key == Key.MediaPlayPause || e.key == Key.MediaNext || e.key == Key.MediaPrevious
                if (media && e.nativeKeyEvent.repeatCount > 0) return@onPreviewKeyEvent true
                // «Продолжить с …» ждёт ответа: перематывать под вопросом нечего
                if (dialog && (e.key == Key.MediaFastForward || e.key == Key.MediaRewind)) return@onPreviewKeyEvent true
                when (e.key) {
                    Key.MediaPlayPause -> { actions.togglePlay(); true }
                    Key.MediaPlay -> { actions.play(); true }
                    Key.MediaPause -> { actions.pause(); showControls(); true }
                    Key.MediaFastForward -> { actions.seekBy(PlaybackRules.seekStepSec(e.nativeKeyEvent.repeatCount, ui.settings.seekStepSec)); seekMini = !controls; true }
                    Key.MediaRewind -> { actions.seekBy(-PlaybackRules.seekStepSec(e.nativeKeyEvent.repeatCount, ui.settings.seekStepSec)); seekMini = !controls; true }
                    Key.MediaNext -> { actions.playNext(); true }
                    Key.MediaPrevious -> { actions.playPrevious(); true }
                    else -> false
                }
            },
    ) {
        Box(Modifier.fillMaxSize()) {
            video(
                when (ui.frame) {
                    FrameMode.Fit -> ContentScale.Fit
                    FrameMode.Fill -> ContentScale.Crop
                    FrameMode.Stretch -> ContentScale.FillBounds
                },
            )
        }

        // ловит кнопки, пока интерфейс скрыт
        Box(
            Modifier
                .fillMaxSize()
                .focusRequester(f.root)
                .onFocusChanged { rootFocused[0] = it.isFocused }
                .onKeyEvent { e ->
                    when {
                        !controls && !blocking && !dialog -> hiddenKey(e, allowOk = true)
                        // управление видно, а кнопка пришла сюда: фокус потерялся — ставим его на
                        // «Пауза», нажатие не пропадает впустую и меню снова отвечает (#17)
                        controls && panel == null && !blocking && !dialog && e.type == KeyEventType.KeyDown -> {
                            if (e.key in OkKeys) swallowOkUp = true
                            pendingFocus = f.play
                            true
                        }
                        else -> false
                    }
                }
                .testTag(PLAYER_ROOT_TAG)
                .focusable(),
        )

        if (buffering && !blocking && !saver) BufferingRing(Modifier.align(Alignment.Center))

        // под боковой панелью интерфейс прячем (макет 11), но не убираем: фокус вернётся на его кнопку
        // значения анимаций читаем только в graphicsLayer и лямбдах: в композиции они
        // пересобирали бы весь экран плеера каждый кадр появления и скрытия
        // заставка паузы лежит поверх приглушённого кадра: меню, «Пропустить» и карточку под ней
        // гасим — иначе название, время и полоса были видны дважды
        val saverAlpha = animateFloatAsState(if (saver) 1f else 0f, tween(1_000), label = "saver")
        val saverLeft by remember { derivedStateOf { saverAlpha.value > 0f } }
        val controlsAlpha = animateFloatAsState(if (controls && !blocking && !dialog && panel == null && !saver) 1f else 0f, tween(200), label = "controls")
        // кадр перемотки над полосой закрывал «Пропустить эндинг» (кнопка справа, кадр у конца
        // полосы): пока кадр виден, кнопку прячем, фокус остаётся на ней же
        val thumbShown by remember { derivedStateOf { preview.value != null && tick.value.targetMs != null } }
        val skipAlpha = animateFloatAsState(if (thumbShown) 0f else 1f, tween(150), label = "skipThumb")
        val controlsLeft by remember { derivedStateOf { controlsAlpha.value > 0f } }
        if (controls || controlsLeft) {
            ControlsOverlay(
                ui = ui,
                tick = tick,
                focus = f,
                active = controls && panel == null,
                actions = actions,
                skipVisible = showSkip,
                onPanel = { openPanel(it) },
                onInput = { lastInput = System.nanoTime() },
                modifier = Modifier.fillMaxSize().graphicsLayer { alpha = controlsAlpha.value },
                preview = preview,
                seekFrom = seekFrom,
            )
        } else if (seekMini && !blocking) {
            SeekOnlyOverlay(ui, tick, Modifier.fillMaxSize(), preview, seekFrom)
        }

        // отсчёт кончился: кнопка живёт вместе с меню — появляется и гаснет с ним
        if (showSkip || (skipAllowed && controlsLeft)) {
            SkipButton(
                segment = segment!!,
                mode = skipMode,
                lifted = controls,
                raised = seekMini,
                focus = f,
                onSkip = actions::skip,
                onHiddenKey = { e -> if (!controls) hiddenKey(e, allowOk = false) else false },
                modifier = Modifier.align(Alignment.BottomEnd)
                    .graphicsLayer {
                        // последние доли отсчёта кнопка гаснет, а не пропадает рывком
                        val own = if (skipGone) controlsAlpha.value else if (controls) 1f else (skipLeft.value / SKIP_FADE_PART).coerceAtMost(1f)
                        alpha = own * skipAlpha.value * (1f - saverAlpha.value)
                    }
                    .onFocusChanged { skipFocus[0] = it.hasFocus },
                // полоска доходит до края к тому мигу, когда кнопка начинает гаснуть; в меню после отсчёта её нет
                passed = if (skipMode == SkipMode.Manual && !skipGone) ({ (1f - skipLeft.value) / (1f - SKIP_FADE_PART) }) else null,
                active = showSkip,
            )
        }

        if (showNext) {
            val next = ui.next!!
            NextEpisodeCard(
                release = ui.release,
                next = next,
                countdown = ui.settings.autoNext,
                running = isPlaying || atEnd,
                lifted = controls,
                focus = f,
                onPlay = { actions.playFromCard(next.id) },
                onCancel = actions::dismissNext,
                modifier = Modifier.align(Alignment.BottomEnd)
                    .graphicsLayer { alpha = 1f - saverAlpha.value }
                    .onFocusChanged { cardFocus[0] = it.hasFocus },
                total = ui.settings.nextCountdownSec,
                ready = nextReady,
                speed = ui.speed,
                videoLeftMs = { tick.value.run { if (isPlaying && durationMs > 0) ((durationMs - positionMs) / ui.speed).toLong() else Long.MAX_VALUE } },
            )
        }

        ui.resumeAsk?.let { pos ->
            ResumeDialog(ui, pos, f, actions::answerResume, Modifier.align(Alignment.CenterStart))
        }

        val panelShown by animateFloatAsState(if (panel != null) 1f else 0f, tween(300), label = "panel")
        val panelLeft by remember { derivedStateOf { panelShown > 0f } }
        var lastPanel by remember { mutableStateOf(panel) }
        if (panel != null) lastPanel = panel
        if (panel != null || panelLeft) {
            when (val p = panel ?: lastPanel) {
                PlayerPanel.Episodes -> EpisodesPanel(
                    ui = ui,
                    active = panel != null,
                    shown = { panelShown },
                    onPick = { ep -> panel = null; controls = false; actions.playEpisode(ep); pendingFocus = f.root },
                    onOpenRelease = { ui.release?.alias?.let(onOpenRelease) },
                    modifier = Modifier.align(Alignment.CenterEnd),
                )
                PlayerPanel.Quality, PlayerPanel.Speed, PlayerPanel.Frame -> ChoicePanel(
                    kind = p,
                    ui = ui,
                    active = panel != null,
                    shown = { panelShown },
                    onPick = { choice ->
                        when (choice) {
                            is Choice.Q -> actions.setQuality(choice.q)
                            is Choice.S -> actions.setSpeed(choice.v)
                            is Choice.F -> actions.setFrame(choice.f)
                        }
                        closePanel()
                    },
                    modifier = Modifier.align(Alignment.CenterEnd),
                )
                null -> Unit
            }
        }

        when {
            // без сети ошибка приходила за доли секунды и появлялась одним кадром поверх чёрного
            // экрана — выглядело как мигание (жалоба с приставки). Теперь кольцо — только если
            // загрузка дольше 0,4 с, а экран ошибки проявляется плавно
            ui.loading -> DelayedRing(Modifier.align(Alignment.Center))
            ui.problem != null -> FadeIn { ProblemScreen(ui, ui.problem, f, actions, onBack) }
            // досмотрено, видео больше нет: сезонное оформление, как на обычных экранах (§16)
            ui.finished -> CompositionLocalProvider(LocalCardDecor provides LocalSeason.current?.cards) {
                SeasonStage(SeasonLook(), Modifier.fillMaxSize()) { FinishedScreen(ui, f, actions, onBack, onOpenRelease, onPlayRelease) }
            }
        }

        ui.toast?.let { text ->
            PlayerToast(text, Modifier.align(Alignment.TopCenter))
            LaunchedEffect(text) {
                delay(4_000)
                actions.clearToast()
            }
        }

        if (saverLeft) {
            PauseScreensaver(ui, tick, Modifier.fillMaxSize().graphicsLayer { alpha = saverAlpha.value })
        }
    }
}

/** Сколько «Пропустить опенинг / эндинг» видно без меню (§2.2). */
internal const val SKIP_VISIBLE_MS = 8_000

/** Последние 5 % отсчёта (0,4 с) кнопка гаснет. */
private const val SKIP_FADE_PART = 0.05f

/** Все FocusRequester плеера в одном месте. */
class PlayerFocus {
    val root = FocusRequester()
    val play = FocusRequester()
    val seek = FocusRequester()
    val skip = FocusRequester()
    val next = FocusRequester()
    val resume = FocusRequester()
    val blocking = FocusRequester()
    val episodes = FocusRequester()
    val quality = FocusRequester()
    val speed = FocusRequester()
    val frame = FocusRequester()
}

/** Подпись под заголовком: «Эпизод 5 · Ункария клювовидная». */
@Composable
fun episodeLine(ep: EpisodeDto?): String {
    val res = LocalResources.current
    return ep?.let { PlayerViewModel.episodeTitle(res, it) }.orEmpty()
}

private val OkKeys = setOf(Key.DirectionCenter, Key.Enter, Key.NumPadEnter)

/** Сколько после «Назад, меню скрыто» следующее Назад выходит из плеера сразу. */
private const val BACK_EXIT_WINDOW_NS = 5_000_000_000L

/** Невидимый приёмник кнопок плеера (для тестов). */
const val PLAYER_ROOT_TAG = "player-root"

/** Кольцо загрузки, но только если ждать приходится дольше [delayMs]: быстрый ответ — без мелькания. */
@Composable
private fun DelayedRing(modifier: Modifier = Modifier, delayMs: Long = 400) {
    var show by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        delay(delayMs)
        show = true
    }
    if (show) BufferingRing(modifier)
}

/** Плавное появление экрана поверх плеера. */
@Composable
private fun FadeIn(content: @Composable () -> Unit) {
    val alpha = remember { androidx.compose.animation.core.Animatable(0f) }
    LaunchedEffect(Unit) { alpha.animateTo(1f, tween(220)) }
    Box(Modifier.fillMaxSize().graphicsLayer { this.alpha = alpha.value }) { content() }
}
