package com.anilibertytv.box

import android.content.Intent
import androidx.activity.ComponentActivity
import androidx.compose.foundation.text.BasicText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.anilibertytv.box.navigation.HomeRoute
import com.anilibertytv.box.navigation.PlayerRoute
import com.anilibertytv.box.navigation.ReleaseRoute
import com.anilibertytv.box.navigation.SearchRoute
import com.anilibertytv.box.navigation.closePlayer
import com.anilibertytv.box.navigation.leavePlayerTo
import com.anilibertytv.box.navigation.openCard
import com.anilibertytv.box.navigation.openLink
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** Серию оставили кнопкой Home и открыли другую ссылку: прежний плеер не остаётся под новым экраном. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class LinkStackTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private lateinit var nav: NavHostController

    private fun at(): String = nav.currentBackStackEntry!!.let { e ->
        when {
            e.destination.hasRoute<PlayerRoute>() -> "плеер ${e.toRoute<PlayerRoute>().startSec}"
            e.destination.hasRoute<ReleaseRoute>() -> "аниме ${e.toRoute<ReleaseRoute>().idOrAlias}"
            e.destination.hasRoute<SearchRoute>() -> "поиск"
            else -> "главная"
        }
    }

    /** Что под экраном: «Назад» до самой главной. */
    private fun stack(): List<String> = compose.runOnUiThread {
        buildList { add(at()); while (at() != "главная" && nav.popBackStack()) add(at()) }
    }

    private fun show() {
        compose.setContent {
            nav = rememberNavController()
            NavHost(nav, HomeRoute) {
                composable<HomeRoute> { BasicText("главная") }
                composable<ReleaseRoute> { BasicText("аниме") }
                composable<PlayerRoute> { BasicText("плеер") }
                composable<SearchRoute> { BasicText("поиск") }
            }
        }
        compose.waitForIdle()
    }

    private fun go(block: NavHostController.() -> Unit) { compose.runOnUiThread { nav.block() }; compose.waitForIdle() }

    @Test fun cardReplacesLeftPlayer() {
        show()
        go { navigate(ReleaseRoute("a")) }
        go { navigate(PlayerRoute("a", "e1", startSec = 300)) }
        go { openCard(PlayerRoute("a", "e1", startSec = 305, fromTvHome = true)) }
        assertEquals(listOf("плеер 305", "аниме a", "главная"), stack())
    }

    @Test fun backFromCardGoesToItsReleaseThenHome() {
        show()
        go { openCard(PlayerRoute("a", "e1", startSec = 305, fromTvHome = true)) }
        assertEquals("приложение было закрыто", listOf("плеер 305", "аниме a", "главная"), stack())
        // в приложении осталось другое: «Назад» всё равно ведёт на аниме с карточки и на главную
        go { navigate(SearchRoute) }
        go { navigate(ReleaseRoute("b")) }
        go { openCard(PlayerRoute("a", "e1", startSec = 306, fromTvHome = true)) }
        // «Смотреть дальше»: следующий сезон со своей страницей
        go { openCard(PlayerRoute("a2", fromTvHome = true)) }
        assertEquals(listOf("плеер -1", "аниме a2", "главная"), stack())
    }

    @Test fun releaseFromPlayerIsNotOpenedTwice() {
        show()
        go { openCard(PlayerRoute("a", "e1", startSec = 305, fromTvHome = true)) }
        go { leavePlayerTo("a") }
        assertEquals(listOf("аниме a", "главная"), stack())
        go { navigate(PlayerRoute("a")) }
        go { leavePlayerTo("a") }
        assertEquals("плеер открыт с главной", listOf("аниме a", "главная"), stack())
    }

    @Test fun releaseLinkAndSearchCloseLeftPlayer() {
        show()
        go { openLink(PlayerRoute("a", "e1", startSec = 300)) }
        go { openLink(ReleaseRoute("b")) }
        assertEquals(listOf("аниме b", "главная"), stack())
        go { navigate(PlayerRoute("a", "e1", startSec = 300)) }
        go { closePlayer(); navigate(SearchRoute) }
        assertEquals(listOf("поиск", "главная"), stack())
        go { closePlayer() }
        assertEquals("нет плеера — нечего закрывать", "главная", at())
    }

    @Test fun recentsDoNotRepeatOldLink() {
        val card = Intent(Intent.ACTION_VIEW)
        assertFalse(fromRecents(card))
        assertTrue(fromRecents(Intent(card).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY)))
    }
}
