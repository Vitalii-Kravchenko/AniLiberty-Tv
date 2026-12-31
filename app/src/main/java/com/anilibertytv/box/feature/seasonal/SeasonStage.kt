package com.anilibertytv.box.feature.seasonal

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.os.Build
import android.util.LruCache
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.withInfiniteAnimationFrameNanos
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsPropertyKey
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntSize
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.anilibertytv.box.core.designsystem.AppDimens
import com.anilibertytv.box.core.datastore.SeasonChoice
import com.anilibertytv.box.core.designsystem.AnimationMode
import com.anilibertytv.box.core.designsystem.CardDecor
import com.anilibertytv.box.core.designsystem.CardDecorHost
import com.anilibertytv.box.core.designsystem.GridDimens
import com.anilibertytv.box.core.designsystem.LocalAnimationMode
import com.anilibertytv.box.core.designsystem.LocalQuietZones
import com.anilibertytv.box.core.designsystem.QuietZones
import com.anilibertytv.box.core.util.BoxClock
import com.anilibertytv.box.core.util.DeviceProfile
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.util.concurrent.Executors
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/** Что показывать на экране: у разных экранов отличается только это. */
@Immutable
data class SeasonLook(
    /** Высота полосы внизу; у заставки запуска — целая сценка. */
    val low: Float = LOW,
    /** Украшение вдоль верхнего края. */
    val top: Boolean = true,
    /** Украшение на значке профиля: он есть только в боковом меню. */
    val hat: Boolean = false,
    /** Настройки и профиль — много мелкого текста: летящее едва заметно. */
    val calm: Boolean = false,
    /** Текст, нарисованный на холсте: где он, от середины экрана, в единицах макета. */
    val text: List<Rect> = emptyList(),
) {
    companion object {
        const val TAKES = 4

        val Splash = SeasonLook(low = SPLASH_LOW, top = false, text = listOf(Rect(-480f, -252f, 480f, 8f), Rect(-220f, 46f, 220f, 106f)))
        val Saver = SeasonLook(low = SAVER_LOW, top = false)
    }
}

/**
 * Сезонное оформление приложения (§16): что сейчас на дворе и готовые картинки. Одно на окно.
 *
 * [frozenAt] — только для снимков в тестах: летящее стоит на этой секунде, картинки готовятся сразу.
 */
@Stable
class SeasonHost(weak: Boolean = false, internal val frozenAt: Double? = null) {
    /** null — украшений нет. Меняется сразу, без перезапуска. */
    var season: Season? by mutableStateOf(null)

    /** Время года по календарю, что бы ни было выбрано; null — часы врут. Для подписей в настройках. */
    var calendar: Season? by mutableStateOf(null)

    /** Для карточек ([com.anilibertytv.box.core.designsystem.LocalCardDecor]). */
    val cards = CardDecorHost().apply { decor = SeasonCards(this@SeasonHost) }

    /** День года: завтра фигурки другие. */
    internal var today = 0

    /** И при каждом запуске тоже. */
    private val launch = if (frozenAt == null) (0 until SeasonLook.TAKES).random() else 0

    /**
     * Который из [SeasonLook.TAKES] видов: ветка, холмы и фигурки. Один на все экраны: вкладки меняются под оформлением,
     * а оно стоит на месте. В 1.0.0 вид был у каждой вкладки свой — при каждом переходе всё мигало.
     */
    internal val take: Int get() = (today + launch) % SeasonLook.TAKES

    private val scope = CoroutineScope(SupervisorJob() + worker)

    internal data class Key(val season: Season, val size: IntSize, val unit: Float, val low: Float, val top: Boolean, val take: Int)

    private val kept = LinkedHashMap<Key, SeasonImages>()
    private val variety = if (weak) EDGES / 2 else EDGES

    internal fun cached(k: Key): SeasonImages? = synchronized(kept) { kept[k] }

    /** Не хватило памяти — экран останется без украшений, приложение от этого падать не должно. */
    internal fun make(k: Key): SeasonImages? = cached(k) ?: try {
        SeasonImages(k.season, k.size.width / k.unit, k.size.height / k.unit, k.unit, k.low, k.top, k.take).also { made ->
            // сценка заставки запуска большая и больше не понадобится
            if (!scene(k.low)) synchronized(kept) {
                kept.keys.removeAll { it.season != k.season || it.size != k.size }
                kept[k] = made
                // экраны приложения и заставка телевизора
                while (kept.size > KEEP) kept.remove(kept.keys.first())
            }
        }
    } catch (_: OutOfMemoryError) {
        null
    }

    private val paces = HashMap<Pair<AnimationMode, Int>, SeasonPace>()

    /** Один на все экраны: приставка, которая не успевает на главной, не успеет и в каталоге. */
    internal fun pace(mode: AnimationMode, hz: Float): SeasonPace = paces.getOrPut(mode to hz.roundToInt()) {
        SeasonPace(period = (1e9 / hz.coerceIn(24f, 240f)).toLong(), least = if (mode == AnimationMode.Full) 0L else HALF_NS)
    }

    /**
     * Приложение запустилось: заставка ушла, главная на экране. До этого ничего не летит и не качается — на старте
     * процессор нужен загрузке, — а рисунки (ветки, сугробы, приветствие) уже на местах.
     */
    var launched: Boolean by mutableStateOf(true)

    /**
     * Слабая приставка и «Анимации: Авто»: рисунки есть, но ничего не движется. Каждый шаг снега — перерисовка всего
     * экрана; на Android TV 9 с 1 ГБ на неё уходило всё время, и пульт отвечал в несколько раз медленнее. Выбрали
     * «Полные» или «Упрощённые» сами — летит.
     */
    var still: Boolean by mutableStateOf(false)

    private var started = false

    /** Первый кадр приложения — раньше любых рисунков: на старте процессор нужен ему. */
    internal suspend fun afterStart() {
        if (started) return
        repeat(2) { withFrameNanos { } }
        delay(AFTER_START_MS)
        started = true
    }

    internal suspend fun load(k: Key): SeasonImages? = cached(k) ?: withContext(worker) { make(k) }

    private data class EdgeKey(val season: Season, val width: Int, val variant: Int)

    internal class Edge(val bytes: Int) { @Volatile var bitmap: Bitmap? = null }

    /**
     * Сколько кромок уже готово. Отдельное состояние на всех, а не у каждой кромки: состояние, созданное прямо
     * при рисовании, Compose до следующего своего «среза» считает новым и об изменении никому не говорит, —
     * карточка так и оставалась без снега, пока её не перерисует что-нибудь другое.
     */
    private var ready by mutableIntStateOf(0)

    /** Картинка кромки; ещё не готова — null, и карточка перерисуется, когда будет. */
    internal fun picture(e: Edge): Bitmap? = e.bitmap ?: run { ready; e.bitmap }

    private val edges = object : LruCache<EdgeKey, Edge>(if (weak) 3 shl 20 else 8 shl 20) {
        override fun sizeOf(key: EdgeKey, value: Edge) = value.bytes
    }

    /** Кромка карточки шириной [width] пикселей; ещё не готова — рисуется в фоне и появится сама. */
    internal fun edge(season: Season, unit: Float, width: Int, seed: Int): Edge {
        val key = EdgeKey(season, width, variant(seed))
        edges[key]?.let { return it }
        val e = Edge(((width + 2 * EDGE_SIDE * unit) * (EDGE_UP + EDGE_DOWN) * unit * 4).toInt())
        edges.put(key, e)
        fun make() = try { cardEdge(season, unit, width / unit, key.variant) } catch (_: OutOfMemoryError) { null }
        if (frozenAt != null) e.bitmap = make() else scope.launch { e.bitmap = make(); Snapshot.withMutableSnapshot { ready++ } }
        return e
    }

    private val variants = LruCache<Int, Int>(4_000)
    private var given = 0

    /**
     * Карточка получает кромку, когда её впервые рисуют, и сохраняет её. Соседей рисуют подряд — кромки у них
     * разные и отвернуты в разные стороны; сдвиг на две каждый круг не даёт повториться столбцам сетки.
     */
    private fun variant(seed: Int): Int = variants[seed] ?: EDGE_ORDER[(given + given / variety * 2) % variety].also { variants.put(seed, it); given++ }

    private companion object {
        const val KEEP = 2
        /** Рисунки готовит один поток с низким приоритетом: заставке и прокрутке он не мешает. */
        val worker by lazy { Executors.newSingleThreadExecutor { r -> Thread(r, "season").apply { isDaemon = true; priority = Thread.MIN_PRIORITY + 1 } }.asCoroutineDispatcher() }
    }
}

/** null — сезонного оформления здесь нет (тесты, окна). */
val LocalSeason = staticCompositionLocalOf<SeasonHost?> { null }

/**
 * Место под украшением сверху для страниц, которые прокручиваются целиком (аниме, список эпизодов, франшиза):
 * список начинается под ним, и прокрученное скрывается за ним, а не выглядывает между ветками. В покое всё там же, где
 * без оформления: на столько же меньше отступ внутри списка.
 */
@Composable
fun garlandRoom(): Dp = if (LocalSeason.current?.season != null) AppDimens.SafeV else 0.dp

/**
 * Запас над верхним рядом сетки карточек. С оформлением он больше: на карточке стоит фигурка, и у ряда, который
 * стоит вплотную к верхнему краю сетки, её срезало — в фокусе особенно (жалоба с приставки, 1.0.1-beta). Больше
 * промежутка между рядами быть не может: над рядом показались бы подписи предыдущего.
 */
@Composable
fun cardRoom(): Dp = if (LocalSeason.current?.season != null) GridDimens.RowGap else GridDimens.FocusRoom

/**
 * Сам запас берётся не сдвигом карточек, а за счёт пустого места над сеткой: её край поднимается, карточки остаются там
 * же. Отступ внутри сетки сверху на столько же больше ([cardRaise]).
 */
fun Modifier.raised(by: Dp): Modifier = if (by == 0.dp) this else layout { measurable, c ->
    val e = by.roundToPx()
    val p = measurable.measure(c.copy(minHeight = if (c.hasFixedHeight) c.maxHeight + e else c.minHeight, maxHeight = if (c.hasBoundedHeight) c.maxHeight + e else c.maxHeight))
    layout(p.width, (p.height - e).coerceAtLeast(0)) { p.place(0, -e) }
}

/** На сколько поднят край сетки: [cardRoom] без обычного запаса. */
@Composable
fun cardRaise(): Dp = cardRoom() - GridDimens.FocusRoom

private class SeasonCards(private val host: SeasonHost) : CardDecor {
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG)

    override fun DrawScope.draw(seed: Int) {
        val season = host.season ?: return
        val unit = density / 2
        if (size.width < MIN_CARD * unit) return
        val b = host.picture(host.edge(season, unit, size.width.roundToInt(), seed)) ?: return
        drawIntoCanvas { it.nativeCanvas.drawBitmap(b, -EDGE_SIDE * unit, -EDGE_UP * unit, paint) }
    }

    private companion object { const val MIN_CARD = 120f }
}

/**
 * Настройки и дата → что показываем. Дата меняется и в работающем приложении: в полночь и пока оно в фоне.
 * [animations] — «Анимации», выбранные зрителем (null — «Авто»); [launched] = false — летящее ждёт [SeasonHost.launched].
 */
@Composable
fun rememberSeasonHost(on: Boolean, choice: SeasonChoice, animations: AnimationMode?, launched: Boolean = true): SeasonHost {
    val context = LocalContext.current
    val weak = remember { DeviceProfile.of(context).weak }
    val host = remember { SeasonHost(weak).also { it.launched = launched } }
    host.still = weak && animations == null
    val clock = remember { BoxClock(context) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val date by produceState(today(clock), clock, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                value = today(clock)
                val now = LocalDateTime.now()
                // не дольше часа: часы приставки могли и перевести
                delay(Duration.between(now, now.toLocalDate().plusDays(1).atStartOfDay()).toMillis().coerceIn(1_000L, 3_600_000L))
            }
        }
    }
    host.season = Season.shown(on, choice, date)
    host.calendar = date?.let(Season::on)
    host.today = date?.dayOfYear ?: 0
    return host
}

/** null — часы явно отстали: приставка без интернета после пропажи питания. */
private fun today(clock: BoxClock): LocalDate? = if (clock.behind(System.currentTimeMillis())) null else LocalDate.now()

/** По этой отметке ищем в дереве доступности свою страницу: под заставкой телевизора лежит чужая. */
private val SeasonPage = SemanticsPropertyKey<Any>("SeasonPage", mergePolicy = { parent, _ -> parent })

/**
 * Экран и сезонное оформление поверх него: летящее, полоса внизу, украшение сверху и на значке профиля.
 * Фокус и нажатия оформление не трогает. [look] = null — здесь украшений нет (плеер).
 *
 * [covered] — экран закрыт заставкой: ничего не движется. [railOpen] — насколько раскрыто боковое меню:
 * над ним летящего нет. [alpha] — общая прозрачность.
 */
@Composable
fun SeasonStage(
    look: SeasonLook?,
    modifier: Modifier = Modifier,
    covered: Boolean = false,
    railOpen: () -> Float = { 0f },
    alpha: () -> Float = { 1f },
    content: @Composable BoxScope.() -> Unit,
) {
    val host = LocalSeason.current
    val page = remember { Any() }
    val zones = remember { QuietZones() }
    val keys = remember { MutableSharedFlow<Unit>(extraBufferCapacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST) }
    val mark = if (host == null) Modifier else Modifier.semantics { this[SeasonPage] = page }.onPreviewKeyEvent { keys.tryEmit(Unit); false }
    Box(modifier.then(mark)) {
        CompositionLocalProvider(LocalQuietZones provides zones) { content() }
        val season = host?.season
        if (season != null && look != null) SeasonLayers(host, season, look, page, zones, keys, covered, railOpen, alpha)
    }
}

@Composable
private fun BoxScope.SeasonLayers(
    host: SeasonHost, season: Season, look: SeasonLook, page: Any, zones: QuietZones, keys: MutableSharedFlow<Unit>,
    covered: Boolean, railOpen: () -> Float, alpha: () -> Float,
) {
    val unit = LocalDensity.current.density / 2
    var size by remember { mutableStateOf(IntSize.Zero) }
    val at = remember { arrayOfNulls<LayoutCoordinates>(1) }
    val images = if (size.width == 0 || size.height == 0) null else rememberImages(host, SeasonHost.Key(season, size, unit, look.low, look.top, host.take))
    Box(Modifier.matchParentSize().onSizeChanged { size = it }.onGloballyPositioned { at[0] = it }) {
        if (images != null) SeasonPicture(host, images, look, page, zones, keys, covered, railOpen, alpha) { at[0] }
    }
}

/** Прежние картинки остаются, пока готовятся новые: при смене времени года экран не мигает пустым. */
@Composable
private fun rememberImages(host: SeasonHost, key: SeasonHost.Key): SeasonImages? {
    if (host.frozenAt != null) return remember(key) { host.make(key) }
    var shown by remember { mutableStateOf(host.cached(key)) }
    LaunchedEffect(key) {
        host.afterStart()
        host.load(key)?.let { shown = it }
    }
    return shown
}

@Composable
private fun BoxScope.SeasonPicture(
    host: SeasonHost, images: SeasonImages, look: SeasonLook, page: Any, zones: QuietZones, keys: MutableSharedFlow<Unit>,
    covered: Boolean, railOpen: () -> Float, alpha: () -> Float, coordinates: () -> LayoutCoordinates?,
) {
    val mode = if (host.still) AnimationMode.Off else LocalAnimationMode.current
    val unit = images.unit
    val air = remember(images, mode) { SeasonAir(images.season, mode, images.w, images.h) }
    val quiet = remember(images.w, images.h) { QuietMap(images.w, images.h) }
    val time = remember { mutableDoubleStateOf(host.frozenAt ?: 0.0) }
    val shown = remember(images) { Animatable(if (mode == AnimationMode.Full && host.frozenAt == null) 0f else 1f) }
    LaunchedEffect(shown) { shown.animateTo(1f, tween(SHOW_MS)) }

    // движение: экран не виден или закрыт — ничего не считается и не рисуется
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val view = LocalView.current
    val fly = remember(images) { Animatable(if (host.launched) 1f else 0f) }
    LaunchedEffect(fly, host.launched) { if (host.launched) fly.animateTo(1f, tween(FLY_MS)) }
    LaunchedEffect(mode, covered, quiet, lifecycle, host.launched) {
        if (mode == AnimationMode.Off || covered || !host.launched || host.frozenAt != null) return@LaunchedEffect
        // «Упрощённые»: через кадр — глазу хватает, приставке вдвое легче
        val pace = host.pace(mode, view.display?.refreshRate ?: 60f)
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            var last = 0L
            while (true) withInfiniteAnimationFrameNanos { now ->
                if (last == 0L) last = now
                if (pace.due(now)) {
                    // приставка задумалась — движение замедлится, а не прыгнет
                    val dt = min((now - last) / 1e9f, MAX_DT)
                    last = now
                    quiet.step(dt)
                    time.doubleValue += dt
                }
            }
        }
    }

    // где текст: после кнопки, когда экран успокоился, и ещё раз, когда всё загрузилось и доехало
    val root = (view as? RootForTest)?.semanticsOwner
    LaunchedEffect(quiet, look, covered, root) {
        if (covered) return@LaunchedEffect
        val text = look.text.map { it.translate(images.w / 2, images.h / 2) }
        suspend fun scan() {
            val here = coordinates()?.takeIf { it.isAttached }?.positionInRoot() ?: return
            quiet.begin(root?.unmergedRootSemanticsNode?.page(page), text)
            while (!quiet.work(here, unit, if (host.frozenAt == null) SLICE_NS else Long.MAX_VALUE / 4)) withFrameNanos { }
            if (host.frozenAt != null) quiet.step(1f)
        }
        withFrameNanos { }
        scan()
        keys.onStart { emit(Unit) }.collectLatest {
            delay(CALM_MS)
            scan()
            delay(SETTLED_MS)
            scan()
            // страница меняется и сама: слайды главной, догрузка
            while (true) { delay(IDLE_MS); scan() }
        }
    }
    val calm: State<Float> = animateFloatAsState(if (look.calm) 1f else 0f, if (mode == AnimationMode.Off) snap() else tween(CALM_FADE_MS), label = "seasonCalm")
    val hat: State<Float> = animateFloatAsState(if (look.hat) 1f else 0f, if (mode == AnimationMode.Off) snap() else tween(HAT_MS), label = "seasonHat")

    val field = remember(quiet, look.top) { Field(quiet, look.top) }
    val frame = remember(images) { SeasonFrame(images) }
    // у летящего свой слой: на кадре перерисовывается только он, а не весь экран под ним
    if (air.count > 0) Spacer(
        Modifier.matchParentSize().graphicsLayer().drawBehind {
            val t = time.doubleValue
            val a = shown.value * fly.value * alpha()
            if (a <= 0f) return@drawBehind
            field.open = railOpen()
            field.calm = calm.value
            drawIntoCanvas {
                val c = it.nativeCanvas
                c.save()
                c.clipRect(0f, 0f, this.size.width, this.size.height)
                val mine = coordinates()
                if (mine != null && mine.isAttached) for (z in zones.list) c.skip(z, mine)
                c.scale(unit, unit)
                air.draw(c, images, t, a, field)
                c.restore()
            }
        },
    )
    Spacer(
        Modifier.matchParentSize().graphicsLayer().drawBehind {
            val a = shown.value * alpha()
            if (a <= 0f) return@drawBehind
            drawIntoCanvas { frame.draw(it.nativeCanvas, mode, time, a, hat.value) }
        },
    )
}

private fun SemanticsNode.page(mark: Any): SemanticsNode? {
    val queue = ArrayDeque<SemanticsNode>()
    queue.addLast(this)
    var left = 400
    while (queue.isNotEmpty() && left-- > 0) {
        val n = queue.removeFirst()
        if (n.config.getOrNull(SeasonPage) === mark) return n
        queue.addAll(n.children)
    }
    return null
}

/** Над QR-кодом и клавиатурой ничего не летит: код должен легко сканироваться. */
private fun Canvas.skip(zone: LayoutCoordinates, mine: LayoutCoordinates) {
    // место в другом окне или уже ушло с экрана
    if (!zone.isAttached || zone.findRootCoordinates() !== mine.findRootCoordinates()) return
    val r = mine.localBoundingBoxOf(zone, clipBounds = true)
    if (r.width <= 0f || r.height <= 0f) return
    if (Build.VERSION.SDK_INT >= 26) clipOutRect(r.left, r.top, r.right, r.bottom)
}

private fun Rect.translate(x: Float, y: Float) = Rect(left + x, top + y, right + x, bottom + y)

/** Насколько видно летящее: у верхнего края чуть прозрачнее, у текста тише, над раскрытым меню — нет. */
private class Field(private val quiet: QuietMap, private val top: Boolean) : Quiet {
    var open = 0f
    var calm = 0f

    override fun at(x: Float, y: Float): Float {
        var a = .6f + .4f * QuietMap.smooth((y - if (top) 40f else -20f) / 70f)
        if (x > RAIL) a *= 1 - .6f * calm
        if (open > 0f) a *= 1 - open * (1 - QuietMap.smooth((x - RAIL_SOLID) / (RAIL_END - RAIL_SOLID)))
        return a * quiet.at(x, y)
    }
}

/** Неподвижное и то, что в «Полных» качается и мерцает. */
private class SeasonFrame(private val images: SeasonImages) {
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    private val light = Paint(Paint.FILTER_BITMAP_FLAG).apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.ADD) }
    private val mesh = FloatArray((COLS + 1) * (ROWS + 1) * 2)
    private val u = images.unit

    fun draw(c: Canvas, mode: AnimationMode, time: State<Double>, alpha: Float, hat: Float) {
        val full = mode == AnimationMode.Full
        val y = images.h * u - images.lowHeight * u
        paint.alpha = (alpha * 255).roundToInt()
        for (l in images.low) when {
            l.light -> flicker(c, l.bitmap, 0f, y, alpha * (if (full) .85f + .15f * wave(time.value, 2.3, 0.0) else .9f))
            l.sway && full -> sway(c, l.bitmap, y, time.value)
            else -> c.drawBitmap(l.bitmap, 0f, y, paint)
        }
        images.top?.let { c.drawBitmap(it, 0f, 0f, paint) }
        images.hangs.forEachIndexed { i, g ->
            // время читаем, только когда есть что качать: иначе на кадре ничего не перерисовывается
            val t = if (full) time.value else 0.0
            c.save()
            c.translate(g.x * u, g.y * u)
            if (full && g.light == null) c.rotate(wave(t, 1.2, i * .9) * SWING)
            c.scale(g.scale, g.scale)
            c.drawBitmap(g.sprite.bitmap, -g.sprite.ax * u, -g.sprite.ay * u, paint)
            g.light?.let { flicker(c, it.bitmap, -it.ax * u, -it.ay * u, alpha * (if (full) .55f + .45f * wave(t, 2.0, i * 1.0) else .85f)) }
            c.restore()
        }
        if (hat > 0f) {
            paint.alpha = (alpha * hat * 255).roundToInt()
            val s = images.hat
            c.drawBitmap(s.bitmap, (HAT_X - s.ax) * u, (images.h - HAT_UP - s.ay) * u, paint)
        }
    }

    private fun flicker(c: Canvas, b: Bitmap, x: Float, y: Float, a: Float) {
        light.alpha = (a.coerceIn(0f, 1f) * 255).roundToInt()
        c.drawBitmap(b, x, y, light)
    }

    /** Ветер: верхушки травы ходят в стороны, корни стоят. У краёв экрана не двигается — там не должно открываться пустое место. */
    private fun sway(c: Canvas, b: Bitmap, top: Float, t: Double) {
        var k = 0
        for (j in 0..ROWS) {
            val up = (1 - j / ROWS.toFloat()) * images.lowHeight
            val reach = min(up, images.grass * 1.3f) * .08f
            for (i in 0..COLS) {
                val x = i / COLS.toFloat() * images.w
                val edge = min(1f, min(x, images.w - x) / 80f)
                mesh[k++] = (x + wave(t, 1.2, x * .006) * reach * edge) * u
                mesh[k++] = top + j / ROWS.toFloat() * b.height
            }
        }
        c.drawBitmapMesh(b, COLS, ROWS, mesh, 0, null, 0, paint)
    }

    private fun wave(t: Double, f: Double, p: Double): Float = sin(t * f + p).toFloat()

    private companion object {
        const val COLS = 40
        const val ROWS = 5
        /** ±5° */
        const val SWING = 5f
        /** Середина значка профиля: он стоит у нижнего края меню (NavRail). */
        const val HAT_X = 68f
        const val HAT_UP = 102f
    }
}

/** Свёрнутое меню и фон раскрытого (NavRail), в единицах макета. */
private const val RAIL = 144f
private const val RAIL_SOLID = 400f
private const val RAIL_END = 1120f
/** Через столько после первого кадра начинаем готовить рисунки. */
private const val AFTER_START_MS = 150L
private const val SHOW_MS = 500
private const val FLY_MS = 900
private const val CALM_FADE_MS = 400
private const val HAT_MS = 200
private const val HALF_NS = 32_000_000L
private const val MAX_DT = .1f
/** Сколько времени кадра отдаём поиску текста. */
private const val SLICE_NS = 1_500_000L
private const val CALM_MS = 350L
private const val SETTLED_MS = 1_200L
private const val IDLE_MS = 3_000L
