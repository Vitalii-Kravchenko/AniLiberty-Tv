package com.anilibertytv.box

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.anilibertytv.box.core.designsystem.AniLibertyTheme
import com.anilibertytv.box.core.designsystem.AnimationMode
import com.anilibertytv.box.core.designsystem.AppColors
import com.anilibertytv.box.core.designsystem.LocalAnimationMode
import com.anilibertytv.box.feature.splash.SplashOverlay
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.math.abs

/**
 * Прогрев заставки (§4.1): в первом кадре все её части рисуются почти прозрачными, чтобы шейдеры
 * и глифы готовились до начала движения. Глазом этот кадр — пустой фон, но рисунок в нём есть
 * (полностью прозрачное Skia пропустила бы, и прогрева бы не было).
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "ru-w960dp-h540dp-land-television-xhdpi")
class SplashWarmTest {
    @get:Rule val compose = createComposeRule()

    @Test fun warmFrameIsInvisibleButDrawn() {
        compose.mainClock.autoAdvance = false
        compose.setContent {
            AniLibertyTheme {
                CompositionLocalProvider(LocalAnimationMode provides AnimationMode.Full) {
                    SplashOverlay(ready = false, target = null, onFinished = {})
                }
            }
        }
        val px = compose.onRoot().captureToImage().toPixelMap()
        val bg = AppColors.Bg.toArgb()
        var maxDiff = 0
        for (y in 0 until px.height step 2) for (x in 0 until px.width step 2) {
            val c = px[x, y].toArgb()
            for (sh in intArrayOf(0, 8, 16)) maxDiff = maxOf(maxDiff, abs((c shr sh and 0xFF) - (bg shr sh and 0xFF)))
        }
        assertTrue("прогрев виден глазом: отличие от фона $maxDiff уровней", maxDiff <= 3)
        assertTrue("в кадре прогрева ничего не нарисовано", maxDiff >= 1)
    }
}
