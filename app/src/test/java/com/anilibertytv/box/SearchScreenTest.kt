package com.anilibertytv.box

import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.unit.Density
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.anilibertytv.box.core.designsystem.AniLibertyTheme
import com.anilibertytv.box.core.designsystem.KeyboardEvent
import com.anilibertytv.box.core.util.UiState
import com.anilibertytv.box.feature.search.KeyboardState
import com.anilibertytv.box.feature.search.SearchActions
import com.anilibertytv.box.feature.search.SearchContent
import com.anilibertytv.box.feature.search.SearchResults
import com.anilibertytv.box.feature.search.VoiceActions
import com.anilibertytv.box.feature.search.VoicePanel
import com.anilibertytv.box.feature.search.VoiceUi
import com.anilibertytv.box.navigation.AppScaffold
import com.anilibertytv.box.navigation.RailItem
import com.anilibertytv.shared.input.KeyboardLayout
import com.anilibertytv.shared.input.TextInput
import com.anilibertytv.shared.model.ReleaseDto
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Поиск (§4.8, макеты 16–18): своя клавиатура, живые результаты, голос и панель «Не слышно микрофон». */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "ru-w960dp-h540dp-land-television-xhdpi")
class SearchScreenTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val items: List<ReleaseDto> = (Samples.others + Samples.others).take(8).mapIndexed { i, r -> r.copy(id = 700 + i) }
    private val history = listOf("Блич", "Магическая битва", "фрирен")

    private class FakeVoice(override val available: Boolean = true, override val dimmed: Boolean = false) : VoiceActions {
        var started = 0
        override val systemDialogAvailable = true
        override fun start(force: Boolean) { started++ }
        override fun finish() = Unit
        override fun cancel() = Unit
        override fun closePanel() = Unit
        override fun openSystemDialog(withLanguage: Boolean) = Unit
    }

    private fun focused(): String {
        val c = compose.onNode(isFocused()).fetchSemanticsNode().config
        return (c.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text } + c.getOrNull(SemanticsProperties.ContentDescription).orEmpty()).joinToString(" ")
    }

    private val shownHistory by lazy { mutableStateOf(history) }

    /** Показывает экран; возвращает текущий текст запроса. */
    private fun show(
        text: String = "магия",
        fontScale: Float = 1f,
        voiceUi: VoiceUi = VoiceUi.Idle,
        results: SearchResults = SearchResults("магия", items = items),
        voice: VoiceActions = FakeVoice(),
        layout: KeyboardLayout = KeyboardLayout.Russian,
    ): () -> String {
        var current = text
        compose.setContent {
            var input by remember { mutableStateOf(TextInput().typeAll(text)) }
            val actions = remember {
                object : SearchActions {
                    override fun onKey(e: KeyboardEvent) {
                        input = when (e) {
                            is KeyboardEvent.Type -> input.type(e.char)
                            is KeyboardEvent.Backspace -> input.backspace(e.count)
                            KeyboardEvent.Clear -> input.clear()
                            KeyboardEvent.Shift -> input.toggleShift()
                            else -> input
                        }
                        current = input.text
                    }
                    override fun setText(text: String) { input = TextInput().typeAll(text); current = input.text }
                    override fun pick(query: String) = setText(query)
                    override fun open(key: String) = Unit
                    override fun retry() = Unit
                    override fun clearHistory() { shownHistory.value = emptyList() }
                    override fun remember() = Unit
                }
            }
            val d = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(d.density, fontScale)) {
                AniLibertyTheme {
                    AppScaffold(RailItem.Search, {}) {
                        SearchContent(
                            input, KeyboardState(layout, layout), shownHistory.value, results,
                            UiState.Content(items.reversed()), voiceUi, voice, actions,
                        )
                    }
                }
            }
        }
        compose.waitForIdle()
        return { current }
    }

    private fun focusKey(label: String) {
        compose.onAllNodes(hasText(label)).onFirst().requestFocus()
        compose.waitForIdle()
    }

    private fun press(k: Key = Key.DirectionCenter) {
        compose.onNode(isFocused()).performKeyInput { pressKey(k) }
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(300)
    }

    private fun shots(name: String, fontScale: Float = 1f, layout: KeyboardLayout = KeyboardLayout.Russian) {
        show(fontScale = fontScale, layout = layout)
        focusKey(if (layout == KeyboardLayout.Russian) "и" else "i")
        compose.mainClock.advanceTimeBy(400)
        captureScreen("build/outputs/roborazzi/$name.png")
    }

    @Test fun search() = shots("search")
    @Test fun searchFont130() = shots("search-font130", 1.3f)
    @Test fun searchLatin() = shots("search-latin", layout = KeyboardLayout.Latin)

    @Config(qualifiers = "ru-w960dp-h540dp-land-television-tvdpi")
    @Test fun search720p() = shots("search-720p")

    @Config(qualifiers = "ru-w960dp-h540dp-land-television-xxxhdpi")
    @Test fun search4k() = shots("search-4k")

    @Config(qualifiers = "ru-w1260dp-h540dp-land-television-xhdpi")
    @Test fun searchWide() = shots("search-21x9")

    @Test fun popularWithoutQuery() {
        show(text = "", results = SearchResults())
        compose.onNode(hasText("Популярное")).assertExists()
        compose.onNode(hasText("Название аниме")).assertExists()
        captureScreen("build/outputs/roborazzi/search-empty.png")
    }

    @Test fun nothingFound() {
        show(text = "ывапролд", results = SearchResults("ывапролд"))
        compose.onNode(hasText("Ничего не нашли по запросу «ывапролд»")).assertExists()
        captureScreen("build/outputs/roborazzi/search-nothing.png")
    }

    @Test fun typingAndBackspace() {
        val text = show()
        focusKey("к")
        press()
        assertEquals("магияк", text())
        compose.onNode(hasText("магияк")).assertExists()
        compose.onAllNodes(hasContentDescription("Стереть")).onFirst().requestFocus()
        compose.waitForIdle()
        press()
        assertEquals("магия", text())
        // пробел и цифры
        focusKey("пробел")
        press()
        focusKey("2")
        press()
        assertEquals("магия 2", text())
    }

    @Test fun micStartsVoice() {
        val voice = FakeVoice()
        show(voice = voice)
        compose.onAllNodes(hasContentDescription("Голосовой ввод")).onFirst().requestFocus()
        compose.waitForIdle()
        press()
        assertEquals(1, voice.started)
    }

    @Test fun noMicWithoutRecognizer() {
        show(voice = FakeVoice(available = false))
        compose.onNode(hasContentDescription("Голосовой ввод")).assertDoesNotExist()
        compose.onNode(hasContentDescription("Системная клавиатура")).assertExists()
    }

    @Test fun backFromKeyboardGoesToResults() {
        show()
        focusKey("и")
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.waitForIdle()
        assertEquals(true, focused().contains(items.first().name.main))
    }

    /** Фокус после каждого кадра: ни разу не должен уйти в меню слева или потеряться. */
    private fun assertFocusStaysInContent(frames: Int = 12) {
        val rail = listOf("Поиск", "Главная", "Каталог", "Расписание", "Моё", "Жанры", "Настройки", "Войти")
        repeat(frames) {
            compose.mainClock.advanceTimeByFrame()
            val nodes = compose.onAllNodes(isFocused()).fetchSemanticsNodes()
            assertEquals("фокус потерян на кадре $it", true, nodes.isNotEmpty())
            val c = nodes.last().config
            val label = (c.getOrNull(SemanticsProperties.Text).orEmpty().map { t -> t.text } +
                c.getOrNull(SemanticsProperties.ContentDescription).orEmpty()).joinToString(" ")
            assertEquals("фокус в меню на кадре $it: $label", false, label in rail)
        }
    }

    @Test fun systemKeyboardKeepsFocusInContent() {
        show()
        compose.onNode(hasContentDescription("Системная клавиатура")).requestFocus()
        compose.waitForIdle()
        compose.mainClock.autoAdvance = false
        compose.onNode(isFocused()).performKeyInput { pressKey(Key.DirectionCenter) }
        assertFocusStaysInContent()
        compose.onNode(hasText("Печатайте", substring = true)).assertExists()
        // одно «Назад» — снова своя клавиатура, фокус на первой букве, меню не мигает
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        assertFocusStaysInContent()
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
        compose.onNode(hasText("Печатайте", substring = true)).assertDoesNotExist()
        assertEquals(false, compose.onAllNodes(isFocused()).fetchSemanticsNodes().isEmpty())
    }

    @Test fun systemKeyboardBackKeyOnField() {
        show()
        compose.onNode(hasContentDescription("Системная клавиатура")).requestFocus()
        compose.waitForIdle()
        compose.onNode(isFocused()).performKeyInput { pressKey(Key.DirectionCenter) }
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(300)
        // клавиатура уже спрятана: «Назад» приходит в само поле
        compose.onNode(isFocused()).performKeyInput { pressKey(Key.Back) }
        compose.waitForIdle()
        compose.onNode(hasText("Печатайте", substring = true)).assertDoesNotExist()
    }

    @Test fun voiceListening() {
        show(voiceUi = VoiceUi.Listening(partial = "ночь дурака", level = 0.6f))
        compose.mainClock.advanceTimeBy(400)
        compose.onNode(hasText("ночь дурака …")).assertExists()
        captureScreen("build/outputs/roborazzi/search-voice.png")
    }

    @Test fun voiceNoSoundPanel() {
        show(voiceUi = VoiceUi.Panel(VoicePanel.NoSound))
        compose.mainClock.advanceTimeBy(400)
        compose.onNode(hasText("Не слышно микрофон")).assertExists()
        assertEquals("Повторить", focused())
        captureScreen("build/outputs/roborazzi/search-voice-error.png")
    }

    @Test fun voiceNoSoundPanelFont130() {
        show(voiceUi = VoiceUi.Panel(VoicePanel.NoSound), fontScale = 1.3f)
        compose.mainClock.advanceTimeBy(400)
        captureScreen("build/outputs/roborazzi/search-voice-error-font130.png")
    }

    /** «Очистить» в «Недавно искали» исчезает вместе с рядом: фокус — на клавиатуре, а не в меню. */
    @Test fun clearHistoryKeepsFocus() {
        shownHistory.value = history.take(1)
        show()
        compose.onNode(hasText("Очистить")).requestFocus()
        compose.waitForIdle()
        press()
        compose.mainClock.advanceTimeBy(1_000)
        compose.onNode(hasText("Недавно искали")).assertDoesNotExist()
        compose.onNode(hasText("Расписание")).assertDoesNotExist()
        assertEquals("й", focused())
    }
}
