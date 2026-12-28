package com.anilibertytv.box

import android.annotation.SuppressLint
import android.app.SearchManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.SystemClock
import android.view.KeyEvent
import com.anilibertytv.box.core.designsystem.LocalEndPress
import com.anilibertytv.box.core.designsystem.OkGuard
import com.anilibertytv.box.core.datastore.InputPrefs
import com.anilibertytv.box.core.datastore.LocalInputPrefs
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.withFrameNanos
import androidx.activity.viewModels
import com.anilibertytv.box.navigation.RootViewModel
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.compose.runtime.CompositionLocalProvider
import androidx.metrics.performance.JankStats
import com.anilibertytv.box.core.diag.FrameCounter
import com.anilibertytv.box.core.diag.AppLog
import com.anilibertytv.box.core.datastore.UiPrefs
import com.anilibertytv.box.feature.player.AppScreen
import com.anilibertytv.box.feature.player.FrameRateMath
import com.anilibertytv.box.feature.player.FrameRatePolicy
import com.anilibertytv.box.feature.player.tv
import com.anilibertytv.box.feature.player.systemPreference
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import com.anilibertytv.box.feature.settings.FrameOverlay
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.platform.compositionContext
import androidx.compose.ui.platform.createLifecycleAwareWindowRecomposer
import com.anilibertytv.box.core.designsystem.AniLibertyTheme
import com.anilibertytv.box.core.designsystem.AppMotion
import com.anilibertytv.box.core.designsystem.LocalAnimationMode
import com.anilibertytv.box.navigation.AppRoot
import com.anilibertytv.box.core.update.UpdateManager
import com.anilibertytv.box.core.util.AppLocale
import com.anilibertytv.shared.link.DeepLinks
import com.anilibertytv.shared.link.LinkTarget
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import javax.inject.Inject

/**
 * Окно открыли заново из списка недавних: система повторяет самую первую ссылку, и серия,
 * начатая когда-то с карточки, включалась снова — с того, давнего места.
 */
internal fun fromRecents(intent: Intent?): Boolean = (intent?.flags ?: 0) and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    @Inject lateinit var updates: UpdateManager
    @Inject lateinit var motion: AppMotion
    @Inject lateinit var frames: FrameCounter
    @Inject lateinit var prefs: UiPrefs
    @Inject lateinit var log: AppLog
    @Inject lateinit var previews: dagger.Lazy<com.anilibertytv.box.feature.player.PreviewMaker>
    private val root: RootViewModel by viewModels()

    /** Ссылка, по которой открыли приложение (§6.5); AppRoot переходит по ней и сбрасывает. */
    private val link = MutableStateFlow<LinkTarget?>(null)

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        parseIntent(intent)?.let { link.value = it }
    }

    /** Ссылка на релиз или запрос поиска от Google Assistant (§3.6). */
    private fun parseIntent(intent: Intent?): LinkTarget? = when (intent?.action) {
        Intent.ACTION_SEARCH, SEARCH_ACTION -> DeepLinks.search(intent.getStringExtra(SearchManager.QUERY))
        else -> DeepLinks.parse(intent?.dataString)
    }

    /** Подсчёт подёргиваний для «Анимации: Авто» (§3.5 п.10). */
    private var jankStats: JankStats? = null

    /** Когда приложение ушло с экрана (мс, монотонно); 0 — ещё не уходило. */
    private var stoppedAt = 0L

    override fun onStop() {
        super.onStop()
        previews.get().stop()
        stoppedAt = SystemClock.elapsedRealtime()
    }

    override fun onStart() {
        super.onStart()
        previews.get().start()
        // вернулись после долгого отсутствия — проверить обновления, как при запуске
        if (stoppedAt > 0) updates.onReturn(SystemClock.elapsedRealtime() - stoppedAt)
    }

    override fun onPause() {
        super.onPause()
        jankStats?.isTrackingEnabled = false
        motion.onFramesPaused()
    }

    override fun onResume() {
        super.onResume()
        jankStats?.isTrackingEnabled = true
        // вернулись из системных настроек «Установка неизвестных приложений» — продолжаем установку
        updates.onPermissionScreenResumed()
    }

    private val ok = OkGuard()

    /** OK отпустили у нас, а нажали в окне, которое уже закрылось (клавиатура, диалог): это не нажатие. */
    @SuppressLint("RestrictedApi") // запрет — на ComponentActivity из androidx.core; сам метод — открытый метод Activity
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        previews.get().touched()
        return ok.isStray(event) || super.dispatchKeyEvent(event)
    }

    @SuppressLint("RestrictedApi") // то же, что у dispatchKeyEvent выше
    private val endPress = { ok.endPress { super.dispatchKeyEvent(it) } }

    override fun attachBaseContext(newBase: Context) = super.attachBaseContext(AppLocale.wrap(newBase))

    override fun onCreate(savedInstanceState: Bundle?) {
        val system = installSplashScreen()
        super.onCreate(savedInstanceState)
        // системный splash — пустой тёмный экран; держим его, пока не прочитаны настройки
        // (и режим анимаций), дальше анимированная заставка начинается с того же кадра (§4.1 п.1)
        system.setKeepOnScreenCondition { !root.loaded.value || !motion.ready.value }
        // после пересоздания активности по ссылке уже перешли — граф навигации восстановится сам
        if (savedInstanceState == null && !fromRecents(intent)) link.value = parseIntent(intent)
        val coldStart = savedInstanceState == null
        installMotionScale()
        matchScreen()
        setContent {
            val target by link.collectAsStateWithLifecycle()
            val mode by motion.mode.collectAsStateWithLifecycle()
            val ui by root.ui.collectAsStateWithLifecycle()
            val loaded by root.loaded.collectAsStateWithLifecycle()
            val motionReady by motion.ready.collectAsStateWithLifecycle()
            // интерфейс собираем только с прочитанными настройками: иначе заставка и первые
            // анимации начались бы в режиме по умолчанию и сменили бы его посреди движения
            if (loaded && motionReady) CompositionLocalProvider(LocalAnimationMode provides mode, LocalEndPress provides endPress, LocalInputPrefs provides InputPrefs(ui.keyboard, ui.voice)) {
                // первый кадр настоящего интерфейса — через несколько секунд фоновая работа запуска (§14.1 п.7)
                LaunchedEffect(Unit) {
                    withFrameNanos { }
                    (application as? AniLibertyApp)?.startup?.onFirstFrame()
                    // проверка обновления (§6.9) — при каждом запуске окна, не только процесса:
                    // после «Выйти» процесс живёт, и новое окно иначе не проверяло (0.8.7 → 0.8.8)
                    if (coldStart) {
                        delay(UPDATE_CHECK_DELAY_MS)
                        updates.onLaunch()
                    }
                }
                AniLibertyTheme(textScale = ui.textSize.factor) {
                    AppRoot(link = target, onLinkHandled = { link.value = null }, splash = coldStart, root = root)
                    val counting by frames.enabled.collectAsStateWithLifecycle()
                    if (counting) FrameOverlay(frames)
                }
            }
        }
        jankStats = runCatching { JankStats.createAndTrack(window) { f ->
            motion.onFrame(f.frameStartNanos, f.isJank)
            frames.onFrame(f.frameDurationUiNanos, f.isJank)
        } }.getOrNull()
    }

    /**
     * «Частота экрана как у видео»: пока приложение на экране, частота — удобная для аниме (AppScreen).
     * Включается при входе и сразу, как только включили настройку; при выходе экран прежний.
     */
    private fun matchScreen() = lifecycleScope.launch {
        val tv = tv(window)
        repeatOnLifecycle(Lifecycle.State.STARTED) {
            try {
                prefs.player.map { FrameRateMath.policy(it.frameRate, systemPreference(this@MainActivity)) == FrameRatePolicy.Switch }
                    .distinctUntilChanged().collect { on ->
                        if (on) AppScreen.enter(tv, prefs.screenMode()) { log.i("screen", it) }?.let { prefs.setScreenMode(it) }
                        else AppScreen.off(tv)
                    }
            } finally {
                AppScreen.leave(tv)
            }
        }
    }

    /**
     * «Анимации» (§3.5 п.10): свой Recomposer окна с общим множителем длительностей —
     * так «Упрощённые» и «Выключены» действуют на все анимации Compose и библиотек сразу.
     * Системный «Масштаб анимации» учитывается внутри множителя.
     */
    @OptIn(InternalComposeUiApi::class)
    private fun installMotionScale() {
        val decor = window.decorView
        decor.compositionContext = decor.createLifecycleAwareWindowRecomposer(motion.scale, lifecycle)
    }

    private companion object {
        /** Действие Google Assistant «найди … в приложении». */
        const val SEARCH_ACTION = "com.google.android.gms.actions.SEARCH_ACTION"
        /** Проверка обновления — через 3 с после первого кадра: заставке и первому экрану сеть не мешает. */
        const val UPDATE_CHECK_DELAY_MS = 3_000L
    }
}
