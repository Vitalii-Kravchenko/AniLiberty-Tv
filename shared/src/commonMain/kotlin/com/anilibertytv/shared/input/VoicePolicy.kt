package com.anilibertytv.shared.input

/** Что случилось с распознаванием речи (§3.6, таблица «Если микрофона нет или голос не работает»). */
enum class VoiceError {
    /** За 3 с ни одного звука или ERROR_AUDIO: у пульта, похоже, нет микрофона. */
    NoSound,
    /** Нет разрешения на микрофон. */
    NoPermission,
    /** Говорили, но не распознало (ERROR_NO_MATCH, ERROR_SPEECH_TIMEOUT). */
    NoMatch,
    /** Нет интернета или сервис Google недоступен. */
    Network,
    /** Русский не поддерживается. */
    Language,
    /** Распознаватель занят (например, Assistant). */
    Busy,
    /** Прочее. */
    Other,
}

/** Что сделать после ошибки. */
enum class VoiceAction {
    /** «Не расслышали, скажите ещё раз» и сразу слушать снова. */
    ListenAgain,
    /** Через 500 мс одна повторная попытка. */
    RetryLater,
    /** Системное окно Google (`RecognizerIntent`), разрешение не нужно. */
    SystemDialog,
    /** Панель «Не слышно микрофон»: «Повторить», «Системный голосовой ввод», «Ввести с телефона», «Набрать на клавиатуре». */
    NoSoundPanel,
    /** «Голосовой ввод сейчас недоступен» + «Повторить» и «Набрать на клавиатуре». */
    UnavailablePanel,
    /** «Не расслышали» после повтора: панель с «Повторить» и «Набрать на клавиатуре». */
    NoMatchPanel,
}

/**
 * Правила реакции на ошибки голоса (§3.6). Одна автоповторная попытка после «не расслышали»
 * и после «занят»; две неудачи «нет звука» подряд — 🎤 серый, и нажатие сразу открывает панель
 * без попытки. Сбрасывается при следующем запуске приложения.
 */
class VoicePolicy {
    private var noSoundStreak = 0
    private var listenedAgain = false
    private var busyRetried = false

    /** 🎤 серый: голос не работает раз за разом. */
    val micDimmed: Boolean get() = noSoundStreak >= 2

    /** Новая попытка, начатая пользователем. */
    fun onStart() {
        listenedAgain = false
        busyRetried = false
    }

    fun onSuccess() {
        noSoundStreak = 0
    }

    fun onError(e: VoiceError, systemDialogAvailable: Boolean): VoiceAction = when (e) {
        VoiceError.NoSound -> {
            noSoundStreak++
            VoiceAction.NoSoundPanel
        }
        VoiceError.NoPermission -> if (systemDialogAvailable) VoiceAction.SystemDialog else VoiceAction.UnavailablePanel
        VoiceError.NoMatch -> if (!listenedAgain) {
            listenedAgain = true
            VoiceAction.ListenAgain
        } else {
            VoiceAction.NoMatchPanel
        }
        VoiceError.Network, VoiceError.Other -> VoiceAction.UnavailablePanel
        VoiceError.Language -> if (systemDialogAvailable) VoiceAction.SystemDialog else VoiceAction.UnavailablePanel
        VoiceError.Busy -> when {
            !busyRetried -> {
                busyRetried = true
                VoiceAction.RetryLater
            }
            systemDialogAvailable -> VoiceAction.SystemDialog
            else -> VoiceAction.UnavailablePanel
        }
    }

    companion object {
        /** Сколько ждать первого звука, прежде чем решить, что микрофона нет. */
        const val NO_SOUND_MS = 3_000L
        const val BUSY_RETRY_MS = 500L
        /** Тишина после речи — конец фразы. */
        const val SILENCE_MS = 2_000L
        /** Google ответил поздно: столько ещё слушаем продолжение, даже если 2 с тишины уже прошли. */
        const val MORE_MIN_MS = 1_000L
        /** Google закончил сам, микрофон выключен: сколько фраза ещё на экране. */
        const val SHOWN_MS = 1_000L
        /** Звук есть, а слов нет: дольше микрофон не держим. */
        const val LISTEN_MS = 10_000L
        /** Слова были, а конца фразы от Google нет. */
        const val STUCK_MS = 6_000L
        /** Нажали OK: сколько ждать последнего слова. */
        const val FINISH_MS = 1_500L
        /** Сколько раз фразу можно продолжить: телевизор, который говорит сам, не держит окно вечно. */
        const val MORE_ROUNDS = 3

        /** Коды `SpeechRecognizer.ERROR_*` → наша классификация. */
        fun classify(code: Int): VoiceError = when (code) {
            3 -> VoiceError.NoSound // ERROR_AUDIO
            9 -> VoiceError.NoPermission // ERROR_INSUFFICIENT_PERMISSIONS
            6, 7 -> VoiceError.NoMatch // ERROR_SPEECH_TIMEOUT, ERROR_NO_MATCH
            1, 2, 4, 10, 11 -> VoiceError.Network // NETWORK_TIMEOUT, NETWORK, SERVER, TOO_MANY_REQUESTS, SERVER_DISCONNECTED
            12, 13 -> VoiceError.Language // LANGUAGE_NOT_SUPPORTED, LANGUAGE_UNAVAILABLE
            8 -> VoiceError.Busy // ERROR_RECOGNIZER_BUSY
            else -> VoiceError.Other
        }
    }
}
