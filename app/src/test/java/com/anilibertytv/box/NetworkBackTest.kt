package com.anilibertytv.box

import android.net.ConnectivityManager
import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.anilibertytv.box.core.designsystem.AniLibertyTheme
import com.anilibertytv.box.core.util.UiState
import com.anilibertytv.box.feature.common.ErrorState
import com.anilibertytv.box.feature.home.HomeContent
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowNetwork

/** Сеть вернулась, пока на экране плашка «Нет соединения» или ошибка: данные обновляются сами (чек-лист, #47). */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "ru-w960dp-h540dp-land-television-xhdpi")
class NetworkBackTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val callbacks get() = shadowOf(compose.activity.getSystemService(ConnectivityManager::class.java)).networkCallbacks

    /** Как система: новая сеть, секунда на DNS. */
    private fun networkBack(id: Int = 77) {
        compose.runOnIdle { callbacks.toList().forEach { it.onAvailable(ShadowNetwork.newInstance(id)) } }
        compose.mainClock.advanceTimeBy(1_500)
        compose.waitForIdle()
    }

    @Test fun badgeDisappearsItself() {
        var home by mutableStateOf(Samples.home.copy(offline = true))
        var loads = 0
        compose.setContent {
            AniLibertyTheme { HomeContent(UiState.Content(home), emptyList(), false, { loads++; home = home.copy(offline = false) }) }
        }
        compose.onNodeWithText("Нет соединения · сохранённая версия").assertExists()
        assertEquals("сети нет — сами не дёргаем", 0, loads)
        networkBack()
        assertEquals(1, loads)
        compose.onNodeWithText("Нет соединения · сохранённая версия").assertDoesNotExist()
        assertEquals("плашки нет — за сетью больше не следим", 0, callbacks.size)
    }

    @Test fun errorRetriesItself() {
        var loads = 0
        compose.setContent { AniLibertyTheme { ErrorState("Каталог не загрузился", "Проверьте интернет", { loads++ }) } }
        compose.waitForIdle()
        assertEquals(0, loads)
        networkBack()
        assertEquals(1, loads)
        // та же сеть ещё раз — не повод повторять
        networkBack()
        assertEquals(1, loads)
        networkBack(78)
        assertEquals(2, loads)
    }
}
