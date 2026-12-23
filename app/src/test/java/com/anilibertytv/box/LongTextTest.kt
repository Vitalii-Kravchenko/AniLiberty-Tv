package com.anilibertytv.box

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.unit.Density
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.anilibertytv.box.core.designsystem.AniLibertyTheme
import com.anilibertytv.box.core.util.UiState
import com.anilibertytv.box.feature.home.PromoDialog
import com.anilibertytv.box.feature.release.ReleaseContent
import com.anilibertytv.shared.model.PromotionDto
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Длинный текст в окне дочитывается стрелками до конца, а «Закрыть» остаётся под рукой. */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "ru-w960dp-h540dp-land-television-xhdpi")
class LongTextTest {
    @get:Rule val compose = createComposeRule()

    /** Самое длинное описание каталога — 1663 знака («Альдноа.Зеро 2»). */
    private val long = "Война закончилась, но мир не наступил, и герои снова собираются вместе. ".repeat(24).take(1663)

    // окно поверх страницы: фокус есть в обоих, нужен верхний
    private fun focus(): SemanticsNodeInteraction = compose.onAllNodes(isFocused()).onLast()
    private fun words() = focus().fetchSemanticsNode().config.let { c ->
        (c.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text } + c.getOrNull(SemanticsProperties.ContentDescription).orEmpty()).joinToString(" ")
    }
    private fun press(key: Key) { focus().performKeyInput { pressKey(key) }; compose.waitForIdle() }

    /** Листаем ↓ до конца: низ текста должен оказаться внутри окна. */
    private fun readToEnd(name: String) {
        compose.onAllNodes(isRoot()).onLast().captureChecked("build/outputs/roborazzi/long-$name.png")
        fun hidden(): Float {
            val n = compose.onAllNodesWithText("Война закончилась", substring = true).onLast().fetchSemanticsNode()
            return n.positionInRoot.y + n.size.height - n.boundsInRoot.bottom
        }
        val before = hidden()
        assertTrue("текст и так влез, проверять нечего", before > 1f)
        assertEquals("Закрыть", words())
        repeat(30) { press(Key.DirectionDown) }
        assertTrue("не видно ${hidden()} px конца текста (сначала — $before)", hidden() < 1f)
        assertEquals("Закрыть", words())
        repeat(30) { press(Key.DirectionUp) }
        assertEquals("вернулись не к началу", before, hidden(), 1f)
    }

    private fun show(scale: Float = 1f, content: @Composable () -> Unit) {
        compose.setContent {
            val d = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(d.density, scale)) { AniLibertyTheme { content() } }
        }
        compose.waitForIdle()
    }

    @Test fun description() {
        val data = Samples.releaseData.copy(release = Samples.release.copy(description = long))
        show { ReleaseContent(UiState.Content(data), emptyMap(), {}) }
        repeat(6) { if ("Война" !in words()) press(Key.DirectionDown) }
        assertTrue(words(), "Война" in words())
        press(Key.DirectionCenter)
        readToEnd("description")
        press(Key.DirectionCenter)
        assertTrue("окно не закрылось: ${words()}", "Война" in words())
    }

    @Test fun promo() {
        show(1.3f) { PromoDialog(PromotionDto(id = "1", title = "Новости проекта", description = long, url = "https://example.com/a")) {} }
        readToEnd("promo")
    }
}
