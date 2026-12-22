package com.anilibertytv.box

import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.anilibertytv.box.core.designsystem.AniLibertyTheme
import com.anilibertytv.box.core.designsystem.LocalOverscanPadding
import com.anilibertytv.box.feature.player.PlayerActions
import com.anilibertytv.box.feature.player.PlayerContent
import com.anilibertytv.box.feature.player.PlayerUi
import com.anilibertytv.box.feature.player.Tick
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Жалоба с приставки: «Пауза» стояла не по центру. На первой и последней серии не хватает соседней
 * кнопки, а с крупным текстом её сдвигала правая группа. «Пауза» — ровно посередине экрана всегда.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "ru-w960dp-h540dp-land-television-xhdpi")
class PlayerCenterTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private data class Case(val name: String, val ui: PlayerUi, val font: Float, val overscan: DpSize)

    private var case by mutableStateOf<Case?>(null)
    private val tick = mutableStateOf(Tick(positionMs = 300_000, durationMs = 1_542_000, isPlaying = true, buffering = false))
    private object NoActions : PlayerActions

    private fun check() {
        compose.setContent {
            case?.let { c ->
                key(c.name) {
                    CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, c.font), LocalOverscanPadding provides c.overscan) {
                        AniLibertyTheme { PlayerContent(c.ui, tick, NoActions, onBack = {}, onOpenRelease = {}, initialControls = true) }
                    }
                }
            }
        }
        compose.mainClock.autoAdvance = false
        val eps = Samples.episodes
        val uis = mapOf(
            "первая" to Samples.player.copy(episode = eps.first()),
            "средняя" to Samples.player.copy(episode = eps[4]),
            "последняя" to Samples.player.copy(episode = eps.last()),
            "единственная" to Samples.player.copy(episodes = eps.take(1), episode = eps.first()),
        )
        for ((name, ui) in uis) for (speed in listOf(1f, 1.25f)) for (font in listOf(1f, 1.3f)) for (os in listOf(DpSize.Zero, DpSize(48.dp, 27.dp))) {
            val title = "$name, скорость $speed, текст $font, поля ${os.width}"
            compose.runOnUiThread { case = Case(title, ui.copy(speed = speed), font, os) }
            Snapshot.sendApplyNotifications()
            compose.mainClock.advanceTimeBy(700)
            val root = compose.onRoot().fetchSemanticsNode().boundsInRoot
            fun box(desc: String) = compose.onNode(hasClickAction() and hasContentDescription(desc)).fetchSemanticsNode().boundsInRoot
            val play = box("Пауза")
            assertEquals("$title: «Пауза» не посередине", root.center.x, play.center.x, 1.5f)
            // перемотка — на равном расстоянии по обе стороны, группы не наезжают друг на друга
            val back = box("Назад на 10 секунд"); val fwd = box("Вперёд на 10 секунд")
            assertEquals(title, play.left - back.right, fwd.left - play.right, 1.5f)
            val quality = compose.onNode(hasClickAction() and hasText("1080p")).fetchSemanticsNode().boundsInRoot
            val last = if (ui.next != null) box("Следующий эпизод") else fwd
            assertTrue("$title: правая группа наезжает на центр", quality.left > last.right)
            val list = compose.onNode(hasClickAction() and hasText("Эпизоды")).fetchSemanticsNode().boundsInRoot
            val first = if (ui.previous != null) box("Предыдущий эпизод") else back
            assertTrue("$title: «Эпизоды» наезжают на центр", list.right < first.left)
        }
    }

    @Test fun pauseIsCentered() = check()

    @Config(qualifiers = "ru-w960dp-h540dp-land-television-tvdpi")
    @Test fun pauseIsCentered720p() = check()

    @Config(qualifiers = "ru-w1280dp-h540dp-land-television-xhdpi")
    @Test fun pauseIsCenteredWide() = check()
}
