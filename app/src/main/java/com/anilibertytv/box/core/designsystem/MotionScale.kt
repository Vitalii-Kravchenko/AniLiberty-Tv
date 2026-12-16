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
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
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

    /** JankStats увидел, что «Полные» здесь подёргиваются: «Авто» на этой приставке — «Упрощённые». */
    val slow: StateFlow<Boolean> = prefs.animationsSlow.stateIn(scope, SharingStarted.Eagerly, false)

    /** «Авто»: на слабой или не успевающей приставке — «Упрощённые», иначе «Полные». */
    val auto: StateFlow<AnimationMode> = slow.map { if (device.weak || it) AnimationMode.Reduced else AnimationMode.Full }
        .stateIn(scope, SharingStarted.Eagerly, if (device.weak) AnimationMode.Reduced else AnimationMode.Full)

    /** Выбор в настройках; null — «Авто». */
    val choice: StateFlow<AnimationMode?> = prefs.animations.stateIn(scope, SharingStarted.Eagerly, null)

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
    val mode: StateFlow<AnimationMode> = combine(choice, systemScale, auto) { c, s, a -> if (s == 0f) AnimationMode.Off else c ?: a }
        .stateIn(scope, SharingStarted.Eagerly, if (readSystemScale() == 0f) AnimationMode.Off else auto.value)

    /** Множитель для Recomposer окна. */
    val scale = AppMotionScale()

    init {
        scope.launch {
            combine(choice, systemScale, auto) { c, s, a -> s * (c ?: a).factor }.collect { scale.set(it) }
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

    private fun readSystemScale(): Float =
        runCatching { Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) }.getOrDefault(1f)
}
