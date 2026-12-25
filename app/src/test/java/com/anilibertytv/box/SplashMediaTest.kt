package com.anilibertytv.box

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.anilibertytv.box.core.designsystem.AniLibertyTheme
import com.anilibertytv.box.feature.splash.SplashOverlay
import com.anilibertytv.box.navigation.AppScaffold
import com.anilibertytv.box.navigation.RailItem
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Кадры заставки для анимации на странице репозитория (README): 31 кадр в секунду, 1080p, по
 * часам Compose — ровно так, как заставка идёт на приставке, без рывков эмулятора.
 * Обычной проверкой не запускается: только с ANILIBERTY_MEDIA=1, кадры — build/outputs/media/.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "ru-w960dp-h540dp-land-television-xhdpi")
class SplashMediaTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun splashFrames() {
        assumeTrue(System.getenv("ANILIBERTY_MEDIA") == "1")
        var badge by mutableStateOf<Rect?>(null)
        var done by mutableStateOf(false)
        compose.mainClock.autoAdvance = false
        compose.setContent {
            AniLibertyTheme {
                AppScaffold(RailItem.Home, {}, onLogoPlaced = { badge = it }, logoHidden = !done) {
                    Box(Modifier.fillMaxSize())
                }
                SplashOverlay(ready = true, target = badge, onFinished = { done = true })
            }
        }
        for (i in 0..115) {
            compose.onRoot().captureRoboImage("build/outputs/media/splash-${i.toString().padStart(3, '0')}.png")
            compose.mainClock.advanceTimeBy(32)
        }
    }
}
