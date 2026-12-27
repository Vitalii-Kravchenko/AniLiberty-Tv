package com.anilibertytv.box

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.anilibertytv.box.navigation.rememberLinkCover
import com.anilibertytv.shared.link.LinkTarget
import kotlinx.coroutines.CompletableDeferred
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * #24: серия с главного экрана телевизора. Ссылку сразу отмечают обработанной (null), а чёрная
 * заставка должна сойти, когда плеер на экране, — раньше её ожидание отменялось вместе со ссылкой,
 * и экран оставался чёрным со звуком серии.
 */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "ru-w960dp-h540dp-land-television-xhdpi")
class LinkCoverTest {
    @get:Rule val compose = createComposeRule()

    @Test fun coverLeavesAfterLinkHandled() {
        var shown = CompletableDeferred<Unit>()
        var link by mutableStateOf<LinkTarget?>(null)
        lateinit var state: androidx.compose.runtime.State<LinkTarget?>
        fun cover() = state.value != null
        compose.mainClock.autoAdvance = false
        compose.setContent {
            state = rememberLinkCover(link) { shown.await() }
        }
        repeat(2) { round ->
            shown = CompletableDeferred()
            link = LinkTarget.Player(alias = "a$round", episodeId = "e", fromTvHome = true)
            compose.runOnIdle { }; compose.mainClock.advanceTimeBy(48)
            compose.waitForIdle()
            // ссылка обработана — как в AppRoot сразу после navigate
            link = null
            compose.runOnIdle { }; compose.mainClock.advanceTimeBy(48)
            compose.waitForIdle()
            assertTrue("пока плеера нет — экран закрыт (круг $round)", cover())
            shown.complete(Unit)
            compose.mainClock.advanceTimeBy(100)
            compose.waitForIdle()
            assertFalse("плеер на экране — заставка сходит (круг $round)", cover())
        }
    }

    @Test fun coverGivesUp() {
        var link by mutableStateOf<LinkTarget?>(null)
        lateinit var state: androidx.compose.runtime.State<LinkTarget?>
        fun cover() = state.value != null
        compose.mainClock.autoAdvance = false
        compose.setContent {
            state = rememberLinkCover(link) { kotlinx.coroutines.awaitCancellation() }
        }
        link = LinkTarget.Player(alias = "a", episodeId = "e", fromTvHome = true)
        compose.runOnIdle { }; compose.mainClock.advanceTimeBy(48)
        link = null
        compose.mainClock.advanceTimeBy(6_000)
        compose.waitForIdle()
        assertTrue(cover())
        compose.mainClock.advanceTimeBy(2_500)
        compose.waitForIdle()
        assertFalse("не дольше 8 с", cover())
    }
}
