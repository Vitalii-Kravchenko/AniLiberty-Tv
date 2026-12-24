package com.anilibertytv.box

import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.anilibertytv.box.core.designsystem.AniLibertyTheme
import com.anilibertytv.box.core.util.PagedState
import com.anilibertytv.box.feature.genres.GenreContent
import com.anilibertytv.box.navigation.AppScaffold
import com.anilibertytv.box.navigation.RailItem
import com.anilibertytv.shared.model.NameDto
import com.anilibertytv.shared.model.ReleaseDto
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** Следующая страница сетки не пришла: «Повторить» под последним рядом (случайный пульт с помехами, 0.8.31). */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "ru-w960dp-h540dp-land-television-xhdpi")
class GridMoreErrorTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val many: List<ReleaseDto> = (1..90).map { Samples.release.copy(id = it, alias = "a$it", name = NameDto("Аниме $it")) }
    private var state by mutableStateOf(PagedState(many.take(47), total = 1949, loading = false, error = "нет сети"))
    private var retries = 0

    private fun show() {
        compose.setContent {
            AniLibertyTheme {
                AppScaffold(RailItem.Home, {}) {
                    GenreContent("Драма", state, {}, {}, { retries++; state = state.copy(loading = true, error = null) })
                }
            }
        }
        settle(1_000)
    }

    private fun settle(ms: Long = 700) { compose.waitForIdle(); compose.mainClock.advanceTimeBy(ms); compose.waitForIdle() }

    private fun focused(): String {
        val nodes = compose.onAllNodes(isFocused()).fetchSemanticsNodes()
        assertEquals("фокус — один", 1, nodes.size)
        val n = nodes.single()
        assertTrue("в фокусе и целиком на экране: ${n.boundsInRoot} из ${n.size}", n.boundsInRoot.height > n.size.height - 4)
        return (n.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty() + n.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text }).joinToString(" ")
    }

    private fun toRetry(hold: Boolean) {
        if (hold) compose.onRoot().performKeyInput { keyDown(Key.DirectionDown); advanceEventTime(3_500); keyUp(Key.DirectionDown) }
        else repeat(14) { compose.onRoot().performKeyInput { pressKey(Key.DirectionDown) }; settle(100) }
        settle(2_000)
    }

    @Test fun retryIsSeen() { show(); toRetry(false); assertTrue(focused(), "Повторить" in focused()) }

    @Test fun retryIsSeenAfterHold() { show(); toRetry(true); assertTrue(focused(), "Повторить" in focused()) }

    /** Нажали «Повторить»: кнопка исчезает, а фокус остаётся в сетке, внизу. */
    @Test fun focusStaysAfterRetry() {
        show(); toRetry(false)
        compose.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }; settle(3_000)
        assertEquals(1, retries)
        assertTrue(focused(), "Аниме 4" in focused())
        // снова не вышло, а потом вышло: фокус там же
        val was = focused()
        state = state.copy(loading = false, error = "нет сети"); settle(1_000)
        assertEquals(was, focused())
        state = PagedState(many, total = 1949, loading = false); settle(1_000)
        assertEquals(was, focused())
    }

    /** Кнопка под фокусом исчезла сама. */
    @Test fun focusStaysWhenErrorGoes() {
        show(); toRetry(true)
        state = PagedState(many, total = 1949, loading = false); settle(3_000)
        assertTrue(focused(), "Аниме" in focused())
    }
}
