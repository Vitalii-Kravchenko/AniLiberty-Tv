package com.anilibertytv.box

import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.anilibertytv.box.core.designsystem.AniLibertyTheme
import com.anilibertytv.box.navigation.AppScaffold
import com.anilibertytv.box.navigation.FullBleed
import com.anilibertytv.box.navigation.RailItem
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Плеер растягивается до краёв под меню и «Поля экрана» (с 0.8.3 отступы у области экранов
 * при переходе в плеер не меняются). Проверяем, что внутри NavHost кадр ничем не обрезан:
 * углы и полоса под меню — цвета плеера.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "ru-w960dp-h540dp-land-television-xhdpi")
class FullBleedTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test fun playerCoversWholeScreen() {
        compose.setContent {
            AniLibertyTheme {
                AppScaffold(RailItem.Home, {}, showRail = false, railSpace = true, overscan = 0.05f, edgeToEdge = false) {
                    val nav = rememberNavController()
                    NavHost(nav, startDestination = "player") {
                        composable("player") { FullBleed { Box(Modifier.fillMaxSize().background(Color.Red)) } }
                    }
                }
            }
        }
        compose.waitForIdle()
        val px = compose.onRoot().captureToImage().toPixelMap()
        val red = Color.Red
        listOf(2 to 2, px.width - 3 to 2, 2 to px.height - 3, px.width - 3 to px.height - 3, 60 to px.height / 2, px.width / 2 to 2)
            .forEach { (x, y) -> assertEquals("точка $x,$y не закрыта плеером", red, px[x, y]) }
    }
}
