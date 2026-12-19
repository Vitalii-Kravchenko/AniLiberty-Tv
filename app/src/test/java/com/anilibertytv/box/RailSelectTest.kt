package com.anilibertytv.box

import androidx.compose.ui.test.onFirst

import androidx.compose.ui.test.isFocusable

import androidx.compose.ui.test.hasContentDescription

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.requestFocus
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.anilibertytv.box.core.designsystem.AniLibertyTheme
import com.anilibertytv.box.core.update.UpdateSettings
import com.anilibertytv.box.core.update.UpdateState
import com.anilibertytv.box.core.util.UiState
import com.anilibertytv.box.feature.home.HomeContent
import com.anilibertytv.box.feature.placeholder.PlaceholderScreen
import com.anilibertytv.box.feature.settings.SettingsContent
import com.anilibertytv.box.feature.settings.SettingsSection
import com.anilibertytv.box.feature.update.UpdateActions
import com.anilibertytv.box.navigation.AppScaffold
import com.anilibertytv.box.navigation.LocalPageStart
import com.anilibertytv.box.navigation.PageStart
import com.anilibertytv.box.navigation.RailItem
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * OK на пункте бокового меню (§4.2): меню прячется, фокус встаёт на первый элемент вкладки.
 * Повторный выбор открытой вкладки возвращает её наверх.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "ru-w960dp-h540dp-land-television-xhdpi")
class RailSelectTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private var tab by mutableStateOf(RailItem.Home)
    private var update by mutableStateOf<UpdateState>(UpdateState.Idle)
    private var overlay by mutableStateOf(false)
    private lateinit var focusManager: androidx.compose.ui.focus.FocusManager

    private fun press(key: Key, times: Int = 1) = repeat(times) {
        compose.onRoot().performKeyInput { pressKey(key) }
        compose.waitForIdle()
    }

    /** Текст или описание элемента в фокусе. */
    private fun focused(): String {
        val c = compose.onNode(isFocused()).fetchSemanticsNode().config
        return (c.getOrNull(SemanticsProperties.ContentDescription).orEmpty() + c.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text })
            .joinToString(" ")
    }

    /** Подписи меню видны только в развёрнутом меню. */
    private fun railExpanded() = compose.onAllNodesWithText("Каталог").fetchSemanticsNodes().isNotEmpty()

    private fun start() {
        val pageStart = PageStart()
        compose.setContent {
            AniLibertyTheme {
                CompositionLocalProvider(LocalPageStart provides pageStart) {
                    focusManager = androidx.compose.ui.platform.LocalFocusManager.current
                    AppScaffold(tab, onSelect = { pageStart.request(it); tab = it }, overlayShown = overlay) {
                        when (tab) {
                            RailItem.Home -> HomeContent(UiState.Content(Samples.home), Samples.continueItems, false, {})
                            RailItem.Settings -> SettingsContent(update, UpdateSettings(), true, UpdateActions(check = { update = UpdateState.Checking }), {}, {}, {}, initial = SettingsSection.About)
                            else -> PlaceholderScreen(tab.name, 3)
                        }
                    }
                }
            }
        }
        compose.waitForIdle()
    }

    @Test fun selectMovesFocusToPageStart() {
        start()
        assertEquals("Смотреть", focused())

        // ← в меню, ↓×5 до «Настроек», OK: меню свернулось, фокус на открытом разделе
        press(Key.DirectionLeft)
        assert(focused().startsWith("Главная")) { focused() }
        assert(railExpanded())
        press(Key.DirectionDown, 5)
        assert(focused().startsWith("Настройки")) { focused() }
        press(Key.DirectionCenter)
        assertEquals(RailItem.Settings, tab)
        assert(focused().contains("О приложении")) { focused() }
        assert(!railExpanded())

        // обратно на «Главную»: фокус на «Смотреть» первого слайда
        press(Key.DirectionLeft)
        press(Key.DirectionUp, 5)
        press(Key.DirectionCenter)
        assertEquals(RailItem.Home, tab)
        assertEquals("Смотреть", focused())
        assert(!railExpanded())
    }

    @Test fun reselectSameTabGoesToTop() {
        start()
        // уходим вниз по рядам главной
        press(Key.DirectionDown, 3)
        assert(focused() != "Смотреть") { focused() }
        // ← в меню и OK на той же «Главной»: снова наверх, на «Смотреть»
        press(Key.DirectionLeft)
        assert(railExpanded())
        press(Key.DirectionCenter)
        assertEquals("Смотреть", focused())
        assert(!railExpanded())
    }

    @Test fun emptyTabKeepsFocusInRail() {
        start()
        press(Key.DirectionLeft)
        press(Key.DirectionDown)
        press(Key.DirectionCenter)
        assertEquals(RailItem.Catalog, tab)
        // на заглушке нечего выбрать — фокус остаётся в меню, ничего не ломается
        assert(focused().startsWith("Каталог")) { focused() }
    }

    /** Жалоба с приставки: → из меню в «Настройках» уводил в «Память и кэш». */
    @Test fun rightFromRailOpensCurrentSection() {
        start()
        press(Key.DirectionLeft)
        press(Key.DirectionDown, 5)
        press(Key.DirectionCenter)
        assert(focused().contains("О приложении")) { focused() }
        // в меню и обратно стрелкой →
        press(Key.DirectionLeft)
        assert(railExpanded())
        press(Key.DirectionRight)
        assert(focused().contains("О приложении")) { focused() }
        assertEquals(RailItem.Settings, tab)
    }

    /** Жалоба с приставки: после «Проверить сейчас» фокус улетал в боковое меню. */
    @Test fun checkNowKeepsFocusInCard() {
        start()
        press(Key.DirectionLeft)
        press(Key.DirectionDown, 5)
        press(Key.DirectionCenter)
        compose.onNode(hasText("Проверить сейчас") and hasClickAction()).requestFocus()
        compose.waitForIdle()
        press(Key.DirectionCenter)
        assertEquals(UpdateState.Checking, update)
        assertEquals("Проверяем…", focused())
        compose.runOnUiThread { update = UpdateState.UpToDate(System.currentTimeMillis()) }
        compose.waitForIdle()
        // быстрая проверка не мелькает: «Проверяем…» держится один проход полосы (1,5 с)
        assertEquals("Проверяем…", focused())
        compose.mainClock.advanceTimeBy(1_600)
        compose.waitForIdle()
        assertEquals("Проверить сейчас", focused())
        assert(!railExpanded())
    }

    /**
     * Жалоба с приставки: заставка висела долго, фокус с карточки пропал, OK на заставке —
     * и меню раскрывалось на секунду. Пока заставка на экране, меню фокус не принимает.
     */
    @Test fun saverKeyDoesNotExpandRail() {
        start()
        compose.runOnUiThread { overlay = true }
        compose.waitForIdle()
        compose.runOnUiThread { focusManager.clearFocus(force = true) }
        compose.waitForIdle()
        // Android отдаёт фокус первому, что найдёт слева, — меню. Пока заставка на экране, оно его не берёт
        compose.onAllNodes(hasContentDescription("Главная", substring = true) and isFocusable()).onFirst().requestFocus()
        compose.waitForIdle()
        assert(!railExpanded())
        compose.runOnUiThread { overlay = false }
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(2_000)
        compose.waitForIdle()
        assert(!railExpanded())
        assertEquals("Смотреть", focused())
    }

    /** #38: новое окно (после «Выйти»), экран ещё без фокуса — меню не берёт фокус и не раскрывается. */
    @Test fun freshWindowDoesNotGiveFocusToRail() {
        var ready by mutableStateOf(false)
        compose.setContent {
            AniLibertyTheme {
                AppScaffold(RailItem.Home, onSelect = {}) {
                    if (ready) HomeContent(UiState.Content(Samples.home), Samples.continueItems, false, {})
                }
            }
        }
        compose.waitForIdle()
        // Android отдаёт фокус первому, что найдёт, — меню
        compose.onAllNodes(hasContentDescription("Главная", substring = true) and isFocusable()).onFirst().requestFocus()
        compose.waitForIdle()
        assert(!railExpanded()) { "меню раскрылось в новом окне" }
        compose.runOnUiThread { ready = true }
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(3_500)
        compose.waitForIdle()
        assert(!railExpanded())
        assertEquals("Смотреть", focused())
    }
}
