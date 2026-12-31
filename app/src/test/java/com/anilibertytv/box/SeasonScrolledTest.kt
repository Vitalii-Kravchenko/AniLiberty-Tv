package com.anilibertytv.box

import android.graphics.Bitmap
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.isFocused
import com.anilibertytv.box.feature.genres.FranchiseContent
import com.anilibertytv.shared.model.FranchiseDto
import com.anilibertytv.shared.model.FranchiseReleaseDto
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertTrue
import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.anilibertytv.box.core.designsystem.AniLibertyTheme
import com.anilibertytv.box.core.designsystem.AnimationMode
import com.anilibertytv.box.core.designsystem.LocalAnimationMode
import com.anilibertytv.box.core.designsystem.LocalCardDecor
import com.anilibertytv.box.core.util.UiState
import com.anilibertytv.box.feature.episodes.EpisodesContent
import com.anilibertytv.box.feature.release.ReleaseContent
import com.anilibertytv.box.feature.seasonal.LocalSeason
import com.anilibertytv.box.feature.seasonal.Season
import com.anilibertytv.box.feature.seasonal.SeasonHost
import com.anilibertytv.box.feature.seasonal.SeasonLook
import com.anilibertytv.box.navigation.AppScaffold
import com.anilibertytv.box.navigation.RailItem
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Страница прокручена, украшение сверху стоит на месте (1.0.1): то, что в фокусе, оно закрывать не должно. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "ru-w960dp-h540dp-land-television-xhdpi")
class SeasonScrolledTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private fun check(name: String, down: Int, up: Int, content: @Composable () -> Unit) {
        val host = SeasonHost(frozenAt = 7.3)
        var on by mutableStateOf(false)
        compose.setContent {
            host.season = if (on) Season.Summer else null
            CompositionLocalProvider(LocalSeason provides host, LocalCardDecor provides null, LocalAnimationMode provides AnimationMode.Off) {
                AniLibertyTheme { AppScaffold(RailItem.Home, {}, season = SeasonLook()) { key(on) { content() } } }
            }
        }
        settle()
        val rest = picture()
        on = true
        settle()
        // в покое страница та же: между верхом и полосой внизу ничего не сдвинулось
        assertArrayEquals("$name: страница сдвинулась", rest.middle(), picture().middle())
        repeat(down) { press(Key.DirectionDown); clear("$name, ↓ ${it + 1}") }
        captureScreen("build/outputs/roborazzi/season/scrolled-$name.png")
        repeat(up) { press(Key.DirectionUp); clear("$name, ↑ ${it + 1}") }
        captureScreen("build/outputs/roborazzi/season/scrolled-$name-up.png")
    }

    /** Ни буквы, ни карточки под украшением, а в фокусе — целиком ниже него. */
    private fun clear(step: String) {
        val top = compose.onAllNodes(isFocused()).fetchSemanticsNodes().minOf { it.boundsInRoot.top }
        assertTrue("$step: фокус на $top", top >= 54f)
        // с 53-й строки и выше — только украшение: оно одно и то же на любой странице и при любой прокрутке
        val now = picture().part(144, 0, 1776, 53)
        garland?.let { assertArrayEquals("$step: под украшением что-то есть", it, now) } ?: run { garland = now }
    }

    private var garland: IntArray? = null
    private fun picture(): Bitmap = compose.onAllNodes(isRoot()).onLast().captureToImage().asAndroidBitmap().copy(Bitmap.Config.ARGB_8888, false)
    private fun Bitmap.part(x: Int, y: Int, w: Int, h: Int) = IntArray(w * h).also { getPixels(it, 0, w, x, y, w, h) }
    private fun Bitmap.middle() = part(144, 120, 1776, 800)
    private fun settle() { compose.waitForIdle(); compose.mainClock.advanceTimeBy(1_500); compose.waitForIdle() }
    private fun press(k: Key) { compose.onAllNodes(isRoot()).onLast().performKeyInput { pressKey(k) }; settle() }

    @Test fun release() = check("release", 5, 5) { ReleaseContent(UiState.Content(Samples.releaseData), Samples.timecodes, {}) }

    @Test fun episodes() {
        val r = Samples.release.copy(episodesTotal = 40, episodes = (1..40).map { Samples.episodes[0].copy(id = "x$it", name = null, ordinal = it.toDouble(), sortOrder = it) })
        check("episodes", 8, 8) { EpisodesContent(UiState.Content(r), emptyMap(), {}, {}, {}, {}) }
    }

    @Test fun franchise() {
        val f = FranchiseDto(id = "f", name = "Серия", releases = (1..30).map { i -> FranchiseReleaseDto(i, i, Samples.release.copy(id = i)) })
        check("franchise", 4, 4) { FranchiseContent(UiState.Content(f), {}, {}) }
    }
}
