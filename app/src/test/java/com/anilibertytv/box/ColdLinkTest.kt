package com.anilibertytv.box

import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.rememberNavController
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.anilibertytv.box.navigation.HomeRoute
import com.anilibertytv.box.navigation.PlayerRoute
import com.anilibertytv.box.navigation.ReleaseRoute
import com.anilibertytv.box.navigation.LocalShownScreen
import com.anilibertytv.box.navigation.ShownScreen
import com.anilibertytv.box.navigation.openLink
import com.anilibertytv.box.navigation.screen
import com.anilibertytv.box.navigation.openCard
import com.anilibertytv.box.navigation.rememberLinkCover
import com.anilibertytv.shared.link.LinkTarget
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Приложение закрыто полностью, серию включили карточкой с главного экрана ТВ: главная не видна ни в одном кадре. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class ColdLinkTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test fun episode() = homeIsNeverSeen(LinkTarget.Player("a", "e1", startSec = 300, fromTvHome = true), "плеер")
    @Test fun release() = homeIsNeverSeen(LinkTarget.Release("a"), "аниме")

    private fun homeIsNeverSeen(target: LinkTarget, screen: String) {
        var link by mutableStateOf<LinkTarget?>(target)
        val seen = mutableListOf<String>()
        compose.mainClock.autoAdvance = false
        // не через правило: оно дождалось бы конца перехода, а нужны первые кадры
        compose.runOnUiThread { compose.activity.setContent {
            val nav = rememberNavController()
            val shown = remember { ShownScreen() }
            val cover by rememberLinkCover(link) { shown.awaitTop(nav) }
            LaunchedEffect(link) {
                when (val l = link) {
                    is LinkTarget.Player -> nav.openCard(PlayerRoute(l.alias, l.episodeId, startSec = l.startSec, fromTvHome = true))
                    is LinkTarget.Release -> nav.openLink(ReleaseRoute(l.alias))
                    else -> return@LaunchedEffect
                }
                link = null
            }
            fun Modifier.mark(what: String) = drawBehind { seen += what }
            Box(Modifier.fillMaxSize().drawBehind { seen += "|" + if (cover != null || link != null) "закрыто" else "открыто" }) {
                CompositionLocalProvider(LocalShownScreen provides shown) { NavHost(nav, HomeRoute, enterTransition = { EnterTransition.None }, exitTransition = { ExitTransition.None }) {
                    screen<HomeRoute>(nav) { androidx.compose.runtime.SideEffect { seen += "главная" }; Box(Modifier.fillMaxSize().mark("главная")) }
                    screen<ReleaseRoute>(nav) { Box(Modifier.fillMaxSize().mark("аниме")) }
                    screen<PlayerRoute>(nav) { Box(Modifier.fillMaxSize().mark("плеер")) }
                } }
            }
        } }
        repeat(40) {
            compose.mainClock.advanceTimeByFrame()
            compose.runOnUiThread { }
            compose.activity.window.decorView.let { v -> compose.runOnUiThread { v.invalidate(); v.draw(android.graphics.Canvas(android.graphics.Bitmap.createBitmap(200, 200, android.graphics.Bitmap.Config.ARGB_8888))) } }
        }
        println("кадры: $seen")
        assertTrue("экран показан", screen in seen)
        val open = seen.indexOf("|открыто")
        assertTrue("заставка сошла", open >= 0)
        assertEquals("после заставки только он", listOf(screen), seen.drop(open).filter { !it.startsWith("|") }.distinct())
    }
}
