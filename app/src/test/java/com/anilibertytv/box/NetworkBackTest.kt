package com.anilibertytv.box

import android.net.ConnectivityManager
import android.net.NetworkCapabilities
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
import org.junit.Assert.assertTrue
import org.robolectric.shadows.ShadowNetworkCapabilities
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
        // список слушателей общий на все тесты: свой туда добавляет и загрузчик серий, который ждёт сеть в фоне
        val others = callbacks.toSet()
        compose.setContent {
            AniLibertyTheme { HomeContent(UiState.Content(home), emptyList(), false, { loads++; home = home.copy(offline = false) }) }
        }
        compose.onNodeWithText("Нет соединения · сохранённая версия").assertExists()
        assertEquals("сети нет — сами не дёргаем", 0, loads)
        val own = callbacks - others
        assertTrue("плашка есть — за сетью следим", own.isNotEmpty())
        networkBack()
        assertEquals(1, loads)
        compose.onNodeWithText("Нет соединения · сохранённая версия").assertDoesNotExist()
        assertEquals("плашки нет — за сетью больше не следим", 0, callbacks.count { it in own })
    }

    private fun wifiOn() {
        val cm = compose.activity.getSystemService(ConnectivityManager::class.java)
        val caps = ShadowNetworkCapabilities.newInstance()
        shadowOf(caps).addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        shadowOf(caps).addCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
        shadowOf(cm).setNetworkCapabilities(cm.activeNetwork, caps)
    }

    private fun wait(sec: Int) { compose.mainClock.advanceTimeBy(sec * 1_000L); compose.waitForIdle() }

    /** Интернет есть, а сайт лежит (23.12.2026, ошибка 520): так и пишем и пробуем сами — всё реже. */
    @Test fun siteIsDown() {
        wifiOn()
        var loads = 0
        compose.setContent { AniLibertyTheme { ErrorState("Каталог не загрузился", "Проверьте интернет", { loads++ }, details = "Все зеркала недоступны: https://a.top") } }
        compose.onNodeWithText("Интернет есть, но сайт AniLiberty сейчас не отвечает. Мы попробуем ещё раз сами.").assertExists()
        compose.onNodeWithText("Проверьте интернет").assertDoesNotExist()
        wait(25); assertEquals(0, loads)
        wait(10); assertEquals("через 30 с", 1, loads)
        wait(50); assertEquals(1, loads)
        wait(10); assertEquals("ещё через минуту", 2, loads)
        wait(600); assertTrue("за 10 минут $loads", loads in 4..6)
    }

    /** Ошибка не от зеркал («не найдено») — повторять незачем. */
    @Test fun otherErrorWaitsForViewer() {
        wifiOn()
        var loads = 0
        compose.setContent { AniLibertyTheme { ErrorState("Не удалось открыть релиз", "Проверьте интернет", { loads++ }, details = "404") } }
        compose.onNodeWithText("Проверьте интернет").assertExists()
        wait(600)
        assertEquals(0, loads)
    }

    /** Сайт ожил — плашка уходит сама, хотя сеть никуда не пропадала. */
    @Test fun badgeWhenSiteIsDown() {
        wifiOn()
        var home by mutableStateOf(Samples.home.copy(offline = true))
        compose.setContent { AniLibertyTheme { HomeContent(UiState.Content(home), emptyList(), false, { home = home.copy(offline = false) }) } }
        compose.onNodeWithText("Сайт не отвечает · сохранённая версия").assertExists()
        wait(35)
        compose.onNodeWithText("Сайт не отвечает · сохранённая версия").assertDoesNotExist()
    }

    /** Интернета нет — сами не дёргаем: ждём сеть. */
    @Test fun noInternetNoRetries() {
        var loads = 0
        compose.setContent { AniLibertyTheme { ErrorState("Каталог не загрузился", "Проверьте интернет", { loads++ }, details = "Все зеркала недоступны: https://a.top") } }
        compose.onNodeWithText("Проверьте интернет").assertExists()
        wait(600)
        assertEquals(0, loads)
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
