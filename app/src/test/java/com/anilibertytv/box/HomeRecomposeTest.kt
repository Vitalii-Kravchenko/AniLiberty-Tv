package com.anilibertytv.box

import androidx.compose.runtime.Composer
import androidx.compose.runtime.CompositionTracer
import androidx.compose.runtime.InternalComposeTracingApi
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.anilibertytv.box.core.designsystem.AniLibertyTheme
import com.anilibertytv.box.navigation.AppScaffold
import com.anilibertytv.box.core.util.UiState
import com.anilibertytv.box.feature.home.HomeContent
import com.anilibertytv.box.navigation.RailItem
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * Главная без лишней работы (жалоба с приставки: ничего не нажимают, а счётчик ривков растёт).
 * Слайд меняется сам каждые 8 с, фокус ходит по карточкам — перестраиваться должны только hero и
 * сами карточки, а не все ряды экрана. Считаем вызовы composable через трассировку Compose.
 */
@OptIn(InternalComposeTracingApi::class, ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "ru-w960dp-h540dp-land-television-xhdpi")
class HomeRecomposeTest {
    @get:Rule val compose = createComposeRule()

    private val calls = java.util.Collections.synchronizedList(ArrayList<String>())

    @After fun stop() = Composer.setTracer(object : CompositionTracer {
        override fun traceEventStart(key: Int, dirty1: Int, dirty2: Int, info: String) = Unit
        override fun traceEventEnd() = Unit
        override fun isTraceInProgress() = false
    })

    private fun trace() = Composer.setTracer(object : CompositionTracer {
        override fun traceEventStart(key: Int, dirty1: Int, dirty2: Int, info: String) { calls += info }
        override fun traceEventEnd() = Unit
        override fun isTraceInProgress() = true
    })

    private fun count(name: String) = calls.count { it.contains(".$name (") }

    private fun key(k: Key) {
        calls.clear()
        compose.onAllNodes(isRoot()).onLast().performKeyInput { pressKey(k) }
        compose.mainClock.advanceTimeBy(1_500)
        compose.waitForIdle()
    }

    @Test fun onlyWhatChangedIsRebuilt() {
        trace()
        compose.setContent {
            AniLibertyTheme { AppScaffold(RailItem.Home, {}) { HomeContent(UiState.Content(Samples.home), emptyList(), false, {}) } }
        }
        compose.mainClock.advanceTimeBy(2_000)
        compose.waitForIdle()
        assertTrue("карточек на экране: ${count("PosterCard")}", count("PosterCard") >= 8)

        // автосмена слайда: карточки рядов не трогаем (раньше перестраивались все, 968 вызовов вместо 184)
        calls.clear()
        compose.mainClock.advanceTimeBy(8_500)
        compose.waitForIdle()
        assertTrue("слайд не сменился", count("HeroLines") > 0)
        assertEquals("карточки при смене слайда", 0, count("PosterCard"))
        assertTrue("смена слайда: ${calls.size} вызовов", calls.size < 400)

        // → по ряду: только прежняя карточка, новая и та, что собирается заранее
        key(Key.DirectionDown)
        key(Key.DirectionRight)
        key(Key.DirectionRight)
        assertTrue("карточек за один шаг: ${count("PosterCard")}", count("PosterCard") in 1..4)
    }
}
