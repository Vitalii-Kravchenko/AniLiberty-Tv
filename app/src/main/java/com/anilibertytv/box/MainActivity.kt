package com.anilibertytv.box

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import com.anilibertytv.box.core.designsystem.AniLibertyTheme
import com.anilibertytv.box.navigation.AppRoot
import dagger.hilt.android.AndroidEntryPoint

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        // системная заставка — пустой тёмный экран; анимированная заставка с логотипом — этап 1
        installSplashScreen()
        super.onCreate(savedInstanceState)
        setContent {
            AniLibertyTheme { AppRoot() }
        }
    }
}
