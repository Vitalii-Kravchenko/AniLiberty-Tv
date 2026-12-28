package com.anilibertytv.box.feature.search

import android.Manifest
import com.anilibertytv.box.core.datastore.LocalInputPrefs
import com.anilibertytv.box.core.datastore.VoicePref
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.SystemClock
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.anilibertytv.shared.input.VoiceAction
import com.anilibertytv.shared.input.VoiceError
import com.anilibertytv.shared.input.VoicePolicy
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Управление голосом с экрана поиска (в тестах — заглушка). */
interface VoiceActions {
    /** Есть хоть какой-то способ распознать речь; иначе кнопки 🎤 нет вообще. */
    val available: Boolean
    /** 🎤 серый: голос раз за разом не слышит. */
    val dimmed: Boolean
    val systemDialogAvailable: Boolean
    fun start(force: Boolean = false)
    fun finish()
    fun cancel()
    fun closePanel()
    fun openSystemDialog(withLanguage: Boolean = true)
}

/** Что показывает голосовой ввод (макеты 17 и 18). */
sealed interface VoiceUi {
    data object Idle : VoiceUi

    /**
     * Слушаем: [partial] — текст по ходу речи, [level] 0…1 — громкость для колец,
     * [again] — «Не расслышали, скажите ещё раз», [permission] — ждём ответа на запрос микрофона.
     */
    data class Listening(val partial: String = "", val level: Float = 0f, val again: Boolean = false, val permission: Boolean = false) : VoiceUi

    data class Panel(val kind: VoicePanel) : VoiceUi
}

enum class VoicePanel { NoSound, Unavailable, NoMatch, NoPermission }

/**
 * Голосовой ввод (§3.6). Основной путь — `SpeechRecognizer` с микрофоном пульта (ru-RU, текст по
 * ходу речи), запасной — системное окно Google (`RecognizerIntent`, разрешение не нужно).
 * Реакцию на ошибки решает [VoicePolicy]; здесь только связь с Android.
 */
@Stable
class VoiceController internal constructor(
    private val context: Context,
    private val scope: CoroutineScope,
    private val policy: VoicePolicy,
) : VoiceActions {
    var ui by mutableStateOf<VoiceUi>(VoiceUi.Idle)
        private set

    internal var onPartial: (String) -> Unit = {}
    internal var onFinal: (String) -> Unit = {}
    internal var requestPermission: () -> Unit = {}
    internal var launchSystemDialog: (Intent) -> Boolean = { false }

    private val recognitionAvailable = runCatching { SpeechRecognizer.isRecognitionAvailable(context) }.getOrDefault(false)
    override val systemDialogAvailable: Boolean = runCatching {
        context.packageManager.queryIntentActivities(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH), 0).isNotEmpty()
    }.getOrDefault(false)

    /** «Голосовой ввод» из настроек (§7.5). */
    var pref by mutableStateOf(VoicePref.Auto)

    override val available: Boolean get() = when (pref) {
        VoicePref.Off -> false
        VoicePref.SystemOnly -> systemDialogAvailable
        VoicePref.Auto -> recognitionAvailable || systemDialogAvailable
    }

    override val dimmed: Boolean get() = policy.micDimmed

    private var recognizer: SpeechRecognizer? = null
    private var noSound: Job? = null
    private var later: Job? = null
    private var heard = false
    /** Уже распознанное: Google закончил фразу, а мы ещё ждём продолжения ([listenMore]). */
    private var said = ""
    private var more: Job? = null
    private var rounds = 0
    /** Нажали OK: ждать продолжения не нужно. */
    private var finishing = false
    private var lastVoiceAt = 0L

    /**
     * 🎤 или кнопка поиска пульта. [force] — «Повторить» на панели: пробуем, даже если микрофон
     * уже дважды молчал (иначе серый 🎤 сразу открывает панель).
     */
    override fun start(force: Boolean) {
        if (pref == VoicePref.Off) return
        if (pref == VoicePref.SystemOnly) {
            if (systemDialogAvailable) openSystemDialog() else ui = VoiceUi.Panel(VoicePanel.Unavailable)
            return
        }
        policy.onStart()
        if (policy.micDimmed && !force) {
            ui = VoiceUi.Panel(VoicePanel.NoSound)
            return
        }
        if (!recognitionAvailable) {
            if (systemDialogAvailable) openSystemDialog() else ui = VoiceUi.Panel(VoicePanel.Unavailable)
            return
        }
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            ui = VoiceUi.Listening(permission = true)
            requestPermission()
            return
        }
        listen(again = false)
    }

    internal fun onPermissionResult(granted: Boolean) {
        if (granted) listen(again = false) else handle(VoiceError.NoPermission)
    }

    /** OK во время речи — фраза закончена. */
    override fun finish() {
        if (ui !is VoiceUi.Listening) return
        finishing = true
        if (more?.isActive == true) done(said) else runCatching { recognizer?.stopListening() }
    }

    /** Back — отменить. */
    override fun cancel() {
        noSound?.cancel()
        later?.cancel()
        more?.cancel()
        ui = VoiceUi.Idle
        runCatching { recognizer?.cancel() }
    }

    override fun closePanel() {
        ui = VoiceUi.Idle
    }

    /** Системное окно Google. [withLanguage] = false — язык системы (русский не поддерживается). */
    override fun openSystemDialog(withLanguage: Boolean) {
        cancel()
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
        if (withLanguage) intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE, LANGUAGE)
        if (!launchSystemDialog(intent)) ui = VoiceUi.Panel(VoicePanel.Unavailable)
    }

    internal fun onSystemDialogResult(text: String?) {
        if (!text.isNullOrBlank()) {
            policy.onSuccess()
            onFinal(text)
        }
    }

    /** Приложение ушло с экрана: микрофон не держим. Окно разрешения экран не закрывает. */
    internal fun onStop() {
        if ((ui as? VoiceUi.Listening)?.permission == false) cancel()
    }

    internal fun release() {
        noSound?.cancel()
        later?.cancel()
        more?.cancel()
        runCatching { recognizer?.destroy() }
        recognizer = null
    }

    private fun listen(again: Boolean) {
        val r = recognizer ?: runCatching { SpeechRecognizer.createSpeechRecognizer(context) }.getOrNull()?.also {
            it.setRecognitionListener(listener)
            recognizer = it
        }
        if (r == null) {
            handle(VoiceError.Other)
            return
        }
        heard = false
        said = ""
        rounds = 0
        finishing = false
        lastVoiceAt = SystemClock.elapsedRealtime()
        more?.cancel()
        ui = VoiceUi.Listening(again = again)
        runCatching { r.startListening(listenIntent()) }.onFailure {
            handle(VoiceError.Other)
            return
        }
        // за 3 с ни звука — у пульта, похоже, нет микрофона
        noSound?.cancel()
        noSound = scope.launch {
            delay(VoicePolicy.NO_SOUND_MS)
            if (!heard && ui is VoiceUi.Listening) {
                runCatching { r.cancel() }
                handle(VoiceError.NoSound)
            }
        }
    }

    private fun listenIntent() = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE, LANGUAGE)
            .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            .putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
            .putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, VoicePolicy.SILENCE_MS)
            .putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, VoicePolicy.SILENCE_MS)
            .putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, context.packageName)

    /**
     * Google заканчивает фразу сам и нашу просьбу о тишине не всегда слушает: окно закрывалось, едва
     * человек замолчал. Поэтому тишину досчитываем сами, до [VoicePolicy.SILENCE_MS] от последнего
     * звука, и всё это время слушаем: сказали ещё — слова добавятся к запросу.
     */
    private fun listenMore() {
        rounds++
        val quiet = SystemClock.elapsedRealtime() - lastVoiceAt
        waitMore((VoicePolicy.SILENCE_MS - quiet).coerceIn(VoicePolicy.MORE_MIN_MS, VoicePolicy.SILENCE_MS))
        runCatching { recognizer?.startListening(listenIntent()) }
    }

    private fun waitMore(ms: Long) {
        more?.cancel()
        more = scope.launch {
            delay(ms)
            done(said)
        }
    }

    private fun done(text: String) {
        noSound?.cancel()
        later?.cancel()
        ui = VoiceUi.Idle
        runCatching { recognizer?.cancel() }
        onFinal(text)
        more?.cancel()
    }

    private fun joined(text: String) = if (said.isEmpty()) text else "$said $text"

    private fun handle(e: VoiceError) {
        noSound?.cancel()
        when (policy.onError(e, systemDialogAvailable)) {
            VoiceAction.ListenAgain -> listen(again = true)
            VoiceAction.RetryLater -> later = scope.launch {
                delay(VoicePolicy.BUSY_RETRY_MS)
                listen(again = false)
            }
            VoiceAction.SystemDialog -> openSystemDialog(withLanguage = e != VoiceError.Language)
            VoiceAction.NoSoundPanel -> ui = VoiceUi.Panel(VoicePanel.NoSound)
            VoiceAction.NoMatchPanel -> ui = VoiceUi.Panel(VoicePanel.NoMatch)
            VoiceAction.UnavailablePanel -> ui = VoiceUi.Panel(if (e == VoiceError.NoPermission) VoicePanel.NoPermission else VoicePanel.Unavailable)
        }
    }

    private val listener = object : RecognitionListener {
        override fun onReadyForSpeech(params: Bundle?) = Unit
        override fun onBeginningOfSpeech() {
            heard = true
            // заговорили снова — даём время на первое слово; был просто шум — закроется как обычно
            if (more?.isActive == true) waitMore(VoicePolicy.SILENCE_MS)
        }

        override fun onRmsChanged(rmsdB: Float) {
            // −2…10 дБ → 0…1; заметный звук значит, что микрофон есть
            val level = ((rmsdB + 2f) / 12f).coerceIn(0f, 1f)
            if (rmsdB > 4f) {
                heard = true
                if (more?.isActive != true) lastVoiceAt = SystemClock.elapsedRealtime()
            }
            (ui as? VoiceUi.Listening)?.let { ui = it.copy(level = level) }
        }

        override fun onBufferReceived(buffer: ByteArray?) = Unit
        override fun onEndOfSpeech() = Unit
        // после «Назад» распознаватель ещё может ответить: раньше ошибка («не расслышали») включала
        // прослушивание снова, а запоздалая фраза меняла запрос
        override fun onError(error: Int) {
            val now = ui as? VoiceUi.Listening ?: return
            when {
                said.isEmpty() -> handle(VoicePolicy.classify(error))
                // продолжения нет — фраза уже есть, досчитываем тишину; занят — пробуем ещё раз
                more?.isActive == true -> if (VoicePolicy.classify(error) == VoiceError.Busy && later?.isActive != true) {
                    later = scope.launch {
                        delay(VoicePolicy.BUSY_RETRY_MS)
                        if (more?.isActive == true) runCatching { recognizer?.startListening(listenIntent()) }
                    }
                }
                else -> done(now.partial.ifEmpty { said })
            }
        }

        override fun onResults(results: Bundle?) {
            if (ui !is VoiceUi.Listening) return
            noSound?.cancel()
            val text = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.trim()
            if (text.isNullOrEmpty()) {
                if (said.isEmpty()) handle(VoiceError.NoMatch) else if (more?.isActive != true) done(said)
                return
            }
            policy.onSuccess()
            said = joined(text)
            if (finishing || rounds >= VoicePolicy.MORE_ROUNDS) {
                done(said)
                return
            }
            (ui as? VoiceUi.Listening)?.let { ui = it.copy(partial = said, again = false, level = 0f) }
            onPartial(said)
            listenMore()
        }

        override fun onPartialResults(partialResults: Bundle?) {
            if (ui !is VoiceUi.Listening) return
            val text = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.trim()
            if (!text.isNullOrEmpty()) {
                heard = true
                more?.cancel()
                lastVoiceAt = SystemClock.elapsedRealtime()
                val all = joined(text)
                (ui as? VoiceUi.Listening)?.let { ui = it.copy(partial = all, again = false) }
                onPartial(all)
            }
        }

        override fun onEvent(eventType: Int, params: Bundle?) = Unit
    }

    private companion object {
        const val LANGUAGE = "ru-RU"
    }
}

/** Контроллер голоса для экрана: запрос разрешения и системное окно через Activity Result. */
@Composable
fun rememberVoiceController(policy: VoicePolicy, onPartial: (String) -> Unit, onFinal: (String) -> Unit): VoiceController {
    val context = LocalContext.current
    val activity = LocalActivity.current
    val scope = rememberCoroutineScope()
    val partial by rememberUpdatedState(onPartial)
    val final by rememberUpdatedState(onFinal)
    // сразу, а не в SideEffect: пока говорили в системном окне, система могла закрыть приложение, и его
    // ответ приходит раньше первого SideEffect
    val controller = remember(policy) {
        VoiceController(context, scope, policy).apply { this.onPartial = { partial(it) }; this.onFinal = { final(it) } }
    }
    controller.pref = LocalInputPrefs.current.voice
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        controller.onPermissionResult(granted)
    }
    val system = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        controller.onSystemDialogResult(r.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull())
    }
    SideEffect {
        controller.requestPermission = {
            // «Больше не спрашивать»: окно не появится, ответ придёт сразу отказом
            if (activity == null) controller.onPermissionResult(false) else permission.launch(Manifest.permission.RECORD_AUDIO)
        }
        controller.launchSystemDialog = { intent -> runCatching { system.launch(intent) }.isSuccess }
    }
    DisposableEffect(controller) { onDispose { controller.release() } }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { controller.onStop() }
    return controller
}
