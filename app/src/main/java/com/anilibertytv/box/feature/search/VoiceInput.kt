package com.anilibertytv.box.feature.search

import android.Manifest
import com.anilibertytv.box.core.datastore.LocalInputPrefs
import com.anilibertytv.box.core.datastore.VoicePref
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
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
     * [again] — «Не расслышали, скажите ещё раз», [permission] — ждём ответа на запрос микрофона,
     * [done] — микрофон уже выключен, фраза ещё секунду на экране.
     */
    data class Listening(val partial: String = "", val level: Float = 0f, val again: Boolean = false, val permission: Boolean = false, val done: Boolean = false) : VoiceUi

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
    /** Уже распознанное: Google закончил фразу, а окно ещё на экране ([hold]). */
    private var said = ""
    private var more: Job? = null
    private var rounds = 0
    private var extended = false
    /** Просим фразу частями ([hold]); распознаватель этого не умеет — больше не просим. */
    private var parts = true
    /** Распознаватель замолчал совсем: сам он микрофон может и не выключить. */
    private var stuck: Job? = null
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
        if (more?.isActive == true) return done(said)
        runCatching { recognizer?.stopListening() }
        limit(VoicePolicy.FINISH_MS)
    }

    /** Back — отменить. */
    override fun cancel() {
        noSound?.cancel()
        later?.cancel()
        more?.cancel()
        ui = VoiceUi.Idle
        micOff()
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
        micOff()
    }

    /**
     * Микрофон свободен сразу: одного `cancel` распознавателю Google на приставке мало — если он ещё
     * запускался, микрофон оставался включён и после закрытия окна (0.9.12).
     */
    private fun micOff() {
        stuck?.cancel()
        val r = recognizer ?: return
        recognizer = null
        runCatching { r.cancel() }
        runCatching { r.destroy() }
    }

    private fun listen(again: Boolean) {
        val r = recognizer ?: runCatching { SpeechRecognizer.createSpeechRecognizer(context) }.getOrNull()?.also {
            it.setRecognitionListener(Listener(it))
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
        limit(VoicePolicy.LISTEN_MS)
        // за 3 с ни звука — у пульта, похоже, нет микрофона
        noSound?.cancel()
        noSound = scope.launch {
            delay(VoicePolicy.NO_SOUND_MS)
            if (!heard && ui is VoiceUi.Listening) {
                handle(VoiceError.NoSound)
            }
        }
    }

    // время тишины — Int: Long распознаватель не прочитает и закончит фразу по-своему
    private fun listenIntent() = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE, LANGUAGE)
            .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            .putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
            .putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, VoicePolicy.SILENCE_MS.toInt())
            .putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, VoicePolicy.SILENCE_MS.toInt())
            .putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, context.packageName)
            .apply {
                if (Build.VERSION.SDK_INT >= 33 && parts) {
                    putExtra(RecognizerIntent.EXTRA_SEGMENTED_SESSION, RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS)
                }
            }

    /**
     * Google заканчивает фразу сам и нашу просьбу о тишине не всегда слушает: окно закрывалось, едва
     * человек замолчал. Просим его не закрывать микрофон до [VoicePolicy.SILENCE_MS] тишины
     * (`EXTRA_SEGMENTED_SESSION`, Android 13+): фраза приходит частями, и здесь мы ждём следующую.
     * Включать микрофон второй раз нельзя: слышен его сигнал, и он оставался включён (0.9.12).
     */
    private fun hold() {
        rounds++
        extended = false
        stuck?.cancel()
        val quiet = SystemClock.elapsedRealtime() - lastVoiceAt
        waitMore((VoicePolicy.SILENCE_MS - quiet).coerceIn(VoicePolicy.MORE_MIN_MS, VoicePolicy.SILENCE_MS))
    }

    /** За [ms] распознаватель ничего не прислал: берём то, что уже на экране, и выключаем микрофон. */
    private fun limit(ms: Long) {
        stuck?.cancel()
        stuck = scope.launch {
            delay(ms)
            val now = ui as? VoiceUi.Listening ?: return@launch
            if (now.partial.isNotEmpty()) {
                done(now.partial)
            } else {
                stuck = null
                handle(VoiceError.NoMatch)
            }
        }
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
        micOff()
        onFinal(text)
        more?.cancel()
    }

    /** Часть может прийти и вместе с уже сказанным — тогда второй раз его не добавляем. */
    private fun joined(text: String) = if (said.isEmpty() || text.startsWith(said, ignoreCase = true)) text else "$said $text"

    /** Очередная часть фразы; [last] — Google закончил и микрофон выключил. */
    private fun heardPart(results: Bundle?, last: Boolean) {
        val now = ui as? VoiceUi.Listening ?: return
        noSound?.cancel()
        val text = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.trim()
        if (!text.isNullOrEmpty()) {
            policy.onSuccess()
            said = joined(text)
        } else if (!last) {
            return
        } else if (said.isEmpty()) {
            return handle(VoiceError.NoMatch)
        }
        if (finishing || rounds >= VoicePolicy.MORE_ROUNDS) return done(said)
        ui = now.copy(partial = said, again = false, level = 0f, done = last)
        onPartial(said)
        if (last) {
            micOff()
            // продолжения уже не будет: показываем, что услышали, и закрываем
            waitMore(VoicePolicy.SHOWN_MS)
        } else {
            hold()
        }
    }

    private fun handle(e: VoiceError) {
        noSound?.cancel()
        micOff()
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

    /** [owner] выключили — его запоздалые ответы не нужны: слушает уже другой или никто. */
    private inner class Listener(private val owner: SpeechRecognizer) : RecognitionListener {
        private val off get() = recognizer !== owner

        override fun onReadyForSpeech(params: Bundle?) = Unit
        override fun onBeginningOfSpeech() {
            if (off) return
            heard = true
            // заговорили снова — даём время на первое слово; был просто шум — закроется как обычно
            if (more?.isActive == true && !extended) {
                extended = true
                waitMore(VoicePolicy.SILENCE_MS)
            }
        }

        override fun onRmsChanged(rmsdB: Float) {
            if (off) return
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
            if (off) return
            val now = ui as? VoiceUi.Listening ?: return
            when {
                error == SpeechRecognizer.ERROR_CLIENT && parts && !heard && now.partial.isEmpty() -> {
                    parts = false
                    micOff()
                    listen(again = false)
                }
                said.isEmpty() -> handle(VoicePolicy.classify(error))
                // продолжения нет — фраза уже есть, досчитываем тишину
                more?.isActive == true -> {
                    micOff()
                    ui = now.copy(level = 0f, done = true)
                }
                else -> done(now.partial.ifEmpty { said })
            }
        }

        override fun onResults(results: Bundle?) {
            if (!off) heardPart(results, last = true)
        }

        override fun onSegmentResults(segmentResults: Bundle) {
            if (!off) heardPart(segmentResults, last = false)
        }

        override fun onEndOfSegmentedSession() {
            if (off) return
            val now = ui as? VoiceUi.Listening ?: return
            when {
                more?.isActive == true -> {
                    micOff()
                    ui = now.copy(level = 0f, done = true)
                }
                now.partial.isNotEmpty() -> done(now.partial)
                else -> handle(VoiceError.NoMatch)
            }
        }

        override fun onPartialResults(partialResults: Bundle?) {
            if (off || ui !is VoiceUi.Listening) return
            val text = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.trim()
            if (!text.isNullOrEmpty()) {
                heard = true
                more?.cancel()
                if (!finishing) limit(VoicePolicy.STUCK_MS)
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
