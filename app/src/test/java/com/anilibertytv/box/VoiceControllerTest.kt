package com.anilibertytv.box

import android.Manifest
import android.app.Application
import android.content.ComponentName
import android.content.IntentFilter
import android.os.Bundle
import android.os.Looper
import android.speech.RecognitionService
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.anilibertytv.box.feature.search.VoiceController
import com.anilibertytv.box.feature.search.VoicePanel
import com.anilibertytv.box.feature.search.VoiceUi
import com.anilibertytv.shared.input.VoicePolicy
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowSpeechRecognizer
import java.time.Duration

/** Голосовой поиск: «Назад» во время речи — конец, что бы распознаватель ни ответил потом. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], application = Application::class)
class VoiceControllerTest {
    private val context = ApplicationProvider.getApplicationContext<Application>()
    private val heard = mutableListOf<String>()
    private val voice by lazy {
        VoiceController(context, CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate), VoicePolicy()).apply { onFinal = { heard += it } }
    }

    @Before fun microphone() {
        shadowOf(context).grantPermissions(Manifest.permission.RECORD_AUDIO)
        val service = ComponentName(context, "test.Recognizer")
        shadowOf(context.packageManager).run {
            addServiceIfNotPresent(service)
            addIntentFilterForService(service, IntentFilter(RecognitionService.SERVICE_INTERFACE))
        }
    }

    private fun pass(ms: Long) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))
    private val recognizer get() = shadowOf(ShadowSpeechRecognizer.getLatestSpeechRecognizer())
    private fun phrase(text: String) = Bundle().apply { putStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION, arrayListOf(text)) }

    private fun startListening() {
        voice.start()
        pass(0)
        assertTrue("${voice.ui}", voice.ui is VoiceUi.Listening)
    }

    @Test fun answerAfterBackIsIgnored() {
        startListening()
        voice.cancel()
        recognizer.triggerOnError(SpeechRecognizer.ERROR_NO_MATCH)
        assertEquals("слушает снова", VoiceUi.Idle, voice.ui)
        recognizer.triggerOnResults(phrase("наруто"))
        assertEquals(emptyList<String>(), heard)
    }

    /** Распознаватель занят — повтор через полсекунды; «Назад» за это время его отменяет. */
    @Test fun backCancelsBusyRetry() {
        startListening()
        recognizer.triggerOnError(SpeechRecognizer.ERROR_RECOGNIZER_BUSY)
        voice.cancel()
        pass(2_000)
        assertEquals(VoiceUi.Idle, voice.ui)
    }

    @Test fun phraseIsHeard() {
        startListening()
        recognizer.triggerOnError(SpeechRecognizer.ERROR_NO_MATCH)
        assertTrue("${voice.ui}", (voice.ui as? VoiceUi.Listening)?.again == true)
        recognizer.triggerOnResults(phrase("наруто"))
        pass(VoicePolicy.SILENCE_MS + 100)
        assertEquals(listOf("наруто"), heard)
        assertEquals(VoiceUi.Idle, voice.ui)
    }

    private val shown get() = (voice.ui as? VoiceUi.Listening)?.partial

    /** Микрофон выключен: распознаватель отпущен, второй раз прослушивание не включали. */
    private fun micIsOff(r: ShadowSpeechRecognizer) = assertTrue("микрофон остался включён", r.isDestroyed)

    /** Google закончил сам: микрофон выключен сразу и больше не включается, фраза ещё секунду на экране. */
    @Test fun googleEndsPhrase() {
        startListening()
        val r = recognizer
        r.triggerOnPartialResults(phrase("магическая"))
        r.triggerOnResults(phrase("магическая"))
        micIsOff(r)
        assertEquals(VoiceUi.Listening(partial = "магическая", done = true), voice.ui)
        pass(VoicePolicy.SHOWN_MS - 100)
        assertEquals("магическая", shown)
        pass(200)
        assertEquals(VoiceUi.Idle, voice.ui)
        assertEquals(listOf("магическая"), heard)
        pass(10_000)
        assertTrue("включился снова", recognizer === r)
    }

    @Test fun windowStaysTwoSecondsAfterPart() {
        startListening()
        val r = recognizer
        r.triggerOnPartialResults(phrase("наруто"))
        r.triggerOnSegmentResults(phrase("наруто"))
        pass(VoicePolicy.SILENCE_MS - 100)
        assertEquals("наруто", shown)
        pass(200)
        assertEquals(VoiceUi.Idle, voice.ui)
        assertEquals(listOf("наруто"), heard)
        micIsOff(r)
    }

    /** Тишину считаем от последнего слова: Google ответил поздно — ждём меньше, но не меньше секунды. */
    @Test fun lateAnswerWaitsLess() {
        startListening()
        recognizer.triggerOnPartialResults(phrase("блич"))
        pass(1_800)
        recognizer.triggerOnSegmentResults(phrase("блич"))
        pass(VoicePolicy.MORE_MIN_MS - 100)
        assertEquals("блич", shown)
        pass(200)
        assertEquals(listOf("блич"), heard)
    }

    @Test fun phraseContinuesAfterPause() {
        startListening()
        val r = recognizer
        r.triggerOnSegmentResults(phrase("магическая"))
        pass(1_500)
        r.triggerOnPartialResults(phrase("битва"))
        assertEquals("магическая битва", shown)
        pass(3_000)
        assertEquals("пока говорят, окно открыто", "магическая битва", shown)
        r.triggerOnSegmentResults(phrase("битва"))
        r.triggerOnEndOfSegmentedSession()
        pass(VoicePolicy.SILENCE_MS + 100)
        assertEquals(listOf("магическая битва"), heard)
        micIsOff(r)
    }

    /** Часть пришла вместе с уже сказанным — слова не повторяются. */
    @Test fun wholePhraseInPart() {
        startListening()
        recognizer.triggerOnSegmentResults(phrase("магическая"))
        recognizer.triggerOnSegmentResults(phrase("Магическая битва"))
        pass(VoicePolicy.SILENCE_MS + 100)
        assertEquals(listOf("Магическая битва"), heard)
    }

    @Test fun errorWhileWaitingKeepsPhrase() {
        for (error in listOf(SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_RECOGNIZER_BUSY, SpeechRecognizer.ERROR_NETWORK)) {
            heard.clear()
            startListening()
            val r = recognizer
            r.triggerOnSegmentResults(phrase("наруто"))
            r.triggerOnError(error)
            micIsOff(r)
            pass(VoicePolicy.SILENCE_MS - 100)
            assertEquals("ошибка $error", "наруто", shown)
            pass(200)
            assertEquals("ошибка $error", listOf("наруто"), heard)
            assertEquals(VoiceUi.Idle, voice.ui)
        }
    }

    /** Связь пропала посреди продолжения: ищем то, что уже на экране. */
    @Test fun errorInContinuationUsesShownText() {
        startListening()
        recognizer.triggerOnSegmentResults(phrase("магическая"))
        recognizer.triggerOnPartialResults(phrase("битва"))
        recognizer.triggerOnError(SpeechRecognizer.ERROR_NETWORK)
        assertEquals(listOf("магическая битва"), heard)
        assertEquals(VoiceUi.Idle, voice.ui)
    }

    @Test fun okDoesNotWait() {
        startListening()
        recognizer.triggerOnSegmentResults(phrase("наруто"))
        voice.finish()
        assertEquals(listOf("наруто"), heard)
        startListening()
        voice.finish()
        recognizer.triggerOnResults(phrase("блич"))
        assertEquals(listOf("наруто", "блич"), heard)
        pass(5_000)
        assertEquals("ответ один", 2, heard.size)
    }

    @Test fun backTurnsMicOff() {
        startListening()
        val r = recognizer
        r.triggerOnSegmentResults(phrase("наруто"))
        voice.cancel()
        micIsOff(r)
        pass(20_000)
        assertEquals(emptyList<String>(), heard)
        assertEquals(VoiceUi.Idle, voice.ui)
    }

    /** Распознаватель перестал отвечать: микрофон не остаётся включённым. */
    @Test fun silentRecognizerIsTurnedOff() {
        startListening()
        val r = recognizer
        r.triggerOnPartialResults(phrase("наруто"))
        pass(VoicePolicy.STUCK_MS + 100)
        assertEquals(listOf("наруто"), heard)
        micIsOff(r)

        startListening()
        val noise = recognizer
        noise.triggerOnRmsChanged(8f)
        pass(VoicePolicy.LISTEN_MS + 100)
        micIsOff(noise)
        recognizer.triggerOnRmsChanged(8f)
        pass(VoicePolicy.LISTEN_MS + 100)
        assertEquals(VoiceUi.Panel(VoicePanel.NoMatch), voice.ui)
        micIsOff(recognizer)
    }

    /** Нажали OK, а ответа нет: берём то, что на экране. */
    @Test fun okWithoutAnswer() {
        startListening()
        recognizer.triggerOnPartialResults(phrase("наруто"))
        voice.finish()
        pass(VoicePolicy.FINISH_MS + 100)
        assertEquals(listOf("наруто"), heard)
        micIsOff(recognizer)
    }

    /** Говорит сам телевизор: окно не остаётся навсегда. */
    @Test fun endlessSpeechEnds() {
        startListening()
        repeat(VoicePolicy.MORE_ROUNDS + 1) { recognizer.triggerOnSegmentResults(phrase("слово $it")) }
        assertEquals(VoiceUi.Idle, voice.ui)
        assertEquals(1, heard.size)
    }

    /** Просим 2 с тишины целым числом и фразу частями; не умеет — просим по-старому, а не показываем ошибку. */
    @Test fun askForSilenceAndParts() {
        startListening()
        val first = recognizer
        val asked = first.lastRecognizerIntent
        assertEquals(2_000, asked.getIntExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 0))
        assertEquals(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, asked.getStringExtra(RecognizerIntent.EXTRA_SEGMENTED_SESSION))
        first.triggerOnError(SpeechRecognizer.ERROR_CLIENT)
        micIsOff(first)
        assertTrue(voice.ui is VoiceUi.Listening)
        assertFalse(recognizer.lastRecognizerIntent.hasExtra(RecognizerIntent.EXTRA_SEGMENTED_SESSION))
    }

    @Test fun silenceShowsPanel() {
        startListening()
        pass(VoicePolicy.NO_SOUND_MS + 100)
        assertEquals(VoiceUi.Panel(VoicePanel.NoSound), voice.ui)
        micIsOff(recognizer)
    }

    @Test fun leavingAppStopsListening() {
        startListening()
        voice.onStop()
        assertEquals(VoiceUi.Idle, voice.ui)
    }
}
