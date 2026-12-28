package com.anilibertytv.box

import android.net.ConnectivityManager
import androidx.compose.ui.test.onNodeWithText
import com.anilibertytv.box.feature.player.Problem
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowNetwork
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.anilibertytv.box.core.designsystem.AniLibertyTheme
import com.anilibertytv.box.feature.player.PLAYER_ROOT_TAG
import com.anilibertytv.box.feature.player.PlayerActions
import com.anilibertytv.box.feature.player.PlayerContent
import com.anilibertytv.box.feature.player.PlayerUi
import com.anilibertytv.box.feature.player.Tick
import com.anilibertytv.shared.player.PlaybackRules
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Пульт в плеере по таблице PLAN §2.2. */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "ru-w960dp-h540dp-land-television-xhdpi")
class PlayerKeysTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private class Recorder : PlayerActions {
        val calls = mutableListOf<String>()
        override fun pause() { calls += "pause" }
        override fun togglePlay() { calls += "toggle" }
        override fun seekBy(deltaSec: Int) { calls += "seek$deltaSec" }
        override fun skip() { calls += "skip" }
        override fun dismissNext() { calls += "dismissNext" }
        override fun playNext() { calls += "next" }
        override fun commitSeek() { calls += "commit" }
        override fun cancelScrub() { cancels++ }
        var cancels = 0
        override fun retry() { calls += "retry" }
    }

    private val tick = mutableStateOf(Tick(positionMs = 300_000, durationMs = 1_542_000, isPlaying = true, buffering = false))
    private val actions = Recorder()
    private var backs = 0

    private fun start(ui: PlayerUi = Samples.player) {
        compose.setContent {
            AniLibertyTheme { PlayerContent(ui, tick, actions, onBack = { backs++ }, onOpenRelease = {}) }
        }
        compose.mainClock.advanceTimeBy(500)
    }

    private fun press(key: Key) {
        compose.onRoot().performKeyInput { pressKey(key) }
        compose.waitForIdle() // нажатие доходит до экрана и тогда, когда часы стоят
        compose.mainClock.advanceTimeBy(300)
    }

    private fun back() {
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.mainClock.advanceTimeBy(300)
    }

    @Test fun okPausesAndShowsControlsWithFocusOnPlay() {
        start()
        press(Key.DirectionCenter)
        assertEquals(listOf("pause"), actions.calls)
        compose.onNode(isFocused() and hasContentDescription("Пауза")).assertExists()
    }

    /** Сети нет совсем: говорим об этом, качество ниже не предлагаем; сеть вернулась — серия продолжается сама. */
    @Test fun offlineIsExplainedAndRecovers() {
        start(Samples.player.copy(problem = Problem.Playback("ERROR_CODE_IO_NETWORK_CONNECTION_FAILED", offline = true)))
        compose.onNodeWithText("Нет интернета").assertExists()
        compose.onNodeWithText("Включить в", substring = true).assertDoesNotExist()
        compose.onNode(isFocused() and hasText("Повторить")).assertExists()
        assertEquals(emptyList<String>(), actions.calls)
        val cm = compose.activity.getSystemService(ConnectivityManager::class.java)
        compose.runOnIdle { shadowOf(cm).networkCallbacks.toList().forEach { it.onAvailable(ShadowNetwork.newInstance(77)) } }
        compose.mainClock.advanceTimeBy(1_500)
        compose.waitForIdle()
        assertEquals(listOf("retry"), actions.calls)
    }

    /** Интернет есть, а сайт лежит: не «проверьте соединение», и серия откроется сама. */
    @Test fun siteDownIsExplainedAndRetried() {
        val cm = compose.activity.getSystemService(ConnectivityManager::class.java)
        val caps = org.robolectric.shadows.ShadowNetworkCapabilities.newInstance()
        shadowOf(caps).addCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET)
        shadowOf(caps).addCapability(android.net.NetworkCapabilities.NET_CAPABILITY_VALIDATED)
        shadowOf(cm).setNetworkCapabilities(cm.activeNetwork, caps)
        start(Samples.player.copy(release = null, problem = Problem.Load("Все зеркала недоступны: https://a.top")))
        compose.onNodeWithText("Интернет есть, но сайт AniLiberty", substring = true).assertExists()
        compose.onNodeWithText("Проверьте соединение", substring = true).assertDoesNotExist()
        compose.onNode(isFocused() and hasText("Повторить")).assertExists()
        assertEquals(emptyList<String>(), actions.calls)
        compose.mainClock.advanceTimeBy(32_000)
        compose.waitForIdle()
        assertEquals(listOf("retry"), actions.calls)
        compose.onNode(isFocused() and hasText("Повторить")).assertExists()
    }

    private fun hold(key: Key) {
        compose.onRoot().performKeyInput { keyDown(key); advanceEventTime(1_200); keyUp(key) }
        compose.mainClock.advanceTimeBy(300)
    }

    /** Кнопку придержали: пауза — одна, а ⏭ не проскакивает серии. */
    @Test fun heldButtonsActOnce() {
        start()
        press(Key.DirectionUp)
        press(Key.DirectionUp)
        compose.onNode(isFocused() and hasContentDescription("Полоса перемотки")).assertExists()
        hold(Key.DirectionCenter)
        assertEquals(listOf("toggle"), actions.calls)
        hold(Key.MediaPlayPause)
        assertEquals(listOf("toggle", "toggle"), actions.calls)
        hold(Key.MediaNext)
        assertEquals(listOf("toggle", "toggle", "next"), actions.calls)
    }

    /** ← сразу после открытия панели: она ещё выезжает, но фокус из неё не уходит. */
    @Test fun leftWhilePanelSlidesInKeepsFocus() {
        start()
        press(Key.DirectionUp)
        compose.onNode(hasContentDescription("Формат кадра")).requestFocus()
        compose.mainClock.advanceTimeBy(100)
        for (wait in listOf(20L, 60L, 120L, 200L)) {
            compose.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }
            compose.mainClock.advanceTimeBy(wait)
            press(Key.DirectionLeft)
            compose.mainClock.advanceTimeBy(500)
            press(Key.DirectionDown)
            compose.onNode(isFocused() and hasText("Заполнить экран")).assertExists()
            back()
            compose.mainClock.advanceTimeBy(500)
            compose.onNode(isFocused() and hasContentDescription("Формат кадра")).assertExists()
        }
    }

    /** Сеть пропала, пока открыта панель: после «Повторить» пульт снова управляет плеером. */
    @Test fun problemClosesPanel() {
        var ui by mutableStateOf(Samples.player)
        compose.setContent { AniLibertyTheme { PlayerContent(ui, tick, actions, onBack = { backs++ }, onOpenRelease = {}) } }
        compose.mainClock.advanceTimeBy(500)
        press(Key.DirectionUp)
        compose.onNode(hasContentDescription("Формат кадра")).requestFocus()
        press(Key.DirectionCenter)
        compose.mainClock.advanceTimeBy(500)
        ui = ui.copy(problem = Problem.Playback("ERROR", offline = true))
        compose.mainClock.advanceTimeBy(1_000)
        compose.onNode(isFocused() and hasText("Повторить")).assertExists()
        ui = ui.copy(problem = null)
        compose.mainClock.advanceTimeBy(1_000)
        actions.calls.clear()
        press(Key.DirectionCenter)
        assertEquals(listOf("pause"), actions.calls)
        compose.onNode(isFocused() and hasContentDescription("Пауза")).assertExists()
    }

    /** Жалоба с приставки: OK после перемотки на одной полосе ставил паузу и открывал управление. */
    @Test fun okAfterMiniSeekOnlyConfirms() {
        start()
        press(Key.DirectionRight)
        press(Key.DirectionCenter)
        assertEquals(listOf("seek10"), actions.calls)
        compose.onNode(hasContentDescription("Пауза"), useUnmergedTree = true).assertDoesNotExist()
        // дальше OK — как обычно: пауза и управление
        compose.mainClock.advanceTimeBy(2_000)
        press(Key.DirectionCenter)
        assertEquals(listOf("seek10", "pause"), actions.calls)
    }

    /** Перемотка без меню ждёт 1,5 с: OK и открытое меню применяют её сразу, «Назад» отменяет. */
    @Test fun miniSeekWaitsForOkMenuOrBack() {
        start()
        fun seek() { press(Key.DirectionRight); tick.value = tick.value.copy(targetMs = 310_000); compose.mainClock.advanceTimeBy(100) }
        fun applied() { tick.value = tick.value.copy(targetMs = null); compose.mainClock.advanceTimeBy(2_000) }
        seek(); press(Key.DirectionCenter)
        assertEquals(listOf("seek10", "commit"), actions.calls)
        applied()
        // карточка «Далее» появилась, пока ждали: «Назад» — про перемотку, а не про карточку
        seek(); tick.value = tick.value.copy(nextCard = true); compose.mainClock.advanceTimeBy(300)
        val before = actions.cancels
        back()
        assertEquals(before + 1, actions.cancels)
        assertTrue(actions.calls.toString(), "dismissNext" !in actions.calls)
        tick.value = tick.value.copy(nextCard = false); applied()
        actions.calls.clear()
        seek(); press(Key.DirectionUp)
        assertEquals(listOf("seek10", "commit"), actions.calls)
        compose.onNode(isFocused() and hasContentDescription("Пауза")).assertExists()
    }

    /** Жалоба с приставки: перемотка в эндинг и OK запускали следующую серию (карточка забирала фокус). */
    @Test fun okAfterMiniSeekIntoEndingDoesNotPlayNext() {
        start()
        compose.mainClock.autoAdvance = false // иначе тест сам дождётся конца отсчёта карточки
        press(Key.DirectionRight)
        tick.value = tick.value.copy(positionMs = 1_420_000, nextCard = true)
        compose.mainClock.advanceTimeBy(300)
        press(Key.DirectionCenter)
        assertTrue("next" !in actions.calls)
    }

    /** Жалоба с приставки: после «Отмена» на карточке следующей серии управление не отвечало на пульт. */
    @Test fun cancelNextWithControlsKeepsFocus() {
        start()
        press(Key.DirectionUp)
        // на паузе управление само не скрывается: проверяем именно видимое управление
        tick.value = tick.value.copy(positionMs = 1_420_000, nextCard = true, isPlaying = false)
        compose.mainClock.advanceTimeBy(300)
        compose.onNode(isFocused() and hasText("Смотреть сейчас")).assertExists()
        press(Key.DirectionRight)
        compose.onNode(isFocused() and hasText("Отмена")).assertExists()
        press(Key.DirectionCenter)
        assertTrue("dismissNext" in actions.calls)
        tick.value = tick.value.copy(nextCard = false)
        compose.mainClock.advanceTimeBy(300)
        compose.onNode(isFocused() and hasContentDescription("Смотреть")).assertExists()
        press(Key.DirectionCenter)
        assertTrue("toggle" in actions.calls)
    }

    /**
     * Жалоба с приставки: перемотка на полосе меню в эндинг и OK — карточка мелькала, и сам
     * включался следующий эпизод: отпускание того же OK нажимало «Смотреть сейчас».
     */
    @Test fun okUpAfterScrubDoesNotPressNext() {
        start()
        press(Key.DirectionUp)
        press(Key.DirectionUp)
        tick.value = tick.value.copy(targetMs = 1_420_000)
        compose.mainClock.advanceTimeBy(100)
        compose.onRoot().performKeyInput { keyDown(Key.DirectionCenter) }
        assertEquals(listOf("commit"), actions.calls)
        compose.mainClock.autoAdvance = false // иначе тест сам дождётся конца отсчёта карточки
        tick.value = tick.value.copy(targetMs = null, positionMs = 1_420_000, nextCard = true)
        compose.mainClock.advanceTimeBy(300)
        compose.onRoot().performKeyInput { keyUp(Key.DirectionCenter) }
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(300)
        assertTrue(actions.calls.toString(), "next" !in actions.calls)
        compose.onNode(isFocused() and hasText("Смотреть сейчас")).assertExists()
    }

    /** Кнопка с фокусом пропала (смена серии): фокус возвращается на «Пауза», пульт работает. */
    @Test fun focusReturnsWhenCardGoesAway() {
        start()
        press(Key.DirectionUp)
        tick.value = tick.value.copy(positionMs = 1_420_000, nextCard = true, isPlaying = false)
        compose.mainClock.advanceTimeBy(300)
        compose.onNode(isFocused() and hasText("Смотреть сейчас")).assertExists()
        tick.value = tick.value.copy(positionMs = 0, nextCard = false)
        compose.mainClock.advanceTimeBy(600)
        compose.onNode(isFocused() and hasContentDescription("Смотреть")).assertExists()
    }

    @Test fun arrowsSeekWhileHidden() {
        start()
        press(Key.DirectionLeft)
        press(Key.DirectionRight)
        press(Key.DirectionRight)
        assertEquals(listOf("seek-10", "seek10", "seek10"), actions.calls)
        // интерфейс не открылся: кнопок нет
        compose.onNode(hasContentDescription("Пауза"), useUnmergedTree = true).assertDoesNotExist()
    }

    /** ↓ показывает интерфейс с фокусом на «Пауза» (просили на приставке), как ↑. */
    @Test fun downFocusesPause() {
        start()
        press(Key.DirectionDown)
        compose.mainClock.advanceTimeBy(400)
        compose.onNode(hasText("О релизе")).assertDoesNotExist()
        compose.onNode(isFocused() and hasContentDescription("Пауза")).assertExists()
        press(Key.DirectionCenter)
        assertEquals(listOf("toggle"), actions.calls)
    }

    @Test fun okReleaseDoesNotResume() {
        start()
        compose.onRoot().performKeyInput { keyDown(Key.DirectionCenter) }
        compose.mainClock.advanceTimeBy(150)
        tick.value = tick.value.copy(isPlaying = false)
        compose.mainClock.advanceTimeBy(150)
        compose.onRoot().performKeyInput { keyUp(Key.DirectionCenter) }
        compose.mainClock.advanceTimeBy(300)
        assertEquals(listOf("pause"), actions.calls)
    }

    /** Жалоба с приставки: на паузе Назад прятал интерфейс, потом показывал снова и выходил только с третьего раза. */
    @Test fun pausedBackHidesThenExits() {
        tick.value = tick.value.copy(isPlaying = false)
        start()
        press(Key.DirectionUp)
        back()
        compose.onNode(hasContentDescription("Смотреть"), useUnmergedTree = true).assertDoesNotExist()
        assertEquals(0, backs)
        back()
        assertEquals(1, backs)
    }

    @Test fun backShowsThenExits() {
        start()
        back()
        assertEquals(0, backs)
        compose.onNode(hasContentDescription("Пауза"), useUnmergedTree = true).assertExists()
        back()
        assertEquals(1, backs)
    }

    /** Проверка на эмуляторе (42.1): после выбора качества управление скрылось само — ↓ снова его показывает. */
    @Test fun controlsComeBackAfterQualityPick() {
        val ui = mutableStateOf(Samples.player)
        compose.setContent {
            AniLibertyTheme { PlayerContent(ui.value, tick, actions, onBack = { backs++ }, onOpenRelease = {}) }
        }
        compose.mainClock.advanceTimeBy(500)
        press(Key.DirectionDown)
        compose.onNode(hasContentDescription("Пауза")).assertExists()
        repeat(9) { if (compose.onAllNodes(isFocused() and hasText("1080p", substring = true)).fetchSemanticsNodes().isEmpty()) press(Key.DirectionRight) }
        press(Key.DirectionCenter)
        compose.onNodeWithText("Качество").assertExists()
        press(Key.DirectionDown)
        press(Key.DirectionCenter)
        tick.value = tick.value.copy(buffering = true, isPlaying = false)
        compose.mainClock.advanceTimeBy(1_000)
        tick.value = tick.value.copy(buffering = false, isPlaying = true)
        compose.mainClock.advanceTimeBy(6_000)
        compose.onNode(hasContentDescription("Пауза"), useUnmergedTree = true).assertDoesNotExist()
        press(Key.DirectionDown)
        compose.onNode(isFocused() and hasContentDescription("Пауза")).assertExists()
    }

    @Test fun controlsHideAfterFourSeconds() {
        start()
        press(Key.DirectionUp)
        compose.onNode(hasContentDescription("Пауза"), useUnmergedTree = true).assertExists()
        compose.mainClock.advanceTimeBy(4_500)
        compose.onNode(hasContentDescription("Пауза"), useUnmergedTree = true).assertDoesNotExist()
    }

    @Test fun skipButtonTakesFocusAndOkSkips() {
        compose.mainClock.autoAdvance = false // иначе тест сам дождётся конца отсчёта кнопки
        tick.value = tick.value.copy(positionMs = 30_000, segment = PlaybackRules.Segment.Opening)
        start()
        compose.onNode(isFocused() and hasText("Пропустить опенинг")).assertExists()
        press(Key.DirectionCenter)
        assertTrue(actions.calls.toString(), "skip" in actions.calls)
    }

    /**
     * Просьба с приставки: опенинг хочется посмотреть, а кнопка мешает. Через 8 с просмотра она
     * уходит сама, OK снова ставит паузу; меню показывает её опять, и на неё можно перейти.
     */
    @Test fun skipButtonLeavesByItself() {
        compose.mainClock.autoAdvance = false
        // часы стоят, пока их не двинут: сначала изменения доходят до экрана, потом идёт время
        fun pass(ms: Long) { compose.waitForIdle(); compose.mainClock.advanceTimeBy(ms); compose.waitForIdle() }
        tick.value = tick.value.copy(positionMs = 30_000, segment = PlaybackRules.Segment.Opening)
        start()
        val skip = hasText("Пропустить опенинг")
        compose.onNode(isFocused() and skip).assertExists()
        // на паузе отсчёт стоит
        tick.value = tick.value.copy(isPlaying = false)
        pass(20_000)
        compose.onNode(skip).assertExists()
        tick.value = tick.value.copy(isPlaying = true)
        pass(6_000)
        compose.onNode(isFocused() and skip).assertExists()
        pass(3_000)
        compose.onNode(skip).assertDoesNotExist()
        press(Key.DirectionCenter); pass(500)
        assertEquals(listOf("pause"), actions.calls)
        // меню открыто — кнопка снова есть, но фокус себе не забирает
        compose.onNode(isFocused() and hasContentDescription("Пауза")).assertExists()
        compose.onNode(skip).assertExists()
        press(Key.DirectionUp); pass(200)
        press(Key.DirectionUp); pass(200)
        compose.onNode(isFocused() and skip).assertExists()
        press(Key.DirectionCenter); pass(200)
        assertTrue(actions.calls.toString(), "skip" in actions.calls)
        // меню скрылось само — кнопки снова нет
        pass(5_000)
        compose.onNode(skip).assertDoesNotExist()
        compose.onNode(hasContentDescription("Пауза"), useUnmergedTree = true).assertDoesNotExist()
    }

    @Test fun nextCardBackCancels() {
        compose.mainClock.autoAdvance = false // иначе тест сам дождётся конца отсчёта карточки
        tick.value = tick.value.copy(positionMs = 1_420_000, nextCard = true)
        start(Samples.player.copy(episode = Samples.episodes[3]))
        compose.onNode(isFocused() and hasText("Смотреть сейчас")).assertExists()
        back()
        assertEquals(listOf("dismissNext"), actions.calls)
        assertEquals(0, backs)
    }

    /**
     * Жалоба с приставки: пауза → «Плей», меню ещё видно → Назад прятал меню, следующее Назад
     * снова показывало меню, и выйти получалось только с третьего раза.
     */
    @Test fun playingBackHidesThenExits() {
        start()
        press(Key.DirectionUp)
        compose.onNode(hasContentDescription("Пауза"), useUnmergedTree = true).assertExists()
        back()
        compose.onNode(hasContentDescription("Пауза"), useUnmergedTree = true).assertDoesNotExist()
        assertEquals(0, backs)
        back()
        assertEquals(1, backs)
    }

    /** После скрытия меню другая кнопка (перемотка) возвращает защиту: Назад снова сначала показывает меню. */
    @Test fun backAfterOtherKeyShowsControlsFirst() {
        start()
        press(Key.DirectionUp)
        back()
        press(Key.DirectionRight)
        back()
        assertEquals(0, backs)
        compose.onNode(hasContentDescription("Пауза"), useUnmergedTree = true).assertExists()
    }

    /** Жалоба с приставки: на эндинге → с «Смотреть сейчас» уводил фокус на «Пропустить эндинг» под карточкой. */
    @Test fun nextCardOverEndingKeepsFocusInCard() {
        tick.value = tick.value.copy(positionMs = 1_420_000, nextCard = true, segment = PlaybackRules.Segment.Ending)
        start(Samples.player.copy(episode = Samples.episodes[3]))
        compose.onNode(isFocused() and hasText("Смотреть сейчас")).assertExists()
        compose.onNode(hasText("Пропустить эндинг")).assertDoesNotExist()
        press(Key.DirectionRight)
        compose.onNode(isFocused() and hasText("Отмена")).assertExists()
    }

    /**
     * #17, путь с приставки: интерфейс скрыт → ↓ (всё управление) → ↑ на полосу → перемотка в
     * эндинг → OK → «Отмена» или «Смотреть сейчас»: управление оставалось на экране и не отвечало.
     */
    private fun scrubIntoEndingFromFullControls() {
        start()
        press(Key.DirectionDown)
        compose.onNode(isFocused() and hasContentDescription("Пауза")).assertExists()
        press(Key.DirectionUp)
        tick.value = tick.value.copy(targetMs = 1_420_000)
        compose.mainClock.advanceTimeBy(100)
        press(Key.DirectionCenter)
        assertTrue(actions.calls.toString(), "commit" in actions.calls)
        tick.value = tick.value.copy(targetMs = null, positionMs = 1_420_000, nextCard = true, segment = PlaybackRules.Segment.Ending)
        compose.mainClock.advanceTimeBy(300)
        compose.onNode(isFocused() and hasText("Смотреть сейчас")).assertExists()
    }

    private fun assertRemoteWorks() {
        // управление либо видно с фокусом на кнопке, либо скрыто и OK снова его показывает
        compose.mainClock.advanceTimeBy(600)
        val before = actions.calls.size
        press(Key.DirectionCenter)
        compose.mainClock.advanceTimeBy(300)
        assertTrue(actions.calls.toString(), actions.calls.size > before)
        compose.waitForIdle() // нажатие доходит до экрана, и только потом идёт время
        compose.mainClock.advanceTimeBy(6_000)
        press(Key.DirectionLeft)
        press(Key.DirectionRight)
        assertTrue(actions.calls.toString(), actions.calls.size > before + 1)
    }

    @Test fun cancelAfterScrubFromFullControls() {
        scrubIntoEndingFromFullControls()
        press(Key.DirectionRight)
        compose.onNode(isFocused() and hasText("Отмена")).assertExists()
        press(Key.DirectionCenter)
        assertTrue("dismissNext" in actions.calls)
        tick.value = tick.value.copy(nextCard = false)
        assertRemoteWorks()
    }

    @Test fun watchAfterScrubFromFullControls() {
        scrubIntoEndingFromFullControls()
        press(Key.DirectionCenter)
        assertTrue(actions.calls.toString(), "next" in actions.calls)
        tick.value = tick.value.copy(nextCard = false, positionMs = 0, segment = null)
        assertRemoteWorks()
    }

    /** То же, но пользователь читает карточку дольше 4 с: управление успевает скрыться. */
    @Test fun cancelAfterScrubFromFullControlsSlowly() {
        scrubIntoEndingFromFullControls()
        compose.mainClock.advanceTimeBy(5_000)
        press(Key.DirectionRight)
        compose.onNode(isFocused() and hasText("Отмена")).assertExists()
        press(Key.DirectionCenter)
        assertTrue("dismissNext" in actions.calls)
        tick.value = tick.value.copy(nextCard = false)
        assertRemoteWorks()
    }

    /** После OK плеер буферизует место перемотки: isPlaying ненадолго false. */
    @Test fun cancelAfterScrubWithBuffering() {
        start()
        press(Key.DirectionDown)
        press(Key.DirectionUp)
        tick.value = tick.value.copy(targetMs = 1_420_000)
        compose.mainClock.advanceTimeBy(100)
        press(Key.DirectionCenter)
        tick.value = tick.value.copy(targetMs = null, positionMs = 1_420_000, isPlaying = false, buffering = true)
        compose.mainClock.advanceTimeBy(250)
        tick.value = tick.value.copy(nextCard = true, segment = PlaybackRules.Segment.Ending)
        compose.mainClock.advanceTimeBy(250)
        tick.value = tick.value.copy(isPlaying = true, buffering = false)
        compose.mainClock.advanceTimeBy(1_000)
        press(Key.DirectionRight)
        press(Key.DirectionCenter)
        assertTrue("dismissNext" in actions.calls)
        tick.value = tick.value.copy(nextCard = false)
        assertRemoteWorks()
    }

    /**
     * #17 на приставке: кнопка с фокусом исчезла, и система отдала фокус невидимому приёмнику
     * кнопок, хотя управление видно. Меню должно само вернуть фокус и ответить на пульт.
     */
    @Test fun strayFocusOnRootWithControlsRecovers() {
        start()
        press(Key.DirectionUp)
        tick.value = tick.value.copy(isPlaying = false)
        compose.mainClock.advanceTimeBy(300)
        compose.onNodeWithTag(PLAYER_ROOT_TAG).requestFocus()
        compose.mainClock.advanceTimeBy(100)
        // первое же нажатие возвращает фокус на кнопку, следующее работает как обычно
        press(Key.DirectionCenter)
        compose.onNode(isFocused() and hasContentDescription("Смотреть")).assertExists()
        press(Key.DirectionCenter)
        assertTrue(actions.calls.toString(), "toggle" in actions.calls)
    }

    /** Тот же случай без нажатий: запасная проверка сама возвращает фокус. */
    @Test fun strayFocusOnRootWatchdog() {
        start()
        press(Key.DirectionUp)
        tick.value = tick.value.copy(isPlaying = false)
        compose.mainClock.advanceTimeBy(300)
        compose.onNodeWithTag(PLAYER_ROOT_TAG).requestFocus()
        compose.mainClock.advanceTimeBy(900)
        compose.onNode(isFocused() and hasContentDescription("Смотреть")).assertExists()
    }
}
