package com.anilibertytv.box.core.designsystem

import android.content.Context
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.annotation.StringRes
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.MotionDurationScale
import com.anilibertytv.box.R
import com.anilibertytv.box.core.datastore.UiPrefs
import com.anilibertytv.box.core.util.DeviceProfile
import com.anilibertytv.box.core.util.JankMonitor
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.delay
import kotlinx.coroutines.Job
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Настройка «Анимации» (PLAN §3.5 п.10, «Настройки → Интерфейс»).
 * [factor] умножает длительность всех анимаций Compose (см. [AppMotionScale]).
 */
enum class AnimationMode(@StringRes val label: Int, @StringRes val text: Int, val factor: Float) {
    /** Все анимации §3.5. */
    Full(R.string.anim_full, R.string.anim_full_text, 1f),

    /** Только фокус, панели и отсчёты, вдвое быстрее; без бликов скелета и crossfade картинок. */
    Reduced(R.string.anim_reduced, R.string.anim_reduced_text, 0.5f),

    /** Всё мгновенно, кроме отсчётов. */
    Off(R.string.anim_off, R.string.anim_off_text, 0f),
}

/**
 * Режим анимаций на экране. Длительности меняет [AppMotionScale] сам; отсюда экраны узнают,
 * что вообще не показывать (блик скелета, crossfade картинок и фона). В тестах — «Полные».
 */
val LocalAnimationMode = staticCompositionLocalOf { AnimationMode.Full }

/** Пункт «Анимации» в настройках: выбор (null — «Авто»), что значит «Авто» здесь и выключены ли анимации в Android. */
@androidx.compose.runtime.Immutable
data class AnimationSettings(
    val choice: AnimationMode? = null,
    val auto: AnimationMode = AnimationMode.Full,
    val systemOff: Boolean = false,
) {
    val effective: AnimationMode get() = if (systemOff) AnimationMode.Off else choice ?: auto
}

/** Анимация в «Полном» режиме: блики, crossfade, каскады. */
val AnimationMode.rich: Boolean get() = this == AnimationMode.Full

/**
 * Общий множитель длительностей анимаций Compose: системный «Масштаб анимации» × режим.
 * Стоит в контексте Recomposer окна (MainActivity), поэтому действует на всё сразу:
 * наши анимации, tv-material (фокус кнопок), прокрутку рядов, переходы NavHost, диалоги.
 * 0 — анимации заканчиваются на первом кадре, бесконечные стоят.
 */
class AppMotionScale : MotionDurationScale {
    private val value = mutableFloatStateOf(1f)
    override val scaleFactor: Float get() = value.floatValue
    internal fun set(v: Float) { value.floatValue = v }
}

/** Множитель 1 для отсчётов («Следующий эпизод через 5»): идут в реальном времени при любом режиме. */
object RealTimeMotion : MotionDurationScale {
    override val scaleFactor: Float get() = 1f
}

/**
 * Режим анимаций приложения: выбор пользователя («Авто» — по приставке) и системный масштаб.
 * Если в Android «Масштаб анимации» = 0 — всегда «Выключены» (§3.5 п.10).
 */
@Singleton
class AppMotion @Inject constructor(
    @ApplicationContext private val context: Context,
    private val prefs: UiPrefs,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    val device: DeviceProfile = DeviceProfile.of(context)

    private val stored = combine(prefs.animations, prefs.animationsSlow) { c, slow -> c to slow }
        .catch { emit(null to false) }

    private val _slow = MutableStateFlow(false)
    private val _auto = MutableStateFlow(if (device.weak) AnimationMode.Reduced else AnimationMode.Full)
    private val _choice = MutableStateFlow<AnimationMode?>(null)
    private val _mode = MutableStateFlow(if (readSystemScale() == 0f) AnimationMode.Off else _auto.value)
    private val _ready = MutableStateFlow(false)

    /** JankStats увидел, что «Полные» здесь подёргиваются: «Авто» на этой приставке — «Упрощённые». */
    val slow: StateFlow<Boolean> = _slow

    /** «Авто»: на слабой или не успевающей приставке — «Упрощённые», иначе «Полные». */
    val auto: StateFlow<AnimationMode> = _auto

    /** Выбор в настройках; null — «Авто». */
    val choice: StateFlow<AnimationMode?> = _choice

    /**
     * Настройки анимаций прочитаны. До этого интерфейс не собирается (системный splash держится):
     * иначе первые анимации, заставка в том числе, стартовали бы в режиме по умолчанию,
     * а через долю секунды режим и множитель менялись бы прямо посреди движения.
     */
    val ready: StateFlow<Boolean> = _ready

    /** «Авто» только что стали «Упрощёнными»: один раз показать подсказку. */
    val slowNotice = MutableStateFlow(false)

    private val jank = JankMonitor()

    /** Системный масштаб анимации (Параметры разработчика, Спец. возможности → «Убрать анимацию»). */
    val systemScale: StateFlow<Float> = callbackFlow {
        val resolver = context.contentResolver
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) { trySend(readSystemScale()) }
        }
        resolver.registerContentObserver(Settings.Global.getUriFor(Settings.Global.ANIMATOR_DURATION_SCALE), false, observer)
        trySend(readSystemScale())
        awaitClose { resolver.unregisterContentObserver(observer) }
    }.distinctUntilChanged().stateIn(scope, SharingStarted.Eagerly, readSystemScale())

    /** Действующий режим. */
    val mode: StateFlow<AnimationMode> = _mode

    /** Множитель для Recomposer окна. */
    val scale = AppMotionScale()

    /** Время последнего кадра окна (System.nanoTime, мс): по нему ищем паузу между анимациями. */
    @Volatile private var lastFrameMs = 0L
    private var scaleJob: Job? = null

    init {
        scope.launch {
            // всё — в одном сборщике и одним шагом: режим, «Авто», выбор и готовность меняются вместе
            combine(stored, systemScale) { st, sys -> st to sys }.collect { (st, sys) ->
                val (c, slowNow) = st
                val a = if (device.weak || slowNow) AnimationMode.Reduced else AnimationMode.Full
                _slow.value = slowNow
                _auto.value = a
                _choice.value = c
                _mode.value = if (sys == 0f) AnimationMode.Off else c ?: a
                applyScale(sys * (c ?: a).factor)
                _ready.value = true
            }
        }
    }

    /**
     * Новый множитель длительностей. Анимация Compose пересчитывает своё время через множитель
     * на каждом кадре, и смена посреди движения — скачок (как было у заставки). Поэтому до
     * первого кадра меняем сразу, а потом ждём паузы без кадров ([quiet]).
     */
    private fun applyScale(v: Float) {
        scaleJob?.cancel()
        if (!_ready.value || scale.scaleFactor == v) {
            scale.set(v)
            return
        }
        scaleJob = scope.launch {
            val since = nowMs()
            while (!quiet(nowMs(), lastFrameMs, since)) delay(QUIET_MS / 2)
            scale.set(v)
        }
    }

    fun choose(m: AnimationMode?) {
        scope.launch { prefs.setAnimations(m) }
    }

    /**
     * Кадр от JankStats (любой поток). Судим только «Авто» в «Полных»: выбор пользователя
     * не трогаем. Вердикт «не успевает» — «Авто» насовсем становится «Упрощёнными».
     */
    fun onFrame(frameStartNanos: Long, isJank: Boolean) {
        lastFrameMs = nowMs()
        if (choice.value != null || mode.value != AnimationMode.Full) return
        if (jank.onFrame(frameStartNanos / 1_000_000, isJank)) {
            scope.launch {
                prefs.setAnimationsSlow(true)
                slowNotice.value = true
            }
        }
    }

    /** Приложение не на экране: окно подсчёта не тянется через паузу. */
    fun onFramesPaused() = jank.pause()

    internal companion object {
        /** Столько без кадров — значит, ни одна анимация не идёт. */
        const val QUIET_MS = 200L

        /** Дольше паузы не ждём: применяем, даже если экран всё время что-то рисует. */
        const val MAX_WAIT_MS = 5_000L

        fun nowMs(): Long = System.nanoTime() / 1_000_000

        /** Можно ли сейчас сменить множитель, не дёрнув идущую анимацию. */
        fun quiet(nowMs: Long, lastFrameMs: Long, sinceMs: Long): Boolean =
            nowMs - lastFrameMs >= QUIET_MS || nowMs - sinceMs >= MAX_WAIT_MS
    }

    private fun readSystemScale(): Float =
        runCatching { Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) }.getOrDefault(1f)
}
