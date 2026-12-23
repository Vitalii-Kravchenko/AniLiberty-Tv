package com.anilibertytv.box

import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.anilibertytv.box.core.designsystem.AniLibertyTheme
import com.anilibertytv.box.feature.player.PlayerActions
import com.anilibertytv.box.feature.player.PlayerContent
import com.anilibertytv.box.feature.player.Tick
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Когда плеер держит экран включённым: пока серия идёт — всегда, а без зрителя — полчаса. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "ru-w960dp-h540dp-land-television-xhdpi")
class PlayerSleepTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private object NoActions : PlayerActions

    private var ui by mutableStateOf(Samples.player)
    private val tick = mutableStateOf(Tick(positionMs = 300_000, durationMs = 1_542_000, isPlaying = true, buffering = false))
    private lateinit var view: View

    private fun open() {
        compose.mainClock.autoAdvance = false
        compose.setContent {
            view = LocalView.current
            AniLibertyTheme { PlayerContent(ui, tick, NoActions, onBack = {}, onOpenRelease = {}) }
        }
        minutes(0.1)
    }

    private fun minutes(n: Double) {
        Snapshot.sendApplyNotifications()
        compose.mainClock.advanceTimeBy((n * 60_000).toLong())
        compose.runOnIdle { }
    }

    @Test fun staysOnWhilePlaying() {
        open()
        minutes(45.0)
        assertEquals(true, view.keepScreenOn)
    }

    @Test fun unansweredQuestionLetsScreenOff() {
        tick.value = tick.value.copy(isPlaying = false)
        ui = ui.copy(resumeAsk = 300)
        open()
        minutes(29.0)
        assertEquals(true, view.keepScreenOn)
        minutes(2.0)
        assertEquals(false, view.keepScreenOn)
        // ответили — серия идёт, экран снова не гаснет
        ui = ui.copy(resumeAsk = null)
        tick.value = tick.value.copy(isPlaying = true)
        minutes(40.0)
        assertEquals(true, view.keepScreenOn)
    }

    @Test fun pauseLetsScreenOff() {
        tick.value = tick.value.copy(isPlaying = false)
        open()
        minutes(29.0)
        assertEquals(true, view.keepScreenOn)
        minutes(2.0)
        assertEquals(false, view.keepScreenOn)
    }
}
