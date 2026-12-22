package com.anilibertytv.box

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.Density
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.anilibertytv.box.core.designsystem.AniLibertyTheme
import com.anilibertytv.box.core.designsystem.PosterCard
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Проверка по отчётам, 44: с текстом 130% «НОВОЕ» налезало на оценку в углу постера. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "ru-w960dp-h540dp-land-television-xhdpi")
class BadgeFitTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private fun check(fontScale: Float) {
        compose.setContent {
            val d = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(d.density, fontScale)) {
                AniLibertyTheme {
                    Column {
                        PosterCard("А", null, {}, rating = 8.8, isNew = true)
                        PosterCard("Б", null, {}, rating = 9.97, isNew = true)
                        PosterCard("В", null, {}, rating = 8.7, newEpisode = true)
                    }
                }
            }
        }
        compose.waitForIdle()
        val left = compose.onAllNodes(hasText("НОВ", substring = true), useUnmergedTree = true).fetchSemanticsNodes().map { it.boundsInRoot }
        val right = listOf("8.8", "10", "8.7").map { compose.onNode(hasText(it), useUnmergedTree = true).fetchSemanticsNode().boundsInRoot }
        assertTrue("бейджей: ${left.size}", left.size == 3)
        // между текстами — отступ «НОВОЕ» справа (6), отступ оценки слева (6), звезда (12) с промежутком (3) и сам зазор
        left.zip(right).forEach { (a, b) ->
            val gap = (b.left - a.right) / compose.density.density - 27f
            assertTrue("текст ${(fontScale * 100).toInt()}%: между бейджами $gap dp", gap >= 2f)
        }
    }

    @Test fun badgesFitAt100() = check(1f)
    @Test fun badgesFitAt130() = check(1.3f)
}
