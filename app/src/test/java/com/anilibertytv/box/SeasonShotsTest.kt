package com.anilibertytv.box

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.Density
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.anilibertytv.box.core.designsystem.AniLibertyTheme
import com.anilibertytv.box.core.designsystem.AnimationMode
import com.anilibertytv.box.core.designsystem.LocalAnimationMode
import com.anilibertytv.box.core.designsystem.LocalCardDecor
import com.anilibertytv.box.core.util.UiState
import com.anilibertytv.box.feature.home.HomeContent
import com.anilibertytv.box.feature.release.ReleaseContent
import com.anilibertytv.box.feature.seasonal.LocalSeason
import com.anilibertytv.box.feature.seasonal.Season
import com.anilibertytv.box.feature.seasonal.SeasonHost
import com.anilibertytv.box.feature.seasonal.SeasonLook
import com.anilibertytv.box.feature.splash.SplashOverlay
import com.anilibertytv.box.navigation.AppScaffold
import com.anilibertytv.box.navigation.RailItem
import com.anilibertytv.box.feature.login.LoginCodeContent
import com.anilibertytv.box.feature.seasonal.SeasonQuestionContent
import com.anilibertytv.box.feature.seasonal.SeasonStage
import com.anilibertytv.box.feature.update.UpdatePermissionScreen
import com.anilibertytv.shared.account.OtpState
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Снимки сезонного оформления (§16): пять видов на разных экранах, режимах «Анимаций» и размерах экрана. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "ru-w960dp-h540dp-land-television-xhdpi")
class SeasonShotsTest {
    @get:Rule val compose = createComposeRule()

    private var current by mutableStateOf<Pair<Int, @Composable () -> Unit>?>(null)
    private var counter = 0

    private fun shot(name: String, season: Season, mode: AnimationMode = AnimationMode.Full, fontScale: Float = 1f, content: @Composable () -> Unit) {
        val first = current == null
        current = ++counter to {
            val host = SeasonHost(frozenAt = 7.3).also { it.season = season; it.calendar = season }
            val d = LocalDensity.current
            CompositionLocalProvider(
                LocalSeason provides host, LocalCardDecor provides host.cards, LocalAnimationMode provides mode,
                LocalDensity provides Density(d.density, fontScale),
            ) { AniLibertyTheme { content() } }
        }
        Snapshot.sendApplyNotifications()
        // часы свои с первого же снимка: иначе заставка успевала доиграть до конца
        compose.mainClock.autoAdvance = false
        if (first) compose.setContent { current?.let { (n, body) -> key(n) { body() } } }
        compose.mainClock.advanceTimeBy(2_600)
        compose.onRoot().captureChecked("build/outputs/roborazzi/season/$name.png")
    }

    private val look = SeasonLook()

    @Test fun home() = Season.entries.forEach { s ->
        shot("home-$s", s) {
            AppScaffold(RailItem.Home, {}, season = look) { HomeContent(UiState.Content(Samples.home), Samples.continueItems, loginHint = false, onRetry = {}) }
        }
    }

    @Test fun splash() = Season.entries.forEach { s ->
        shot("splash-$s", s) { Box(Modifier.fillMaxSize()) { SplashOverlay(ready = false, target = null, onFinished = {}) } }
    }

    @Test fun release() = Season.entries.forEach { s ->
        shot("release-$s", s) {
            AppScaffold(RailItem.Home, {}, season = look) { ReleaseContent(UiState.Content(Samples.releaseData), Samples.timecodes, {}) }
        }
    }

    /** Открытое меню, вход по QR-коду и окно разрешения. */
    @Test fun otherScreens() = Season.entries.forEach { s ->
        shot("menu-$s", s) {
            AppScaffold(RailItem.Home, {}, forceExpanded = true, season = look) { HomeContent(UiState.Content(Samples.home), Samples.continueItems, loginHint = false, onRetry = {}) }
        }
        shot("login-$s", s) {
            AppScaffold(RailItem.Home, {}, showRail = false, season = look) {
                LoginCodeContent(OtpState.Code("482915", 107_000), {})
            }
        }
        shot("permission-$s", s) { SeasonStage(look, Modifier.fillMaxSize()) { UpdatePermissionScreen("1.0.0", {}, {}) } }
    }

    /** «Оставить сезонное оформление?» поверх главной: видно и окно, и само оформление. */
    @Test fun question() {
        for ((name, season, scale) in listOf(Triple("winter", Season.Winter, 1f), Triple("summer", Season.Summer, 1f), Triple("newyear-fs130", Season.NewYear, 1.3f))) {
            shot("question-$name", season, fontScale = scale) {
                AppScaffold(RailItem.Home, {}, season = look) { HomeContent(UiState.Content(Samples.home), Samples.continueItems, loginHint = false, onRetry = {}) }
                SeasonQuestionContent(still = false, {}, {})
            }
        }
        shot("question-still-fs130", Season.Winter, AnimationMode.Off, fontScale = 1.3f) { Box(Modifier.fillMaxSize()) { SeasonQuestionContent(still = true, {}, {}) } }
    }

    /** «Анимации»: в «Упрощённых» летит меньше, в «Выключенных» — ничего, рисунки на местах. */
    @Test fun modes() = Season.entries.forEach { s ->
        for (mode in listOf(AnimationMode.Reduced, AnimationMode.Off)) shot("home-$s-$mode", s, mode) {
            AppScaffold(RailItem.Home, {}, season = look) { HomeContent(UiState.Content(Samples.home), Samples.continueItems, loginHint = false, onRetry = {}) }
        }
    }
}
