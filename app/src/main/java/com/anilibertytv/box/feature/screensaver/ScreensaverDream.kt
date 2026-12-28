package com.anilibertytv.box.feature.screensaver

import com.anilibertytv.box.core.datastore.SeasonChoice
import com.anilibertytv.box.feature.seasonal.rememberSeasonHost
import com.anilibertytv.box.feature.seasonal.LocalSeason
import android.content.Intent
import android.net.Uri
import android.service.dreams.DreamService
import android.view.KeyEvent
import androidx.core.net.toUri
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.ComposeView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.anilibertytv.box.MainActivity
import com.anilibertytv.box.core.datastore.ScreensaverStyle
import com.anilibertytv.box.core.datastore.UiPrefs
import com.anilibertytv.box.core.designsystem.AniLibertyTheme
import com.anilibertytv.box.core.designsystem.AppMotion
import com.anilibertytv.box.core.designsystem.LocalAnimationMode
import com.anilibertytv.shared.screensaver.SaverItem
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Системная заставка Android TV (макет 34, правило 1): выбирается в настройках телевизора
 * («Заставка» → AniLiberty). Стиль — из «Настройки → Интерфейс → Заставка»; если там
 * «Выключена», здесь всё равно «Постеры»: раз заставку выбрали в системе, её ждут.
 */
@AndroidEntryPoint
class ScreensaverDream : DreamService(), LifecycleOwner, SavedStateRegistryOwner {
    @Inject lateinit var repo: ScreensaverRepository
    @Inject lateinit var prefs: UiPrefs
    @Inject lateinit var motion: AppMotion

    private val registry = LifecycleRegistry(this)
    private val savedState = SavedStateRegistryController.create(this)
    override val lifecycle: Lifecycle get() = registry
    override val savedStateRegistry: SavedStateRegistry get() = savedState.savedStateRegistry

    private val scope = MainScope()
    private val style = MutableStateFlow(ScreensaverStyle.Posters)
    private val items = MutableStateFlow<List<SaverItem>>(emptyList())
    private val state = SaverState()

    override fun onCreate() {
        super.onCreate()
        savedState.performRestore(null)
        registry.currentState = Lifecycle.State.CREATED
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        isInteractive = true
        isFullscreen = true
        scope.launch {
            val s = prefs.ui.first().screensaver.takeIf { it != ScreensaverStyle.Off } ?: ScreensaverStyle.Posters
            style.value = s
            items.value = runCatching { repo.items(frames = s.needsFrames) }.getOrDefault(emptyList())
        }
        val view = ComposeView(this).apply {
            setViewTreeLifecycleOwner(this@ScreensaverDream)
            setViewTreeSavedStateRegistryOwner(this@ScreensaverDream)
            setContent {
                val s by style.collectAsStateWithLifecycle()
                val list by items.collectAsStateWithLifecycle()
                val mode by motion.mode.collectAsStateWithLifecycle()
                val animations by motion.choice.collectAsStateWithLifecycle()
                // настройки ещё не прочитаны — без украшений: иначе выключенное оформление мелькнуло бы
                val ui by prefs.ui.collectAsStateWithLifecycle(null)
                val season = rememberSeasonHost(on = ui?.seasonal == true, choice = ui?.season ?: SeasonChoice.Calendar, animations = animations)
                CompositionLocalProvider(LocalAnimationMode provides mode, LocalSeason provides season) {
                    AniLibertyTheme { Screensaver(s, list, state = state) }
                }
            }
        }
        setContentView(view)
    }

    override fun onDreamingStarted() {
        super.onDreamingStarted()
        registry.currentState = Lifecycle.State.RESUMED
    }

    override fun onDreamingStopped() {
        super.onDreamingStopped()
        registry.currentState = Lifecycle.State.CREATED
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        registry.currentState = Lifecycle.State.DESTROYED
        scope.cancel()
    }

    /** OK — открыть показанное аниме в приложении, любая другая кнопка — выйти. */
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_DOWN) {
            val ok = event.keyCode == KeyEvent.KEYCODE_DPAD_CENTER || event.keyCode == KeyEvent.KEYCODE_ENTER || event.keyCode == KeyEvent.KEYCODE_NUMPAD_ENTER
            val item = state.current(style.value, items.value)
            if (saverKey(ok, state.shown ?: style.value) == SaverKey.Open && item != null) {
                runCatching {
                    startActivity(
                        Intent(Intent.ACTION_VIEW, "anilibertytv://release/${Uri.encode(item.alias)}".toUri(), this, MainActivity::class.java)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                    )
                }
            }
            finish()
        }
        return true
    }
}
