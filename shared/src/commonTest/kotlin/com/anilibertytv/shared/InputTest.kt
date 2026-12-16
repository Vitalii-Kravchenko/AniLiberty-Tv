package com.anilibertytv.shared

import com.anilibertytv.shared.input.BackspaceRepeat
import com.anilibertytv.shared.input.KeyDef
import com.anilibertytv.shared.input.KeyboardLayout
import com.anilibertytv.shared.input.KeyboardTrailing
import com.anilibertytv.shared.input.Keyboards
import com.anilibertytv.shared.input.SearchHistory
import com.anilibertytv.shared.input.SearchRules
import com.anilibertytv.shared.input.ShiftState
import com.anilibertytv.shared.input.TextInput
import com.anilibertytv.shared.input.VoiceAction
import com.anilibertytv.shared.input.VoiceError
import com.anilibertytv.shared.input.VoicePolicy
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class InputTest {
    @Test fun russianLayoutLikePhysicalKeyboard() {
        val rows = Keyboards.rows(KeyboardLayout.Russian, KeyboardTrailing.Mic)
        assertEquals(5, rows.size)
        assertEquals("1234567890-.", rows[0].keys.joinToString("") { (it as KeyDef.Char).char.toString() })
        assertEquals("йцукенгшщзхъ", rows[1].keys.joinToString("") { (it as KeyDef.Char).char.toString() })
        assertEquals('ё', (rows[1].keys[4] as KeyDef.Char).alt)
        assertEquals("ячсмитьбюё", rows[3].keys.joinToString("") { (it as KeyDef.Char).char.toString() })
        val bottom = rows[4].keys
        assertEquals("ABC", (bottom.first() as KeyDef.Lang).label)
        assertTrue(bottom.last() is KeyDef.Mic)
        // без голоса 🎤 нет; в формах — «Войти»
        assertFalse(Keyboards.rows(KeyboardLayout.Russian, KeyboardTrailing.None)[4].keys.any { it is KeyDef.Mic })
        assertEquals("Войти", (Keyboards.rows(KeyboardLayout.Latin, KeyboardTrailing.Action("Войти"))[4].keys.last() as KeyDef.Action).label)
    }

    @Test fun latinHasShiftAndSymbolsReturnToPreviousLanguage() {
        val latin = Keyboards.rows(KeyboardLayout.Latin, KeyboardTrailing.Mic)
        assertTrue(latin[3].keys.first() is KeyDef.Shift)
        assertEquals("РУС", (latin[4].keys.first() as KeyDef.Lang).label)
        val sym = Keyboards.rows(KeyboardLayout.Symbols, KeyboardTrailing.Mic, previous = KeyboardLayout.Latin)
        assertEquals("abc", (sym[4].keys[1] as KeyDef.Symbols).label)
        assertEquals("ABC", (sym[4].keys[0] as KeyDef.Lang).label)
    }

    @Test fun shiftOnceThenCaps() {
        var t = TextInput().toggleShift()
        assertEquals(ShiftState.Once, t.shift)
        t = t.type('a').type('b')
        assertEquals("Ab", t.text)
        t = t.toggleShift().toggleShift().type('c').type('d')
        assertEquals("AbCD", t.text)
        assertEquals(ShiftState.Locked, t.shift)
        assertEquals("AbC", t.backspace().text)
        assertEquals("", t.clear().text)
        assertEquals(3, TextInput(maxLength = 3).typeAll("абвгд").text.length)
    }

    @Test fun backspaceAccelerates() {
        assertEquals(1, BackspaceRepeat.charsFor(0, 0))
        assertEquals(1, BackspaceRepeat.charsFor(400, 3))
        assertEquals(2, BackspaceRepeat.charsFor(900, 10))
        assertEquals(3, BackspaceRepeat.charsFor(1500, 20))
        assertEquals(Int.MAX_VALUE, BackspaceRepeat.charsFor(2000, 25))
    }

    @Test fun history() {
        var h = emptyList<String>()
        h = SearchHistory.add(h, "  Блич ")
        h = SearchHistory.add(h, "магическая   битва")
        h = SearchHistory.add(h, "блич")
        h = SearchHistory.add(h, "ф")
        assertEquals(listOf("блич", "магическая битва"), h)
        assertEquals(20, (1..30).fold(emptyList<String>()) { acc, i -> SearchHistory.add(acc, "запрос $i") }.size)
        assertEquals(listOf("магическая битва"), SearchHistory.suggestions(h, "бит"))
        assertEquals(h, SearchHistory.decode(SearchHistory.encode(h)))
        assertFalse(SearchRules.shouldSearch(" а "))
        assertTrue(SearchRules.shouldSearch("ма"))
    }

    @Test fun voiceErrors() {
        val p = VoicePolicy()
        p.onStart()
        assertEquals(VoiceAction.ListenAgain, p.onError(VoicePolicy.classify(7), true))
        assertEquals(VoiceAction.NoMatchPanel, p.onError(VoicePolicy.classify(6), true))
        assertEquals(VoiceAction.UnavailablePanel, p.onError(VoicePolicy.classify(2), true))
        assertEquals(VoiceAction.SystemDialog, p.onError(VoicePolicy.classify(9), true))
        assertEquals(VoiceAction.UnavailablePanel, p.onError(VoicePolicy.classify(12), false))
        p.onStart()
        assertEquals(VoiceAction.RetryLater, p.onError(VoiceError.Busy, true))
        assertEquals(VoiceAction.SystemDialog, p.onError(VoiceError.Busy, true))
        // две неудачи «нет звука» подряд — 🎤 серый; удачная попытка сбрасывает
        assertEquals(VoiceAction.NoSoundPanel, p.onError(VoiceError.NoSound, true))
        assertFalse(p.micDimmed)
        p.onError(VoicePolicy.classify(3), true)
        assertTrue(p.micDimmed)
        p.onSuccess()
        assertFalse(p.micDimmed)
    }
}
