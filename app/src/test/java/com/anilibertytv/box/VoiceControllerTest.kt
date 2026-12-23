package com.anilibertytv.box

import android.Manifest
import android.app.Application
import android.content.ComponentName
import android.content.IntentFilter
import android.os.Bundle
import android.os.Looper
import android.speech.RecognitionService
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
        assertEquals(listOf("наруто"), heard)
        assertEquals(VoiceUi.Idle, voice.ui)
    }

    @Test fun silenceShowsPanel() {
        startListening()
        pass(VoicePolicy.NO_SOUND_MS + 100)
        assertEquals(VoiceUi.Panel(VoicePanel.NoSound), voice.ui)
    }

    @Test fun leavingAppStopsListening() {
        startListening()
        voice.onStop()
        assertEquals(VoiceUi.Idle, voice.ui)
    }
}
