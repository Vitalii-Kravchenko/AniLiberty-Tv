package com.anilibertytv.box.feature.player

import android.hardware.display.DisplayManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import android.view.Display
import android.view.Window
import androidx.core.content.ContextCompat
import com.anilibertytv.box.BuildConfig
import com.anilibertytv.box.feature.player.FrameRateMath.Mode
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * Что решили для этого телевизора в прошлый раз: [screen] — все его режимы, [home] — какой был до нас,
 * [target] — какой включаем. Другой телевизор или другое разрешение в настройках приставки — выбираем заново.
 */
internal data class SavedScreen(val screen: String, val home: String, val target: String, val order: Int = ORDER) {
    fun encode() = "$screen|$home|$target|$order"

    companion object {
        /** Каким порядком выбран режим. 1 (в записи номера нет) — 0.8.33, где 23,976 Гц шли раньше 119,88. */
        const val ORDER = 2

        fun decode(s: String?): SavedScreen? = s?.split('|')?.takeIf { it.size in 3..4 }
            ?.let { SavedScreen(it[0], it[1], it[2], it.getOrNull(3)?.toIntOrNull() ?: 1) }
        fun name(m: Mode) = "${m.width}x${m.height}@${hz(m.refresh)}"
        fun screen(modes: List<Mode>) = modes.map(::name).distinct().sorted().joinToString(",")
    }
}

/** Экран, на котором окно приложения: его режимы и просьба окна о режиме. Отдельно — чтобы проверять без телевизора. */
internal interface Tv {
    val modes: List<Mode>
    val current: Mode
    /** Номер режима, о котором просит окно; 0 — любой. Действует, только пока окно на экране. */
    var asked: Int
    /** [onChange] — когда у экрана что-то поменялось; ответ — перестать следить. */
    fun watch(onChange: () -> Unit): () -> Unit
}

internal fun tv(window: Window): Tv =
    if (BuildConfig.EMULATOR) ImitatedTv.of(window) ?: WindowTv(window) else WindowTv(window)

/**
 * Телевизор для проверки по отчётам (только сборка для эмулятора): у эмулятора режим один, и менять нечего.
 * Режимы — в `settings put global aniliberty_modes 3840x2160@60,3840x2160@24`, первый — обычный для системы.
 * Каждая смена — строка «tv: 3840×2160 24 Гц» в журнале.
 */
internal class ImitatedTv private constructor(override val modes: List<Mode>) : Tv {
    private val main = Handler(Looper.getMainLooper())
    private val watchers = mutableListOf<() -> Unit>()
    override var current = modes.first()
        private set
    override var asked = 0
        set(v) {
            field = v
            main.removeCallbacksAndMessages(null)
            main.postDelayed({
                val to = modes.firstOrNull { it.id == asked } ?: modes.first()
                if (to != current) {
                    current = to
                    Log.i("AppLog", "tv: ${to.width}×${to.height} ${hz(to.refresh)} Гц")
                    watchers.toList().forEach { it() }
                }
            }, 800)
        }

    override fun watch(onChange: () -> Unit): () -> Unit {
        watchers += onChange
        return { watchers -= onChange }
    }

    companion object {
        private var tv: ImitatedTv? = null
        fun of(window: Window): Tv? = tv ?: Settings.Global.getString(window.context.contentResolver, "aniliberty_modes")?.ifBlank { null }
            ?.split(',')?.mapIndexed { i, m -> m.split('x', '@').let { Mode(i + 1, it[0].toInt(), it[1].toInt(), it[2].toFloat()) } }
            ?.let(::ImitatedTv)?.also { tv = it }
    }
}

internal class WindowTv(private val window: Window) : Tv {
    private val display get() = ContextCompat.getDisplayOrDefault(window.context)
    override val modes get() = display.supportedModes.map { it.toMode() }
    override val current get() = display.mode.toMode()
    override var asked: Int
        get() = window.attributes.preferredDisplayModeId
        set(v) { if (v != asked) window.attributes = window.attributes.also { it.preferredDisplayModeId = v } }

    override fun watch(onChange: () -> Unit): () -> Unit {
        val manager = window.context.getSystemService(DisplayManager::class.java) ?: return {}
        val listener = object : DisplayManager.DisplayListener {
            override fun onDisplayChanged(displayId: Int) = onChange()
            override fun onDisplayAdded(displayId: Int) = Unit
            override fun onDisplayRemoved(displayId: Int) = Unit
        }
        manager.registerDisplayListener(listener, Handler(Looper.getMainLooper()))
        return { manager.unregisterDisplayListener(listener) }
    }

    private fun Display.Mode.toMode() = Mode(modeId, physicalWidth, physicalHeight, refreshRate)
}

/**
 * Частота экрана на всё приложение (§14.1, 0.8.33). Почти всё аниме — 23,976 к/с, поэтому подходящий режим
 * включается один раз, при входе в приложение, и держится до выхода: экран не гаснет перед каждой серией.
 * У серии другая частота — плеер меняет режим под неё, и он остаётся, пока не попадётся серия с третьей
 * частотой или пока из приложения не выйдут. Прежний режим возвращает сама система: просьба окна действует,
 * только пока окно на экране. Всё — в главном потоке.
 */
internal object AppScreen {
    /** Частота кадров почти всего аниме. */
    const val USUAL = 23.976f

    /** Экран сейчас переключается: телевизор на это время гаснет. */
    val changing: StateFlow<Boolean> get() = _changing
    private val _changing = MutableStateFlow(false)

    /** Частота серии в открытом плеере: вернулись прямо в него — сразу под неё, а не через обычную. */
    var playing: Float? = null

    private val main = Handler(Looper.getMainLooper())
    private var home: Mode? = null
    private var leftAt = 0L
    private var unwatch: (() -> Unit)? = null
    private val settled = Runnable { finish() }
    private var clear: Runnable? = null

    /**
     * Вошли в приложение (или только что включили настройку). [saved] — что запомнили в прошлый раз;
     * ответ — что запомнить теперь, null — ничего нового.
     */
    fun enter(tv: Tv, saved: String?, log: (String) -> Unit): String? {
        val modes = tv.modes
        val current = tv.current
        val screen = SavedScreen.screen(modes)
        val old = SavedScreen.decode(saved)?.takeIf { it.screen == screen }
        cancelClear()
        // только что вышли: экран ещё не успел вернуться, и сейчас на нём наш режим, а не прежний
        val was = home?.takeIf { SystemClock.elapsedRealtime() - leftAt < BACK_MS }
        val now = SavedScreen.name(was ?: current)
        val known = old?.takeIf { now == it.home || (was == null && now == it.target) }
        val from = was ?: known?.let { k -> modes.firstOrNull { SavedScreen.name(it) == k.home } } ?: current
        home = from
        val fps = playing ?: USUAL
        val target = (known?.takeIf { fps == USUAL && it.order == SavedScreen.ORDER }?.let { k -> modes.firstOrNull { SavedScreen.name(it) == k.target } }
            ?: FrameRateMath.best(modes, from, fps, smooth = fps == USUAL) ?: from)
            // у телевизора бывают два режима с одними и теми же числами: из-за номера экран не гасим
            .let { t -> if (SavedScreen.name(t) == SavedScreen.name(current)) current else t }
        change(tv, target, if (FrameRateMath.even(target.refresh, fps)) "под ${hz(fps)} к/с" else "подходящей под ${hz(fps)} к/с нет, есть ${modes.joinToString { it.label() }}", log)
        return SavedScreen(screen, SavedScreen.name(from), SavedScreen.name(target)).encode().takeIf { fps == USUAL && it != saved }
    }

    /** Измерили серию: у неё другая частота — меняем режим. Той же — экран не трогаем. */
    fun show(tv: Tv, fps: Float, log: (String) -> Unit) {
        playing = fps
        val from = home ?: return
        val modes = tv.modes
        // экран мог ещё не успеть за прошлой просьбой: считаем от неё
        val current = modes.firstOrNull { it.id == tv.asked } ?: tv.current
        val target = FrameRateMath.next(modes, from, current, fps, smooth = fps == USUAL)
        if (target != null) change(tv, target, "под видео ${hz(fps)} к/с", log)
        else if (!FrameRateMath.even(current.refresh, fps)) {
            log("частота экрана ${current.label()} осталась: под видео ${hz(fps)} к/с режима нет, есть ${modes.joinToString { it.label() }}")
        }
    }

    /** Вышли из приложения: режим вернёт система, просьбу снимаем — при возвращении выберем заново. */
    fun leave(tv: Tv) {
        val clearing = clear != null
        cancelClear()
        finish()
        if (home == null) { if (clearing) tv.asked = 0; return }
        leftAt = SystemClock.elapsedRealtime()
        tv.asked = 0
    }

    /**
     * Настройку выключили, не выходя из приложения. Просим именно прежний режим, а не «любой обычный»: на части
     * приставок это разное. Экран вернулся — просьбу снимаем, иначе она спорила бы с настройками телевизора.
     */
    fun off(tv: Tv) {
        val from = home ?: return
        finish()
        home = null
        tv.asked = from.id
        clear = Runnable { clear = null; tv.asked = 0 }.also { main.postDelayed(it, BACK_MS) }
    }

    private fun cancelClear() {
        clear?.let(main::removeCallbacks)
        clear = null
    }

    private fun change(tv: Tv, target: Mode, why: String, log: (String) -> Unit) {
        val current = tv.current
        // просим и тогда, когда экран уже такой: он мог как раз возвращаться в прежний режим
        tv.asked = target.id
        if (current.id == target.id) { finish(); log("частота экрана ${target.label()}: $why"); return }
        log("частота экрана ${current.label()} → ${target.label()}: $why")
        finish()
        _changing.value = true
        val resize = !target.sameSize(current)
        unwatch = tv.watch {
            if (tv.current.id == target.id) {
                // экран переключился — ещё немного, пока телевизор покажет картинку
                main.removeCallbacks(settled)
                main.postDelayed(settled, if (resize) SETTLE_RESIZE_MS else SETTLE_MS)
            }
        }
        main.postDelayed(settled, if (resize) TIMEOUT_RESIZE_MS else TIMEOUT_MS)
    }

    private fun finish() {
        main.removeCallbacks(settled)
        unwatch?.invoke()
        unwatch = null
        _changing.value = false
    }

    internal fun resetForTest() {
        cancelClear(); finish()
        home = null; playing = null; leftAt = 0
    }

    private fun Mode.label() = "${width}×$height ${hz(refresh)} Гц"

    /** За столько экран точно возвращается в прежний режим. */
    private const val BACK_MS = 8_000L
    private const val SETTLE_MS = 500L
    private const val TIMEOUT_MS = 3_000L
    // другое разрешение телевизор и монитор подхватывают дольше
    private const val SETTLE_RESIZE_MS = 1_500L
    private const val TIMEOUT_RESIZE_MS = 6_000L
}
